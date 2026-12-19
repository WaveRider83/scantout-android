package com.ric.scantoutv5

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests JVM purs de la confiance de forme PAR COIN (P3) sur un contour synthétique.
 */
class CornerSupportTest {

    private val quad = listOf(Pt(0f, 0f), Pt(200f, 0f), Pt(200f, 300f), Pt(0f, 300f))

    /** Contour échantillonné tous les [step] px sur le périmètre du rectangle 200×300. */
    private fun rect(step: Float = 2f): List<Pt> {
        val out = ArrayList<Pt>()
        var x = 0f
        while (x <= 200f) { out.add(Pt(x, 0f)); out.add(Pt(x, 300f)); x += step }
        var y = 0f
        while (y <= 300f) { out.add(Pt(0f, y)); out.add(Pt(200f, y)); y += step }
        return out
    }

    @Test
    fun `contour complet - confiance pleine sur les quatre coins`() {
        val c = DocGeometry.cornerSupport(rect(), quad, 6f)
        for (i in 0 until 4) assertTrue("coin $i = ${c[i]}", c[i] > 0.9f)
    }

    @Test
    fun `arete haute absente - seuls ses deux coins baissent`() {
        // On retire tout le bord haut (y ≈ 0) : l'arête 0 et l'arête 3 sont concernées.
        val c = DocGeometry.cornerSupport(rect().filter { it.y > 1f }, quad, 6f)
        assertTrue("coin 0 = ${c[0]}", c[0] < 0.7f)
        assertTrue("coin 1 = ${c[1]}", c[1] < 0.7f)
        assertTrue("coin 2 = ${c[2]}", c[2] > 0.9f)
        assertTrue("coin 3 = ${c[3]}", c[3] > 0.9f)
    }

    @Test
    fun `quatre sommets isoles ne font pas des aretes`() {
        // Un contour réduit à ses 4 sommets : chaque arête n'est couverte qu'autour de ses deux
        // extrémités (≈ 2 × maxDist / longueur) — la forme n'est pas réellement observée.
        val c = DocGeometry.cornerSupport(quad, quad, 6f)
        for (i in 0 until 4) assertTrue("coin $i = ${c[i]}", c[i] < 0.2f)
    }

    @Test
    fun `contour vide - aucune confiance`() {
        val c = DocGeometry.cornerSupport(emptyList(), quad, 6f)
        for (i in 0 until 4) assertTrue("coin $i = ${c[i]}", c[i] <= 0f)
    }
}
