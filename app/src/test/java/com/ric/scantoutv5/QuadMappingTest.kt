package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests JVM purs du quad de recadrage (NDF 7a) : gate, mapping image analysée → fenêtre visible →
 * normalisé, et rotation (même sens que [OcrSelectionStore.rotateRect]).
 * Aucun Android, aucun OpenCV : lancés par `./gradlew :app:testDebugUnitTest`.
 */
class QuadMappingTest {

    private fun quad(vararg uv: Float) = uv

    private fun assertQuad(expected: FloatArray, actual: FloatArray?) {
        val a = requireNotNull(actual) { "quad null" }
        assertEquals("taille", expected.size, a.size)
        for (i in expected.indices) assertEquals("index $i", expected[i], a[i], 1e-6f)
    }

    private fun assertRect(expected: FloatArray, actual: FloatArray?) {
        val a = requireNotNull(actual) { "rect null" }
        assertEquals("taille", 4, a.size)
        for (i in 0 until 4) assertEquals("index $i", expected[i], a[i], 1e-6f)
    }

    // ---------------------------------------------------------------- gate

    @Test
    fun gate_verrouilleNonApproxime_seulCasRetenu() {
        assertTrue(QuadMapping.fiable(DocLockState.LOCKED, approx = false))
        assertFalse("approx jamais recadré", QuadMapping.fiable(DocLockState.LOCKED, approx = true))
        assertFalse("cadré mais pas verrouillé", QuadMapping.fiable(DocLockState.FRAMED, approx = false))
        assertFalse("en recherche", QuadMapping.fiable(DocLockState.SEARCH, approx = false))
    }

    // ---------------------------------------------------------------- mapping

    @Test
    fun mapping_memeAspect_estIdentite() {
        // Analyse 1600x900 (16:9) et vue 1600x900 : aucune projection.
        val src = listOf(Pt(0f, 0f), Pt(1600f, 0f), Pt(1600f, 900f), Pt(0f, 900f))
        assertQuad(
            quad(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f),
            QuadMapping.toVisibleNormalized(src, 1600, 900, 1600, 900)
        )
    }

    @Test
    fun mapping_quadQuelconque_memeAspect() {
        val src = listOf(Pt(160f, 90f), Pt(1120f, 90f), Pt(1120f, 810f), Pt(160f, 810f))
        assertQuad(
            quad(0.1f, 0.1f, 0.7f, 0.1f, 0.7f, 0.9f, 0.1f, 0.9f),
            QuadMapping.toVisibleNormalized(src, 1600, 900, 1600, 900)
        )
    }

    @Test
    fun mapping_vuePlusHaute_queLImage_coupeLesCotes() {
        // Vue 1000x1000 : FILL_CENTER agrandit la largeur, l'image (1777 px) déborde de chaque côté.
        // x=0 part à dx = (1000 - 1600*1.1111)/2 = -388.9 px → u = -0.3889 (hors champ, borné plus tard).
        val src = listOf(Pt(0f, 0f), Pt(1600f, 0f), Pt(1600f, 900f), Pt(0f, 900f))
        val q = requireNotNull(QuadMapping.toVisibleNormalized(src, 1600, 900, 1000, 1000))
        assertEquals(-388.8889f / 1000f, q[0], 1e-4f) // x=0 → -388.9 px (hors champ à gauche)
        assertEquals(0f, q[1], 1e-6f)
        assertEquals(1388.8889f / 1000f, q[2], 1e-4f) // x=1600 → 1388.9 px
        assertEquals(0f, q[3], 1e-6f)
        assertEquals(1388.8889f / 1000f, q[4], 1e-4f)
        assertEquals(1f, q[5], 1e-6f) // y=900 → bas de la vue
        assertEquals(-388.8889f / 1000f, q[6], 1e-4f)
        assertEquals(1f, q[7], 1e-6f)
        // Le recadrage borne à la photo réellement écrite (pas de pixel hors champ).
        val r = requireNotNull(QuadMapping.boundsOf(q))
        assertRect(floatArrayOf(0f, 0f, 1f, 1f), r)
        // …alors que les proportions brutes restent fidèles (réversibilité).
        assertRect(
            floatArrayOf(-388.8889f / 1000f, 0f, 1388.8889f / 1000f, 1f),
            QuadMapping.boundsOf(q, clamp = false)
        )
    }

    @Test
    fun mapping_vuePlusLarge_queLImage_coupeHautEtBas() {
        // Vue 1600x800 : FILL_CENTER garde la largeur, la hauteur utile = 800 px (image 900 px).
        // dy = (800 - 900)/2 = -50 px → y=0 part à v = -0.0625, y=450 à 0.5, y=900 à 1.0625.
        val src = listOf(Pt(0f, 450f), Pt(1600f, 450f), Pt(1600f, 900f), Pt(0f, 900f))
        val q = requireNotNull(QuadMapping.toVisibleNormalized(src, 1600, 900, 1600, 800))
        assertEquals(0f, q[0], 1e-6f)
        assertEquals(400f / 800f, q[1], 1e-4f)
        assertEquals(850f / 800f, q[5], 1e-4f)
        assertEquals(1f, q[2], 1e-6f)
        assertEquals(400f / 800f, q[3], 1e-4f)
        assertEquals(850f / 800f, q[7], 1e-4f)
        // Bas du ticket hors champ (v = 1.0625) : le recadrage se borne aux pixels écrits.
        assertRect(floatArrayOf(0f, 0.5f, 1f, 1f), QuadMapping.boundsOf(q))
    }

