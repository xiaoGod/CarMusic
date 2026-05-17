package com.xiao.cardmusic.ui

import android.content.ComponentName
import android.content.Context
import android.graphics.Rect
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.common.util.concurrent.ListenableFuture
import com.xiao.cardmusic.R
import com.xiao.cardmusic.data.ArtworkRepository
import com.xiao.cardmusic.data.LyricParser
import com.xiao.cardmusic.data.SongRepository
import com.xiao.cardmusic.model.LibraryTab
import com.xiao.cardmusic.model.LyricLine
import com.xiao.cardmusic.model.PlayerPage
import com.xiao.cardmusic.model.PlayerUiState
import com.xiao.cardmusic.model.PlayerUiState.Companion.NO_SONG_ID
import com.xiao.cardmusic.model.Song
import com.xiao.cardmusic.model.toTimeText
import com.xiao.cardmusic.player.CardMusicMediaCatalog
import com.xiao.cardmusic.player.CardMusicMediaService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first

private val Context.playerStateDataStore by preferencesDataStore(name = "player_state")

class MainActivity : AppCompatActivity() {
    private val songs: MutableList<Song> = mutableListOf()
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val musicAdapter = SongAdapter(::onSongSelected)
    private val lyricCache = mutableMapOf<Long, List<LyricLine>>()
    private val progressHandler = Handler(Looper.getMainLooper())
    private var lyricsVisible = false
    private var searchQuery = ""
    private var songLoadState: SongLoadState = SongLoadState.Loading
    private var pendingPlaySongId: Long? = null
    private var currentArtworkJob: Job? = null
    private var drivingRestricted: Boolean = false
    private lateinit var carUxRestrictionMonitor: CarUxRestrictionMonitor
    private lateinit var state: PlayerUiState

    private lateinit var libraryPage: View
    private lateinit var playerPage: View
    private lateinit var topAlbum: ImageView
    private lateinit var topTitle: TextView
    private lateinit var topArtist: TextView
    private lateinit var topSubtitle: TextView
    private lateinit var topRemainingTime: TextView
    private lateinit var topProgressFill: View
    private lateinit var topFavoriteButton: ImageButton
    private lateinit var topPlayButton: ImageButton
    private lateinit var searchField: View
    private lateinit var searchInput: EditText
    private lateinit var clearSearchButton: ImageButton
    private lateinit var favoritesTab: View
    private lateinit var streamingTab: View
    private lateinit var favoritesTabLabel: TextView
    private lateinit var streamingTabLabel: TextView
    private lateinit var favoritesTabIndicator: View
    private lateinit var streamingTabIndicator: View
    private lateinit var playerTitle: TextView
    private lateinit var playerArtist: TextView
    private lateinit var currentTime: TextView
    private lateinit var totalTime: TextView
    private lateinit var progressFill: View
    private lateinit var favoriteButton: ImageButton
    private lateinit var lyricsButton: ImageButton
    private lateinit var playerPlayButton: ImageButton
    private lateinit var playerAlbum: ImageView
    private lateinit var lyricPanel: View
    private lateinit var lyricPrevious: TextView
    private lateinit var lyricCurrent: TextView
    private lateinit var lyricNext: TextView
    private lateinit var musicRecyclerView: RecyclerView
    private lateinit var emptyStateView: TextView

    private var renderedPage: PlayerPage? = null
    private var renderedTab: LibraryTab? = null
    private var renderedStationSongIds: List<Long> = emptyList()
    private var renderedListCurrentSongId: Long = -1L
    private var renderedCurrentSongId: Long = -1L
    private var renderedIsPlaying: Boolean? = null
    private var renderedFavoriteSongId: Long = -1L
    private var renderedFavorite: Boolean? = null
    private var renderedLyricsVisible: Boolean? = null
    private var renderedLyricIndex: Int = Int.MIN_VALUE
    private var renderedProgressWidth: Int = -1
    private var renderedTopProgressWidth: Int = -1
    private var lastTrackSwitchAt: Long = 0L

