package com.ric.scantoutv5.receipt

import java.time.LocalDate

/** Groupe vu par les suggestions par date : son id, son nom, son éventuelle réf WO et ses pages. */
data class GroupeDate(
    val id: String,
    val nom: String,
    val refWo: String? = null,
    val pages: List<String> = emptyList(),
)

/** Groupe du même jour qu'une fiche NDF, avec le nombre de ses captures datées de ce jour. */
data class SuggestionGroupe(
    val id: String,
    val nom: String,
    val refWo: String?,
    val nbCaptures: Int,
)

/**
 * Suggestions affichées sur une fiche NDF : les groupes qui contiennent au moins une capture à la
 * date de la fiche (la date fait le lien avec le rapport WO importé, qui est rattaché au groupe
 * du jour). Les groupes qui portent une référence WO passent devant.
 */
object NdfSuggest {
    fun groupesDuJour(
        date: LocalDate?,
        groupes: List<GroupeDate>,
        dateDeCapture: (String) -> LocalDate?,
        exclureId: String? = null,
    ): List<SuggestionGroupe> {
        if (date == null) return emptyList()
        return groupes
            .filter { it.id != exclureId }
            .mapNotNull { g ->
                val n = g.pages.count { p -> dateDeCapture(p) == date }
                if (n > 0) SuggestionGroupe(g.id, g.nom, g.refWo?.takeIf { it.isNotBlank() }, n) else null
            }
            .sortedWith(
                compareByDescending<SuggestionGroupe> { it.refWo != null }
                    .thenByDescending { it.nbCaptures }
                    .thenBy { it.nom }
            )
    }
}
