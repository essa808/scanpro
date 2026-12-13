package com.essa.scanpro.data

import android.content.Context
import com.essa.scanpro.data.db.DocumentDao
import com.essa.scanpro.data.db.DocumentEntity
import com.essa.scanpro.data.db.PageEntity
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class DocumentRepository(
    private val context: Context,
    private val dao: DocumentDao,
    private val paths: StoragePaths
) {

    companion object {
        const val MAX_PAGES = 100
    }

    fun observeDocuments(): Flow<List<DocumentEntity>> = dao.observeDocuments()

    suspend fun document(id: String): DocumentEntity? = dao.document(id)

    suspend fun pages(documentId: String): List<PageEntity> = dao.pages(documentId)

    suspend fun page(id: String): PageEntity? = dao.page(id)

    suspend fun createDocument(title: String?, sourceImages: List<File>): String {
        require(sourceImages.isNotEmpty()) { "no images" }
        val documentId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        paths.documentDir(documentId).mkdirs()

        val pages = sourceImages.take(MAX_PAGES).mapIndexed { index, source ->
            val destination = paths.newPageFile(documentId)
            source.copyTo(destination, overwrite = true)
            if (source.absolutePath.startsWith(paths.tmpDir.absolutePath)) source.delete()
            PageEntity(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                position = index,
                originalPath = destination.absolutePath
            )
        }

        val document = DocumentEntity(
            id = documentId,
            title = title?.trim().takeUnless { it.isNullOrEmpty() } ?: defaultTitle(now),
            createdAt = now,
            updatedAt = now,
            pageCount = pages.size,
            thumbPath = pages.firstOrNull()?.originalPath
        )
        dao.insertDocument(document)
        dao.insertPages(pages)
        return documentId
    }

    suspend fun addPage(documentId: String, source: File): PageEntity {
        val existing = dao.pages(documentId)
        check(existing.size < MAX_PAGES) { "page limit" }
        val destination = paths.newPageFile(documentId)
        source.copyTo(destination, overwrite = true)
        if (source.absolutePath.startsWith(paths.tmpDir.absolutePath)) source.delete()
        val page = PageEntity(
            id = UUID.randomUUID().toString(),
            documentId = documentId,
            position = existing.size,
            originalPath = destination.absolutePath
        )
        dao.insertPage(page)
        dao.document(documentId)?.let { document ->
            dao.updateDocument(
                document.copy(
                    updatedAt = System.currentTimeMillis(),
                    pageCount = existing.size + 1,
                    thumbPath = document.thumbPath ?: page.originalPath
                )
            )
        }
        return page
    }

    suspend fun updatePage(page: PageEntity) {
        dao.updatePage(page)
        touch(page.documentId, null)
    }

    suspend fun deletePage(page: PageEntity) {
        File(page.originalPath).delete()
        dao.deletePage(page.id)
        val remaining = dao.pages(page.documentId)
        remaining.forEachIndexed { index, item ->
            if (item.position != index) dao.updatePage(item.copy(position = index))
        }
        dao.document(page.documentId)?.let { document ->
            dao.updateDocument(
                document.copy(
                    updatedAt = System.currentTimeMillis(),
                    pageCount = remaining.size,
                    thumbPath = remaining.firstOrNull()?.originalPath
                )
            )
        }
    }

    suspend fun rename(documentId: String, title: String) {
        dao.document(documentId)?.let {
            dao.updateDocument(it.copy(title = title.trim(), updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun deleteDocument(documentId: String) {
        paths.documentDir(documentId).deleteRecursively()
        dao.deleteDocument(documentId)
    }

    suspend fun reorder(documentId: String, orderedPageIds: List<String>) {
        orderedPageIds.forEachIndexed { index, pageId ->
            dao.page(pageId)?.let { dao.updatePage(it.copy(position = index)) }
        }
        touch(documentId, null)
    }

    private suspend fun touch(documentId: String, thumbPath: String?) {
        dao.document(documentId)?.let { document ->
            dao.updateDocument(
                document.copy(
                    updatedAt = System.currentTimeMillis(),
                    thumbPath = thumbPath ?: document.thumbPath
                )
            )
        }
    }

    private fun defaultTitle(timestamp: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
}