    private val progressRunnable = object : Runnable {
        override fun run() {
            renderProgressAndLyrics()
            if (state.isPlaying) {
                progressHandler.postDelayed(this, PROGRESS_TICK_MS)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureWindow()

        state = PlayerUiState(
            currentSongId = NO_SONG_ID,
            isPlaying = false,
            selectedTab = LibraryTab.AllSongs,
            currentPage = PlayerPage.Library,
        )
        setContentView(R.layout.activity_main)
        bindViews()
        bindEvents()
        carUxRestrictionMonitor = CarUxRestrictionMonitor(this) { restricted ->
            runOnUiThread {
                if (drivingRestricted != restricted) {
                    drivingRestricted = restricted
                    if (restricted && searchInput.hasFocus()) {
                        searchInput.clearFocus()
                        hideKeyboard()
                    }
                    renderDrivingRestrictions()
                }
            }
        }
        carUxRestrictionMonitor.start()
        render()
        connectMediaController()
        loadSongs()
    }

    override fun onDestroy() {
        progressHandler.removeCallbacks(progressRunnable)
        currentArtworkJob?.cancel()
        carUxRestrictionMonitor.stop()
        controller?.removeListener(controllerListener)
        controllerFuture?.let(MediaController::releaseFuture)
        controllerFuture = null
        controller = null
        super.onDestroy()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN && currentFocus == searchInput && !isTouchInside(searchField, event)) {
            searchInput.clearFocus()
            hideKeyboard()
        }
        return super.dispatchTouchEvent(event)
    }

    private fun configureWindow() {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val backgroundColor = ContextCompat.getColor(this, R.color.app_background)
        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor
        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        window.decorView.systemUiVisibility = if (nightMode == Configuration.UI_MODE_NIGHT_YES) {
            0
        } else {
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
    }

    private fun bindViews() {
        libraryPage = findViewById(R.id.libraryPage)
        playerPage = findViewById(R.id.playerPage)
        topAlbum = findViewById(R.id.topAlbum)
        topTitle = findViewById(R.id.topTitle)
        topArtist = findViewById(R.id.topArtist)
        topSubtitle = findViewById(R.id.topSubtitle)
        topRemainingTime = findViewById(R.id.topRemainingTime)
        topProgressFill = findViewById(R.id.topProgressFill)
        topFavoriteButton = findViewById(R.id.topFavoriteButton)
        topPlayButton = findViewById(R.id.topPlayButton)
        searchField = findViewById(R.id.searchField)
        searchInput = findViewById(R.id.searchInput)
        clearSearchButton = findViewById(R.id.clearSearchButton)
        favoritesTab = findViewById(R.id.favoritesTab)
        streamingTab = findViewById(R.id.streamingTab)
        favoritesTabLabel = findViewById(R.id.favoritesTabLabel)
        streamingTabLabel = findViewById(R.id.streamingTabLabel)
        favoritesTabIndicator = findViewById(R.id.favoritesTabIndicator)
        streamingTabIndicator = findViewById(R.id.streamingTabIndicator)
        playerTitle = findViewById(R.id.playerTitle)
        playerArtist = findViewById(R.id.playerArtist)
        currentTime = findViewById(R.id.currentTime)
        totalTime = findViewById(R.id.totalTime)
        progressFill = findViewById(R.id.progressFill)
        favoriteButton = findViewById(R.id.favoriteButton)
        lyricsButton = findViewById(R.id.lyricsButton)
        playerPlayButton = findViewById(R.id.playerPlayButton)
        playerAlbum = findViewById(R.id.playerAlbum)
        lyricPanel = findViewById(R.id.lyricPanel)
        lyricPrevious = findViewById(R.id.lyricPrevious)
        lyricCurrent = findViewById(R.id.lyricCurrent)
        lyricNext = findViewById(R.id.lyricNext)
        musicRecyclerView = findViewById(R.id.musicRecyclerView)
        emptyStateView = findViewById(R.id.emptyStateView)

        musicRecyclerView.apply {
            layoutManager = GridLayoutManager(this@MainActivity, MUSIC_COLUMNS)
            adapter = musicAdapter
        }
    }

    private fun bindEvents() {
        findViewById<View>(R.id.topInfoArea).setOnClickListener { showPlayerPage() }
        topAlbum.setOnClickListener { showPlayerPage() }
        findViewById<ImageButton>(R.id.topExpandButton).setOnClickListener { showPlayerPage() }
        findViewById<ImageButton>(R.id.collapseButton).setOnClickListener {
            state = state.copy(currentPage = PlayerPage.Library)
            render()
        }
        findViewById<ImageButton>(R.id.topPrevButton).setOnClickListener { previousSong() }
        findViewById<ImageButton>(R.id.playerPrevButton).setOnClickListener { previousSong() }
        findViewById<ImageButton>(R.id.topNextButton).setOnClickListener { nextSong() }
        findViewById<ImageButton>(R.id.playerNextButton).setOnClickListener { nextSong() }
        topPlayButton.setOnClickListener { togglePlay() }
        playerPlayButton.setOnClickListener { togglePlay() }
        topFavoriteButton.setOnClickListener { toggleFavorite() }
        favoriteButton.setOnClickListener { toggleFavorite() }
        favoritesTab.setOnClickListener { selectTab(LibraryTab.Favorites) }
        streamingTab.setOnClickListener { selectTab(LibraryTab.AllSongs) }
        clearSearchButton.setOnClickListener {
            searchInput.text.clear()
            searchInput.requestFocus()
        }
        searchInput.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

                override fun afterTextChanged(s: Editable?) {
                    val nextQuery = s?.toString().orEmpty()
                    if (searchQuery == nextQuery) return
                    searchQuery = nextQuery
                    clearSearchButton.isVisible = nextQuery.isNotEmpty()
                    renderedStationSongIds = emptyList()
                    renderedListCurrentSongId = -1L
                    renderSongList()
                }
            },
        )
        lyricsButton.setOnClickListener { toggleLyrics() }
        playerAlbum.setOnClickListener { toggleLyrics() }
        lyricPanel.setOnClickListener { toggleLyrics() }
    }

