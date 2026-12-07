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
}
