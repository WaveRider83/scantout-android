package com.ric.scantoutv5

import org.junit.Assert.*
import org.junit.Test

/**
 * Références de tap : elles servent UNIQUEMENT jusqu'à l'accroche de l'objet, puis sont vidées.
 * Aucune mémoire dans le temps.
 */
class TapMemoryTest {
    private val w = 1280
    private val h = 720

    /** Rectangle de l×hh à la position (ox, oy) : même forme, position différente. */
    private fun rect(ox: Float, oy: Float, l: Float = 400f, hh: Float = 300f) = listOf(
        Pt(ox, oy), Pt(ox + l, oy), Pt(ox + l, oy + hh), Pt(ox, oy + hh)
    )

    @Test
    fun `trois taps sur la meme forme la rendent prioritaire`() {
        TapMemory.clear()
        assertEquals(1, TapMemory.record(rect(100f, 100f), w, h))
        assertEquals(2, TapMemory.record(rect(100f, 100f), w, h))
        assertEquals(3, TapMemory.record(rect(100f, 100f), w, h))
        assertEquals(3, TapMemory.taps(rect(100f, 100f), w, h))
        assertEquals(1f, TapMemory.bonus(rect(100f, 100f), w, h), 0.0001f)
    }

    @Test
    fun `un tap sur une autre forme ne confirme pas la premiere`() {
        TapMemory.clear()
        TapMemory.record(rect(100f, 100f, 400f, 300f), w, h)
        // Même position, mais deux fois plus allongé : autre objet.
        assertEquals(1, TapMemory.record(rect(100f, 100f, 600f, 150f), w, h))
        assertEquals(1, TapMemory.taps(rect(100f, 100f, 400f, 300f), w, h))
        assertEquals(2, TapMemory.size())
    }

    @Test
    fun `la meme forme deplacee dans l'image reste reconnue`() {
        TapMemory.clear()
        repeat(3) { TapMemory.record(rect(100f, 100f), w, h) }
        // Même objet vu ailleurs dans le champ : la signature ne dépend pas de la position.
        assertEquals(3, TapMemory.taps(rect(700f, 300f), w, h))
        assertEquals(1f, TapMemory.bonus(rect(700f, 300f), w, h), 0.0001f)
    }

    @Test
    fun `le bonus croit avec le nombre de taps`() {
        TapMemory.clear()
        TapMemory.record(rect(100f, 100f), w, h)
        val b1 = TapMemory.bonus(rect(100f, 100f), w, h)
        TapMemory.record(rect(100f, 100f), w, h)
        val b2 = TapMemory.bonus(rect(100f, 100f), w, h)
        assertEquals(0.35f, b1, 0.0001f)
        assertEquals(0.6f, b2, 0.0001f)
    }

    @Test
    fun `une forme jamais montree n'a aucun bonus`() {
        TapMemory.clear()
        TapMemory.record(rect(100f, 100f), w, h)
        assertEquals(0f, TapMemory.bonus(rect(100f, 100f, 200f, 60f), w, h), 0.0001f)
    }

    @Test
    fun `l'accroche vide toutes les references`() {
        TapMemory.clear()
        TapMemory.addPoint(Pt(10f, 20f))
        TapMemory.addPoint(Pt(12f, 22f))
        TapMemory.record(rect(100f, 100f), w, h)
        assertTrue(TapMemory.size() > 0)
        assertEquals(2, TapMemory.pointCount())
        // Accroche obtenue : le tap suivant repart de zéro.
        TapMemory.clear()
        assertEquals(0, TapMemory.size())
        assertEquals(0, TapMemory.pointCount())
        assertNull(TapMemory.centre())
        assertEquals(0f, TapMemory.bonus(rect(100f, 100f), w, h), 0.0001f)
    }

    @Test
    fun `le barycentre des taps recentre la recherche`() {
        TapMemory.clear()
        TapMemory.addPoint(Pt(100f, 200f))
        TapMemory.addPoint(Pt(300f, 400f))
        val c = TapMemory.centre()!!
        assertEquals(200f, c.x, 0.01f)
        assertEquals(300f, c.y, 0.01f)
    }

    @Test
    fun `les points de tap sont bornes`() {
        TapMemory.clear()
        repeat(20) { TapMemory.addPoint(Pt(it.toFloat(), it.toFloat())) }
        assertEquals(8, TapMemory.pointCount())
    }
}
