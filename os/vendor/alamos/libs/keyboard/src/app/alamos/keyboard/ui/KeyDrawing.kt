package app.alamos.keyboard.ui

import app.alamos.keyboard.domain.KeyGrid
import app.alamos.ui.tokens.Radius

internal object KeyDrawing {
    const val KEY_RADIUS = Radius.R8
    const val PANEL_RADIUS = Radius.R28
    const val PREVIEW_WIDTH = 52
    const val PREVIEW_HEAD = 52
    const val PREVIEW_RISE = 56
    const val PREVIEW_RADIUS = Radius.R12
    const val PREVIEW_NECK = 8
    const val HEADROOM = PREVIEW_RISE - KeyGrid.TOP
}
