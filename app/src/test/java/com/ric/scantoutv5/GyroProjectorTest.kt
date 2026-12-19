package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tests de la projection gyro (P1.2/P1.3). Le contrat vérifié ici est **le sens et le repère**,
 * pas la finesse optique : c'est précisément le piège §9.7 (une erreur de signe produit un overlay
 * qui part à l'opposé et se diagnostique ensuite comme « le filtre ne marche pas »).
 *
 * Trois familles :
 *  1. algèbre de base : `expMap`, remap `SensorManager → camera2`, remap `brut → redressé` ;
 *  2. **signes physiques** : une rotation de l'appareil déplace le quad dans la direction que la
 *     pinhole prédit, sur les 3 axes, en portrait ET en paysage ;
 *  3. simulation : la projection `K·ΔR·K⁻¹` reproduit exactement la projection vraie d'une caméra
 *     tournée autour d'un axe MONDE (composition de matrices indépendante de l'implémentation).
 */
class GyroProjectorTest {

    // --- 1. Algèbre de base ---------------------------------------------------------------------

    @Test
    fun `expMap tourne selon la regle de la main droite`() {
        // +90° autour de z : x → y (repère y vers le bas ⇒ visuellement horaire)
        val r = GyroProjector.expMap(floatArrayOf(0f, 0f, (Math.PI / 2).toFloat()))
        val v = mv(r, floatArrayOf(1f, 0f, 0f))
        assertEquals(0f, v[0], 1e-4f)
        assertEquals(1f, v[1], 1e-4f)
        assertEquals(0f, v[2], 1e-4f)
        // rotation nulle = identité
        val i = GyroProjector.expMap(floatArrayOf(0f, 0f, 0f))
        assertEquals(1f, i[0], 1e-6f)
        assertEquals(0f, i[1], 1e-6f)
        assertEquals(1f, i[4], 1e-6f)
    }

    @Test
    fun `remap capteur vers camera2 pour une camera arriere portrait`() {
        // Camera2 : x droite, y BAS, z DANS la scène. SensorManager : x droite, y HAUT, z vers
        // l'utilisateur. Pour SENSOR_ORIENTATION = 90 (cas des téléphones en portrait) :
        // x_cam = −y_dev, y_cam = −x_dev, z_cam = −z_dev.
        val x = GyroProjector.deviceToRaw(floatArrayOf(1f, 0f, 0f), 90)
        assertEquals(0f, x[0], 1e-6f); assertEquals(-1f, x[1], 1e-6f); assertEquals(0f, x[2], 1e-6f)
        val y = GyroProjector.deviceToRaw(floatArrayOf(0f, 1f, 0f), 90)
        assertEquals(-1f, y[0], 1e-6f); assertEquals(0f, y[1], 1e-6f); assertEquals(0f, y[2], 1e-6f)
        val z = GyroProjector.deviceToRaw(floatArrayOf(0f, 0f, 1f), 90)
        assertEquals(0f, z[0], 1e-6f); assertEquals(0f, z[1], 1e-6f); assertEquals(-1f, z[2], 1e-6f)
        // SENSOR_ORIENTATION = 0 : simple bascule y/z.
        val x0 = GyroProjector.deviceToRaw(floatArrayOf(1f, 0f, 0f), 0)
        assertEquals(1f, x0[0], 1e-6f)
        assertEquals(-1f, GyroProjector.deviceToRaw(floatArrayOf(0f, 1f, 0f), 0)[1], 1e-6f)
    }

    @Test
    fun `remap image brute vers image redressee suit rotateToUpright`() {
        // rotateToUpright(90°) : (u,v) = (−y + (H−1), x) ⇒ x_brut devient +y_redressé.
        val r = GyroProjector.rawToUpright(floatArrayOf(1f, 0f, 0f), 90)
        assertEquals(0f, r[0], 1e-6f); assertEquals(1f, r[1], 1e-6f)
        val r0 = GyroProjector.rawToUpright(floatArrayOf(1f, 0f, 0f), 0)
        assertEquals(1f, r0[0], 1e-6f); assertEquals(0f, r0[1], 1e-6f)
    }

