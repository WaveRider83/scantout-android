package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Accroche magnétique du cadre flottant sur les candidats DÉJÀ calculés par le balayage : critère
 * de distance centre → bord du candidat (< 10 % de la diagonale de l'image), et choix du plus
 * proche. Aucune dépendance OpenCV : ce sont des géométries pures.
 */
class MagneticSnapTest {

    private fun quad(x0: Float, y0: Float, x1: Float, y1: Float) = listOf(
        Pt(x0, y0), Pt(x1, y0), Pt(x1, y1), Pt(x0, y1)
    )

    @Test
    fun centre_dans_le_candidat_distance_nulle() {
        val q = quad(100f, 100f, 400f, 400f)
        assertEquals(0f, MagneticSnap.distanceToQuad(Pt(250f, 250f), q), 0f)
    }

    @Test
    fun distance_au_bord_hors_du_candidat() {
        val q = quad(100f, 100f, 400f, 400f)
        // 30 px à gauche du bord gauche.
        assertEquals(30f, MagneticSnap.distanceToQuad(Pt(70f, 250f), q), 0.001f)
    }

    @Test
    fun candidat_le_plus_proche_dans_la_zone_est_retenu() {
        val far = QuadCand(quad(0f, 0f, 50f, 50f), 1.0, null)
        val near = QuadCand(quad(490f, 490f, 900f, 900f), 1.0, null)
        val diag = 1000f
        val picked = MagneticSnap.pick(Pt(460f, 460f), listOf(far, near), diag)
        assertSame(near, picked)
    }

    @Test
    fun aucun_candidat_hors_de_la_zone_magnetique() {
        // 10 % de 1000 px = 100 px : un candidat à 200 px du centre ne s'accroche pas.
        val q = QuadCand(quad(600f, 600f, 800f, 800f), 1.0, null)
        assertNull(MagneticSnap.pick(Pt(400f, 400f), listOf(q), 1000f))
    }

    @Test
    fun liste_vide_ou_diagonale_nulle_ne_crashe_pas() {
        assertNull(MagneticSnap.pick(Pt(10f, 10f), emptyList(), 1000f))
        assertNull(MagneticSnap.pick(Pt(10f, 10f), listOf(QuadCand(quad(0f, 0f, 5f, 5f), 1.0, null)), 0f))
    }

    @Test
    fun polygone_degenere_signale_infini() {
        assertEquals(Float.MAX_VALUE, MagneticSnap.distanceToQuad(Pt(0f, 0f), listOf(Pt(1f, 1f))), 0f)
    }
}
