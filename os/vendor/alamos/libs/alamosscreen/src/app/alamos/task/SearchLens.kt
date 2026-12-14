package app.alamos.task

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import app.alamos.ui.FrameLoop
import app.alamos.ui.dp

internal class SearchLens(context: Context, private val backdrop: Bitmap?) : FrameLayout(context) {
    private val lens = RuntimeShader(SOURCE)
    private val glass = Paint().apply { shader = lens }
    private val position = IntArray(2)
    private val highlight = Paint()
    private val light = RuntimeShader(LIGHT)
    private var elapsed = 0f
    private val motion = FrameLoop(this, needsMotion = true) { _, gap ->
        elapsed += gap / 1e9f
        reflection.invalidate()
    }
    private val reflection = object : View(context) {
        override fun onDraw(canvas: Canvas) {
            light.setFloatUniform("seconds", elapsed)
            canvas.drawPaint(highlight)
        }
    }

    init {
        highlight.shader = light
        setWillNotDraw(false)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, width, height, height / 2f)
            }
        }
        elevation = context.dp(6f)
        addView(reflection, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val source = backdrop?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            ?: LinearGradient(0f, 0f, 0f, 1f, Color.TRANSPARENT, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        lens.setInputShader("backgroundImage", source)
        lens.setFloatUniform("grainRadius", context.dp(4.2f * 4f / 2f))
        motion.wanted = true
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        motion.visible(isVisible)
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        lens.setFloatUniform("size", width.toFloat(), height.toFloat())
        light.setFloatUniform("size", width.toFloat(), height.toFloat())
        invalidateOutline()
    }

    override fun onDraw(canvas: Canvas) {
        getLocationInWindow(position)
        val left = position[0] - (width * (1f - scaleX) * 0.5f).toInt()
        val top = position[1] - (height * (1f - scaleY) * 0.5f).toInt()
        val valid = backdrop != null && backdrop.width == rootView.width && backdrop.height == rootView.height
        lens.setFloatUniform("sampleImage", if (valid) 1f else 0f)
        lens.setFloatUniform("origin", left.toFloat(), top.toFloat())
        lens.setFloatUniform("screen", rootView.width.toFloat(), rootView.height.toFloat())
        canvas.drawPaint(glass)
    }

    private companion object {
        const val LIGHT = """
            uniform float2 size;
            uniform float seconds;
            half4 main(float2 coord) {
                float2 uv = coord / size;
                float2 first = float2(sin(seconds * 0.2), cos(seconds * 0.3)) * 0.6 + 0.5;
                float2 second = float2(sin(seconds * -0.4 + 1.5), cos(seconds * 0.25 - 0.5)) * 0.6 + 0.5;
                float glow = (1.0 - smoothstep(0.0, 0.4, distance(uv, first))) * 0.1
                           + (1.0 - smoothstep(0.0, 0.5, distance(uv, second))) * 0.08;
                return half4(glow);
            }
        """

        const val SOURCE = """
            uniform shader backgroundImage;
            uniform float2 size;
            uniform float2 screen;
            uniform float2 origin;
            uniform float grainRadius;
            uniform float sampleImage;

            float noiseAt(float2 position) {
                return fract(52.9829189 * fract(dot(position, float2(0.06711056, 0.00583715))));
            }

            half4 main(float2 coord) {
                float2 extent = size * 0.5;
                float2 point = coord - extent;
                float2 curve = max(abs(point) - extent + extent.y, 0.0);
                float inside = extent.y - length(curve);
                float edge = 1.0 - smoothstep(0.0, 0.108 * size.y, inside);
                float2 direction = normalize(point + float2(0.00001));
                float blend = smoothstep(0.0, extent.y * 0.5, min(curve.x, curve.y));
                float2 normal = sign(point) * curve / max(length(curve), 0.001);
                direction = normalize(mix(direction, normal, blend));
                float offset = edge * 0.007 + pow(edge, 10.0) * 0.084;
                float2 center = origin + extent + point / 1.3;
                float2 location = center + direction * offset * screen;
                float2 excess = max(-location, location - screen) / screen;
                location = mix(location, center, smoothstep(0.0, 0.01, max(excess.x, excess.y)));
                float grain = noiseAt(floor(coord)) - 0.5;
                float key = dot(normal, float2(-0.56, -0.828));
                float rim = exp(-abs(inside - 1.6) * 0.79);
                float sheen = (0.18 + 0.82 * key * key) * (0.45 * rim + 0.15 * edge);
                float shadow = edge * (0.08 + 0.14 * max(0.0, -key));
                float3 tint = float3(0.91, 0.956, 1.0);
                float frost = 0.094 + 0.088 * grain + 0.06 * (1.0 - coord.y / size.y);
                float3 rgb = tint * frost;
                float alpha = frost + 0.39;
                if (sampleImage > 0.5) {
                    alpha = frost + 0.22;
                    float3 accumulated = float3(0.0);
                    for (int index = 0; index < 16; index++) {
                        float angle = 6.283185 * grain + float(index) * 2.399963;
                        float radius = sqrt((float(index) + 0.5) / 16.0) * grainRadius;
                        float2 delta = float2(cos(angle), sin(angle)) * radius;
                        accumulated += backgroundImage.eval(location + delta).rgb;
                    }
                    float3 scene = accumulated * (0.98 / 16.0);
                    float brightness = dot(scene, float3(0.213, 0.715, 0.072));
                    rgb += scene * (1.0 - alpha) * (1.0 - 0.22 * smoothstep(0.55, 1.0, brightness));
                    alpha = 1.0;
                }
                rgb = mix(rgb * (1.0 - shadow), tint, sheen);
                alpha = mix(alpha + shadow * (1.0 - alpha), 1.0, sheen);
                return half4(half3(rgb), half(alpha));
            }
        """
    }
}
