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
     * Seuil de « geste franc » (rad/s, norme des composantes yaw/pitch). 1,75 rad/s ≈ 100 °/s :
     * au-dessus, l'utilisateur a manifestement pointé ailleurs ; en dessous (visée fine, main qui
     * tremble), le cadre reste strictement immobile.
     */
    const val DECISIVE_RAD_S = 1.75f

    /** Friction exponentielle par frame de référence : 8 % de la vitesse perdue par frame. */
    const val FRICTION_PER_FRAME = 0.08f

    /** Période de référence de la friction (ms) — 60 Hz. */
    const val REF_FRAME_MS = 16.6667f

    /** Marge de clamp : fraction du plus petit côté écran, pour que le réticule reste visible. */
    const val MARGIN_RATIO = 0.10f

    /** Marge de clamp minimale (px) : le réticule (r ≈ 34 dp) ne doit jamais sortir de l'écran. */
    const val MIN_MARGIN_PX = 48f

    /** Pulsation du ressort critique de snap (rad/s) : ~3 frames pour coller à la cible. */
    const val SNAP_OMEGA_PER_S = 55f

    /** Pulsation du ressort de RECENTRAGE (double tap) : retour au centre en ~200 ms. */
    const val RECENTER_OMEGA_PER_S = 25f

    /**
     * Taux de rappel d'ALIGNEMENT sur un filet (1/s) : ~8 % de l'écart rattrapé par frame à 60 Hz
     * ⇒ le cadre se cale en ~0,3 s, assez lent pour être lu comme une aimantation et pas comme
     * un saut. Rappel POSITIONNEL (pas d'inertie) : pas de dépassement, donc pas d'oscillation.
     */
    const val ATTRACT_RATE = 8f

    /** Distance d'accroche d'un filet, en fraction de la diagonale de la vue (8 %). */
    const val ATTRACT_DIST_RATIO = 0.08f

    /**
     * Écart résiduel au filet en dessous duquel le cadre est déclaré RÉELLEMENT calé (2,5 % de la
     * diagonale de la vue). Sert au retour visuel (chevrons verts) : l'attraction commence à 8 %,
     * mais on n'affiche « calé » que lorsque le cadre est effectivement dessus — sinon le libellé
     * ment (revue N6).
     */
    const val ALIGNED_DIST_RATIO = 0.025f

    /** Pas d'intégration interne du ressort (s) : Euler explicite stable même en 120 Hz. */
    const val SUBSTEP_S = 0.004f

    fun isDecisive(magRadS: Float): Boolean = magRadS > DECISIVE_RAD_S
}

/**
 * Offset écran (dx, dy) du cadre flottant, en px vue, avec inertie, friction, clamp et snap.
 *
 * L'offset suit le CONTENU de la scène : la vitesse injectée vient du déplacement (px vue) du
 * point de scène situé sous le réticule, projeté par le gyroscope (`OverlayRotator`, même chaîne
 * que le feed-forward du tracker). Aucune convention de signe n'est réinventée ici.
 */
