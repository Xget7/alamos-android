package app.alamos.ui.tokens

object AssistantColors {
    const val CANVAS = Palette.BLACK
    const val SURFACE = 0xff191919.toInt()
    const val GRAPHITE = 0xff232323.toInt()
    const val SECONDARY = 0xffb3b3b3.toInt()
    const val RECEIPT = 0xffaaaaaa.toInt()
    const val HAIRLINE = 0xff373737.toInt()
    const val ACTIVE = 0xff8badff.toInt()

    const val INK = Palette.WHITE

    const val BRAND = 0xff102a56.toInt()
    val prompt = Tone(BRAND, Palette.WHITE)
    val answer = Tone(CANVAS, INK)
    val quiet = Tone(GRAPHITE, INK)
    val card = Tone(SURFACE, INK)
    val selected = Tone(GRAPHITE, INK)
    val keyboardKey = Tone(0xff363638.toInt(), INK)
    val keyboardPressed = Tone(0xff555559.toInt(), INK)
    val primary = Tone(INK, CANVAS)
    val glass = Glass.solid(quiet)
}
