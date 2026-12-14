package app.alamos.agent

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.view.WindowInsets
import app.alamos.agent.platform.speech.SpeechModel
import app.alamos.agent.platform.speech.SpeechModels

class SpeechSettingsActivity : Activity() {
    private lateinit var summary: TextView
    private val buttons = mutableMapOf<SpeechModel, RadioButton>()
    private var subscription: AutoCloseable? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val padding = (20 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        content.addView(TextView(this).apply { text = "Speech recognition"; textSize = 24f })
        content.addView(Switch(this).apply {
            text = "Compact listening"
            isChecked = SpeechModels.compactWake(context)
            setPadding(0, padding, 0, padding / 2)
            setOnCheckedChangeListener { _, enabled -> SpeechModels.setCompactWake(context, enabled) }
        })
        content.addView(TextView(this).apply {
            text = "Say “Hey Alamos” to stay in your app. Say “Next song” or “Pause music” to control playback offline."
        })
        summary = TextView(this).apply { setPadding(0, padding, 0, padding) }
        content.addView(summary)
        for (model in SpeechModel.entries) {
            val button = RadioButton(this)
            buttons[model] = button
            button.setOnClickListener {
                render()
                if (SpeechModels.available(this, model)) SpeechModels.select(this, model)
                else AlertDialog.Builder(this)
                    .setTitle("Download ${model.title}?")
                    .setMessage("The model stays on this device. You can use it offline after the download.")
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton("Download") { _, _ -> SpeechModels.select(this, model) }
                    .show()
            }
            content.addView(button)
        }
        val scroll = ScrollView(this).apply {
            addView(content)
            setOnApplyWindowInsetsListener { v, insets ->
                val edges = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(edges.left, edges.top, edges.right, edges.bottom)
                insets
            }
        }
        window.setDecorFitsSystemWindows(false)
        setContentView(scroll)
    }

    override fun onStart() {
        super.onStart()
        subscription = SpeechModels.observe(::render)
        render()
    }

    override fun onStop() {
        subscription?.close()
        super.onStop()
    }

    private fun render() {
        val selected = SpeechModels.selected(this)
        summary.text = SpeechModels.status.ifEmpty { "The selected model transcribes your next voice command." }
        for ((model, button) in buttons) {
            button.text = if (SpeechModels.available(this, model)) model.title else "${model.title} · Download"
            button.isChecked = model == selected
            button.isEnabled = SpeechModels.downloading == null
        }
    }
}
