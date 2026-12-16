package app.alamos.catalog

import app.alamos.bar.BarMode
import app.alamos.bar.BarState
import app.alamos.bar.BarTask
import app.alamos.bar.BarTaskStatus
import app.alamos.catalog.keys.KeyPresses
import app.alamos.catalog.keys.KeyScene
import app.alamos.keyboard.domain.EditorAction
import app.alamos.task.Action
import app.alamos.task.ActivityKind
import app.alamos.task.ActivityState
import app.alamos.task.AlamosVoice
import app.alamos.task.Message
import app.alamos.task.Place
import app.alamos.task.ReadReceipt
import app.alamos.task.Step
import app.alamos.task.StepSnapshot
import app.alamos.task.SummaryResult
import app.alamos.task.RideResult
import app.alamos.task.TaskState
import app.alamos.task.TaskStatus
import app.alamos.task.ToolActivity
import app.alamos.task.WorkSpan

internal data class Scene(
    val bar: BarState = BarState(),
    val task: TaskState? = null,
    val open: Boolean = false,
    val light: Boolean = false,
    val level: Float = 0f,
    val textInput: Boolean = true,
    val compose: String? = null,
    val voice: AlamosVoice = AlamosVoice.NONE,
    val keys: KeyScene? = null,
)

internal object Scenes {
    private const val RIDE = "Ride from Mom's place"
    const val VOICE = 0.85f
    const val ANSWER = "running"
    const val DRAFT = "Set a timer for 10 minutes"
    private const val READ_AT = 1_796_126_040_000L
    private val ask = Message(true, "Get me an Uber from Mom's place to here. She sent her location on Telegram.")
    val note = Message(false, "This is the catalog. It runs no task.")
    private val plan = listOf(
        Step("Telegram", "Open the chat with Mom"),
        Step("Telegram", "Find the location that she sent"),
        Step("Telegram", "Read the address"),
        Step("Uber", "Open Uber"),
        Step("Uber", "Set the pickup to 14 Alder Street"),
        Step("Uber", "Set the destination to Home"),
        Step("Uber", "Wait for the ride options"),
        Step("Uber", "Select UberX"),
        Step("Uber", "Read the price"),
    )
    val start = TaskState(
        RIDE, TaskStatus.RUNNING, listOf(ask), "",
    )

    private fun at(reached: Int) = start.copy(step = plan[reached].text, steps = plan, reached = reached)

    private const val STEP_DONE = "Done"
    private const val PHOTOS = 3
    private const val WEATHER_DAYS = 7
    private val earlier = listOf(
        Message(true, "What is on my calendar today?"),
        Message(false, "You have the dentist at 15:00 and dinner with Ana at 20:30."),
        Message(true, "Remind me to buy flowers before the dinner."),
        Message(false, "I set a reminder for 19:30 to buy flowers."),
        Message(true, "How long does it take to get to Mom's place?"),
        Message(false, "It takes about 25 minutes by car with the current traffic."),
        Message(true, "Is it going to rain tonight?"),
        Message(false, "No. The sky stays clear and the temperature drops to 14 degrees."),
    )
    private val photos = List(PHOTOS) { StepSnapshot(it + 1, plan[it].text, STEP_DONE, StepPhotos.of(it + 1)) }

    private fun photographed(count: Int) = at(count).copy(thread = earlier + ask, snapshots = photos.take(count))

    private val weatherAsk = Message(true, "What is the weather in Buenos Aires this week?")
    private val weather = (1..WEATHER_DAYS).joinToString("\n\n") { day ->
        "**Day $day.** Sun in the morning and clouds from noon, with a light wind from the river and a low chance of rain in the evening."
    }

    private fun asked(vararg answer: Message, status: TaskStatus) =
        TaskState("", status, earlier + weatherAsk + answer, "", showTaskCard = false, read = ReadReceipt(earlier.size, READ_AT))

    private val done = at(plan.lastIndex).copy(
        status = TaskStatus.DONE,
        step = "9 steps in 41 s",
        actions = listOf(Action("request", "Request the ride", primary = true), Action("open", "Open Uber")),
        result = RideResult(
            app = "Uber", note = "4 min away", sign = "$", value = "18.40",
            from = Place("Mom's place", "14 Alder Street"), to = Place("Home", "221 Birch Road"),
        ),
    )

