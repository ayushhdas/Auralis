package com.auralis.player

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.auralis.player.data.model.TrackItem
import com.auralis.player.data.model.TrackSource
import com.auralis.player.data.model.VideoItem
import com.auralis.player.data.online.OnlineMusicRepository
import com.auralis.player.ui.AuralisRoot
import java.security.MessageDigest

class MainActivity : ComponentActivity() {
    private var isInPipState by mutableStateOf(false)
    private var incomingVideoState by mutableStateOf<VideoItem?>(null)
    private var currentVideoAspect by mutableStateOf(16f / 9f)
    private var handledLaunchIntent = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val grantedAnyMedia = results.entries.any { (perm, ok) ->
            ok && (perm == Manifest.permission.READ_MEDIA_AUDIO ||
                perm == Manifest.permission.READ_MEDIA_VIDEO ||
                perm == Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (grantedAnyMedia || hasMediaPermission()) {
            (application as AuralisApp).controller.refreshLocalLibrary()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handledLaunchIntent = savedInstanceState?.getBoolean(KEY_INTENT_HANDLED) ?: false

        val app = application as AuralisApp
        if (hasMediaPermission()) {
            app.controller.refreshLocalLibrary()
        } else {
            requestMissingPermissions()
        }

        if (!handledLaunchIntent) {
            handleIncomingIntent(intent)
            handledLaunchIntent = true
        }

        setContent {
            AuralisRoot(
                controller = app.controller,
                prefsRepo = app.prefsRepo,
                isInPip = isInPipState,
                incomingVideo = incomingVideoState,
                onConsumeIncomingVideo = { incomingVideoState = null },
                onVideoAspectChanged = { ratio ->
                    if (ratio.isFinite() && ratio in 0.45f..2.5f) currentVideoAspect = ratio
                },
                onEnterPip = { enterVideoPip() },
                onRequestMediaPermission = { requestMissingPermissions() }
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_INTENT_HANDLED, handledLaunchIntent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipState = isInPictureInPictureMode
    }

    private fun enterVideoPip() {
        runCatching {
            val clamped = currentVideoAspect.coerceIn(0.45f, 2.38f)
            val ratio = if (clamped >= 1f) {
                Rational((clamped * 1000).toInt(), 1000)
            } else {
                Rational(1000, (1000f / clamped).toInt())
            }
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(ratio)
                .build()
            enterPictureInPictureMode(params)
        }
    }

    private fun hasMediaPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestMissingPermissions() {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= 33) {
                add(Manifest.permission.READ_MEDIA_AUDIO)
                add(Manifest.permission.READ_MEDIA_VIDEO)
                add(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            if (Build.VERSION.SDK_INT >= 31) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }
        val missing = candidates.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        } else {
            (application as AuralisApp).controller.refreshLocalLibrary()
        }
    }

    private fun stableHashId(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return buildString(16) {
            for (i in 0 until 8) append("%02x".format(digest[i]))
        }
    }

    private fun resolveDisplayName(uri: android.net.Uri): String {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx)?.substringBeforeLast('.')?.trim()
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
            ?: "Media File"
    }

    private fun handleIncomingIntent(intent: Intent?) {
        intent ?: return
        val app = application as AuralisApp
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                val mime = intent.type ?: runCatching { contentResolver.getType(uri) }.getOrNull().orEmpty()
                if (intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0) {
                    runCatching {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                val title = resolveDisplayName(uri)
                val extId = "ext_${stableHashId(uri.toString())}"
                if (mime.startsWith("video/")) {
                    incomingVideoState = VideoItem(
                        id = extId,
                        title = title,
                        contentUri = uri.toString(),
                        isOnline = false
                    )
                } else {
                    val tr = TrackItem(
                        id = extId,
                        title = title,
                        artist = "External File",
                        contentUri = uri.toString(),
                        mimeType = mime,
                        source = TrackSource.LOCAL
                    )
                    app.controller.playSingleTrack(tr)
                }
            }
            Intent.ACTION_SEND -> {
                val shared = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                val vid = OnlineMusicRepository.extractVideoId(shared)
                if (vid == null) {
                    app.controller.showMessage("No YouTube video link found in shared text")
                    return
                }
                incomingVideoState = VideoItem(
                    id = "ytvid_$vid",
                    title = "Shared Video",
                    contentUri = "https://www.youtube.com/watch?v=$vid",
                    thumbnailUri = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                    isOnline = true,
                    onlineVideoId = vid
                )
            }
        }
    }

    companion object {
        private const val KEY_INTENT_HANDLED = "auralis_intent_handled"
    }
}
