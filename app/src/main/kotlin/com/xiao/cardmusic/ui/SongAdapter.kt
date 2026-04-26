package com.xiao.cardmusic.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.xiao.cardmusic.AudioUtil
import com.xiao.cardmusic.R
import com.xiao.cardmusic.model.Song

class SongAdapter(
    private val onSongClick: (Song) -> Unit,
) : RecyclerView.Adapter<SongAdapter.SongViewHolder>() {
    private val songs = mutableListOf<Song>()
    private var currentSongId: Long = -1L

    init {
        setHasStableIds(true)
    }

    fun submitSongs(nextSongs: List<Song>) {
        val oldIds = songs.map { it.id }
        val nextIds = nextSongs.map { it.id }
        songs.clear()
        songs.addAll(nextSongs)
        if (oldIds != nextIds) {
            notifyDataSetChanged()
        }
    }

    fun setCurrentSong(nextCurrentSongId: Long) {
        if (currentSongId == nextCurrentSongId) return
        val previousPosition = songs.indexOfFirst { it.id == currentSongId }
        val nextPosition = songs.indexOfFirst { it.id == nextCurrentSongId }
        currentSongId = nextCurrentSongId
        if (previousPosition >= 0) notifyItemChanged(previousPosition, PAYLOAD_SELECTION)
        if (nextPosition >= 0) notifyItemChanged(nextPosition, PAYLOAD_SELECTION)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SongViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_song, parent, false)
        return SongViewHolder(view, onSongClick)
    }

    override fun onBindViewHolder(holder: SongViewHolder, position: Int) {
        holder.bind(songs[position], songs[position].id == currentSongId)
    }

    override fun onBindViewHolder(holder: SongViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(PAYLOAD_SELECTION)) {
            holder.bindSelection(songs[position].id == currentSongId)
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    override fun getItemCount(): Int = songs.size

    override fun getItemId(position: Int): Long = songs[position].id

    class SongViewHolder(
        itemView: View,
        private val onSongClick: (Song) -> Unit,
    ) : RecyclerView.ViewHolder(itemView) {
        private val row: View = itemView.findViewById(R.id.songRow)
        private val albumView: ImageView = itemView.findViewById(R.id.albumView)
        private val titleView: TextView = itemView.findViewById(R.id.titleView)
        private val artistView: TextView = itemView.findViewById(R.id.artistView)
        private val durationView: TextView = itemView.findViewById(R.id.durationView)
        private val playingIndicator: ImageView = itemView.findViewById(R.id.playingIndicator)

        fun bind(song: Song, isCurrent: Boolean) {
            titleView.text = song.title
            artistView.text = song.artist
            durationView.text = song.durationText()
            AudioUtil.getCoverFromAssetsWithCache(this.titleView.context,song.assetPath)?.let {
                albumView.setImageBitmap(it)
            }
            bindSelection(isCurrent)
            itemView.setOnClickListener { onSongClick(song) }
        }

        fun bindSelection(isCurrent: Boolean) {
            val context = itemView.context
            row.setBackgroundResource(if (isCurrent) R.drawable.bg_selected else R.drawable.bg_list_item)
//            albumView.setBackgroundResource(if (isCurrent) R.drawable.bg_album_selected else R.drawable.bg_album)
            titleView.setTextColor(
                ContextCompat.getColor(
                    context,
                    if (isCurrent) R.color.app_primary else R.color.app_text_primary,
                ),
            )
            playingIndicator.visibility = if (isCurrent) View.VISIBLE else View.GONE
        }
    }

    private companion object {
        const val PAYLOAD_SELECTION = "selection"
    }
}
