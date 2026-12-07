package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `rotateRect` doit suivre le sens HORAIRE de `Matrix.postRotate(+degrees)` (rotateBitmapTop). */
class CropRotateTest {

    private fun assertRect(expected: FloatArray, actual: FloatArray?) {
        val a = requireNotNull(actual) { "rotateRect a renvoyé null" }
        assertEquals("taille", expected.size, a.size)
        for (i in expected.indices) assertEquals("index $i", expected[i], a[i], 1e-6f)
    }

    @Test
    fun `moitie gauche devient moitie haute apres +90 horaire`() {
        // Image tournée de 90° dans le sens horaire : le bord gauche part en haut.
        assertRect(
            floatArrayOf(0f, 0f, 1f, 0.5f),
            OcrSelectionStore.rotateRect(floatArrayOf(0f, 0f, 0.5f, 1f), 90)
        )
    }

    @Test
    fun `rectangle quelconque apres +90 horaire`() {
        assertRect(
            floatArrayOf(0.1f, 0.1f, 0.8f, 0.7f),
            OcrSelectionStore.rotateRect(floatArrayOf(0.1f, 0.2f, 0.7f, 0.9f), 90)
        )
    }

    @Test
    fun `moitie haute devient moitie droite apres +90 horaire`() {
        assertRect(
            floatArrayOf(0.5f, 0f, 1f, 1f),
            OcrSelectionStore.rotateRect(floatArrayOf(0f, 0f, 1f, 0.5f), 90)
        )
    }

    @Test
    fun `+180 est l oppose du rectangle`() {
        assertRect(
            floatArrayOf(0.3f, 0.1f, 0.9f, 0.8f),
            OcrSelectionStore.rotateRect(floatArrayOf(0.1f, 0.2f, 0.7f, 0.9f), 180)
        )
    }

    @Test
    fun `+270 inverse +90`() {
        val src = floatArrayOf(0.1f, 0.2f, 0.7f, 0.9f)
        val r90 = requireNotNull(OcrSelectionStore.rotateRect(src, 90))
        assertRect(src, OcrSelectionStore.rotateRect(r90, 270))
    }

    @Test
    fun `+90 inverse +270`() {
        val src = floatArrayOf(0f, 0f, 0.5f, 1f)
        val r270 = requireNotNull(OcrSelectionStore.rotateRect(src, 270))
        assertRect(src, OcrSelectionStore.rotateRect(r270, 90))
    }

    @Test
    fun `angles non multiples de 90 ignores`() {
        assertNull(OcrSelectionStore.rotateRect(floatArrayOf(0f, 0f, 1f, 1f), 45))
        assertNull(OcrSelectionStore.rotateRect(floatArrayOf(0f, 0f, 1f, 1f), 360 + 45))
        assertNull(OcrSelectionStore.rotateRect(floatArrayOf(0f, 0f, 1f), 90))
    }

    @Test
    fun `zero degre est neutre`() {
        assertRect(
            floatArrayOf(0.1f, 0.2f, 0.7f, 0.9f),
            OcrSelectionStore.rotateRect(floatArrayOf(0.1f, 0.2f, 0.7f, 0.9f), 0)
        )
    }
}
