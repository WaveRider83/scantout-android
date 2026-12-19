package com.ric.scantoutv5

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cadence de la vérification de mise à jour : une fois par 24 h au plus. */
class UpdateThrottleTest {

    private val h = 60L * 60L * 1000L

    @Test
    fun `premier lancement interroge`() {
        assertTrue(UpdateThrottle.shouldCheck(now = 1_000_000L, lastCheckAt = 0L))
    }

    @Test
    fun `une heure apres ne reinterroge pas`() {
        assertFalse(UpdateThrottle.shouldCheck(now = 25_000_000L, lastCheckAt = 25_000_000L - h))
    }

    @Test
    fun `vingt trois heures apres ne reinterroge pas`() {
        assertFalse(UpdateThrottle.shouldCheck(now = 100_000_000L, lastCheckAt = 100_000_000L - 23 * h))
    }

    @Test
    fun `vingt quatre heures apres reinterroge`() {
        assertTrue(UpdateThrottle.shouldCheck(now = 100_000_000L, lastCheckAt = 100_000_000L - 24 * h))
    }

    @Test
    fun `une horloge revenue en arriere ne gele pas la verification`() {
        // Mise a l'heure ou changement de fuseau : le dernier releve est « dans le futur ».
        assertTrue(UpdateThrottle.shouldCheck(now = 5_000L, lastCheckAt = 900_000_000L))
    }

    @Test
    fun `une fenetre nulle ou negative n'interdit rien`() {
        assertTrue(UpdateThrottle.shouldCheck(now = 10L, lastCheckAt = 10L, windowMs = 0L))
        assertTrue(UpdateThrottle.shouldCheck(now = 10L, lastCheckAt = 10L, windowMs = -5L))
    }
}
