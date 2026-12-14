package app.alamos.agent

import android.app.assist.AssistStructure
import app.alamos.agent.domain.command.ScreenBlock
import app.alamos.agent.platform.device.screen.AssistScreen
import java.util.concurrent.Executor
import java.util.concurrent.Executors

internal class WakeScreen(val turnId: Long, private val main: Executor) {
    private var dropped = false

    var text: String? = null
        private set

    fun receive(structure: AssistStructure) {
        reader.execute {
            val block = runCatching { ScreenBlock.of(AssistScreen.of(structure)).text }.getOrNull()
            main.execute { if (!dropped) text = block }
        }
    }

    fun discard() {
        dropped = true
        text = null
    }

    private companion object {
        const val READER_THREAD = "AlamosWakeScreen"
        val reader = Executors.newSingleThreadExecutor { work -> Thread(work, READER_THREAD) }
    }
}