    private fun render() {
        val currentSong = currentSongOrNull()
        renderPageVisibility()
        renderTabs()
        renderSongList()
        renderCurrentSong(currentSong)
        renderPlaybackControls()
        renderFavorite(currentSong)
        renderLyricsVisibility()
        renderDrivingRestrictions()
        renderProgressAndLyrics()
    }

    private fun loadSongs() {
        songLoadState = SongLoadState.Loading
        renderSongList()
        lifecycleScope.launch {
            val (loadedSongs, preferences) = withContext(Dispatchers.IO) {
                SongRepository.loadSongs(this@MainActivity) to playerStateDataStore.data.first()
            }
            val favoriteIds = preferences[FAVORITE_IDS_KEY]
                ?.split(",")
                ?.mapNotNull { it.toLongOrNull() }
                ?.toSet()
                .orEmpty()
            loadedSongs.forEach { song ->
                song.favorite = song.id in favoriteIds
            }
            val restoredSongId = preferences[CURRENT_SONG_ID_KEY]
                ?.takeIf { id -> loadedSongs.any { it.id == id } }
                ?: loadedSongs.firstOrNull()?.id
                ?: NO_SONG_ID
            val restoredTab = preferences[SELECTED_TAB_KEY]
                ?.let { runCatching { LibraryTab.valueOf(it) }.getOrNull() }
                ?: LibraryTab.AllSongs
            lyricsVisible = preferences[LYRICS_VISIBLE_KEY] ?: false
            songs.clear()
            songs.addAll(loadedSongs)
            songLoadState = if (loadedSongs.isEmpty()) SongLoadState.Empty else SongLoadState.Ready
            state = state.copy(
                currentSongId = restoredSongId,
                isPlaying = false,
                selectedTab = restoredTab,
            )
            resetRenderedSongState()
            render()
            executePendingPlayIfReady()
        }
    }

