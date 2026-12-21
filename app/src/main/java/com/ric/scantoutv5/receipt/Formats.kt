package com.ric.scantoutv5.receipt

import java.util.Locale

/**
 * Formats d'affichage partagés (fiches NDF, récap HTML) — Kotlin pur, testable JVM.
 *
 * Règle unique : montant « 12,40 € » (ou « — » si absent/non fini), pourcentage entier sans
 * décimale inutile (« 20 % », « 5,5 % », « 18,5 % »), date-heure « JJ/MM/AAAA · HH:mm ».
 */
object Formats {

    /** « 12,40 € » ; « — » quand le montant n'est pas renseigné. */
    fun euros(v: Double?): String =
        if (v == null || !v.isFinite()) "—" else String.format(Locale.FRANCE, "%.2f €", v)

    /** « 20 % », « 5,5 % », « 18,5 % » — jamais de décimale inutile. */
    fun pourcent(taux: Double): String =
        if (taux.isFinite() && taux == Math.floor(taux)) "${taux.toInt()} %"
        else String.format(Locale.FRANCE, "%.1f %%", taux)

    fun dateHeure(fiche: TicketFiche): String {
        val date = fiche.date?.let { d ->
            String.format(Locale.FRANCE, "%02d/%02d/%04d", d.dayOfMonth, d.monthValue, d.year)
        } ?: "date ?"
        val heure = fiche.heure?.let { h -> String.format(Locale.FRANCE, "%02d:%02d", h.hour, h.minute) }
        return if (heure != null) "$date · $heure" else date
    }
}
