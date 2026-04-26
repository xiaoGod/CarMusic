package com.xiao.cardmusic.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import com.xiao.cardmusic.R
import com.xiao.cardmusic.model.Song
import java.io.File

object CardMusicMediaCatalog {
    const val ROOT_ID = "cardmusic_root"

    fun rootItem(context: Context): MediaItem {
        return MediaItem.Builder()
            .setMediaId(ROOT_ID)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(context.getString(R.string.app_name))
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build(),
            )
            .build()
    }

    fun songItem(context: Context, song: Song): MediaItem {
        return MediaItem.Builder()
            .setMediaId(song.id.toString())
            .setUri(assetUri(song.assetPath))
            .setMimeType(MimeTypes.AUDIO_MPEG)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artist)
                    .setAlbumTitle(context.getString(R.string.app_name))
                    .setArtworkUri(artworkUri(context,song.artist))
                    .setDurationMs(song.durationMs.toLong())
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .build(),
            )
            .build()
    }

    fun songItems(context: Context, songs: List<Song>): List<MediaItem> {
        return songs.map { song -> songItem(context, song) }
    }

    private fun assetUri(assetPath: String): Uri = Uri.parse("asset:///$assetPath")

    private fun artworkUri(context: Context,assetPath: String): Uri {
        val cacheFile = File(context.cacheDir, "cover_$assetPath.jpg")
        if (cacheFile.exists()) {
            Log.e("music",Uri.fromFile(cacheFile).toString())
            return Uri.fromFile(cacheFile)
        }

        return Uri.parse("android.resource://${context.packageName}/${R.drawable.ic_launcher_foreground}")
    }
}
