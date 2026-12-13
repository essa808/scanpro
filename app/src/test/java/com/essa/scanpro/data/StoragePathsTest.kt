package com.essa.scanpro.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoragePathsTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun pageFilesLiveInsideDocumentDirectory() {
        val paths = StoragePaths(temp.root)
        val file = paths.newPageFile("doc-1")
        assertEquals(paths.documentDir("doc-1"), file.parentFile)
        assertTrue(file.name.endsWith(".jpg"))
        assertNotEquals(file.name, paths.newPageFile("doc-1").name)
    }

    @Test
    fun signatureFileUsesSignaturesDirectory() {
        val paths = StoragePaths(temp.root)
        assertEquals(paths.signaturesDir, paths.signatureFile("sig_a.png").parentFile)
    }
}
