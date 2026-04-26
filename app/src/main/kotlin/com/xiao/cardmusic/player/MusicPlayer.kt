package com.xiao.cardmusic.player

import com.xiao.cardmusic.model.Song

interface MusicPlayer {
    val currentSongId: Long?

    fun preload(song: Song)

    fun isPreloaded(songId: Long): Boolean

    fun play(song: Song, onCompletion: (Long) -> Unit)

    fun pause()

    fun resume(): Boolean

    fun seekTo(positionMs: Int)

    fun positionMs(): Int

    fun durationMs(): Int

    fun release()
}
