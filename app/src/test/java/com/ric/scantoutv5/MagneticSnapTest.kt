package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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

    // --- REPÈRE de l'accroche (revue B3) --------------------------------------------------------
    //
    // `floatCenterX/Y` est poussé par l'overlay en px image REDRESSÉE ; les candidats du balayage
    // vivent en repère CAPTEUR brut. En production rotationDeg=90/270 (app portrait, analyse en
    // paysage 960×540) les deux repères diffèrent d'une rotation : comparer le centre redressé aux
    // quads bruts n'accroche rien (ou un candidat arbitraire). Ce test reproduit la géométrie réelle
    // et exige que la sélection se fasse sur les sommets REDRESSÉS.

    @Test
    fun accroche_en_repere_redresse_et_non_brut_rotation_90() {
        val srcW = 960
        val srcH = 540
        val rot = 90
        // Deux candidats du balayage, repère CAPTEUR (paysage 960×540).
        val rawA = quad(500f, 60f, 900f, 200f)
        val rawB = quad(100f, 400f, 300f, 480f)
        val upA = DocGeometry.rotateToUpright(rawA, rot, srcW, srcH).first
        val upB = DocGeometry.rotateToUpright(rawB, rot, srcW, srcH).first
        // Centre du cadre flottant tel que publié : px image REDRESSÉE (540×960).
        val centerUp = Pt(400f, 700f)
        val diag = kotlin.math.hypot(srcW.toDouble(), srcH.toDouble()).toFloat()

        // Le candidat A contient bien ce centre… une fois redressé.
        assertTrue(MagneticSnap.distanceToQuad(centerUp, upA) == 0f)

        // BUG (avant revue B3) : centre redressé comparé aux quads BRUTS ⇒ aucun candidat.
        assertEquals(-1, MagneticSnap.pickIndex(centerUp, 2, diag) { if (it == 0) rawA else rawB })
        assertNull(
            MagneticSnap.pick(
                centerUp,
                listOf(QuadCand(rawA, 1.0, null), QuadCand(rawB, 1.0, null)),
                diag
            )
        )

        // FIX : mêmes candidats en repère REDRESSÉ ⇒ le bon quad est accroché (index et objet).
        assertEquals(0, MagneticSnap.pickIndex(centerUp, 2, diag) { if (it == 0) upA else upB })
        val uprightCands = listOf(QuadCand(upA, 1.0, null), QuadCand(upB, 1.0, null))
        assertSame(uprightCands[0], MagneticSnap.pick(centerUp, uprightCands, diag))
    }

    @Test
    fun pick_index_et_pick_donnent_le_meme_candidat() {
        val far = quad(0f, 0f, 50f, 50f)
        val near = quad(490f, 490f, 900f, 900f)
        val cands = listOf(QuadCand(far, 1.0, null), QuadCand(near, 1.0, null))
        val center = Pt(460f, 460f)
        // pickIndex est la seule implémentation du choix : pick ne fait que l'envelopper.
        assertEquals(1, MagneticSnap.pickIndex(center, cands.size, 1000f) { cands[it].pts })
        assertSame(cands[1], MagneticSnap.pick(center, cands, 1000f))
    }

    // --- Continuité inter-frames du candidat magnétique (revue B2) ------------------------------
    //
    // Un candidat magnétique ne devient une CIBLE que s'il est le même que celui de la frame
    // précédente (≤ 3 % de diagonale, même rotation, < 400 ms) pendant 2 frames consécutives, et
    // s'il reste dans le rayon d'acceptation (0,35 diag) du quad déjà suivi. C'est la même
    // continuité que le circuit LOCKED normal : sans elle, le verrou tombait en 1 frame.

    private val diag = 1000f
    private val t0 = 10_000L

    @Test
    fun premier_candidat_jamais_adopte_meme_dans_la_zone() {
        val gate = MagnetCandGate()
        // Zone magnétique OK (le candidat contient le centre) mais AUCUNE frame précédente.
        assertFalse(gate.offer(quad(400f, 400f, 600f, 600f), 0, t0, diag, null))
        assertEquals(1, gate.consecutive)
    }

    @Test
    fun deux_frames_consecutives_du_meme_candidat_adoptent() {
        val gate = MagnetCandGate()
        assertFalse(gate.offer(quad(400f, 400f, 600f, 600f), 0, t0, diag, null))
        assertTrue(gate.offer(quad(400f, 400f, 600f, 600f), 0, t0 + 50, diag, null))
    }

    @Test
    fun candidat_qui_saute_hors_continuite_n_est_jamais_adopte() {
        val gate = MagnetCandGate()
        assertFalse(gate.offer(quad(100f, 100f, 300f, 300f), 0, t0, diag, null))
        // Saut de 400 px ≫ 3 % de 1000 px : le compteur repart à 1, pas d'adoption.
        assertFalse(gate.offer(quad(500f, 500f, 700f, 700f), 0, t0 + 50, diag, null))
        assertEquals(1, gate.consecutive)
        // Il suffit d'une frame de plus sur CE candidat pour qu'il devienne stable.
        assertTrue(gate.offer(quad(500f, 500f, 700f, 700f), 0, t0 + 100, diag, null))
    }

    @Test
    fun petit_bruit_sous_3_pour_cent_reste_continu() {
        val gate = MagnetCandGate()
        assertFalse(gate.offer(quad(400f, 400f, 600f, 600f), 0, t0, diag, null))
        // 10 px de déplacement moyen sur 1000 px de diagonale = 1 % : toujours le même candidat.
        assertTrue(gate.offer(quad(410f, 405f, 610f, 605f), 0, t0 + 50, diag, null))
    }

    @Test
    fun candidat_perime_perd_la_continuite() {
        val gate = MagnetCandGate()
        assertFalse(gate.offer(quad(400f, 400f, 600f, 600f), 0, t0, diag, null))
        // > 400 ms entre deux observations : on repart de zéro (pas d'adoption sur une mémoire morte).
        assertFalse(gate.offer(quad(400f, 400f, 600f, 600f), 0, t0 + 401, diag, null))
    }

    @Test
    fun changement_de_rotation_perd_la_continuite() {
        val gate = MagnetCandGate()
        assertFalse(gate.offer(quad(400f, 400f, 600f, 600f), 0, t0, diag, null))
        assertFalse(gate.offer(quad(400f, 400f, 600f, 600f), 90, t0 + 50, diag, null))
    }

    @Test
    fun candidat_trop_loin_du_quad_suivi_n_est_pas_adopte() {
        val gate = MagnetCandGate()
        val suivi = quad(0f, 0f, 200f, 200f)
        assertFalse(gate.offer(quad(800f, 800f, 1000f, 1000f), 0, t0, diag, suivi))
        // Même candidat 2 frames de suite mais à ~848 px du quad suivi (> 0,35 × 1000) : refus.
        assertFalse(gate.offer(quad(800f, 800f, 1000f, 1000f), 0, t0 + 50, diag, suivi))
        // Rayon d'acceptation du circuit normal conservé : 0,35 × diagonale.
        assertEquals(0.35f, MagneticSnap.REF_RADIUS_RATIO, 0f)
    }

    @Test
    fun reset_annule_la_continuite_acquise() {
        val gate = MagnetCandGate()
        assertFalse(gate.offer(quad(400f, 400f, 600f, 600f), 0, t0, diag, null))
        assertTrue(gate.offer(quad(400f, 400f, 600f, 600f), 0, t0 + 50, diag, null))
        gate.reset()
        assertEquals(0, gate.consecutive)
        assertFalse(gate.offer(quad(400f, 400f, 600f, 600f), 0, t0 + 100, diag, null))
    }
}
