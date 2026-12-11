package com.ric.scantoutv5

import android.os.Build
import kotlin.math.cos
import kotlin.math.sin

/**
 * Calibration rotation-seule à 4 paramètres d'un téléphone (P4).
 *
 * Modèle appliqué au VECTEUR ROTATION brut du gyroscope, dans le repère où il est consommé
 * (repère caméra `camera2`, c'est-à-dire APRÈS `GyroProjector.deviceToRaw`) :
 *
 *     rv_corrigé = s · M · rv_brut        avec  M = Rz(oz) · Ry(oy) · Rx(ox)
 *
 * - `ox/oy/oz` (degrés) = erreurs d'orientation résiduelles des axes gyro par rapport aux axes
 *   caméra (montage, non-orthogonalité de la puce) — le remap `SENSOR_ORIENTATION` de P1 ne
 *   corrige que la rotation NOMINALE de 90°.
 * - `s` = facteur d'échelle du module (réponse du capteur : ±quelques % d'un exemplaire à l'autre).
 *
 * **Les valeurs ne sont jamais devinées.** Elles sortent du fit moindres carrés
 * `tools/gyro_calib/fit_gyro_calib.py` sur une capture « shake » du modèle (voir
 * [GyroCalibCapture]) ; le script imprime la ligne Kotlin à coller dans [ImuCalibration.byModel].
 * Tant qu'aucune entrée n'existe pour un modèle, [ImuCalibration.forModel] retourne [IDENTITY] et
 * la chaîne P1 est **strictement inchangée** (aucun coût, aucun changement de comportement).
 */
class ImuCalib(
    val offXDeg: Float,
    val offYDeg: Float,
    val offZDeg: Float,
    val scale: Float,
) {
    /** Matrice 3×3 ligne par ligne, appliquée au vecteur rotation (repère caméra). */
    private val m: FloatArray = rotationMatrix(offXDeg, offYDeg, offZDeg)

    /** Vrai si la calibration ne fait rien : le chemin gyro doit alors rester bit-à-bit celui de P1. */
    val isIdentity: Boolean
        get() = offXDeg == 0f && offYDeg == 0f && offZDeg == 0f && scale == 1f

    /**
     * Applique la calibration. [out] permet d'éviter une allocation dans la boucle de dessin ;
     * par défaut un tableau neuf est retourné (les appelants ne doivent pas supposer qu'il est
     * partagé).
     */
    fun apply(rv: FloatArray, out: FloatArray = FloatArray(3)): FloatArray {
        if (isIdentity) {
            out[0] = rv[0]; out[1] = rv[1]; out[2] = rv[2]
            return out
        }
        val x = rv[0]; val y = rv[1]; val z = rv[2]
        out[0] = scale * (m[0] * x + m[1] * y + m[2] * z)
        out[1] = scale * (m[3] * x + m[4] * y + m[5] * z)
        out[2] = scale * (m[6] * x + m[7] * y + m[8] * z)
        return out
    }

    /** Description courte pour les logs de terrain. */
    fun describe(): String = if (isIdentity) "identité"
    else String.format(
        java.util.Locale.US, "ox=%.3f° oy=%.3f° oz=%.3f° s=%.4f", offXDeg, offYDeg, offZDeg, scale
    )

    companion object {
        val IDENTITY = ImuCalib(0f, 0f, 0f, 1f)

        /** `M = Rz(oz) · Ry(oy) · Rx(ox)` (petits angles ⇒ l'ordre n'est qu'un choix de convention). */
        fun rotationMatrix(offXDeg: Float, offYDeg: Float, offZDeg: Float): FloatArray {
            val ax = Math.toRadians(offXDeg.toDouble())
            val ay = Math.toRadians(offYDeg.toDouble())
            val az = Math.toRadians(offZDeg.toDouble())
            val cx = cos(ax); val sx = sin(ax)
            val cy = cos(ay); val sy = sin(ay)
            val cz = cos(az); val sz = sin(az)
            // Rz·Ry·Rx, composé analytiquement (aucune allocation intermédiaire).
            return floatArrayOf(
                (cz * cy).toFloat(), (cz * sy * sx - sz * cx).toFloat(), (cz * sy * cx + sz * sx).toFloat(),
                (sz * cy).toFloat(), (sz * sy * sx + cz * cx).toFloat(), (sz * sy * cx - cz * sx).toFloat(),
                (-sy).toFloat(), (cy * sx).toFloat(), (cy * cx).toFloat()
            )
        }
    }
}

/**
 * Table de calibration par modèle ([Build.MODEL]).
 *
 * Format d'une entrée (imprimée telle quelle par `tools/gyro_calib/fit_gyro_calib.py`) :
 *
 *     "SM-S901B" to ImuCalib(offXDeg = 0.000f, offYDeg = 0.000f, offZDeg = 0.000f, scale = 1.0000f),
 *
 * La table est **vide par choix**, pas par oubli : aucune constante n'est inventée. Une entrée
 * n'est ajoutée qu'après une capture « shake » du modèle et un fit dont le résidu de reprojection
 * baisse réellement (critère de validation §2 de la carte t_dc35f0b1).
 */
object ImuCalibration {

    /**
     * Modèle → calibration. Vide ⇒ tous les modèles utilisent [ImuCalib.IDENTITY].
     *
     * La capture SM-S938U du 2026-12-10 (calib_SM-S938U_1796883918880.csv, 22 paires,
     * RMS 9.88→7.12 px) a produit ox=40.531°/oy=13.357°/oz=16.488°/s=0.3072f — valeurs
     * non crédibles physiquement (absorbe une erreur structurelle d'un autre étage, cf. revue
     * Michel 2026-12-10). NON appliqué. À réintégrer seulement après une capture de
     * VALIDATION distincte dont le résidu baisse réellement.
     */
    val byModel: Map<String, ImuCalib> = emptyMap()

    /** Calibration du modèle demandé ; [ImuCalib.IDENTITY] si inconnu (repli obligatoire). */
    fun forModel(model: String): ImuCalib = byModel[model.trim()] ?: ImuCalib.IDENTITY

    /** Calibration de l'appareil courant. */
    fun forThisDevice(): ImuCalib = forModel(Build.MODEL)
}