    private fun resetRenderedSongState() {
        renderedStationSongIds = emptyList()
        renderedListCurrentSongId = NO_SONG_ID
        renderedCurrentSongId = NO_SONG_ID
        renderedIsPlaying = null
        renderedFavoriteSongId = NO_SONG_ID
        renderedFavorite = null
        renderedLyricIndex = Int.MIN_VALUE
        renderedProgressWidth = -1
        renderedTopProgressWidth = -1
    }

    private fun renderPageVisibility() {
        if (renderedPage == state.currentPage) return
        libraryPage.isVisible = state.currentPage == PlayerPage.Library
        playerPage.isVisible = state.currentPage == PlayerPage.NowPlaying
        renderedPage = state.currentPage
    }

    private fun renderTabs() {
        if (renderedTab == state.selectedTab) return
        val favoritesSelected = state.selectedTab == LibraryTab.Favorites
        favoritesTabIndicator.isVisible = favoritesSelected
        streamingTabIndicator.isVisible = !favoritesSelected
        favoritesTabLabel.alpha = if (favoritesSelected) 1f else 0.4f
        streamingTabLabel.alpha = if (favoritesSelected) 0.4f else 1f
        renderedTab = state.selectedTab
    }

    private fun renderSongList() {
        if (songLoadState != SongLoadState.Ready) {
            musicRecyclerView.isVisible = false
            emptyStateView.isVisible = true
            emptyStateView.text = when (songLoadState) {
                SongLoadState.Loading -> getString(R.string.loading_music)
                SongLoadState.Empty -> getString(R.string.empty_music_library)
                SongLoadState.Error -> getString(R.string.music_load_error)
                SongLoadState.Ready -> ""
            }
            if (renderedStationSongIds.isNotEmpty()) {
                musicAdapter.submitSongs(emptyList())
                renderedStationSongIds = emptyList()
            }
            musicAdapter.setPlaybackState(NO_SONG_ID, false)
            return
        }
        val sourceSongs = if (state.selectedTab == LibraryTab.Favorites) {
            songs.filter { it.favorite }
        } else {
            songs
        }
        val stationSongs = SongSearchMatcher.filter(sourceSongs, searchQuery)
        val stationSongIds = stationSongs.map { it.song.id }
        val emptyMessage = when {
            state.selectedTab == LibraryTab.Favorites && sourceSongs.isEmpty() -> getString(R.string.empty_favorites)
            stationSongs.isEmpty() -> getString(R.string.empty_search_results)
            else -> null
        }
        musicRecyclerView.isVisible = emptyMessage == null
        emptyStateView.isVisible = emptyMessage != null
        emptyStateView.text = emptyMessage.orEmpty()

        if (renderedStationSongIds != stationSongIds) {
            musicAdapter.submitSongs(stationSongs)
            renderedStationSongIds = stationSongIds
            renderedListCurrentSongId = -1L
        }
        if (renderedListCurrentSongId != state.currentSongId) {
            musicAdapter.setPlaybackState(state.currentSongId, state.isPlaying)
            renderedListCurrentSongId = state.currentSongId
        }
    }

    private fun renderCurrentSong(currentSong: Song?) {
        if (currentSong == null) {
            topTitle.text = ""
            topArtist.text = ""
            topSubtitle.text = ""
            playerTitle.text = ""
            playerArtist.text = ""
            totalTime.text = "00:00"
            topAlbum.setImageDrawable(null)
            playerAlbum.setImageDrawable(null)
            renderedCurrentSongId = NO_SONG_ID
            return
        }
        if (renderedCurrentSongId == currentSong.id) return
        topTitle.text = currentSong.title
        topArtist.text = currentSong.artist
        topSubtitle.text = currentSong.displayName
        playerTitle.text = currentSong.title
        playerArtist.text = currentSong.artist
        totalTime.text = currentSong.durationText()
        applyCurrentCover(currentSong)
        renderedCurrentSongId = currentSong.id
        renderedLyricIndex = Int.MIN_VALUE
        renderedProgressWidth = -1
        renderedTopProgressWidth = -1
    }

