package com.mototube.app.ui

import android.graphics.Color
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.mototube.app.data.LiveChatMessage
import com.mototube.app.databinding.ItemChatMessageBinding

class LiveChatAdapter(
    private val onMessageClick: ((LiveChatMessage) -> Unit)? = null
) : RecyclerView.Adapter<LiveChatAdapter.VH>() {

    private val items = com.mototube.app.stream.ChatWindow<LiveChatMessage> { it.id }

    fun addMessages(newMessages: List<LiveChatMessage>) = items.append(
        newMessages, { notifyItemRangeRemoved(0, it) }, ::notifyItemRangeInserted
    )

    fun clear() {
        val count = items.clear()
        if (count > 0) notifyItemRangeRemoved(0, count)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val b = ItemChatMessageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val msg = items[position]
        holder.bind(msg)
        holder.itemView.setOnClickListener { onMessageClick?.invoke(msg) }
    }

    override fun getItemCount(): Int = items.size

    class VH(private val b: ItemChatMessageBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(msg: LiveChatMessage) {
            val sb = SpannableStringBuilder()
            if (msg.isSuperChat && msg.superChatAmount.isNotBlank()) {
                val scTag = "[${msg.superChatAmount}] "
                val scStart = sb.length
                sb.append(scTag)
                sb.setSpan(ForegroundColorSpan(Color.parseColor("#FFD54F")), scStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(StyleSpan(Typeface.BOLD), scStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                b.chatRow.setBackgroundColor(Color.parseColor("#66FFB300"))
            } else {
                b.chatRow.setBackgroundColor(Color.TRANSPARENT)
            }

            val authorColor = when {
                msg.isOwner -> Color.parseColor("#FFD54F")
                msg.isModerator -> Color.parseColor("#448AFF")
                else -> Color.parseColor("#80CBC4")
            }
            val aStart = sb.length
            sb.append(msg.author)
            sb.append(": ")
            sb.setSpan(ForegroundColorSpan(authorColor), aStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(StyleSpan(Typeface.BOLD), aStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

            val mStart = sb.length
            sb.append(msg.message)
            sb.setSpan(ForegroundColorSpan(Color.WHITE), mStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

            b.tvChatLine.text = sb
        }
    }
}
