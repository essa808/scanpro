package com.essa.scanpro.data

import android.content.Context
import androidx.room.withTransaction
import com.essa.scanpro.data.db.AppDatabase
import com.essa.scanpro.data.db.DocumentDao
import com.essa.scanpro.data.db.DocumentEntity
import com.essa.scanpro.data.db.PageEntity
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Single-writer repository for documents and pages. Every multi-row write runs inside a Room
 * transaction ([withTransaction]), so it always requires the database — a bare DAO is not
 * accepted, because it could not make the writes atomic.
 */
class DocumentRepository(
    private val context: Context,
    private val database: AppDatabase,
    private val paths: StoragePaths
) {

    private val dao: DocumentDao = database.dao()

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

        val pages = try {
            sourceImages.take(MAX_PAGES).mapIndexed { index, source ->
                val destination = paths.newPageFile(documentId)
                source.copyTo(destination, overwrite = true)
                PageEntity(
                    id = UUID.randomUUID().toString(),
                    documentId = documentId,
                    position = index,
                    originalPath = destination.absolutePath
                )
            }
        } catch (t: Throwable) {
            // The caller's cleanup owns the tmp sources, so they are left alone here.
            deleteDocumentDirQuietly(documentId)
            throw t
        }

        val document = DocumentEntity(
            id = documentId,
            title = title?.trim().takeUnless { it.isNullOrEmpty() } ?: defaultTitle(now),
            createdAt = now,
            updatedAt = now,
            pageCount = pages.size,
            thumbPath = pages.firstOrNull()?.originalPath
        )
        try {
            // Single transaction: a failure cannot persist pageCount = N with zero pages.
            database.withTransaction {
                dao.insertDocument(document)
                dao.insertPages(pages)
            }
        } catch (t: Throwable) {
            deleteDocumentDirQuietly(documentId)
            throw t
        }
        // Only now that the rows are durable may the tmp sources be dropped: deleting them
        // earlier would lose the import if the transaction failed after the copy.
        sourceImages.take(MAX_PAGES).forEach { source ->
            if (source.absolutePath.startsWith(paths.tmpDir.absolutePath)) source.delete()
        }
        return documentId
    }

    suspend fun addPage(documentId: String, source: File): PageEntity {
        val existing = dao.pages(documentId)
        check(existing.size < MAX_PAGES) { "page limit" }
        val destination = paths.newPageFile(documentId)
        val page = PageEntity(
            id = UUID.randomUUID().toString(),
            documentId = documentId,
            position = existing.size,
            originalPath = destination.absolutePath
        )
        try {
            source.copyTo(destination, overwrite = true)
            database.withTransaction {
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
            }
        } catch (t: Throwable) {
            // Never leave an orphaned file behind when the row write fails.
            destination.delete()
            throw t
        }
        // Same rule as createDocument: the tmp source is only baggage once the row is durable.
        if (source.absolutePath.startsWith(paths.tmpDir.absolutePath)) source.delete()
        return page
    }

    suspend fun updatePage(page: PageEntity) {
        dao.updatePage(page)
        touch(page.documentId, null)
    }

    suspend fun deletePage(page: PageEntity) {
        // Row first, then the file, mirroring deleteDocument: no row ever points at a deleted
        // file, and a failed delete leaves both halves consistent instead of a dangling page.
        dao.deletePage(page.id)
        File(page.originalPath).delete()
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
        // Rows first (pages are removed by the FK CASCADE) so no row points at a deleted file.
        dao.deleteDocument(documentId)
        paths.documentDir(documentId).deleteRecursively()
    }

    /**
     * Flattens [top] into [base]: [mergedFile] becomes the base page's new image (its rotation,
     * crop and filter are already baked in), the base keeps its signature overlay, and [top] is
     * removed. Rows change in one transaction; the replaced source files are only deleted after
     * the commit, so a failed transaction leaves both pages intact.
     */
    suspend fun mergePages(base: PageEntity, top: PageEntity, mergedFile: File) {
        require(base.id != top.id) { "cannot merge a page with itself" }
        require(base.documentId == top.documentId) { "pages belong to different documents" }
        val replacedBase = File(base.originalPath)
        val replacedTop = File(top.originalPath)
        database.withTransaction {
            val freshBase = dao.page(base.id) ?: error("base page missing")
            val freshTop = dao.page(top.id) ?: error("top page missing")
            dao.updatePage(
                freshBase.copy(
                    originalPath = mergedFile.absolutePath,
                    rotation = 0,
                    crop = null,
                    filter = FilterType.ORIGINAL.name,
                    ocrText = null
                )
            )
            dao.deletePage(freshTop.id)
            val remaining = dao.pages(base.documentId)
            remaining.forEachIndexed { index, item ->
                if (item.position != index) dao.updatePage(item.copy(position = index))
            }
            dao.document(base.documentId)?.let { document ->
                dao.updateDocument(
                    document.copy(
                        updatedAt = System.currentTimeMillis(),
                        pageCount = remaining.size,
                        thumbPath = remaining.firstOrNull()?.originalPath
                    )
                )
            }
        }
        if (replacedBase.absolutePath != mergedFile.absolutePath) replacedBase.delete()
        if (replacedTop.absolutePath != mergedFile.absolutePath) replacedTop.delete()
    }

    suspend fun reorder(documentId: String, orderedPageIds: List<String>) {
        orderedPageIds.forEachIndexed { index, pageId ->
            dao.page(pageId)?.let { dao.updatePage(it.copy(position = index)) }
        }
        touch(documentId, null)
    }

    private fun deleteDocumentDirQuietly(documentId: String) {
        try {
            paths.documentDir(documentId).deleteRecursively()
        } catch (ignored: Exception) {
            // Best-effort cleanup must never mask the original failure.
        }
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
