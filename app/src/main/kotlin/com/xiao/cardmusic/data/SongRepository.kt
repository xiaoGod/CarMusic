package com.xiao.cardmusic.data

import android.content.Context
import android.media.MediaMetadataRetriever
import com.xiao.cardmusic.AudioUtil
import com.xiao.cardmusic.model.Song

object SongRepository {
    fun loadSongs(context: Context): MutableList<Song> {
        val assetManager = context.assets
        val lyricNames = assetManager.list("lyrics").orEmpty().toSet()
        return assetManager.list("")
            .orEmpty()
            .filter { it.endsWith(".mp3", ignoreCase = true) }
            .sorted()
            .mapIndexed { index, fileName ->
                val displayName = fileName.removeSuffix(".mp3")
                val lyricFileName = "$displayName.lrc"
                val lyricPath = if (lyricNames.contains(lyricFileName)) "lyrics/$lyricFileName" else null
                val parsed = parseDisplayName(displayName)
                Song(
                    id = index.toLong() + 1L,
                    displayName = displayName,
                    title = parsed.title,
                    artist = parsed.artist,
                    durationMs = readDurationMs(context, fileName),
                    assetPath = fileName,
                    lyricAssetPath = lyricPath,
                )
            }
            .toMutableList()
    }

    private fun parseDisplayName(displayName: String): ParsedSongName {
        val parts = displayName.split(" - ", limit = 2)
        return if (parts.size == 2) {
            ParsedSongName(artist = parts[0], title = parts[1])
        } else {
            ParsedSongName(artist = "未知歌手", title = displayName)
        }
    }

    private fun readDurationMs(context: Context, assetPath: String): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            context.assets.openFd(assetPath).use { afd ->
                retriever.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull() ?: 0
            }
        } catch (_: RuntimeException) {
            0
        } finally {
            retriever.release()
        }
    }

    private data class ParsedSongName(
        val artist: String,
        val title: String,
    )
}
