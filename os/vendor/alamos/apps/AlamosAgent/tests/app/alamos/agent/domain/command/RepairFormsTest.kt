package app.alamos.agent.domain.command

import app.alamos.agent.domain.json.JsonText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RepairFormsTest {
    private val answer = JsonText.read(JsonText.write(RepairSchema.answer)) as Map<*, *>
    private val guide = RepairSchema.guide.map { JsonText.read(JsonText.write(it)) as Map<*, *> }

    private fun step(json: String) = JsonText.read("{\"${RepairSchema.STEP}\":$json}")

    @Test
    fun `version eight adds the causes no way and unsafe to the three causes of version one`() {
        assertEquals(Cause.forVersion(8), Cause.forVersion(Language.LAST_VERSION))
        assertEquals(listOf("off_screen", "ambiguous", "blocked"), Cause.forVersion(7).map { it.wire })
        assertEquals(listOf("off_screen", "ambiguous", "blocked", "no_way", "unsafe"), Cause.forVersion(8).map { it.wire })
    }

    @Test
    fun `a repair writes one step on the screen of its lane, or escalate`() {
        assertEquals(
            listOf("tap", "type", "scroll", "long_press", "double_tap", "swipe", "drag", "set", "key", "done", "escalate"),
            RepairSchema.verbs.map { it.wire },
        )
    }

    @Test
    fun `the answer schema is one object with the step, because a strict root cannot be a union`() {
        assertEquals("object", answer["type"])
        assertEquals(listOf(RepairSchema.STEP), answer["required"])
        assertTrue(SchemaFit.fits(answer, step("{\"do\":\"tap\",\"at\":\"Add alarm\",\"goal\":{\"shown\":\"Cancel\"},\"class\":\"read\"}")))
        assertTrue(SchemaFit.fits(answer, step("{\"do\":\"tap\",\"at\":4,\"goal\":{\"selected\":\"PM\"},\"class\":\"read\"}")))
        assertTrue(SchemaFit.fits(answer, step("{\"do\":\"swipe\",\"at\":\"Alarms\",\"toward\":\"up\",\"goal\":{\"shown\":\"7:30 AM\"},\"class\":\"read\"}")))
        assertTrue(SchemaFit.fits(answer, step("{\"do\":\"escalate\",\"why\":\"no_way\"}")))
        assertTrue(SchemaFit.fits(answer, step("{\"do\":\"done\"}")))
        assertFalse(SchemaFit.fits(answer, step("{\"do\":\"read_rows\"}")))
        assertFalse(SchemaFit.fits(answer, step("{\"do\":\"call\",\"app\":\"a.b\",\"function\":\"f\",\"args\":[],\"class\":\"read\"}")))
        assertFalse(SchemaFit.fits(answer, step("{\"do\":\"tap\",\"id\":\"a\",\"at\":\"A\",\"goal\":{\"shown\":\"B\"},\"class\":\"read\"}")))
        assertFalse(SchemaFit.fits(answer, step("{\"do\":\"escalate\",\"why\":\"tired\"}")))
    }

    @Test
    fun `each repair verb has a guide entry with a description and the keys of its step after do`() {
        assertEquals(RepairSchema.verbs.map { it.wire }, guide.map { it[RepairSchema.NAME] })
        guide.zip(RepairSchema.verbs).forEach { (entry, verb) ->
            assertTrue((entry[RepairSchema.DESCRIPTION] as String).isNotBlank(), verb.wire)
            val keys = entry[RepairSchema.KEYS] as Map<*, *>
            assertEquals(verb.keys(Language.LAST_VERSION, Writer.LOCAL).drop(1), keys["required"], verb.wire)
            assertEquals(false, keys["additionalProperties"], verb.wire)
        }
    }

    @Test
    fun `each cause of the newest version has a meaning that the repair model reads`() {
        Cause.forVersion(Language.LAST_VERSION).forEach { assertTrue(it.meaning.isNotBlank(), it.wire) }
    }

    @Test
    fun `the Claude plan schema of the newest version still has no escalate and no local cause`() {
        val claude = JsonText.write(ClaudeSchema.plan(Language.LAST_VERSION))

        assertFalse("\"escalate\"" in claude)
        Cause.forVersion(Language.LAST_VERSION).forEach { assertFalse("\"${it.wire}\"" in claude, it.wire) }
    }
}