    @Test
    fun `la chaine complete fait correspondre les axes ecran aux axes appareil en portrait`() {
        // Portrait, caméra arrière 90°, image redressée 90° : l'axe x de l'APPAREIL doit ressortir
        // en x ÉCRAN (droite) et l'axe y appareil (haut) doit ressortir en −y écran.
        val thetaS = 90
        val rotDeg = 90
        val xDev = GyroProjector.rawToUpright(GyroProjector.deviceToRaw(floatArrayOf(1f, 0f, 0f), thetaS), rotDeg)
        val yDev = GyroProjector.rawToUpright(GyroProjector.deviceToRaw(floatArrayOf(0f, 1f, 0f), thetaS), rotDeg)
        assertEquals("x appareil → x écran", 1f, xDev[0], 1e-6f)
        assertEquals(0f, xDev[1], 1e-6f)
        assertEquals("y appareil (haut) → −y écran", -1f, yDev[1], 1e-6f)
        assertEquals(0f, yDev[0], 1e-6f)
    }

    // --- 2. Signes physiques (3 axes × portrait/paysage) ----------------------------------------

    private fun centredQuad(w: Int, h: Int, half: Float = 60f) = floatArrayOf(
        w / 2f - half, h / 2f - half,
        w / 2f + half, h / 2f - half,
        w / 2f + half, h / 2f + half,
        w / 2f - half, h / 2f + half
    )

    private fun centroid(q: FloatArray): Pair<Float, Float> {
        var x = 0f; var y = 0f
        for (i in 0 until 4) { x += q[i * 2]; y += q[i * 2 + 1] }
        return (x / 4f) to (y / 4f)
    }

    /** Applique la chaîne RÉELLE (device → camera2 → redressé → K·ΔR·K⁻¹) à un petit angle. */
    private fun projectDeviceRotation(rvDev: FloatArray, rotDeg: Int, w: Int, h: Int): FloatArray? {
        val rvRaw = GyroProjector.deviceToRaw(rvDev, 90)
        val rvUp = GyroProjector.rawToUpright(rvRaw, rotDeg)
        val k = GyroProjector.intrinsics(600f, w, h)
        return GyroProjector.project(centredQuad(w, h), w, h, k, rvUp)
    }

    /**
     * Portrait : rotation de l'appareil autour de son axe x (le haut du téléphone vient vers
     * l'utilisateur ⇒ la caméra pique vers le haut) ⇒ le contenu descend dans l'image.
     */
    @Test
    fun `portrait - rotation autour de x appareil fait descendre le quad`() {
        val out = projectDeviceRotation(floatArrayOf(0.03f, 0f, 0f), 90, 360, 640)
        assertNotNull(out)
        val (_, y0) = centroid(centredQuad(360, 640))
        val (_, y1) = centroid(out!!)
        assertTrue("le quad doit descendre : Δy=${y1 - y0}", y1 - y0 > 1f)
        assertTrue("amplitude plausible : Δy=${y1 - y0}", y1 - y0 < 30f)
    }

    /** Portrait : rotation autour de y appareil (lacet) ⇒ le contenu part à droite. */
    @Test
    fun `portrait - rotation autour de y appareil fait partir le quad a droite`() {
        val out = projectDeviceRotation(floatArrayOf(0f, 0.03f, 0f), 90, 360, 640)
        val (x0, _) = centroid(centredQuad(360, 640))
        val (x1, _) = centroid(out!!)
        assertTrue("le quad doit aller à droite : Δx=${x1 - x0}", x1 - x0 > 1f)
    }