    private fun renderPlaybackControls() {
        val hasSongs = songLoadState == SongLoadState.Ready && songs.isNotEmpty()
        val controls = listOf(
            topPlayButton,
            playerPlayButton,
            findViewById<ImageButton>(R.id.topPrevButton),
            findViewById<ImageButton>(R.id.playerPrevButton),
            findViewById<ImageButton>(R.id.topNextButton),
            findViewById<ImageButton>(R.id.playerNextButton),
        )
        controls.forEach { button ->
            button.isEnabled = hasSongs
            button.alpha = if (hasSongs) 1f else 0.35f
        }
        topFavoriteButton.isEnabled = hasSongs
        favoriteButton.isEnabled = hasSongs
        topFavoriteButton.alpha = if (hasSongs) 1f else 0.35f
        favoriteButton.alpha = if (hasSongs) 1f else 0.35f
        if (renderedIsPlaying == state.isPlaying && hasSongs) return
        val playIcon = if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        topPlayButton.setImageResource(playIcon)
        playerPlayButton.setImageResource(playIcon)
        musicAdapter.setPlaybackState(if (hasSongs) state.currentSongId else NO_SONG_ID, state.isPlaying)
        renderedIsPlaying = state.isPlaying
    }

    private fun renderFavorite(currentSong: Song?) {
        if (currentSong == null) {
            val disabledColor = color(R.color.app_text_tertiary)
            topFavoriteButton.imageTintList = ColorStateList.valueOf(disabledColor)
            favoriteButton.imageTintList = ColorStateList.valueOf(disabledColor)
            renderedFavoriteSongId = NO_SONG_ID
            renderedFavorite = false
            return
        }
        if (renderedFavoriteSongId == currentSong.id && renderedFavorite == currentSong.favorite) return
        val favoriteColor = color(if (currentSong.favorite) R.color.app_heart else R.color.app_text_tertiary)
        topFavoriteButton.imageTintList = ColorStateList.valueOf(favoriteColor)
        favoriteButton.imageTintList = ColorStateList.valueOf(
            color(if (currentSong.favorite) R.color.app_heart else android.R.color.white),
        )
        renderedFavoriteSongId = currentSong.id
        renderedFavorite = currentSong.favorite
    }

    private fun renderLyricsVisibility() {
        if (renderedLyricsVisible == lyricsVisible) return
        playerAlbum.isVisible = !lyricsVisible
        lyricPanel.isVisible = lyricsVisible
        lyricsButton.imageTintList = ColorStateList.valueOf(
            color(if (lyricsVisible) R.color.app_primary else android.R.color.white),
        )
        renderedLyricsVisible = lyricsVisible
        renderedLyricIndex = Int.MIN_VALUE
    }

    private fun renderDrivingRestrictions() {
        searchInput.isEnabled = !drivingRestricted
        searchInput.isFocusable = !drivingRestricted
        searchInput.isFocusableInTouchMode = !drivingRestricted
        lyricsButton.isEnabled = !drivingRestricted
        lyricsButton.alpha = if (drivingRestricted) 0.35f else 1f
        if (drivingRestricted && lyricsVisible) {
            lyricsVisible = false
            renderedLyricsVisible = null
            renderLyricsVisibility()
        }
        musicAdapter.setDrivingRestricted(drivingRestricted)
    }

