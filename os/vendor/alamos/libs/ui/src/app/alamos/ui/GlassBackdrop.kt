package app.alamos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import app.alamos.ui.tokens.GlassRim
import app.alamos.ui.tokens.GlassStyle
import app.alamos.ui.tokens.Tones

class GlassBackdrop(context: Context) : FrameLayout(context), GlassSource {
    var base: Int = Tones.window.fill
        set(value) {
            field = value
            invalidateSurfaces()
        }

    private class Picture {
        val node = RenderNode(NODE_NAME)
        val rim = RenderNode(RIM_NAME)
        var rimEffect: RenderEffect? = null
        var rimShape: RimShape? = null
        var dx = 0
        var dy = 0
    }

    private data class RimShape(val width: Int, val height: Int, val cornerPx: Float, val marginPx: Int, val rim: GlassRim)

    private val rimLight = GlassRimLight()

    private val pictures = HashMap<GlassSurface, Picture>()
    private val effects = HashMap<GlassStyle, RenderEffect>()
    private val here = IntArray(2)
    private val there = IntArray(2)

    private val onPreDraw = ViewTreeObserver.OnPreDrawListener {
        for ((surface, picture) in pictures) {
            if (surface.holdsBackdrop) continue
            locate(surface)
            if (here[0] != picture.dx || here[1] != picture.dy) {
                picture.dx = here[0]
                picture.dy = here[1]
                surface.invalidate()
            }
        }
        true
    }

    override fun attach(surface: GlassSurface) {
        var parent = surface.parent
        while (parent != null) {
            require(parent !== this) { SURFACE_INSIDE }
            parent = parent.parent
        }
        pictures[surface] = Picture()
    }

    override fun detach(surface: GlassSurface) {
        val picture = pictures.remove(surface) ?: return
        picture.node.discardDisplayList()
        picture.rim.discardDisplayList()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(onPreDraw)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(onPreDraw)
        super.onDetachedFromWindow()
    }

    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        if (pictures.isEmpty()) return
        target.getLocationInWindow(there)
        val left = there[0]
        val top = there[1]
        getLocationInWindow(here)
        for ((surface, picture) in pictures) {
            val margin = margin(surface)
            val pictureLeft = here[0] - picture.dx - margin
            val pictureTop = here[1] - picture.dy - margin
            val inside = left < pictureLeft + surface.width + 2 * margin && left + target.width > pictureLeft &&
                top < pictureTop + surface.height + 2 * margin && top + target.height > pictureTop
            if (inside) surface.invalidate()
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        invalidateSurfaces()
    }

    override fun draw(canvas: Canvas, surface: GlassSurface): Boolean {
        val picture = pictures[surface] ?: return false
        locate(surface)
        picture.dx = here[0]
        picture.dy = here[1]
        if (!canvas.isHardwareAccelerated || !isShown || width == 0 || height == 0) return false

        val radius = context.dp(surface.style.blurDp)
        val margin = margin(surface)
        val node = picture.node
        node.setPosition(0, 0, surface.width + 2 * margin, surface.height + 2 * margin)
        val recording = node.beginRecording()
        recording.drawColor(base)
        recording.translate((picture.dx + margin).toFloat(), (picture.dy + margin).toFloat())
        draw(recording)
        node.endRecording()
        node.setRenderEffect(effect(surface.style, radius.toFloat()))

        canvas.save()
        canvas.translate(-margin.toFloat(), -margin.toFloat())
        canvas.drawRenderNode(node)
        canvas.restore()
        return true
    }

    override fun drawRim(canvas: Canvas, surface: GlassSurface, rim: GlassRim) {
        val picture = pictures[surface] ?: return
        val margin = margin(surface)
        val shape = RimShape(surface.width, surface.height, surface.cornerPx, margin, rim)
        val node = picture.rim
        if (shape != picture.rimShape) {
            picture.rimShape = shape
            picture.rimEffect = rimLight.effect(
                margin.toFloat(), surface.width.toFloat(), surface.height.toFloat(), surface.cornerPx, rim, resources.displayMetrics.density,
            )
            node.setRenderEffect(picture.rimEffect)
            node.setPosition(0, 0, surface.width + 2 * margin, surface.height + 2 * margin)
        }
        if (picture.rimEffect == null) return
        val recording = node.beginRecording()
        recording.drawRenderNode(picture.node)
        node.endRecording()
        canvas.save()
        canvas.translate(-margin.toFloat(), -margin.toFloat())
        canvas.drawRenderNode(node)
        canvas.restore()
    }

    private fun margin(surface: GlassSurface) = 2 * context.dp(surface.style.blurDp)

    private fun locate(surface: GlassSurface) {
        getLocationInWindow(here)
        surface.getLocationInWindow(there)
        here[0] -= there[0]
        here[1] -= there[1]
    }

    private fun invalidateSurfaces() {
        for (surface in pictures.keys) surface.invalidate()
    }

    private fun effect(style: GlassStyle, radius: Float) = effects.getOrPut(style) {
        val blur = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
        val vivid = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(style.saturation) })
        RenderEffect.createColorFilterEffect(vivid, blur)
    }

    private companion object {
        const val NODE_NAME = "alamosGlass"
        const val RIM_NAME = "alamosGlassRim"
        const val SURFACE_INSIDE = "A GlassSurface must be outside its GlassBackdrop"
    }
}
