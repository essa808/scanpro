package com.essa.scanpro.ui.main

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.essa.scanpro.R
import com.essa.scanpro.data.db.DocumentEntity
import com.essa.scanpro.databinding.ItemDocumentBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class DocumentAdapter(
    private val onClick: (DocumentEntity) -> Unit,
    private val onLongClick: (DocumentEntity) -> Unit
) : RecyclerView.Adapter<DocumentAdapter.DocumentHolder>() {

    private val items = mutableListOf<DocumentEntity>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun submit(list: List<DocumentEntity>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DocumentHolder {
        val binding = ItemDocumentBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return DocumentHolder(binding)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: DocumentHolder, position: Int) {
        val document = items[position]
        holder.binding.txtTitle.text = document.title
        holder.binding.txtMeta.text =
            holder.binding.root.context.getString(R.string.pages_count, document.pageCount)
        holder.binding.imageThumb.contentDescription = document.title
        // The tag guards against a recycled holder showing a stale thumbnail.
        holder.binding.imageThumb.tag = document.id
        holder.binding.imageThumb.setImageBitmap(null)

        holder.thumbJob?.cancel()
        holder.thumbJob = scope.launch {
            val bitmap = ThumbLoader.load(document.thumbPath)
            if (holder.binding.imageThumb.tag == document.id) {
                holder.binding.imageThumb.setImageBitmap(bitmap)
            }
        }

        holder.binding.root.setOnClickListener { onClick(document) }
        holder.binding.root.setOnLongClickListener {
            onLongClick(document)
            true
        }
    }

    override fun onViewRecycled(holder: DocumentHolder) {
        holder.thumbJob?.cancel()
        super.onViewRecycled(holder)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        scope.cancel()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    class DocumentHolder(val binding: ItemDocumentBinding) : RecyclerView.ViewHolder(binding.root) {
        var thumbJob: Job? = null
    }
}