    /** Portrait : rotation autour de z appareil (roulis) ⇒ le contenu tourne dans le sens horaire. */
    @Test
    fun `portrait - rotation autour de z appareil fait tourner le quad dans le sens horaire`() {
        val out = projectDeviceRotation(floatArrayOf(0f, 0f, 0.03f), 90, 360, 640)!!
        // coin haut-gauche (indice 0) : en tournant dans le sens horaire autour du centre image,
        // il doit gagner en x (vers la droite) et perdre en y (vers le haut) — pour un angle petit.
        val q0 = centredQuad(360, 640)
        assertTrue("Δx coin TL = ${out[0] - q0[0]}", out[0] - q0[0] > 0.5f)
        assertTrue("Δy coin TL = ${out[1] - q0[1]}", out[1] - q0[1] < -0.5f)
    }

    /**
     * Paysage (image redressée 0°) : la MÊME rotation physique ne déplace pas le quad sur le même
     * axe écran — c'est le remap brut → redressé qui doit en tenir compte. Rotation autour de
     * x appareil ⇒ le contenu part à droite dans l'image paysage.
     */
    @Test
    fun `paysage - rotation autour de x appareil fait partir le quad a droite`() {
        val out = projectDeviceRotation(floatArrayOf(0.03f, 0f, 0f), 0, 640, 360)
        val (x0, _) = centroid(centredQuad(640, 360))
        val (x1, _) = centroid(out!!)
        assertTrue("le quad doit aller à droite : Δx=${x1 - x0}", x1 - x0 > 1f)
    }

    @Test
    fun `paysage - rotation autour de z appareil fait toujours tourner le quad dans le sens horaire`() {
        val out = projectDeviceRotation(floatArrayOf(0f, 0f, 0.03f), 0, 640, 360)!!
        val q0 = centredQuad(640, 360)
        assertTrue("Δx coin TL = ${out[0] - q0[0]}", out[0] - q0[0] > 0.5f)
        assertTrue("Δy coin TL = ${out[1] - q0[1]}", out[1] - q0[1] < -0.5f)
    }

    /**
     * Scène statique : tourner de +φ puis de −φ doit ramener EXACTEMENT le quad à sa place — c'est
     * la propriété qui garantit qu'une rotation d'aller-retour ne laisse pas d'offset résiduel.
     */
    @Test
    fun `une rotation aller-retour ramene le quad a sa place`() {
        val q = floatArrayOf(60f, 40f, 300f, 55f, 290f, 600f, 45f, 585f)
        val k = GyroProjector.intrinsics(600f, 360, 640)
        val fwd = GyroProjector.project(q, 360, 640, k, floatArrayOf(0.02f, -0.03f, 0.04f))!!
        val back = GyroProjector.project(fwd, 360, 640, k, floatArrayOf(-0.02f, 0.03f, -0.04f))!!
        for (i in 0 until 8) assertEquals("coin/axe $i", q[i], back[i], 0.5f)
    }

    // --- 3. Simulation indépendante (composition de matrices) -----------------------------------

