package com.xiao.cardmusic.ui

import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.airbnb.lottie.LottieAnimationView
import com.xiao.cardmusic.R
import com.xiao.cardmusic.data.ArtworkRepository
import com.xiao.cardmusic.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch

class SongAdapter(
    private val onSongClick: (Song) -> Unit,
) : RecyclerView.Adapter<SongAdapter.SongViewHolder>() {
    private val adapterScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val items = mutableListOf<SongSearchResult>()
    private var currentSongId: Long = -1L
    private var isPlaying: Boolean = false
    private var drivingRestricted: Boolean = false

    init {
        setHasStableIds(true)
    }

    fun submitSongs(nextItems: List<SongSearchResult>) {
        val oldIds = items.map { it.song.id }
        val nextIds = nextItems.map { it.song.id }
        items.clear()
        items.addAll(nextItems)
        if (oldIds != nextIds) {
            notifyDataSetChanged()
        } else {
            notifyItemRangeChanged(0, itemCount)
        }
    }

    fun setPlaybackState(nextCurrentSongId: Long, nextIsPlaying: Boolean) {
        if (currentSongId == nextCurrentSongId && isPlaying == nextIsPlaying) return
        val previousPosition = items.indexOfSong(currentSongId)
        val nextPosition = items.indexOfSong(nextCurrentSongId)
        currentSongId = nextCurrentSongId
        isPlaying = nextIsPlaying
        if (previousPosition >= 0) notifyItemChanged(previousPosition, PAYLOAD_SELECTION)
        if (nextPosition >= 0) notifyItemChanged(nextPosition, PAYLOAD_SELECTION)
    }

    fun setDrivingRestricted(restricted: Boolean) {
        if (drivingRestricted == restricted) return
        drivingRestricted = restricted
        notifyItemRangeChanged(0, itemCount, PAYLOAD_SELECTION)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SongViewHolder {
        val itemView = LayoutInflater.from(parent.context).inflate(R.layout.item_song, parent, false)
        return SongViewHolder(itemView, onSongClick)
    }

    override fun onBindViewHolder(holder: SongViewHolder, position: Int) {
        holder.bind(
            items[position],
            items[position].song.id == currentSongId,
            isPlaying,
            drivingRestricted,
            adapterScope,
        )
    }

    override fun onBindViewHolder(holder: SongViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(PAYLOAD_SELECTION)) {
            holder.bindSelection(items[position].song.id == currentSongId, isPlaying, drivingRestricted)
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    override fun onViewRecycled(holder: SongViewHolder) {
        holder.cancelArtworkLoad()
        holder.stopPlayingAnimation()
        super.onViewRecycled(holder)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        adapterScope.coroutineContext.cancelChildren()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    override fun getItemCount(): Int = items.size

    override fun getItemId(position: Int): Long = items[position].song.id

    class SongViewHolder(
        itemView: View,
        private val onSongClick: (Song) -> Unit,
    ) : RecyclerView.ViewHolder(itemView) {
        private val albumView: ImageView = itemView.findViewById(R.id.albumView)
        private val titleView: TextView = itemView.findViewById(R.id.titleView)
        private val artistView: TextView = itemView.findViewById(R.id.artistView)
        private val currentRing: View = itemView.findViewById(R.id.currentRing)
        private val playingIndicator: LottieAnimationView = itemView.findViewById(R.id.playingIndicator)
        private var artworkJob: Job? = null

        fun bind(
            result: SongSearchResult,
            isCurrent: Boolean,
            isPlaying: Boolean,
            drivingRestricted: Boolean,
            scope: CoroutineScope,
        ) {
            val song = result.song
            val highlightColor = ContextCompat.getColor(itemView.context, R.color.app_search_highlight)
            cancelArtworkLoad()
            albumView.setImageDrawable(null)
            albumView.contentDescription = "${song.title} - ${song.artist}"
            titleView.text = highlightedText(song.title, result.titleHighlight, highlightColor)
            artistView.text = highlightedText(song.artist, result.artistHighlight, highlightColor)
            bindSelection(isCurrent, isPlaying, drivingRestricted)
            artworkJob = scope.launch {
                val expectedSongId = song.id
                val cover = ArtworkRepository.loadArtwork(albumView.context, song.assetPath, ALBUM_ARTWORK_SIZE_PX)
                if (bindingAdapterPosition != RecyclerView.NO_POSITION &&
                    bindingAdapterPosition < (bindingAdapter?.itemCount ?: 0) &&
                    result.song.id == expectedSongId
                ) {
                    albumView.setImageBitmap(cover)
                }
            }
            itemView.setOnClickListener { onSongClick(song) }
        }

        fun cancelArtworkLoad() {
            artworkJob?.cancel()
            artworkJob = null
        }

        fun bindSelection(isCurrent: Boolean, isPlaying: Boolean, drivingRestricted: Boolean) {
            currentRing.visibility = if (isCurrent) View.VISIBLE else View.GONE
            val shouldAnimate = isCurrent && isPlaying && !drivingRestricted
            playingIndicator.visibility = if (shouldAnimate) View.VISIBLE else View.GONE
            albumView.alpha = if (isCurrent) 0.9f else 1f
            if (shouldAnimate) {
                startPlayingAnimation()
            } else {
                stopPlayingAnimation()
            }
        }

        fun stopPlayingAnimation() {
            playingIndicator.cancelAnimation()
            playingIndicator.progress = 0f
        }

        private fun startPlayingAnimation() {
            if (playingIndicator.isAnimating) return
            playingIndicator.playAnimation()
        }

        private fun highlightedText(text: String, range: IntRange?, color: Int): CharSequence {
            if (range == null || range.first !in text.indices) return text
            val endExclusive = (range.last + 1).coerceAtMost(text.length)
            if (range.first >= endExclusive) return text
            return SpannableString(text).apply {
                setSpan(
                    ForegroundColorSpan(color),
                    range.first,
                    endExclusive,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
    }

    private fun List<SongSearchResult>.indexOfSong(songId: Long): Int {
        return indexOfFirst { item -> item.song.id == songId }
    }

    private companion object {
        const val PAYLOAD_SELECTION = "selection"
        const val ALBUM_ARTWORK_SIZE_PX = 384
    }
}
