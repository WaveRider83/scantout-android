package com.ric.scantoutv5

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le niveau ne se juge pas à l'œil : on lui donne des orientations physiques connues et on
 * exige l'angle, le côté de la bulle et la lecture verticale attendus.
 */
class HorizonLevelTest {

    private val g = 9.81f

    @Test
    fun portrait_droit_horizon_a_zero() {
        val m = HorizonLevel.mesure(0f, g, 0f, rotation = 0)
        assertEquals(0f, m.angleDeg, 0.01f)
        assertEquals(0f, m.verticalDeg, 0.5f)
        assertFalse(m.aPlat)
    }

    @Test
    fun inclinaison_vers_la_droite_fait_monter_l_horizon() {
        // Le côté droit descend de 10° : le vecteur « droite » de l'appareil plonge, donc la
        // gravité (dirigée vers le haut du monde) appuie vers la gauche : gx < 0. L'horizon, lui,
        // monte vers la droite : l'angle est négatif.
        val a = Math.toRadians(10.0)
        val m = HorizonLevel.mesure((-g * sin(a)).toFloat(), (g * cos(a)).toFloat(), 0f, 0)
        assertEquals(-10f, m.angleDeg, 0.2f)
        assertEquals(10f, m.verticalDeg, 0.5f)
    }

    @Test
    fun inclinaison_opposee_inverse_le_signe() {
        val a = Math.toRadians(10.0)
        val m = HorizonLevel.mesure((g * sin(a)).toFloat(), (g * cos(a)).toFloat(), 0f, 0)
        assertEquals(10f, m.angleDeg, 0.2f)
    }

    @Test
    fun paysage_et_retourne_restent_a_zero_quand_l_ecran_est_droit() {
        // rotation 1 : le haut de l'écran regarde le +X de l'appareil ; 3 : le -X ; 2 : le -Y.
        assertEquals(0f, HorizonLevel.mesure(g, 0f, 0f, 1).angleDeg, 0.01f)
        assertEquals(0f, HorizonLevel.mesure(-g, 0f, 0f, 3).angleDeg, 0.01f)
        assertEquals(0f, HorizonLevel.mesure(0f, -g, 0f, 2).angleDeg, 0.01f)
    }

    @Test
    fun paysage_incline_dans_le_bon_sens() {
        // rotation 1 : la droite de l'écran est le -Y de l'appareil, le haut le +X.
        // Écran incliné de 10° avec sa droite qui descend ⇒ gravité décalée vers +Y.
        val a = Math.toRadians(10.0)
        val m = HorizonLevel.mesure((g * cos(a)).toFloat(), (g * sin(a)).toFloat(), 0f, 1)
        assertEquals(-10f, m.angleDeg, 0.2f)
    }

    @Test
    fun pose_a_plat_pas_d_horizon_mais_la_bulle() {
        val m = HorizonLevel.mesure(0f, 0f, g, 0)
        assertTrue(m.aPlat)
        assertTrue(m.angleDeg.isNaN())
        assertEquals(0f, m.ecartDeg, 0.01f)
        assertEquals(0f, m.bulleX, 0.01f)
        assertEquals(0f, m.bulleY, 0.01f)
    }

    @Test
    fun a_plat_le_bord_droit_leve_pousse_la_bulle_a_gauche() {
        // Bord droit (X+) soulevé : la gravité appuie vers la gauche, le côté bas est à gauche.
        val a = Math.toRadians(3.0)
        val m = HorizonLevel.mesure((-g * sin(a)).toFloat(), 0f, (g * cos(a)).toFloat(), 0)
        assertTrue(m.aPlat)
        assertTrue("bulle à gauche", m.bulleX < -0.03f)
        assertEquals(3f, m.ecartDeg, 0.2f)
    }

    @Test
    fun a_plat_le_bord_haut_leve_pousse_la_bulle_en_bas() {
        // Bord haut (Y+) soulevé : le côté bas est le bas de l'écran, soit y positif en pixels.
        val a = Math.toRadians(3.0)
        val m = HorizonLevel.mesure(0f, (g * sin(a)).toFloat(), (g * cos(a)).toFloat(), 0)
        assertTrue(m.aPlat)
        assertTrue("bulle vers le bas", m.bulleY > 0.03f)
    }

    @Test
    fun visee_de_document_a_10_degres_reste_en_mode_ligne() {
        // On tient le téléphone presque à la verticale pour viser une feuille : l'horizon doit
        // rester affiché et non céder la place à la bulle.
        val a = Math.toRadians(10.0)
        val m = HorizonLevel.mesure((-g * sin(a)).toFloat(), (g * cos(a)).toFloat(), 0f, 0)
        assertFalse(m.aPlat)
        assertEquals(-10f, m.angleDeg, 0.3f)
    }

    @Test
    fun gravite_nulle_ne_produit_ni_angle_ni_bulle_fantome() {
        val m = HorizonLevel.mesure(0f, 0f, 0f, 0)
        assertTrue(m.angleDeg.isNaN())
        assertTrue(m.ecartDeg.isNaN())
        assertFalse(m.aPlat)
    }
}