    @Test
    fun `la projection reproduit la vraie projection d une camera tournee autour d un axe monde`() {
        val thetaS = 90
        val w = 640; val h = 360
        val k = GyroProjector.intrinsics(600f, w, h)
        // Matrice capteur (device) → caméra camera2, construite colonne par colonne.
        val m = floatArrayOf(
            GyroProjector.deviceToRaw(floatArrayOf(1f, 0f, 0f), thetaS)[0],
            GyroProjector.deviceToRaw(floatArrayOf(0f, 1f, 0f), thetaS)[0],
            GyroProjector.deviceToRaw(floatArrayOf(0f, 0f, 1f), thetaS)[0],
            GyroProjector.deviceToRaw(floatArrayOf(1f, 0f, 0f), thetaS)[1],
            GyroProjector.deviceToRaw(floatArrayOf(0f, 1f, 0f), thetaS)[1],
            GyroProjector.deviceToRaw(floatArrayOf(0f, 0f, 1f), thetaS)[1],
            GyroProjector.deviceToRaw(floatArrayOf(1f, 0f, 0f), thetaS)[2],
            GyroProjector.deviceToRaw(floatArrayOf(0f, 1f, 0f), thetaS)[2],
            GyroProjector.deviceToRaw(floatArrayOf(0f, 0f, 1f), thetaS)[2]
        )
        // Pose initiale de l'appareil dans le monde : non triviale (20° de lacet), pour que la
        // conversion « axe monde → axe corps » soit réellement exercée.
        val r1 = GyroProjector.expMap(floatArrayOf(0f, 0.35f, 0f))
        // Points de scène fixes dans le MONDE (devant la caméra).
        val world = listOf(
            floatArrayOf(-300f, -200f, 1000f),
            floatArrayOf(300f, -200f, 1000f),
            floatArrayOf(300f, 200f, 1000f),
            floatArrayOf(-300f, 200f, 1000f)
        )
        for (axis in 0 until 3) {
            for (rotDeg in intArrayOf(0, 90)) {
                val angle = 0.05f
                val thetaWorld = FloatArray(3) { if (it == axis) angle else 0f }
                val dR = GyroProjector.expMap(thetaWorld)          // monde → monde (incrément)
                val r2 = m3(dR, r1)                                // nouvelle pose appareil → monde
                val a1 = m3(r1, tr(m))                             // caméra → monde à t0
                val a2 = m3(r2, tr(m))                             // caméra → monde à t1
                val p1 = world.map { projectCamera(a1, it, k) }
                val p2 = world.map { projectCamera(a2, it, k) }
                // Chemin gyro : ω mesuré dans le repère CORPS (appareil), converti.
                val thetaBody = mv(tr(r1), thetaWorld)
                val rvRaw = GyroProjector.deviceToRaw(thetaBody, thetaS)
                val rvUp = GyroProjector.rawToUpright(rvRaw, rotDeg)
                val (u1, dims) = DocGeometry.rotateToUpright(p1, rotDeg, w, h)
                val (u2, _) = DocGeometry.rotateToUpright(p2, rotDeg, w, h)
                val quad = FloatArray(8) { i -> if (i % 2 == 0) u1[i / 2].x else u1[i / 2].y }
                val kUp = GyroProjector.intrinsics(600f, dims.first, dims.second)
                val out = GyroProjector.project(quad, dims.first, dims.second, kUp, rvUp)
                assertNotNull("axe $axis rot $rotDeg : projection nulle", out)
                for (i in 0 until 4) {
                    assertEquals(
                        "axe $axis rot $rotDeg coin $i x", u2[i].x, out!![i * 2], 0.6f
                    )
                    assertEquals(
                        "axe $axis rot $rotDeg coin $i y", u2[i].y, out!![i * 2 + 1], 0.6f
                    )
                }
            }
        }
    }

    // --- outils ---------------------------------------------------------------------------------

    /** Projection pinhole d'un point MONDE (Z > 0 devant) par une pose caméra→monde [a]. */
    private fun projectCamera(a: FloatArray, xw: FloatArray, k: FloatArray): Pt {
        val xc = mv(tr(a), xw)
        return Pt(k[0] * (xc[0] / xc[2]) + k[2], k[1] * (xc[1] / xc[2]) + k[3])
    }

    private fun m3(a: FloatArray, b: FloatArray): FloatArray = FloatArray(9) { i ->
        val r = i / 3; val c = i % 3
        a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c]
    }

    private fun tr(a: FloatArray) = floatArrayOf(
        a[0], a[3], a[6],
        a[1], a[4], a[7],
        a[2], a[5], a[8]
    )

    private fun mv(a: FloatArray, v: FloatArray) = floatArrayOf(
        a[0] * v[0] + a[1] * v[1] + a[2] * v[2],
        a[3] * v[0] + a[4] * v[1] + a[5] * v[2],
        a[6] * v[0] + a[7] * v[1] + a[8] * v[2]
    )
}
