package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cadre flottant piloté au gyro — logique PURE (aucune dépendance Android) : seuil de « geste
 * franc », intégration du flux, friction, inertie, clamp avec marge et recentrage au double tap.
 *
 * Ces tests portent sur les grandeurs qui décident du ressenti : « pas de dérive au repos » et
 * « le cadre suit le contenu sur un geste franc » sont des propriétés de l'intégrateur, pas de
 * l'écran.
 */
class FloatingFrameTest {

    private val viewW = 1080f
    private val viewH = 2340f
    private val frameMs = 16.6667f

    /** Un pas complet (16,7 ms) avec un flux donné. */
    private fun FloatingFrame.step(
        flowDx: Float = 0f,
        flowDy: Float = 0f,
        decisive: Boolean = false,
        attractX: Float? = null,
        attractY: Float? = null
    ) = step(frameMs, viewW, viewH, flowDx, flowDy, decisive, attractX, attractY)

    // --- (c) seuil « geste franc » -------------------------------------------------------------

    @Test
    fun seuil_de_geste_franc_est_entre_1_et_2_rad_s() {
        assertFalse(FloatingFramePolicy.isDecisive(1.0f))
        assertFalse(FloatingFramePolicy.isDecisive(1.7f))
        assertTrue(FloatingFramePolicy.isDecisive(2.0f))
        assertTrue(FloatingFramePolicy.isDecisive(4.5f))
        assertEquals(1.75f, FloatingFramePolicy.DECISIVE_RAD_S, 0.001f)
    }

    @Test
    fun sous_le_seuil_aucun_mouvement_meme_avec_un_flux_parasite() {
        val f = FloatingFrame()
        // Visée fine : le flux gyro « bouge » un peu mais l'appareil n'a pas fait de geste franc.
        repeat(60) { f.step(flowDx = 3f, flowDy = -2f, decisive = false) }
        assertEquals(0f, f.dx, 0.001f)
        assertEquals(0f, f.dy, 0.001f)
        assertFalse(f.isDisplaced())
    }

    // --- (a) intégration offset / friction ----------------------------------------------------

    @Test
    fun geste_franc_deplace_le_cadre_du_flux_du_contenu() {
        val f = FloatingFrame()
        f.step(flowDx = 100f, flowDy = 40f, decisive = true)
        // Friction 8 % appliquée à la vitesse injectée : ~92 px pour un flux de 100 px.
        assertEquals(92f, f.dx, 0.5f)
        assertEquals(36.8f, f.dy, 0.5f)
        assertTrue(f.isDisplaced())
    }

    @Test
    fun friction_ecrete_la_vitesse_de_8_pour_cent_par_frame() {
        val f = FloatingFrame()
        f.step(flowDx = 100f, decisive = true)
        val v0 = f.vx
        f.step() // plus de geste : seule l'inertie porte
        assertEquals(v0 * 0.92f, f.vx, v0 * 0.001f)
    }

    @Test
    fun inertie_s_eteint_par_friction_de_8_pour_cent_par_frame() {
        val f = FloatingFrame()
        f.step(flowDx = 20f, decisive = true)
        val v0 = f.vx
        val atGesture = f.dx
        repeat(18) { f.step() }
        // 8 % de vitesse perdue par frame de référence (60 Hz) : v(18) = v0 × 0,92^18 ≈ 0,22 × v0.
        assertEquals(v0 * Math.pow(0.92, 18.0).toFloat(), f.vx, v0 * 0.02f)
        // L'inertie ajoute du déplacement mais elle s'éteint : elle ne « continue » pas la scène.
        assertTrue(f.dx > atGesture)
        assertTrue("dx=${f.dx}", f.dx < atGesture + 400f)
    }

    @Test
    fun une_rotation_continue_ne_fait_pas_diverger_l_offset() {
        val f = FloatingFrame()
        // 100 frames à flux constant : la position suit le contenu frame par frame, sans emballement.
        repeat(100) { f.step(flowDx = 1f, decisive = true) }
        assertEquals(92f, f.dx, 8f)
    }

    @Test
    fun clamp_avec_marge_le_reticule_reste_visible() {
        val f = FloatingFrame()
        repeat(600) { f.step(flowDx = 200f, flowDy = 200f, decisive = true) }
        val margin = maxOf(
            FloatingFramePolicy.MIN_MARGIN_PX,
            FloatingFramePolicy.MARGIN_RATIO * minOf(viewW, viewH)
        )
        assertTrue(f.dx <= viewW / 2f - margin + 0.5f)
        assertTrue(f.dy <= viewH / 2f - margin + 0.5f)
        // Une fois collé au bord, la vitesse ne pousse plus (pas de re-départ brutal).
        assertEquals(0f, f.vx, 0.001f)
    }

    @Test
    fun vue_inconnue_ne_deplace_rien() {
        val f = FloatingFrame()
        f.step(frameMs, 0f, 0f, 50f, 50f, decisive = true)
        assertEquals(0f, f.dx, 0f)
    }

    // --- recentrage (double tap) --------------------------------------------------------------

