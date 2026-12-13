package com.essa.scanpro.ui.review

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.essa.scanpro.data.db.PageEntity
import com.essa.scanpro.databinding.ItemPageBinding
import com.essa.scanpro.imaging.PageRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ReviewPagerAdapter : RecyclerView.Adapter<ReviewPagerAdapter.PageHolder>() {

    private val items = mutableListOf<PageEntity>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun submit(list: List<PageEntity>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun itemAt(position: Int): PageEntity? = items.getOrNull(position)

    fun pageCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
        val binding = ItemPageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return PageHolder(binding)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: PageHolder, position: Int) {
        val page = items[position]
        holder.binding.pageImage.tag = page.id
        holder.binding.pageImage.setImageBitmap(null)
        // A recycled holder may still be decoding the previous page: drop that work so the
        // renderer never holds several full-size bitmaps for one view.
        holder.renderJob?.cancel()
        val context = holder.binding.root.context
        holder.renderJob = scope.launch {
            val bitmap: Bitmap? = withContext(Dispatchers.IO) {
                val rendered = PageRenderer.render(context, page, 1600)
                // Cancellation lands here, after the decode: recycle instead of leaking it.
                if (!isActive) {
                    rendered?.recycle()
                    null
                } else {
                    rendered
                }
            }
            if (bitmap != null) {
                // The holder may have been rebound while we were decoding.
                if (holder.binding.pageImage.tag == page.id) {
                    holder.binding.pageImage.setImageBitmap(bitmap)
                } else {
                    bitmap.recycle()
                }
            }
        }
    }

    override fun onViewRecycled(holder: PageHolder) {
        holder.renderJob?.cancel()
        holder.renderJob = null
        holder.binding.pageImage.setImageBitmap(null)
        super.onViewRecycled(holder)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        scope.cancel()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    class PageHolder(val binding: ItemPageBinding) : RecyclerView.ViewHolder(binding.root) {
        var renderJob: Job? = null
    }
}
