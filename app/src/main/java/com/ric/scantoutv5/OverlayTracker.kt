package com.ric.scantoutv5

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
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
    /**
     * État d'AFFICHAGE du tracker (P2) — distinct de [DocLockState] (confiance de MESURE, propriété
     * du détecteur). Ne jamais fusionner les deux : l'un décrit ce que l'on croit du document,
     * l'autre ce que l'on montre à l'utilisateur.
     *
     * - [LOCKED] : une mesure fraîche pilote le cadre.
     * - [COASTING] : aucune mesure depuis moins de [COAST_MS], la gyro porte le cadre — opacité pleine.
     * - [LOST] : aucune mesure au-delà de [COAST_MS] — correction GELÉE, opacité 60 % + indicateur.
     * - RESET : aucune mesure depuis [RESET_S] ⇒ plus rien n'est dessiné (`sample` renvoie null).
     */
    enum class State { LOCKED, COASTING, LOST }

    class Out(
        val x: FloatArray,
        val alpha: Float,
        val active: Boolean,
        val state: State = State.LOCKED,
        /** P5.1 : cadre GELÉ par un appui long — dessiné fixe, indicateur dédié côté UI. */
        val frozen: Boolean = false
    )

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

    // --- Gel de l'overlay (P5.1, appui long ~450 ms sur le quad) --------------------------------
    // Le gel est une fonction d'A/B, pas une perte de mesure : il ne doit donc JAMAIS être effacé,
    // ni par le RESET à 3 s, ni par un saut de détection. Tant qu'il est armé :
    //  - on continue d'ACCEPTER les mesures (la cible et le résidu sont à jour) mais le ressort
    //    d'affichage ne bouge plus et sa vitesse est annulée ⇒ au dégel, le cadre rejoint la mesure
    //    par un mouvement continu, sans saut ;
    //  - le compteur de perte (`lostNs`) est remis à zéro à chaque passe ⇒ l'état affiché reste
    //    LOCKED et la grâce de 3 s repart au dégel.
    @Volatile var frozen = false

    // --- Zone morte à hystérésis (P2.2) ---------------------------------------------------------
    // Remplace le `SNAP = 8 px` dur, qui n'avait aucune hystérésis : au seuil, il faisait osciller
    // le cadre entre « collé » et « libre » — un chattering visuellement pire que le jitter qu'il
    // corrigeait. Deux seuils, exprimés par axe en px pour une vue de 1440 px de large :
    //  - on n'ENTRE en mouvement que si l'écart dépasse [DEADZONE_ENTER_PX] (10 px) ;
    //  - on ne se REPOSE (collage exact sur la cible) qu'en dessous de [DEADZONE_EXIT_PX] (4 px).
    // Entre les deux, l'état est retenu : un bruit de détection de ±3 px ne fait donc plus bouger
    // le cadre du tout. Le mode rattrapage et le boost contournent la zone morte (voir sample()).
    private val DEADZONE_ENTER_PX = 10f
    private val DEADZONE_EXIT_PX = 4f
    /** true = le cadre suit la mesure ; false = cadre posé (zone morte). */
    private var following = false

    // --- Mode rattrapage (P2.3) -----------------------------------------------------------------
    // Objectif : l'aimant ne doit pas devenir un boulet dès qu'on pan. Un écart de mesure supérieur
    // à [CATCHUP_FRAC] de la diagonale de la vue, tenu pendant [CATCHUP_HOLD_S], double ω (⇒ k ×4,
    // amortissement c = 2√k recalculé) et contourne la zone morte pendant [CATCHUP_BOOST_S].
    // Indépendant de [boost], qui garde sa sémantique « tel droit + objet centré ».
    private val CATCHUP_FRAC = 0.08f
    private val CATCHUP_HOLD_S = 0.100f
    private val CATCHUP_BOOST_S = 0.300f
    private var catchUpSinceNs = -1L
    private var catchUpUntilNs = 0L

    // --- Machine à états d'affichage (P2.1) ------------------------------------------------------
    /** Aucune mesure pendant [COAST_MS] ⇒ COASTING (gyro seule). */
    private val COAST_MS = 0.150f
    /** Aucune mesure pendant [RESET_S] ⇒ RESET, overlay effacé (palier décidé par Ric). */
    private val RESET_S = 3.0f
    /** Opacité de l'état LOST (correction gelée + indicateur). */
    private val LOST_ALPHA = 0.6f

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

    /** Hauteur de la vue en px : sert uniquement à la diagonale du mode rattrapage (P2.3). */
    @Volatile var viewHeightPx: Float = 1440f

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

    /**
     * Quadri interpolé vers la détection courante, null si rien n'a jamais été vu.
     *
     * @param cornerConf confiance par coin (P3) de CETTE mesure, même ordre que [quad] ; null ou
     *   tableau de zéros = inconnue (poids neutres). N'est utilisée que si [rigidPrior] est actif.
     */
    fun onFrame(quad: FloatArray?, nowNs: Long, cornerConf: FloatArray? = null) {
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
        updateTarget(quad, cornerConf)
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

    // --- Prior de forme rigide (P3) --------------------------------------------------------------
    /**
     * Prior de forme rigide, **derrière le flag Settings `overlay_rigid_prior`** (OFF par défaut :
     * le comportement est alors strictement celui d'avant P3, ce que vérifient
     * `OverlayTrackerTest` et `OverlayTrackerRigidTest."flag off - la confiance transmise est ignoree"`.
     *
     * Le tracker historique traite les 8 coordonnées comme huit axes indépendants : chaque coin
     * « respire » avec son propre bruit de contour, et l'œil lit ce frémissement comme un cadre
     * instable. Avec le flag ON, la mesure est décomposée en POSE (centre, angle, échelle — 4 DDL,
     * qui suivent la main) et en FORME canonique (4 DDL restants : rapport de côtés, cisaillement,
     * perspective). La cible rendue au ressort est recomposée depuis la pose filtrée et la forme
     * apprise : les coins cessent d'être indépendants, sans être figés sur un rectangle parfait
     * (un document bombé ou vu en perspective reste exprimable — c'est le risque assumé de P3).
     *
     * Poids par coin : la mise à jour de FORME est pondérée par la confiance de coin transmise avec
     * la mesure ([DocFrame.conf]). Coin bien contraint ⇒ suit la mesure ; coin faible/occulté ⇒
     * tiré vers la prédiction rigide (poids plancher [CONF_MIN_W], jamais zéro, sinon un coin
     * durablement occulté gèlerait définitivement la forme).
     */
    @Volatile var rigidPrior = false
        /**
         * Couper le flag repart d'une forme NEUVE : sans cela, une réactivation repartirait de la
         * forme apprise pendant la session précédente au lieu de se recaler sur la mesure courante.
         * Écrit depuis le thread UI (recomposition) comme [onFrame]/[sample] : pas de course.
         */
        set(value) {
            if (!value) rigidInit = false
            field = value
        }

    private val rigidShape = FloatArray(8)
    private val rigidPose = FloatArray(4)
    private val measShape = FloatArray(8)
    private val measPose = FloatArray(4)
    private val confW = FloatArray(4) { 1f }
    private var rigidInit = false

    /** Constante de temps de la forme (par mesure) : lente, c'est elle qui « rigidifie ». */
    private val SHAPE_EMA = 0.15f
    /** Poids plancher d'un coin à confiance nulle (la forme n'est jamais totalement gelée). */
    private val CONF_MIN_W = 0.10f

    /**
     * Mise à jour de la CIBLE depuis la mesure [quad] et, si connue, la confiance par coin.
     * Flag OFF ⇒ EMA par axe historique ; flag ON ⇒ recomposition pose/forme (voir [rigidPrior]).
     */
    private fun updateTarget(quad: FloatArray, cornerConf: FloatArray?) {
        if (!rigidPrior) {
            if (hasTarget) {
                for (i in 0 until 8) target[i] = gainEma * quad[i] + (1f - gainEma) * target[i]
            } else {
                quad.copyInto(target)
            }
            return
        }
        QuadPose.pose(quad, measPose)
        QuadPose.shape(quad, measPose, measShape)
        if (!rigidInit || !hasTarget) {
            measShape.copyInto(rigidShape)
            measPose.copyInto(rigidPose)
            rigidInit = true
            QuadPose.compose(rigidShape, rigidPose, target)
            return
        }
        // Pose : même gain adaptatif que l'ancien EMA par axe (nerveux en mouvement, amorti à
        // l'arrêt) ; en boost (tel droit + objet centré) la pose se recale d'un coup.
        QuadPose.blendPose(rigidPose, measPose, if (boost) BOOST_EMA else gainEma, rigidPose)
        // Forme : lente et pondérée par coin. Le boost ne l'accélère PAS : son rôle (aimanter le
        // cadre) est un rôle de POSE ; une forme qui suit la mesure à 50 % par frame pendant que
        // l'utilisateur tient le téléphone droit réintroduirait exactement le frémissement que le
        // prior doit supprimer (mesuré : 2,8× plus de respiration de forme qu'avec 0,15).
        confWeights(cornerConf)
        for (i in 0 until 4) {
            val w = SHAPE_EMA * confW[i]
            for (k in 0 until 2) {
                val idx = i * 2 + k
                rigidShape[idx] += w * (measShape[idx] - rigidShape[idx])
            }
        }
        QuadPose.compose(rigidShape, rigidPose, target)
    }

    /**
     * Poids par coin ∈ [[CONF_MIN_W], 1]. Une confiance INCONNUE (null, ou tableau de zéros — la
     * sémantique de [DocFrame.conf]) vaut neutre : tous les coins à 1, sinon un producteur muet
     * (ML Kit) gèlerait la forme.
     */
    private fun confWeights(conf: FloatArray?) {
        val unknown = conf == null || conf.size < 4 ||
            (conf[0] <= 0f && conf[1] <= 0f && conf[2] <= 0f && conf[3] <= 0f)
        if (unknown) {
            confW.fill(1f)
            return
        }
        for (i in 0 until 4) confW[i] = CONF_MIN_W + (1f - CONF_MIN_W) * conf[i].coerceIn(0f, 1f)
    }

    /**
     * Instantané de la cible (géométrie LISSÉE, avant le ressort d'affichage). Exposé `internal`
     * pour les tests : c'est la sortie du filtre de forme (P3) qu'ils doivent mesurer, le ressort
     * d'affichage et sa zone morte étant déjà couverts par les tests P2.
     */
    internal fun targetSnapshot(out: FloatArray) {
        target.copyInto(out)
    }

    fun sample(nowNs: Long): Out? {
        if (!hasTarget) return null
        // Gel (P5.1) : cadre immobile, état LOCKED, opacité pleine. Aucune mesure perdue pendant le
        // gel ne peut donc effacer l'overlay (sinon l'A/B perdrait sa référence).
        if (frozen) {
            if (!dispInit) return null
            lastSampleNs = nowNs
            lostNs = -1L
            for (i in 0 until 8) dispVel[i] = 0f
            return Out(disp.copyOf(), 1f, true, State.LOCKED, true)
        }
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
        // --- Machine à états d'AFFICHAGE (P2.1) --------------------------------------------------
        // Les transitions ne lisent QUE `lostNs`, posé par onFrame(null) sur signal du détecteur :
        // ni la gyro, ni l'aimant, ni une projection ne peuvent réarmer ce compteur — c'est
        // exactement ce que vérifie OverlayTrackerStateTest (pas de reset prématuré à 2 s de gyro
        // en mouvement, reset seulement à 3 s sur absence de MESURE).
        val state: State
        var alpha = 1f
        if (lostNs >= 0L) {
            val t = (nowNs - lostNs) / 1e9f
            when {
                t < COAST_MS -> state = State.COASTING
                t < RESET_S -> { state = State.LOST; alpha = LOST_ALPHA }
                else -> { reset(); return null }   // RESET : effacement (palier 3 s, décision Ric)
            }
        } else {
            state = State.LOCKED
        }
        if (!dispInit) {
            px.copyInto(disp)
            for (i in 0 until 8) dispVel[i] = 0f
            dispInit = true
            following = false
        } else if (state == State.LOST) {
            // COASTING écoulé : correction GELÉE. Plus de ressort, plus de rotation (la gyro est de
            // toute façon bornée à 150 ms) : le cadre reste où il est, à 60 % d'opacité, jusqu'au
            // RESET à 3 s. L'aimant ne peut donc plus rien « tirer » après la perte de mesure.
            for (i in 0 until 8) dispVel[i] = 0f
        } else {
            onSampleSpring(px, nowNs, dt)
        }
        return Out(disp.copyOf(), alpha, lostNs < 0L, state)
    }

    /**
     * Un pas de ressort d'affichage, avec la zone morte à hystérésis (P2.2) et le mode rattrapage
     * (P2.3). Isolé de [sample] pour que la machine à états reste lisible.
     */
    private fun onSampleSpring(px: FloatArray, nowNs: Long, dt: Float) {
        var err = 0f
        for (i in 0 until 8) {
            val d = abs(px[i] - disp[i])
            if (d > err) err = d
        }
        // Mode rattrapage : écart > 8 % de la diagonale tenu > 100 ms ⇒ ω doublé pendant 300 ms.
        val diag = hypot(viewWidthPx, viewHeightPx)
        if (err > CATCHUP_FRAC * diag) {
            if (catchUpSinceNs < 0L) catchUpSinceNs = nowNs
            else if ((nowNs - catchUpSinceNs) / 1e9f >= CATCHUP_HOLD_S) catchUpUntilNs = nowNs + (CATCHUP_BOOST_S * 1e9f).toLong()
        } else {
            catchUpSinceNs = -1L
        }
        val catchingUp = nowNs < catchUpUntilNs
        // Le boost « tel droit + objet centré » garde son hystérésis historique (14 px) ; le mode
        // rattrapage contourne purement et simplement la zone morte.
        val enterPx = if (boost) 0f else DEADZONE_ENTER_PX
        val exitPx = if (boost) BOOST_SNAP else DEADZONE_EXIT_PX
        if (catchingUp) {
            following = true
        } else if (!following && err > enterPx) {
            following = true
        }
        var slowVel = true
        for (i in 0 until 8) if (abs(dispVel[i]) >= 30f) { slowVel = false; break }
        if (following && !catchingUp && err < exitPx && slowVel) {
            // Zone morte : on colle exactement sur la cible puis on se repose (état retenu tant
            // que l'écart ne repasse pas au-dessus du seuil d'entrée).
            px.copyInto(disp)
            for (i in 0 until 8) dispVel[i] = 0f
            following = false
            return
        }
        if (!following) return   // cadre posé : aucun mouvement, aucune dérive
        val k = gainK * (if (catchingUp) 4f else 1f)   // ω doublé ⇔ k ×4
        val c = 2f * sqrt(k)
        // Clamp anti-saut : le cadre dessiné ne peut pas se déplacer de plus de
        // `step` px (à l'échelle de la vue) par pas de dessin, quel que soit le gain.
        val maxStep = MAX_STEP_PX_1440 * (viewWidthPx / 1440f)
        for (i in 0 until 8) {
            val a = k * (px[i] - disp[i]) - c * dispVel[i]
            dispVel[i] += a * dt
            val from = disp[i]
            val to = (from + dispVel[i] * dt).coerceIn(from - maxStep, from + maxStep)
            // Anti-emballement : la vitesse du ressort suit le déplacement réellement effectué.
            dispVel[i] = (to - from) / dt
            disp[i] = to
        }
    }

    /**
     * Double tap (P2.4) : « repart du quad affiché ». Force l'état LOCKED, ANNULE la correction en
     * cours (vitesse de ressort, résidu de recalage, historique d'outliers) **sans** perdre la
     * position affichée : le cadre reste exactement là où l'utilisateur l'a tapé, et la zone morte
     * le maintient immobile au lieu de le laisser courir vers une mesure retardée.
     */
    fun resync() {
        if (!hasTarget) return
        // La cible EST le quad affiché : sinon la mesure précédente (éventuellement à des dizaines
        // de px) continuerait de tirer le cadre juste après le geste — exactement le défaut §9.6.
        disp.copyInto(target)
        // Prior rigide (P3) : la forme ET la pose apprises repartent du quad affiché, sinon la
        // prochaine mesure serait recomposée depuis une forme/pose antérieure au geste.
        if (rigidPrior) {
            QuadPose.pose(disp, rigidPose)
            QuadPose.shape(disp, rigidPose, rigidShape)
            rigidInit = true
        }
        for (i in 0 until 8) dispVel[i] = 0f
        vel.fill(0f)
        prevDetValid = false
        residual.fill(0f)
        errHist.fill(0f); errN = 0; errIdx = 0; rejectStreak = 0
        lostNs = -1L               // force LOCKED
        lastSampleNs = 0L
        lastDetectNs = 0L          // aucun crédit gyro tant qu'une nouvelle mesure n'est pas arrivée
        following = false          // cadre posé : aucun mouvement tant que la mesure ne bouge pas
        catchUpSinceNs = -1L
        catchUpUntilNs = 0L
    }

    fun reset() {
        hasTarget = false
        dispInit = false
        lostNs = -1L
        lastDetectNs = 0L
        lastSampleNs = 0L
        following = false
        catchUpSinceNs = -1L
        catchUpUntilNs = 0L
        moving = false
        gainEma = TARGET_EMA_REST
        gainK = SPRING_K_REST
        boost = false
        prevDetValid = false
        residual.fill(0f); errHist.fill(0f); errN = 0; errIdx = 0; rejectStreak = 0
        rigidInit = false; rigidShape.fill(0f); rigidPose.fill(0f); confW.fill(1f)
        target.fill(0f); vel.fill(0f); prevDet.fill(0f); disp.fill(0f); dispVel.fill(0f)
    }
}
