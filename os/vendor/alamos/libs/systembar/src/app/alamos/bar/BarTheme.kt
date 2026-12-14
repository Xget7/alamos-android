package app.alamos.bar

import app.alamos.ui.tokens.Feedback
import app.alamos.ui.tokens.Glass
import app.alamos.ui.tokens.GlassRim
import app.alamos.ui.tokens.GlassShadow
import app.alamos.ui.tokens.GlassStyle
import app.alamos.ui.tokens.Palette
import app.alamos.ui.tokens.Tone
import app.alamos.ui.tokens.Tones

class BarTheme(val item: GlassStyle, val strong: GlassStyle, val blurs: Boolean)

object BarThemes {
    const val DARK_ITEM = 0xB3FFFFFF.toInt()
    const val LIGHT_ITEM = 0xE6FFFFFF.toInt()
    const val TINT_TOP = 0x1A000000
    const val TINT_BOTTOM = 0x14000000
    const val INK = Palette.INK
    const val TRACK = Palette.RULE

    private val rim = GlassRim(widthDp = 3, bendDp = 6, gain = 1.2f, lift = 0.16f, saturation = 2f)
    private val shadow = GlassShadow(color = 0x33000000, elevationDp = 2)

    private val darkItem = item(DARK_ITEM)
    private val lightItem = item(LIGHT_ITEM)

    val strong = Glass.solid(Tones.ink)
    val onLight = Tone(0xe6ededed.toInt(), 0xff202124.toInt())
    val onDark = Tone(0xe6333333.toInt(), 0xfffafafa.toInt())
    private val lightControl = Glass.solid(onLight)
    private val darkControl = Glass.solid(onDark)
    fun control(light: Boolean) = if (light) lightControl else darkControl
    val appIcon = Glass.solid(Tone(0, Palette.WHITE))

    val inner = GlassStyle(
        blurDp = 0,
        saturation = 1f,
        tintTop = 0,
        tintBottom = 0,
        scrim = TRACK,
        solid = TRACK,
        on = INK,
        glow = Feedback.GLOW_ON_LIGHT,
    )

    val dark = at(0f)
    val light = at(1f)

    fun at(lightness: Float): BarTheme {
        val t = lightness.coerceIn(0f, 1f)
        return BarTheme(item = mix(darkItem, lightItem, t), strong = strong, blurs = true)
    }

    private fun item(fill: Int) = GlassStyle(
        blurDp = 24,
        saturation = 1.6f,
        tintTop = TINT_TOP,
        tintBottom = TINT_BOTTOM,
        scrim = fill,
        solid = fill,
        on = INK,
        rim = rim,
        shadow = shadow,
        glow = Feedback.GLOW_ON_LIGHT,
    )

    private fun mix(a: GlassStyle, b: GlassStyle, t: Float) = if (t <= 0f) a else if (t >= 1f) b else GlassStyle(
        blurDp = a.blurDp,
        saturation = a.saturation,
        tintTop = mix(a.tintTop, b.tintTop, t),
        tintBottom = mix(a.tintBottom, b.tintBottom, t),
        scrim = mix(a.scrim, b.scrim, t),
        solid = mix(a.solid, b.solid, t),
        on = mix(a.on, b.on, t),
        rim = mix(a.rim, b.rim, t),
        shadow = mix(a.shadow, b.shadow, t),
        glow = mix(a.glow, b.glow, t),
    )

    private fun mix(a: GlassRim?, b: GlassRim?, t: Float): GlassRim? = if (a == null || b == null) b else GlassRim(
        widthDp = b.widthDp,
        bendDp = b.bendDp,
        gain = mix(a.gain, b.gain, t),
        lift = mix(a.lift, b.lift, t),
        saturation = mix(a.saturation, b.saturation, t),
    )

    private fun mix(a: GlassShadow?, b: GlassShadow?, t: Float): GlassShadow? =
        if (a == null || b == null) b else GlassShadow(mix(a.color, b.color, t), b.elevationDp)
}

fun mix(from: Int, to: Int, t: Float): Int {
    fun channel(shift: Int): Int {
        val a = (from ushr shift) and 0xFF
        val b = (to ushr shift) and 0xFF
        return (a + (b - a) * t + 0.5f).toInt().coerceIn(0, 0xFF) shl shift
    }
    return channel(24) or channel(16) or channel(8) or channel(0)
}

fun mix(from: Float, to: Float, t: Float): Float = from + (to - from) * t
