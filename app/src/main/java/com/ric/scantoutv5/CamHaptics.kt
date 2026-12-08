package com.ric.scantoutv5

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Haptique graduée du viseur (S3) — un seul helper, quatre intensités distinctes au doigt :
 *  - [TICK]    : 10 ms / 60  — appui simple pris en compte, progression de stabilisation ;
 *  - [LOCK]    : 20 ms / 140 — accroche tenue (maintien déclencheur, fenêtre stable) ;
 *  - [ALIGNED] : 35 ms / 220 — cible VERROUILLÉE et alignée / niveau calé ;
 *  - [REFUSE]  : 2 × 15 ms / 255 — action refusée (cadrage incertain).
 *
 * `VibrationEffect` (API 26, minSdk de l'app) permet de régler l'AMPLITUDE ; l'ancien
 * `performHapticFeedback` ne distinguait que des types système, tous perçus pareil.
 * Le réglage « Vibrations » de l'app reste maître : rien n'est émis s'il est OFF.
 */
object CamHaptics {
    const val TICK = 0
    const val LOCK = 1
    const val ALIGNED = 2
    const val REFUSE = 3

    fun play(context: Context, kind: Int) {
        if (!Settings.hapticsEnabled(context)) return
        val vib: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vib == null || !vib.hasVibrator()) return
        val effect = when (kind) {
            LOCK -> VibrationEffect.createOneShot(20L, 140)
            ALIGNED -> VibrationEffect.createOneShot(35L, 220)
            REFUSE -> VibrationEffect.createWaveform(
                longArrayOf(0L, 15L, 40L, 15L),
                intArrayOf(0, 255, 0, 255),
                -1
            )
            else -> VibrationEffect.createOneShot(10L, 60)
        }
        try {
            vib.vibrate(effect)
        } catch (_: Throwable) {
            // Un vibreur absent/verrouillé ne doit jamais interrompre le geste caméra.
        }
    }
}
