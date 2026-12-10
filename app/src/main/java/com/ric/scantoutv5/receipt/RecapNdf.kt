package com.ric.scantoutv5.receipt

import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Logique **pure** du récap NDF in-app (carte [NDF 9]).
 *
 * Une entrée = une fiche NDF ([TicketFiche], persistée par `TicketsStore`) + les notes dynamiques
 * de SA capture ([NotesCapture], persistées avec l'OCR). Aucune I/O, aucun import Android : le
 * regroupement, l'ordre et les totaux sont testables en JVM et identiques à ce qu'affiche l'écran.
 *
 * Décisions d'ordre (documentées pour l'écran) :
 * - mois du plus récent au plus ancien (on ouvre un récap sur le mois courant) ;
 * - à l'intérieur d'un mois, ordre chronologique croissant (jour, puis heure) — lecture d'un
 *   relevé de frais ;
 * - les fiches sans date (rare : date non lue et non saisie) sont regroupées dans une section
 *   « Sans date » en fin de liste, jamais inventées à partir du mtime/EXIF.
 */
data class RecapEntree(
    val nom: String,
    val fiche: TicketFiche,
    val notes: List<TicketChamp> = emptyList(),
)

/** Un mois du récap ; [mois] vaut `null` pour la section « Sans date ». */
data class RecapMois(
    val mois: YearMonth?,
    val entrees: List<RecapEntree>,
) {
    /** Totaux du mois (Kotlin pur, même calcul que la fiche NDF). */
    fun totaux(): TicketTotaux = totauxTickets(entrees.map { it.fiche })
}

object RecapNdf {

    private val FORMAT_MOIS = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)

    /**
     * Ordre chronologique croissant : date, puis heure (les fiches sans heure passent en fin de
     * journée), puis nom de capture (départage stable). Les fiches sans date vont en fin de liste.
     */
    fun trierChrono(entrees: List<RecapEntree>): List<RecapEntree> =
        entrees.sortedWith(
            compareBy<RecapEntree>(
                { it.fiche.date == null },
                { it.fiche.date },
                { it.fiche.heure ?: LocalTime.MAX },
                { it.nom },
            )
        )

    /**
     * Regroupe par mois : mois du plus récent au plus ancien, entrées chronologiques dans chaque
     * mois, section « Sans date » ([RecapMois.mois] = `null`) en dernier.
     */
    fun grouperParMois(entrees: List<RecapEntree>): List<RecapMois> {
        val (datees, sansDate) = trierChrono(entrees).partition { it.fiche.date != null }
        val parMois = LinkedHashMap<YearMonth, MutableList<RecapEntree>>()
        datees.forEach { e ->
            val mois = YearMonth.from(e.fiche.date!!)
            parMois.getOrPut(mois) { mutableListOf() }.add(e)
        }
        val out = parMois.entries
            .sortedByDescending { it.key }
            .map { (mois, liste) -> RecapMois(mois, liste) }
            .toMutableList()
        if (sansDate.isNotEmpty()) out += RecapMois(null, sansDate)
        return out
    }

    /** Totaux de tout le récap (toutes fiches, tous mois confondus). */
    fun totaux(entrees: List<RecapEntree>): TicketTotaux = totauxTickets(entrees.map { it.fiche })

    /** Totaux de TVA cumulés par taux, toutes fiches confondues. */
    fun tvaParTaux(entrees: List<RecapEntree>): Map<Double, Double> = totaux(entrees).tvaParTaux

    /** « Novembre 2026 » ; « Sans date » si [mois] est `null`. */
    fun libelleMois(mois: YearMonth?): String {
        if (mois == null) return "Sans date"
        val brut = mois.format(FORMAT_MOIS)
        return brut.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.FRENCH) else it.toString() }
    }
}