    private const val PRESSED_KEY = "r"
    private const val AGENT = "Research"
    private const val DECIDING = "Deciding how to respond"
    private const val WORKED_MS = 14_000L
    private val workAt = System.currentTimeMillis()
    private val browse = Message(true, "Find a flight to Lima and open the browser.", key = "m0")
    private val defaults = act("a1", "get_default_apps", ActivityKind.DEFAULT_APPS, ActivityState.DONE, "Browser: org.lineageos.jelly")
    private val answer = Message(false, "The browser is open with three flights to Lima.", key = "m9")
    private val checking = Message(false, "I check which browser opens links.", key = "s1")
    private val asking = Message(false, "I ask Research for flights to Lima.", key = "s2")

    private fun span(ended: Boolean = false) =
        Message(false, "", key = "w1", work = WorkSpan(workAt, (workAt + WORKED_MS).takeIf { ended }))

    private fun act(id: String, name: String, kind: ActivityKind, state: ActivityState, result: String = "", agent: String = "") =
        Message(false, "", listOf(ToolActivity(id, name, kind = kind, state = state, detail = listOf(name, result).filter(String::isNotEmpty).joinToString("\n"), agent = agent)), "c:$id")

    private fun working(vararg rows: Message, status: TaskStatus = TaskStatus.RUNNING) = screen(
        TaskState(
            "", status, listOf(browse, span(ended = status != TaskStatus.RUNNING)) + rows,
            if (status == TaskStatus.RUNNING) DECIDING else "",
            acceptsTextReply = status != TaskStatus.RUNNING, showTaskCard = false, read = ReadReceipt(0, READ_AT),
        ),
    )

    private fun keys(scene: KeyScene) = Scene(BarState(typing = true), compose = "", open = true, keys = scene)

    private fun screen(task: TaskState, textInput: Boolean = true) = Scene(task = task, open = true, textInput = textInput)

    private fun behind(task: TaskState, light: Boolean = false) =
        Scene(BarState(light = light, task = pill(task)), task = task, light = light)

    fun pill(task: TaskState): BarTask? = when (task.status) {
        TaskStatus.RUNNING -> BarTask(BarTaskStatus.RUNNING, task.reached, task.steps.size)
        TaskStatus.DONE -> BarTask(BarTaskStatus.DONE, task.reached, task.steps.size)
        TaskStatus.PROPOSED, TaskStatus.INCOMPLETE, TaskStatus.STOPPED, TaskStatus.INTERRUPTED -> null
    }

