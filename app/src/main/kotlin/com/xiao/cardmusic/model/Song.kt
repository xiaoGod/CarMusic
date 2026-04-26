package com.xiao.cardmusic.model

data class Song(
    val id: Long,
    val displayName: String,
    val title: String,
    val artist: String,
    val durationMs: Int,
    val assetPath: String,
    val lyricAssetPath: String?,
    var favorite: Boolean = false,
) {
    fun durationText(): String = durationMs.toTimeText()
}

fun Int.toTimeText(): String {
    val totalSeconds = (this / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}
