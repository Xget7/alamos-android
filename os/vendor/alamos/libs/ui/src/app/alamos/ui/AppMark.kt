package app.alamos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import app.alamos.ui.tokens.Palette
import app.alamos.ui.tokens.Tone
import app.alamos.ui.tokens.Tones

class AppMark(val icon: AlamosIcon, val name: String, val tone: Tone)

enum class AppMarkShape(val glyphShare: Float, val cornerShare: Float) {
    CIRCLE(20f / 36, 0.5f),
    TILE(48f / 56, 16f / 56),
}

object AppMarks {
    const val ALAMOS = "app.alamos.agent"
    const val MAIL = "app.alamos.mail"
    const val CALENDAR = "app.alamos.calendar"
    const val NOTES = "app.alamos.notes"
    const val CAMERA = "org.lineageos.aperture"
    const val PHOTOS = "org.lineageos.glimpse"
    const val BROWSER = "org.lineageos.jelly"
    const val FILES = "com.android.documentsui"
    const val CONTACTS = "com.android.contacts"

    private const val ALAMOS_NAME = "Alamos"
    private const val MAIL_NAME = "Mail"
    private const val CALENDAR_NAME = "Calendar"
    private const val NOTES_NAME = "Notes"
    private const val CAMERA_NAME = "Camera"
    private const val PHOTOS_NAME = "Photos"
    private const val BROWSER_NAME = "Browser"
    private const val FILES_NAME = "Files"
    private const val CONTACTS_NAME = "Contacts"

    private fun tile(background: Int, foreground: Int = Palette.WHITE) = Tone(background, foreground)
    private val marks = mapOf(
        ALAMOS to AppMark(AlamosIcon.VOICE, ALAMOS_NAME, Tones.ink),
        MAIL to AppMark(AlamosIcon.MAIL, MAIL_NAME, tile(0xFF2476D9.toInt())),
        CALENDAR to AppMark(AlamosIcon.CALENDAR, CALENDAR_NAME, tile(0xFFFFFCF7.toInt())),
        NOTES to AppMark(AlamosIcon.NOTES, NOTES_NAME, tile(0xFFFDFBF0.toInt())),
        CAMERA to AppMark(AlamosIcon.CAMERA, CAMERA_NAME, tile(0xFFCFD4D6.toInt())),
        PHOTOS to AppMark(AlamosIcon.PHOTOS, PHOTOS_NAME, tile(0xFFFFFDFB.toInt())),
        BROWSER to AppMark(AlamosIcon.BROWSER, BROWSER_NAME, tile(0xFFEFF8FD.toInt())),
        FILES to AppMark(AlamosIcon.FILES, FILES_NAME, tile(0xFFF1F7FA.toInt())),
        CONTACTS to AppMark(AlamosIcon.PERSON, CONTACTS_NAME, tile(0xFF738677.toInt())),
    )

    val packages: Set<String> get() = marks.keys

    fun of(packageName: String): AppMark? = marks[packageName]
}

class AppMarkDrawable(context: Context, private val mark: AppMark, private val shape: AppMarkShape) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mark.tone.fill }
    private val glyph = IconShape(context)
    private val artwork = AppArtwork(mark.icon)

    override fun onBoundsChange(bounds: Rect) {
        glyph.traceAt(mark.icon, bounds.exactCenterX(), bounds.exactCenterY(), bounds.width() * shape.glyphShare)
    }

    override fun draw(canvas: Canvas) {
        val corner = bounds.width() * shape.cornerShare
        canvas.drawRoundRect(
            bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), corner, corner, fill,
        )
        if (!artwork.draw(canvas, bounds.exactCenterX(), bounds.exactCenterY(), bounds.width() * shape.glyphShare, fill.alpha)) {
            glyph.draw(canvas, (mark.tone.on and 0x00FFFFFF) or (fill.alpha shl 24))
        }
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(filter: ColorFilter?) {
        fill.colorFilter = filter
        invalidateSelf()
    }

    @Deprecated("Deprecated in the platform")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

fun AppMark.adaptiveIcon(context: Context): AdaptiveIconDrawable =
    AdaptiveIconDrawable(ColorDrawable(tone.fill), AppGlyphDrawable(context, this))

private class AppGlyphDrawable(private val context: Context, private val mark: AppMark) : Drawable() {
    private val glyph = IconShape(context)
    private val artwork = AppArtwork(mark.icon)
    private var alpha = OPAQUE

    override fun onBoundsChange(bounds: Rect) {
        val shown = bounds.width() * AdaptiveIconDrawable.getExtraInsetFraction().let { 1f / (1f + 2f * it) }
        glyph.traceAt(mark.icon, bounds.exactCenterX(), bounds.exactCenterY(), shown * AppMarkShape.TILE.glyphShare)
    }

    override fun draw(canvas: Canvas) {
        val size = bounds.width() / (1f + 2f * AdaptiveIconDrawable.getExtraInsetFraction()) * AppMarkShape.TILE.glyphShare
        if (!artwork.draw(canvas, bounds.exactCenterX(), bounds.exactCenterY(), size, alpha)) {
            glyph.draw(canvas, (mark.tone.on and 0x00FFFFFF) or (alpha shl 24))
        }
    }

    override fun setAlpha(alpha: Int) {
        this.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in the platform")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getConstantState(): Drawable.ConstantState = State(context, mark)

    private class State(private val context: Context, private val mark: AppMark) : Drawable.ConstantState() {
        override fun newDrawable(): Drawable = AppGlyphDrawable(context, mark)

        override fun getChangingConfigurations(): Int = 0
    }

    private companion object {
        const val OPAQUE = 255
    }
}
