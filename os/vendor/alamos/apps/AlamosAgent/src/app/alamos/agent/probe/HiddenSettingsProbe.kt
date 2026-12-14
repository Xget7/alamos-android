package app.alamos.agent.probe

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.android.extensions.computercontrol.ComputerControlExtensions
import com.android.extensions.computercontrol.ComputerControlSession
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HiddenSettingsProbe : Activity() {
    private lateinit var field: EditText
    private lateinit var status: TextView
    private lateinit var start: Button
    private val worker = Executors.newSingleThreadExecutor()
    private var session: ComputerControlSession? = null
    private var awaitingSession = false
    private var focusLost = false
    private var running = false
    private val stable = java.util.concurrent.Semaphore(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.TYPE == "user") {
            finish()
            return
        }
        field = EditText(this).apply { hint = "Type alamosfocus while Settings runs"; isSingleLine = true }
        status = TextView(this)
        start = Button(this).apply {
            text = "Start Settings probe"
            setOnClickListener {
                if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                } else {
                    requestProbe()
                }
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                    android.view.WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            addView(field)
            addView(start)
            addView(status)
        })
    }

    private fun requestProbe() {
        val extension = try {
            ComputerControlExtensions.getInstance(this)
        } catch (_: NoClassDefFoundError) {
            null
        }
        if (extension == null) {
            status.text = "ComputerControl unavailable"
            return
        }
        start.isEnabled = false
        field.setText("")
        field.requestFocus()
        focusLost = false
        awaitingSession = true
        status.text = "Waiting for Settings session"
        val params = ComputerControlSession.Params.Builder(this)
            .setName("Alamos Settings focus probe")
            .setTargetPackageNames(listOf("com.android.settings")).build()
        try {
            extension.requestSession(params, mainExecutor, object : ComputerControlSession.Callback {
                override fun onSessionPending(sender: IntentSender) {
                    if (!isDestroyed) {
                        awaitingSession = false
                        try {
                            startIntentSender(sender, null, 0, 0, 0)
                        } catch (_: ActivityNotFoundException) {
                            report("This image has no ComputerControl consent screen")
                        } catch (e: IntentSender.SendIntentException) {
                            report("Consent failed: ${e.message}")
                        }
                    }
                }
                override fun onSessionCreationFailed(errorCode: Int) = report("Session creation failed: $errorCode")
                override fun onSessionCreated(created: ComputerControlSession) {
                    if (isDestroyed || isFinishing) {
                        created.close()
                        return
                    }
                    awaitingSession = false
                    session = created
                    status.text = "Waiting for foreground focus"
                    if (hasWindowFocus()) {
                        beginWhenFocused()
                    } else {
                        field.postDelayed({
                            if (session === created && !running) {
                                session = null
                                created.close()
                                report("Foreground focus did not return after session creation")
                            }
                        }, 10000)
                    }
                }
                override fun onSessionClosed() {}
            })
        } catch (e: RuntimeException) {
            report("Session request failed: ${e.message}")
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if ((running || awaitingSession) && !hasFocus) focusLost = true
        if (hasFocus && !running && session != null) beginWhenFocused()
    }

    private fun beginWhenFocused() {
        val active = session ?: return
        running = true
        field.setText("")
        val prefix = CountDownLatch(1)
        val complete = CountDownLatch(1)
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (s.toString() == "alamos") prefix.countDown()
                if (s.toString() == "alamosfocus") complete.countDown()
            }
        }
        field.addTextChangedListener(watcher)
        status.text = "Type alamos. Wait for the prompt to finish the word."
        stable.drainPermits()
        active.setStabilityListener(300, { it.run() }, object : ComputerControlSession.StabilityListener {
            override fun onSessionStable() {
                Log.i("AlamosFocusProbe", "Session stable")
                stable.release()
            }
            override fun onSessionUnstable(reason: Int) {
                Log.i("AlamosFocusProbe", "Session unstable: $reason")
                stable.drainPermits()
            }
        })
        worker.execute {
            val result = try {
                active.launchApplication("com.android.settings")
                check(prefix.await(30, TimeUnit.SECONDS)) { "Missing foreground prefix" }
                val before = SystemClock.elapsedRealtime()
                val label = awaitNode(active, "Network & internet")
                var control: AccessibilityNodeInfo? = label
                while (control != null && !control.isClickable) control = control.parent
                val clickStart = SystemClock.elapsedRealtime()
                check(control?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { "Settings declined ACTION_CLICK" }
                val clickEnd = SystemClock.elapsedRealtime()
                awaitNode(active, "Hotspot & tethering")
                val effectEnd = SystemClock.elapsedRealtime()
                check(complete.count > 0) { "Input completed before click verification; repeat the probe" }
                runOnUiThread { if (!isDestroyed) status.text = "Hidden click verified. Type focus." }
                check(complete.await(30, TimeUnit.SECONDS)) { "Missing foreground suffix" }
                "Network screen observed; initial wait/read ${clickStart-before} ms, click call ${clickEnd-clickStart} ms, effect wait/read ${effectEnd-clickEnd} ms"
            } catch (e: Exception) {
                "Probe stopped: ${e.message}"
            }
            runOnUiThread {
                if (!isDestroyed && session === active) {
                    field.removeTextChangedListener(watcher)
                    val received = field.text.toString()
                    running = false
                    session = null
                    active.close()
                    report("$result; received ${received.length}/9 characters, exact match=${received == "alamosfocus"}, focus lost=$focusLost")
                }
            }
        }
    }

    private fun awaitNode(active: ComputerControlSession, text: String): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 10000
        do {
            stable.tryAcquire(2, TimeUnit.SECONDS)
            val startTime = SystemClock.elapsedRealtimeNanos()
            val match = active.accessibilityWindows.asSequence().mapNotNull { it.root }
                .filter { it.packageName == "com.android.settings" }
                .flatMap { nodes(it) }
                .firstOrNull { it.text?.toString() == text && it.isVisibleToUser }
            Log.i("AlamosFocusProbe", "Settings read: ${(SystemClock.elapsedRealtimeNanos()-startTime)/1000} us")
            if (match != null) return match
            Thread.sleep(150)
        } while (SystemClock.elapsedRealtime() < deadline)
        error("Timed out waiting for $text")
    }

    private fun nodes(root: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        val pending = ArrayDeque(listOf(root))
        while (pending.isNotEmpty()) {
            val node = pending.removeFirst()
            yield(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let(pending::addLast)
        }
    }

    private fun report(message: String) {
        if (isDestroyed) return
        awaitingSession = false
        status.text = message
        start.isEnabled = true
        Log.i("AlamosFocusProbe", message)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        session?.close()
        session = null
        super.onDestroy()
    }
}
