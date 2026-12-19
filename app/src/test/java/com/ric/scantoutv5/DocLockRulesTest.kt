package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Critères purs du verrou de cible (accroche progressive). */
class DocLockRulesTest {

    private fun quad(x: Float, y: Float, s: Float = 100f) =
        listOf(Pt(x, y), Pt(x + s, y), Pt(x + s, y + s), Pt(x, y + s))

    // --- LockStability : stabilité d'accroche ------------------------------------------------

    @Test
    fun `deplacement nul sur un quad immobile`() {
        assertEquals(0f, LockStability.meanVertexDist(quad(10f, 10f), quad(10f, 10f)), 1e-4f)
    }

    @Test
    fun `appariement cyclique des sommets`() {
        val a = quad(0f, 0f)
        val rotated = listOf(a[2], a[3], a[0], a[1])   // même quad, ordre décalé
        assertEquals(0f, LockStability.meanVertexDist(a, LockStability.alignCyclic(a, rotated)), 1e-4f)
    }

    @Test
    fun `historique trop court n_est jamais stable`() {
        val h = listOf(quad(0f, 0f), quad(0f, 0f))
        assertEquals(Float.MAX_VALUE, LockStability.meanDispOver(h, 3), 0f)
        assertFalse(LockStability.isStable(h, 734f, 3, 0.012f))
    }

    @Test
    fun `quad immobile sur 4 mesures est stable`() {
        val h = List(4) { quad(100f, 100f) }
        assertEquals(0f, LockStability.meanDispOver(h, 3), 1e-4f)
        assertTrue(LockStability.isStable(h, 734f, 3, 0.012f))
    }

    @Test
    fun `quad qui glisse de 20 px par frame n_est pas stable`() {
        // 20 px > 1,2 % de 734 px (8,8 px)
        val h = List(4) { i -> quad(100f + 20f * i, 100f) }
        assertEquals(20f, LockStability.meanDispOver(h, 3), 1e-3f)
        assertFalse(LockStability.isStable(h, 734f, 3, 0.012f))
    }

    @Test
    fun `seuil de stabilite relatif a la diagonale`() {
        val h = List(4) { i -> quad(100f + 5f * i, 100f) }   // 5 px par frame
        assertTrue(LockStability.isStable(h, 734f, 3, 0.012f))    // 5 < 8,8 px
        assertFalse(LockStability.isStable(h, 200f, 3, 0.012f))   // 5 > 2,4 px
    }

    @Test
    fun `surface du quad rapportee a la trame`() {
        // quad de 320×180 dans une trame 640×360 = 25 %
        val q = listOf(Pt(0f, 0f), Pt(320f, 0f), Pt(320f, 180f), Pt(0f, 180f))
        assertEquals(0.25f, LockStability.areaRatio(q, 640, 360), 1e-4f)
        assertEquals(0f, LockStability.areaRatio(emptyList(), 640, 360), 0f)
    }

    @Test
    fun `diagonale de la trame`() {
        assertEquals(734.0f, LockStability.diag(640, 360), 0.5f)
    }

    @Test
    fun `geometrie degeneree ne divise jamais par zero`() {
        val q = quad(0f, 0f)
        assertEquals(0f, LockStability.areaRatio(q, 0, 360), 0f)
        assertEquals(0f, LockStability.areaRatio(q, 640, 0), 0f)
        assertEquals(0f, LockStability.areaRatio(listOf(Pt(0f, 0f), Pt(10f, 10f)), 640, 360), 0f)
    }

    @Test
    fun `un contour qui n_a pas quatre sommets n_est pas reapparie`() {
        val trois = listOf(Pt(0f, 0f), Pt(10f, 0f), Pt(10f, 10f))
        // Rendu tel quel : l'appariement cyclique ne s'applique qu'aux quads.
        assertEquals(trois, LockStability.alignCyclic(quad(0f, 0f), trois))
        assertEquals(trois, LockStability.alignCyclic(trois, trois))
    }

    @Test
    fun `deplacement moyen entre deux quads de tailles differentes`() {
        val q4 = quad(0f, 0f)                                  // (0,0) (100,0) (100,100) (0,100)
        val q2 = listOf(Pt(0f, 0f), Pt(0f, 0f))
        // Comparaison sur les min(4,2) = 2 premiers sommets seulement : 0 et 100 px, donc 50 px.
        assertEquals(50f, LockStability.meanVertexDist(q4, q2), 1e-4f)
        assertEquals(Float.MAX_VALUE, LockStability.meanVertexDist(emptyList(), q2), 0f)
    }

}
