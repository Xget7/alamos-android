package app.alamos.agent

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.window.OnBackInvokedDispatcher
import app.alamos.agent.domain.agent.WebAddress
import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.agent.run.RunLink
import app.alamos.agent.ui.bar.BarFeed
import app.alamos.agent.ui.session.ConsentHost
import app.alamos.agent.ui.session.bindChatControls
import app.alamos.agent.ui.session.noticeOf
import app.alamos.agent.ui.session.voiceOf
import app.alamos.agent.ui.task.AlamosWindow
import app.alamos.agent.ui.task.TaskSurface
import app.alamos.task.AlamosScreen
import app.alamos.task.AlamosTab
import app.alamos.task.TaskState

class TalkActivity : Activity() {
    private lateinit var board: AlamosScreen
    private var connection: AutoCloseable? = null
    private var restore = true
    private var generation = 0
    private var draftShown: String? = null
    private val changed: (TurnDisplay.State) -> Unit = { render() }
    private val task = AlamosWindow(object : TaskSurface {
        override fun show(state: TaskState?) = render()
        override fun hide() { moveTaskToBack(true) }
    })

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        board = AlamosScreen(this)
        val access = AllowAllSetting(this)
        bindChatControls(board, task, access, { url ->
            if (WebAddress.allowed(url)) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
                } catch (_: ActivityNotFoundException) { }
            }
        }, {
            board.backToChat()
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }, { tab ->
            when (tab) {
                AlamosTab.ASSISTANT -> Unit
                AlamosTab.HISTORY -> task.chats(board::chats)
                AlamosTab.TASKS -> { board.access(access.on()); task.tasks(board::tasks) }
            }
        }, { generation++; restore = false }, { opened ->
            if (opened) { board.showTab(AlamosTab.ASSISTANT); render() }
        })
        board.access(access.on())
        setContentView(board)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            if (!board.backToChat()) moveTaskToBack(true)
        }
    }

    override fun onStart() {
        super.onStart()
        if (TurnDisplay.state.phase in setOf(TurnDisplay.Phase.IDLE, TurnDisplay.Phase.DONE, TurnDisplay.Phase.NOT_HEARD)) TurnDisplay.compose()
        TurnDisplay.addListener(changed)
        connection = RunLink(this).connect(task, object : ConsentHost {
            override fun asking(asking: Boolean) = Unit
            override fun consent(sender: IntentSender) {
                try {
                    startIntentSender(sender, null, 0, 0, 0)
                } catch (_: IntentSender.SendIntentException) { task.stop() }
            }
        })
        render()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        BarFeed.front(true)
    }

    override fun onPause() {
        resumed = false
        BarFeed.front(false)
        super.onPause()
    }

    override fun onStop() {
        generation++
        TurnDisplay.removeListener(changed)
        connection?.close()
        connection = null
        super.onStop()
    }

    private fun render() {
        val state = task.state
        val turn = TurnDisplay.state
        board.textInput = true
        board.chatsLocked = task.working
        if (restore && task.known) {
            restore = false
            if (state == null) {
                val requested = generation
                task.chats { chats ->
                    if (requested == generation && task.state == null)
                        chats.firstOrNull()?.let { task.open(it.id) {} }
                }
            }
        }
        if (state != null) {
            board.show(state)
            draftShown = null
        } else if (draftShown != turn.transcript) {
            board.compose(turn.transcript, openKeyboard = turn.keyboard)
            draftShown = turn.transcript
        }
        board.showVoice(voiceOf(turn.phase))
        board.notice(noticeOf(turn.notice))
        TurnDisplay.takeDraft().takeIf { it.isNotEmpty() }?.let(board::draft)
    }

    internal companion object {
        var resumed = false
            private set

        fun open(context: Context) {
            context.startActivity(Intent(context, TalkActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }
}