    val all: Map<String, Scene> = linkedMapOf(
        "bar-idle" to Scene(),
        "bar-capture" to Scene(BarState(BarMode.CAPTURE), level = VOICE),
        "bar-capture-paused" to Scene(BarState(BarMode.CAPTURE, paused = true)),
        "bar-processing" to Scene(BarState(BarMode.PROCESSING)),
        ANSWER to screen(at(2)),
        "bar-task" to behind(at(5)),
        "run-photo-0" to screen(photographed(0)),
        "run-photo-1" to screen(photographed(1)),
        "run-photo-2" to screen(photographed(2)),
        "run-photo-3" to screen(photographed(3)),
        "done" to screen(done),
        "bar-done" to behind(done),
        "bar-nothing" to Scene(BarState(BarMode.NOTHING_HEARD)),
        "bar-idle-light" to Scene(BarState(light = true), light = true),
        "bar-capture-light" to Scene(BarState(BarMode.CAPTURE, light = true), light = true, level = VOICE),
        "bar-processing-light" to Scene(BarState(BarMode.PROCESSING, light = true), light = true),
        "bar-task-light" to behind(at(5), light = true),
        "typing" to Scene(BarState(typing = true), compose = "", open = true),
        "typing-sent" to Scene(BarState(typing = true), compose = DRAFT, open = true),
        "empty-hearing" to Scene(BarState(BarMode.CAPTURE), compose = "", open = true, level = VOICE, voice = AlamosVoice.HEARING),
        "hearing" to screen(at(2)).copy(bar = BarState(BarMode.CAPTURE), level = VOICE, voice = AlamosVoice.HEARING),
        "thinking" to screen(at(2)).copy(bar = BarState(BarMode.PROCESSING), voice = AlamosVoice.THINKING),
        "keys" to keys(KeyScene()),
        "keys-press" to keys(KeyScene(caps = false, pressed = PRESSED_KEY)),
        "keys-locked" to keys(KeyScene(presses = KeyPresses.locked, caps = false)),
        "keys-numbers" to keys(KeyScene(presses = KeyPresses.numbers)),
        "keys-symbols" to keys(KeyScene(presses = KeyPresses.symbols)),
        "keys-go" to keys(KeyScene(action = EditorAction.GO, caps = false)),
        "keys-return" to keys(KeyScene(action = EditorAction.NEWLINE, caps = false)),
        "chat-typography" to screen(TaskState(
            "", TaskStatus.DONE, listOf(
                Message(true, "How should I organize my receipts?"),
                Message(false, "# Receipts for this trip\nKeep one folder per trip so you can find the originals.\n\n## Before you submit\n1. Save each **itemized receipt**.\n2. Name the file with the date and merchant.\n\nUse `YYYY-MM-DD` so files sort by date."),
            ), "", showTaskCard = false, read = ReadReceipt(0, READ_AT),
        )),
        "chat-writing" to screen(TaskState(
            "", TaskStatus.RUNNING, listOf(
                Message(true, "How much battery do I have?"),
                Message(false, "Your battery is at **72 %** and it **lasts about\n| Day | Min"),
            ), "", showTaskCard = false, read = ReadReceipt(0, READ_AT),
        )),
        "chat-long-0" to screen(asked(status = TaskStatus.RUNNING)),
        "chat-long-1" to screen(asked(Message(false, weather), status = TaskStatus.DONE)),
        "work-thinking" to working(),
        "work-actions" to working(defaults, act("a2", "resolve_apps", ActivityKind.APPS_FIND, ActivityState.RUNNING)),
        "work-waiting" to working(defaults, act("a3", "delegate", ActivityKind.WAITING, ActivityState.RUNNING, agent = AGENT)),
        "work-waiting-unnamed" to working(act("a3", "delegate", ActivityKind.WAITING, ActivityState.RUNNING)),
        "work-waited" to working(
            defaults, act("a3", "delegate", ActivityKind.WAITING, ActivityState.DONE, "Three flights found.", AGENT), answer,
            status = TaskStatus.DONE,
        ),
        "work-reasoning" to working(
            checking, defaults, asking, act("a3", "delegate", ActivityKind.WAITING, ActivityState.DONE, "Three flights found.", AGENT), answer,
            status = TaskStatus.DONE,
        ),
        "work-waiting-stopped" to working(
            defaults, act("a3", "delegate", ActivityKind.WAITING, ActivityState.STOPPED, agent = AGENT),
            status = TaskStatus.STOPPED,
        ),
        "work-not-confirmed" to working(
            act("a4", "start_task", ActivityKind.TASK_START, ActivityState.NOT_CONFIRMED, "The fares are on the screen."), answer,
            status = TaskStatus.DONE,
        ),
        "incomplete" to screen(at(plan.lastIndex).copy(status = TaskStatus.INCOMPLETE, step = "8 of 9 steps confirmed")),
        "summary" to screen(
            TaskState(
                "Turn on Data Saver",
                TaskStatus.DONE,
                listOf(Message(true, "Turn on Data Saver in Android Settings and verify the switch is on.")),
                step = "",
                steps = listOf(Step("Settings", "Open Settings"), Step("Settings", "Turn on Data Saver")),
                reached = 2,
                result = SummaryResult("Data Saver is on."),
            ),
            textInput = false,
        ),
        "proposed" to screen(
            at(0).copy(
                status = TaskStatus.PROPOSED,
                step = "Alamos cannot undo this: Request the ride. Accept to start the task.",
                observedSteps = emptyMap(),
                actions = listOf(Action("accept", "Accept", primary = true), Action("decline", "Decline")),
            ),
            textInput = false,
        ),
        "sign-in" to screen(at(3).copy(status = TaskStatus.INCOMPLETE, step = "The app needs a sign-in. Sign in to the app and ask again.")),
        "declined" to screen(at(0).copy(status = TaskStatus.INCOMPLETE, step = "You did not allow Alamos to use the app."), textInput = false),
        "stopped" to screen(at(2).copy(status = TaskStatus.STOPPED)),
        "interrupted" to screen(at(2).copy(status = TaskStatus.INTERRUPTED, step = "The phone restarted")),
    )
}
