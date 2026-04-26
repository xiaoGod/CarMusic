package com.xiao.cardmusic.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import com.xiao.cardmusic.model.Song

@UnstableApi
class Media3MusicPlayer(
    context: Context,
) : MusicPlayer {
    private val mainHandler = Handler(Looper.getMainLooper())

    // 1. 创建一个超大容量的缓冲控制器
    val customLoadControl = DefaultLoadControl.Builder()
        // 参数依次为：最小缓冲(毫秒), 最大缓冲, 播放前需缓冲, 缓冲耗尽后重新播放需缓冲
        // 把这些值拉到非常大，专治模拟器卡顿
        .setBufferDurationsMs(
            50000,  // minBufferMs
            50000,  // maxBufferMs
            2500,   // bufferForPlaybackMs
            5000    // bufferForPlaybackAfterRebufferMs
        ).build()
    private val exoPlayer = ExoPlayer.Builder(
        context,
        createRenderersFactory(context),
        createMediaSourceFactory(context),
    ).setLoadControl(customLoadControl).build().apply {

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
    }
    private var completionCallback: ((Long) -> Unit)? = null
    private var fadeStep = 0
    private var preloadedSongId: Long? = null

    override var currentSongId: Long? = null
        private set

    init {
        exoPlayer.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) {
                        currentSongId?.let { completionCallback?.invoke(it) }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    Log.w(
                        TAG,
                        "Playback error songId=$currentSongId code=${error.errorCodeName}",
                        error,
                    )
                }
            },
        )
    }

    override fun preload(song: Song) {
        if (currentSongId == song.id || preloadedSongId == song.id) return
        completionCallback = null
        currentSongId = null
        preloadedSongId = song.id
        mainHandler.removeCallbacksAndMessages(FADE_TOKEN)
        exoPlayer.volume = 0f
        exoPlayer.playWhenReady = false
        exoPlayer.setMediaItem(mediaItem(song))
        exoPlayer.prepare()
    }

    override fun isPreloaded(songId: Long): Boolean = preloadedSongId == songId

    override fun play(song: Song, onCompletion: (Long) -> Unit) {
        completionCallback = onCompletion
        currentSongId = song.id
        val canReusePreload = preloadedSongId == song.id
        preloadedSongId = null
        mainHandler.removeCallbacksAndMessages(FADE_TOKEN)
        exoPlayer.volume = 0f
        if (!canReusePreload) {
            exoPlayer.setMediaItem(mediaItem(song))
            exoPlayer.prepare()
        }
        exoPlayer.play()
        startFadeIn()
    }

    override fun pause() {
        exoPlayer.pause()
    }

    override fun resume(): Boolean {
        if (currentSongId == null) return false
        exoPlayer.play()
        return true
    }

    override fun seekTo(positionMs: Int) {
        exoPlayer.seekTo(positionMs.toLong().coerceAtLeast(0L))
    }

    override fun positionMs(): Int {
        return exoPlayer.currentPosition.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    override fun durationMs(): Int {
        val duration = exoPlayer.duration
        return if (duration == C.TIME_UNSET || duration <= 0) 0 else duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    override fun release() {
        mainHandler.removeCallbacksAndMessages(FADE_TOKEN)
        completionCallback = null
        currentSongId = null
        preloadedSongId = null
        exoPlayer.release()
    }

    private fun startFadeIn() {
        fadeStep = 0
        scheduleFadeStep()
    }

    private fun scheduleFadeStep() {
        mainHandler.postAtTime(
            {
                fadeStep += 1
                exoPlayer.volume = (fadeStep / FADE_STEPS.toFloat()).coerceIn(0f, 1f)
                if (fadeStep < FADE_STEPS) {
                    scheduleFadeStep()
                }
            },
            FADE_TOKEN,
            android.os.SystemClock.uptimeMillis() + FADE_STEP_MS,
        )
    }

    private fun assetUri(assetPath: String): Uri = Uri.parse("asset:///$assetPath")

    private fun mediaItem(song: Song): MediaItem {
        return MediaItem.Builder()
            .setUri(assetUri(song.assetPath))
            .setMimeType(MimeTypes.AUDIO_MPEG)
            .setMediaId(song.id.toString())
            .build()
    }

    private companion object {
        const val TAG = "Media3MusicPlayer"
        val FADE_TOKEN = Any()
        const val FADE_STEPS = 6
        const val FADE_STEP_MS = 20L

        fun createRenderersFactory(context: Context): DefaultRenderersFactory {
            return DefaultRenderersFactory(context)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
                .setEnableDecoderFallback(true)
                .setEnableAudioFloatOutput(false)
                .setEnableAudioOutputPlaybackParameters(false)
        }

        fun createMediaSourceFactory(context: Context): DefaultMediaSourceFactory {
            val extractorsFactory = DefaultExtractorsFactory()
                .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
                .setConstantBitrateSeekingEnabled(false)
                .setConstantBitrateSeekingAlwaysEnabled(false)
            return DefaultMediaSourceFactory(
                DefaultDataSource.Factory(context),
                extractorsFactory,
            )
        }
    }
}