    @Test
    fun recentrage_ramene_au_centre_en_200_ms() {
        val f = FloatingFrame()
        repeat(10) { f.step(flowDx = 40f, decisive = true) }
        assertTrue(f.isDisplaced())
        val start = f.dx
        f.recenter()
        assertTrue(f.recentering)
        repeat(12) { f.step() } // ~200 ms : l'essentiel du retour est fait
        assertTrue("reste ${f.dx} sur $start", kotlin.math.abs(f.dx) < start * 0.08f)
        repeat(12) { f.step() } // ~400 ms : recentrage terminé, plus d'animation
        assertEquals(0f, f.dx, 1.5f)
        assertEquals(0f, f.dy, 1.5f)
        assertFalse(f.recentering)
        assertFalse(f.snapping)
    }

    @Test
    fun reset_immediat_efface_offset_et_vitesse() {
        val f = FloatingFrame()
        repeat(5) { f.step(flowDx = 50f, flowDy = -20f, decisive = true) }
        f.reset()
        assertEquals(0f, f.dx, 0f)
        assertEquals(0f, f.dy, 0f)
        assertEquals(0f, f.speed(), 0f)
        assertFalse(f.snapping)
    }

    // --- (b) aimantation sur un filet ---------------------------------------------------------

    @Test
    fun aimantation_ramene_le_cadre_sur_le_filet() {
        val f = FloatingFrame()
        val target = 120f
        // Le cadre est à ~92 px ; le filet est à 120 px : le rappel doit converger dessus, sans
        // saut (il glisse), même sans geste franc.
        f.step(flowDx = 100f, decisive = true)
        repeat(90) { f.step(attractX = target) }
        assertEquals(target, f.dx, 1.5f)
        assertEquals(0f, f.dy, 0.001f)
    }

    @Test
    fun aimantation_sans_filet_ne_deplace_pas_un_cadre_immobile() {
        val f = FloatingFrame()
        repeat(90) { f.step(attractX = null, attractY = null) }
        assertEquals(0f, f.dx, 0f)
        assertEquals(0f, f.dy, 0f)
    }

    // --- Avenant 3 : reset d'orientation sur changement d'axe gravité --------------------------

    @Test
    fun axe_dominant_suit_la_gravite_projetee() {
        // Portrait tenu droit : gravité vers le bas de l'appareil (+y).
        assertEquals(1, OrientationResetPolicy.axisQuadrant(0f, 9.81f))
        // Paysage (rotation 90°) : gravité vers +x.
        assertEquals(0, OrientationResetPolicy.axisQuadrant(9.81f, 0f))
        // Portrait tête en bas / paysage dans l'autre sens.
        assertEquals(3, OrientationResetPolicy.axisQuadrant(0f, -9.81f))
        assertEquals(2, OrientationResetPolicy.axisQuadrant(-9.81f, 0f))
        // Téléphone à plat : aucune gravité dans le plan ⇒ axe inconnu (aucun reset).
        assertNull(OrientationResetPolicy.axisQuadrant(0.3f, -0.4f))
    }

    @Test
    fun changement_portrait_paysage_declenche_un_seul_reset() {
        val r = OrientationAxisReset()
        // Première mesure : installe la référence, ne recentre pas.
        assertFalse(r.update(0f, 9.81f, 1_000L))
        assertFalse(r.update(0f, 9.81f, 1_016L))
        // Passage en paysage (axe +x) : un reset.
        assertTrue(r.update(9.81f, 0f, 2_000L))
        // L'axe ne change plus : aucun reset supplémentaire.
        assertFalse(r.update(9.81f, 0.1f, 2_016L))
        assertFalse(r.update(9.81f, -0.1f, 2_032L))
    }

    @Test
    fun fremissement_autour_de_la_limite_ne_recentre_pas_en_boucle() {
        val r = OrientationAxisReset()
        assertFalse(r.update(0f, 9.81f, 1_000L))
        // 40° d'écart : sous le seuil de 45°, l'axe dominant n'a pas changé.
        val gx40 = 9.81f * kotlin.math.sin(Math.toRadians(40.0)).toFloat()
        val gy40 = 9.81f * kotlin.math.cos(Math.toRadians(40.0)).toFloat()
        assertFalse(r.update(gx40, gy40, 1_100L))
        // Bascule franche : un reset…
        assertTrue(r.update(9.81f, 0f, 1_200L))
        // …puis retour immédiat (< 600 ms) : le garde-fou anti-rafale le supprime.
        assertFalse(r.update(0f, 9.81f, 1_300L))
        // Passé le délai, une nouvelle bascule redevient légitime.
        assertTrue(r.update(9.81f, 0f, 2_000L))
    }

    @Test
    fun telephone_a_plat_remet_la_reference_sans_recentrer() {
        val r = OrientationAxisReset()
        assertFalse(r.update(0f, 9.81f, 1_000L))
        // À plat : axe inconnu, pas de reset…
        assertFalse(r.update(0f, 0.5f, 1_100L))
        // …et la mesure suivante réinstalle la référence sans recentrer une seconde fois.
        assertFalse(r.update(9.81f, 0f, 1_200L))
        assertTrue(r.update(0f, 9.81f, 2_000L))
    }
}