    private fun renderProgressAndLyrics() {
        val song = currentSongOrNull()
        if (song == null) {
            currentTime.text = "00:00"
            totalTime.text = "00:00"
            topRemainingTime.text = "-00:00"
            updateProgressWidth(progressFill, PROGRESS_WIDTH_DP, 0, 1, renderedProgressWidth) {
                renderedProgressWidth = it
            }
            updateProgressWidth(topProgressFill, TOP_PROGRESS_WIDTH_DP, 0, 1, renderedTopProgressWidth) {
                renderedTopProgressWidth = it
            }
            if (lyricsVisible && renderedLyricIndex != -1) {
                lyricPrevious.text = ""
                lyricCurrent.text = getString(R.string.lyrics_empty)
                lyricNext.text = ""
                renderedLyricIndex = -1
            }
            return
        }
        val activeController = controller
        val activeSongId = activeController?.currentMediaItem?.mediaId?.toLongOrNull()
        val position = if (activeSongId == song.id) {
            activeController.currentPosition.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        } else {
            0
        }
        val controllerDuration = activeController?.duration
            ?.takeIf { it != C.TIME_UNSET && it > 0 }
            ?.coerceAtMost(Int.MAX_VALUE.toLong())
            ?.toInt()
        val duration = (controllerDuration ?: song.durationMs).coerceAtLeast(1)

        currentTime.text = position.toTimeText()
        totalTime.text = duration.toTimeText()
        topRemainingTime.text = "-${(duration - position).coerceAtLeast(0).toTimeText()}"

        updateProgressWidth(progressFill, PROGRESS_WIDTH_DP, position, duration, renderedProgressWidth) {
            renderedProgressWidth = it
        }
        updateProgressWidth(topProgressFill, TOP_PROGRESS_WIDTH_DP, position, duration, renderedTopProgressWidth) {
            renderedTopProgressWidth = it
        }
        if (lyricsVisible) {
            renderLyricLines(song, position)
        }
    }

    private fun updateProgressWidth(
        fill: View,
        widthDp: Int,
        position: Int,
        duration: Int,
        renderedWidth: Int,
        onRendered: (Int) -> Unit,
    ) {
        val nextWidth = (widthDp * resources.displayMetrics.density * position / duration).toInt()
        if (nextWidth != renderedWidth) {
            fill.layoutParams = fill.layoutParams.apply { width = nextWidth }
            onRendered(nextWidth)
        }
    }

