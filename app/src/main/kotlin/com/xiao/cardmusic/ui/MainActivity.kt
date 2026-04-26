package com.xiao.cardmusic.ui

import android.content.ComponentName
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.common.util.concurrent.ListenableFuture
import com.xiao.cardmusic.AudioUtil
import com.xiao.cardmusic.R
import com.xiao.cardmusic.data.LyricParser
import com.xiao.cardmusic.data.SongRepository
import com.xiao.cardmusic.model.LibraryTab
import com.xiao.cardmusic.model.LyricLine
import com.xiao.cardmusic.model.PlayerPage
import com.xiao.cardmusic.model.PlayerUiState
import com.xiao.cardmusic.model.Song
import com.xiao.cardmusic.model.toTimeText
import com.xiao.cardmusic.player.CardMusicMediaCatalog
import com.xiao.cardmusic.player.CardMusicMediaService

class MainActivity : AppCompatActivity() {
    private lateinit var songs: MutableList<Song>
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val adapter = SongAdapter(::onSongSelected)
    private val lyricCache = mutableMapOf<Long, List<LyricLine>>()
    private val progressHandler = Handler(Looper.getMainLooper())
    private var lyricsVisible = false
    private lateinit var state: PlayerUiState

    private lateinit var libraryPage: View
    private lateinit var playerPage: View
    private lateinit var allSongsTab: View
    private lateinit var favoriteTab: View
    private lateinit var allSongsLabel: TextView
    private lateinit var favoriteTabLabel: TextView
    private lateinit var favoriteTabIcon: ImageView
    private lateinit var libraryTitle: TextView
    private lateinit var songCount: TextView
    private lateinit var miniTitle: TextView
    private lateinit var miniArtist: TextView
    private lateinit var miniPlayButton: ImageButton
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
    private lateinit var miniAlbum: ImageView

    private var renderedPage: PlayerPage? = null
    private var renderedTab: LibraryTab? = null
    private var renderedVisibleSongIds: List<Long> = emptyList()
    private var renderedListCurrentSongId: Long = -1L
    private var renderedCurrentSongId: Long = -1L
    private var renderedIsPlaying: Boolean? = null
    private var renderedFavoriteSongId: Long = -1L
    private var renderedFavorite: Boolean? = null
    private var renderedLyricsVisible: Boolean? = null
    private var renderedLyricIndex: Int = Int.MIN_VALUE
    private var renderedProgressWidth: Int = -1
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
        songs = SongRepository.loadSongs(this@MainActivity)


