package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verrouille le format texte de la capture de calibration (P4.2) sur le parseur
 * `tools/gyro_calib/fit_gyro_calib.py` : ordre des champs, horloges, unités.
 *
 * Un décalage d'un seul champ ne casse aucun build — il rend le fit silencieusement faux (les
 * paramètres sortent, mais faux). D'où ce test.
 */
class GyroCalibCsvTest {

    @Test
    fun `l en-tete identifie la version et le modele`() {
        val h = GyroCalibCsv.header("SM-S901B", 123L)
        assertTrue(h.startsWith("# "))
        assertTrue(h.contains(GyroCalibCsv.VERSION))
        assertTrue(h.contains("model=SM-S901B"))
        assertTrue(h.contains("start=123"))
    }

    @Test
    fun `une ligne gyro porte le timestamp puis wx wy wz`() {
        val f = GyroCalibCsv.gyro(1_000_000_000L, 0.5f, -0.25f, 1f).split(",")
        assertEquals("G", f[0])
        assertEquals("1000000000", f[1])
        assertEquals("0.500000", f[2])
        assertEquals("-0.250000", f[3])
        assertEquals("1.000000", f[4])
    }

    @Test
    fun `une ligne quad porte 19 champs dans l ordre du parseur`() {
        val quad = floatArrayOf(260f, 300f, 1180f, 280f, 1210f, 820f, 230f, 850f)
        val conf = floatArrayOf(0.9f, 0.8f, 1f, 0f)
        val f = GyroCalibCsv.quad(4242L, 90, 1440, 1080, 0.92f, 90, quad, conf).split(",")
        assertEquals(19, f.size)
        assertEquals("Q", f[0])
        assertEquals("4242", f[1])          // imageNs (elapsedRealtimeNanos)
        assertEquals("90", f[2])            // rotDeg
        assertEquals("1440", f[3])          // w
        assertEquals("1080", f[4])          // h
        assertEquals("0.9200", f[5])        // focalRatio
        assertEquals("90", f[6])            // sensorOrientation
        assertEquals("260.00", f[7])        // quad[0] … px IMAGE
        assertEquals("850.00", f[14])       // quad[7]
        assertEquals("0.900", f[15])        // conf[0]
        assertEquals("0.000", f[18])        // conf[3]
    }

    @Test
    fun `confiance absente vaut zero - confiance inconnue`() {
        val quad = FloatArray(8) { it.toFloat() }
        val f = GyroCalibCsv.quad(1L, 0, 640, 360, 0.9f, 90, quad, null).split(",")
        assertEquals("0.000", f[15])
        assertEquals("0.000", f[18])
    }
}
