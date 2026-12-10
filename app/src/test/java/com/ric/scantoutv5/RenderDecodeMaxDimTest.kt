package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Test

/** `renderDecodeMaxDim` : un rendu ré-encodé (recadrage ou rotation) se décode à la résolution native du dérivé. */
class RenderDecodeMaxDimTest {

    private val crop = floatArrayOf(0.25f, 0.2f, 0.75f, 0.8f) // 50 % × 60 %

    @Test
    fun `sans crop ni rotation garde le plafond d'affichage`() {
        assertEquals(2048, renderDecodeMaxDim(null, 0, 2048))
        assertEquals(1280, renderDecodeMaxDim(null, 0, 1280))
        assertEquals(1280, renderDecodeMaxDim(null, 360, 1280))
        assertEquals(2048, renderDecodeMaxDim(null, -720, 2048))
    }

    @Test
    fun `crop decode a la resolution native du derive`() {
        assertEquals(RENDER_FULL_MAX_DIM, renderDecodeMaxDim(crop, 0, 2048))
        assertEquals(RENDER_FULL_MAX_DIM, renderDecodeMaxDim(crop, 0, 1280))
    }

    @Test
    fun `rotation seule decode aussi a la resolution native`() {
        assertEquals(RENDER_FULL_MAX_DIM, renderDecodeMaxDim(null, 90, 2048))
        assertEquals(RENDER_FULL_MAX_DIM, renderDecodeMaxDim(null, 270, 1280))
    }

    @Test
    fun `crop vide ou malforme ignore`() {
        assertEquals(2048, renderDecodeMaxDim(FloatArray(0), 0, 2048))
        assertEquals(2048, renderDecodeMaxDim(floatArrayOf(0.1f, 0.1f), 0, 2048))
    }

    @Test
    fun `plafond natif couvre la generation des derives`() {
        assertEquals(4096, RENDER_FULL_MAX_DIM)
    }
}
