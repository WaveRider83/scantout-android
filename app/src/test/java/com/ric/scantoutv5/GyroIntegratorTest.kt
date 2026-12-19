package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Intégrateur gyro pur (P1.1) — la partie testable en JVM de `ImuSource`. Vérifie les trois
 * propriétés dont dépend l'overlay : intégration sur `event.timestamp`, **biais statique soustrait**
 * avant intégration, et **aucune extrapolation** (trou de données / fenêtre hors échantillons).
 */
class GyroIntegratorTest {

    private val hz = 50L                       // SENSOR_DELAY_GAME
    private val dtNs = 1_000_000_000L / hz      // 20 ms

    private fun feed(g: GyroIntegrator, t0: Long, n: Int, wx: Float, wy: Float = 0f, wz: Float = 0f): Long {
        var t = t0
        for (i in 0 until n) {
            g.addSample(t, wx, wy, wz)
            t += dtNs
        }
        return t - dtNs
    }

    @Test
    fun `integre une vitesse constante sur le timestamp`() {
        val g = GyroIntegrator()
        val t0 = 1_000_000_000L
        // 0,5 rad/s pendant 500 ms (25 intervalles de 20 ms) ⇒ 0,25 rad. Vitesse au-dessus du seuil
        // quasi-statique : le biais ne doit PAS manger l'intégration.
        val tEnd = feed(g, t0, 26, 0.5f)
        val rv = g.rotationBetween(t0, tEnd)
        assertNotNull(rv)
        assertEquals("rotation autour de x", 0.25f, rv!![0], 2e-3f)
        assertEquals(0f, rv[1], 1e-6f)
        assertEquals(0f, rv[2], 1e-6f)
    }

    @Test
    fun `le biais quasi-statique est soustrait avant integration`() {
        val g = GyroIntegrator()
        var t = 1_000_000_000L
        // 2 s immobile avec un biais de 0,05 rad/s : le biais s'apprend (EWMA) et n'est PAS intégré
        // au-delà du premier apprentissage.
        t = feed(g, t, 100, 0.05f) + dtNs
        val afterBias = g.rotationBetween(500_000_000L + 1_000_000_000L, t)
        assertTrue("biais exposé", g.biasMag > 0.02f)
        // Sur la seconde moitié (biais déjà appris), la dérive doit être bien plus faible que
        // 1 s × 0,05 rad/s = 0,05 rad.
        val late = g.rotationBetween(t - 1_000_000_000L, t)
        assertNotNull(late)
        assertTrue("dérive résiduelle trop forte : ${late!![0]}", kotlin.math.abs(late[0]) < 0.02f)
        assertNotNull(afterBias)
    }

    @Test
    fun `un trou de donnees n est pas extrapole`() {
        val g = GyroIntegrator()
        val t0 = 1_000_000_000L
        var t = feed(g, t0, 10, 0.5f)
        // Trou de 500 ms (> MAX_GAP_S) : on reprend 500 ms plus tard au même régime.
        t += 500_000_000L
        val tEnd = feed(g, t, 10, 0.5f)
        val rv = g.rotationBetween(t0, tEnd)!!
        // 18 intervalles intégrés × 20 ms × 0,5 rad/s = 0,18 rad (le premier échantillon n'a pas de
        // dt, et le premier échantillon après le trou est ignoré : le trou n'ajoute rien).
        assertEquals(0.18f, rv[0], 5e-3f)
    }

    @Test
    fun `aucune donnee avant le plus ancien echantillon`() {
        val g = GyroIntegrator()
        val t0 = 1_000_000_000L
        val tEnd = feed(g, t0, 10, 0.1f)
        assertNull("fenêtre antérieure au démarrage", g.rotationBetween(t0 - 100_000_000L, tEnd))
    }

    @Test
    fun `la fenetre est ramenee au dernier echantillon connu`() {
        val g = GyroIntegrator()
        val t0 = 1_000_000_000L
        val tEnd = feed(g, t0, 10, 0.1f)
        // Demande au-delà du dernier échantillon : pas d'extrapolation, on renvoie le mesuré.
        val rv = g.rotationBetween(t0, tEnd + 1_000_000_000L)
        val exact = g.rotationBetween(t0, tEnd)
        assertNotNull(rv)
        assertEquals(exact!![0], rv!![0], 1e-6f)
    }

    @Test
    fun `clear remet l integrateur a zero`() {
        val g = GyroIntegrator()
        feed(g, 1_000_000_000L, 10, 0.1f)
        g.clear()
        assertNull(g.rotationBetween(1_000_000_000L, 1_100_000_000L))
        assertEquals(0L, g.newestNs())
    }
}
