package app.alamos.agent.domain.command

internal object CheckText {
    const val PLAN = "plan"

    const val NEEDS_PLAN = ": needs an object with ${Key.VERSION} and ${Key.STEPS}."
    val NEEDS_VERSION = ": use a supported language version (${Language.versions.joinToString()})."
    const val NEEDS_STEPS = ": needs a list of ${Limits.MIN_STEPS} to ${Limits.MAX_STEPS} steps."
    const val NEEDS_OBJECT = ": needs an object."
    const val UNKNOWN_VERB = ": unknown verb "
    const val LOCAL_ONLY = ": only the local model writes "
    const val UNKNOWN_KEY = ": unknown key "
    const val KEYS = ". Keys: "
    const val NEEDS_PACKAGE = ": needs a package name, such as com.android.settings."
    const val NOT_INSTALLED = " is not installed, or resolve_apps did not return it for this request."
    const val TOO_MANY_APPS = ": a plan opens at most ${Limits.MAX_APPS} apps."
    const val NEEDS_AT = ": needs an element number or a label."
    const val NEEDS_LABEL = ": needs a label of ${Limits.MIN_LABEL} to ${Limits.MAX_LABEL} characters after cleaning."
    const val NO_SCREEN = ": an element number needs a screen block; use the label."
    const val NUMBER_FIRST_STEP = ": an element number is valid in the first step only; use the label."
    const val NEEDS_NUMBER = ": needs an element number from 1 to "
    const val NEEDS_TEXT = ": needs text of ${Limits.MIN_TEXT} to ${Limits.MAX_TEXT} characters."
    const val NEEDS_CLASS = ": needs read, reversible or irreversible."
    val REACH_CLASS = Verb.REACH.classes.joinToString(" or ", ": needs ", ". Write a step that cannot be undone as its own step after the reach step.") { it.wire }
    const val SHOW_LAST = ": show is the last step of the plan. It gives the app to the user, so no step can follow it."
    const val PEEK_LAST = ": peek is the last step of the plan. Write the steps that change the app in the next task."
    val PEEK_READ_ONLY = Verb.PREVIEW.dropLast(1).joinToString(", ", ": a plan with peek has only ", " and ${Verb.PREVIEW.last().wire} steps, each of the class read.") { it.wire }
    const val REACH_ALONE = ": a plan with wait_code has no reach step, and in a plan with each_match a reach step comes after each_match."
    const val SHOWS_TARGET = ": shows the target of the tap, so it holds before the tap and the step is skipped. Name a label that only the next screen shows."
    const val ORDER_OR_PAY_REFUSED = ": this plan cannot have a step that orders or pays."

    const val NEEDS_OPEN = " requires an earlier open step."
    const val NEEDS_ROWS = " requires a read_rows step in another app."
    const val NEEDS_IMAGES = " requires a read_images step, and the app of read_rows in front."
    const val NEEDS_LOOP = " requires an earlier each_match step."
    fun notInLoop(verbs: List<Verb>) = verbs.dropLast(1).joinToString(", ", ": after each_match, use ", " and ${verbs.last().wire} only.") { it.wire }
    const val EMPTY_LOOP = ": each_match needs at least one step after it."

    const val NEEDS_NAME = ": needs a name of lower case letters, digits and _ that starts with a letter, at most ${Limits.MAX_NAME} characters."
    const val DUPLICATE_ID = ": each step needs a different id."
    const val NEEDS_AFTER = ": needs a list of ids of earlier steps."
    const val NEEDS_SCREEN_OPEN = " requires an earlier open step on its screen."
    const val ONE_SCREEN_PER_APP = " is open on another screen. Open each app on one screen only."
    const val NEEDS_ONE_OPEN = ": needs at least one open step."
    const val NEEDS_OPEN_OR_CALL = ": needs at least one open step or call step."
    const val NEEDS_FUNCTION = ": needs a function name of ${Limits.MIN_FUNCTION} to ${Limits.MAX_FUNCTION} characters."
    const val NOT_PUBLISHED = " is not a function that this app publishes."
    const val NOT_DECLARED = " is not a parameter of this function."
    const val NEEDS_REQUIRED = ": needs the required parameter "
    const val NEEDS_ARGS = ": needs a list of at most ${Limits.MAX_ARGS} objects with the keys ${Key.NAME} and ${Key.TEXT}."
    const val NEEDS_ARGUMENT_NAME = ": needs a parameter name of letters, digits and _ that starts with a letter, at most ${Limits.MAX_ARGUMENT_NAME} characters."
    const val NEEDS_ARGUMENT_TEXT = ": needs text of at most ${Limits.MAX_TEXT} characters."
    const val DUPLICATE_ARGUMENT = ": each parameter has one value."
    const val NEEDS_OTHER_APP = " requires a value read in another app."
    const val NEEDS_ROWS_APP = " requires the app of the rows in front on its screen."
    const val LOOP_SCREEN = ": after each_match, each step runs on the screen of each_match and has an empty after list."

    fun needs(kind: ResultKind, version: Int) = Verb.forVersion(version).filter { it.gives == kind }
        .joinToString(" or ", ": needs the id of an earlier ", " step.") { it.wire }

    const val NEEDS_PURPOSE = ": needs one line of ${Limits.MIN_PURPOSE} to ${Limits.MAX_PURPOSE} characters."
    val NEEDS_EVIDENCE = Role.entries.joinToString(
        ", ", ": a goal with evidence has the keys shown, as and in. as is one of ", ".",
    ) { it.wire }

    const val NEEDS_DIRECTION = ": needs forward or backward."
    const val NEEDS_SHOWN = ": needs an object with one key: shown."

    val REPAIR_VERBS = RepairSchema.verbs.joinToString(", ", ". A repair writes one of: ", ".") { it.wire }
    const val PASSWORD_FIELD = ": a repair never types into a password field."
    const val RECEIPT_PICTURE = ": a repair never selects a receipt picture. Only the tap_image step of the plan attaches a receipt. Choose another control, or escalate."
    const val MATCHED_ROW = ": a repair never opens a row of read_rows. Only the tap_row step of the plan opens the row of the pair. Choose another control, or escalate."
    const val ABOVE_CEILING = ": a repair step has at most the class "
    const val DONE_TOO_EARLY = ": done needs a tried repair step with the result done."
    const val REACH_DONE = ": done does not end a reach step. The phone ends a reach step when its goal shows. Write the next step, or escalate."
    const val UNSEEN_TOGGLE = ": no single check box of the screen has this label, so the phone cannot see its state. " +
        "Use a goal that the next screen shows, or escalate."
    fun causes(version: Int) = Cause.forVersion(version).joinToString(", ", ": needs one of ", ".") { it.wire }

    fun verbs(version: Int) = Verb.forVersion(version).filter { Writer.CLOUD in it.writers }.joinToString(", ", ". Verbs: ", ".") { it.wire }
    fun goals(version: Int) = GoalKind.forVersion(version).joinToString(", ", ": needs an object with one key: ", ".") { it.wire }
    val NEEDS_TOWARD = SwipeDirection.entries.joinToString(", ", ": needs ", ". It is the direction that the finger moves.") { it.wire }
    const val NEEDS_LEVEL = ": needs a whole number from -${Limits.MAX_LEVEL} to ${Limits.MAX_LEVEL}."
    val NEEDS_KEY = DeviceKey.entries.joinToString(" or ", ": needs ", ".") { it.wire }
}
