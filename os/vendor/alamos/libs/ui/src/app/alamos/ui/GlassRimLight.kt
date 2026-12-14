package app.alamos.ui

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import app.alamos.ui.tokens.GlassRim

internal class GlassRimLight {
    private val shader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(SOURCE) else null

    fun effect(insetPx: Float, width: Float, height: Float, cornerPx: Float, rim: GlassRim, density: Float): RenderEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val light = shader ?: return null
        light.setFloatUniform(ORIGIN, insetPx, insetPx)
        light.setFloatUniform(SIZE, width, height)
        light.setFloatUniform(CORNER, cornerPx)
        light.setFloatUniform(BAND, rim.widthDp * density)
        light.setFloatUniform(BEND, rim.bendDp * density)
        light.setFloatUniform(GAIN, rim.gain)
        light.setFloatUniform(LIFT, rim.lift)
        light.setFloatUniform(VIVID, rim.saturation)
        return RenderEffect.createRuntimeShaderEffect(light, BACKDROP)
    }

    private companion object {
        const val BACKDROP = "backdrop"
        const val ORIGIN = "origin"
        const val SIZE = "size"
        const val CORNER = "corner"
        const val BAND = "band"
        const val BEND = "bend"
        const val GAIN = "gain"
        const val LIFT = "lift"
        const val VIVID = "vivid"

        val SOURCE = """
            uniform shader backdrop;
            uniform float2 origin;
            uniform float2 size;
            uniform float corner;
            uniform float band;
            uniform float bend;
            uniform float gain;
            uniform float lift;
            uniform float vivid;

            const float2 KEY = float2(-0.42, -0.91);
            const float BACK_SHARE = 0.4;
            const float STEP = 0.5;
            const float TINY = 0.0001;
            const half DIM = 0.06;
            const half3 LUMA = half3(0.2126, 0.7152, 0.0722);

            float box(float2 p, float2 extent, float r) {
                float2 q = abs(p) - extent + r;
                return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
            }

            half4 main(float2 xy) {
                float2 extent = size * 0.5;
                float2 p = xy - origin - extent;
                float d = box(p, extent, corner);
                float near = 1.0 - clamp(-d / band, 0.0, 1.0);
                if (d > 0.0 || near <= 0.0) return half4(0.0);
                float2 dx = float2(STEP, 0.0);
                float2 dy = float2(0.0, STEP);
                float2 n = float2(box(p + dx, extent, corner) - box(p - dx, extent, corner),
                                  box(p + dy, extent, corner) - box(p - dy, extent, corner));
                n = n / max(length(n), TINY);
                half3 seen = backdrop.eval(xy + n * bend * near).rgb;
                half3 vivid3 = clamp(mix(half3(dot(seen, LUMA)), seen, half(vivid)), 0.0, 1.0);
                half peak = max(max(vivid3.r, vivid3.g), vivid3.b);
                half low = min(min(vivid3.r, vivid3.g), vivid3.b);
                half3 hue = peak > TINY ? vivid3 / peak : half3(0.0);
                half chroma = peak > TINY ? (peak - low) / peak : 0.0;
                half lit = smoothstep(0.0, DIM, peak);
                half3 light = clamp(vivid3 * half(gain) + hue * (half(lift) * chroma * lit), 0.0, 1.0);
                float facing = dot(n, normalize(KEY)) * 0.5 + 0.5;
                half shown = half(near * near * mix(BACK_SHARE, 1.0, facing));
                return half4(light * shown, shown);
            }
        """.trimIndent()
    }
}
