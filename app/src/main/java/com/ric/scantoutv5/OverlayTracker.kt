package com.ric.scantoutv5

import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Suivi temporel d'un quad pour un rendu « aimanté » :
 * - mesure la vitesse de chaque coin à chaque détection (EMA),
 * - lisse par ressort à amortissement critique → aucun overshoot,
 * - **lissage adaptatif** : fort à l'arrêt (le cadre ne tremble plus), faible en mouvement
 *   (rattrapage rapide), avec **hystérésis** pour ne pas osciller entre les deux régimes,
 * - sur perte de détection : maintien 150 ms puis fondu sur 250 ms, puis abandon.
 *
 * Toutes les coordonnées sont en pixels d'écran. Les horodatages sont en
 * `SystemClock.elapsedRealtimeNanos` (même base que `ImageProxy.imageInfo.timestamp`, donc
 * l'appelant peut nourrir [onFrame] avec l'heure de PRISE DE VUE de l'image mesurée : la vitesse
 * est alors une vitesse réelle, pas une vitesse de callback).
 *
 * Réglage fin (jugement au doigt sur S22, UNE constante à la fois) : les quatre constantes
 * [MOVE_ENTER], [MOVE_EXIT] (seuils d'hystérésis de vitesse, px/s) et les couples
 * ([TARGET_EMA_REST], [SPRING_K_REST]) / ([TARGET_EMA_MOVE], [SPRING_K_MOVE]) sont les seuls
 * leviers : « trop nerveux à l'arrêt » ⇒ baisser TARGET_EMA_REST / SPRING_K_REST ;
 * « n'accroche pas / traîne en mouvement » ⇒ monter TARGET_EMA_MOVE / SPRING_K_MOVE ou baisser
 * MOVE_ENTER. [GAIN_SMOOTH] évite un saut visible de raideur au passage d'un régime à l'autre.
 */
class OverlayTracker {
    class Out(val x: FloatArray, val alpha: Float, val active: Boolean)

    // Réglages d'amortissement (ajustés terrain, déc. 2026)
    private val LEAD_MAX_S = 0.0f       // aucune extrapolation : le magnétisme vient du lissage, pas de l'avance
    private val VEL_EMA_OLD = 0.8f
    private val VEL_CLAMP = 2500f       // px/s max par axe
    private val TARGET_EMA_REST = 0.30f // à l'arrêt : très forte inertie (anti-frémissement)
    private val TARGET_EMA_MOVE = 0.85f // en mouvement : la cible colle à la détection
    private val SPRING_K_REST = 140f
    private val SPRING_K_MOVE = 340f
    private val MOVE_ENTER = 350f       // px/s : entrée en régime « mouvement »
    private val MOVE_EXIT = 150f        // px/s : retour au régime « arrêt » (hystérésis)
    private val GAIN_SMOOTH = 0.25f     // interpolation des gains (par détection)

    private val target = FloatArray(8)   // dernière détection
    private val vel = FloatArray(8)      // vitesse lissée par coin (px/s)
    private val prevDet = FloatArray(8)  // détection brute précédente (pour la vitesse réelle)
    private var prevDetValid = false
    private val disp = FloatArray(8)     // position affichée lissée
    private val dispVel = FloatArray(8)  // vitesse du ressort d'affichage
    private var hasTarget = false
    private var dispInit = false
    private var lastDetectNs = 0L
    private var lastSampleNs = 0L
    private var lostNs = -1L

    // --- Régime de lissage adaptatif (vitesse des coins) ---------------------------------------
    private var moving = false
    private var gainEma = TARGET_EMA_REST
    private var gainK = SPRING_K_REST

    /** Attraction renforcée (tel droit + objet centré) : aimantation quasi instantanée. */
    @Volatile var boost = false
    private val BOOST_EMA = 0.90f
    private val BOOST_K = 380f
    private val BOOST_SNAP = 14f
    private val SNAP = 8f

    /**
     * Clamp anti-saut dur : déplacement MAXIMAL du cadre dessiné **par axe** et par pas de dessin,
     * exprimé en px pour une vue de 1440 px de large puis mis à l'échelle de la vue réelle
     * ([viewWidthPx]) — soit au plus 8·√2 ≈ 11,3 px de déplacement d'un coin en diagonale. Bornage
     * par axe, comme [SNAP]. Garde-fou indépendant de tout réglage de gain : une détection
     * aberrante (coin qui saute de 80 px) ne peut plus déplacer le cadre de plus d'un pas d'un
     * coup. Ne concerne que le ressort ; la zone de verrouillage « aimant » reste intacte.
     */
    private val MAX_STEP_PX_1440 = 8f

    /** Largeur de la vue en px : met le clamp anti-saut à l'échelle de l'écran (défaut = 1440). */
    @Volatile var viewWidthPx: Float = 1440f

    /** Quadri interpolé vers la détection courante, null si rien n'a jamais été vu. */
    fun onFrame(quad: FloatArray?, nowNs: Long) {
        if (quad == null) {
            if (lostNs < 0L) lostNs = nowNs
            return
        }
        if (prevDetValid) {
            val dt = (nowNs - lastDetectNs) / 1e9
            if (dt > 0.004 && dt < 0.5) {
                for (i in 0 until 8) {
                    // Vitesse RÉELLE de la détection (delta brut). Diviser par le gain de l'EMA
                    // surestimait la vitesse d'un facteur 1/gain (≈3,3× à l'arrêt) et faisait entrer
                    // en régime « mouvement » sur du simple bruit de détection.
                    val v = (quad[i] - prevDet[i]) / dt.toFloat()
                    vel[i] = (VEL_EMA_OLD * vel[i] + (1f - VEL_EMA_OLD) * v).coerceIn(-VEL_CLAMP, VEL_CLAMP)
                }
            }
        }
        updateGains()
        if (hasTarget) {
            for (i in 0 until 8) target[i] = gainEma * quad[i] + (1f - gainEma) * target[i]
        } else {
            quad.copyInto(target)
        }
        quad.copyInto(prevDet)
        prevDetValid = true
        hasTarget = true
        lostNs = -1L
        lastDetectNs = nowNs
    }

    /** Régime de lissage : hystérésis sur la vitesse moyenne des coins, gains interpolés. */
    private fun updateGains() {
        var speed = 0f
        for (i in 0 until 8) speed += kotlin.math.abs(vel[i])
        speed /= 8f
        if (!moving && speed > MOVE_ENTER) moving = true
        else if (moving && speed < MOVE_EXIT) moving = false
        val baseEma = if (moving) TARGET_EMA_MOVE else TARGET_EMA_REST
        val baseK = if (moving) SPRING_K_MOVE else SPRING_K_REST
        val kTarget = if (boost) BOOST_EMA else baseEma
        val kSpring = if (boost) BOOST_K else baseK
        gainEma += (kTarget - gainEma) * GAIN_SMOOTH
        gainK += (kSpring - gainK) * GAIN_SMOOTH
    }

    fun sample(nowNs: Long): Out? {
        if (!hasTarget) return null
        val dt = if (lastSampleNs == 0L) 1f / 120f else ((nowNs - lastSampleNs) / 1e9f).coerceIn(0.001f, 0.05f)
        lastSampleNs = nowNs
        // extrapolation bornée (désactivée : LEAD_MAX_S = 0)
        val lead = min(((nowNs - lastDetectNs) / 1e9f), LEAD_MAX_S)
        val px = FloatArray(8) { target[it] + vel[it] * lead }
        if (!dispInit) {
            px.copyInto(disp)
            for (i in 0 until 8) dispVel[i] = 0f
            dispInit = true
        } else {
            val k = gainK
            val c = 2f * sqrt(k)
            // Zone de verrouillage « aimant » : si tous les axes sont à moins de 8 px de la cible
            // et que le ressort bouge lentement, on colle exactement (plus de frémissement résiduel).
            val snap = if (boost) BOOST_SNAP else SNAP
            var closeAll = true
            for (i in 0 until 8) {
                if (kotlin.math.abs(px[i] - disp[i]) >= snap || kotlin.math.abs(dispVel[i]) >= 30f) { closeAll = false; break }
            }
            if (closeAll) {
                px.copyInto(disp)
                for (i in 0 until 8) dispVel[i] = 0f
            } else {
                // Clamp anti-saut : le cadre dessiné ne peut pas se déplacer de plus de
                // `step` px (à l'échelle de la vue) par pas de dessin, quel que soit le gain.
                val maxStep = MAX_STEP_PX_1440 * (viewWidthPx / 1440f)
                for (i in 0 until 8) {
                    val a = k * (px[i] - disp[i]) - c * dispVel[i]
                    dispVel[i] += a * dt
                    val from = disp[i]
                    val to = (from + dispVel[i] * dt).coerceIn(from - maxStep, from + maxStep)
                    // Anti-emballement : la vitesse du ressort suit le déplacement réellement
                    // effectué (sinon elle s'accumule tant que le clamp bride le mouvement).
                    dispVel[i] = (to - from) / dt
                    disp[i] = to
                }
            }
        }
        // fondu sur perte de détection
        var alpha = 1f
        if (lostNs >= 0L) {
            val held = 0.15f
            val fade = 0.25f
            val t = (nowNs - lostNs) / 1e9f
            alpha = when {
                t < held -> 1f
                t < held + fade -> 1f - (t - held) / fade
                else -> { reset(); return null }
            }
        }
        return Out(disp.copyOf(), alpha, lostNs < 0L)
    }

    fun reset() {
        hasTarget = false
        dispInit = false
        lostNs = -1L
        lastDetectNs = 0L
        lastSampleNs = 0L
        moving = false
        gainEma = TARGET_EMA_REST
        gainK = SPRING_K_REST
        boost = false
        prevDetValid = false
        target.fill(0f); vel.fill(0f); prevDet.fill(0f); disp.fill(0f); dispVel.fill(0f)
    }
}
