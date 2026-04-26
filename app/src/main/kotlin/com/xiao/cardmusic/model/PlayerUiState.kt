package com.xiao.cardmusic.model

data class PlayerUiState(
    val currentSongId: Long,
    val isPlaying: Boolean,
    val selectedTab: LibraryTab,
    val currentPage: PlayerPage,
)

enum class LibraryTab {
    AllSongs,
    Favorites,
}

enum class PlayerPage {
    Library,
    NowPlaying,
}
