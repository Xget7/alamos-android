package app.alamos.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.view.View
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Night

class LightReveal(private val view: View) {
    private val shader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(SOURCE) else null
    private val row = view.context.dp(ROW_DP).toFloat()
    private val rise = view.context.dp(RISE_DP).toFloat()
    private val reveal = Timeline({ draw(Motion.large.progress(it)) }, { view.setRenderEffect(null) })

    fun start() {
        reveal.cancel()
        if (shader == null || !view.isLaidOut || !motionEnabled()) {
            view.setRenderEffect(null)
            return
        }
        draw(0f)
        reveal.run(0f, Motion.large.restMs.toFloat())
    }

    fun cancel() {
        reveal.cancel()
        view.setRenderEffect(null)
    }

    private fun draw(progress: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val code = shader ?: return
        code.setFloatUniform(SIZE, view.width.toFloat(), view.height.toFloat())
        code.setFloatUniform(PROGRESS, progress)
        code.setFloatUniform(ROW, row)
        code.setFloatUniform(RISE, rise)
        code.setColorUniform(LIGHT, Night.LIGHT)
        view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(code, CONTENT))
    }

    private companion object {
        const val ROW_DP = 22
        const val RISE_DP = 14
        const val CONTENT = "content"
        const val SIZE = "size"
        const val PROGRESS = "progress"
        const val ROW = "row"
        const val RISE = "rise"
        const val LIGHT = "light"

        val SOURCE = """
            uniform shader content;
            uniform float2 size;
            uniform float progress;
            uniform float row;
            uniform float rise;
            layout(color) uniform half4 light;

            half4 main(float2 p) {
                float rows = ceil(size.y / row);
                float from = size.y - p.y;
                float index = floor(from / row);
                float spread = 0.72;
                float k = clamp((progress - index / rows * spread) / (1.0 - spread), 0.0, 1.0);
                float front = clamp((progress - from / size.y * spread) / (1.0 - spread), 0.0, 1.0);
                if (front <= 0.0) return half4(0.0);
                float ease = 1.0 - pow(1.0 - k, 3.0);
                half4 base = content.eval(float2(p.x, p.y + (1.0 - ease) * rise));
                float shown = smoothstep(0.0, 0.16, front);
                float white = 1.0 - smoothstep(0.04, 0.6, front);
                float seam = 1.0 - step(fract(from / row), 0.05) * 0.35;
                half4 glow = light * half(0.88 * seam);
                return mix(base, glow, half(white)) * half(shown);
            }
        """.trimIndent()
    }
}
