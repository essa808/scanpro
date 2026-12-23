package com.essa.scanpro.export

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ImageExporterTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun singlePageUsesPlainName() {
        assertEquals("doc.jpg", ImageExporter.pageName("doc", 0, 1))
    }

    @Test
    fun multiPageNumbersEveryPage() {
        assertEquals("doc-1.jpg", ImageExporter.pageName("doc", 0, 3))
        assertEquals("doc-2.jpg", ImageExporter.pageName("doc", 1, 3))
        assertEquals("doc-3.jpg", ImageExporter.pageName("doc", 2, 3))
    }

    @Test
    fun uniqueStemKeepsAFreeName() {
        assertEquals("doc", ImageExporter.uniqueStem(temp.root, "doc", 2))
        assertEquals("doc", ImageExporter.uniqueStem(temp.root, "doc", 1))
    }

    @Test
    fun uniqueStemChecksEveryNumberedFile() {
        File(temp.root, "doc-2.jpg").createNewFile()
        assertEquals("doc (2)", ImageExporter.uniqueStem(temp.root, "doc", 3))
        File(temp.root, "doc (2)-3.jpg").createNewFile()
        assertEquals("doc (3)", ImageExporter.uniqueStem(temp.root, "doc", 3))
    }

    @Test
    fun uniqueStemSinglePageChecksThePlainFile() {
        File(temp.root, "doc.jpg").createNewFile()
        assertEquals("doc (2)", ImageExporter.uniqueStem(temp.root, "doc", 1))
    }
}
