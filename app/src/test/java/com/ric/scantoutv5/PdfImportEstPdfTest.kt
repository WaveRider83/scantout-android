package com.ric.scantoutv5

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Décision PDF d'un URI importé : type MIME précis décisif, type générique → extension du nom. */
class PdfImportEstPdfTest {

    @Test
    fun `type pdf est reconnu`() {
        assertTrue(PdfImport.estPdf("application/pdf", "scan.pdf"))
        assertTrue(PdfImport.estPdf("application/x-pdf", "document"))
        assertTrue(PdfImport.estPdf("Application/PDF; charset=binary", "document"))
    }

    @Test
    fun `type generique ou absent retombe sur l extension pdf`() {
        assertTrue(PdfImport.estPdf("application/octet-stream", "facture.pdf"))
        assertTrue(PdfImport.estPdf("binary/octet-stream", "FACTURE.PDF"))
        assertTrue(PdfImport.estPdf("*/*", "facture.pdf"))
        assertTrue(PdfImport.estPdf(null, "facture.pdf"))
        assertTrue(PdfImport.estPdf("", "facture.pdf"))
        assertTrue(PdfImport.estPdf("   ", "facture.pdf"))
    }

    @Test
    fun `type image precis reste decisif meme avec un nom en pdf`() {
        assertFalse(PdfImport.estPdf("image/png", "facture.pdf"))
        assertFalse(PdfImport.estPdf("image/jpeg", "scan.pdf"))
    }

    @Test
    fun `type generique sans extension pdf n est pas un pdf`() {
        assertFalse(PdfImport.estPdf("application/octet-stream", "photo.jpg"))
        assertFalse(PdfImport.estPdf("application/octet-stream", "document"))
        assertFalse(PdfImport.estPdf("*/*", "photo.jpeg"))
        assertFalse(PdfImport.estPdf(null, null))
        assertFalse(PdfImport.estPdf("", ""))
        assertFalse(PdfImport.estPdf(null, "pdf"))
    }
}
