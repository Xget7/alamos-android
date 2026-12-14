package app.alamos.ui.tokens

object Space {
    const val S4 = 4
    const val S8 = 8
    const val S12 = 12
    const val S16 = 16
    const val S24 = 24
    const val S32 = 32
    const val S48 = 48
    const val S64 = 64

    val scale = intArrayOf(S4, S8, S12, S16, S24, S32, S48, S64)

    const val SCREEN_MARGIN = S16
    const val INSIDE_GROUP = S8
    const val BETWEEN_GROUPS = S24
}

object Size {
    const val TOUCH_TARGET = 48
    const val CONTROL = 48
    const val BUTTON = 40
    const val COMPOSER = 56
    const val BAR = 56
    const val BAR_ROW = 44
    const val BAR_PILL = 56
    const val PILL = 48
    const val ROUND = 40
    const val BAR_ITEM = 40
    const val ROUND_SMALL = 32
    const val CHIP = 24
    const val ICON_PILL = 24
    const val ICON_LARGE = 24
    const val ICON = 20
    const val ICON_SMALL = 16
    const val DOT = 8
    const val STROKE = 2
    const val HAIRLINE = 1

    val all = intArrayOf(
        TOUCH_TARGET, CONTROL, BUTTON, COMPOSER, BAR, BAR_ROW, BAR_PILL, PILL, ROUND, BAR_ITEM, ROUND_SMALL, CHIP, ICON_PILL, ICON_LARGE, ICON, ICON_SMALL, DOT,
    )
}

object Radius {
    const val R8 = 8
    const val R12 = 12
    const val R16 = 16
    const val R24 = 24
    const val R28 = 28

    const val FULL = 1000

    val scale = intArrayOf(R8, R12, R16, R24, R28)

    fun inner(outerDp: Int, paddingDp: Int) = (outerDp - paddingDp).coerceAtLeast(0)
}

enum class TextRole(val size: Float, val line: Float, val weight: Int, val tracking: Float) {
    DISPLAY(76f, 80f, 600, -0.04f),
    HERO(52f, 56f, 800, -0.04f),
    NUMERAL(34f, 40f, 800, -0.03f),
    TITLE(22f, 28f, 800, -0.02f),
    GREETING(22f, 28f, 500, -0.02f),
    SUBTITLE(19f, 28f, 650, -0.01f),
    PROSE(16f, 24f, 450, 0f),
    BODY(17f, 24f, 600, 0f),
    LABEL(15f, 20f, 700, 0f),
    CAPTION(13f, 16f, 700, 0.01f),
    ACTIVITY(14f, 20f, 450, 0f),
    STATUS(15f, 20f, 500, 0f),
    RECEIPT(12f, 16f, 450, 0.01f),
    KEY(22f, 28f, 500, 0f),
    KEY_PREVIEW(34f, 40f, 500, 0f),
    KEY_LAYER(15f, 20f, 600, 0f),
}

object Palette {
    const val BLUE = 0xFF1F5FFF.toInt()
    const val SKY = 0xFF7DB4FF.toInt()
    const val NAVY = 0xFF05070F.toInt()
    const val NAVY_RAISED = 0xFF0D1A3D.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val MIST = 0xFFC9D2E6.toInt()
    const val MUTE = 0xFF9AA3B8.toInt()
    const val BLACK = 0xFF000000.toInt()
    const val CLOUD = 0xFFE9E9EE.toInt()
    const val LINE = 0x21FFFFFF
    const val INK = 0xFF191A18.toInt()
    const val FOG = 0xFFF0F0F0.toInt()
    const val STONE = 0xFFE2E2E2.toInt()
    const val PEBBLE = 0xFFCECECE.toInt()
    const val RULE = 0x1F000000

    fun soft(color: Int): Int = (color and 0x00FFFFFF) or (0x29 shl 24)

    fun secondary(color: Int): Int = (color and 0x00FFFFFF) or (0xA3 shl 24)
}

object Role {
    const val BACKGROUND = 0xFFFFFFFF.toInt()
    const val GROUPED = 0xFFF2F2F7.toInt()
    const val FILL = 0xFFE9E9EE.toInt()
    const val SEPARATOR = 0xFFD9D9DE.toInt()
    const val LABEL = 0xFF191A18.toInt()
    const val SECONDARY_LABEL = 0xFF656662.toInt()
    const val TERTIARY_LABEL = 0xFF4A4B47.toInt()
    const val TINT = 0xFF000000.toInt()
    const val ON_TINT = 0xFFFFFFFF.toInt()
    const val TINT_RAISED = 0xFF2C2C2E.toInt()
    const val TINT_SOFT = 0xFF636366.toInt()
    const val TINT_QUIET = 0xFF8E8E93.toInt()
}

object AppColor {
    const val MAIL = 0xFF0A84FF.toInt()
    const val CALENDAR = 0xFFFF453A.toInt()
    const val CAMERA = 0xFF3A3A3C.toInt()
    const val PHOTOS = 0xFFFF375F.toInt()
    const val BROWSER = 0xFF5E5CE6.toInt()
    const val FILES = 0xFF30B0C7.toInt()

    val all = intArrayOf(MAIL, CALENDAR, CAMERA, PHOTOS, BROWSER, FILES)
}

class Tone(val fill: Int, val on: Int)

