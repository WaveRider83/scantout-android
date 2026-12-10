package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests JVM purs du prior de forme rigide (P3) et des poids par coin.
 *
 * Le flag est OFF par défaut : les tests historiques de `OverlayTrackerTest` restent donc la
 * garantie « chemin historique inchangé », et `flag off …` ci-dessous prouve que la confiance
 * transmise est alors purement ignorée.
 *
 * **Ce qui est mesuré.** Les tests de jitter portent sur la CIBLE du tracker
 * ([OverlayTracker.targetSnapshot]) et non sur le quad dessiné : depuis P2, la zone morte à
 * hystérésis (10/4 px) immobilise le cadre dessiné sous ~10 px d'écart, si bien que mesurer la
 * sortie affichée sous un bruit de 3 px comparait deux zéros — c'était exactement le défaut de la
 * première version de ces deux tests (`0.0 vs 0.0`). Le ressort et sa zone morte sont couverts par
 * les tests P2 ; ici on mesure ce que P3 apporte, la forme lissée avant ressort.
 *
 * Grandeur mesurée : écart de FORME CANONIQUE (invariante par translation/rotation/zoom, donc
 * insensible au mouvement de la main) entre la cible et le rectangle de référence, en fraction de
 * longueur d'arête, au p95 sur 150 mesures.
 */
class OverlayTrackerRigidTest {

    private val base = floatArrayOf(100f, 100f, 300f, 100f, 300f, 300f, 100f, 300f)
    private val ones = FloatArray(4) { 1f }
    private val refShape = QuadPose.shape(base, QuadPose.pose(base))

    /** Écart de forme canonique au repos : ce que l'œil lit comme « le cadre respire ». */
    private fun shapeDeviation(q: FloatArray, ref: FloatArray): Float {
        val s = QuadPose.shape(q, QuadPose.pose(q))
        val r = QuadPose.shape(ref, QuadPose.pose(ref))
        var m = 0f
        for (i in 0 until 8) {
            val d = kotlin.math.abs(s[i] - r[i])
            if (d > m) m = d
        }
        return m
    }

    private fun p95(v: List<Float>): Float = v.sorted()[((v.size - 1) * 0.95f).toInt()]

    private class Run(val targetP95: Float, val dispP95: Float, val corner3P95: Float)

    /**
     * Tracker nourri de [frames] mesures bruitées (uniforme ±[amp] px par coordonnée, déterministe),
     * une mesure toutes les 3 images.
     */
    private fun feed(
        rigid: Boolean,
        amp: Int,
        boost: Boolean = false,
        conf: FloatArray = ones,
        frames: Int = 150,
        seed0: Long = 11L
    ): Run {
        val t = OverlayTracker()
        t.rigidPrior = rigid
        t.boost = boost
        var now = 1_000_000_000L
        var seed = seed0
        t.onFrame(base, now, conf)
        val devT = ArrayList<Float>()
        val devD = ArrayList<Float>()
        val dev3 = ArrayList<Float>()
        repeat(frames) {
            val q = FloatArray(8) { i ->
                seed = seed * 6364136223846793005L + 1442695040888963407L
                base[i] + ((seed ushr 33) % (2 * amp + 1)).toFloat() - amp
            }
            t.onFrame(q, now, conf)
            var out: OverlayTracker.Out? = null
            repeat(3) { now += 16_666_667L; out = t.sample(now) }
            val tgt = FloatArray(8)
            t.targetSnapshot(tgt)
            devT.add(shapeDeviation(tgt, base))
            devD.add(shapeDeviation(out!!.x, base))
            dev3.add(kotlin.math.abs(QuadPose.shape(tgt, QuadPose.pose(tgt))[6] - refShape[6]))
        }
        return Run(p95(devT), p95(devD), p95(dev3))
    }

