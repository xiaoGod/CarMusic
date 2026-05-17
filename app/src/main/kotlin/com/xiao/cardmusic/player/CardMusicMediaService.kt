package com.xiao.cardmusic.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.xiao.cardmusic.data.SongRepository
import com.xiao.cardmusic.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CancellationException

class CardMusicMediaService : MediaLibraryService() {
    private var songs: List<Song> = emptyList()
    private lateinit var player: ExoPlayer
    private lateinit var songsDeferred: Deferred<List<Song>>
    private var session: MediaLibrarySession? = null

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && ::player.isInitialized) {
                player.pause()
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        initializePlayer()
        registerNoisyReceiver()
        songsDeferred = loadSongsAsync()

        serviceScope.launch {
            val loadedSongs = songsDeferred.await()
            songs = loadedSongs
            if (loadedSongs.isNotEmpty() && player.mediaItemCount == 0) {
                player.setMediaItems(CardMusicMediaCatalog.songItems(this@CardMusicMediaService, loadedSongs))
                player.prepare()
                Log.d(TAG, "Loaded ${loadedSongs.size} songs for media session")
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun initializePlayer() {
        player = ExoPlayer.Builder(
            this,
            createRenderersFactory(),
            createMediaSourceFactory(),
        ).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            trackSelectionParameters = trackSelectionParameters
                .buildUpon()
                .setAudioOffloadPreferences(
                    TrackSelectionParameters.AudioOffloadPreferences.Builder()
                        .setAudioOffloadMode(
                            TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED,
                        )
                        .build(),
                )
                .build()
            addListener(
                object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Log.w(TAG, "Playback error code=${error.errorCodeName}", error)
                        if (mediaItemCount > 1) {
                            seekToNextMediaItem()
                            prepare()
                            play()
                        } else {
                            pause()
                        }
                    }
                },
            )
        }
        session = MediaLibrarySession.Builder(this, player, LibraryCallback()).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return session
    }

    override fun onDestroy() {
        serviceScope.cancel()
        runCatching { unregisterReceiver(noisyReceiver) }
        session?.release()
        session = null
        if (::player.isInitialized) {
            player.release()
        }
        super.onDestroy()
    }

    private fun loadSongsAsync(): Deferred<List<Song>> {
        return serviceScope.async {
            runCatching {
                withContext(Dispatchers.IO) {
                    SongRepository.loadSongs(this@CardMusicMediaService)
                }
            }.onFailure { error ->
                Log.e(TAG, "Failed to load songs", error)
            }.getOrDefault(emptyList())
        }
    }

    private fun <T> withLoadedSongs(block: (List<Song>) -> T): ListenableFuture<T> {
        val future = SettableFuture.create<T>()
        val job = serviceScope.launch {
            runCatching {
                block(songsDeferred.await())
            }.onSuccess { result ->
                if (!future.isCancelled) {
                    future.set(result)
                }
            }.onFailure { error ->
                if (!future.isCancelled) {
                    future.setException(error)
                }
            }
        }
        job.invokeOnCompletion { cause ->
            if (cause is CancellationException && !future.isDone) {
                future.setException(cause)
            }
        }
        return future
    }

    private fun registerNoisyReceiver() {
        ContextCompat.registerReceiver(
            this,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            return Futures.immediateFuture(
                LibraryResult.ofItem(CardMusicMediaCatalog.rootItem(this@CardMusicMediaService), params),
            )
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            return withLoadedSongs { loadedSongs ->
                if (parentId != CardMusicMediaCatalog.ROOT_ID) {
                    LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                } else {
                    val pagedSongs = if (page < 0 || pageSize <= 0) {
                        loadedSongs
                    } else {
                        val fromIndex = page * pageSize
                        if (fromIndex >= loadedSongs.size) {
                            emptyList()
                        } else {
                            loadedSongs.subList(fromIndex, (fromIndex + pageSize).coerceAtMost(loadedSongs.size))
                        }
                    }
                    val items = ImmutableList.copyOf(
                        CardMusicMediaCatalog.songItems(this@CardMusicMediaService, pagedSongs),
                    )
                    LibraryResult.ofItemList(items, params)
                }
            }
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            return withLoadedSongs { loadedSongs ->
                val song = loadedSongs.firstOrNull { it.id.toString() == mediaId }
                if (song == null) {
                    LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
                } else {
                    LibraryResult.ofItem(CardMusicMediaCatalog.songItem(this@CardMusicMediaService, song), null)
                }
            }
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            return withLoadedSongs { loadedSongs ->
                mediaItems.mapNotNull { requested ->
                    val mediaId = requested.mediaId
                    loadedSongs.firstOrNull { song -> song.id.toString() == mediaId }?.let { song ->
                        CardMusicMediaCatalog.songItem(this@CardMusicMediaService, song)
                    } ?: requested.takeIf { it.localConfiguration != null }
                }.toMutableList()
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun createRenderersFactory(): DefaultRenderersFactory {
        return DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableDecoderFallback(true)
            .setEnableAudioFloatOutput(false)
            .setEnableAudioOutputPlaybackParameters(false)
    }

    @OptIn(UnstableApi::class)
    private fun createMediaSourceFactory(): DefaultMediaSourceFactory {
        val extractorsFactory = DefaultExtractorsFactory()
            .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
            .setConstantBitrateSeekingEnabled(false)
            .setConstantBitrateSeekingAlwaysEnabled(false)
        return DefaultMediaSourceFactory(
            DefaultDataSource.Factory(this),
            extractorsFactory,
        )
    }

    private companion object {
        const val TAG = "CardMusicMediaService"
    }
}
