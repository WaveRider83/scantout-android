package com.ric.scantoutv5

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Source de rotation gyroscopique pour [OverlayTracker] : vecteur rotation (rad) accumulé entre
 * deux instants `elapsedRealtimeNanos`, exprimé dans le repère IMAGE BRUT (capteur). Retourne
 * null quand la fenêtre n'est pas couverte par les données (pas d'extrapolation possible).
 */
fun interface RotationSource {
    fun rotationBetween(fromNs: Long, toNs: Long): FloatArray?
}

/**
 * Applique une rotation (vecteur rotation, repère image brut) à un quad exprimé en px ÉCRAN.
 * L'implémentation réelle passe par `GyroProjector` (K·ΔR·K⁻¹ en px image, puis mapping vue) :
 * le tracker ne fait aucune géométrie, il ne fait que *demander* le quad projeté.
 */
fun interface QuadProjector {
    fun project(quadScreen: FloatArray, rvRaw: FloatArray): FloatArray?
}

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

    // --- Couche gyro (P1) -----------------------------------------------------------------------
    // La gyro **rattrape le présent**, elle n'extrapole jamais : LEAD_MAX_S reste 0 et la rotation
    // est appliquée entre l'instant de PRISE DE VUE (imageNs) et maintenant, jamais au-delà.
    /** Source de rotation ; null ⇒ comportement strictement identique à avant P1. */
    @Volatile var rotationSource: RotationSource? = null
    /** Projecteur K·ΔR·K⁻¹ ; null ⇒ pas de projection. */
    @Volatile var projector: QuadProjector? = null
    /**
     * Horizon de crédit de la gyro (s) : au-delà, la rotation mesurée n'est plus appliquée. Le
     * biais et les translations non couvertes par la rotation pure font croître l'erreur avec le
     * temps ; 150 ms est la borne validée par le plan (M. §1.1).
     */
    private val T_MAX_S = 0.150f
    /** Fondu de sortie (s) : la projection s'éteint progressivement sur les 40 dernières ms. */
    private val ROT_FADE_S = 0.040f
    /** Constante de temps du lissage du résidu réinjecté au recalage (s). */
    private val RESID_TAU_S = 0.040f
    /** Résidu réinjecté (px écran), par axe et par coin. */
    private val residual = FloatArray(8)

    // Garde d'outlier (§1.2) : ne s'active QUE si la gyro projette (sinon le comportement
    // historique est conservé à l'identique — aucun seuil existant n'est retouché).
    private val errHist = FloatArray(10)
    private var errN = 0
    private var errIdx = 0
    private var rejectStreak = 0

    /** Quadri interpolé vers la détection courante, null si rien n'a jamais été vu. */
    fun onFrame(quad: FloatArray?, nowNs: Long) {
        if (quad == null) {
            if (lostNs < 0L) lostNs = nowNs
            return
        }
        val gyroOn = rotationSource != null && projector != null
        var predicted: FloatArray? = null
        if (gyroOn && hasTarget) {
            // Position que la gyro PRÉDIT à l'instant de cette image (repère de comparaison).
            val dtS = (nowNs - lastDetectNs) / 1e9f
            if (dtS > 0f && dtS <= T_MAX_S) {
                val rv = rotationSource?.rotationBetween(lastDetectNs, nowNs)
                if (rv != null) predicted = projector?.project(target, rv)
            }
            val err = residualError(quad, predicted ?: target)
            if (!plausible(err)) {
                // Mesure qui contredit la prédiction gyro : on la REJETTE (cadre non mis à jour).
                // Anti-blocage : après 8 rejets consécutifs on accepte (la mesure redevient maître).
                if (++rejectStreak < 8) return
            }
            rejectStreak = 0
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
        // Résidu réinjecté : le cadre reste LÀ OÙ la gyro le prédisait (aucune marche d'escalier au
        // recalage) puis rejoint la mesure avec τ = 40 ms. `residual` est donc l'écart entre la
        // prédiction et la nouvelle cible, appliqué par-dessus la cible avant le ressort.
        if (gyroOn && predicted != null) {
            val maxResid = 0.05f * viewWidthPx
            for (i in 0 until 8) {
                residual[i] = (predicted[i] - target[i]).coerceIn(-maxResid, maxResid)
            }
        }
    }

    /**
     * Cible du ressort à l'instant [nowNs] : détection lissée, éventuellement **projetée** par la
     * rotation gyro accumulée depuis l'instant de prise de vue de l'ancre.
     *
     * Bornes : amplitude plafonnée à [T_MAX_S] (au-delà, la rotation n'est plus appliquée du tout)
     * et fondu de sortie sur les [ROT_FADE_S] dernières ms pour éviter une marche d'escalier quand
     * la gyro cesse d'être crédible. Renvoie une **copie** (l'appelant la modifie).
     */
    private fun rotatedTarget(nowNs: Long): FloatArray {
        val base = FloatArray(8) { target[it] }
        val src = rotationSource ?: return base
        val proj = projector ?: return base
        if (!hasTarget || lastDetectNs == 0L) return base
        val dtS = (nowNs - lastDetectNs) / 1e9f
        if (dtS <= 0f) return base
        if (dtS >= T_MAX_S) return base          // horizon gyro dépassé : on ne projette plus
        val w = if (dtS > T_MAX_S - ROT_FADE_S) (T_MAX_S - dtS) / ROT_FADE_S else 1f
        val toNs = lastDetectNs + (dtS * 1e9f).toLong()
        val rv = src.rotationBetween(lastDetectNs, toNs) ?: return base
        if (w < 0.999f) {
            rv[0] *= w; rv[1] *= w; rv[2] *= w
        }
        return proj.project(base, rv) ?: base
    }

    /** Écart max (px) entre la mesure et la position prédite. */
    private fun residualError(quad: FloatArray, ref: FloatArray): Float {
        var m = 0f
        for (c in 0 until 4) {
            val d = kotlin.math.hypot(quad[c * 2] - ref[c * 2], quad[c * 2 + 1] - ref[c * 2 + 1])
            if (d > m) m = d
        }
        return m
    }

    /**
     * Garde d'outlier (§1.2) : une mesure est plausible si son écart à la prédiction reste sous
     * 2,5× la médiane des 10 dernières frames acceptées (+2 px de plancher, sinon la médiane d'un
     * cadre parfaitement immobile rejetterait le moindre mouvement réel). Sans historique (moins
     * de 5 frames), tout est accepté et sert à construire la référence.
     */
    private fun plausible(err: Float): Boolean {
        if (errN < 5) { pushErr(err); return true }
        val s = FloatArray(errN) { errHist[it] }
        s.sort()
        val med = s[errN / 2]
        if (err <= 2.5f * med + 2f) { pushErr(err); return true }
        return false
    }

    private fun pushErr(err: Float) {
        errHist[errIdx] = err
        errIdx = (errIdx + 1) % errHist.size
        if (errN < errHist.size) errN++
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
        // Cible = détection lissée + rotation gyro accumulée depuis l'instant de PRISE DE VUE.
        val px = rotatedTarget(nowNs)
        if (lead > 0f) for (i in 0 until 8) px[i] += vel[i] * lead
        // Résidu de recalage : décroît vers zéro avec τ = 40 ms (le cadre rejoint sa vraie place
        // sans marche d'escalier).
        if (residual.any { it != 0f }) {
            val decay = exp(-dt / RESID_TAU_S)
            if (decay < 0.002f) residual.fill(0f)
            for (i in 0 until 8) {
                px[i] += residual[i]
                residual[i] *= decay
            }
        }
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
        residual.fill(0f); errHist.fill(0f); errN = 0; errIdx = 0; rejectStreak = 0
        target.fill(0f); vel.fill(0f); prevDet.fill(0f); disp.fill(0f); dispVel.fill(0f)
    }
}
