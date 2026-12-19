package com.ric.scantoutv5

import org.junit.Assert.*
import org.junit.Test

/**
 * Garde anti-saut : une mesure qui désigne un objet lointain ne doit pas être crue du premier coup.
 * Sans elle, un contour parasite en bord de champ faisait partir le cadre à l'autre bout de l'écran.
 */
class OverlayTrackerJumpTest {
    private fun quad(v: Float): FloatArray = floatArrayOf(v, v, v + 100, v, v + 100, v + 100, v, v + 100)

    @Test
    fun `un contour parasite isole ne deplace pas le cadre`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(40) { now += 16_666_667L; t.sample(now) }
        // Un seul contour très loin : rien ne doit bouger.
        t.onFrame(quad(700f), now)
        now += 16_666_667L
        val out = t.sample(now)!!
        assertEquals("coin 0 x", 100f, out.x[0], 1f)
        assertEquals("coin 0 y", 100f, out.x[1], 1f)
    }

    @Test
    fun `un objet reellement different finit par etre accepte`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now)
        repeat(40) { now += 16_666_667L; t.sample(now) }
        // Le contour lointain se répète : c'est un vrai changement de sujet.
        repeat(6) {
            now += 16_666_667L
            t.onFrame(quad(700f), now)
            t.sample(now)
        }
        repeat(10) { now += 16_666_667L; t.sample(now) }
        val out = t.sample(now)!!
        assertEquals("coin 0 x", 700f, out.x[0], 3f)
        assertEquals("coin 0 y", 700f, out.x[1], 3f)
    }
}