object Tones {
    val window = Tone(Palette.NAVY, Palette.WHITE)
    val windowSoft = Tone(Palette.NAVY, Palette.MIST)
    val windowSecondary = Tone(Palette.NAVY, Palette.MUTE)
    val link = Tone(Palette.NAVY, Palette.SKY)
    val user = Tone(Palette.BLUE, Palette.WHITE)

    val inverse = Tone(Palette.WHITE, Palette.BLACK)

    val inverseOnLight = Tone(Palette.BLACK, Palette.WHITE)

    val raisedOnLight = Tone(Palette.CLOUD, Palette.BLACK)

    val quiet = Tone(0x1FFFFFFF, Palette.WHITE)

    val ink = Tone(Palette.INK, Palette.WHITE)

    val all = listOf(window, windowSoft, windowSecondary, link, user, inverse, inverseOnLight, raisedOnLight, quiet, ink)
}

class HomeInk(val clock: Int, val date: Int, val label: Int)

object HomeInks {
    val onLight = HomeInk(clock = Palette.INK, date = 0xFF535350.toInt(), label = Palette.INK)
    val onDark = HomeInk(clock = Palette.WHITE, date = Palette.WHITE, label = Palette.WHITE)

    fun matching(themeText: Int): HomeInk =
        if (contrast(themeText, Palette.WHITE) > contrast(themeText, Palette.BLACK)) onLight else onDark
}

object KeyTones {
    const val PANEL = Palette.WHITE
    const val EDGE = Palette.RULE

    val letter = Tone(Palette.FOG, Palette.INK)
    val function = Tone(Palette.STONE, Palette.INK)
    val enter = Tones.ink
    val selected = Tones.ink
    val pressed = Tone(Palette.PEBBLE, Palette.INK)

    val all = listOf(letter, function, enter, selected, pressed)
}

object Night {
    const val LIGHT = 0xFFFFFFFF.toInt()
}

object Glow {
    const val COLOR = Palette.BLUE
    const val CORE_ALPHA = 0.62f

    const val RUNNING = 0.8f
    const val IDLE = 0.5f
    const val STOPPED = 0.14f

    const val WIDTH_SHARE = 0.9f

    val peak = (COLOR and 0x00FFFFFF) or ((CORE_ALPHA * RUNNING * 255).toInt() shl 24)
}

class GlassRim(val widthDp: Int, val bendDp: Int, val gain: Float, val lift: Float, val saturation: Float)

class GlassShadow(val color: Int, val elevationDp: Int)

class GlassStyle(
    val blurDp: Int,
    val saturation: Float,
    val tintTop: Int,
    val tintBottom: Int,
    val scrim: Int,
    val solid: Int,
    val on: Int,
    val rim: GlassRim? = null,
    val shadow: GlassShadow? = null,
    val glow: Int = Feedback.GLOW,
)

object Glass {
    val rim = GlassRim(widthDp = 3, bendDp = 6, gain = 1.6f, lift = 0.5f, saturation = 1.8f)

    val onWindow = GlassStyle(
        blurDp = 24,
        saturation = 1.6f,
        tintTop = 0x33FFFFFF,
        tintBottom = 0x14FFFFFF,
        scrim = 0x00000000,
        solid = Palette.NAVY_RAISED,
        on = Palette.WHITE,
        rim = rim,
    )

    val overDark = GlassStyle(
        blurDp = 24,
        saturation = 1f,
        tintTop = 0x1FFFFFFF,
        tintBottom = 0x0AFFFFFF,
        scrim = 0xA605070F.toInt(),
        solid = 0xF205070F.toInt(),
        on = Palette.WHITE,
    )

    val overLight = GlassStyle(
        blurDp = 24,
        saturation = 1f,
        tintTop = 0x14000000,
        tintBottom = 0x0F000000,
        scrim = 0xB3FFFFFF.toInt(),
        solid = 0xF2FFFFFF.toInt(),
        on = Palette.BLACK,
    )

    fun solid(tone: Tone) = GlassStyle(
        blurDp = 0,
        saturation = 1f,
        tintTop = 0,
        tintBottom = 0,
        scrim = tone.fill,
        solid = tone.fill,
        on = tone.on,
    )
}

object Motion {
    val press = Spring(250)
    val release = Spring(450)
    val fade = Spring(250)
    val small = Spring(350)
    val medium = Spring(450)
    val large = Spring(500)

    val springs = listOf(press, release, fade, small, medium, large)

    const val FADED = 0.05f

    const val STEP_LIGHT_MS = 2400

    const val STAGGER = 40
    const val STAGGER_ITEMS = 4
    const val MAKE_ROOM_MS = STAGGER * STAGGER_ITEMS

    const val ENTER_DROP = Space.S8
    const val RECEIPT_DROP = Space.S4

    const val SESSION_RISE = Space.S24
    const val SESSION_LEAVE = Space.S16
    const val SESSION_START_ALPHA = 0.55f

    val shimmer = Sweep(1800)

    val work = Sweep(1350, 1450)
}

object Feedback {
    const val PRESSED_SCALE = 0.96f
    const val LIQUID_SCALE = 1.04f
    const val GLOW = 0x33FFFFFF
    const val GLOW_ON_LIGHT = 0x29000000
    const val GLOW_REACH = 0.9f

    const val PRESSED_ALPHA = 0.7f
    const val DISABLED_ALPHA = 0.4f
}

object Bubble {
    const val WIDTH_SHARE = 0.86f
    const val PAD_ACROSS = Space.S16
    const val PAD_DOWN = Space.S12
    const val TAIL = 6f
}
