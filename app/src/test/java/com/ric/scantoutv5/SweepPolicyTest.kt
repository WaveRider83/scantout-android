package com.ric.scantoutv5

import org.junit.Assert.*
import org.junit.Test

/**
 * Politique de balayage : cadence des passes Canny et suspension sur rotation rapide.
 *
 * Ces tests verrouillent les propriétés qui décident du coût par frame et de la reprise de la
 * détection — sans elles, un « petit réglage » peut éteindre la passe qui trouve les tickets fins
 * ou laisser le balayage coupé après un mouvement.
 */
class SweepPolicyTest {

    @Test
    fun `la passe 1 tourne a chaque frame`() {
        for (f in 0L..15L) assertTrue("frame $f", SweepPolicy.passEnabled(0, f))
    }

    @Test
    fun `la passe 2 tourne une frame sur deux`() {
        val ran = (0L..15L).filter { SweepPolicy.passEnabled(1, it) }
        assertEquals(listOf(0L, 2L, 4L, 6L, 8L, 10L, 12L, 14L), ran)
    }

    @Test
    fun `la passe 3 tourne une frame sur quatre`() {
        val ran = (0L..15L).filter { SweepPolicy.passEnabled(2, it) }
        assertEquals(listOf(0L, 4L, 8L, 12L), ran)
    }

    /** Sur 40 frames, passes 2 et 3 doivent être sautées 20 et 30 fois (gain de 50 passes). */
    @Test
    fun `comptage des passes sautees sur 40 frames`() {
        var skipped = 0
        for (f in 0L until 40L) for (p in 0..2) if (!SweepPolicy.passEnabled(p, f)) skipped++
        assertEquals(20 + 30, skipped)
    }

    /** Les 3 passes finissent par tourner ensemble (frame multiple de 4) : aucun palier perdu. */
    @Test
    fun `toutes les passes tournent au moins une fois sur quatre frames`() {
        for (p in 0..2) {
            assertTrue("passe $p jamais lancée", (0L..3L).any { SweepPolicy.passEnabled(p, it) })
        }
    }

    @Test
    fun `pas de suspension sous le seuil de vitesse angulaire`() {
        val t0 = 1_000_000_000L
        val since = SweepPolicy.trackFast(0L, 1.0f, t0)      // sous 1,5 rad/s
        assertEquals(0L, since)
        assertFalse(SweepPolicy.suspended(since, t0 + 5_000_000_000L))
    }

    @Test
    fun `rotation rapide mais courte ne suspend pas le balayage`() {
        val t0 = 1_000_000_000L
        val since = SweepPolicy.trackFast(0L, 2.0f, t0)
        assertEquals(t0, since)
        // 299 ms de rotation rapide : sous la garde de 300 ms
        assertFalse(SweepPolicy.suspended(since, t0 + 299_000_000L))
        // 300 ms : suspension
        assertTrue(SweepPolicy.suspended(since, t0 + 300_000_000L))
    }

    @Test
    fun `le debut de rotation est pose une seule fois et la reprise est immediate`() {
        val t0 = 1_000_000_000L
        var since = SweepPolicy.trackFast(0L, 2.0f, t0)
        since = SweepPolicy.trackFast(since, 3.0f, t0 + 100_000_000L)
        assertEquals("l'horodatage ne doit pas glisser", t0, since)
        // retour au calme : suspension levée dès l'échantillon suivant
        since = SweepPolicy.trackFast(since, 0.2f, t0 + 400_000_000L)
        assertEquals(0L, since)
        assertFalse(SweepPolicy.suspended(since, t0 + 401_000_000L))
    }
}
