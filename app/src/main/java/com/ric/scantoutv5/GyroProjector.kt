package com.ric.scantoutv5

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Projection d'une ROTATION gyroscopique sur un quad image (P1.2).
 *
 * Modèle : pour une rotation pure de l'appareil (sans translation), l'image d'un point de scène
 * se déplace par l'homographie
 *
 *     H = K · ΔR · K⁻¹        avec ΔR = exp(−θ)
 *
 * où θ est le vecteur rotation (axe × angle, rad) **intégré par le gyroscope et exprimé dans le
 * repère IMAGE REDRESSÉ**. Le signe `−` vient de la convention : le gyroscope donne la rotation
 * `corps → monde`, et un point de scène vu dans le nouveau repère caméra vaut `X₂ = ΔRᵀ X₁`, donc
 * la projection suit `K ΔRᵀ K⁻¹ = K exp(−θ) K⁻¹`.
 *
 * Chaîne de repères (le piège §9.7 de l'avis Michel), toute en fonctions pures et testées :
 *
 *  1. gyroscope → **repère caméra camera2** ([deviceToRaw]) : le repère `SensorManager` est
 *     x droite / y haut / z vers l'utilisateur ; le repère camera2 est x droite / y bas / z dans
 *     la scène, tourné de `SENSOR_ORIENTATION` autour de z (caméra arrière portrait ⇒ 90°).
 *  2. repère caméra → repère **image redressé** ([rawToUpright]) : même rotation que celle que
 *     `DocGeometry.rotateToUpright` applique aux POINTS (rotation horaire de `rotationDegrees`),
 *     appliquée ici au vecteur rotation.
 *  3. projection par `K · exp(−θ) · K⁻¹` sur les coins en px de l'image redressée ([project]).
 *
 * Aucune arithmétique de coin ad hoc : le quad reste le quad, seule la rotation le déplace.
 */
object GyroProjector {

    /** focale de repli (× largeur image) si `CameraCharacteristics` ne donne rien d'exploitable. */
    const val FALLBACK_FOCAL_RATIO = 0.9f

    /**
     * Matrice de rotation (3×3, ligne par ligne) d'un vecteur rotation, formule de Rodrigues.
     * `rv` = axe × angle en radians.
     */
    fun expMap(rv: FloatArray): FloatArray {
        val x = rv[0]; val y = rv[1]; val z = rv[2]
        val th2 = x * x + y * y + z * z
        val th = sqrt(th2)
        // Séries pour les petits angles (θ < 1e-4 rad ≈ 0,006°) : évite 0/0.
        val a = if (th < 1e-4f) 1f - th2 / 6f else sin(th) / th
        val b = if (th < 1e-4f) 0.5f - th2 / 24f else (1f - cos(th)) / th2
        // R = I + a·[rv]× + b·[rv]×², avec [rv]×² = rv·rvᵀ − θ²·I (forme explicite, sans
        // allocation ni indirection : c'est le calcul chaud de chaque frame).
        return floatArrayOf(
            1f - b * (y * y + z * z), -a * z + b * x * y, a * y + b * x * z,
            a * z + b * x * y, 1f - b * (x * x + z * z), -a * x + b * y * z,
            -a * y + b * x * z, a * x + b * y * z, 1f - b * (x * x + y * y)
        )
    }

    /**
     * Repère `SensorManager` (x droite, y haut, z vers l'utilisateur) → repère caméra camera2
     * (x droite, y bas, z dans la scène), pour une caméra de `SENSOR_ORIENTATION`
     * [sensorOrientationDeg] : `M = Rz(−θs) · diag(1, −1, −1)`.
     */
    fun deviceToRaw(rvDevice: FloatArray, sensorOrientationDeg: Int): FloatArray {
        val x1 = rvDevice[0]
        val y1 = -rvDevice[1]
        val z1 = -rvDevice[2]
        val r = Math.toRadians((sensorOrientationDeg.toDouble() % 360.0 + 360.0) % 360.0)
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        return floatArrayOf(c * x1 + s * y1, -s * x1 + c * y1, z1)
    }

    /**
     * Repère image CAPTEUR BRUT → repère image REDRESSÉ pour [rotationDegrees] (même rotation que
     * `DocGeometry.rotateToUpright` : horaire de `rotationDegrees`, en coordonnées y vers le bas).
     */
    fun rawToUpright(rvRaw: FloatArray, rotationDegrees: Int): FloatArray {
        val deg = ((rotationDegrees % 360) + 360) % 360
        if (deg == 0) return rvRaw.copyOf()
        val r = Math.toRadians(deg.toDouble())
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()
        return floatArrayOf(
            c * rvRaw[0] - s * rvRaw[1],
            s * rvRaw[0] + c * rvRaw[1],
            rvRaw[2]
        )
    }

    /**
     * Intrinsèques d'une image redressée `w × h` en px, à partir de la focale en px de l'image
     * (pixels carrés). Point principal supposé au centre : l'écart réel (quelques px) ne déplace
     * que le PIVOT de la rotation, pas son axe — effet du second ordre sur 150 ms.
     */
    fun intrinsics(focalPx: Float, w: Int, h: Int): FloatArray =
        floatArrayOf(focalPx, focalPx, w / 2f, h / 2f)

    /** Focale en px de l'image, depuis `focale_mm / largeur_physique_mm` et la largeur capteur. */
    fun focalPx(focalRatio: Float, sensorWidthPx: Int): Float =
        if (focalRatio > 0.05f && sensorWidthPx > 0) focalRatio * sensorWidthPx
        else FALLBACK_FOCAL_RATIO * sensorWidthPx

    /**
     * Applique `H = K · exp(−rv) · K⁻¹` aux 4 coins [quad] (8 floats, px image redressée
     * `w × h`). Retourne null si un point dégénère (derrière le plan focal, W ≈ 0) ou si les
     * entrées sont invalides — l'appelant garde alors le quad non projeté.
     */
    fun project(quad: FloatArray, w: Int, h: Int, k: FloatArray, rv: FloatArray): FloatArray? {
        if (quad.size != 8 || w <= 0 || h <= 0 || k.size != 4) return null
        if (abs(rv[0]) + abs(rv[1]) + abs(rv[2]) < 1e-7f) return quad.copyOf()
        val r = expMap(floatArrayOf(-rv[0], -rv[1], -rv[2]))
        val fx = k[0]; val fy = k[1]; val cx = k[2]; val cy = k[3]
        val out = FloatArray(8)
        for (i in 0 until 4) {
            // px → normalisé
            val xn = (quad[i * 2] - cx) / fx
            val yn = (quad[i * 2 + 1] - cy) / fy
            // rotation en repère caméra
            val xr = r[0] * xn + r[1] * yn + r[2]
            val yr = r[3] * xn + r[4] * yn + r[5]
            val zr = r[6] * xn + r[7] * yn + r[8]
            if (abs(zr) < 1e-6f) return null
            // reprojection
            out[i * 2] = fx * (xr / zr) + cx
            out[i * 2 + 1] = fy * (yr / zr) + cy
        }
        return out
    }
}
