package com.wellsey.adios.player

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.IBinder
import android.support.v4.media.session.MediaSessionCompat
import androidx.core.app.ServiceCompat
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.ext.mediasession.MediaSessionConnector
import com.google.android.exoplayer2.ui.PlayerNotificationManager
import com.wellsey.adios.MainActivity
import com.wellsey.adios.R

/**
 * Keeps audio going with the screen off or in another app, and provides the
 * media notification, lock-screen controls and Bluetooth/headset buttons.
 */
class PlaybackService : Service() {

    private lateinit var session: MediaSessionCompat
    private lateinit var connector: MediaSessionConnector
    private lateinit var notifications: PlayerNotificationManager
    private var artworkUrl: String? = null
    private var artwork: Bitmap? = null
    private var isForeground = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        val player = PlayerHolder.get(this)

        session = MediaSessionCompat(this, "Adios").apply {
            setSessionActivity(openAppIntent())
            isActive = true
        }
        connector = MediaSessionConnector(session).apply { setPlayer(player) }

        notifications = PlayerNotificationManager.Builder(this, NOTIFICATION_ID, CHANNEL_ID)
            .setChannelNameResourceId(R.string.playback_channel)
            .setSmallIconResourceId(R.drawable.ic_notification)
            .setMediaDescriptionAdapter(DescriptionAdapter())
            .setNotificationListener(object : PlayerNotificationManager.NotificationListener {
                override fun onNotificationPosted(id: Int, notification: Notification, ongoing: Boolean) {
                    if (ongoing && !isForeground) {
                        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                        } else 0
                        ServiceCompat.startForeground(this@PlaybackService, id, notification, type)
                        isForeground = true
                    } else if (!ongoing && isForeground) {
                        // Paused: let the user swipe the notification away.
                        ServiceCompat.stopForeground(this@PlaybackService, ServiceCompat.STOP_FOREGROUND_DETACH)
                        isForeground = false
                    }
                }

                override fun onNotificationCancelled(id: Int, dismissedByUser: Boolean) {
                    if (dismissedByUser) player.pause()
                    stopSelf()
                }
            })
            .build()
            .apply {
                setMediaSessionToken(session.sessionToken)
                setUseNextAction(false)
                setUsePreviousAction(false)
                setUseFastForwardAction(true)
                setUseRewindAction(true)
                setUseStopAction(false)
                setPlayer(player)
            }
    }

    fun refreshNotification() {
        notifications.invalidate()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away while paused ends the session; while playing, keep going.
        if (!PlayerHolder.get(this).isPlaying) stopSelf()
    }

    override fun onDestroy() {
        notifications.setPlayer(null)
        connector.setPlayer(null)
        session.isActive = false
        session.release()
        instance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private inner class DescriptionAdapter : PlayerNotificationManager.MediaDescriptionAdapter {
        override fun getCurrentContentTitle(player: Player): CharSequence =
            PlayerHolder.meta.title.ifBlank { "Ad-iós" }

        override fun createCurrentContentIntent(player: Player): PendingIntent = openAppIntent()

        override fun getCurrentContentText(player: Player): CharSequence = PlayerHolder.meta.artist

        override fun getCurrentLargeIcon(
            player: Player,
            callback: PlayerNotificationManager.BitmapCallback,
        ): Bitmap? {
            val url = PlayerHolder.meta.artworkUrl ?: return null
            if (url == artworkUrl) return artwork
            artworkUrl = url
            artwork = null
            val request = ImageRequest.Builder(this@PlaybackService)
                .data(url)
                .allowHardware(false)
                .target { drawable ->
                    val bmp = drawable.toBitmap()
                    if (artworkUrl == url) {
                        artwork = bmp
                        callback.onBitmap(bmp)
                    }
                }
                .build()
            imageLoader.enqueue(request)
            return null
        }
    }

    companion object {
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "playback"

        @Volatile
        var instance: PlaybackService? = null
            private set
    }
}
