package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EcoIdleTest {

    @Test
    fun `veille seulement apres le seuil`() {
        val t0 = 1_000_000L
        assertFalse(EcoIdle.shouldSleep(t0 + 59_000L, t0, 60))
        assertTrue(EcoIdle.shouldSleep(t0 + 60_000L, t0, 60))
        assertTrue(EcoIdle.shouldSleep(t0 + 120_000L, t0, 60))
    }

    @Test
    fun `seuil borne`() {
        assertEquals(EcoIdle.MIN_TIMEOUT_S, EcoIdle.clampTimeout(0))
        assertEquals(EcoIdle.MIN_TIMEOUT_S, EcoIdle.clampTimeout(-5))
        assertEquals(EcoIdle.MAX_TIMEOUT_S, EcoIdle.clampTimeout(999_999))
        // un seuil aberrant ne doit pas endormir instantanément ni jamais
        assertFalse(EcoIdle.shouldSleep(1_000L, 999_000L, -10))
    }

    @Test
    fun `premiers préréglages`() {
        assertEquals(EcoIdle.DEFAULT_TIMEOUT_S, EcoIdle.PRESETS[1])
        assertEquals(30, EcoIdle.PRESETS.first())
        assertEquals(300, EcoIdle.PRESETS.last())
    }

    @Test
    fun `cyclicite des préréglages`() {
        assertEquals(60, EcoIdle.nextPreset(30))
        assertEquals(120, EcoIdle.nextPreset(60))
        assertEquals(300, EcoIdle.nextPreset(120))
        assertEquals(30, EcoIdle.nextPreset(300))
        // hors préréglages : glisse vers le suivant, puis boucle
        assertEquals(60, EcoIdle.nextPreset(45))
        assertEquals(30, EcoIdle.nextPreset(600))
    }

    @Test
    fun `mouvement capteur`() {
        assertFalse(EcoIdle.isMotion(0f, 0f))
        assertFalse(EcoIdle.isMotion(0.34f, 0.24f))
        assertTrue(EcoIdle.isMotion(0.35f, 0f))
        assertTrue(EcoIdle.isMotion(0f, 0.25f))
        // sans gyroscope, seule l'accélération compte
        assertFalse(EcoIdle.isMotion(0.1f, null))
        assertTrue(EcoIdle.isMotion(1.0f, null))
    }

    @Test
    fun `libelles`() {
        assertEquals("30 s", EcoIdle.label(30))
        assertEquals("1 min", EcoIdle.label(60))
        assertEquals("2 min", EcoIdle.label(120))
        assertEquals("5 min", EcoIdle.label(300))
        assertEquals("45 s", EcoIdle.label(45))
        assertEquals("10 min", EcoIdle.label(600))
        assertEquals("Aucune activité pendant 1 min", EcoIdle.sleepHint(60))
    }
}
