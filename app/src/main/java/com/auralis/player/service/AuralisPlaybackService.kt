package com.auralis.player.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.media.app.NotificationCompat.MediaStyle
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.auralis.player.AuralisApp
import com.auralis.player.MainActivity
import com.auralis.player.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Flagship Foreground MediaPlayback service:
 * - Android 12-15 compliant FGS promotion/demotion (zero ghost notifications)
 * - Async album artwork loading for lock screen, media shade & Bluetooth AVRCP
 * - Event-driven PlaybackStateCompat updates (zero battery-draining 1s polling loop)
 * - PendingIntent.getForegroundService() for reliable background control taps
 */
class AuralisPlaybackService : Service() {
    companion object {
        private const val TAG = "AuralisPlaybackService"
        const val CHANNEL_ID = "auralis_playback"
        const val NOTIF_ID = 7701
        const val ACTION_PLAY_PAUSE = "com.auralis.player.PLAY_PAUSE"
        const val ACTION_NEXT = "com.auralis.player.NEXT"
        const val ACTION_PREV = "com.auralis.player.PREV"
        const val ACTION_STOP = "com.auralis.player.STOP"

        @Volatile var isRunning: Boolean = false
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var controller: AuralisPlaybackController
    private lateinit var session: MediaSessionCompat
    private lateinit var nm: NotificationManager

    private var cachedArtUri: String? = null
    private var cachedArtBitmap: Bitmap? = null
    private var artLoadJob: Job? = null
    private var hasPromotedForeground = false
    private var isInForeground = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                controller.pause()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        controller = (application as AuralisApp).controller
        nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureChannel()

        val ctrl = this.controller
        session = MediaSessionCompat(this, "AuralisSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { ctrl.play() }
                override fun onPause() { ctrl.pause() }
                override fun onSkipToNext() { ctrl.skipNext() }
                override fun onSkipToPrevious() { ctrl.skipPrevious() }
                override fun onSeekTo(pos: Long) {
                    ctrl.seekTo(pos)
                    pushStateOnly(ctrl.playback.value, ctrl.audioConfig.value.playbackSpeed)
                }
                override fun onStop() {
                    ctrl.pause()
                    stopForegroundAndSelf(removeNotif = true)
                }
            })
            isActive = true
        }

        ContextCompat.registerReceiver(
            this,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        scope.launch {
            combine(
                controller.playback.map { st ->
                    MetaSnapshot(
                        id = st.currentTrack?.id,
                        title = st.currentTrack?.title,
                        artist = st.currentTrack?.artist,
                        album = st.currentTrack?.album,
                        artworkUri = st.currentTrack?.artworkUri,
                        durationMs = st.currentTrack?.durationMs ?: 0L,
                        isPlaying = st.isPlaying,
                        isLoading = st.isLoadingStream
                    )
                }.distinctUntilChanged(),
                controller.audioConfig.map { it.playbackSpeed }.distinctUntilChanged()
            ) { snap, speed -> snap to speed }
                .collect { (snap, speed) ->
                    if (!hasPromotedForeground) return@collect
                    updateArtworkIfNeeded(snap.artworkUri)
                    publishNotification(controller.playback.value, speed)
                    // Detach foreground service when paused so user can dismiss cleanly & save battery
                    if (!snap.isPlaying && !snap.isLoading && isInForeground) {
                        ServiceCompat.stopForeground(this@AuralisPlaybackService, ServiceCompat.STOP_FOREGROUND_DETACH)
                        isInForeground = false
                    } else if ((snap.isPlaying || snap.isLoading) && !isInForeground) {
                        promoteForeground(controller.playback.value)
                    }
                }
        }

        scope.launch {
            controller.seekEvents.collect {
                pushStateOnly(controller.playback.value, controller.audioConfig.value.playbackSpeed)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val st = controller.playback.value

        if (action == ACTION_STOP) {
            controller.pause()
            stopForegroundAndSelf(removeNotif = true)
            return START_NOT_STICKY
        }

        if (intent == null && st.currentTrack == null && !st.isPlaying) {
            stopForegroundAndSelf(removeNotif = true)
            return START_NOT_STICKY
        }

        // Promote to foreground immediately before dispatching actions (Android 8+ requirement)
        val promoted = promoteForeground(st)
        hasPromotedForeground = promoted || hasPromotedForeground

        when (action) {
            ACTION_PLAY_PAUSE -> controller.togglePlayPause()
            ACTION_NEXT -> controller.skipNext()
            ACTION_PREV -> controller.skipPrevious()
        }

        val updated = controller.playback.value
        updateArtworkIfNeeded(updated.currentTrack?.artworkUri)
        publishNotification(updated, controller.audioConfig.value.playbackSpeed)

        return if (updated.isPlaying || updated.isLoadingStream) START_STICKY else START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val st = controller.playback.value
        if (!st.isPlaying && !st.isLoadingStream) {
            stopForegroundAndSelf(removeNotif = true)
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun promoteForeground(st: PlaybackUiState): Boolean {
        return try {
            val notif = buildNotification(st)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIF_ID, notif)
            }
            isInForeground = true
            true
        } catch (e: Exception) {
            Log.w(TAG, "Unable to promote foreground service", e)
            isInForeground = false
            false
        }
    }

    private fun stopForegroundAndSelf(removeNotif: Boolean) {
        isInForeground = false
        ServiceCompat.stopForeground(
            this,
            if (removeNotif) ServiceCompat.STOP_FOREGROUND_REMOVE else ServiceCompat.STOP_FOREGROUND_DETACH
        )
        stopSelf()
    }

    private fun updateArtworkIfNeeded(uri: String?) {
        if (uri == cachedArtUri) return
        cachedArtUri = uri
        artLoadJob?.cancel()
        if (uri.isNullOrBlank()) {
            cachedArtBitmap = null
            return
        }
        artLoadJob = scope.launch {
            val req = ImageRequest.Builder(this@AuralisPlaybackService)
                .data(uri)
                .size(256, 256)
                .allowHardware(false)
                .build()
            val result = runCatching { applicationContext.imageLoader.execute(req) }.getOrNull()
            val bmp = (result as? SuccessResult)?.drawable?.toBitmap()
            if (cachedArtUri == uri && bmp != null) {
                cachedArtBitmap = bmp
                publishNotification(controller.playback.value, controller.audioConfig.value.playbackSpeed)
            }
        }
    }

    private fun pushStateOnly(st: PlaybackUiState, playbackSpeed: Float) {
        val code = when {
            st.isLoadingStream && !st.isPlaying -> PlaybackStateCompat.STATE_BUFFERING
            st.isPlaying -> PlaybackStateCompat.STATE_PLAYING
            st.currentTrack != null -> PlaybackStateCompat.STATE_PAUSED
            else -> PlaybackStateCompat.STATE_STOPPED
        }
        val speed = if (st.isPlaying) playbackSpeed else 0f
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SEEK_TO
                )
                .setState(code, controller.telemetry.positionMs.get().coerceAtLeast(0L), speed)
                .build()
        )
    }

    private fun publishNotification(st: PlaybackUiState, playbackSpeed: Float) {
        val tr = st.currentTrack
        val meta = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, tr?.id.orEmpty())
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, tr?.title ?: "Auralis")
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, tr?.artist ?: "Auralis")
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, tr?.album.orEmpty())
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, tr?.durationMs ?: 0L)
        cachedArtBitmap?.let { bmp ->
            meta.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, bmp)
        }
        session.setMetadata(meta.build())
        pushStateOnly(st, playbackSpeed)
        runCatching { nm.notify(NOTIF_ID, buildNotification(st)) }
    }

    private fun buildNotification(st: PlaybackUiState): Notification {
        val openPi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun actionPi(action: String, code: Int) = PendingIntent.getForegroundService(
            this, code, Intent(this, AuralisPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val deletePi = PendingIntent.getService(
            this, 4, Intent(this, AuralisPlaybackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val tr = st.currentTrack
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_auralis_monochrome)
            .setContentTitle(tr?.title ?: "Auralis")
            .setContentText(tr?.artist ?: "Ready to play")
            .setSubText(tr?.album?.takeIf { it.isNotBlank() })
            .setContentIntent(openPi)
            .setDeleteIntent(deletePi)
            .setOngoing(st.isPlaying)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Previous", actionPi(ACTION_PREV, 1))
            .addAction(
                if (st.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (st.isPlaying) "Pause" else "Play",
                actionPi(ACTION_PLAY_PAUSE, 2)
            )
            .addAction(android.R.drawable.ic_media_next, "Next", actionPi(ACTION_NEXT, 3))
            .setStyle(MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
        cachedArtBitmap?.let { builder.setLargeIcon(it) }
        return builder.build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_playback),
                    NotificationManager.IMPORTANCE_LOW
                ).apply { setShowBadge(false) }
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        hasPromotedForeground = false
        isInForeground = false
        runCatching { unregisterReceiver(noisyReceiver) }
        artLoadJob?.cancel()
        scope.cancel()
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    private data class MetaSnapshot(
        val id: String?,
        val title: String?,
        val artist: String?,
        val album: String?,
        val artworkUri: String?,
        val durationMs: Long,
        val isPlaying: Boolean,
        val isLoading: Boolean
    )
}
