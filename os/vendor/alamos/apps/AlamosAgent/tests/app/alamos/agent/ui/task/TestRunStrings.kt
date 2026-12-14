package app.alamos.agent.ui.task

import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

private val runText by lazy {
    val stringsFile = File(
        System.getProperty("alamos.test.strings", "os/vendor/alamos/apps/AlamosAgent/res/values/strings.xml"),
    )
    val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(stringsFile).getElementsByTagName("string")
    (0 until strings.length).associate { index ->
        val element = strings.item(index) as Element
        element.getAttribute("name") to element.textContent
    }
}

internal val testRunStrings = RunStrings { text, args ->
    val value = runText.getValue("run_" + text.name.lowercase(Locale.ROOT))
    if (args.isEmpty()) value else String.format(Locale.ROOT, value, *args)
}
