package app.alamos.ui.platform

import android.content.Context
import android.graphics.Canvas
import android.view.WindowManager
import app.alamos.ui.GlassSource
import app.alamos.ui.GlassSurface
import app.alamos.ui.dp
import com.android.internal.graphics.drawable.BackgroundBlurDrawable
import java.util.function.Consumer
import kotlin.math.roundToInt

class WindowBlur(private val context: Context) : GlassSource {
    private val regions = HashMap<GlassSurface, BackgroundBlurDrawable>()
    private val windows = context.getSystemService(WindowManager::class.java)
    private var enabled = false
    private val onEnabled = Consumer<Boolean> { value ->
        enabled = value
        for (surface in regions.keys) surface.invalidate()
    }

    override fun attach(surface: GlassSurface) {
        val root = surface.viewRootImpl ?: return
        if (regions.isEmpty()) {
            enabled = windows.isCrossWindowBlurEnabled
            windows.addCrossWindowBlurEnabledListener(onEnabled)
        }
        regions[surface] = root.createBackgroundBlurDrawable()
    }

    override fun detach(surface: GlassSurface) {
        val region = regions.remove(surface) ?: return
        region.setVisible(false, false)
        if (regions.isEmpty()) windows.removeCrossWindowBlurEnabledListener(onEnabled)
    }

    override fun draw(canvas: Canvas, surface: GlassSurface): Boolean {
        val region = regions[surface] ?: return false
        if (!enabled || !canvas.isHardwareAccelerated) {
            region.setVisible(false, false)
            return false
        }
        region.setVisible(true, false)
        region.alpha = alphaOf(surface)
        region.setBlurRadius(context.dp(surface.style.blurDp))
        region.setCornerRadius(surface.cornerPx)
        region.setBounds(0, 0, surface.width, surface.height)
        region.draw(canvas)
        return true
    }

    override fun alphaChanged(surface: GlassSurface) {
        regions[surface]?.alpha = alphaOf(surface)
    }

    private fun alphaOf(surface: GlassSurface) = (surface.alpha * 255).roundToInt()
}
