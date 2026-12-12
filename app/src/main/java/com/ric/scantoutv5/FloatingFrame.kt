package com.ric.scantoutv5

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Cadre flottant piloté au gyroscope + accroche magnétique sur les candidats du balayage.
 *
 * Ce fichier ne contient que de la logique **pure** (aucun import Android/OpenCV) : elle est testée
 * en JVM par `FloatingFrameTest` et `MagneticSnapTest`, et consommée par l'overlay (intégration,
 * dessin) et par [DocAnalyzer] (critère d'accroche).
 *
 * ## Principe du cadre flottant
 * Le réticule de RECHERCHE n'est plus figé au centre : il suit le CONTENU de la scène quand
 * l'appareil pivote franchement (même projection que `GyroProjector` : `K · exp(−θ) · K⁻¹`).
 * Deux conséquences voulues :
 *
 *  - **Aucune dérive au repos** : la vitesse angulaire n'est intégrée que si `|ω|` dépasse
 *    [FloatingFramePolicy.DECISIVE_RAD_S] (geste franc). En dessous, l'offset ne bouge pas d'un
 *    pixel — pas de dérive, pas de frémissement, contrairement à une intégration continue.
 *  - **Inertie** : une fois lancé, l'offset glisse puis s'arrête par friction exponentielle
 *    ([FloatingFramePolicy.FRICTION_PER_FRAME] par frame de référence 60 Hz, indépendant du taux
 *    de rafraîchissement réel).
 *
 * Limite assumée : le gyroscope ne voit que les ROTATIONS. Une translation pure de l'appareil
 * (avancer/reculer, glisser latéralement) ne déplace pas le cadre — aucun capteur embarqué ne la
 * mesure ici.
 */
internal object FloatingFramePolicy {

    /**
     * Seuil d'ENTRÉE du « geste franc » (rad/s, norme des composantes yaw/pitch). 0,75 rad/s ≈
     * 43 °/s : c'est l'ordre de grandeur d'une rotation NATURELLE du poignet (0,8–1,0 rad/s mesurés
     * au doigt). Au-dessus, le cadre suit le contenu ; en dessous (visée fine, main qui tremble,
     * marche), il reste strictement immobile — aucune dérive.
     *
     * Historique : 1,75 rad/s (≈ 100 °/s) exigeait un coup de poignet — « il faut des mouvements
     * trop brusques » (retour device S25).
     */
    const val DECISIVE_RAD_S = 0.75f

    /**
     * Seuil de SORTIE (hystérésis), en rad/s : une fois lancé, le cadre continue de suivre le
     * contenu jusqu'à 0,50 rad/s. Sans hystérésis, un geste qui oscille autour du seuil d'entrée
     * allumait/coupait le suivi d'une frame à l'autre (saccades) ; ici le suivi s'éteint franchement
     * quand la main s'arrête, et il faut repasser 0,75 rad/s pour le rallumer.
     */
    const val DECISIVE_EXIT_RAD_S = 0.50f

    /** Friction exponentielle par frame de référence : 8 % de la vitesse perdue par frame. */
    const val FRICTION_PER_FRAME = 0.08f

    /** Période de référence de la friction (ms) — 60 Hz. */
    const val REF_FRAME_MS = 16.6667f

    /** Marge de clamp : fraction du plus petit côté écran, pour que le réticule reste visible. */
    const val MARGIN_RATIO = 0.10f

    /**
     * Marge de clamp minimale (px vue) = demi-extension du réticule DESSINÉ : rayon 34 dp + chevron
     * 14 dp ⇒ 48 dp. L'appelant passe `48.dp.toPx()` (≈ 144 px à 3×) ; la valeur en px durs n'est
     * qu'un plancher pour les tests JVM. Avec un plancher trop bas, le cadre et ses chevrons
     * sortaient de l'IMAGE près des bords — « rester sur l'image » inclut ce qui est dessiné.
     */
    const val MIN_MARGIN_PX = 48f

    /** Pulsation du ressort critique de snap (rad/s) : ~3 frames pour coller à la cible. */
    const val SNAP_OMEGA_PER_S = 55f

    /** Pulsation du ressort de RECENTRAGE (double tap) : retour au centre en ~200 ms. */
    const val RECENTER_OMEGA_PER_S = 25f

    /**
     * Taux de rappel d'ALIGNEMENT sur un filet (1/s) : 18 /s ⇒ **30 % de l'écart rattrapé par frame
     * à 60 Hz** (le « recall » de 0,30–0,35 demandé), soit un calage net et visible en ~0,12 s.
     * Rappel POSITIONNEL (pas d'inertie) : pas de dépassement, donc pas d'oscillation même à ce
     * taux. Historique : 8 /s (13 %/frame) était lu comme « le guide n'accroche pas ».
     */
    const val ATTRACT_RATE = 18f

    /**
     * Distance d'accroche d'un filet, en fraction de la diagonale de la vue (13 %) : un peu plus
     * d'un tiers de la largeur d'écran, pour que le calage se déclenche quand on vise à peu près
     * juste. [MagneticSnap.SNAP_DIST_RATIO] (10 %) reste le rayon d'acceptation du VERROU sur un
     * candidat : les deux réglages sont indépendants.
     */
    const val ATTRACT_DIST_RATIO = 0.13f

    /**
     * Écart résiduel au filet en dessous duquel le cadre est déclaré RÉELLEMENT calé (2,5 % de la
     * diagonale de la vue). Sert au retour visuel (chevrons verts) : l'attraction commence à 8 %,
     * mais on n'affiche « calé » que lorsque le cadre est effectivement dessus — sinon le libellé
     * ment (revue N6).
     */
    const val ALIGNED_DIST_RATIO = 0.025f

    /** Pas d'intégration interne du ressort (s) : Euler explicite stable même en 120 Hz. */
    const val SUBSTEP_S = 0.004f

    /** Test d'ENTRÉE seul (sans mémoire) — c'est [DecisiveGate] qui porte l'hystérésis en runtime. */
    fun isDecisive(magRadS: Float): Boolean = magRadS > DECISIVE_RAD_S
}

/**
 * Porte à HYSTÉRÉSIS du « geste franc » : entrée à [FloatingFramePolicy.DECISIVE_RAD_S] (0,75 rad/s),
 * sortie à [FloatingFramePolicy.DECISIVE_EXIT_RAD_S] (0,50 rad/s).
 *
 * Une fois engagée, le suivi reste actif tant que la rotation ne retombe pas sous le seuil de sortie :
 * sur un geste qui décélère (cas normal), le cadre continue de suivre au lieu de s'arrêter au milieu
 * du mouvement puis de repartir — c'est ce qui produisait des saccades avec un seuil unique.
 *
 * `reset()` quand le cadre flottant est remis à zéro (verrou acquis, sortie de RECHERCHE) : la porte
 * ne doit pas rester « engagée » d'une session à l'autre.
 */
internal class DecisiveGate(
    private val enterRadS: Float = FloatingFramePolicy.DECISIVE_RAD_S,
    private val exitRadS: Float = FloatingFramePolicy.DECISIVE_EXIT_RAD_S
) {
    private var engaged = false

    /** Vrai si le cadre doit suivre le contenu pour ce pas. */
    fun update(magRadS: Float): Boolean {
        engaged = if (engaged) magRadS > exitRadS else magRadS > enterRadS
        return engaged
    }

    fun reset() {
        engaged = false
    }
}

/**
 * Offset écran (dx, dy) du cadre flottant, en px vue, avec inertie, friction, clamp et snap.
 *
 * L'offset suit le CONTENU de la scène : la vitesse injectée vient du déplacement (px vue) du
 * point de scène situé sous le réticule, projeté par le gyroscope (`OverlayRotator`, même chaîne
 * que le feed-forward du tracker). Aucune convention de signe n'est réinventée ici.
 *
 * ## Threads (revue B3-a)
 * L'intégration ([step]) et les snap publiés tournent sur la boucle de dessin (vsync), mais
 * [recenter] est appelé depuis l'écouteur de capteurs (`OrientationAxisReset`, thread
 * `sensor-…`). Les MUTATEURS sont donc `@Synchronized` (moniteur non contesté en pratique :
 * ~60 appels/s d'un côté, une poignée de l'autre) et les champs lus par l'overlay sont
 * `@Volatile` — l'overlay lit toujours un état cohérent, jamais un (dx, maxDx) à moitié écrit.
 */
internal class FloatingFrame(
    private val frictionPerFrame: Float = FloatingFramePolicy.FRICTION_PER_FRAME,
    private val marginRatio: Float = FloatingFramePolicy.MARGIN_RATIO,
    private val minMarginPx: Float = FloatingFramePolicy.MIN_MARGIN_PX,
    private val snapOmega: Float = FloatingFramePolicy.SNAP_OMEGA_PER_S,
    private val recenterOmega: Float = FloatingFramePolicy.RECENTER_OMEGA_PER_S
) {
    /** Offset courant (px vue), 0 = réticule au centre. */
    @Volatile var dx = 0f
        private set
    @Volatile var dy = 0f
        private set

    /** Vitesse de l'offset (px/s) — l'inertie. */
    @Volatile var vx = 0f
        private set
    @Volatile var vy = 0f
        private set

    /** Vrai pendant l'animation de snap (accroche magnétique). */
    @Volatile var snapping = false
        private set

    /** Vrai pendant l'animation de recentrage (double tap). */
    @Volatile var recentering = false
        private set

    /** Bornes de clamp courantes (px), recalculées à chaque pas à partir de la taille de vue. */
    @Volatile var maxDx = 0f
        private set
    @Volatile var maxDy = 0f
        private set

    private var targetX = 0f
    private var targetY = 0f

    /** Déplacement non nul (au-delà du bruit d'arrondi) : le réticule n'est plus au centre. */
    fun isDisplaced(): Boolean = abs(dx) > 0.5f || abs(dy) > 0.5f

    /** Vitesse instantanée (px/s) — exposée pour les logs de terrain. */
    fun speed(): Float = hypot(vx, vy)

    /**
     * Intègre une frame du flux optique gyroscopique CENTRÉ SUR LE RÉTICULE.
     *
     * [flowDx]/[flowDy] = déplacement du CONTENU de la scène sous le réticule (px vue) depuis le
     * pas précédent, tel que projeté par `OverlayRotator` (même remap `K·exp(−θ)·K⁻¹` que le
     * feed-forward du tracker : aucun second capteur, aucune convention de signe à réinventer).
     *
     * @param dtMs durée écoulée depuis le pas précédent (ms) ; bornée à 100 ms pour qu'une frame
     *   perdue (mise en veille, hoquet) ne téléporte pas le cadre.
     * @param decisive vrai si l'appareil a pivoté au-delà du seuil de « geste franc » pendant ce
     *   pas ([FloatingFramePolicy.isDecisive]). Faux ⇒ aucune vitesse n'est injectée : le cadre
     *   garde exactement sa position (pas de dérive de visée, pas de frémissement), seule
     *   l'inertie acquise continue de s'éteindre.
     */
    @Synchronized
    fun step(
        dtMs: Float,
        viewW: Float,
        viewH: Float,
        flowDx: Float,
        flowDy: Float,
        decisive: Boolean,
        attractX: Float? = null,
        attractY: Float? = null
    ) {
        if (viewW <= 0f || viewH <= 0f) return
        updateClamp(viewW, viewH)
        val dtMsSafe = dtMs.coerceIn(0f, 100f)
        if (dtMsSafe <= 0f) return
        val dt = dtMsSafe / 1000f

        if (snapping) {
            springStep(dt, if (recentering) recenterOmega else snapOmega)
            if (recentering && !snapping) recentering = false
            clamp()
            return
        }

        if (decisive) {
            // Geste franc : le cadre COLLE au contenu sur cette frame. La vitesse est IMPOSÉE (et
            // non accumulée) : une rotation continue ne fait donc pas diverger l'offset, c'est la
            // position qui suit la scène.
            // Un axe AIMANTÉ à un filet est exclu : c'est le ressort d'aimantation qui tient cet
            // axe, pas le gyroscope (voir juste en dessous).
            vx = if (attractX == null) flowDx / dt else 0f
            vy = if (attractY == null) flowDy / dt else 0f
        }
        // Accroche sur un FILET (guide magnétique) : rappel amorti vers l'alignement.
        //
        // Un axe aimanté ne reçoit AUCUNE vitesse gyro et sa vitesse résiduelle est remise à zéro.
        // Sans ça, l'intégration gyro continuait sur cet axe PENDANT l'aimantation (le filet tenait
        // la position, la vitesse s'accumulait à côté) : à la frame de DÉCROCHAGE la vitesse était
        // restituée d'un bloc et le cadre « partait » d'un coup dans le sens du geste (vécu S25 :
        // « si je descends et qu'il décroche, il part en haut »). L'intégration gyro étant RELATIVE
        // au point de visée courant, repartir de la position courante à vitesse nulle est
        // exactement le comportement voulu : aucun saut, rien à re-synchroniser.
        if (attractX != null) vx = 0f
        if (attractY != null) vy = 0f
        val alpha = (FloatingFramePolicy.ATTRACT_RATE * dt).coerceIn(0f, 1f)
        attractX?.let { dx += (it - dx) * alpha }
        attractY?.let { dy += (it - dy) * alpha }
        // Friction exponentielle, indépendante de la cadence réelle d'appel.
        val decay = (1f - frictionPerFrame).pow(dtMsSafe / FloatingFramePolicy.REF_FRAME_MS)
        vx *= decay
        vy *= decay
        dx += vx * dt
        dy += vy * dt
        if (speed() < 1f) {
            vx = 0f
            vy = 0f
        }
        clamp()
    }

    /**
     * Recentrage demandé par un DOUBLE TAP : l'offset revient au centre par un ressort amorti
     * (~200 ms), sans à-coup.
     */
    @Synchronized
    fun recenter() {
        recentering = true
        snapping = true
        targetX = 0f
        targetY = 0f
    }

    /** Accroche magnétique : ressort critique de l'offset vers la cible (px vue, même repère). */
    @Synchronized
    fun snapTo(x: Float, y: Float) {
        recentering = false
        snapping = true
        targetX = x
        targetY = y
    }

    /** Remise à zéro immédiate (verrou acquis, changement de mode, perte de cible). */
    @Synchronized
    fun reset() {
        dx = 0f
        dy = 0f
        vx = 0f
        vy = 0f
        snapping = false
        recentering = false
        targetX = 0f
        targetY = 0f
    }

    private fun springStep(dt: Float, omega: Float) {
        var remaining = dt
        val omega2 = omega * omega
        val damp = 2f * omega
        while (remaining > 0f) {
            val h = if (remaining > FloatingFramePolicy.SUBSTEP_S) FloatingFramePolicy.SUBSTEP_S else remaining
            remaining -= h
            val ax = omega2 * (targetX - dx) - damp * vx
            val ay = omega2 * (targetY - dy) - damp * vy
            vx += ax * h
            vy += ay * h
            dx += vx * h
            dy += vy * h
        }
        clamp()
        // Cible RAMENÉE dans les bornes : une cible de snap hors clamp (candidat projeté près du
        // bord) ne pouvait jamais être atteinte, donc `snapping` restait vrai INDÉFINIMENT et le
        // cadre ne suivait plus rien (ni gyro, ni aimant) jusqu'au prochain reset.
        val tx = targetX.coerceIn(-maxDx, maxDx)
        val ty = targetY.coerceIn(-maxDy, maxDy)
        if (abs(tx - dx) < 0.5f && abs(ty - dy) < 0.5f && speed() < 30f) {
            dx = tx
            dy = ty
            vx = 0f
            vy = 0f
            snapping = false
        }
    }

    private fun updateClamp(viewW: Float, viewH: Float) {
        val margin = maxOf(minMarginPx, marginRatio * minOf(viewW, viewH))
        maxDx = (viewW / 2f - margin).coerceAtLeast(0f)
        maxDy = (viewH / 2f - margin).coerceAtLeast(0f)
        // Une vue qui RÉTRÉCIT (changement de format après reset d'orientation, rotation d'écran,
        // 21:9 → 4:3) doit ramener l'offset dans les NOUVELLES bornes tout de suite : sinon le cadre
        // reste hors image au moins jusqu'au prochain pas d'intégration.
        clamp()
    }

    private fun clamp() {
        dx = dx.coerceIn(-maxDx, maxDx)
        dy = dy.coerceIn(-maxDy, maxDy)
        // Un clamp dur tue la composante de vitesse qui POUSSE VERS LE BORD : sans ça le cadre
        // « colle » au bord et repart d'un coup quand la rotation s'inverse.
        // La composante qui RAMÈNE vers l'intérieur est CONSERVÉE : l'ancienne règle
        // (`abs(dx) >= maxDx ⇒ vx = 0`) tuait aussi le retour, si bien qu'un cadre posé au bord ne
        // pouvait revenir que sur un geste franc — « je n'arrive pas à ramener le cadre » (S25).
        if (dx >= maxDx && vx > 0f) vx = 0f
        if (dx <= -maxDx && vx < 0f) vx = 0f
        if (dy >= maxDy && vy > 0f) vy = 0f
        if (dy <= -maxDy && vy < 0f) vy = 0f
    }
}

/**
 * Signal d'accroche magnétique publié par [DocAnalyzer] vers l'overlay (thread principal).
 * Coordonnées en **px image redressée** (même repère que `DocFrame.quad`).
 *
 * - [zoneEntry] : vrai sur la frame d'ENTRÉE dans la zone magnétique : le cadre flottant se cale
 *   visuellement sur le candidat (ressort court). Signal PUR VISUEL, indépendant de l'haptique.
 * - [tick] : vrai quand le tick doux d'entrée de zone doit être joué. Ré-armé après ≥ 1 s hors
 *   zone : l'anti-spam haptique est SON propre cycle (revue N4 — il ne retenait aussi le snap).
 * - [locked] : vrai quand le verrou est effectivement passé à LOCKED sur un candidat accroché
 *   (tick fort). Purement un signal haptique/visuel : le verrou lui-même suit le circuit habituel.
 */
data class MagnetInfo(
    val cx: Float,
    val cy: Float,
    val zoneEntry: Boolean,
    val locked: Boolean,
    val tick: Boolean = false
)

/**
 * Accroche magnétique : test des candidats du balayage contre la position du cadre flottant.
 *
 * Critère (validé par Ric) : la distance du CENTRE du cadre flottant au BORD du candidat (0 si le
 * centre est dedans) doit être < [SNAP_DIST_RATIO] × diagonale de l'image. Aucun Canny ni seuil
 * supplémentaire : on ne fait que comparer des géométries déjà calculées.
 */
internal object MagneticSnap {

    /** Rayon de la zone magnétique, en fraction de la diagonale de l'image (10 %). */
    const val SNAP_DIST_RATIO = 0.10f

    /**
     * Cohérence de position exigée entre deux frames CONSÉCUTIVES du même candidat magnétique pour
     * qu'il puisse devenir une cible : 3 % de la diagonale (même critère que `isApproxStable` pour
     * un contour ouvert). Sans elle, un balayage sur des rectangles adjacents (touches de clavier,
     * cases de tableau — candidats depuis le mode relâché) changeait de cible à chaque frame et le
     * verrou tombait en 1 frame + 80 ms de CADÉ : c'était le contournement du circuit LOCKED
     * relevé en revue (B2).
     */
    const val STABLE_RATIO = 0.03f

    /**
     * Rayon d'acceptation relatif au quad DÉJÀ SUIVI (même rayon que le circuit normal, 0,35 ×
     * diagonale) : le candidat magnétique ne peut pas « sauter » ailleurs que là où l'acquisition
     * en cours se trouve déjà.
     */
    const val REF_RADIUS_RATIO = 0.35f

    /** Péremption du candidat mémorisé (ms) : au-delà, la continuité repart de zéro. */
    const val STABLE_MAX_AGE_MS = 400L

    /**
     * Nombre de frames consécutives cohérentes exigées avant adoption. La machine de verrou passe
     * CADÉ à la 1re frame valide (`LOCK_FRAMES = 1`) : exiger 2 frames ICI est donc la seule chose
     * qui empêche un verrouillage 1-frame par l'aimant.
     */
    const val STABLE_FRAMES = 2

    /** Distance d'un point au bord d'un polygone (0 si le point est à l'intérieur). */
    fun distanceToQuad(p: Pt, quad: List<Pt>): Float {
        if (quad.size < 3) return Float.MAX_VALUE
        if (DocGeometry.pointInPolygon(p, quad)) return 0f
        var best = Float.MAX_VALUE
        for (i in quad.indices) {
            val a = quad[i]
            val b = quad[(i + 1) % quad.size]
            val d = DocGeometry.distanceToSegment(p, a, b)
            if (d < best) best = d
        }
        return best
    }

    /**
     * Candidat le plus proche du cadre flottant s'il entre dans la zone magnétique, sinon null.
     * [cands] doit être exprimé dans le MÊME repère que [center] (px image redressée).
     *
     * C'est le SEUL lieu de sélection du candidat magnétique : l'analyseur l'appelle (revue N1 —
     * la sélection n'est plus réimplémentée à côté, donc les tests JVM couvrent le code embarqué).
     */
    fun pick(
        center: Pt,
        cands: List<QuadCand>,
        diag: Float,
        maxDistRatio: Float = SNAP_DIST_RATIO
    ): QuadCand? {
        val i = pickIndex(center, cands.size, diag, maxDistRatio) { cands[it].pts }
        return if (i < 0) null else cands[i]
    }

    /**
     * INDEX du candidat retenu par l'accroche (‑1 si aucun), sans construire de `QuadCand` ni de
     * liste intermédiaire : l'analyseur travaille sur des paires (candidat repère CAPTEUR, sommets
     * repère ÉCRAN) et a besoin des DEUX repères du même candidat.
     *
     * [center] et ce que rend [quadAt] doivent être dans le MÊME repère (px image redressée) —
     * c'est la régression corrigée en revue B3 : le centre est redressé, les candidats aussi.
     * `inline` + lambda : aucune allocation par frame (revue B3-c).
     */
    inline fun pickIndex(
        center: Pt,
        candsCount: Int,
        diag: Float,
        maxDistRatio: Float = SNAP_DIST_RATIO,
        quadAt: (Int) -> List<Pt>
    ): Int {
        if (candsCount <= 0 || diag <= 0f) return -1
        val maxDist = diag * maxDistRatio
        var best = -1
        var bestDist = maxDist
        for (i in 0 until candsCount) {
            val d = distanceToQuad(center, quadAt(i))
            if (d <= bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }
}

/**
 * Continuité inter-frames du candidat magnétique : reproduit, pour l'accroche, la même exigence
 * que le circuit LOCKED normal — le candidat doit être le MÊME que celui de la frame précédente
 * (≤ [MagneticSnap.STABLE_RATIO] de diagonale, même rotation, vu il y a moins de
 * [MagneticSnap.STABLE_MAX_AGE_MS]) pendant [MagneticSnap.STABLE_FRAMES] frames consécutives, et
 * rester dans le rayon d'acceptation du quad déjà suivi ([ref], [MagneticSnap.REF_RADIUS_RATIO]).
 *
 * Hors continuité, l'appelant NE FAIT RIEN de spécial : le candidat magnétique n'entre pas dans
 * [DocAnalyzer.stabilize] et la sélection normale reprend la main (NO-OP, pas de verrou 1-frame).
 */
internal class MagnetCandGate(
    private val stableRatio: Float = MagneticSnap.STABLE_RATIO,
    private val refRadiusRatio: Float = MagneticSnap.REF_RADIUS_RATIO,
    private val maxAgeMs: Long = MagneticSnap.STABLE_MAX_AGE_MS,
    private val requiredFrames: Int = MagneticSnap.STABLE_FRAMES
) {
    private var prev: List<Pt>? = null
    private var prevRot = 0
    private var seenAt = 0L
    private var streak = 0

    /** Frames consécutives cohérentes observées (exposé pour les tests / logs). */
    val consecutive: Int get() = streak

    /**
     * Enregistre une observation du candidat et dit s'il peut être ADOPTÉ comme cible.
     *
     * @param cand sommets du candidat, dans le repère CAPTEUR (celui de [ref]).
     * @param ref quad déjà suivi (`lastQuad`), null en acquisition initiale.
     */
    fun offer(cand: List<Pt>, rot: Int, nowMs: Long, diag: Float, ref: List<Pt>?): Boolean {
        val p = prev
        val contiguous = p != null && rot == prevRot && nowMs - seenAt <= maxAgeMs &&
            diag > 0f && meanVertexDist(p, cand) <= diag * stableRatio
        streak = if (contiguous) streak + 1 else 1
        prev = cand
        prevRot = rot
        seenAt = nowMs
        if (streak < requiredFrames) return false
        // Même rayon d'acceptation que le circuit normal : pas de saut de cible par l'aimant.
        if (ref == null || diag <= 0f) return true
        return meanVertexDist(ref, cand) <= diag * refRadiusRatio
    }

    /** Remise à zéro (hors RECHERCHE, hors zone, changement de mode). */
    fun reset() {
        prev = null
        prevRot = 0
        seenAt = 0L
        streak = 0
    }
}

/**
 * Distance moyenne des sommets après alignement cyclique (les candidats n'ont pas d'ordre de
 * départ stable) — même mesure que `meanVertexDist` côté analyseur, réimplémentée ici pour rester
 * dans une unité pure testable en JVM.
 */
internal fun meanVertexDist(a: List<Pt>, b: List<Pt>): Float {
    if (a.isEmpty() || a.size != b.size) return Float.MAX_VALUE
    val n = a.size
    var best = Float.MAX_VALUE
    for (shift in 0 until n) {
        var sum = 0f
        for (i in 0 until n) {
            val p = a[i]
            val q = b[(i + shift) % n]
            sum += hypot(p.x - q.x, p.y - q.y)
        }
        val d = sum / n
        if (d < best) best = d
    }
    return best
}

/**
 * Avenant 3 — reset d'orientation du cadre flottant : quand l'appareil change d'axe dominant
 * (portrait ↔ paysage), le réticule revient au centre. Aucune interaction avec le gyroscope, la
 * rotation d'image (`rotationDegrees`), le mapping FILL_CENTER ni la calibration : c'est un simple
 * recentrage, le même chemin que le double tap.
 */
internal object OrientationResetPolicy {

    /** Écart angulaire (degrés) au-delà duquel l'axe dominant a changé : la quantification à 90°. */
    const val AXIS_CHANGE_DEG = 45f

    /**
     * BANDE MORTE (degrés) de l'hystérésis (revue B3-b) : un recentrage n'est déclenché que si
     * l'angle de gravité s'écarte de plus de [AXIS_CHANGE_DEG] + [HYSTERESIS_DEG] du centre de
     * l'axe courant. Sans elle, un roulis tenu à ~45° (limite exacte de la quantification) faisait
     * osciller le quadrant à chaque frame : la quantification seule ne suffit pas, elle n'a aucune
     * mémoire. 6° ≈ le bruit d'une main qui tient l'appareil sans bouger.
     */
    const val HYSTERESIS_DEG = 6f

    /** Deux resets ne peuvent pas être plus proches que ça (secousse autour de la limite). */
    const val MIN_INTERVAL_MS = 600L

    /** Gravité projetée minimale (m/s²) pour que l'axe soit lisible : téléphone à plat ⇒ inconnu. */
    const val MIN_PLANE_G = 2f

    /**
     * Angle de la gravité projetée dans le plan de l'écran, en degrés normalisés 0..360 (0 = axe
     * +x de l'appareil), ou null si l'appareil est trop proche de l'horizontale pour que l'axe ait
     * un sens.
     */
    fun axisAngleDeg(gx: Float, gy: Float): Float? {
        if (hypot(gx, gy) < MIN_PLANE_G) return null
        val deg = Math.toDegrees(atan2(gy.toDouble(), gx.toDouble())).toFloat()
        return ((deg % 360f) + 360f) % 360f
    }

    /**
     * Quadrant de l'axe dominant de la gravité projetée (0 = +x, 1 = +y, 2 = -x, 3 = -y), ou null
     * si l'appareil est trop proche de l'horizontale pour que l'axe ait un sens.
     */
    fun axisQuadrant(gx: Float, gy: Float): Int? {
        val r = axisAngleDeg(gx, gy) ?: return null
        return (((r + AXIS_CHANGE_DEG) % 360f) / 90f).toInt()
    }

    /** Écart angulaire SIGNE le plus court entre deux angles (résultat dans ]-180, 180]). */
    fun angleDelta(fromDeg: Float, toDeg: Float): Float =
        ((toDeg - fromDeg) % 360f + 540f) % 360f - 180f
}

/**
 * Suit l'axe dominant de la gravité et signale les changements (portrait ↔ paysage) : portrait en
 * haut (0°, axe +y) → paysage (90°, axe +x) franchit [OrientationResetPolicy.AXIS_CHANGE_DEG].
 * Hystérésis par BANDE MORTE ([OrientationResetPolicy.HYSTERESIS_DEG]) + intervalle minimal : il
 * faut s'écarter franchement du centre de l'axe courant, donc un roulis maintenu autour de la
 * limite de 45° ne recentre ni en boucle ni une fois par intervalle.
 */
internal class OrientationAxisReset(
    private val minIntervalMs: Long = OrientationResetPolicy.MIN_INTERVAL_MS
) {
    private var axis = -1
    private var lastResetMs = -1L

    /**
     * @return true au plus une fois par changement d'axe : l'appelant recentre alors le cadre
     *   flottant (`FloatingFrame.recenter()`).
     */
    fun update(gx: Float, gy: Float, nowMs: Long): Boolean {
        val deg = OrientationResetPolicy.axisAngleDeg(gx, gy)
        if (deg == null) {
            // À plat : plus d'axe dominant fiable, la prochaine mesure installe la référence.
            axis = -1
            return false
        }
        if (axis == -1) {
            axis = OrientationResetPolicy.axisQuadrant(gx, gy) ?: -1
            return false
        }
        // Hystérésis : rester dans la bande morte autour de l'axe courant n'est PAS un changement,
        // même si la quantification, elle, a déjà basculé de quadrant.
        val delta = abs(OrientationResetPolicy.angleDelta(axis * 90f, deg))
        if (delta <= OrientationResetPolicy.AXIS_CHANGE_DEG + OrientationResetPolicy.HYSTERESIS_DEG) {
            return false
        }
        val q = OrientationResetPolicy.axisQuadrant(gx, gy) ?: return false
        if (q == axis) return false
        axis = q
        if (lastResetMs >= 0 && nowMs - lastResetMs < minIntervalMs) return false
        lastResetMs = nowMs
        return true
    }
}

