package com.ric.scantoutv5

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 5 — gestes de l'overlay.
 *
 * Deux garanties verrouillées ici :
 *  (a) le long press ne se déclenche que sur le quad affiché, avec une cible tactile d'au moins
 *      44 dp (dans le quad ou à 22 dp d'un bord) — un doigt loin du cadre ne gèle rien ;
 *  (b) l'indicateur « droit » ne clignote pas et n'annonce JAMAIS « DROIT » sur un angle qui
 *      oscille au-dessus du seuil (pas de faux positif de niveau).
 */
class OverlayGestureTest {

    private fun square(x0: Float = 100f, y0: Float = 100f, x1: Float = 300f, y1: Float = 300f): List<Pt> =
        listOf(Pt(x0, y0), Pt(x1, y0), Pt(x1, y1), Pt(x0, y1))

    // --- Hit-test du long press ---------------------------------------------------------------

    @Test
    fun `interieur du quad - touche`() {
        assertTrue(OverlayGesture.hitsQuad(square(), 200f, 200f, 1f))
    }

    @Test
    fun `loin du quad - ne touche pas`() {
        assertFalse(OverlayGesture.hitsQuad(square(), 20f, 20f, 1f))
        assertFalse(OverlayGesture.hitsQuad(square(), 600f, 600f, 1f))
    }

    @Test
    fun `bord du quad - bande de 22 dp a densite 1`() {
        // 15 px au-delà du bord haut : dans la bande de 22 px ⇒ cible tactile atteignable.
        assertTrue(OverlayGesture.hitsQuad(square(), 200f, 85f, 1f))
        // 35 px au-delà : hors bande (et loin des coins) ⇒ aucun gel.
        assertFalse(OverlayGesture.hitsQuad(square(), 200f, 65f, 1f))
    }

    @Test
    fun `densite 2 - la bande suit la densite`() {
        // 40 px au-delà du bord : 20 dp à densité 2 ⇒ dans les 22 dp garantis.
        assertTrue(OverlayGesture.hitsQuad(square(), 200f, 340f, 2f))
        // 80 px au-delà : 40 dp ⇒ hors bande.
        assertFalse(OverlayGesture.hitsQuad(square(), 200f, 380f, 2f))
    }

    @Test
    fun `quad invalide - jamais de hit`() {
        assertFalse(OverlayGesture.hitsQuad(listOf(Pt(0f, 0f), Pt(10f, 0f), Pt(10f, 10f)), 5f, 5f, 1f))
        assertFalse(OverlayGesture.hitsQuad(emptyList(), 5f, 5f, 1f))
    }

    @Test
    fun `cible tactile annoncee - 44 dp`() {
        assertTrue(OverlayGesture.MIN_TOUCH_DP >= 44f)
        assertTrue(OverlayGesture.LONG_PRESS_MS in 350L..600L)
    }

    // --- Indicateur « droit » -----------------------------------------------------------------

    @Test
    fun `droit - exige un maintien de 200 ms`() {
        val r = RightIndicator()
        assertFalse(r.update(0.4f, 0L))
        assertFalse(r.update(0.4f, 199L))
        assertTrue(r.update(0.4f, 200L))
    }

    @Test
    fun `hysteresis - 1 degre entree, 2 degres sortie`() {
        val r = RightIndicator()
        r.update(0.2f, 0L)
        assertTrue(r.update(0.2f, 200L))
        // 1,5° : entre entrée et sortie ⇒ on CONSERVE l'état (pas de clignotement).
        assertTrue(r.update(1.5f, 400L))
        assertTrue(r.update(1.9f, 600L))
        // 2,5° : sortie.
        assertFalse(r.update(2.5f, 800L))
        assertFalse(r.update(2.5f, 1000L))
    }

    @Test
    fun `pas de faux positif - oscillation autour du seuil`() {
        val r = RightIndicator()
        var t = 0L
        repeat(50) {
            assertFalse(r.update(1.1f, t))
            assertFalse(r.update(1.9f, t + 25L))
            t += 50L
        }
    }

    @Test
    fun `angle inconnu - reset`() {
        val r = RightIndicator()
        r.update(0.1f, 0L)
        assertTrue(r.update(0.1f, 200L))
        assertFalse(r.update(Float.NaN, 400L))
        assertFalse(r.isRight)
        // Reprise : le maintien repart de zéro.
        assertFalse(r.update(0.1f, 500L))
        assertTrue(r.update(0.1f, 700L))
    }
}
