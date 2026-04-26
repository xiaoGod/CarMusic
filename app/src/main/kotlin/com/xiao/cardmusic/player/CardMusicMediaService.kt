package com.xiao.cardmusic.player

import android.util.Log
import androidx.annotation.OptIn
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
import com.xiao.cardmusic.data.SongRepository
import com.xiao.cardmusic.model.Song

class CardMusicMediaService : MediaLibraryService() {
    private lateinit var songs: List<Song>
    private lateinit var player: ExoPlayer
    private var session: MediaLibrarySession? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        songs = SongRepository.loadSongs(this)
        player = ExoPlayer.Builder(
            this,
            createRenderersFactory(),
            createMediaSourceFactory(),
        ).build().apply {
            repeatMode = Player.REPEAT_MODE_ALL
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
                    }
                },
            )
        }
        session = MediaLibrarySession.Builder(this, player, LibraryCallback()).build()
        // ====== 【核心修复：给播放器装载初始数据】 ======
        if (songs.isNotEmpty()) {
            // 1. 将你的本地歌曲列表转化为包含完整 Metadata（含封面 ByteArray）的 MediaItem
            val initialMediaItems = songs.map { song ->
                CardMusicMediaCatalog.songItem(this@CardMusicMediaService, song)
            }

            // 2. 将列表塞给底层播放器
            player.setMediaItems(initialMediaItems)

            // 3. 极其关键的一步：让播放器开始解析媒体并进入准备状态！
            // 这一步会触发系统的 onMediaMetadataChanged 回调，车机卡片就会瞬间拿到封面并亮起！
            player.prepare()

            // 可选：如果你希望打开模拟器直接出声测试，可以解除下面这行的注释
            // player.play()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return session
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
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
            if (parentId != CardMusicMediaCatalog.ROOT_ID) {
                return Futures.immediateFuture(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))
            }
            val items = ImmutableList.copyOf(CardMusicMediaCatalog.songItems(this@CardMusicMediaService, songs))
            return Futures.immediateFuture(LibraryResult.ofItemList(items, params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val song = songs.firstOrNull { it.id.toString() == mediaId }
                ?: return Futures.immediateFuture(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))
            return Futures.immediateFuture(
                LibraryResult.ofItem(CardMusicMediaCatalog.songItem(this@CardMusicMediaService, song), null),
            )
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            val resolved = mediaItems.mapNotNull { requested ->
                val mediaId = requested.mediaId
                songs.firstOrNull { song -> song.id.toString() == mediaId }?.let { song ->
                    CardMusicMediaCatalog.songItem(this@CardMusicMediaService, song)
                } ?: requested.takeIf { it.localConfiguration != null }
            }.toMutableList()
            return Futures.immediateFuture(resolved)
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
