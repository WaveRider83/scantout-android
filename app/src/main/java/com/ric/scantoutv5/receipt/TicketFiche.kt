package com.ric.scantoutv5.receipt

import java.time.LocalDate
import java.time.LocalTime

/**
 * Statut d'une fiche NDF.
 *
 * - [EN_COURS] : fiche **créée automatiquement** par la détection post-capture (décision Ric
 *   10/12) ; elle existe déjà (totaux, exports) mais n'a pas encore été relue par l'utilisateur.
 * - [DISPO] : fiche relue/validée par l'utilisateur (ou créée à la main) — prête pour la note
 *   de frais.
 *
 * Une fiche « en cours » devient « dispo » à la fermeture de l'écran fiche
 * ([com.ric.scantoutv5.NdfAuto.marquerDispo]) : c'est le point de contrôle humain, il ne
 * conditionne plus la création. Kotlin pur.
 */
enum class StatutFiche { EN_COURS, DISPO }

/**
 * Fiche note de frais associée à UNE capture, clé = nom de fichier de la capture
 * (persistée par [com.ric.scantoutv5.TicketsStore]).
 *
 * Champs « métier » (date, heure, lieu, ville, type, TTC, TVA par taux, carte, référence
 * externe) + champs dynamiques nommés ou libres + [noteAnomalie] libre.
 *
 * [link] est **réservé** : il est persisté tel quel mais aucune synchronisation ne l'écrit ni ne
 * le lit — réserve pour une future liaison (aucun réseau dans cette carte).
 *
 * Ce fichier est du Kotlin pur : aucun import Android/AndroidX (doctrine du package `receipt`,
 * verrouillée par ReceiptParserTest).
 *
 * @param date date du ticket ; conservée telle quelle (pas de déduction).
 * @param carte `true` = payé par carte, `false` = hors carte (espèces), `null` = non renseigné.
 * @param tvaParTaux toutes les lignes de TVA du ticket (5,5 / 10 / 20 cohabitent).
 * @param champs champs dynamiques saisis (nom facultatif, valeur libre).
 * @param statut [StatutFiche.EN_COURS] pour une fiche détectée automatiquement, [StatutFiche.DISPO]
 *   sinon. Défaut = `DISPO` : les fichiers écrits avant l'arrivée du statut (et toute fiche créée
 *   à la main) sont relus comme des fiches validées, jamais comme des brouillons.
 */
data class TicketFiche(
    val date: LocalDate? = null,
    val heure: LocalTime? = null,
    val lieu: String? = null,
    val ville: String? = null,
    val type: String? = null,
    val ttc: Double? = null,
    val tvaParTaux: List<TicketsTva> = emptyList(),
    val carte: Boolean? = null,
    val refExterne: String? = null,
    val noteAnomalie: String? = null,
    val champs: List<TicketChamp> = emptyList(),
    val link: String? = null,
    val statut: StatutFiche = StatutFiche.DISPO,
)

/** Une ligne de TVA d'une fiche. [montant] peut manquer (taux seul détecté). */
data class TicketsTva(val taux: Double, val montant: Double? = null)

/** Champ dynamique d'une fiche : nom facultatif, valeur libre. */
data class TicketChamp(val nom: String? = null, val valeur: String)

/**
 * Totaux d'un ensemble de fiches. Calculs **purs** (aucune I/O, aucun Android) — donc testables
 * et réutilisables par n'importe quel export.
 *
 * @param ttc somme des TTC renseignés, arrondie au centime.
 * @param tva somme des montants de TVA renseignés, arrondie au centime.
 * @param tvaParTaux montants de TVA connus cumulés par taux.
 * @param carte somme des TTC des fiches marquées `carte = true`.
 * @param horsCarte somme des TTC des fiches marquées `carte = false`.
 * @param sansMontant nombre de fiches sans TTC (la somme ne les compte pas, mais l'écart est visible).
 */
data class TicketTotaux(
    val nb: Int,
    val ttc: Double,
    val tva: Double,
    val tvaParTaux: Map<Double, Double>,
    val carte: Double,
    val horsCarte: Double,
    val sansMontant: Int,
)

private fun centimes(x: Double): Double = Math.round(x * 100.0) / 100.0

/** Calcule les totaux d'une liste de fiches. Pure : aucune dépendance Android. */
fun totauxTickets(fiches: Iterable<TicketFiche>): TicketTotaux {
    var n = 0
    var ttc = 0.0
    var tva = 0.0
    var carte = 0.0
    var horsCarte = 0.0
    var sansMontant = 0
    val parTaux = LinkedHashMap<Double, Double>()
    fiches.forEach { f ->
        n++
        // Une valeur non finie (NaN/∞) ne doit jamais contaminer les totaux : traitée comme absente.
        val m = f.ttc?.takeIf { it.isFinite() }
        if (m == null) sansMontant++ else {
            ttc += m
            when (f.carte) {
                true -> carte += m
                false -> horsCarte += m
                null -> Unit
            }
        }
        f.tvaParTaux.forEach { l ->
            if (!l.taux.isFinite()) return@forEach
            val mv = l.montant?.takeIf { it.isFinite() } ?: return@forEach
            tva += mv
            parTaux[l.taux] = (parTaux[l.taux] ?: 0.0) + mv
        }
    }
    return TicketTotaux(
        nb = n,
        ttc = centimes(ttc),
        tva = centimes(tva),
        tvaParTaux = parTaux.mapValues { centimes(it.value) },
        carte = centimes(carte),
        horsCarte = centimes(horsCarte),
        sansMontant = sansMontant,
    )
}
