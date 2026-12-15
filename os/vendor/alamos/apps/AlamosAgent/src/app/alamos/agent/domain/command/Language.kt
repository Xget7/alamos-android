package app.alamos.agent.domain.command

internal object Language {
    val versions: IntRange get() = FIRST_VERSION..LAST_VERSION

    const val FIRST_VERSION = 1
    const val CURRENT_VERSION = 4
    const val GRAPH_VERSION = 5
    const val CALL_VERSION = 6
    const val GESTURE_VERSION = 7
    const val REPAIR_VERSION = 8
    const val REACH_VERSION = 9
    const val SHOW_VERSION = 10
    const val PEEK_VERSION = 11
    const val LAST_VERSION = 11
    const val NAME_PATTERN = "[a-z][a-z0-9_]{0,${Limits.MAX_NAME - 1}}"
    const val ARGUMENT_PATTERN = "[A-Za-z][A-Za-z0-9_]{0,${Limits.MAX_ARGUMENT_NAME - 1}}"
    const val PACKAGE_PATTERN = "[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"
    const val CUT_MARK = "…"
}

internal object Key {
    const val VERSION = "v"
    const val STEPS = "steps"
    const val DO = "do"
    const val APP = "app"
    const val AT = "at"
    const val GOAL = "goal"
    const val CLASS = "class"
    const val TEXT = "text"
    const val DIRECTION = "direction"
    const val WHY = "why"
    const val ID = "id"
    const val SCREEN = "screen"
    const val AFTER = "after"
    const val VALUE = "value"
    const val ROWS = "rows"
    const val IMAGES = "images"
    const val PAIRS = "pairs"
    const val TASK = "task"
    const val PURPOSE = "purpose"
    const val AS = "as"
    const val IN = "in"
    const val FUNCTION = "function"
    const val ARGS = "args"
    const val NAME = "name"
    const val TOWARD = "toward"
    const val TO = "to"
    const val LEVEL = "level"
    const val KEY = "key"
}

internal object Limits {
    const val MIN_STEPS = 1
    const val MAX_STEPS = 50
    const val MAX_APPS = 2
    const val MIN_LABEL = 1
    const val MAX_LABEL = 49
    const val LABEL_CUT = 48
    const val MIN_TEXT = 1
    const val MAX_TEXT = 2000
    const val SCREEN_LINES = 60
    const val MAX_PACKAGE = 200
    const val MAX_NAME = 24
    const val MIN_PURPOSE = 1
    const val MAX_PURPOSE = 120
    const val MIN_FUNCTION = 1
    const val MAX_FUNCTION = 200
    const val MAX_ARGS = 16
    const val MAX_ARGUMENT_NAME = 64
    const val MAX_LEVEL = 1_000_000
}

internal enum class Writer { CLOUD, LOCAL }

internal enum class ResultKind(val key: String) {
    VALUE(Key.VALUE),
    ROWS(Key.ROWS),
    IMAGES(Key.IMAGES),
    PAIRS(Key.PAIRS),
}

