package com.ric.scantoutv5

/**
 * Mode « économie caméra » : logique PURE de la mise en veille de l'écran caméra.
 *
 * Inactivité = aucun mouvement capteur + aucune interaction tactile + (quand la détection
 * document est active) aucun document suivi, pendant [DEFAULT_TIMEOUT_S] par défaut.
 *
 * Aucune dépendance Android ici : la décision est testée en JVM (EcoIdleTest).
 */
object EcoIdle {
    /** Seuil par défaut (carte t_15e7ed70). */
    const val DEFAULT_TIMEOUT_S = 60

    /** Préréglages proposés dans le menu (secondes). */
    val PRESETS = listOf(30, 60, 120, 300)

    /** Bornes de sécurité (valeur éditée à la main dans les prefs). */
    const val MIN_TIMEOUT_S = 10
    const val MAX_TIMEOUT_S = 3600

    /** Seuil de mouvement accélération (m/s², écart à la gravité) au-delà duquel l'utilisateur bouge. */
    const val MOTION_ACCEL = 0.35f

    /** Seuil de mouvement gyroscope (rad/s). */
    const val MOTION_GYRO = 0.25f

    fun clampTimeout(seconds: Int): Int = seconds.coerceIn(MIN_TIMEOUT_S, MAX_TIMEOUT_S)

    /** Préréglage suivant (cyclique) ; un seuil hors préréglages glisse vers le suivant. */
    fun nextPreset(current: Int): Int {
        val c = clampTimeout(current)
        return PRESETS.firstOrNull { it > c } ?: PRESETS.first()
    }

    fun label(seconds: Int): String = when (seconds) {
        30 -> "30 s"
        60 -> "1 min"
        120 -> "2 min"
        300 -> "5 min"
        else -> if (seconds % 60 == 0 && seconds >= 60) "${seconds / 60} min" else "$seconds s"
    }

    /** true = inactif depuis au moins le seuil → veille caméra. */
    fun shouldSleep(nowMs: Long, lastActivityMs: Long, timeoutSeconds: Int): Boolean =
        nowMs - lastActivityMs >= clampTimeout(timeoutSeconds) * 1000L

    /**
     * Mouvement capteur significatif ?
     * [accel] = magnitude d'accélération (linéaire, ou écart à la gravité pour l'accéléromètre brut),
     * [gyro] = magnitude gyroscope (null si capteur absent).
     */
    fun isMotion(accel: Float, gyro: Float?): Boolean =
        accel >= MOTION_ACCEL || (gyro != null && gyro >= MOTION_GYRO)

    /** Texte de l'écran de veille. */
    fun sleepHint(seconds: Int): String = "Aucune activité pendant ${label(seconds)}"
}
