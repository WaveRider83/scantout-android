package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * P7 — événements de TRANSITION de cible consommés par l'haptique (tic court) :
 * perte de verrou, re-verrouillage, bascule de quad. Rien en régime permanent, et aucune
 * acquisition initiale (démarrer sur un cadre n'est pas une transition).
 */
class OverlayTrackerEventTest {

    private fun quad(dx: Float = 0f, dy: Float = 0f): FloatArray = floatArrayOf(
        100f + dx, 100f + dy,
        100f + dx, 300f + dy,
        300f + dx, 300f + dy,
        300f + dx, 100f + dy
    )

    private fun OverlayTracker.drain(): List<OverlayTracker.Event> {
        val out = ArrayList<OverlayTracker.Event>()
        while (true) {
            val e = takeEvent()
            if (e == OverlayTracker.Event.NONE) return out
            out.add(e)
        }
    }

    @Test
    fun `aucun evenement en regime permanent`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        repeat(30) {
            t.onFrame(quad(), now)
            t.sample(now)
            assertEquals(OverlayTracker.Event.NONE, t.takeEvent())
            now += 33_000_000L
        }
    }

    @Test
    fun `perte de verrou puis re-verrouillage = un evenement chacun`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        repeat(5) { t.onFrame(quad(), now); now += 33_000_000L }
        assertEquals(emptyList<OverlayTracker.Event>(), t.drain())
        // Plus de mesure (signal de péremption) : un seul événement, même si le signal se répète.
        t.onFrame(null, now)
        t.onFrame(null, now + 16_000_000L)
        t.onFrame(null, now + 32_000_000L)
        assertEquals(listOf(OverlayTracker.Event.TARGET_LOST), t.drain())
        // La mesure revient : re-verrouillage.
        t.onFrame(quad(), now + 50_000_000L)
        assertEquals(listOf(OverlayTracker.Event.TARGET_REGAINED), t.drain())
        // Puis régime normal : plus rien.
        t.onFrame(quad(), now + 83_000_000L)
        assertEquals(emptyList<OverlayTracker.Event>(), t.drain())
    }

    @Test
    fun `acquisition initiale = aucun evenement`() {
        val t = OverlayTracker()
        t.onFrame(quad(), 1_000_000_000L)
        assertEquals(OverlayTracker.Event.NONE, t.takeEvent())
        t.sample(1_000_016_000L)
        assertEquals(OverlayTracker.Event.NONE, t.takeEvent())
    }

    @Test
    fun `un cadre qui reapparait apres l effacement 3 s est un re-verrouillage`() {
        val t = OverlayTracker()
        val t0 = 1_000_000_000L
        t.onFrame(quad(), t0)
        t.sample(t0 + 16_000_000L)
        t.drain()
        // Perte : le tic tombe, puis l'overlay est EFFACÉ après 3 s (RESET).
        t.onFrame(null, t0 + 33_000_000L)
        assertEquals(listOf(OverlayTracker.Event.TARGET_LOST), t.drain())
        assertEquals(null, t.sample(t0 + 4_000_000_000L))
        assertEquals(OverlayTracker.Event.NONE, t.takeEvent())
        // Le cadre revient : re-verrouillage (et non « acquisition initiale »).
        t.onFrame(quad(), t0 + 4_100_000_000L)
        assertEquals(listOf(OverlayTracker.Event.TARGET_REGAINED), t.drain())
    }

    @Test
    fun `bascule de quad = un evenement, pas un par coin`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        repeat(8) { t.onFrame(quad(), now); now += 33_000_000L }
        assertEquals(emptyList<OverlayTracker.Event>(), t.drain())
        // Document remplacé : les 4 coins sautent de 200 px. Le saut est vu sur la cible LISSÉE
        // (EMA), donc pas forcément à la première frame — on en injecte quatre, une seule bascule.
        var events = emptyList<OverlayTracker.Event>()
        repeat(4) {
            t.onFrame(quad(200f, 0f), now)
            t.sample(now)
            now += 33_000_000L
            events = events + t.drain()
        }
        assertEquals(listOf(OverlayTracker.Event.TARGET_SWITCHED), events)
        // Les frames suivantes, sur la nouvelle cible, ne re-déclenchent rien.
        repeat(3) {
            t.onFrame(quad(200f, 0f), now)
            now += 33_000_000L
        }
        assertEquals(emptyList<OverlayTracker.Event>(), t.drain())
    }

    @Test
    fun `un seul coin qui saute ne fait pas une bascule`() {
        val t = OverlayTracker()
        var now = 1_000_000_000L
        repeat(8) { t.onFrame(quad(), now); now += 33_000_000L }
        t.drain()
        val skewed = quad()
        skewed[0] += 200f; skewed[1] += 200f   // coin 0 aberrant, les trois autres stables
        t.onFrame(skewed, now)
        assertEquals(emptyList<OverlayTracker.Event>(), t.drain())
    }
}
