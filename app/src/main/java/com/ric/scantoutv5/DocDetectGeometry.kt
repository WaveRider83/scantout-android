package com.ric.scantoutv5

import kotlin.math.abs
import kotlin.math.atan2

/** Point dans un repère image ou écran (pixels). */
data class Pt(val x: Float, val y: Float)

/**
 * Géométrie pure de la détection document (aucune dépendance Android/OpenCV → testable en JUnit).
 *
 * - [orderCorners] : coins TL, TR, BR, BL.
 * - [quadTiltDeg]  : inclinaison du quad vs l'horizontale écran, dans [-45°, +45°].
 * - [isAligned]    : |tilt| ≤ tolérance (2° par défaut).
 * - [rotateToUpright] : buffer capteur → repère écran (rotation CameraX).
 * - [mapToView]    : image → vue, même cadrage que PreviewView FILL_CENTER.
 */
object DocGeometry {

    /** Ordonne 4 coins en TL, TR, BR, BL (quad convexe, pas tourné de plus de ~45°). */
    fun orderCorners(pts: List<Pt>): List<Pt> {
        require(pts.size == 4) { "un quad a 4 coins" }
        val tl = pts.minByOrNull { it.x + it.y }!!
        val br = pts.maxByOrNull { it.x + it.y }!!
        val tr = pts.maxByOrNull { it.x - it.y }!!
        val bl = pts.minByOrNull { it.x - it.y }!!
        return listOf(tl, tr, br, bl)
    }

