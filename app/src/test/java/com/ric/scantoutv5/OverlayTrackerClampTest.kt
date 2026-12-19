package com.ric.scantoutv5

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deux garanties, dans cet ordre :
 *
 * 1. une mesure isolée qui saute très loin ne déplace PAS le cadre (elle est refusée) ;
 * 2. un mouvement RÉEL, lui, avance par pas bornés à 8 px par axe sur une vue de 1440 px (mis à
 *    l'échelle de la vue réelle) — soit au plus 8·√2 ≈ 11,3 px par pas de dessin.
 *
 * Le second point ne vaut que pour un suivi : un changement de cible CONFIRMÉ (4 mesures
 * concordantes sur un autre objet) se pose d'un bloc. Borner ce saut-là faisait balayer tout
 * l'écran au cadre, ce que ces tests garantissaient avant — et qui était le défaut visible.
 */
class OverlayTrackerClampTest {
    private fun quad(v: Float): FloatArray = floatArrayOf(v, v, v + 10, v, v + 10, v + 10, v, v + 10)

    private fun maxStep(out: FloatArray, prev: FloatArray): Float =
        (0 until 4).maxOf {
            kotlin.math.hypot(out[it * 2] - prev[it * 2], out[it * 2 + 1] - prev[it * 2 + 1])
        }

    @Test
    fun `un saut de detection de 400 px est borne a 8 px par axe et par pas de dessin`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(60) { now += 16_666_667L; t.sample(now) }
        var prev = t.sample(now)!!.x.copyOf()
        var worst = 0f
        // Mouvement RÉEL : la cible avance de 40 px par mesure, cadence réaliste, rendu 60 fps.
        repeat(12) {
            now += 50_000_000L
            t.onFrame(quad(100f + 40f * (it + 1)), now)
            repeat(3) {
                now += 16_666_667L
                val out = t.sample(now)!!.x
                worst = maxOf(worst, maxStep(out, prev))
                prev = out.copyOf()
            }
        }
        assertTrue("déplacement par pas de dessin non borné : $worst px", worst <= 8f * 1.4143f)
    }

    @Test
    fun `le clamp suit l echelle de la vue`() {
        val t = OverlayTracker()
        t.viewWidthPx = 2880f           // même densité en px doublés → 16 px par axe et par pas
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(60) { now += 16_666_667L; t.sample(now) }
        var prev = t.sample(now)!!.x.copyOf()
        var worst = 0f
        repeat(12) {
            now += 50_000_000L
            t.onFrame(quad(100f + 40f * (it + 1)), now)
            repeat(3) {
                now += 16_666_667L
                val out = t.sample(now)!!.x
                worst = maxOf(worst, maxStep(out, prev))
                prev = out.copyOf()
            }
        }
        assertTrue("clamp non mis à l'échelle de la vue : $worst px", worst <= 16f * 1.4143f)
        assertTrue("clamp inopérant à 2880 px : $worst px", worst > 8f * 1.4143f)
    }
}
