package com.spyral.app.radio

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import com.spyral.app.spotify.Ducker

/**
 * Asks Android for a short "may duck" audio focus, like a navigation voice does: Android lowers
 * Spotify smoothly by itself, and raises it again when the focus is given back (transition "4c").
 */
class AndroidDucker(private val audio: AudioManager) : Ducker {
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        .setOnAudioFocusChangeListener { }
        .build()

    override fun duck(): Boolean {
        val granted = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        Thread.sleep(DUCK_MS)
        return granted
    }

    override fun release() {
        Thread.sleep(SETTLE_MS)
        audio.abandonAudioFocusRequest(request)
    }

    private companion object {
        const val DUCK_MS = 400L
        const val SETTLE_MS = 150L
    }
}
