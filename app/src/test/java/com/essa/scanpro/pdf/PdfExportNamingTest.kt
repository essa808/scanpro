package com.essa.scanpro.pdf

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfExportNamingTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun firstExportUsesPlainName() {
        assertEquals(
            "doc.pdf",
            PdfExporter.uniqueOutput(temp.root, "doc").name
        )
    }

    @Test
    fun existingFileGetsNumericSuffix() {
        temp.newFile("doc.pdf").createNewFile()
        assertEquals("doc (2).pdf", PdfExporter.uniqueOutput(temp.root, "doc").name)

        temp.newFile("doc (2).pdf").createNewFile()
        assertEquals("doc (3).pdf", PdfExporter.uniqueOutput(temp.root, "doc").name)
    }

    @Test
    fun collisionFreeNameStaysInsideDirectory() {
        temp.newFile("doc.pdf").createNewFile()
        val output = PdfExporter.uniqueOutput(temp.root, "doc")
        assertEquals(temp.root, output.parentFile)
    }
}
