package com.camryhu.companion

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/**
 * Short, polite audio focus for every sound the companion makes.
 *
 * - Requests AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK: music (and the SPD radio, if it honours focus)
 *   dips while Pip talks, then comes straight back.
 * - setWillPauseWhenDucked(true): if a navigation prompt or a call needs the speaker while Pip
 *   is talking, Android tells us instead of ducking us, and Pip stops at once (the line is
 *   requeued). Directions always win.
 * - Never speaks during a phone call (MODE_IN_CALL / MODE_IN_COMMUNICATION / ringing).
 * - Focus is abandoned as soon as the sound ends.
 */
class AudioFocusHelper(context: Context) {
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private var request: AudioFocusRequest? = null

    /** Called when someone more important needs the speaker. Stop playback here. */
    @Volatile var onInterrupted: (() -> Unit)? = null

    val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val listener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> onInterrupted?.invoke()
        }
    }

    /** True while a call is ringing or active. */
    fun inCall(): Boolean = when (am.mode) {
        AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_RINGTONE -> true
        else -> false
    }

    /** Asks for transient focus with ducking. Returns false if refused (e.g. a call). */
    @Synchronized fun request(): Boolean {
        if (inCall()) return false
        if (request != null) return true
        val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(listener, main)
            .setWillPauseWhenDucked(true)
            .setAcceptsDelayedFocusGain(false)
            .build()
        val granted = am.requestAudioFocus(r) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (granted) request = r
        return granted
    }

    /** Releases focus immediately, so ducked music returns to full volume. */
    @Synchronized fun abandon() {
        request?.let { am.abandonAudioFocusRequest(it) }
        request = null
    }

    /** Runs [block] with focus held; returns null without running it if focus was refused. */
    suspend fun <T> withFocus(block: suspend () -> T): T? {
        if (!request()) return null
        return try { block() } finally { abandon() }
    }
}
