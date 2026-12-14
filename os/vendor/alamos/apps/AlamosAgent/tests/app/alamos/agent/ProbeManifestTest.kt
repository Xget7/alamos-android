package app.alamos.agent

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.w3c.dom.Element

class ProbeManifestTest {
    private val android = "http://schemas.android.com/apk/res/android"
    private val probePermission = "app.alamos.agent.permission.PROBE"

    private val manifest: Element by lazy {
        val file = File(System.getProperty("alamos.test.manifest", "os/vendor/alamos/apps/AlamosAgent/AndroidManifest.xml"))
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file).documentElement
    }

    private fun elements(tag: String): List<Element> {
        val nodes = manifest.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    @Test
    fun `no other app can start a probe, and each probe asks for the signature permission of the agent`() {
        val probes = elements("activity").filter { it.getAttributeNS(android, "name").startsWith(".probe.") }
        assertEquals(setOf(".probe.HiddenSettingsProbe", ".probe.LaneProbe", ".probe.FunctionProbe"), probes.map { it.getAttributeNS(android, "name") }.toSet())
        for (probe in probes) {
            val name = probe.getAttributeNS(android, "name")
            assertEquals("false", probe.getAttributeNS(android, "exported"), name)
            assertEquals(probePermission, probe.getAttributeNS(android, "permission"), name)
            assertEquals(0, probe.getElementsByTagName("intent-filter").length, name)
        }
        val permission = elements("permission").singleOrNull { it.getAttributeNS(android, "name") == probePermission }
        assertTrue(permission != null)
        assertEquals("signature", permission.getAttributeNS(android, "protectionLevel"))
    }
}
