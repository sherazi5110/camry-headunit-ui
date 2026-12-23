package com.camryhu.companion

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** "Car Buddy" screen: the 2D character, a status line, a few buttons, and model download. */
class CompanionActivity : ComponentActivity() {
    private val vm: CompanionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val buddy = CompanionView(this).apply { onTouchKind = { vm.touch(it) } }
        val status = TextView(this).apply {
            setTextColor(Color.argb(170, 200, 215, 240)); textSize = 13f; setPadding(28, 18, 28, 0)
        }
        val download = button("Download voice + brain (~125 MB)") { vm.downloadModels() }.apply { visibility = View.GONE }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 18)
            for ((label, cmd) in listOf("Joke" to "joke", "Gossip" to "gossip", "Story" to "story",
                "Sing" to "sing", "Dance" to "dance", "Pet" to "pet")) addView(button(label) { vm.command(cmd) })
            addView(download)
        }
        setContentView(FrameLayout(this).apply {
            addView(buddy, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(status, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
            addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.ui.collect { buddy.onState(it) } }
                launch { vm.mouth.collect { buddy.onMouth(it) } }
                launch { vm.cues.collect { buddy.onCue(it) } }
                launch {
                    combine(vm.ui, vm.llmStatus, vm.voiceStatus) { ui, llm, voice -> Triple(ui, llm, voice) }.collect { (ui, llm, voice) ->
                        val missing = llm !is ModelManager.Status.Ready || voice !is ModelManager.Status.Ready
                        download.visibility = if (missing && llm !is ModelManager.Status.Downloading && voice !is ModelManager.Status.Downloading) View.VISIBLE else View.GONE
                        val m = ui.mood
                        status.text = "voice: ${label(voice, ui.voice)}   brain: ${label(llm, null)}   " +
                            "queued ${ui.queued}${if (ui.generating) " (writing more…)" else ""}   " +
                            "mood ${m.label}  boredom ${m.boredom.toInt()}  energy ${m.energy.toInt()}  play ${m.playfulness.toInt()}" +
                            (ui.status?.let { "\n$it" } ?: "")
                    }
                }
            }
        }
    }

    private fun label(s: ModelManager.Status, mode: String?) = when (s) {
        is ModelManager.Status.Ready -> mode ?: "ready"
        is ModelManager.Status.Missing -> if (mode != null) "missing (using Android TTS)" else "missing (built-in lines)"
        is ModelManager.Status.Downloading -> "${s.what} ${s.done * 100 / maxOf(1, s.total)}%"
        is ModelManager.Status.Failed -> "failed: ${s.why}"
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 16f
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply { cornerRadius = 40f; setColor(Color.argb(70, 120, 170, 255)) }
        setPadding(36, 14, 36, 14)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = 10; marginEnd = 10 }
    }
}
