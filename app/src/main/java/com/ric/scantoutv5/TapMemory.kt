package com.ric.scantoutv5

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Références de la cible désignée au doigt.
 *
 * Ce n'est PAS une mémoire dans le temps : elle ne sert qu'à tenir ce que l'utilisateur a montré
 * jusqu'à ce que l'objet soit accroché. Dès l'accroche elle est vidée, et le tap suivant repart
 * de zéro.
 *
 * Deux choses sont retenues par tap :
 *  - le POINT touché, qui recentre la recherche sur ce que l'utilisateur vise ;
 *  - la SIGNATURE de la forme (aire relative, allongement, angle modulo 90), invariante au
 *    déplacement et à l'échelle, qui fait repasser l'objet devant les autres candidats.
 *
 * 1 tap = hypothèse (0,35), 2 = confirmation (0,6), 3 = certitude (1). Huit formes au plus.
 * Objet pur (aucun import Android) : testable en JVM.
 */
object TapMemory {

    /** Nombre de taps sur une même forme à partir duquel l'objet est prioritaire absolu. */
    const val TAPS_CONNUS = 3

    /** Nombre d'objets retenus au maximum (les plus anciens sortent). */
    const val MAX_OBJETS = 8

    /** Écart (px image) au-delà duquel un nouveau tap désigne un autre objet. */
    var SAUT_POINT = 300f

    /** Tolérances de rapprochement entre deux signatures. */
    const val TOL_AIRE = 0.35f
    const val TOL_ALLONGEMENT = 0.25f
    const val TOL_ANGLE_DEG = 12f

    /** Signature d'un quadrilatère : indépendante de la position et de la résolution. */
    class Signature(val aire: Float, val allongement: Float, val angleDeg: Float)

    private class Entree(val sig: Signature, var taps: Int)

    private val entrees = ArrayList<Entree>()
    private val points = ArrayList<Pt>()

    /** Vide les références : appelé à l'accroche, au changement de mode, au décrochage. */
    fun clear() {
        entrees.clear()
        points.clear()
    }

    fun size(): Int = entrees.size

    fun pointCount(): Int = points.size

    /** Barycentre des points touchés, ou null si l'utilisateur n'a rien montré. */
    fun centre(): Pt? {
        if (points.isEmpty()) return null
        var sx = 0.0
        var sy = 0.0
        for (p in points) {
            sx += p.x
            sy += p.y
        }
        return Pt((sx / points.size).toFloat(), (sy / points.size).toFloat())
    }

    /**
     * Retient un point touché (repère CAPTEUR) : recentre la recherche tant que rien n'accroche.
     *
     * [refonte] : un tap à plus de [SAUT_POINT] de diagonale du point précédent désigne un AUTRE
     * objet. Les références de l'ancien sont abandonnées, sinon le barycentre restait coincé entre
     * deux objets et la recherche ne savait plus où regarder.
     */
    fun addPoint(p: Pt, refonte: Boolean = false) {
        val dernier = points.lastOrNull()
        if (refonte || (dernier != null && hypot((p.x - dernier.x).toDouble(), (p.y - dernier.y).toDouble()) > SAUT_POINT)) {
            points.clear()
        }
        points.add(p)
        while (points.size > 8) points.removeAt(0)
    }

    /**
     * Enregistre la forme touchée (repère CAPTEUR, comme la détection) et renvoie le nombre de
     * taps cumulés sur cette forme.
     */
    fun record(pts: List<Pt>, w: Int, h: Int): Int {
        if (pts.size != 4) return 0
        val sig = signature(pts, w, h)
        val e = entrees.firstOrNull { correspond(it.sig, sig) }
        if (e != null) {
            e.taps++
            return e.taps
        }
        entrees.add(Entree(sig, 1))
        while (entrees.size > MAX_OBJETS) entrees.removeAt(0)
        return 1
    }

    /** Bonus de sélection entre 0 et 1 : nul si la forme n'a jamais été montrée. */
    fun bonus(pts: List<Pt>, w: Int, h: Int): Float {
        if (entrees.isEmpty() || pts.size != 4) return 0f
        val sig = signature(pts, w, h)
        val e = entrees.firstOrNull { correspond(it.sig, sig) } ?: return 0f
        return when {
            e.taps >= TAPS_CONNUS -> 1f
            e.taps == 2 -> 0.6f
            else -> 0.35f
        }
    }

    /** Nombre de taps déjà enregistrés pour cette forme (0 si inconnue). */
    fun taps(pts: List<Pt>, w: Int, h: Int): Int {
        if (pts.size != 4) return 0
        val sig = signature(pts, w, h)
        return entrees.firstOrNull { correspond(it.sig, sig) }?.taps ?: 0
    }

    fun signature(pts: List<Pt>, w: Int, h: Int): Signature {
        val aire = abs(DocGeometry.polygonArea(pts))
        val aireRel = if (w > 0 && h > 0) aire / (w.toFloat() * h.toFloat()) else 0f
        var coteMin = Float.MAX_VALUE
        var coteMax = 0f
        var angleRef = 0f
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val d = hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()).toFloat()
            if (d > 0f) {
                if (d < coteMin) coteMin = d
                if (d > coteMax) {          // le côté le plus long porte l'orientation
                    coteMax = d
                    angleRef = Math.toDegrees(
                        kotlin.math.atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())
                    ).toFloat()
                }
            }
        }
        if (coteMax <= 0f || coteMin == Float.MAX_VALUE) return Signature(aireRel, 1f, 0f)
        // Un quadrilatère se répète tous les 90° : l'angle est ramené dans [0, 90).
        val angle = ((angleRef % 90f) + 90f) % 90f
        return Signature(aireRel, coteMax / coteMin, angle)
    }

    private fun correspond(a: Signature, b: Signature): Boolean {
        if (a.aire <= 0f || b.aire <= 0f) return false
        val da = abs(a.aire - b.aire) / maxOf(a.aire, b.aire)
        if (da > TOL_AIRE) return false
        val dl = abs(a.allongement - b.allongement) / maxOf(a.allongement, b.allongement)
        if (dl > TOL_ALLONGEMENT) return false
        var dAngle = abs(a.angleDeg - b.angleDeg)
        if (dAngle > 45f) dAngle = 90f - dAngle      // 89° et 1° sont voisins
        return dAngle <= TOL_ANGLE_DEG
    }
}
