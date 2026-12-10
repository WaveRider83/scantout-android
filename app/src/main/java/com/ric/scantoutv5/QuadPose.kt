package com.ric.scantoutv5

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Décomposition d'un quad (8 coordonnées, coins c0..c3 dans l'ordre cyclique de la détection) en
 * **pose de similarité** (4 DDL : centre, angle, échelle) et **forme canonique** (les 4 DDL
 * restants : rapport de côtés, cisaillement, perspective).
 *
 * C'est la brique du prior rigide (P3) : le cadre affiché suit la POSE (qui bouge vite, parce que
 * la main bouge) et laisse la FORME évoluer lentement. Deux quads successifs peuvent alors différer
 * d'une similitude pure sans que la forme « respire » — les quatre coins cessent d'être huit axes
 * indépendants sans pour autant interdire un document bombé ou vu en perspective (la forme garde
 * 4 DDL, ce n'est pas un simple rectangle rigide).
 *
 * Toutes les fonctions sont sans allocation quand l'appelant fournit les tableaux de sortie (la
 * boucle de dessin ne doit allouer aucune FloatArray par frame).
 */
internal object QuadPose {
    /**
     * Pose [cx, cy, angleRad, échelle] du quad [q]. L'échelle est la longueur moyenne d'arête ;
     * l'angle vient de la direction MOYENNE des deux paires d'arêtes opposées (robuste au bruit
     * quand une arête est courte, là où la direction d'une seule arête sauterait).
     */
    fun pose(q: FloatArray, out: FloatArray = FloatArray(4)): FloatArray {
        val cx = (q[0] + q[2] + q[4] + q[6]) * 0.25f
        val cy = (q[1] + q[3] + q[5] + q[7]) * 0.25f
        val ux = (q[2] - q[0]) + (q[4] - q[6])
        val uy = (q[3] - q[1]) + (q[5] - q[7])
        val vx = (q[4] - q[2]) + (q[6] - q[0])
        val vy = (q[5] - q[3]) + (q[7] - q[1])
        val ang = atan2(uy, ux)
        // |u| = 2 × longueur d'arête moyenne (paire 0-1/3-2) : 0,25 × (|u| + |v|) = moyenne d'arête.
        val scale = 0.25f * (hypot(ux, uy) + hypot(vx, vy))
        out[0] = cx
        out[1] = cy
        out[2] = ang
        out[3] = if (scale < 1e-3f) 1e-3f else scale
        return out
    }

    /**
     * Forme canonique du quad [q] vu depuis sa pose [p] : rotation de -[p][2], translation vers
     * l'origine, division par l'échelle. Invariante par similitude (translation, rotation, zoom).
     */
    fun shape(q: FloatArray, p: FloatArray, out: FloatArray = FloatArray(8)): FloatArray {
        val c = cos(p[2])
        val s = sin(p[2])
        val k = 1f / p[3]
        for (i in 0 until 4) {
            val dx = q[i * 2] - p[0]
            val dy = q[i * 2 + 1] - p[1]
            out[i * 2] = (c * dx + s * dy) * k
            out[i * 2 + 1] = (-s * dx + c * dy) * k
        }
        return out
    }

    /** Quad reconstruit depuis une forme canonique et une pose : inverse exact de [shape]. */
    fun compose(shape: FloatArray, p: FloatArray, out: FloatArray = FloatArray(8)): FloatArray {
        val c = cos(p[2])
        val s = sin(p[2])
        val k = p[3]
        for (i in 0 until 4) {
            val x = shape[i * 2]
            val y = shape[i * 2 + 1]
            out[i * 2] = p[0] + (c * x - s * y) * k
            out[i * 2 + 1] = p[1] + (s * x + c * y) * k
        }
        return out
    }

    /**
     * Interpolation de pose : centre et échelle linéaires, angle par le chemin le plus court
     * (sinon une mesure à ±180° ferait faire un tour complet au cadre).
     */
    fun blendPose(from: FloatArray, to: FloatArray, t: Float, out: FloatArray = FloatArray(4)): FloatArray {
        var d = to[2] - from[2]
        while (d > PI) d -= (2 * PI).toFloat()
        while (d < -PI) d += (2 * PI).toFloat()
        out[0] = from[0] + (to[0] - from[0]) * t
        out[1] = from[1] + (to[1] - from[1]) * t
        out[2] = from[2] + d * t
        out[3] = from[3] + (to[3] - from[3]) * t
        return out
    }
}
