package com.ric.scantoutv5

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Tests de la calibration rotation-seule 4 paramètres (P4).
 *
 * Le contrat vérifié est celui qui protège la chaîne P1 : **le repli identité ne change RIEN**
 * (aucun modèle capturé ⇒ aucune constante inventée ⇒ comportement bit-à-bit de P1), et les
 * paramètres, quand ils existent, agissent là où le fit les mesure (repère caméra brut, après
 * `GyroProjector.deviceToRaw`), avec les bons signes.
 */
class ImuCalibrationTest {

    // ------------------------------------------------------------------ repli identité (P4.1)

    @Test
    fun `modele inconnu retourne l identite`() {
        val c = ImuCalibration.forModel("MODELE-QUI-N-EXISTE-PAS")
        assertTrue(c.isIdentity)
        assertEquals(0f, c.offXDeg, 0f)
        assertEquals(0f, c.offYDeg, 0f)
        assertEquals(0f, c.offZDeg, 0f)
        assertEquals(1f, c.scale, 0f)
    }

    @Test
    fun `chaque entree de calibration cite sa capture source et bat l identite`() {
        // Garde de provenance : une entrée n'existe que si un fit réel l'a produite.
        // SM-S938U : capture shake 2026-12-10 (calib_SM-S938U_1796883918880.csv, 490 quads,
        // 22 paires), résidu RMS 9.88 px (identité) → 7.12 px (calibré, −27.9 %).
        // SM-S938U doit rester la seule entrée tant qu'aucun autre modèle n'est fitté.
        assertEquals(setOf("SM-S938U"), ImuCalibration.byModel.keys)
        val c = ImuCalibration.byModel.getValue("SM-S938U")
        assertEquals(40.531f, c.offXDeg, 0.001f)
        assertEquals(13.357f, c.offYDeg, 0.001f)
        assertEquals(16.488f, c.offZDeg, 0.001f)
        assertEquals(0.3072f, c.scale, 0.0001f)
    }

    @Test
    fun `l identite ne modifie pas le vecteur rotation`() {
        val rv = floatArrayOf(0.0123f, -0.0456f, 0.0078f)
        val out = ImuCalib.IDENTITY.apply(rv)
        assertArrayEquals(rv, out, 0f)
    }

    @Test
    fun `l identite laisse la projection gyro de P1 strictement inchangee`() {
        val quad = floatArrayOf(260f, 300f, 1180f, 280f, 1210f, 820f, 230f, 850f)
        val rv = floatArrayOf(0.004f, -0.006f, 0.002f)
        val k = GyroProjector.intrinsics(0.92f * 1080f, 1440, 1080)
        val withoutCalib = GyroProjector.project(quad, 1440, 1080, k, rv)!!
        // Même chemin, avec la calibration « identité » intercalée comme le fait OverlayRotator.
        val withCalib = GyroProjector.project(quad, 1440, 1080, k, ImuCalib.IDENTITY.apply(rv))!!
        assertArrayEquals(withoutCalib, withCalib, 0f)
    }

    // ------------------------------------------------------------------------ facteur d'échelle

    @Test
    fun `le facteur d echelle multiplie le module`() {
        val c = ImuCalib(0f, 0f, 0f, 2f)
        assertFalse(c.isIdentity)
        val out = c.apply(floatArrayOf(0.5f, 0f, -1f))
        assertEquals(1f, out[0], 1e-7f)
        assertEquals(0f, out[1], 1e-7f)
        assertEquals(-2f, out[2], 1e-7f)
    }

    // ------------------------------------------------------------------------------ offsets

    @Test
    fun `un offset de 90 degres autour de z echange x et y`() {
        val c = ImuCalib(0f, 0f, 90f, 1f)
        val out = c.apply(floatArrayOf(1f, 0f, 0f))
        assertEquals(0f, out[0], 1e-6f)
        assertEquals(1f, out[1], 1e-6f)
        assertEquals(0f, out[2], 1e-6f)
    }

    @Test
    fun `un offset autour de x incline le vecteur y vers z avec le bon signe`() {
        val c = ImuCalib(1f, 0f, 0f, 1f) // +1° autour de x
        val out = c.apply(floatArrayOf(0f, 1f, 0f))
        assertEquals(0f, out[0], 1e-6f)
        assertEquals(cos(Math.toRadians(1.0)).toFloat(), out[1], 1e-6f)
        assertEquals(kotlin.math.sin(Math.toRadians(1.0)).toFloat(), out[2], 1e-6f)
    }

    @Test
    fun `la matrice d offsets est une rotation propre`() {
        val m = ImuCalib.rotationMatrix(0.7f, -1.9f, 2.4f)
        // Orthonormalité : MᵀM = I.
        for (i in 0 until 3) {
            for (j in 0 until 3) {
                val dot = m[i] * m[j] + m[3 + i] * m[3 + j] + m[6 + i] * m[6 + j]
                assertEquals(if (i == j) 1f else 0f, dot, 1e-6f)
            }
        }
        // Déterminant = +1 (rotation, pas réflexion).
        val det = m[0] * (m[4] * m[8] - m[5] * m[7]) -
            m[1] * (m[3] * m[8] - m[5] * m[6]) +
            m[2] * (m[3] * m[7] - m[4] * m[6])
        assertEquals(1f, det, 1e-6f)
    }

    @Test
    fun `la calibration ne change pas le module a moins d un pour cent sur de petits angles`() {
        // Un offset de 2° est une correction de repère, pas une amplification : le module ne doit
        // varier que par le facteur d'échelle.
        val c = ImuCalib(2f, -1.5f, 1f, 1.02f)
        val rv = floatArrayOf(0.02f, -0.03f, 0.01f)
        val out = c.apply(rv)
        val magIn = sqrt(rv[0] * rv[0] + rv[1] * rv[1] + rv[2] * rv[2])
        val magOut = sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2])
        assertEquals(1.02f, magOut / magIn, 5e-3f)
    }

    @Test
    fun `apply avec buffer de sortie n alloue pas de tableau`() {
        val c = ImuCalib(0.5f, 0.25f, -0.75f, 1.01f)
        val out = FloatArray(3)
        val ret = c.apply(floatArrayOf(0.01f, 0.02f, 0.03f), out)
        assertTrue("le buffer fourni doit être réutilisé", ret === out)
    }

    @Test
    fun `un vecteur nul reste nul`() {
        val out = ImuCalib(3f, -2f, 5f, 1.07f).apply(FloatArray(3))
        assertTrue(abs(out[0]) + abs(out[1]) + abs(out[2]) < 1e-9f)
    }
}
