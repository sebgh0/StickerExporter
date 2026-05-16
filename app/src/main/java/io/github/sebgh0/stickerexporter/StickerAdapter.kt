package io.github.sebgh0.stickerexporter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
class StickerAdapter (
    private val stickers: List<StickerItem>,
    private val onSelectionChanged: (Int) -> Unit
) : RecyclerView.Adapter<StickerAdapter.ViewHolder>()
{

    data class StickerItem(
        val fileId: String,
        val filePath: String,
        var selected: Boolean = false
    )

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long {
        return stickers[position].fileId.hashCode().toLong()
    }

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivSticker: ImageView = view.findViewById(R.id.ivSticker)
        val cbSelect: CheckBox = view.findViewById(R.id.cbSelect)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_sticker, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = stickers[position]

        Glide.with(holder.ivSticker.context)
            .load(item.filePath)
            .into(holder.ivSticker)

        // Desconectar listener antes de setear el estado
        holder.cbSelect.setOnCheckedChangeListener(null)
        holder.cbSelect.isChecked = item.selected

        holder.cbSelect.setOnClickListener {
            val selectedCount = getSelected().size
            if (!item.selected && selectedCount >= 30) {
                holder.cbSelect.isChecked = false
                return@setOnClickListener
            }
            item.selected = holder.cbSelect.isChecked
            onSelectionChanged(getSelected().size)
        }
    }

    override fun getItemCount() = stickers.size

    fun selectAll(select: Boolean) {
        if (select) {
            var count = 0
            stickers.forEach {
                it.selected = count < 30
                if (count < 30) count++
            }
        } else {
            stickers.forEach { it.selected = false }
        }
        notifyDataSetChanged()
        onSelectionChanged(getSelected().size)
    }

    fun getSelected() = stickers.filter { it.selected }
    }

