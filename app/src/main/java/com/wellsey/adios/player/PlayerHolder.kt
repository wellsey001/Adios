package com.wellsey.adios.player

import android.content.Context
import android.content.Intent
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.audio.AudioAttributes

/**
 * One ExoPlayer for the whole app, so playback survives the screen being closed
 * and the background service, mini-player and full player all share it.
 */
object PlayerHolder {

    data class Meta(val title: String, val artist: String, val artworkUrl: String?)

    @Volatile
    var meta: Meta = Meta("", "", null)
        private set

    private var _player: ExoPlayer? = null

    fun get(context: Context): ExoPlayer {
        _player?.let { return it }
        val p = ExoPlayer.Builder(context.applicationContext).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true, // pause for calls and other apps' audio
            )
            setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
            setWakeMode(C.WAKE_MODE_NETWORK)  // keep streaming with the screen off
        }
        _player = p
        return p
    }

    /** Updates what the notification / lock screen shows and makes sure the service is running. */
    fun startSession(context: Context, meta: Meta) {
        this.meta = meta
        val app = context.applicationContext
        try {
            app.startService(Intent(app, PlaybackService::class.java))
        } catch (e: IllegalStateException) {
            // App was in the background; the service starts with the next foreground play.
        }
        PlaybackService.instance?.refreshNotification()
    }

    fun stopSession(context: Context) {
        val app = context.applicationContext
        app.stopService(Intent(app, PlaybackService::class.java))
    }
}