    @Test
    fun mapping_entreesInvalides_null() {
        val trois = listOf(Pt(0f, 0f), Pt(10f, 0f), Pt(10f, 10f))
        assertNull(QuadMapping.toVisibleNormalized(trois, 1600, 900, 1600, 900))
        assertNull(QuadMapping.toVisibleNormalized(listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f)), 0, 900, 1600, 900))
        assertNull(QuadMapping.toVisibleNormalized(listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f)), 1600, 900, 0, 900))
    }

    // ---------------------------------------------------------------- rotation

    /** Un quad normalisé axis-aligned, comme celui d'un ticket cadré. */
    private val rectQuad = quad(0.1f, 0.2f, 0.7f, 0.2f, 0.7f, 0.9f, 0.1f, 0.9f)

    @Test
    fun rotation_0_neChangeRien() {
        assertQuad(rectQuad, QuadMapping.rotate(rectQuad, 0))
        assertQuad(rectQuad, QuadMapping.rotate(rectQuad, 360))
    }

    @Test
    fun rotation_90Horaire_coinHautGauchePartEnHautDroite() {
        // (u,v) -> (1-v, u) : le bord gauche de l'image part en haut.
        assertQuad(
            quad(0.8f, 0.1f, 0.8f, 0.7f, 0.1f, 0.7f, 0.1f, 0.1f),
            QuadMapping.rotate(rectQuad, 90)
        )
        assertRect(
            floatArrayOf(0.1f, 0.1f, 0.8f, 0.7f),
            QuadMapping.boundsOf(QuadMapping.rotate(rectQuad, 90))
        )
    }

    @Test
    fun rotation_180_estUnPointCentral() {
        assertQuad(
            quad(0.9f, 0.8f, 0.3f, 0.8f, 0.3f, 0.1f, 0.9f, 0.1f),
            QuadMapping.rotate(rectQuad, 180)
        )
        assertRect(
            floatArrayOf(0.3f, 0.1f, 0.9f, 0.8f),
            QuadMapping.boundsOf(QuadMapping.rotate(rectQuad, 180))
        )
    }

    @Test
    fun rotation_270Horaire_coinHautGauchePartEnBasGauche() {
        // (u,v) -> (v, 1-u).
        assertQuad(
            quad(0.2f, 0.9f, 0.2f, 0.3f, 0.9f, 0.3f, 0.9f, 0.9f),
            QuadMapping.rotate(rectQuad, 270)
        )
        assertRect(
            floatArrayOf(0.2f, 0.3f, 0.9f, 0.9f),
            QuadMapping.boundsOf(QuadMapping.rotate(rectQuad, 270))
        )
    }

    @Test
    fun rotation_concordeAvecRotateRect_surLes4Rotations() {
        // Le quad et le recadrage (#crop) doivent tourner IDENTIQUEMENT, sinon le cadre et la
        // découpe divergent après une rotation dans la fiche capture.
        val bounds = requireNotNull(QuadMapping.boundsOf(rectQuad))
        for (d in listOf(0, 90, 180, 270)) {
            val rotatedQuad = requireNotNull(QuadMapping.rotate(rectQuad, d))
            assertRect(
                requireNotNull(OcrSelectionStore.rotateRect(bounds, d)),
                QuadMapping.boundsOf(rotatedQuad)
            )
        }
    }

    @Test
    fun rotation_allerRetour_revientAuDepart() {
        for ((a, b) in listOf(90 to 270, 270 to 90, 180 to 180)) {
            val aller = requireNotNull(QuadMapping.rotate(rectQuad, a))
            assertQuad(rectQuad, QuadMapping.rotate(aller, b))
        }
    }

    @Test
    fun rotation_entreesInvalides_null() {
        assertNull(QuadMapping.rotate(quad(0f, 0f, 1f, 1f), 90))
        assertNull(QuadMapping.rotate(rectQuad, 45))
        assertNull(QuadMapping.rotate(rectQuad, -30))
        assertNull(QuadMapping.boundsOf(quad(0f, 0f, 1f, 1f)))
    }

    @Test
    fun rotation_negatifs_normalises() {
        // -90° ≡ 270° : les degrés sont ramenés dans [0,360).
        assertQuad(
            requireNotNull(QuadMapping.rotate(rectQuad, 270)),
            QuadMapping.rotate(rectQuad, -90)
        )
    }
}
