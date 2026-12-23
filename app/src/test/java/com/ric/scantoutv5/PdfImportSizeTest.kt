package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dimensions de rendu d'une page PDF importée : ≈ 2000 px sur le grand côté, proportions conservées. */
class PdfImportSizeTest {

    @Test
    fun `page A4 portrait borne le grand cote a 2000 et garde les proportions`() {
        val (w, h) = PdfImport.renderSize(595, 842)
        assertEquals(2000, h)
        assertTrue("largeur attendue ≈ ${595 * 2000 / 842}", kotlin.math.abs(w - 1413) <= 1)
    }

    @Test
    fun `page paysage borne la largeur a 2000`() {
        val (w, h) = PdfImport.renderSize(842, 595)
        assertEquals(2000, w)
        assertTrue("hauteur attendue ≈ ${595 * 2000 / 842}", kotlin.math.abs(h - 1413) <= 1)
    }

    @Test
    fun `maxDim personnalise est respecte`() {
        val (w, h) = PdfImport.renderSize(600, 1200, maxDim = 600)
        assertEquals(300, w)
        assertEquals(600, h)
    }

    @Test
    fun `dimensions nulles ou absurdes ne produisent jamais 0 px`() {
        val (w, h) = PdfImport.renderSize(0, 0)
        assertTrue(w >= 1 && h >= 1)
    }
}