internal class FloatingFrame(
    private val frictionPerFrame: Float = FloatingFramePolicy.FRICTION_PER_FRAME,
    private val marginRatio: Float = FloatingFramePolicy.MARGIN_RATIO,
    private val minMarginPx: Float = FloatingFramePolicy.MIN_MARGIN_PX,
    private val snapOmega: Float = FloatingFramePolicy.SNAP_OMEGA_PER_S,
    private val recenterOmega: Float = FloatingFramePolicy.RECENTER_OMEGA_PER_S
) {
    /** Offset courant (px vue), 0 = réticule au centre. */
    var dx = 0f
        private set
    var dy = 0f
        private set

    /** Vitesse de l'offset (px/s) — l'inertie. */
    var vx = 0f
        private set
    var vy = 0f
        private set

    /** Vrai pendant l'animation de snap (accroche magnétique). */
    var snapping = false
        private set

    /** Vrai pendant l'animation de recentrage (double tap). */
    var recentering = false
        private set

    /** Bornes de clamp courantes (px), recalculées à chaque pas à partir de la taille de vue. */
    var maxDx = 0f
        private set
    var maxDy = 0f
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
            vx = flowDx / dt
            vy = flowDy / dt
        }
        // Accroche sur un FILET (guide magnétique) : rappel amorti vers l'alignement, sans couper
        // l'intégration gyro — un appel nul (cible atteinte) ne fait rien, et si l'utilisateur
        // repart, le terme s'éteint de lui-même.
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
    fun recenter() {
        recentering = true
        snapping = true
        targetX = 0f
        targetY = 0f
    }

    /** Accroche magnétique : ressort critique de l'offset vers la cible (px vue, même repère). */
    fun snapTo(x: Float, y: Float) {
        recentering = false
        snapping = true
        targetX = x
        targetY = y
    }

    /** Remise à zéro immédiate (verrou acquis, changement de mode, perte de cible). */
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
        if (abs(targetX - dx) < 0.5f && abs(targetY - dy) < 0.5f && speed() < 30f) {
            dx = targetX.coerceIn(-maxDx, maxDx)
            dy = targetY.coerceIn(-maxDy, maxDy)
            vx = 0f
            vy = 0f
            snapping = false
        }
    }

    private fun updateClamp(viewW: Float, viewH: Float) {
        val margin = maxOf(minMarginPx, marginRatio * minOf(viewW, viewH))
        maxDx = (viewW / 2f - margin).coerceAtLeast(0f)
        maxDy = (viewH / 2f - margin).coerceAtLeast(0f)
    }

    private fun clamp() {
        dx = dx.coerceIn(-maxDx, maxDx)
        dy = dy.coerceIn(-maxDy, maxDy)
        // Un clamp dur tue la composante de vitesse qui pousse contre le bord : sans ça le cadre
        // « colle » au bord et repart d'un coup quand la rotation s'inverse.
        if (abs(dx) >= maxDx) vx = 0f
        if (abs(dy) >= maxDy) vy = 0f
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
        if (cands.isEmpty() || diag <= 0f) return null
        val maxDist = diag * maxDistRatio
        var best: QuadCand? = null
        var bestDist = maxDist
        for (c in cands) {
            val d = distanceToQuad(center, c.pts)
            if (d <= bestDist) {
                bestDist = d
                best = c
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

    /** Deux resets ne peuvent pas être plus proches que ça (secousse autour de la limite). */
    const val MIN_INTERVAL_MS = 600L

    /** Gravité projetée minimale (m/s²) pour que l'axe soit lisible : téléphone à plat ⇒ inconnu. */
    const val MIN_PLANE_G = 2f

    /**
     * Quadrant de l'axe dominant de la gravité projetée (0 = +x, 1 = +y, 2 = -x, 3 = -y), ou null
     * si l'appareil est trop proche de l'horizontale pour que l'axe ait un sens.
     */
    fun axisQuadrant(gx: Float, gy: Float): Int? {
        if (hypot(gx, gy) < MIN_PLANE_G) return null
        val deg = Math.toDegrees(atan2(gy.toDouble(), gx.toDouble())).toFloat()
        val r = ((deg % 360f) + 360f) % 360f
        return (((r + AXIS_CHANGE_DEG) % 360f) / 90f).toInt()
    }
}

/**
 * Suit l'axe dominant de la gravité et signale les changements (portrait ↔ paysage) : portrait en
 * haut (0°, axe +y) → paysage (90°, axe +x) franchit [OrientationResetPolicy.AXIS_CHANGE_DEG].
 * Hystérésis par quantification à 90° + intervalle minimal, donc une secousse autour de la limite
 * ne recentre pas en boucle.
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
        val q = OrientationResetPolicy.axisQuadrant(gx, gy)
        if (q == null) {
            // À plat : plus d'axe dominant fiable, la prochaine mesure installe la référence.
            axis = -1
            return false
        }
        if (axis == -1) {
            axis = q
            return false
        }
        if (q == axis) return false
        axis = q
        if (lastResetMs >= 0 && nowMs - lastResetMs < minIntervalMs) return false
        lastResetMs = nowMs
        return true
    }
}

