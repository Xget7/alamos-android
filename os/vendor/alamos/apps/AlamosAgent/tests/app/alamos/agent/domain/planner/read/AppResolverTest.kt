package app.alamos.agent.domain.planner.read

import app.alamos.agent.domain.snapshot.state.InstalledApp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppResolverTest {
    private val didi = InstalledApp("com.didiglobal.passenger", "DiDi Rider")
    private val uber = InstalledApp("com.ubercab", "Uber")
    private val settings = InstalledApp("com.android.settings", "Ajustes")
    private val apps = listOf(didi, uber, settings)

    @Test
    fun `the lookup uses one lazy inventory and keeps only exact matches for this request`() {
        var reads = 0
        val resolver = AppResolver({ reads++; apps }, "Get me an uBER, please.")
        val tools = ReadTools(emptyList()).withTool(resolver.tool)
        assertEquals(0, reads)
        assertTrue(resolver.exactMatches().isEmpty())

        val result = tools.run(call("names" to listOf("Uber", "DiDi"), "category" to "ride_hailing"))
        assertFalse(result.failed)
        assertTrue("Exact match for \"Uber\": \"com.ubercab\" \"Uber\"" in result.text)
        assertTrue("Not authorized: \"DiDi\" is not in the user request" in result.text)
        assertTrue("Alternative ride app: \"com.didiglobal.passenger\" \"DiDi Rider\"" in result.text)
        assertEquals(listOf(uber), resolver.exactMatches())

        tools.run(call("category" to "ride_hailing"))
        assertEquals(1, reads)
        assertEquals(listOf(uber), resolver.exactMatches())
    }

    @Test
    fun `word and package boundaries prevent partial matches`() {
        for ((text, name) in listOf(
            "Use UberX" to "Uber",
            "Use uber_driver" to "Uber",
            "Use ÜberUber" to "Uber",
            "Use evil.com.ubercab" to "com.ubercab",
            "Use com.ubercab.fake" to "com.ubercab",
        )) {
            val resolver = AppResolver({ apps }, text)
            val result = ReadTools(listOf(resolver.tool)).run(call("names" to listOf(name)))
            assertTrue("is not in the user request" in result.text)
            assertTrue(resolver.exactMatches().isEmpty())
        }
        val resolver = AppResolver({ apps }, "Use com.ubercab.")
        val result = ReadTools(listOf(resolver.tool)).run(call("names" to listOf("com.ubercab")))
        assertTrue("Exact match" in result.text)
        assertEquals(listOf(uber), resolver.exactMatches())
    }

    @Test
    fun `a rider brand alias resolves its published package even with a longer launcher label`() {
        val impersonator = InstalledApp("com.example.didi", "DiDi")
        val resolver = AppResolver({ listOf(impersonator, didi) }, "Get a DiDi.")
        val result = ReadTools(listOf(resolver.tool)).run(call("names" to listOf("DiDi"), "category" to "ride_hailing"))
        assertTrue("Exact match for \"DiDi\": \"com.didiglobal.passenger\" \"DiDi Rider\"" in result.text)
        assertFalse(impersonator.packageName in result.text)
        assertEquals(listOf(didi), resolver.exactMatches())
    }

    @Test
    fun `an unnamed app can only match through the canonical Settings target`() {
        val fakeSettings = InstalledApp("com.example.settings", "Settings")
        val resolver = AppResolver({ apps + fakeSettings }, "Turn on Data Saver.")
        val result = ReadTools(listOf(resolver.tool))
            .run(call("names" to listOf("Settings", fakeSettings.packageName)))
        assertTrue(settings.packageName in result.text)
        assertEquals(listOf(settings), resolver.exactMatches())
    }

    @Test
    fun `a ride request does not authorize unnamed Settings`() {
        val resolver = AppResolver({ apps }, "Open Uber.")
        val result = ReadTools(listOf(resolver.tool)).run(call("names" to listOf("Settings")))
        assertTrue("is not in the user request" in result.text)
        assertTrue(resolver.exactMatches().isEmpty())
    }

    @Test
    fun `an explicit alternative replaces the earlier ride app and keeps the other app`() {
        val telegram = InstalledApp("org.telegram.messenger", "Telegram")
        val resolver = AppResolver({ apps + telegram }, "Open Uber, then send it in Telegram.\nUser clarification: Use DiDi instead")
        ReadTools(listOf(resolver.tool)).run(call("names" to listOf("Uber", uber.packageName, "Telegram", "DiDi")))
        assertEquals(listOf(didi, telegram), resolver.exactMatches())
    }

    @Test
    fun `a shared launcher label needs a package ID`() {
        val first = InstalledApp("com.example.first", "Radio")
        val second = InstalledApp("com.example.second", "Radio")
        val resolver = AppResolver({ listOf(first, second) }, "Open Radio")
        val result = ReadTools(listOf(resolver.tool)).run(call("names" to listOf("Radio")))
        assertEquals(listOf(first, second), resolver.candidates())
        assertTrue("More than one installed app matches" in result.text)
        assertTrue(resolver.exactMatches().isEmpty())
    }

    @Test
    fun `gallery discovery returns installed handlers without authorizing either app`() {
        val local = InstalledApp("com.android.gallery3d", "Photos", setOf("gallery"))
        val google = InstalledApp("com.google.android.apps.photos", "Photos", setOf("gallery"))
        val inventory = listOf(local, google, settings)
        val lookup = AppResolver({ inventory }, "Open the photo app")
        ReadTools(listOf(lookup.tool)).run(call("names" to emptyList<String>(), "category" to "gallery"))
        assertEquals(listOf(local, google), lookup.candidates())
        assertTrue(lookup.exactMatches().isEmpty())
        val selected = AppResolver({ inventory }, "Open the photo app\nPhotos (com.android.gallery3d)")
        ReadTools(listOf(selected.tool)).run(call("names" to listOf(local.packageName)))
        assertEquals(listOf(local), selected.exactMatches())
    }

    @Test
    fun `invalid arguments fail before reading inventory or authorizing a package`() {
        val resolver = AppResolver({ error("Inventory must not be read") }, "Open Uber.")
        val tools = ReadTools(listOf(resolver.tool))
        for (call in listOf(
            call(),
            call("names" to List(9) { "Uber" }),
            call("names" to listOf("Uber", "")),
            call("names" to listOf("Uber"), "category" to "finance"),
            call("names" to "Uber"),
        )) {
            val result = tools.run(call)
            assertTrue(result.failed)
            assertTrue("Arguments of resolve_apps" in result.text)
            assertTrue(resolver.exactMatches().isEmpty())
        }
    }

    @Test
    fun `the result fits the continuation and omitted matches grant no packages`() {
        val longApps = List(8) { index -> InstalledApp("com.example.app$index", "<".repeat(197) + index) }
        val resolver = AppResolver({ longApps }, longApps.joinToString(" ", transform = InstalledApp::label))
        val result = ReadTools(listOf(resolver.tool)).run(call("names" to longApps.map(InstalledApp::label)))
        assertFalse(result.failed)
        assertTrue(result.text.length <= 3000)
        assertTrue("Some matches are omitted." in result.text)
        assertEquals(longApps.filter { it.packageName in result.text }, resolver.exactMatches())
    }

    private val vanadium = InstalledApp("app.vanadium.browser", "Vanadium")
    private val defaults = DefaultApps(browser = "app.vanadium.browser", messages = null, phone = null, home = null)

    @Test
    fun `the default browser resolves when the user names the browser role and not the app`() {
        val resolver = AppResolver({ apps + vanadium }, "Open the browser", { defaults })
        val result = ReadTools(listOf(resolver.tool)).run(call("names" to listOf("app.vanadium.browser")))
        assertTrue("Exact match for \"app.vanadium.browser\"" in result.text)
        assertEquals(listOf(vanadium), resolver.exactMatches())
    }

    @Test
    fun `the default browser does not resolve when the user names no role and no app`() {
        val resolver = AppResolver({ apps + vanadium }, "Open my notes", { defaults })
        val result = ReadTools(listOf(resolver.tool)).run(call("names" to listOf("app.vanadium.browser")))
        assertTrue("Not authorized: \"app.vanadium.browser\"" in result.text)
        assertTrue("Allow All" in result.text)
        assertTrue(resolver.exactMatches().isEmpty())
    }

    @Test
    fun `a named role authorizes only the app that holds it`() {
        val resolver = AppResolver({ apps + vanadium }, "Open the browser", { defaults })
        val result = ReadTools(listOf(resolver.tool)).run(call("names" to listOf("Uber")))
        assertTrue("Not authorized: \"Uber\"" in result.text)
        assertTrue(resolver.exactMatches().isEmpty())
    }

    @Test
    fun `allow all authorizes an installed app that the user did not name`() {
        val resolver = AppResolver({ apps + vanadium }, "Play some music videos", { defaults }, allowAll = true)
        val result = ReadTools(listOf(resolver.tool)).run(call("names" to listOf("app.vanadium.browser")))
        assertTrue("Exact match for \"app.vanadium.browser\"" in result.text)
        assertEquals(listOf(vanadium), resolver.exactMatches())
    }

    @Test
    fun `allow all does not resolve an app that is not installed`() {
        val resolver = AppResolver({ apps }, "Play some music videos", { defaults }, allowAll = true)
        val result = ReadTools(listOf(resolver.tool)).run(call("names" to listOf("YouTube")))
        assertFalse("Exact match" in result.text)
        assertTrue(resolver.exactMatches().isEmpty())
    }

    private fun call(vararg args: Pair<String, Any?>) = ReadCall("lookup", "resolve_apps", mapOf(*args))
}
