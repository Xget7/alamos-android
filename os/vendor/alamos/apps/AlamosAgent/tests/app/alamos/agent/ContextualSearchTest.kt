package app.alamos.agent

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.w3c.dom.Element

class ContextualSearchTest {
    private val android = "http://schemas.android.com/apk/res/android"
    private val agent = File(System.getProperty("alamos.test.manifest", "os/vendor/alamos/apps/AlamosAgent/AndroidManifest.xml"))
    private val product = agent.absoluteFile.parentFile.parentFile.parentFile

    private fun File.root(): Element = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
    }.newDocumentBuilder().parse(this).documentElement

    private fun Element.childrenNamed(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    @Test
    fun `product directs the system gesture to the agent at boot`() {
        val overlay = product.resolve("contextualsearch")
        val config = overlay.resolve("res/values/config.xml").root().childrenNamed("string").single()
        assertEquals("config_defaultContextualSearchPackageName", config.getAttribute("name"))
        assertEquals(agent.root().getAttribute("package"), config.textContent)
        val target = overlay.resolve("AndroidManifest.xml").root().childrenNamed("overlay").single()
        assertEquals("android", target.getAttributeNS(android, "targetPackage"))
        assertEquals("true", target.getAttributeNS(android, "isStatic"))
        assertTrue(target.getAttributeNS(android, "priority").toInt() > 1337, "GmsOverlay has priority 1337")
        assertTrue(product.resolve("products/alamos.mk").readText().contains("AlamosContextualSearchOverlay"))
    }

    @Test
    fun `only the protected transient activity handles the contextual search action`() {
        val entry = agent.root().childrenNamed("activity").single { activity ->
            activity.childrenNamed("action").any {
                it.getAttributeNS(android, "name") == "android.app.contextualsearch.action.LAUNCH_CONTEXTUAL_SEARCH"
            }
        }
        assertEquals(".ContextualSearchActivity", entry.getAttributeNS(android, "name"))
        assertEquals("android.permission.ACCESS_CONTEXTUAL_SEARCH", entry.getAttributeNS(android, "permission"))
        assertEquals("true", entry.getAttributeNS(android, "exported"))
        assertEquals("true", entry.getAttributeNS(android, "excludeFromRecents"))
        assertTrue(entry.hasAttributeNS(android, "taskAffinity"))
        assertEquals("", entry.getAttributeNS(android, "taskAffinity"))
    }
}
