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

    /**
     * Transitions de CIBLE consommables une fois, pour l'haptique côté UI (P7). Aucun événement en
     * régime permanent : seul un CHANGEMENT est signalé, jamais le suivi ordinaire.
     * - [TARGET_LOST] : plus aucune mesure (signal `onFrame(null)`) — le cadre part en COASTING ;
     * - [TARGET_REGAINED] : une mesure revient APRÈS une perte (re-verrouillage) ;
     * - [TARGET_SWITCHED] : la mesure bascule sur un AUTRE objet (saut de la majorité des coins).
     *
     * Une acquisition initiale (aucune cible avant, démarrage ou après un RESET) n'émet rien : ce
     * n'est pas une transition, et un tic au premier cadre serait du bruit.
     */
    enum class Event { NONE, TARGET_LOST, TARGET_REGAINED, TARGET_SWITCHED }

    /** Événement en attente (un seul à la fois : le plus ancien non consommé est conservé). */
    private var pendingEvent = Event.NONE

    /** Vrai dès la première cible vue : distingue un re-verrouillage d'une acquisition initiale. */
    private var everHadTarget = false

    private fun postEvent(e: Event) {
        if (pendingEvent == Event.NONE) pendingEvent = e
    }

    /** Consomme l'événement de transition en attente. À appeler sur le thread UI, une fois par image. */
    fun takeEvent(): Event {
        val e = pendingEvent
        pendingEvent = Event.NONE
        return e
    }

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
    private val TARGET_EMA_MOVE = 0.92f // en mouvement : la cible colle à la détection
    private val SPRING_K_REST = 140f
    private val SPRING_K_MOVE = 400f
    private val MOVE_ENTER = 250f       // px/s : entrée en régime « mouvement »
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
    private val BOOST_EMA = 0.94f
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

    // --- Prédiction Kalman par coin (P6) --------------------------------------------------------
    /**
     * Latence connue entre la PRISE DE VUE de l'image mesurée et le moment où l'utilisateur voit
     * les pixels correspondants. Mesurée au logcat `ScantoutDoc` sur S25 : `img->an` ≈ 95 ms et
     * `image->draw` ≈ 160-175 ms ⇒ ~150 ms par défaut.
     *
     * L'overlay dessine la position **prédite** à cet horizon (plus l'âge réel de la mesure, qui
     * est déjà dans l'horodatage `imageNs`). 0 ⇒ plus aucune avance au-delà de l'âge de la mesure
     * (comportement minimal, utile pour mesurer l'effet sur device sans rebuild).
     *
     * La prédiction ne touche QUE la géométrie affichée : ni [State], ni la confiance, ni la
     * logique de verrouillage (propriété du détecteur) ne la lisent.
     */
    @Volatile var predictionLatencyMs: Float = 150f

    /**
     * État d'un coin pour le filtre à vitesse constante : position + vitesse, avec la covariance
     * 2×2 (position/vitesse) de chaque axe. Séparé par axe (x et y indépendants).
     */
    private class CornerFilter {
        var x = 0f; var y = 0f
        var vx = 0f; var vy = 0f
        var pxx = 0f; var pxv = 0f; var pvv = 0f
        var pyy = 0f; var pyv = 0f; var pwv = 0f
        var tNs = 0L
        var init = false
        /** Nombre de mesures reçues depuis l'amorçage (voir [KF_SETTLE_FRAMES]). */
        var n = 0
    }

    private val kf = Array(4) { CornerFilter() }

    /** Bruit de mesure d'un coin (px²) : σ ≈ 3 px de contour après lissage détecteur. */
    private val KF_MEAS_VAR = 9f
    /**
     * Bruit d'accélération du modèle CV (px²/s³). Réglé par simulation hors device
     * (`/tmp/kf_sim.py`) : à 400 px/s et σ=3 px, q=400 donne une erreur de prédiction de 1,5 px
     * contre 60 px sans prédiction, avec 1,9 px d'écart-type de sortie à l'arrêt. Monter q =
     * rattrapage plus nerveux mais plus bruyant ; le baisser = plus lisse mais en retard.
     */
    private val KF_ACCEL_VAR = 400f
    /** Variance initiale de vitesse (σ = 200 px/s) : le premier mouvement est attrapé sans traîner. */
    private val KF_VEL_VAR0 = 40_000f
    /** Constante de temps de décroissance de la vitesse quand aucune mesure n'arrive (COASTING). */
    private val KF_COAST_TAU_S = 0.250f
    /** Âge de mesure au-delà duquel la décroissance de vitesse s'applique (≈ 4 frames à 30 fps). */
    private val COAST_DAMP_START_S = 0.120f
    /** Horizon de prédiction maximal (s) : borne dure anti-emballement. */
    private val PRED_MAX_HORIZON_S = 0.500f
    /** En dessous de cette vitesse de coin (px/s), aucune prédiction : c'est du bruit. */
    private val PRED_VEL_MIN = 150f
    /** Au-dessus, prédiction pleine (rampe linéaire entre les deux : pas de saut visible). */
    private val PRED_VEL_FULL = 350f
    /** Plafond du décalage prédit, en fraction de la largeur de la vue (144 px sur 1440). */
    private val PRED_MAX_FRAC = 0.10f
    /**
     * Mesures d'amorçage pendant lesquelles la VITESSE reste à zéro : au tout début (ou après un
     * re-verrouillage), une seule mesure ne dit rien de la vitesse, et une marche de détection de
     * 30 px serait sinon extrapolée comme un mouvement de 750 px/s. Le filtre n'estime la vitesse
     * qu'une fois la position posée (≈ 3 frames à 30 fps = 100 ms).
     */
    private val KF_SETTLE_FRAMES = 3
    /**
     * Écart de mesure (px, par axe) au-delà duquel on considère un CHANGEMENT DE CIBLE (re-détection
     * sur un autre objet, sortie de cadre) et non un mouvement : la vitesse est remise à zéro plutôt
     * que d'extrapoler un saut. 80 px ≈ 2 400 px/s à 30 fps, au-delà de la vitesse réelle d'un
     * cadrage à la main.
     */
    private val KF_JUMP_RESET_PX = 80f

    /** Anti-rebond d'une bascule de cible : au plus un tic par [SWITCH_COOLDOWN_NS]. */
    private val SWITCH_COOLDOWN_NS = 400_000_000L
    private var lastSwitchNs = 0L

    /** Réinitialise le filtre : la prochaine mesure le ré-amorce (aucune vitesse héritée). */
    private fun kfReset() {
        for (c in kf) { c.init = false; c.vx = 0f; c.vy = 0f; c.tNs = 0L; c.n = 0 }
    }

    /** Propagation du modèle CV de [c] jusqu'à [toNs], avec covariance. */
    private fun kfPredict(c: CornerFilter, toNs: Long, damp: Boolean) {
        if (!c.init) return
        var dt = (toNs - c.tNs) / 1e9f
        if (dt <= 0f) return
        if (dt > 0.5f) dt = 0.5f
        val d2 = dt * dt
        val q = KF_ACCEL_VAR
        c.x += c.vx * dt
        c.y += c.vy * dt
        c.pxx += 2f * dt * c.pxv + d2 * c.pvv + q * d2 * dt / 3f
        c.pxv += dt * c.pvv + q * d2 / 2f
        c.pvv += q * dt
        c.pyy += 2f * dt * c.pyv + d2 * c.pwv + q * d2 * dt / 3f
        c.pyv += dt * c.pwv + q * d2 / 2f
        c.pwv += q * dt
        if (damp) {
            val decay = exp(-dt / KF_COAST_TAU_S)
            c.vx *= decay
            c.vy *= decay
        }
        c.tNs = toNs
    }

    /** Correction du filtre sur un axe : position seule pendant l'amorçage, puis position+vitesse. */
    private fun kfCorrect(f: CornerFilter, z: Float, positionOnly: Boolean, xAxis: Boolean) {
        val pPos = if (xAxis) f.pxx else f.pyy
        val s = pPos + KF_MEAS_VAR
        if (s <= 0f) return
        val k1 = pPos / s
        val inn = z - (if (xAxis) f.x else f.y)
        if (xAxis) f.x += k1 * inn else f.y += k1 * inn
        if (positionOnly) {
            // Amorçage : la position se pose, la vitesse reste nulle (une seule mesure ne dit rien
            // du mouvement — et une marche de détection ne doit pas être extrapolée).
            if (xAxis) { f.vx = 0f; f.pxv = 0f; f.pxx = pPos * (1f - k1) }
            else { f.vy = 0f; f.pyv = 0f; f.pyy = pPos * (1f - k1) }
            return
        }
        val pVel = if (xAxis) f.pxv else f.pyv
        val k2 = pVel / s
        val opxv = pVel
        if (xAxis) {
            f.vx += k2 * inn
            f.pxx = pPos * (1f - k1)
            f.pxv = opxv * (1f - k1)
            f.pvv = (f.pvv - k2 * opxv).coerceAtLeast(1e-3f)
        } else {
            f.vy += k2 * inn
            f.pyy = pPos * (1f - k1)
            f.pyv = opxv * (1f - k1)
            f.pwv = (f.pwv - k2 * opxv).coerceAtLeast(1e-3f)
        }
    }

    /** (Ré)amorce le filtre d'un coin sur la mesure [zx],[zy] : vitesse nulle, covariance large. */
    private fun kfSeed(f: CornerFilter, zx: Float, zy: Float, nowNs: Long) {
        f.x = zx; f.y = zy
        f.vx = 0f; f.vy = 0f
        f.pxx = KF_MEAS_VAR; f.pxv = 0f; f.pvv = KF_VEL_VAR0
        f.pyy = KF_MEAS_VAR; f.pyv = 0f; f.pwv = KF_VEL_VAR0
        f.tNs = nowNs
        f.init = true
        f.n = 1
    }

    /** Correction du filtre par la mesure [quad] (px écran), horodatée [nowNs] (prise de vue). */
    private fun kfUpdate(quad: FloatArray, nowNs: Long) {
        var jumps = 0
        var inited = 0
        for (k in 0 until 4) {
            val f = kf[k]
            if (f.init) inited++
            val zx = quad[k * 2]
            val zy = quad[k * 2 + 1]
            if (!f.init) {
                kfSeed(f, zx, zy, nowNs)
                continue
            }
            kfPredict(f, nowNs, damp = false)
            // Saut de mesure = changement de cible (re-détection sur un autre objet), pas un
            // mouvement : on ré-amorce au lieu d'extrapoler le saut.
            if (abs(zx - f.x) > KF_JUMP_RESET_PX || abs(zy - f.y) > KF_JUMP_RESET_PX) {
                kfSeed(f, zx, zy, nowNs)
                jumps++
                continue
            }
            val settling = f.n < KF_SETTLE_FRAMES
            kfCorrect(f, zx, settling, xAxis = true)
            kfCorrect(f, zy, settling, xAxis = false)
            f.n++
        }
        // P7 : bascule de cible = la MAJORITÉ des coins saute en même temps (un coin isolé qui
        // saute est du bruit de contour, pas un changement de document). Un tic par bascule.
        if (jumps >= 3 && inited >= 3 && nowNs - lastSwitchNs > SWITCH_COOLDOWN_NS) {
            lastSwitchNs = nowNs
            postEvent(Event.TARGET_SWITCHED)
        }
    }

    /**
     * Ajoute au quad d'affichage [px] le décalage PRÉDIT par le filtre.
     *
     * Horizon = âge de la mesure (`nowNs − lastDetectNs`, l'image décrit le passé) + [predictionLatencyMs].
     * En COASTING (plus de mesure), la vitesse décroît avec τ = [KF_COAST_TAU_S] : le cadre continue
     * d'interpoler au lieu de rester figé, puis s'immobilise — il ne file pas à vitesse constante.
     */
    private fun applyPrediction(px: FloatArray, nowNs: Long) {
        if (!hasTarget || lastDetectNs == 0L) return
        val ageS = (nowNs - lastDetectNs) / 1e9f
        var h = ageS + predictionLatencyMs / 1000f
        if (h <= 0f) return
        if (h > PRED_MAX_HORIZON_S) h = PRED_MAX_HORIZON_S
        // Intégrale de exp(-t/τ) sur l'horizon : l'avance sature au lieu de croître sans fin.
        val heff = if (ageS > COAST_DAMP_START_S) KF_COAST_TAU_S * (1f - exp(-h / KF_COAST_TAU_S)) else h
        val maxLead = PRED_MAX_FRAC * viewWidthPx
        for (k in 0 until 4) {
            val f = kf[k]
            if (!f.init) continue
            val speed = hypot(f.vx, f.vy)
            val w = ((speed - PRED_VEL_MIN) / (PRED_VEL_FULL - PRED_VEL_MIN)).coerceIn(0f, 1f)
            if (w <= 0f) continue
            val i = k * 2
            px[i] += (w * f.vx * heff).coerceIn(-maxLead, maxLead)
            px[i + 1] += (w * f.vy * heff).coerceIn(-maxLead, maxLead)
        }
    }

    // --- Feed-forward gyro (P7) -----------------------------------------------------------------
    // Le filtre Kalman de [CornerFilter] est un modèle CV par axe SANS entrée de contrôle : ajouter
    // une entrée u proprement exigerait la jacobienne de la projection (non linéaire) dans la
    // covariance. Conformément à la consigne, on NE touche donc PAS au filtre : la rotation mesurée
    // entre comme **correction angulaire additive sur la géométrie affichée**.
    //
    // Ce que la couche gyro existante (P1, voir [rotatedTarget]) couvre déjà : la rotation MESURÉE
    // jusqu'à [T_MAX_S] en arrière du recalage. Ce qui manque, et que P6 ne comble qu'en ligne
    // droite (vitesse = tangente au dernier point mesuré) : la portion d'horizon située APRÈS ce
    // crédit — en pratique toute la latence d'affichage [predictionLatencyMs]. On extrapole donc la
    // vitesse angulaire mesurée sur la fenêtre récente ([FF_RATE_WINDOW_S]) sur cet horizon restant,
    // on la BORNE à ±[FF_MAX_ANGLE_RAD] (15°), et on demande au projecteur réel (`K·ΔR·K⁻¹`) de
    // projeter la base — aucun bruit de translation absolue (la gyro ne mesure pas la translation :
    // on ne l'invente pas), aucune géométrie réécrite ici.
    //
    // Le résultat est un MÉLANGE convexe entre la prédiction de P6 et la prédiction purement
    // rotationnelle ([FF_BLEND_MAX] max) : à l'arrêt ou en translation pure (|ω| sous [FF_RATE_MIN])
    // le comportement est strictement celui de P6 ; en rotation franche, la courbure de la
    // trajectoire des coins est reprise. Gain mesuré (banc hôte, OverlayTrackerFeedForwardTest) :
    // voir le commentaire de [FF_BLEND_MAX].
    /** Fenêtre d'estimation de la vitesse angulaire (s) — assez longue pour lisser le bruit gyro. */
    private val FF_RATE_WINDOW_S = 0.060f
    /** En dessous de cette vitesse angulaire (rad/s), aucun feed-forward : bruit gyro / main stable. */
    private val FF_RATE_MIN = 0.60f
    /** Au-dessus, feed-forward plein (rampe linéaire entre les deux : pas de saut visible). */
    private val FF_RATE_FULL = 1.60f
    /** Borne dure de la rotation extrapolée par image dessinée : ±15°. */
    private val FF_MAX_ANGLE_RAD = 0.2618f
    /** Part maximale de la prédiction rotationnelle dans le mélange (0 = P6 seul, 1 = gyro seule). */
    private val FF_BLEND_MAX = 0.7f
    /**
     * Interrupteur du feed-forward (P7). `false` ⇒ comportement P6 strictement inchangé : sert aux
     * tests A/B (même entrée, même tracker, seule la correction change) et à une mesure de terrain
     * sans rebuild.
     */
    @Volatile var gyroFeedForward = true
    /** Base de projection (cible gyro, sans l'avance de P6) et tampon de projection. */
    private val ffBase = FloatArray(8)
    // Scratch réutilisé par rotatedTarget (évite 8 floats alloués à chaque frame).
    private val rotBase = FloatArray(8)
    private val ffProj = FloatArray(8)
    private val ffRate = FloatArray(3)

    /**
     * Rotation que la gyro prédit sur l'horizon NON couvert par [rotatedTarget] (l'horizon restant
     * après le crédit mesuré), bornée à [FF_MAX_ANGLE_RAD]. Null si rien d'exploitable.
     */
    private fun feedForwardRotation(nowNs: Long, hFf: Float): FloatArray? {
        val src = rotationSource ?: return null
        val wNs = (FF_RATE_WINDOW_S * 1e9f).toLong()
        val rvWin = src.rotationBetween(nowNs - wNs, nowNs) ?: return null
        ffRate[0] = rvWin[0] / FF_RATE_WINDOW_S
        ffRate[1] = rvWin[1] / FF_RATE_WINDOW_S
        ffRate[2] = rvWin[2] / FF_RATE_WINDOW_S
        val rate = sqrt(ffRate[0] * ffRate[0] + ffRate[1] * ffRate[1] + ffRate[2] * ffRate[2])
        if (rate < FF_RATE_MIN) return null
        var a0 = ffRate[0] * hFf
        var a1 = ffRate[1] * hFf
        var a2 = ffRate[2] * hFf
        val mag = sqrt(a0 * a0 + a1 * a1 + a2 * a2)
        if (mag <= 1e-6f) return null
        if (mag > FF_MAX_ANGLE_RAD) {
            val k = FF_MAX_ANGLE_RAD / mag
            a0 *= k; a1 *= k; a2 *= k
            return floatArrayOf(a0, a1, a2)
        }
        return floatArrayOf(a0, a1, a2)
    }

    /**
     * Correction angulaire additive sur la prédiction affichée : `px ← px + β·(rot(px0) − px)` où
     * px0 est la base gyro ([ffBase]) et `rot` sa projection par la rotation extrapolée. β monte
     * linéairement avec |ω| jusqu'à [FF_BLEND_MAX].
     */
    private fun applyGyroFeedForward(px: FloatArray, nowNs: Long) {
        if (!gyroFeedForward) return
        if (!hasTarget || lastDetectNs == 0L) return
        if (rotationSource == null) return
        val proj = projector ?: return
        val ageS = (nowNs - lastDetectNs) / 1e9f
        // MÊME invariant que P1 : la gyro ne porte le cadre que sur une mesure FRAÎCHE (≤ 150 ms).
        // En COASTING au-delà, on n'extrapole rien — sinon le cadre tournerait indéfiniment sur une
        // détection morte (c'est exactement ce que vérifie OverlayTrackerStateTest).
        if (ageS >= T_MAX_S) return
        // Fondu de sortie identique à [rotatedTarget] : la correction disparaît progressivement
        // sur les [ROT_FADE_S] derniers ms du crédit gyro, sans marche d'escalier.
        val fade = if (ageS > T_MAX_S - ROT_FADE_S) (T_MAX_S - ageS) / ROT_FADE_S else 1f
        var h = ageS + predictionLatencyMs / 1000f
        if (h > PRED_MAX_HORIZON_S) h = PRED_MAX_HORIZON_S
        // Part de l'horizon déjà couverte par la gyro MESURÉE (rotatedTarget) : ne pas compter deux
        // fois la même rotation. Ne reste donc que la latence d'affichage.
        val hFf = h - ageS
        if (hFf <= 0.001f) return
        val rv = feedForwardRotation(nowNs, hFf) ?: return
        if (fade < 0.999f) { rv[0] *= fade; rv[1] *= fade; rv[2] *= fade }
        val rot = proj.project(ffBase, rv) ?: return
        rot.copyInto(ffProj)
        val rate = sqrt(ffRate[0] * ffRate[0] + ffRate[1] * ffRate[1] + ffRate[2] * ffRate[2])
        val beta = FF_BLEND_MAX * ((rate - FF_RATE_MIN) / (FF_RATE_FULL - FF_RATE_MIN)).coerceIn(0f, 1f)
        if (beta <= 0f) return
        for (i in 0 until 8) px[i] += beta * (ffProj[i] - px[i])
    }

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
    private val errWork = FloatArray(10)
    private var errN = 0
    private var errIdx = 0
    private var rejectStreak = 0

    /**
     * Garde anti-saut : une mesure qui désigne un objet LOINTAIN n'est crue qu'après confirmation.
     * Un contour parasite (arête de table, feuille voisine) apparaissait sur une frame et le cadre
     * partait aussitôt à l'autre bout du champ. La mesure doit maintenant se répéter
     * [JUMP_CONFIRM_FRAMES] fois au même endroit pour être retenue.
     */
    private val jumpCand = FloatArray(8)
    private var jumpStreak = 0
    private val JUMP_CONFIRM_FRAMES = 4
    /** Un saut confirmé se pose d'un bloc : la cible ne doit pas glisser vers le nouvel objet. */
    private var snapPending = false

    /**
     * Quadri interpolé vers la détection courante, null si rien n'a jamais été vu.
     *
     * @param cornerConf confiance par coin (P3) de CETTE mesure, même ordre que [quad] ; null ou
     *   tableau de zéros = inconnue (poids neutres). N'est utilisée que si [rigidPrior] est actif.
     */
    fun onFrame(quad: FloatArray?, nowNs: Long, cornerConf: FloatArray? = null) {
        if (quad == null) {
            if (lostNs < 0L) {
                lostNs = nowNs
                postEvent(Event.TARGET_LOST)   // P7 : tic « verrou perdu » (une seule fois par perte)
            }
            return
        }
        val gyroOn = rotationSource != null && projector != null
        var predicted: FloatArray? = null
        var antiLocked = false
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
                antiLocked = true   // 8 rejets : la mesure redevient maître, saut inclus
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
        // ── Garde anti-saut ──────────────────────────────────────────────────────────────────
        // Cible tenue + mesure qui saute très loin = contour parasite, pas un mouvement. On refuse
        // tant que la même position ne se répète pas (4 frames ≈ 130 ms). Un vrai changement de
        // sujet, lui, se répète et finit par être accepté — mais d'un bloc, sans traverser l'écran.
        if (hasTarget && !frozen && lostNs < 0L && prevDetValid) {
            val ref = predicted ?: target
            var dmax = 0f
            for (k in 0 until 4) {
                val d = kotlin.math.hypot(quad[k * 2] - ref[k * 2], quad[k * 2 + 1] - ref[k * 2 + 1])
                if (d > dmax) dmax = d
            }
            val tol = (0.12f * viewWidthPx).coerceAtLeast(60f)
            if (dmax > tol) {
                var candDist = Float.MAX_VALUE
                if (jumpStreak > 0) {
                    candDist = 0f
                    for (k in 0 until 4) {
                        val d = kotlin.math.hypot(
                            quad[k * 2] - jumpCand[k * 2], quad[k * 2 + 1] - jumpCand[k * 2 + 1]
                        )
                        if (d > candDist) candDist = d
                    }
                }
                if (jumpStreak > 0 && candDist < tol * 0.6f) jumpStreak++ else {
                    quad.copyInto(jumpCand)
                    jumpStreak = 1
                }
                // Anti-blocage gyro déjà déclenché : ne pas ajouter quatre frames de refus.
                if (antiLocked) jumpStreak = JUMP_CONFIRM_FRAMES
                if (jumpStreak < JUMP_CONFIRM_FRAMES) return
                // Confirmé : nouvel objet. On repart de lui SANS glisser depuis l'ancien (le clamp
                // de 8 px/pas faisait traverser tout l'écran au cadre : un balayage de l'image).
                jumpStreak = 0
                prevDetValid = false
                kfReset()
                residual.fill(0f)
                snapPending = true
                quad.copyInto(disp)
                dispInit = true
                dispVel.fill(0f)
                vel.fill(0f)
                postEvent(Event.TARGET_SWITCHED)
                lastSwitchNs = nowNs
            } else {
                jumpStreak = 0
            }
        }

        updateGains()
        updateTarget(quad, cornerConf)
        kfUpdate(target, nowNs)        // P6 : filtre de prédiction (affichage seul)
        quad.copyInto(prevDet)
        prevDetValid = true
        // P7 : une mesure qui revient APRÈS une perte = re-verrouillage (tic). L'acquisition
        // initiale n'émet rien (aucune cible avant) ; un cadre qui RÉAPPARAÎT après l'effacement de
        // l'overlay (RESET 3 s) en revanche est bien un re-verrouillage.
        val regained = lostNs >= 0L || (everHadTarget && !hasTarget)
        hasTarget = true
        everHadTarget = true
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
        if (regained) postEvent(Event.TARGET_REGAINED)
    }

    /**
     * Cible du ressort à l'instant [nowNs] : détection lissée, éventuellement **projetée** par la
     * rotation gyro accumulée depuis l'instant de prise de vue de l'ancre.
     *
     * Bornes : amplitude plafonnée à [T_MAX_S] (au-delà, la rotation n'est plus appliquée du tout)
     * et fondu de sortie sur les [ROT_FADE_S] dernières ms pour éviter une marche d'escalier quand
     * la gyro cesse d'être crédible. Renvoie un scratch interne (réutilisé à l'appel suivant) :
     * l'appelant ne doit ni le conserver ni le stocker.
     */
    private fun rotatedTarget(nowNs: Long): FloatArray {
        val base = rotBase
        target.copyInto(base)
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
        errHist.copyInto(errWork, 0, 0, errN)
        java.util.Arrays.sort(errWork, 0, errN)
        val med = errWork[errN / 2]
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
        if (snapPending) {
            // Changement de cible confirmé : la cible EST la mesure, sans interpolation. Sans cela
            // l'EMA faisait traverser l'écran au cadre en balayant l'image.
            quad.copyInto(target)
            rigidInit = false
            snapPending = false
            return
        }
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
        // P7 : base de projection pour le feed-forward = cible gyro SANS l'avance de P6.
        px.copyInto(ffBase)
        // P6 : avance prédite (Kalman par coin) — géométrie d'affichage uniquement.
        applyPrediction(px, nowNs)
        // P7 : correction angulaire additive (rotation extrapolée, bornée ±15°) sur la prédiction.
        applyGyroFeedForward(px, nowNs)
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
        kfReset()                  // aucune vitesse héritée du geste précédent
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
        kfReset()
        residual.fill(0f); errHist.fill(0f); errN = 0; errIdx = 0; rejectStreak = 0
        rigidInit = false; rigidShape.fill(0f); rigidPose.fill(0f); confW.fill(1f)
        target.fill(0f); vel.fill(0f); prevDet.fill(0f); disp.fill(0f); dispVel.fill(0f)
        pendingEvent = Event.NONE; lastSwitchNs = 0L
    }
}
