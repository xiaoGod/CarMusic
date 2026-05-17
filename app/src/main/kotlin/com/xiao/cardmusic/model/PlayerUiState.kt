package com.xiao.cardmusic.model

data class PlayerUiState(
    val currentSongId: Long,
    val isPlaying: Boolean,
    val selectedTab: LibraryTab,
    val currentPage: PlayerPage,
) {
    val hasCurrentSong: Boolean get() = currentSongId != NO_SONG_ID

    companion object {
        const val NO_SONG_ID = -1L
    }
}

enum class LibraryTab {
    AllSongs,
    Favorites,
}

enum class PlayerPage {
    Library,
    NowPlaying,
}
