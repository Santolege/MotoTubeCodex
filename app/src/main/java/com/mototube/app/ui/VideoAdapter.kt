package com.mototube.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.mototube.app.R
import com.mototube.app.data.VideoItem
import com.mototube.app.databinding.ItemVideoBinding

class VideoAdapter(
    private val onClick: (VideoItem) -> Unit
) : ListAdapter<VideoItem, VideoAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemVideoBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(getItem(position))
    }

    inner class VH(private val b: ItemVideoBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: VideoItem) {
            b.tvTitle.text = item.title
            val metaParts = buildList {
                if (item.channelName.isNotBlank()) add(item.channelName)
                if (item.viewsText.isNotBlank()) add(item.viewsText)
                if (item.publishedText.isNotBlank()) add(item.publishedText)
            }
            b.tvMeta.text = metaParts.joinToString(" • ")

            if (item.durationText.isNotBlank()) {
                b.tvDuration.visibility = View.VISIBLE
                b.tvDuration.text = item.durationText
                b.tvDuration.setBackgroundResource(
                    if (item.isLive) R.drawable.bg_live_badge else R.drawable.bg_duration_pill
                )
            } else {
                b.tvDuration.visibility = View.GONE
            }

            Glide.with(b.ivThumb)
                .load(item.thumbnailUrl)
                .format(DecodeFormat.PREFER_RGB_565)
                .override(480, 270)
                .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                .centerCrop()
                .into(b.ivThumb)

            b.root.setOnClickListener { onClick(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<VideoItem>() {
            override fun areItemsTheSame(a: VideoItem, b: VideoItem) = a.id == b.id
            override fun areContentsTheSame(a: VideoItem, b: VideoItem) = a == b
        }
    }
}
