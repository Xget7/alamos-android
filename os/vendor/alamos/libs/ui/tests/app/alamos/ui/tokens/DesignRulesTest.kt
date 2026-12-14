package app.alamos.ui.tokens

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesignRulesTest {
    private val textContrast = 4.5
    private val minTextSp = 11f
    private val minTargetDp = 48

    private val brightestWindow = over(Glow.peak, Palette.NAVY)
    private val yellowAndOrange = 20.0..70.0

    private val alamosTree = "os/vendor/alamos"
    private val sourceRoots = listOf("libs", "apps")
    private val sourceDirs = setOf("src", "platform")
    private val motionPrimitives = setOf("AlamosMotion.kt", "FrameLoop.kt")
    private val frameLoop = "FrameLoop.kt"
    private val notSprings = mapOf(
        "keyframes" to Regex("""\bKeyframe\b|\bPropertyValuesHolder\b"""),
        "an animator that is not a spring" to Regex("""\b(ObjectAnimator|TimeAnimator|AnimatorSet)\b|\bValueAnimator\s*(\(|\.of)"""),
        "a fixed duration" to Regex("""\bduration\s*=(?!=)|\bsetDuration\(|\brepeat(Count|Mode)\s*=(?!=)|\bsetRepeat(Count|Mode)\("""),
        "a tween curve" to Regex("""android\.view\.animation\.|\binterpolator\s*=(?!=)|\bsetInterpolator\("""),
    )
    private val viewAnimation = Regex("""\.animate\(\)\s*\.(alpha|scaleX|scaleY|translationX|translationY|translationZ|rotation|rotationX|rotationY|x|y|z)\w*\(""")
    private val springCall = ".spring("
    private val viewAnimationWithoutSpring = "a view animation with no spring"
    private val frameCallback = Regex("""\bChoreographer\b""")
    private val motionAdvice = "Move with spring(), SpringValue, Timeline or FrameLoop of AlamosMotion"
    private val frameAdvice = "Run frames through FrameLoop"

    @Test
    fun spacingIsOnThe4dpGridAndLayoutIsOnThe8dpGrid() {
        for (v in Space.scale) assertEquals(0, v % 4, "space $v")
        for (v in intArrayOf(Space.SCREEN_MARGIN, Space.INSIDE_GROUP, Space.BETWEEN_GROUPS)) {
            assertEquals(0, v % 8, "layout distance $v")
        }
    }

    @Test
    fun theGapBetweenGroupsIsLargerThanTheGapInsideAGroup() {
        assertTrue(Space.BETWEEN_GROUPS >= 2 * Space.INSIDE_GROUP)
    }

    @Test
    fun sizesAndRadiiAreOnThe4dpGrid() {
        for (v in Size.all) assertEquals(0, v % 4, "size $v")
        for (v in Radius.scale) assertEquals(0, v % 4, "radius $v")
    }

    @Test
    fun aControlIsAtLeastA48dpTarget() {
        assertTrue(Size.TOUCH_TARGET >= minTargetDp)
        assertTrue(Size.CONTROL >= minTargetDp)
        assertTrue(Size.COMPOSER >= minTargetDp)
    }

    @Test
    fun aButtonIsDrawnSmallerThanItsTargetAndOnTheGrid() {
        assertEquals(40, Size.BUTTON)
        assertEquals(0, (Size.CONTROL - Size.BUTTON) / 2 % 4)
    }

    @Test
    fun aButtonInACardHasTheRadiusOfTheCardMinusItsPadding() {
        assertEquals(Radius.R8, Radius.inner(Radius.R24, Space.S16))
    }

    @Test
    fun aNestedRadiusIsTheOuterRadiusMinusThePadding() {
        assertEquals(Radius.R16, Radius.inner(Radius.R24, Space.S8))
        assertEquals(0, Radius.inner(Radius.R8, Space.S16))
    }

    @Test
    fun textIsReadable() {
        for (role in TextRole.values()) {
            assertTrue(role.size >= minTextSp, "$role is smaller than 11sp")
            assertEquals(0f, role.line % 4f, "$role line height is off the 4dp grid")
            assertTrue(role.line > role.size, "$role has a line shorter than its text")
            assertTrue(role.weight >= 400, "$role is lighter than regular")
        }
    }

    @Test
    fun textOnItsFillHasAContrastOf4Point5() {
        for (tone in Tones.all) {
            val fill = over(tone.fill, brightestWindow)
            val ratio = contrast(tone.on, fill)
            assertTrue(ratio >= textContrast, "%08X on %08X is %.2f".format(tone.on, tone.fill, ratio))
        }
    }

    @Test
    fun textOnTheWindowHasAContrastOf4Point5OverTheBrightestGlow() {
        for (tone in listOf(Tones.window, Tones.windowSoft, Tones.windowSecondary, Tones.link)) {
            val ratio = contrast(tone.on, brightestWindow)
            assertTrue(ratio >= textContrast, "%08X on %08X is %.2f".format(tone.on, brightestWindow, ratio))
        }
    }

    @Test
    fun textOnWindowGlassHasAContrastOf4Point5OverTheBrightestGlow() {
        val style = Glass.onWindow
        for (surface in listOf(over(style.tintTop, brightestWindow), over(style.tintTop, style.solid))) {
            val ratio = contrast(style.on, surface)
            assertTrue(ratio >= textContrast, "%08X is %.2f".format(surface, ratio))
        }
    }

    @Test
    fun textOnGlassOverForeignContentHasAContrastOf4Point5InTheWorstCase() {
        for ((style, worst) in listOf(Glass.overDark to Palette.WHITE, Glass.overLight to Palette.BLACK)) {
            for (base in listOf(style.scrim, style.solid)) {
                val surface = over(style.tintTop, over(base, worst))
                val ratio = contrast(style.on, surface)
                assertTrue(ratio >= textContrast, "%08X on %08X is %.2f".format(style.on, surface, ratio))
            }
        }
    }

    @Test
    fun noAppColourIsYellowOrOrange() {
        for (color in AppColor.all) {
            val hue = hue(color)
            assertTrue(hue !in yellowAndOrange, "%08X has the hue %.0f".format(color, hue))
        }
    }

    @Test
    fun aKeyLabelHasAContrastOf4Point5OnItsKey() {
        for (tone in KeyTones.all) {
            val fill = over(tone.fill, KeyTones.PANEL)
            val ratio = contrast(tone.on, fill)
            assertTrue(ratio >= textContrast, "%08X on %08X is %.2f".format(tone.on, fill, ratio))
        }
    }

    @Test
    fun noKeyColourIsYellowOrOrange() {
        for (color in KeyTones.all.map { it.fill } + KeyTones.PANEL) {
            val hue = hue(color)
            assertTrue(hue !in yellowAndOrange, "%08X has the hue %.0f".format(color, hue))
        }
    }

    @Test
    fun aRowThatEntersAboveOtherRowsStartsAfterTheyMovedMoreThanHalfAway() {
        assertTrue(Motion.medium.progress(Motion.MAKE_ROOM_MS.toFloat()) > 0.6f)
    }

    @Test
    fun aSpringTakes100To500Ms() {
        for (spring in Motion.springs) assertTrue(spring.durationMs in 100..500, "${spring.durationMs} ms")
    }

    @Test
    fun everyMotionOfTheAlamosUiIsASpring() {
        val found = alamosSources().filter { it.name !in motionPrimitives }.flatMap { file ->
            statements(file).flatMap { (line, text) ->
                val kinds = notSprings.filterValues { it.containsMatchIn(text) }.keys +
                    listOfNotNull(viewAnimationWithoutSpring.takeIf { viewAnimation.containsMatchIn(text) && springCall !in text })
                kinds.map { "${shortPath(file)}:$line $it" }
            }
        }
        assertTrue(found.isEmpty(), (listOf(motionAdvice) + found).joinToString("\n"))
    }

    @Test
    fun oneFrameLoopDrivesEveryFrame() {
        val found = alamosSources().filter { it.name != frameLoop }.flatMap { file ->
            statements(file).filter { (_, text) -> frameCallback.containsMatchIn(text) }.map { (line, _) -> "${shortPath(file)}:$line" }
        }
        assertTrue(found.isEmpty(), (listOf(frameAdvice) + found).joinToString("\n"))
    }

    private fun alamosSources(): List<File> {
        val root = repoRoot()
        val files = sourceRoots.flatMap { group ->
            File(root, "$alamosTree/$group").listFiles().orEmpty().flatMap { module ->
                sourceDirs.map { File(module, it) }.filter { it.isDirectory }.flatMap { dir ->
                    dir.walk().filter { it.isFile && it.extension == "kt" }.map { it.relativeTo(root) }.toList()
                }
            }
        }
        assertTrue(files.isNotEmpty(), "no AlamOS sources under $root")
        return files.map { File(root, it.path) }
    }

    private fun repoRoot(): File {
        val starts = listOf(File(System.getProperty("user.dir")), File(javaClass.protectionDomain.codeSource.location.toURI()))
        return starts.firstNotNullOfOrNull { start ->
            generateSequence(start.absoluteFile) { it.parentFile }.firstOrNull { File(it, alamosTree).isDirectory }
        } ?: error("no $alamosTree above ${starts.joinToString()}")
    }

    private fun shortPath(file: File) = file.relativeTo(repoRoot()).path

    private fun statements(file: File): List<Pair<Int, String>> {
        val out = mutableListOf<Pair<Int, String>>()
        file.readLines().forEachIndexed { index, line ->
            val text = line.trim()
            if (text.startsWith(".") && out.isNotEmpty()) {
                val (start, before) = out.removeAt(out.lastIndex)
                out += start to before + text
            } else {
                out += index + 1 to text
            }
        }
        return out
    }

    private fun hue(color: Int): Double {
        val r = (color shr 16 and 0xFF) / 255.0
        val g = (color shr 8 and 0xFF) / 255.0
        val b = (color and 0xFF) / 255.0
        val max = maxOf(r, g, b)
        val range = max - minOf(r, g, b)
        if (range == 0.0) return 0.0
        val sector = when (max) {
            r -> ((g - b) / range).mod(6.0)
            g -> (b - r) / range + 2
            else -> (r - g) / range + 4
        }
        return sector * 60
    }
}
