package com.ric.scantoutv5

/**
 * Quad de recadrage (NDF 7a) : repère de l'image **analysée** → fenêtre **visible** → coordonnées
 * **normalisées** de la photo enregistrée, puis **rotation**.
 *
 * Repères mis en jeu (aucune conversion cachée) :
 * - **analyse** : `DocFrame.quad`, en pixels de l'image redressée (`DocFrame.width` × `height`),
 *   même cadrage que la preview (analyse et capture en 16:9 dans `CameraScreen`) ;
 * - **fenêtre visible** : celle de `PreviewView` (FILL_CENTER) ; `cropToPreviewView` recadre la
 *   photo à cet aspect, donc les proportions de la vue SONT celles de la photo enregistrée ;
 * - **normalisé** : `u,v ∈ [0,1]` dans cette fenêtre (0,0 = coin haut-gauche). Un point de
 *   l'image peut sortir de [0,1] : en FILL_CENTER l'image déborde la vue sur un axe — cette
 *   partie n'est pas dans la photo, c'est [boundsOf] qui borne au moment de recadrer ;
 * - **rotation** : rotation HORAIRE de l'image affichée, même sens que
 *   [OcrSelectionStore.rotateRect] (`Matrix.postRotate(+degrees)`).
 *
 * Le quad est un **paramètre réversible** : jamais de warp cuit dans le JPEG.
 * Pur Kotlin (aucune dépendance Android) → testable en JVM.
 */
object QuadMapping {

    /**
     * Gate Ric : un quad n'est mémorisé que **verrouillé** et **non approximé**. Le support de
     * contour ≥ 0,75 est déjà appliqué en amont par `SUPPORT_MIN_RATIO` (filtre interne de
     * `DocDetector`) : aucun champ à exposer ici.
     *
     * Cas `manual == true` (ancrage par double tap) : **accepté**, ce n'est pas un critère
     * d'exclusion. C'est un choix explicite de l'utilisateur, le quad manuel suit le même verrou
     * LK et n'est jamais `approx` ; la condition d'ancrage déjà utilisée par l'UI est exactement
     * `manual && lockState == LOCKED && !approx`. Le gate reste donc `LOCKED && !approx`, sans
     * regarder `manual`.
     */
    fun fiable(lockState: DocLockState, approx: Boolean): Boolean =
        lockState == DocLockState.LOCKED && !approx

    /**
     * Quad analysé (4 points px) → 8 proportions `u0,v0,…,u3,v3` dans la fenêtre visible.
     * Même projection FILL_CENTER que [DocGeometry.mapToView] (donc que `cropToPreviewView`).
     * null si le quad n'a pas 4 points ou si une dimension est invalide.
     */
    fun toVisibleNormalized(quad: List<Pt>, srcW: Int, srcH: Int, viewW: Int, viewH: Int): FloatArray? {
        if (quad.size != 4 || srcW <= 0 || srcH <= 0 || viewW <= 0 || viewH <= 0) return null
        val mapped = DocGeometry.mapToView(quad, srcW, srcH, viewW.toFloat(), viewH.toFloat())
        if (mapped.size != 4) return null
        val out = FloatArray(8)
        for (i in 0 until 4) {
            out[2 * i] = mapped[i].x / viewW
            out[2 * i + 1] = mapped[i].y / viewH
        }
        return out
    }

    /**
     * Rectangle englobant `l,t,r,b` d'un quad normalisé — ce que consomme le recadrage.
     * [clamp] = true borne à [0,1] (la photo enregistrée s'arrête aux bords de la vue ; un coin
     * hors champ ne peut pas être recadré au-delà du pixel existant).
     * null si le tableau ne fait pas 8 flottants.
     */
    fun boundsOf(quad: FloatArray?, clamp: Boolean = true): FloatArray? {
        if (quad == null || quad.size != 8) return null
        var l = Float.MAX_VALUE
        var t = Float.MAX_VALUE
        var r = -Float.MAX_VALUE
        var b = -Float.MAX_VALUE
        for (i in 0 until 4) {
            val u = quad[2 * i]
            val v = quad[2 * i + 1]
            if (u < l) l = u
            if (u > r) r = u
            if (v < t) t = v
            if (v > b) b = v
        }
        if (clamp) {
            return floatArrayOf(
                l.coerceIn(0f, 1f), t.coerceIn(0f, 1f),
                r.coerceIn(0f, 1f), b.coerceIn(0f, 1f)
            )
        }
        return floatArrayOf(l, t, r, b)
    }

    /**
     * Quad normalisé après rotation HORAIRE de l'image de [degrees]° — même sens que
     * [OcrSelectionStore.rotateRect] (qui s'applique au rectangle englobant).
     * null si le quad ne fait pas 8 flottants ou si [degrees] n'est pas un multiple de 90.
     */
    fun rotate(quad: FloatArray, degrees: Int): FloatArray? {
        if (quad.size != 8) return null
        val d = ((degrees % 360) + 360) % 360
        if (d % 90 != 0) return null
        val out = FloatArray(8)
        for (i in 0 until 4) {
            val u = quad[2 * i]
            val v = quad[2 * i + 1]
            // Rotation horaire : (u,v) -> (1-v, u) [90°], (1-u, 1-v) [180°], (v, 1-u) [270°].
            when (d) {
                0 -> { out[2 * i] = u; out[2 * i + 1] = v }
                90 -> { out[2 * i] = 1f - v; out[2 * i + 1] = u }
                180 -> { out[2 * i] = 1f - u; out[2 * i + 1] = 1f - v }
                270 -> { out[2 * i] = v; out[2 * i + 1] = 1f - u }
            }
        }
        return out
    }
}
