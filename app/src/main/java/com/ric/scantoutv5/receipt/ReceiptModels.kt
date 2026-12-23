package com.ric.scantoutv5.receipt

import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/**
 * Modèle d'un ticket de note de frais, produit par [ReceiptParser].
 *
 * Doctrine Scantout v5 : extraction déterministe à partir du texte OCR ML Kit — aucun modèle
 * de vision, aucun appel réseau, aucune dépendance Android dans les types de ce package.
 */

/** Catégories fermées : une seule valeur est « pas de match », c'est [A_CLASSER]. */
enum class Categorie { STATION_SERVICE, PARKING, PEAGE, REPAS, TRANSPORT, HEBERGEMENT, FOURNITURES, A_CLASSER }

/** Créneau repas, uniquement quand [Categorie.REPAS] (midi 11 h–15 h, soir ≥ 18 h ou < 2 h). */
enum class SousType { REPAS_MIDI, REPAS_SOIR }

enum class Paiement { CB, ESPECES }

/** `HAUTE` = lieu + date + montant tous trouvés ; sinon `A_VERIFIER` (l'UI demande une relecture). */
enum class Confiance { HAUTE, A_VERIFIER }

/** Une ligne de TVA. `taux` exige un signe `%` dans le texte OCR : sinon aucun taux n'est produit. */
data class TvaLigne(val taux: Double, val montant: Double?)

/**
 * Résultat du parsing d'un ticket.
 *
 * @param lieu nom normalisé issu de la table [LieuxTable] ; quand la table ne matche pas,
 *   libellé de repli de l'en-tête ([ReceiptParser.lieuEnTete] : premier token significatif), la
 *   catégorie restant `A_CLASSER` ; `null` si aucun libellé lisible.
 * @param lieuBrut ligne OCR d'origine du match (ou ligne d'en-tête du repli) — traçabilité /
 *   fusion de libellés, `""` si aucun.
 * @param ville ville déduite du libellé normalisé ou de la ligne « code postal + ville », `null` sinon.
 * @param type libellé humain de la dépense (« Carburant », « Repas midi », …) dérivé de [categorie].
 * @param mois dérivé de [date] ; sert de **filtre dur** (voir [ReceiptParser.parse] à période).
 * @param tva première ligne de TVA trouvée (compat. prototype) ; détail complet dans [tvaParTaux].
 * @param tvaParTaux toutes les lignes TVA dédoublonnées (5,5 / 10 / 20 cohabitent sur un même ticket).
 * @param referenceExterne **jamais parsée** : champ manuel (n° de ticket, transaction, immat.) — vaut
 *   toujours `null` en sortie du parseur, l'UI en fait un champ éditable.
 * @param alternativesMontant 3 montants suivants du classement, pour la correction manuelle dans l'UI.
 */
data class ReceiptRecord(
    val lieu: String?,
    val lieuBrut: String,
    val ville: String?,
    val type: String,
    val categorie: Categorie,
    val sousType: SousType?,
    val date: LocalDate?,
    val mois: YearMonth?,
    val heure: LocalTime?,
    val montantTtc: Double?,
    val tva: TvaLigne?,
    val tvaParTaux: List<TvaLigne>,
    val paiement: Paiement?,
    val referenceExterne: String? = null,
    val confiance: Confiance,
    val alternativesMontant: List<Double>,
)