    /** Vrai si les 4 points forment un quadrilatère convexe (produits vectoriels de même signe). */
    fun isConvexQuad(pts: List<Pt>): Boolean {
        if (pts.size != 4) return false
        var positive = false
        var negative = false
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (cross > 0f) positive = true
            if (cross < 0f) negative = true
            if (positive && negative) return false
        }
        return true
    }

    /**
     * Inclinaison (degrés, signée) du document par rapport à l'horizontale écran, ramenée dans
     * [-45°, +45°]. Médiane des 4 arêtes repliées : robuste à l'ordre des coins et aux rotations
     * jusqu'à ±45° (une arête quasi verticale est repliée sur l'horizontale).
     */
    fun quadTiltDeg(pts: List<Pt>): Float {
        if (pts.size != 4) return Float.NaN
        val angles = FloatArray(4) { i ->
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            foldToHorizontal(Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat())
        }
        angles.sort()
        return (angles[1] + angles[2]) / 2f
    }

    /** Replie un angle quelconque sur l'horizontale la plus proche, dans [-45°, +45°]. */
    fun foldToHorizontal(deg: Float): Float {
        var a = deg % 90f
        if (a > 45f) a -= 90f
        if (a <= -45f) a += 90f
        return a
    }

    /** Aligné si l'inclinaison est connue et |tilt| ≤ tolérance. */
    fun isAligned(tiltDeg: Float, toleranceDeg: Float = 2f): Boolean =
        !tiltDeg.isNaN() && abs(tiltDeg) <= toleranceDeg

    /**
     * Tourne les points de `rotationDegrees` (sens horaire, convention CameraX ImageInfo) pour les
     * amener dans le repère écran. Retourne les points redressés et les dimensions de l'image redressée.
     */
    fun rotateToUpright(pts: List<Pt>, rotationDegrees: Int, srcW: Int, srcH: Int): Pair<List<Pt>, Pair<Int, Int>> {
        val r = ((rotationDegrees % 360) + 360) % 360
        return when (r) {
            90 -> pts.map { Pt(srcH - 1f - it.y, it.x) } to (srcH to srcW)
            180 -> pts.map { Pt(srcW - 1f - it.x, srcH - 1f - it.y) } to (srcW to srcH)
            270 -> pts.map { Pt(it.y, srcW - 1f - it.x) } to (srcH to srcW)
            else -> pts to (srcW to srcH)
        }
    }

    /**
     * Inverse exact de [rotateToUpright] : point du repère écran (redressé, dimensions
     * uprightW = [srcH] si rotation 90/270 sinon [srcW]) → point du repère CAPTEUR brut.
     * Nécessaire pour toute re-détection ciblée faite sur la trame brute (crop ROI).
     */
    fun unrotateToRaw(p: Pt, rotationDegrees: Int, srcW: Int, srcH: Int): Pt {
        val r = ((rotationDegrees % 360) + 360) % 360
        return when (r) {
            90 -> Pt(p.y, srcH - 1f - p.x)
            180 -> Pt(srcW - 1f - p.x, srcH - 1f - p.y)
            270 -> Pt(srcW - 1f - p.y, p.x)
            else -> p
        }
    }

    /** Projette un quad « image redressée » dans la vue, avec le cadrage FILL_CENTER de PreviewView. */
    fun mapToView(pts: List<Pt>, srcW: Int, srcH: Int, viewW: Float, viewH: Float): List<Pt> {
        if (srcW <= 0 || srcH <= 0 || viewW <= 0f || viewH <= 0f) return emptyList()
        val scale = maxOf(viewW / srcW, viewH / srcH)
        val dx = (viewW - srcW * scale) / 2f
        val dy = (viewH - srcH * scale) / 2f
        return pts.map { Pt(it.x * scale + dx, it.y * scale + dy) }
    }

    /**
     * Variante SCALAIRE de [mapToView] pour les appels PAR FRAME de la boucle de rendu : un point,
     * résultat écrit dans [out] — ni liste ni [Pt] alloués (revue N5).
     * @return false si la géométrie est inutilisable (rien n'est écrit).
     */
    fun mapPointToView(
        x: Float, y: Float, srcW: Int, srcH: Int, viewW: Float, viewH: Float, out: FloatArray
    ): Boolean {
        if (srcW <= 0 || srcH <= 0 || viewW <= 0f || viewH <= 0f || out.size < 2) return false
        val scale = maxOf(viewW / srcW, viewH / srcH)
        out[0] = x * scale + (viewW - srcW * scale) / 2f
        out[1] = y * scale + (viewH - srcH * scale) / 2f
        return true
    }

    /** Inverse de [mapToView] : point de la vue → point de l'image redressée (null si taille invalide). */
    fun unmapFromView(p: Pt, srcW: Int, srcH: Int, viewW: Float, viewH: Float): Pt? {
        if (srcW <= 0 || srcH <= 0 || viewW <= 0f || viewH <= 0f) return null
        val scale = maxOf(viewW / srcW, viewH / srcH)
        val dx = (viewW - srcW * scale) / 2f
        val dy = (viewH - srcH * scale) / 2f
        return Pt((p.x - dx) / scale, (p.y - dy) / scale)
    }

    /** Test d'impact point-dans-polygone (lancer de rayon) — hit-test du tap sur un quad détecté. */
    fun pointInPolygon(p: Pt, poly: List<Pt>): Boolean {
        if (poly.size < 3) return false
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[j]
            if ((a.y > p.y) != (b.y > p.y) &&
                p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x
            ) inside = !inside
            j = i
        }
        return inside
    }

    /** Aire d'un polygone par la formule du lacet (toujours ≥ 0). */
    fun polygonArea(pts: List<Pt>): Float {
        if (pts.size < 3) return 0f
        var sum = 0f
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            sum += a.x * b.y - b.x * a.y
        }
        return abs(sum) / 2f
    }

    /** Distance du centroïde d'un polygone à [p] (Float.MAX_VALUE si le polygone est vide). */
    fun centroidDist(pts: List<Pt>, p: Pt): Float {
        if (pts.isEmpty()) return Float.MAX_VALUE
        var cx = 0f
        var cy = 0f
        for (q in pts) { cx += q.x; cy += q.y }
        val n = pts.size.toFloat()
        return kotlin.math.hypot(cx / n - p.x, cy / n - p.y)
    }

    /**
     * Candidat à ancrer sous le doigt (double tap), parmi [cands] dont les coins sont donnés par
     * [poly].
     *
     * Règle : le PLUS GRAND polygone qui contient [p] — c'est la page. Le plus petit accrochait un
     * rectangle interne (étiquette, bloc de texte) au lieu du document entier. Sans candidat
     * contenant [p], repli sur le polygone dont le centroïde est le plus proche, à condition que
     * cette distance soit ≤ [fallbackRadius] (NaN ou ≤ 0 ⇒ aucun repli). null si rien d'exploitable.
     */
    fun <T> pickBestAt(p: Pt, cands: List<T>, fallbackRadius: Float = Float.NaN, poly: (T) -> List<Pt>): T? {
        val valid = cands.filter { poly(it).size >= 3 }   // un « polygone » à < 3 points n'existe pas
        if (valid.isEmpty()) return null
        val containing = valid.filter { pointInPolygon(p, poly(it)) }
        if (containing.isNotEmpty()) return containing.maxByOrNull { polygonArea(poly(it)) }
        if (fallbackRadius.isNaN() || fallbackRadius <= 0f) return null
        val nearest = valid.minByOrNull { centroidDist(poly(it), p) } ?: return null
        return if (centroidDist(poly(nearest), p) <= fallbackRadius) nearest else null
    }

    /** Angle intérieur (degrés) au sommet [i] d'un polygone fermé, entre arête précédente et suivante. */
    fun interiorAngleDeg(pts: List<Pt>, i: Int): Float {
        if (pts.size < 3) return Float.NaN
        val p = pts[i]
        val a = pts[(i + pts.size - 1) % pts.size]
        val b = pts[(i + 1) % pts.size]
        val ax = a.x - p.x
        val ay = a.y - p.y
        val bx = b.x - p.x
        val by = b.y - p.y
        val na = kotlin.math.hypot(ax, ay)
        val nb = kotlin.math.hypot(bx, by)
        if (na <= 1e-4f || nb <= 1e-4f) return 180f // sommet dégénéré → écart maximal
        val cosT = ((ax * bx + ay * by) / (na * nb)).coerceIn(-1f, 1f)
        return Math.toDegrees(kotlin.math.acos(cosT).toDouble()).toFloat()
    }

    /** Écart maximal (degrés) entre les angles intérieurs d'un quad et 90° ; NaN si ce n'est pas un quad. */
    fun maxAngleDeviationDeg(pts: List<Pt>): Float {
        if (pts.size != 4) return Float.NaN
        var worst = 0f
        for (i in 0 until 4) worst = maxOf(worst, abs(interiorAngleDeg(pts, i) - 90f))
        return worst
    }

    /** Vrai si les 4 angles du quad restent à ±[maxDevDeg] de 90° (score de forme de la détection). */
    fun isRectangleLike(pts: List<Pt>, maxDevDeg: Float): Boolean {
        val dev = maxAngleDeviationDeg(pts)
        return !dev.isNaN() && dev <= maxDevDeg
    }

    /**
     * Aire du plus petit rectangle orienté contenant le polygone (approche « rotating calipers »
     * par arête : pour un polygone convexe, le rectangle minimal a un côté colinéaire à une arête).
     * 0 si le polygone est dégénéré.
     */
    fun minAreaRectArea(pts: List<Pt>): Float {
        if (pts.size < 3) return 0f
        var best = Float.MAX_VALUE
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = kotlin.math.hypot(dx, dy)
            if (len < 1e-4f) continue
            val ux = dx / len
            val uy = dy / len
            var minU = Float.MAX_VALUE; var maxU = -Float.MAX_VALUE
            var minV = Float.MAX_VALUE; var maxV = -Float.MAX_VALUE
            for (p in pts) {
                val u = p.x * ux + p.y * uy
                val v = -p.x * uy + p.y * ux
                if (u < minU) minU = u; if (u > maxU) maxU = u
                if (v < minV) minV = v; if (v > maxV) maxV = v
            }
            val area = (maxU - minU) * (maxV - minV)
            if (area > 0f && area < best) best = area
        }
        return if (best == Float.MAX_VALUE) 0f else best
    }

    /** Rapport du plus long côté au plus court d'un polygone (garde-fou anti « tranche » aberrante). */
    fun maxSideRatio(pts: List<Pt>): Float {
        if (pts.size < 3) return Float.MAX_VALUE
        var maxSide = 0f
        var minSide = Float.MAX_VALUE
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            val len = kotlin.math.hypot(b.x - a.x, b.y - a.y)
            if (len > maxSide) maxSide = len
            if (len < minSide) minSide = len
        }
        return if (minSide < 1e-4f) Float.MAX_VALUE else maxSide / minSide
    }

    /**
     * Réduit un contour polygonal de 4 à 6 sommets à un quadrilatère : fusionne itérativement le
     * sommet dont la suppression retire le moins d'aire (coins arrondis, bords bruités), puis
     * valide la forme (convexité, angles à ±[maxDevDeg] de 90°, rectangularité ≥ [minRectangularity]
     * et rapport de côtés ≤ [maxSideRatioLimit] — garde-fous anti faux positifs).
     * null si le résultat n'est pas un quad crédible.
     */
    fun quadFromPolygon(
        pts: List<Pt>,
        maxDevDeg: Float = 45f,
        minRectangularity: Float = 0.55f,
        maxSideRatioLimit: Float = 10f
    ): List<Pt>? {
        if (pts.size < 4) return null
        val work = pts.toMutableList()
        // Points quasi confondus (contour bruité) : on les retire d'abord.
        var removed = true
        while (removed && work.size > 3) {
            removed = false
            for (i in work.indices) {
                val j = (i + 1) % work.size
                if (kotlin.math.hypot(work[i].x - work[j].x, work[i].y - work[j].y) < 2f) {
                    work.removeAt(j); removed = true; break
                }
            }
        }
        while (work.size > 4) {
            var worstIdx = -1
            var worstArea = Float.MAX_VALUE
            for (i in work.indices) {
                val a = work[(i + work.size - 1) % work.size]
                val b = work[i]
                val c = work[(i + 1) % work.size]
                val tri = abs((b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)) / 2f
                if (tri < worstArea) { worstArea = tri; worstIdx = i }
            }
            if (worstIdx < 0) break
            work.removeAt(worstIdx)
        }
        if (work.size != 4) return null
        if (!isConvexQuad(work)) return null
        if (!isRectangleLike(work, maxDevDeg)) return null
        val rectArea = minAreaRectArea(work)
        if (rectArea <= 0f) return null
        val rectangularity = polygonArea(work) / rectArea
        if (rectangularity < minRectangularity || rectangularity > 1.05f) return null
        if (maxSideRatio(work) > maxSideRatioLimit) return null
        return work
    }

    /** Circularité d'un contour : 1 pour un cercle parfait, ~0,78 pour un carré. */
    fun circularity(area: Float, perimeter: Float): Float {
        if (perimeter <= 0f) return 0f
        return (4.0 * Math.PI * area / (perimeter.toDouble() * perimeter)).toFloat()
    }

    // ---------------------------------------------------------------------------------------
    // Ancrage sur trait (double tap) : segment, orientation, redressement du cadre
    // ---------------------------------------------------------------------------------------

    /** Longueur du segment [a,b]. */
    fun segmentLength(a: Pt, b: Pt): Float = kotlin.math.hypot(b.x - a.x, b.y - a.y)

    /** Distance signée d'un point à la DROITE infinie passant par (a,b) (0 si segment dégénéré). */
    fun signedDistanceToLine(p: Pt, a: Pt, b: Pt): Float {
        val len = segmentLength(a, b)
        if (len < 1e-4f) return 0f
        val ux = (b.x - a.x) / len
        val uy = (b.y - a.y) / len
        return (p.x - a.x) * -uy + (p.y - a.y) * ux
    }

    /** Distance absolue d'un point à la DROITE infinie (a,b) — sert à définir la bande de recherche. */
    fun distanceToLine(p: Pt, a: Pt, b: Pt): Float = abs(signedDistanceToLine(p, a, b))

    /** Distance d'un point au SEGMENT [a,b] — sert au hit-test du double tap sur un trait. */
    fun distanceToSegment(p: Pt, a: Pt, b: Pt): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val l2 = dx * dx + dy * dy
        if (l2 < 1e-6f) return kotlin.math.hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / l2).coerceIn(0f, 1f)
        return kotlin.math.hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    /**
     * Fraction des points du contour situés à ≤ [maxDist] d'une arête du quad.
     * Une vraie page ≈ 1.0 ; un objet rond ou un L donne une fraction faible (mesuré 0.12–0.37).
     * Garde-fou anti « quad inventé » (Michel, revue 2026-12-08).
     */
    fun contourSupport(contour: List<Pt>, quad: List<Pt>, maxDist: Float): Float {
        if (contour.isEmpty() || quad.size != 4) return 0f
        var ok = 0
        for (p in contour) {
            var minD = Float.MAX_VALUE
            for (i in 0 until 4) {
                val d = distanceToSegment(p, quad[i], quad[(i + 1) % 4])
                if (d < minD) minD = d
            }
            if (minD <= maxDist) ok++
        }
        return ok.toFloat() / contour.size
    }

    /**
     * Confiance de forme PAR COIN : pour chaque coin, part de la longueur des DEUX arêtes adjacentes
     * réellement couverte par des points de contour (à ≤ [maxDist] de l'arête).
     *
     * Différence avec [contourSupport] : celui-ci répond « ce quad est-il globalement soutenu ? »
     * (un scalaire, garde-fou anti faux positif), celui-là répond « quel COIN est réellement
     * observé ? » — un coin occulté, flou ou inventé par approxPolyDP a ses arêtes non couvertes
     * et sort à 0, alors que les trois autres coins restent à ~1. C'est exactement le poids
     * d'attraction par coin du prior rigide (P3) : un coin faible ne doit pas dicter la forme.
     *
     * Le calcul est en O(points × 4 arêtes), même coût que [contourSupport] ; il n'est demandé
     * que pour le candidat RETENU (un quad par frame au plus).
     */
    fun cornerSupport(contour: List<Pt>, quad: List<Pt>, maxDist: Float): FloatArray {
        if (quad.size != 4) return FloatArray(4) { 1f }
        val along = Array(4) { ArrayList<Float>() }
        for (p in contour) {
            for (i in 0 until 4) {
                val a = quad[i]
                val b = quad[(i + 1) % 4]
                val dx = b.x - a.x
                val dy = b.y - a.y
                val l2 = dx * dx + dy * dy
                if (l2 < 1e-6f) continue
                val t = ((p.x - a.x) * dx + (p.y - a.y) * dy) / l2
                if (t < 0f || t > 1f) continue
                val ex = a.x + t * dx - p.x
                val ey = a.y + t * dy - p.y
                if (ex * ex + ey * ey <= maxDist * maxDist) along[i].add(t)
            }
        }
        val cover = FloatArray(4) { i ->
            val len = segmentLength(quad[i], quad[(i + 1) % 4])
            // Un point couvre ±maxDist le long de l'arête : exprimé en fraction d'arête.
            val delta = if (len > 1e-4f) maxDist / len else 0.5f
            coveredFraction(along[i], delta)
        }
        // Coin i = moyenne des deux arêtes qui l'encadrent (i-1 et i).
        return FloatArray(4) { i -> ((cover[(i + 3) % 4] + cover[i]) * 0.5f).coerceIn(0f, 1f) }
    }

    /** Part de [0,1] couverte par les intervalles [t ± delta] des positions triées. */
    private fun coveredFraction(ts: MutableList<Float>, delta: Float): Float {
        if (ts.isEmpty()) return 0f
        ts.sort()
        var covered = 0f
        var start = ts[0] - delta
        var end = ts[0] + delta
        for (k in 1 until ts.size) {
            val s = ts[k] - delta
            val e = ts[k] + delta
            if (s > end) {
                covered += end - start
                start = s
                end = e
            } else if (e > end) {
                end = e
            }
        }
        covered += end - start
        return covered.coerceIn(0f, 1f)
    }

    /**
     * Inclinaison du trait repliée comme [foldToHorizontal] : un trait HORIZONTAL comme un trait
     * VERTICAL donnent ~0° (même axe de référence), un diagonal donne ~±45°.
     */
    fun lineTiltDeg(a: Pt, b: Pt): Float {
        if (segmentLength(a, b) < 1e-3f) return Float.NaN
        return foldToHorizontal(Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat())
    }

    /** Vrai si le trait est quasi horizontal OU vertical (axe fiable pour redresser le cadre). */
    fun isAxisLine(a: Pt, b: Pt, toleranceDeg: Float = 15f): Boolean {
        val t = lineTiltDeg(a, b)
        return !t.isNaN() && abs(t) <= toleranceDeg
    }

    /**
     * Candidat trait à ancrer sous un point : parmi des segments de longueur ≥ [minLen] dont la
     * distance au point est ≤ [maxDist], retient le PLUS LONG. null si aucun.
     */
    fun pickLineAt(p: Pt, lines: List<List<Pt>>, maxDist: Float, minLen: Float): List<Pt>? {
        var best: List<Pt>? = null
        var bestLen = 0f
        for (l in lines) {
            if (l.size < 2) continue
            val len = segmentLength(l[0], l[1])
            if (len < minLen) continue
            if (distanceToSegment(p, l[0], l[1]) > maxDist) continue
            if (len > bestLen) { bestLen = len; best = listOf(l[0], l[1]) }
        }
        return best
    }

    /**
     * Redresse un quad sur un trait ancré : l'arête la plus proche du trait est rendue parallèle au
     * trait (rotation du quad entier autour de son centroïde — la forme rectangulaire est préservée)
     * puis translatée sur la droite du trait. null si l'arête s'écarte de plus de [maxAngleDeg] du
     * trait (le trait n'est alors qu'un repère visuel) ou si la translation dépasserait
     * [maxShiftPx] (garde-fou anti saut).
     */
    fun snapQuadToLine(
        quad: List<Pt>,
        a: Pt,
        b: Pt,
        maxAngleDeg: Float = 12f,
        maxShiftPx: Float = Float.MAX_VALUE
    ): List<Pt>? {
        if (quad.size != 4) return null
        val len = segmentLength(a, b)
        if (len < 1e-3f) return null
        var edge = -1
        var bestD = Float.MAX_VALUE
        for (i in 0 until 4) {
            val p = quad[i]
            val q = quad[(i + 1) % 4]
            val d = (distanceToLine(p, a, b) + distanceToLine(q, a, b)) / 2f
            if (d < bestD) { bestD = d; edge = i }
        }
        if (edge < 0) return null
        val p = quad[edge]
        val q = quad[(edge + 1) % 4]
        val angEdge = Math.toDegrees(atan2((q.y - p.y).toDouble(), (q.x - p.x).toDouble())).toFloat()
        val angLine = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
        var delta = (angEdge - angLine) % 180f
        if (delta > 90f) delta -= 180f
        if (delta <= -90f) delta += 180f
        if (abs(delta) > maxAngleDeg) return null
        val cx = quad.sumOf { it.x.toDouble() }.toFloat() / 4f
        val cy = quad.sumOf { it.y.toDouble() }.toFloat() / 4f
        val rad = Math.toRadians(-delta.toDouble())
        val c = kotlin.math.cos(rad).toFloat()
        val s = kotlin.math.sin(rad).toFloat()
        val rotated = quad.map {
            val dx = it.x - cx
            val dy = it.y - cy
            Pt(cx + dx * c - dy * s, cy + dx * s + dy * c)
        }
        val mp = Pt(
            (rotated[edge].x + rotated[(edge + 1) % 4].x) / 2f,
            (rotated[edge].y + rotated[(edge + 1) % 4].y) / 2f
        )
        val d = signedDistanceToLine(mp, a, b)
        if (abs(d) > maxShiftPx) return null
        val nx = -(b.y - a.y) / len
        val ny = (b.x - a.x) / len
        return rotated.map { Pt(it.x - d * nx, it.y - d * ny) }
    }

    /**
     * Découpe le segment [a,b] au rectangle (0..w-1, 0..h-1) par l'algorithme de Liang–Barsky.
     * null si le segment est entièrement hors du cadre.
     */
    fun clipSegmentToRect(a: Pt, b: Pt, w: Int, h: Int): Pair<Pt, Pt>? {
        if (w <= 0 || h <= 0) return null
        var t0 = 0f
        var t1 = 1f
        val dx = b.x - a.x
        val dy = b.y - a.y
        val pArr = floatArrayOf(-dx, dx, -dy, dy)
        val qArr = floatArrayOf(a.x, (w - 1).toFloat() - a.x, a.y, (h - 1).toFloat() - a.y)
        for (i in 0 until 4) {
            val p = pArr[i]
            val q = qArr[i]
            if (abs(p) < 1e-6f) {
                if (q < 0f) return null
                continue
            }
            val r = q / p
            if (p < 0f) {
                if (r > t1) return null
                if (r > t0) t0 = r
            } else {
                if (r < t0) return null
                if (r < t1) t1 = r
            }
        }
        return Pt(a.x + t0 * dx, a.y + t0 * dy) to Pt(a.x + t1 * dx, a.y + t1 * dy)
    }
}
