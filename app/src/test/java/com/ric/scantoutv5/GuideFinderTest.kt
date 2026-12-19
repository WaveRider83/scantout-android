package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guides magnétiques — détection du filet sur un profil d'énergie d'arêtes (aucune dépendance
 * OpenCV : [GuideFinder] ne touche que des `FloatArray`, comme [SweepPolicy]).
 */
class GuideFinderTest {

    private fun profile(n: Int, vararg peaks: Pair<Int, Float>): FloatArray {
        val p = FloatArray(n) { 1f } // bruit de fond très faible
        for ((i, v) in peaks) if (i in 0 until n) p[i] = v
        return p
    }

    @Test
    fun bord_franc_pres_du_centre_est_trouve() {
        val p = profile(100, 48 to 200f, 49 to 200f, 50 to 200f)
        val x = GuideFinder.pick(p, p.size, center = 50f, halfWindow = 12f)
        assertEquals(49f, x!!, 0.6f)
    }

    @Test
    fun bord_hors_fenetre_est_ignore() {
        // Arête très forte mais à 40 px du centre : hors de la fenêtre ±12 % ⇒ aucun guide.
        val p = profile(100, 10 to 250f, 11 to 250f)
        assertNull(GuideFinder.pick(p, p.size, center = 50f, halfWindow = 12f))
    }

    @Test
    fun profil_plat_ne_snappe_pas() {
        // Zone de texte dense : moyenne de fenêtre élevée, aucun pic dominant ⇒ pas de filet.
        val p = FloatArray(100) { 30f }
        assertNull(GuideFinder.pick(p, p.size, center = 50f, halfWindow = 12f))
    }

    @Test
    fun bruit_faible_sous_le_seuil_absolu_est_ignore() {
        val p = profile(100, 50 to 15f)
        assertNull(GuideFinder.pick(p, p.size, center = 50f, halfWindow = 12f))
    }

    @Test
    fun deux_bords_egaux_le_plus_proche_du_centre_gagne() {
        val p = profile(100, 44 to 200f, 56 to 200f)
        val x = GuideFinder.pick(p, p.size, center = 50f, halfWindow = 12f)
        assertEquals(44f, x!!, 0.6f) // 44 est à 6 px du centre, 56 à 6 px aussi ⇒ départage stable, on vérifie juste qu'un seul filet sort
        assertTrue(x > 40f && x < 60f)
    }

    @Test
    fun plateau_de_bord_dilate_donne_une_position_sous_pixel() {
        // Canny dilaté : 3 colonnes à égalité, centrées sur 70 ⇒ centroïde ≈ 70.
        val p = profile(200, 69 to 240f, 70 to 255f, 71 to 240f)
        val x = GuideFinder.pick(p, p.size, center = 700f / 10f, halfWindow = 40f)!!
        assertEquals(70f, x, 0.4f)
    }

    @Test
    fun centre_au_bord_du_profil_ne_deborde_pas() {
        val p = profile(20, 0 to 255f, 1 to 255f)
        val x = GuideFinder.pick(p, p.size, center = 0f, halfWindow = 12f)
        assertTrue(x == null || (x >= 0f && x < 20f))
    }

    @Test
    fun profil_trop_court_est_refuse() {
        assertNull(GuideFinder.pick(FloatArray(4) { 255f }, 4, 2f, 1f))
    }

    // --- repli « hors fenêtre » (pickAny) : c'est ce qui débloque le filet VERTICAL ------------

    @Test
    fun bord_de_feuille_hors_fenetre_est_trouve_par_le_repli() {
        // Cas réel : document qui remplit le cadre ⇒ son bord vertical est à ~2 % de l'axe, très
        // loin de la fenêtre ±12 % du centre. pick() ne le voit pas (test ci-dessus), pickAny oui.
        val p = profile(540, 8 to 220f, 9 to 220f)
        assertNull(GuideFinder.pick(p, p.size, center = 270f, halfWindow = 65f))
        val x = GuideFinder.pickAny(p, p.size)
        assertEquals(8.5f, x!!, 0.6f)
    }

    @Test
    fun repli_refuse_un_plateau_de_texte() {
        // Bloc de texte : moyenne élevée partout, aucun pic ≥ 3 × la moyenne ⇒ pas de filet fantôme.
        val p = FloatArray(540) { 30f }
        for (i in 200..340) p[i] = 40f
        assertNull(GuideFinder.pickAny(p, p.size))
    }

    @Test
    fun repli_ignore_les_bords_de_l_image() {
        // Les 3 premiers/derniers pixels sont une bande morte (bord du capteur, pas une arête).
        val p = profile(540, 0 to 255f, 1 to 255f, 539 to 255f)
        assertNull(GuideFinder.pickAny(p, p.size))
    }

    @Test
    fun repli_prend_le_pic_le_plus_fort_du_profil() {
        val p = profile(540, 100 to 120f, 101 to 120f, 400 to 240f, 401 to 240f)
        val x = GuideFinder.pickAny(p, p.size)!!
        assertEquals(400.5f, x, 0.6f)
    }
}

/**
 * Guides magnétiques — budget de calcul : au-delà du coût autorisé, une frame sur deux seulement,
 * avec hystérésis (pas d'oscillation), et les positions précédentes restent affichées.
 */
class GuideBudgetTest {

    @Test
    fun plein_regime_par_defaut() {
        val b = GuideBudget()
        for (f in 0L..9L) assertTrue(b.due(f))
        assertEquals(0L, b.skipped)
        assertFalse(b.everyOther)
    }

    @Test
    fun au_dela_du_budget_une_frame_sur_deux() {
        val b = GuideBudget()
        b.observe(4.0f)
        assertTrue(b.everyOther)
        assertTrue(b.due(2L))
        assertFalse(b.due(3L))
        assertTrue(b.due(4L))
        assertFalse(b.due(5L))
        assertEquals(2L, b.skipped)
    }

    @Test
    fun hysteresis_pas_d_oscillation_entre_les_deux_seuils() {
        val b = GuideBudget(budgetMs = 2.5f, resumeMs = 1.2f)
        b.observe(4.0f)
        assertTrue(b.everyOther)
        b.observe(2.0f)   // entre resume et budget : on RESTE bridé
        assertTrue(b.everyOther)
        b.observe(1.0f)   // franchement sous le seuil de reprise : plein régime
        assertFalse(b.everyOther)
    }
}