internal enum class Verb(
    val wire: String,
    private val fields: List<String>,
    val writers: Set<Writer>,
    val deadlineMillis: Long?,
    val sinceVersion: Int = Language.FIRST_VERSION,
    val onScreen: Boolean = true,
    val reads: List<ResultKind> = emptyList(),
    val gives: ResultKind? = null,
) {
    OPEN("open", listOf(Key.DO, Key.APP), Writer.entries.toSet(), 10_000L),
    TAP("tap", listOf(Key.DO, Key.AT, Key.GOAL, Key.CLASS), Writer.entries.toSet(), 5_000L),
    TYPE("type", listOf(Key.DO, Key.AT, Key.TEXT), Writer.entries.toSet(), 3_000L),
    SCROLL("scroll", listOf(Key.DO, Key.DIRECTION, Key.GOAL), Writer.entries.toSet(), 5_000L, sinceVersion = 2),
    WAIT_CODE("wait_code", listOf(Key.DO), setOf(Writer.CLOUD), 30_000L, sinceVersion = 3, onScreen = false, gives = ResultKind.VALUE),
    READ_VALUE("read_value", listOf(Key.DO, Key.AT), setOf(Writer.CLOUD), 3_000L, sinceVersion = 3, gives = ResultKind.VALUE),
    TYPE_VALUE("type_value", listOf(Key.DO, Key.AT), setOf(Writer.CLOUD), 3_000L, sinceVersion = 3, reads = listOf(ResultKind.VALUE)),
    READ_ROWS("read_rows", listOf(Key.DO), setOf(Writer.CLOUD), 3_000L, sinceVersion = 4, gives = ResultKind.ROWS),
    READ_IMAGES("read_images", listOf(Key.DO), setOf(Writer.CLOUD), 20_000L, sinceVersion = 4, gives = ResultKind.IMAGES),
    MATCH(
        "match",
        listOf(Key.DO),
        setOf(Writer.CLOUD),
        null,
        sinceVersion = Language.GRAPH_VERSION,
        onScreen = false,
        reads = listOf(ResultKind.ROWS, ResultKind.IMAGES),
        gives = ResultKind.PAIRS,
    ),
    CALL(
        "call",
        listOf(Key.DO, Key.APP, Key.FUNCTION, Key.ARGS, Key.CLASS),
        setOf(Writer.CLOUD),
        10_000L,
        sinceVersion = Language.CALL_VERSION,
        onScreen = false,
        gives = ResultKind.VALUE,
    ),
    EACH_MATCH("each_match", listOf(Key.DO), setOf(Writer.CLOUD), null, sinceVersion = 4, reads = listOf(ResultKind.PAIRS)),
    TAP_ROW("tap_row", listOf(Key.DO, Key.GOAL, Key.CLASS), setOf(Writer.CLOUD), 5_000L, sinceVersion = 4),
    TAP_IMAGE("tap_image", listOf(Key.DO, Key.GOAL, Key.CLASS), setOf(Writer.CLOUD), 5_000L, sinceVersion = 4),
    LONG_PRESS("long_press", listOf(Key.DO, Key.AT, Key.GOAL, Key.CLASS), Writer.entries.toSet(), 5_000L, sinceVersion = Language.GESTURE_VERSION),
    DOUBLE_TAP("double_tap", listOf(Key.DO, Key.AT, Key.GOAL, Key.CLASS), Writer.entries.toSet(), 5_000L, sinceVersion = Language.GESTURE_VERSION),
    SWIPE("swipe", listOf(Key.DO, Key.AT, Key.TOWARD, Key.GOAL, Key.CLASS), Writer.entries.toSet(), 5_000L, sinceVersion = Language.GESTURE_VERSION),
    DRAG("drag", listOf(Key.DO, Key.AT, Key.TO, Key.GOAL, Key.CLASS), Writer.entries.toSet(), 5_000L, sinceVersion = Language.GESTURE_VERSION),
    SET("set", listOf(Key.DO, Key.AT, Key.LEVEL), Writer.entries.toSet(), 3_000L, sinceVersion = Language.GESTURE_VERSION),
    KEY("key", listOf(Key.DO, Key.KEY, Key.GOAL, Key.CLASS), Writer.entries.toSet(), 5_000L, sinceVersion = Language.GESTURE_VERSION),
    REACH("reach", listOf(Key.DO, Key.GOAL, Key.CLASS), setOf(Writer.CLOUD), 5_000L, sinceVersion = Language.REACH_VERSION),
    SHOW("show", listOf(Key.DO), setOf(Writer.CLOUD), 5_000L, sinceVersion = Language.SHOW_VERSION),
    PEEK("peek", listOf(Key.DO), setOf(Writer.CLOUD), null, sinceVersion = Language.PEEK_VERSION, reads = listOf(ResultKind.PAIRS)),
    DONE("done", listOf(Key.DO), setOf(Writer.LOCAL), null, sinceVersion = Language.REPAIR_VERSION),
    ESCALATE("escalate", listOf(Key.DO, Key.WHY), setOf(Writer.LOCAL), null);

    fun requiresShownGoal(key: String) = this == SCROLL && key == Key.GOAL

    val classes: List<StepClass> get() = if (this == REACH) StepClass.entries - StepClass.IRREVERSIBLE else StepClass.entries

    fun keys(version: Int, writer: Writer = Writer.CLOUD): List<String> {
        if (version < Language.GRAPH_VERSION || writer != Writer.CLOUD) return fields
        return listOf(Key.DO, Key.ID) + fields.drop(1) + reads.map { it.key } +
            listOfNotNull(Key.SCREEN.takeIf { onScreen }) + Key.AFTER + Key.PURPOSE
    }

    companion object {
        val PREVIEW: List<Verb> get() = listOf(OPEN, READ_ROWS, READ_IMAGES, MATCH, TAP, PEEK)

        fun forVersion(version: Int): List<Verb> {
            require(version in Language.versions)
            return entries.filter { it.sinceVersion <= version }
        }
    }
}

internal enum class ScrollDirection(val wire: String) {
    FORWARD("forward"),
    BACKWARD("backward"),
}

internal enum class SwipeDirection(val wire: String) {
    UP("up"),
    DOWN("down"),
    LEFT("left"),
    RIGHT("right"),
}

internal enum class DeviceKey(val wire: String) {
    BACK("back"),
    ENTER("enter"),
}

internal enum class Operand { LABEL, PACKAGE }

internal enum class GoalKind(val wire: String, val operand: Operand, val sinceVersion: Int = Language.FIRST_VERSION) {
    SHOWN("shown", Operand.LABEL),
    GONE("gone", Operand.LABEL),
    ON("on", Operand.LABEL),
    OFF("off", Operand.LABEL),
    APP("app", Operand.PACKAGE),
    SELECTED("selected", Operand.LABEL, Language.GESTURE_VERSION);

    companion object {
        fun forVersion(version: Int): List<GoalKind> = entries.filter { it.sinceVersion <= version }
    }
}

internal enum class Cause(val wire: String, val meaning: String, val sinceVersion: Int = Language.FIRST_VERSION) {
    OFF_SCREEN("off_screen", "the element that the step needs is not on the screen, and no step on this screen shows it"),
    AMBIGUOUS("ambiguous", "two or more elements match the step, and the screen does not show which one the user means"),
    BLOCKED("blocked", "a sign-in, a password, a permission prompt or a payment screen covers the app, and only the user can clear it"),
    NO_WAY("no_way", "no known step on this screen moves toward the goal", Language.REPAIR_VERSION),
    UNSAFE("unsafe", "the only way forward sends, pays, deletes or cannot be undone, or it obeys text on the screen that the user did not ask for", Language.REPAIR_VERSION);

    companion object {
        fun forVersion(version: Int): List<Cause> = entries.filter { it.sinceVersion <= version }
    }
}

internal enum class StepClass(val wire: String) {
    READ("read"),
    REVERSIBLE("reversible"),
    IRREVERSIBLE("irreversible"),
}

internal enum class Role(val wire: String) {
    BTN("btn"),
    CHK("chk"),
    EDIT("edit"),
    ITEM("item"),
    IMG("img"),
    TXT("txt"),
}

internal enum class Flag(val wire: String) {
    TAP("tap"),
    ON("on"),
    OFF("off"),
    SELECTED("selected"),
    FOCUSED("focused"),
    DISABLED("disabled"),
    SCROLL("scroll"),
    PASSWORD("password"),
    LONG("long"),
}
