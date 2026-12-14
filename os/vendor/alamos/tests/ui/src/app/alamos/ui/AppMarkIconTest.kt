package app.alamos.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppMarkIconTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theCopyOfEachMarkIconDrawsTheSamePixels() {
        AppMarks.packages.forEach { name ->
            val icon = AppMarks.of(name)!!.adaptiveIcon(context)
            val state = icon.constantState
            assertNotNull(name, state)
            assertTrue(name, pixels(icon).sameAs(pixels(state!!.newDrawable())))
        }
    }

    private fun pixels(icon: Drawable): Bitmap =
        Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).also {
            icon.setBounds(0, 0, SIDE, SIDE)
            icon.draw(Canvas(it))
        }

    private companion object {
        const val SIDE = 168
    }
}