        state = PlayerUiState(
            currentSongId = songs.first().id,
            isPlaying = false,
            selectedTab = LibraryTab.AllSongs,
            currentPage = PlayerPage.Library,
        )
        setContentView(R.layout.activity_main)
        bindViews()
        bindEvents()
        render()
        connectMediaController()
    }

    override fun onDestroy() {
        progressHandler.removeCallbacks(progressRunnable)
        controller?.removeListener(controllerListener)
        controllerFuture?.let(MediaController::releaseFuture)
        controllerFuture = null
        controller = null
        super.onDestroy()
    }

    private fun configureWindow() {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
    }

    private fun bindViews() {
        libraryPage = findViewById(R.id.libraryPage)
        playerPage = findViewById(R.id.playerPage)
        allSongsTab = findViewById(R.id.allSongsTab)
        favoriteTab = findViewById(R.id.favoriteTab)
        allSongsLabel = findViewById(R.id.allSongsLabel)
        favoriteTabLabel = findViewById(R.id.favoriteTabLabel)
        favoriteTabIcon = findViewById(R.id.favoriteTabIcon)
        libraryTitle = findViewById(R.id.libraryTitle)
        songCount = findViewById(R.id.songCount)
        miniTitle = findViewById(R.id.miniTitle)
        miniArtist = findViewById(R.id.miniArtist)
        miniPlayButton = findViewById(R.id.miniPlayButton)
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
        miniAlbum = findViewById(R.id.miniAlbum)

        findViewById<RecyclerView>(R.id.songRecyclerView).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.adapter
        }
    }

    private fun bindEvents() {
        allSongsTab.setOnClickListener {
            state = state.copy(selectedTab = LibraryTab.AllSongs)
            render()
        }
        favoriteTab.setOnClickListener {
            state = state.copy(selectedTab = LibraryTab.Favorites)
            render()
        }
        findViewById<View>(R.id.miniInfoArea).setOnClickListener {
            state = state.copy(currentPage = PlayerPage.NowPlaying)
            render()
        }
        findViewById<ImageButton>(R.id.collapseButton).setOnClickListener {
            state = state.copy(currentPage = PlayerPage.Library)
            render()
        }
        findViewById<ImageButton>(R.id.miniPrevButton).setOnClickListener { previousSong() }
        findViewById<ImageButton>(R.id.playerPrevButton).setOnClickListener { previousSong() }
        findViewById<ImageButton>(R.id.miniNextButton).setOnClickListener { nextSong() }
        findViewById<ImageButton>(R.id.playerNextButton).setOnClickListener { nextSong() }
        miniPlayButton.setOnClickListener { togglePlay() }
        playerPlayButton.setOnClickListener { togglePlay() }
        favoriteButton.setOnClickListener { toggleFavorite() }
        lyricsButton.setOnClickListener { toggleLyrics() }
        playerAlbum.setOnClickListener { toggleLyrics() }
        lyricPanel.setOnClickListener { toggleLyrics() }
    }

    private fun render() {
        val currentSong = currentSong()
        renderPageVisibility()
        renderTabs()
        renderSongList()
        renderCurrentSong(currentSong)
        renderPlaybackControls()
        renderFavorite(currentSong)
        renderLyricsVisibility()
        renderProgressAndLyrics()
    }

    private fun renderPageVisibility() {
        if (renderedPage == state.currentPage) return
        libraryPage.isVisible = state.currentPage == PlayerPage.Library
        playerPage.isVisible = state.currentPage == PlayerPage.NowPlaying
        renderedPage = state.currentPage
    }

    private fun renderTabs() {
        if (renderedTab == state.selectedTab) return
        val allSelected = state.selectedTab == LibraryTab.AllSongs
        allSongsTab.setBackgroundResource(if (allSelected) R.drawable.bg_selected else 0)
        favoriteTab.setBackgroundResource(if (!allSelected) R.drawable.bg_selected else 0)
        allSongsLabel.setTextColor(color(if (allSelected) R.color.app_primary else R.color.app_text_primary))
        favoriteTabLabel.setTextColor(color(if (!allSelected) R.color.app_primary else R.color.app_text_primary))
        favoriteTabIcon.imageTintList = ColorStateList.valueOf(
            color(if (!allSelected) R.color.app_primary else R.color.app_text_primary),
        )
        libraryTitle.text = if (allSelected) getString(R.string.nav_all_songs) else getString(R.string.nav_favorites)
        renderedTab = state.selectedTab
    }

    private fun renderSongList() {
        val visibleSongs = visibleSongs()
        val visibleSongIds = visibleSongs.map { it.id }
        if (renderedVisibleSongIds != visibleSongIds) {
            adapter.submitSongs(visibleSongs)
            songCount.text = "${visibleSongs.size} 首"
            renderedVisibleSongIds = visibleSongIds
            renderedListCurrentSongId = -1L
        }
        if (renderedListCurrentSongId != state.currentSongId) {
            adapter.setCurrentSong(state.currentSongId)
            renderedListCurrentSongId = state.currentSongId
        }
    }

    private fun renderCurrentSong(currentSong: Song) {
        if (renderedCurrentSongId == currentSong.id) return
        miniTitle.text = currentSong.title
        miniArtist.text = currentSong.artist
        playerTitle.text = currentSong.title
        playerArtist.text = currentSong.artist
        totalTime.text = currentSong.durationText()
        renderedCurrentSongId = currentSong.id
        renderedLyricIndex = Int.MIN_VALUE
        renderedProgressWidth = -1
    }

    private fun renderPlaybackControls() {
        if (renderedIsPlaying == state.isPlaying) return
        val playIcon = if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        miniPlayButton.setImageResource(playIcon)
        playerPlayButton.setImageResource(playIcon)
        renderedIsPlaying = state.isPlaying
    }

    private fun renderFavorite(currentSong: Song) {
        if (renderedFavoriteSongId == currentSong.id && renderedFavorite == currentSong.favorite) return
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

    private fun renderProgressAndLyrics() {
        val song = currentSong()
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
        val nextWidth = (PROGRESS_WIDTH_DP * resources.displayMetrics.density * position / duration).toInt()
        if (nextWidth != renderedProgressWidth) {
            progressFill.layoutParams = progressFill.layoutParams.apply { width = nextWidth }
            renderedProgressWidth = nextWidth
        }
        if (lyricsVisible) {
            renderLyricLines(song, position)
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
        playSong(song, showPlayer = true)
    }

    private fun togglePlay() {
        if (state.isPlaying) {
            controller?.pause()
            state = state.copy(isPlaying = false)
            progressHandler.removeCallbacks(progressRunnable)
        } else {
            val activeController = controller
            if (activeController?.currentMediaItem == null) {
                playSong(currentSong(), showPlayer = false)
                return
            }
            activeController.play()
            state = state.copy(isPlaying = true)
            startProgressTick()
        }
        render()
    }

    private fun previousSong() {
        if (!canSwitchTrack()) return
        val currentIndex = songs.indexOfFirst { it.id == state.currentSongId }
        val nextIndex = if (currentIndex <= 0) songs.lastIndex else currentIndex - 1
        playSong(songs[nextIndex], showPlayer = false)
    }

    private fun nextSong() {
        if (!canSwitchTrack()) return
        val currentIndex = songs.indexOfFirst { it.id == state.currentSongId }
        val nextIndex = if (currentIndex == songs.lastIndex) 0 else currentIndex + 1
        playSong(songs[nextIndex], showPlayer = false)
    }

    private fun playSong(song: Song, showPlayer: Boolean) {
        lastTrackSwitchAt = android.os.SystemClock.elapsedRealtime()
        val songIndex = songs.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
        AudioUtil.getCoverFromAssetsWithCache(this,song.assetPath)?.let {
            playerAlbum.setImageBitmap(it)
            miniAlbum.setImageBitmap(it)
        }
        controller?.run {
            setMediaItems(CardMusicMediaCatalog.songItems(this@MainActivity, songs), songIndex, 0L)
            prepare()
            play()
        }
        state = state.copy(
            currentSongId = song.id,
            isPlaying = true,
            currentPage = if (showPlayer) PlayerPage.NowPlaying else state.currentPage,
        )
        startProgressTick()
        render()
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
        currentSong().favorite = !currentSong().favorite
        renderedVisibleSongIds = emptyList()
        render()
    }

    private fun toggleLyrics() {
        lyricsVisible = !lyricsVisible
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

    private fun visibleSongs(): List<Song> {
        return if (state.selectedTab == LibraryTab.AllSongs) songs else songs.filter { it.favorite }
    }

    private fun currentSong(): Song = songs.first { it.id == state.currentSongId }

    private fun color(resId: Int): Int = ContextCompat.getColor(this, resId)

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
        }
        render()
    }

    private companion object {
        const val PROGRESS_TICK_MS = 250L
        const val PROGRESS_WIDTH_DP = 960
        const val TRACK_SWITCH_DEBOUNCE_MS = 200L
    }
}