    @Test
    fun `flag off - la confiance transmise est ignoree`() {
        val a = OverlayTracker()
        val b = OverlayTracker()
        var now = 1_000_000_000L
        var seed = 7L
        repeat(40) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val d = ((seed ushr 33) % 7).toFloat() - 3f
            val q = floatArrayOf(100f + d, 100f, 210f + d, 100f, 210f + d, 210f, 100f + d, 210f)
            a.onFrame(q, now)
            b.onFrame(q, now, floatArrayOf(0f, 0.2f, 1f, 0f))
            repeat(3) {
                now += 16_666_667L
                val oa = a.sample(now)!!
                val ob = b.sample(now)!!
                for (i in 0 until 8) assertEquals("axe $i", oa.x[i], ob.x[i], 0f)
            }
        }
    }

    /**
     * Cœur de P3 : à bruit égal, la forme apprise « respire » beaucoup moins que l'EMA par axe.
     *
     * Mesuré (bruit ±6 px, 150 mesures) : p95 de l'écart de forme 3,5 % (legacy) → 1,2 % (rigide),
     * soit ÷3. Le régime boost est celui où le frémissement de forme est VISIBLE (le ressort suit
     * la cible sans zone morte) ; au repos, la zone morte masque l'essentiel.
     */
    @Test
    fun `flag on - la forme respire au moins deux fois moins (regime boost)`() {
        val legacy = feed(rigid = false, amp = 6, boost = true)
        val rigid = feed(rigid = true, amp = 6, boost = true)
        assertTrue(
            "p95 forme : legacy=${legacy.targetP95} rigid=${rigid.targetP95}",
            rigid.targetP95 < legacy.targetP95 * 0.5f
        )
        assertTrue(
            "p95 dessiné : legacy=${legacy.dispP95} rigid=${rigid.dispP95}",
            rigid.dispP95 < legacy.dispP95 * 0.5f
        )
    }

    /** Au repos (bruit réaliste ±3 px), le prior ne doit jamais dégrader le cadre, même posé. */
    @Test
    fun `flag on - bruit 3 px au repos - aucune degradation`() {
        val legacy = feed(rigid = false, amp = 3)
        val rigid = feed(rigid = true, amp = 3)
        assertTrue(
            "p95 forme : legacy=${legacy.targetP95} rigid=${rigid.targetP95}",
            rigid.targetP95 < legacy.targetP95 * 0.8f
        )
        assertTrue(
            "p95 dessiné : legacy=${legacy.dispP95} rigid=${rigid.dispP95}",
            rigid.dispP95 <= legacy.dispP95
        )
    }

    /**
     * Poids par coin : même bruit sur les quatre coins, seule la confiance du coin 3 change. Un coin
     * annoncé sans confiance ne doit pas dicter la forme.
     *
     * Mesuré : p95 de l'axe 6 (coin 3, repère canonique) 1,79 % → 1,01 %, soit ÷1,8 — l'ordre du
     * rapport des poids de forme (1,0 contre [OverlayTracker.CONF_MIN_W] = 0,1 au plancher).
     */
    @Test
    fun `flag on - un coin sans confiance ne dicte pas la forme`() {
        val low = feed(rigid = true, amp = 12, conf = floatArrayOf(1f, 1f, 1f, 0f))
        val high = feed(rigid = true, amp = 12, conf = ones)
        assertTrue(
            "coin 3 p95 : sans confiance=${low.corner3P95} avec confiance=${high.corner3P95}",
            low.corner3P95 < high.corner3P95 * 0.7f
        )
    }

    @Test
    fun `flag on - confiance inconnue (zeros) equivalente a null`() {
        val a = OverlayTracker()
        val b = OverlayTracker()
        a.rigidPrior = true
        b.rigidPrior = true
        var now = 1_000_000_000L
        var seed = 5L
        repeat(30) {
            val q = FloatArray(8) { i ->
                seed = seed * 6364136223846793005L + 1442695040888963407L
                base[i] + (((seed ushr 33) % 9).toFloat() - 4f) + it * 0.5f
            }
            a.onFrame(q, now, null)
            b.onFrame(q, now, FloatArray(4))   // zéros = confiance inconnue, pas « coins morts »
            repeat(3) {
                now += 16_666_667L
                val oa = a.sample(now)!!
                val ob = b.sample(now)!!
                for (i in 0 until 8) assertEquals("axe $i", oa.x[i], ob.x[i], 0f)
            }
        }
    }

    @Test
    fun `flag on - rattrape encore un saut de 200 px`() {
        val t = OverlayTracker()
        t.rigidPrior = true
        var now = 1_000_000_000L
        t.onFrame(quad(100f), now, ones)
        repeat(60) { now += 16_666_667L; t.sample(now) }
        t.onFrame(quad(100f), now, ones)
        var out: OverlayTracker.Out? = null
        repeat(10) {
            now += 50_000_000L
            t.onFrame(quad(300f), now, ones)
            repeat(3) { now += 16_666_667L; out = t.sample(now) }
        }
        assertTrue(
            "rattrapage trop lent avec le prior rigide : x[0]=${out!!.x[0]}",
            kotlin.math.abs(out!!.x[0] - 300f) < 10f
        )
    }

    /**
     * Garde-fou du risque assumé de P3 (« limiter l'expressivité ») : une vraie perspective doit
     * être APPRISE. Le prior rigidifie une SIMILITUDE (la pose), pas la forme canonique — un
     * trapèze stable doit donc être rejoint en ~1 s de mesures, pas se figer au rectangle initial.
     */
    @Test
    fun `flag on - une vraie perspective est apprise, pas figee`() {
        val t = OverlayTracker()
        t.rigidPrior = true
        var now = 1_000_000_000L
        t.onFrame(base, now, ones)
        // Trapèze : base rétrécie en haut (document vu en perspective, ou bombé).
        val trap = floatArrayOf(140f, 100f, 260f, 100f, 300f, 300f, 100f, 300f)
        repeat(40) {
            now += 33_000_000L
            t.onFrame(trap, now, ones)
            t.sample(now)
        }
        val tgt = FloatArray(8)
        t.targetSnapshot(tgt)
        val dev = shapeDeviation(tgt, trap)
        assertTrue("la forme doit rejoindre le trapèze (écart = $dev)", dev < 0.02f)
        // …et elle doit rester différente d'un rectangle : le prior n'a pas écrasé la perspective.
        assertTrue("le trapèze est devenu un rectangle", shapeDeviation(tgt, base) > 0.02f)
    }

    private fun quad(v: Float): FloatArray = floatArrayOf(v, v, v + 10, v, v + 10, v + 10, v, v + 10)
}
