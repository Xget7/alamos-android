package app.alamos.placeholder

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.alamos.ui.AppMarkDrawable
import app.alamos.ui.AppMarkShape
import app.alamos.ui.AppMarks
import app.alamos.ui.AlamosText
import app.alamos.ui.dp
import app.alamos.ui.tokens.Palette
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole

class PlaceholderActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.setBackgroundColor(Palette.NAVY)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val mark = AppMarks.of(packageName)
        if (mark != null) {
            val tile = View(this).apply { background = AppMarkDrawable(context, mark, AppMarkShape.TILE) }
            column.addView(tile, LinearLayout.LayoutParams(dp(TILE), dp(TILE)))
            val name = AlamosText(this, TextRole.TITLE, Palette.WHITE).apply { text = mark.name }
            column.addView(
                name,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(Space.S16)
                },
            )
        }
        setContentView(column)
    }

    private companion object {
        const val TILE = 56
    }
}
