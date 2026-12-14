package app.alamos.task

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.view.View
import android.widget.Button
import app.alamos.ui.FrameLoop
import app.alamos.ui.dp
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class LiquidOrb(context: Context, radiusDp: Float = 18f, private val level: (() -> Float)? = null) : View(context) {
    private val sphere = RuntimeShader(SOURCE)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = sphere }
    private val radius = context.dp(radiusDp)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(1.5f)
        color = android.graphics.Color.WHITE
    }
    private var phase = 0f
    private var energy = 0f
    var processing = false
        set(value) {
            field = value
            if (level != null) contentDescription = context.getString(
                if (value) R.string.task_processing else R.string.task_listening
            )
        }
    private val motion = FrameLoop(this, needsMotion = true) { _, gap ->
        val seconds = gap / 1e9f
        val target = if (processing) 0.24f else level?.invoke()?.coerceIn(0f, 1f) ?: 0f
        val response = if (target > energy) 36f else 9f
        energy += (target - energy) * (1f - exp(-seconds * response))
        val speed = when {
            processing -> 1.5f
            level != null -> 0.55f + 4.5f * energy
            else -> 0.48f
        }
        phase = (phase + seconds * speed) % (2f * PI.toFloat())
        invalidate()
    }

    init {
        isFocusable = level == null
        if (level != null) accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        motion.wanted = true
    }

    override fun getAccessibilityClassName(): CharSequence =
        if (isClickable) Button::class.java.name else super.getAccessibilityClassName()

    internal fun continueFrom(previous: LiquidOrb) {
        phase = previous.phase
        invalidate()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        motion.visible(isVisible)
        if (!isVisible) energy = 0f
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        sphere.setFloatUniform("center", width / 2f, height / 2f)
    }

    override fun onDraw(canvas: Canvas) {
        sphere.setFloatUniform("phase", phase)
        sphere.setFloatUniform("energy", energy)
        val pulse = if (processing) 0.035f * sin(phase * 3f) else 0f
        val extent = radius * (1f + energy * 0.42f + pulse) * (if (isPressed) 0.94f else 1f)
        sphere.setFloatUniform("radius", extent)
        canvas.drawCircle(width / 2f, height / 2f, extent, paint)
        if (level == null && (isFocused || isPressed)) canvas.drawCircle(width / 2f, height / 2f, extent, outline)
    }

    private companion object {
        const val SOURCE = """
            uniform float2 center;
            uniform float radius;
            uniform float phase;
            uniform float energy;

            float3 ribbon(float distanceToBand, float width) {
                float3 split = distanceToBand + float3(-0.075, 0.0, 0.085);
                return exp(-split * split / (width * width));
            }

            half4 main(float2 coord) {
                float2 point = (coord - center) / radius;
                float depth = sqrt(max(0.0, 1.0 - dot(point, point)));
                float3 normal = float3(point, depth);
                float3 ray = reflect(float3(0.0, 0.0, -1.0), normal);
                float drift = 0.45 * sin(phase + ray.x * 2.4 + ray.z)
                            + 0.23 * cos(2.0 * phase - ray.z * 3.1 + ray.y);
                float fold = ray.y + drift + (0.16 + 0.24 * energy) * sin(4.0 * ray.x - phase + 2.0 * ray.z);
                float pool = smoothstep(-0.8, 0.7, ray.x * sin(phase) - ray.z);
                float3 color = float3(0.004, 0.005, 0.016);
                color += ribbon(fold - 0.66, 0.105 + 0.09 * energy) * (0.16 + 0.61 * pool + 0.28 * energy);
                color += ribbon(-fold - 0.84, 0.15 + 0.05 * energy) * (0.08 + 0.45 * pool + 0.23 * energy);
                color += float3(0.19, 0.24, 0.52) * exp(-abs(fold - 0.45) * 5.0) * pool;
                color += float3(0.46, 0.48, 0.6) * smoothstep(0.89, 1.0, dot(ray, float3(-0.45, -0.8, -0.39)));
                color += energy * float3(0.2, 0.33, 0.62) * (1.0 - depth);
                return half4(half3(color * smoothstep(0.12, 0.42, depth)), 1.0);
            }
        """
    }
}
