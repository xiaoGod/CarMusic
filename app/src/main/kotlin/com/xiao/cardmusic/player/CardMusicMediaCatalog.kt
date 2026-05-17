package com.xiao.cardmusic.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import com.xiao.cardmusic.AudioUtil
import com.xiao.cardmusic.R
import com.xiao.cardmusic.model.Song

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

    fun songItem(context: Context, song: Song, includeArtwork: Boolean = false): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artist)
            .setAlbumTitle(context.getString(R.string.app_name))
            .setDurationMs(song.durationMs.toLong())
            .setIsBrowsable(false)
            .setIsPlayable(true)
        if (includeArtwork) {
            metadataBuilder.setArtworkUri(AudioUtil.getCoverUriFromAssetsWithCache(context, song.assetPath))
        }
        return MediaItem.Builder()
            .setMediaId(song.id.toString())
            .setUri(assetUri(song.assetPath))
            .setMimeType(MimeTypes.AUDIO_MPEG)
            .setMediaMetadata(
                metadataBuilder.build(),
            )
            .build()
    }

    fun songItems(context: Context, songs: List<Song>, includeArtwork: Boolean = false): List<MediaItem> {
        return songs.map { song -> songItem(context, song, includeArtwork) }
    }

    private fun assetUri(assetPath: String): Uri = Uri.parse("asset:///$assetPath")


}
