package com.auralis.player

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.auralis.player.audio.AuralisAudioEngine
import com.auralis.player.data.db.AuralisDatabase
import com.auralis.player.data.library.LocalMediaRepository
import com.auralis.player.data.online.LyricsEngine
import com.auralis.player.data.online.NewPipeBootstrap
import com.auralis.player.data.online.OnlineMusicRepository
import com.auralis.player.data.prefs.PreferencesRepository
import com.auralis.player.service.AuralisPlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AuralisApp : Application(), ImageLoaderFactory {
    lateinit var prefsRepo: PreferencesRepository
        private set
    lateinit var db: AuralisDatabase
        private set
    lateinit var controller: AuralisPlaybackController
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Warm up NewPipe off the main thread to avoid cold-start jank
        appScope.launch { NewPipeBootstrap.ensureInitialized() }
        prefsRepo = PreferencesRepository(this)
        db = AuralisDatabase.build(this)
        val localRepo = LocalMediaRepository(this)
        val onlineRepo = OnlineMusicRepository(this)
        val lyricsEngine = LyricsEngine(db.lyricsDao())
        val audioEngine = AuralisAudioEngine(this)
        controller = AuralisPlaybackController(
            context = this,
            db = db,
            prefsRepo = prefsRepo,
            localRepo = localRepo,
            onlineRepo = onlineRepo,
            lyricsEngine = lyricsEngine,
            audioEngine = audioEngine
        )
    }

    /**
     * Global Coil ImageLoader with VideoFrameDecoder so local video cards
     * display crisp real thumbnail frames from the shared memory/disk cache.
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(NewPipeBootstrap.sharedHttpClient)
        .components {
            add(VideoFrameDecoder.Factory())
        }
        .memoryCache {
            MemoryCache.Builder(this).maxSizePercent(0.22).build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("image_cache"))
                .maxSizeBytes(IMAGE_DISK_CACHE_BYTES)
                .build()
        }
        .crossfade(true)
        .build()

    companion object {
        private const val IMAGE_DISK_CACHE_BYTES = 120L * 1024 * 1024
    }
}
