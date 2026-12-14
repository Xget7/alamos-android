package app.alamos.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.graphics.drawable.Drawable

class LiquidGlass(private val corner: Float, private val shade: Float) : Drawable() {
    private val material = RuntimeShader(SOURCE)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = material }

    override fun onBoundsChange(bounds: Rect) {
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        material.setFloatUniform("size", width, height)
        material.setFloatUniform("corner", minOf(corner, width / 2f, height / 2f))
        material.setFloatUniform("shade", shade)
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.drawRect(0f, 0f, bounds.width().toFloat(), bounds.height().toFloat(), paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
        invalidateSelf()
    }

    @Deprecated("Drawable opacity is no longer used")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val SOURCE = """
            uniform float2 size;
            uniform float corner;
            uniform float shade;

            half4 main(float2 coord) {
                float2 point = coord - size * 0.5;
                float2 delta = abs(point) - size * 0.5 + corner;
                float2 outside = max(delta, 0.0);
                float inset = corner - length(outside) - min(max(delta.x, delta.y), 0.0);
                float coverage = smoothstep(-0.5, 0.5, inset);
                if (coverage <= 0.0) return half4(0.0);
                float2 normal = sign(point) * outside / max(length(outside), 0.001);
                float facing = dot(normal, float2(-0.6, -0.8));
                float2 uv = coord / size;
                float depth = max(inset / corner, 0.0);
                float key = 0.14 + 0.86 * pow(abs(facing), 4.0);
                float strip = 0.52 + 0.48 * cos(uv.x * 10.0 + uv.y * 3.0);
                float lip = exp(-abs(depth - 0.022) * 88.0);
                float bevel = exp(-depth * 10.0);
                float light = key * (0.64 * lip + bevel * (0.08 + 0.22 * strip));
                float3 color = float3(0.028, 0.034, 0.048);
                float alpha = shade + light * (1.0 - shade);
                float3 rgb = color * shade * (1.0 - light) + float3(0.96, 0.98, 1.0) * light;
                return half4(half3(rgb * coverage), half(alpha * coverage));
            }
        """
    }
}