    private fun renderLyricLines(song: Song, positionMs: Int) {
        val lines = lyricLines(song)
        if (lines.isEmpty()) {
            if (renderedLyricIndex != -1) {
                lyricPrevious.text = ""
                lyricCurrent.text = getString(R.string.lyrics_empty)
                lyricNext.text = ""
                renderedLyricIndex = -1
            }
            return
        }
        val currentIndex = lines.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0)
        if (renderedLyricIndex == currentIndex) return
        lyricPrevious.text = lines.getOrNull(currentIndex - 1)?.text.orEmpty()
        lyricCurrent.text = lines[currentIndex].text
        lyricNext.text = lines.getOrNull(currentIndex + 1)?.text.orEmpty()
        renderedLyricIndex = currentIndex
    }

    private fun onSongSelected(song: Song) {
        playSong(song, showPlayer = false)
    }

    private fun selectTab(tab: LibraryTab) {
        if (state.selectedTab == tab) return
        state = state.copy(selectedTab = tab)
        renderedStationSongIds = emptyList()
        renderedListCurrentSongId = -1L
        persistUiState()
        render()
    }

    private fun showPlayerPage() {
        state = state.copy(currentPage = PlayerPage.NowPlaying)
        render()
    }

    private fun togglePlay() {
        if (songLoadState != SongLoadState.Ready || songs.isEmpty()) return
        if (state.isPlaying) {
            controller?.pause()
            state = state.copy(isPlaying = false)
            progressHandler.removeCallbacks(progressRunnable)
        } else {
            val activeController = controller
            if (activeController == null) {
                pendingPlaySongId = state.currentSongId.takeIf { it != NO_SONG_ID }
                render()
                return
            }
            if (activeController?.currentMediaItem == null) {
                currentSongOrNull()?.let { playSong(it, showPlayer = false) }
                return
            }
            activeController.play()
        }
        render()
    }

    private fun previousSong() {
        if (songLoadState != SongLoadState.Ready || songs.isEmpty()) return
        if (!canSwitchTrack()) return
        val currentIndex = songs.indexOfFirst { it.id == state.currentSongId }
        val nextIndex = if (currentIndex <= 0) songs.lastIndex else currentIndex - 1
        playSong(songs[nextIndex], showPlayer = false)
    }

    private fun nextSong() {
        if (songLoadState != SongLoadState.Ready || songs.isEmpty()) return
        if (!canSwitchTrack()) return
        val currentIndex = songs.indexOfFirst { it.id == state.currentSongId }
        val nextIndex = if (currentIndex == songs.lastIndex) 0 else currentIndex + 1
        playSong(songs[nextIndex], showPlayer = false)
    }

    private fun playSong(song: Song, showPlayer: Boolean) {
        if (songLoadState != SongLoadState.Ready || songs.isEmpty()) return
        lastTrackSwitchAt = android.os.SystemClock.elapsedRealtime()
        val songIndex = songs.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
        applyCurrentCover(song)
        val activeController = controller
        if (activeController == null) {
            pendingPlaySongId = song.id
            state = state.copy(
                currentSongId = song.id,
                isPlaying = false,
                currentPage = if (showPlayer) PlayerPage.NowPlaying else state.currentPage,
            )
            persistUiState()
            render()
            return
        }
        activeController.run {
            setMediaItems(CardMusicMediaCatalog.songItems(this@MainActivity, songs), songIndex, 0L)
            prepare()
            play()
        }
        state = state.copy(
            currentSongId = song.id,
            isPlaying = true,
            currentPage = if (showPlayer) PlayerPage.NowPlaying else state.currentPage,
        )
        persistUiState()
        render()
    }

    private fun applyCurrentCover(song: Song) {
        currentArtworkJob?.cancel()
        topAlbum.setImageDrawable(null)
        playerAlbum.setImageDrawable(null)
        currentArtworkJob = lifecycleScope.launch {
            val expectedSongId = song.id
            val cover = ArtworkRepository.loadArtwork(this@MainActivity, song.assetPath, PLAYER_ARTWORK_SIZE_PX)
            if (state.currentSongId == expectedSongId) {
                topAlbum.setImageBitmap(cover)
                playerAlbum.setImageBitmap(cover)
            }
        }
    }

    private fun canSwitchTrack(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastTrackSwitchAt < TRACK_SWITCH_DEBOUNCE_MS) return false
        lastTrackSwitchAt = now
        return true
    }

    private fun startProgressTick() {
        progressHandler.removeCallbacks(progressRunnable)
        progressHandler.post(progressRunnable)
    }

    private fun toggleFavorite() {
        val currentSong = currentSongOrNull() ?: return
        currentSong.favorite = !currentSong.favorite
        renderedStationSongIds = emptyList()
        persistFavorites()
        render()
    }

    private fun toggleLyrics() {
        if (drivingRestricted) return
        lyricsVisible = !lyricsVisible
        persistUiState()
        render()
    }

    private fun lyricLines(song: Song): List<LyricLine> {
        return lyricCache.getOrPut(song.id) {
            val path = song.lyricAssetPath ?: return@getOrPut emptyList()
            runCatching {
                assets.open(path).bufferedReader(Charsets.UTF_8).use { reader ->
                    LyricParser.parse(reader.readText())
                }
            }.getOrDefault(emptyList())
        }
    }

    private fun currentSongOrNull(): Song? = songs.firstOrNull { it.id == state.currentSongId }

    private fun color(resId: Int): Int = ContextCompat.getColor(this, resId)

    private fun isTouchInside(view: View, event: MotionEvent): Boolean {
        val bounds = Rect()
        view.getGlobalVisibleRect(bounds)
        return bounds.contains(event.rawX.toInt(), event.rawY.toInt())
    }

    private fun hideKeyboard() {
        val inputMethodManager = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        inputMethodManager.hideSoftInputFromWindow(searchInput.windowToken, 0)
    }

    private fun persistFavorites() {
        val favoriteIds = songs.filter { it.favorite }.joinToString(",") { it.id.toString() }
        lifecycleScope.launch {
            playerStateDataStore.edit { preferences ->
                preferences[FAVORITE_IDS_KEY] = favoriteIds
            }
        }
    }

    private fun persistUiState() {
        lifecycleScope.launch {
            playerStateDataStore.edit { preferences ->
                preferences[CURRENT_SONG_ID_KEY] = state.currentSongId
                preferences[SELECTED_TAB_KEY] = state.selectedTab.name
                preferences[LYRICS_VISIBLE_KEY] = lyricsVisible
            }
        }
    }

    private fun connectMediaController() {
        val sessionToken = SessionToken(this, ComponentName(this, CardMusicMediaService::class.java))
        controllerFuture = MediaController.Builder(this, sessionToken).buildAsync().also { future ->
            future.addListener(
                {
                    runCatching {
                        future.get()
                    }.onSuccess { mediaController ->
                        controller = mediaController
                        mediaController.addListener(controllerListener)
                        syncStateFromController()
                        executePendingPlayIfReady()
                    }
                },
                ContextCompat.getMainExecutor(this),
            )
        }
    }

    private val controllerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            syncStateFromController()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncStateFromController()
        }

        override fun onPlayerError(error: PlaybackException) {
            handlePlaybackError()
        }
    }

    private fun syncStateFromController() {
        val activeController = controller ?: return
        val mediaSongId = activeController.currentMediaItem?.mediaId?.toLongOrNull()
        val nextSongId = mediaSongId?.takeIf { id -> songs.any { it.id == id } } ?: state.currentSongId
        val songChanged = nextSongId != state.currentSongId
        state = state.copy(
            currentSongId = nextSongId,
            isPlaying = activeController.isPlaying,
        )
        if (activeController.isPlaying) {
            startProgressTick()
        } else {
            progressHandler.removeCallbacks(progressRunnable)
        }
        if (songChanged) {
            renderedLyricIndex = Int.MIN_VALUE
            renderedProgressWidth = -1
            renderedTopProgressWidth = -1
        }
        render()
    }

    private fun executePendingPlayIfReady() {
        val pendingSongId = pendingPlaySongId ?: return
        if (songLoadState != SongLoadState.Ready || controller == null) return
        pendingPlaySongId = null
        songs.firstOrNull { it.id == pendingSongId }?.let { song ->
            playSong(song, showPlayer = false)
        }
    }

    private fun handlePlaybackError() {
        if (songs.size > 1) {
            val currentIndex = songs.indexOfFirst { it.id == state.currentSongId }
            val nextIndex = if (currentIndex < 0 || currentIndex == songs.lastIndex) 0 else currentIndex + 1
            playSong(songs[nextIndex], showPlayer = false)
        } else {
            state = state.copy(isPlaying = false)
            progressHandler.removeCallbacks(progressRunnable)
            render()
        }
    }

    private companion object {
        const val PROGRESS_TICK_MS = 250L
        const val PROGRESS_WIDTH_DP = 960
        const val TOP_PROGRESS_WIDTH_DP = 285
        const val MUSIC_COLUMNS = 8
        const val TRACK_SWITCH_DEBOUNCE_MS = 200L
        const val PLAYER_ARTWORK_SIZE_PX = 720
        val FAVORITE_IDS_KEY = stringPreferencesKey("favorite_song_ids")
        val CURRENT_SONG_ID_KEY = longPreferencesKey("current_song_id")
        val SELECTED_TAB_KEY = stringPreferencesKey("selected_tab")
        val LYRICS_VISIBLE_KEY = booleanPreferencesKey("lyrics_visible")
    }

    private enum class SongLoadState {
        Loading,
        Ready,
        Empty,
        Error,
    }
}
