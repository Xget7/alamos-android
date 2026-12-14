package app.alamos.bar.link

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BarLinkClientTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val calls = mutableListOf<Call>()
    private val app = RecordingContext(base, calls, null)
    private val owner = RecordingContext(base, calls, app)

    @Test
    fun aDeadBindingIsUnboundFromTheContextThatBoundIt() {
        val client = BarLinkClient(owner) { _, _, _ -> }

        client.start()
        calls.first().connection.onBindingDied(BarLink.intent().component!!)

        assertEquals(
            listOf(Kind.BIND to app, Kind.UNBIND to app, Kind.BIND to app),
            calls.map { it.kind to it.context },
        )
    }

    private enum class Kind { BIND, UNBIND }

    private class Call(val kind: Kind, val context: Context, val connection: ServiceConnection)

    private class RecordingContext(
        base: Context,
        private val calls: MutableList<Call>,
        private val app: Context?,
    ) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = app ?: this

        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean {
            calls += Call(Kind.BIND, this, conn)
            return true
        }

        override fun unbindService(conn: ServiceConnection) {
            calls += Call(Kind.UNBIND, this, conn)
        }
    }
}
