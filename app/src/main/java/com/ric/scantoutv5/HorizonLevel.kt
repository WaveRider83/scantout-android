package com.ric.scantoutv5

/**
 * Niveau : ce que l'écran doit montrer d'après la gravité mesurée.
 *
 * Pur — aucun import Android — pour être vérifié en JVM sur des orientations connues, ce que
 * l'œil ne sait pas faire : une ligne d'horizon ou une bulle qui partent du mauvais côté ne
 * « plantent » jamais, et l'inversion de signe passe pour un défaut du capteur.
 *
 * Conventions, en repère appareil (X = droite en portrait naturel, Y = haut, Z = sortie d'écran).
 * `g` est la gravité telle que la rend `TYPE_GRAVITY` : elle pointe vers le HAUT du monde, donc
 * (0, 9.81, 0) quand l'écran est vertical et droit, (0, 0, 9.81) quand il est posé à plat.
 *
 *  - [rotation] est celle de l'affichage (0, 1, 2, 3), pas celle de l'utilisateur ;
 *  - l'angle de ligne est la rotation à appliquer pour que le trait soit parallèle à l'horizon
 *    réel : NÉGATIVE quand le côté droit de l'écran descend, car l'horizon monte alors vers la
 *    droite ;
 *  - la bulle roule vers le côté qui descend, exprimée en pixels d'écran (y vers le bas).
 */
object HorizonLevel {

    /**
     * En dessous de cette composante dans le plan de l'écran, l'appareil est considéré à plat.
     * 0,8 m/s² ≈ 85° d'inclinaison : à 2 m/s² (78°) on basculait déjà en bulle alors qu'on tient
     * le téléphone presque à la verticale pour viser un document — la ligne d'horizon disparaissait
     * et la bulle se mettait à bouger dans le plan, comme si l'appareil était posé.
     */
    private const val SEUIL_PLAT = 0.8f

    /**
     * Axes de l'écran en coordonnées appareil : vecteur « droite », puis vecteur « haut ».
     * L'écran tourne de `rotation` × 90° dans le sens horaire par rapport à l'appareil.
     */
    fun axes(rotation: Int): Pair<FloatArray, FloatArray> = when (rotation) {
        1 -> floatArrayOf(0f, -1f) to floatArrayOf(1f, 0f)
        2 -> floatArrayOf(-1f, 0f) to floatArrayOf(0f, -1f)
        3 -> floatArrayOf(0f, 1f) to floatArrayOf(-1f, 0f)
        else -> floatArrayOf(1f, 0f) to floatArrayOf(0f, 1f)
    }

    /**
     * @param angleDeg rotation à donner au trait d'horizon (négative quand la droite descend)
     * @param bulleX décalage horizontal de la bulle, −1 à gauche, +1 à droite
     * @param bulleY décalage vertical de la bulle, −1 vers le haut de l'écran
     * @param ecartDeg inclinaison hors du plan horizontal, 0 = posé à plat
     * @param verticalDeg angle entre le haut de l'écran et la verticale, 90° = écran horizontal
     * @param aPlat vrai quand l'écran fait face au ciel ou au sol : pas d'horizon, c'est la bulle
     */
    /**
     * Lissage à constante de temps fixe : le débit du capteur ne doit pas décider de la vitesse
     * de la ligne. À 1 % par événement et 50 Hz, il fallait plus de deux secondes pour suivre
     * l'inclinaison — la barre semblait ne rien avoir à faire avec le téléphone.
     */
    fun lisser(actuel: Float, cible: Float, dtMs: Float, tauMs: Float = 90f): Float {
        if (actuel.isNaN()) return cible
        if (dtMs <= 0f || tauMs <= 0f) return cible
        val a = 1f - kotlin.math.exp(-dtMs / tauMs)
        return actuel + (cible - actuel) * a
    }

    /** Arrondi d'affichage : 0,5° près de l'horizontale pour ne pas trembler, 1° au-delà. */
    fun arrondi(deg: Float): Float {
        val step = if (kotlin.math.abs(deg) < 6f) 0.5f else 1f
        return Math.round(deg / step) * step
    }

    data class Mesure(
        val angleDeg: Float,
        val bulleX: Float,
        val bulleY: Float,
        val ecartDeg: Float,
        val verticalDeg: Float,
        val aPlat: Boolean,
    )

    fun mesure(gx: Float, gy: Float, gz: Float, rotation: Int): Mesure {
        val (rgt, haut) = axes(rotation)
        val sxx = gx * rgt[0] + gy * rgt[1]
        val syy = gx * haut[0] + gy * haut[1]
        val mag = kotlin.math.sqrt(gx * gx + gy * gy + gz * gz)
        if (mag <= 0.5f) return Mesure(Float.NaN, 0f, 0f, Float.NaN, Float.NaN, false)
        val dansPlan = kotlin.math.hypot(sxx, syy)
        val vertical = Math.toDegrees(kotlin.math.acos((syy / mag).coerceIn(-1f, 1f).toDouble())).toFloat()
        if (dansPlan < SEUIL_PLAT) {
            val ecart = Math.toDegrees(kotlin.math.asin((dansPlan / mag).coerceIn(0f, 1f).toDouble())).toFloat()
            // La bulle va du côté qui descend : la gravité pointe le haut du monde, donc le côté
            // bas de l'écran est celui où elle n'appuie pas — soit +sxx à droite et +syy vers le bas.
            return Mesure(Float.NaN, sxx / mag, syy / mag, ecart, vertical, true)
        }
        // atan2(sxx, syy) = rotation à appliquer au trait pour qu'il suive l'horizon : négative
        // quand la droite de l'écran descend, car l'horizon monte alors vers la droite.
        val angle = Math.toDegrees(kotlin.math.atan2(sxx, syy).toDouble()).toFloat()
        return Mesure(angle, 0f, 0f, 0f, vertical, false)
    }
}
