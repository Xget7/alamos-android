package app.alamos.agent.domain.function

import app.alamos.agent.domain.command.StepClass
import kotlin.test.Test
import kotlin.test.assertEquals

class FunctionListTest {
    private val answers = ArrayDeque<(List<PublishedFunction>) -> Unit>()
    private val list = FunctionList { done -> answers.addLast(done) }

    private fun function(app: String, id: String, target: String = app, standard: Long? = 1, alamosClass: StepClass? = StepClass.READ) =
        PublishedFunction(FunctionName(app, id), target, target, "Does $id.", emptyList(), alamosClass, standard)

    @Test
    fun `the list is empty before the first read answers`() {
        list.refresh()

        assertEquals(emptyList(), list.offered())
    }

    @Test
    fun `an older read that answers last does not replace a newer read`() {
        val older = listOf(function("app.alamos.clock", "getAlarms"))
        val newer = listOf(function("app.alamos.clock", "setAlarm"))
        list.refresh()
        list.refresh()
        val first = answers.removeFirst()
        val second = answers.removeFirst()

        second(newer)
        first(older)

        assertEquals(newer, list.offered())
    }

    @Test
    fun `the offered list has only Alamos functions, by target package and then by id`() {
        val found = listOf(
            function("app.alamos.notes", "saveNote"),
            function("app.alamos.adapter", "findContact", target = "com.google.contacts"),
            function("app.alamos.clock", "setAlarm"),
            function("app.alamos.clock", "getAlarms"),
            function("app.alamos.clock", "legacy", standard = null, alamosClass = null),
            function("app.alamos.clock", "noClass", alamosClass = null),
        )
        list.refresh()
        answers.removeFirst()(found)

        assertEquals(
            listOf("app.alamos.clock/getAlarms", "app.alamos.clock/setAlarm", "app.alamos.notes/saveNote", "app.alamos.adapter/findContact"),
            list.offered().map { it.name.app + "/" + it.name.function },
        )
    }

    @Test
    fun `the offered list leaves out an entry outside the limits of the standard`() {
        val text = FunctionParameter("text", true, "The text. Format: text of 1 to 2000 characters.")
        val fits = function("app.alamos.notes", "saveNote").copy(parameters = listOf(text))
        val found = listOf(
            fits,
            function("app.alamos.notes", "x1"),
            function("app.alamos.notes", "get-note"),
            function("notes", "getNote"),
            function("app.alamos.notes", "getAll", target = "contacts"),
            function("app.alamos.notes", "getOne").copy(does = ""),
            function("app.alamos.notes", "getTwo").copy(does = "Reads.\nThen more."),
            function("app.alamos.notes", "getThree").copy(does = "a".repeat(201)),
            function("app.alamos.notes", "setFour").copy(parameters = List(17) { FunctionParameter("p$it", false, "P.") }),
            function("app.alamos.notes", "setFive").copy(parameters = listOf(text, text)),
            function("app.alamos.notes", "setSix").copy(parameters = listOf(text.copy(name = "Text"))),
            function("app.alamos.notes", "setSeven").copy(parameters = listOf(text.copy(does = ""))),
            function("app.alamos.notes", "setEight").copy(parameters = listOf(text.copy(does = "a".repeat(1_501)))),
        )
        list.refresh()
        answers.removeFirst()(found)

        assertEquals(listOf(fits), list.offered())
    }

    @Test
    fun `the offered list has each function of one app one time`() {
        val note = function("app.alamos.notes", "getNote")
        list.refresh()
        answers.removeFirst()(listOf(note, note.copy(does = "Reads the note again.")))

        assertEquals(listOf(note), list.offered())
    }

    @Test
    fun `the offered list writes each label on one line of at most 100 characters, and the package when the label is blank`() {
        list.refresh()
        answers.removeFirst()(
            listOf(
                function("app.alamos.notes", "getNote").copy(label = "  Function\n Note  "),
                function("app.alamos.clock", "getAlarms").copy(label = " "),
                function("app.alamos.mail", "getMail").copy(label = "m".repeat(150)),
            ),
        )

        assertEquals(listOf("app.alamos.clock", "m".repeat(100), "Function Note"), list.offered().map { it.label })
    }

    @Test
    fun `the offered list keeps at most 50 functions of one app and 200 functions in all`() {
        val many = (0 until 5).flatMap { app -> (0 until 60).map { function("app.alamos.a$app", "get" + it.toString().padStart(3, '0')) } }
        list.refresh()
        answers.removeFirst()(many)

        val offered = list.offered()

        assertEquals(200, offered.size)
        assertEquals(listOf(50, 50, 50, 50), offered.groupBy { it.name.app }.values.map { it.size })
        assertEquals("get049", offered.first { it.name.app == "app.alamos.a0" && it.name.function == "get049" }.name.function)
    }
}
