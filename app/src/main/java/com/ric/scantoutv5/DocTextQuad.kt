package com.ric.scantoutv5

/**
 * Boîte englobante d'un bloc de texte (pixels, repère image redressé/écran).
 * Type local volontairement indépendant de `android.graphics.Rect` : la logique reste pure et
 * testable en JUnit JVM (aucun Android, aucun ML Kit).
 */
data class TextBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val area: Float get() = if (width <= 0f || height <= 0f) 0f else width * height
}

/**
 * Géométrie pure de la détection « document » par ML Kit Text Recognition.
 *
 * ML Kit ne fournit pas de contour de page : on prend l'union des boîtes de texte, on la dilate
 * d'une marge et on renvoie le rectangle axis-aligned correspondant. C'est volontairement le point
 * de comparaison avec le quad OpenCV (Canny + findContours), qui lui suit les bords du papier :
 * le quad ML Kit est toujours droit à l'écran (tilt = 0°, donc `aligned = true`).
 */
object DocTextQuad {

    /** Longueur minimale de texte reconnu (hors espaces) pour accepter la frame. */
    const val MIN_TEXT_CHARS = 12

    /** Surface minimale de l'union des boîtes, en fraction de la surface de la frame. */
    const val MIN_AREA_RATIO = 0.05f

    /** Marge ajoutée de chaque côté, en fraction de la largeur/hauteur de l'union. */
    const val MARGIN_RATIO = 0.06f

    /** Rectangle englobant l'union des boîtes non dégénérées, ou null si aucune. */
    fun union(boxes: List<TextBox>): TextBox? {
        val valid = boxes.filter { it.area > 0f }
        if (valid.isEmpty()) return null
        return TextBox(
            valid.minOf { it.left },
            valid.minOf { it.top },
            valid.maxOf { it.right },
            valid.maxOf { it.bottom }
        )
    }

    /**
     * Quad TL, TR, BR, BL dans le repère image redressé, ou null si la frame n'est pas un document :
     * aucun bloc de texte, texte reconnu < [MIN_TEXT_CHARS] caractères (hors espaces), ou union des
     * boîtes < [MIN_AREA_RATIO] de la surface de la frame.
     *
     * L'union est dilatée de [marginRatio] de sa propre largeur/hauteur de chaque côté (le texte ne
     * touche pas le bord du papier), puis bornée à l'image.
     */
    fun quad(
        boxes: List<TextBox>,
        textLength: Int,
        frameW: Int,
        frameH: Int,
        marginRatio: Float = MARGIN_RATIO
    ): List<Pt>? {
        if (frameW <= 0 || frameH <= 0) return null
        if (textLength < MIN_TEXT_CHARS) return null
        val u = union(boxes) ?: return null
        if (u.area < MIN_AREA_RATIO * frameW * frameH) return null

        val maxX = frameW.toFloat()
        val maxY = frameH.toFloat()
        val mx = u.width * marginRatio
        val my = u.height * marginRatio
        val left = (u.left - mx).coerceIn(0f, maxX)
        val top = (u.top - my).coerceIn(0f, maxY)
        val right = (u.right + mx).coerceIn(0f, maxX)
        val bottom = (u.bottom + my).coerceIn(0f, maxY)
        if (right <= left || bottom <= top) return null
        return listOf(Pt(left, top), Pt(right, top), Pt(right, bottom), Pt(left, bottom))
    }
}
