package com.essa.scanpro.data

import java.io.File
import java.util.UUID

class StoragePaths(private val filesDir: File) {

    val documentsDir: File get() = File(filesDir, "documents")
    val exportsDir: File get() = File(filesDir, "exports")
    val tmpDir: File get() = File(filesDir, "tmp")
    val signaturesDir: File get() = File(filesDir, "signatures")
    val tessdataDir: File get() = File(filesDir, "tessdata")

    fun documentDir(documentId: String): File = File(documentsDir, documentId)

    fun newPageFile(documentId: String): File =
        File(documentDir(documentId), "page_${UUID.randomUUID()}.jpg")

    fun newTmpFile(prefix: String): File =
        File(tmpDir, "${prefix}_${UUID.randomUUID()}.jpg")

    fun signatureFile(name: String): File = File(signaturesDir, name)

    fun ensureDirs() {
        documentsDir.mkdirs()
        exportsDir.mkdirs()
        tmpDir.mkdirs()
        signaturesDir.mkdirs()
    }
}
