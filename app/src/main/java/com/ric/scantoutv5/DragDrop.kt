package com.ric.scantoutv5

/**
 * Logique pure du glisser-déposer de l'historique (aucune dépendance Android) :
 *  - zone de défilement automatique en haut/bas de la liste ;
 *  - résolution de la cible sous le point AU MOMENT DU DROP (la liste a pu défiler sous un doigt
 *    immobile depuis le dernier événement de mouvement : une cible mémorisée serait périmée).
 */
object DragDrop {

    /** Rectangle en coordonnées racine (mêmes coordonnées que boundsInRoot). */
    data class DragRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
        val area: Float get() = width * height
        fun contains(x: Float, y: Float): Boolean = x >= left && x <= right && y >= top && y <= bottom
    }

    /** -1 = défiler vers le haut, 1 = vers le bas, 0 = hors zone. */
    fun zoneEdge(y: Float, top: Float, bottom: Float, zone: Float): Int = when {
        zone <= 0f || bottom <= top -> 0
        y < top + zone -> -1
        y > bottom - zone -> 1
        else -> 0
    }

    data class DropTarget(val groupId: String? = null, val pageName: String? = null)

    /**
     * Cible sous le point (x, y) : la plus PETITE zone contenant le point, groupes et pages
     * confondus (un groupe déplié a des lignes enfants plus petites que son en-tête ; en cas de
     * chevauchement, la plus petite gagne). Les groupes source/descendants et la page glissée
     * sont exclus.
     */
    fun resolve(
        x: Float, y: Float,
        groups: Map<String, DragRect>,
        pages: Map<String, DragRect>,
        excludedGroups: Set<String> = emptySet(),
        excludedPages: Set<String> = emptySet(),
        dragSourceGroup: String? = null,
        dragGroupId: String? = null,
    ): DropTarget {
        val g = groups.entries
            .filter {
                it.key !in excludedGroups && it.key != dragSourceGroup && it.key != dragGroupId &&
                    it.value.contains(x, y)
            }
            .minByOrNull { it.value.area }
        val p = pages.entries
            .filter { it.key !in excludedPages && it.value.contains(x, y) }
            .minByOrNull { it.value.area }
        val gArea = g?.value?.area ?: Float.MAX_VALUE
        val pArea = p?.value?.area ?: Float.MAX_VALUE
        return when {
            g == null && p == null -> DropTarget()
            gArea <= pArea -> DropTarget(groupId = g?.key)
            else -> DropTarget(pageName = p?.key)
        }
    }
}
