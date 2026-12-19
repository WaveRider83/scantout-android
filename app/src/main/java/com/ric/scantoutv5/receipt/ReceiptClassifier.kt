package com.ric.scantoutv5.receipt

/**
 * Classifieur « ceci est un ticket de note de frais » — règles sur le texte OCR ML Kit.
 *
 * Aucun modèle de vision, aucun réseau, aucun Android : mêmes entrées/sorties que
 * [ReceiptParser] (texte OCR, une ligne par zone), donc testable en JVM.
 *
 * Le classifieur est **distinct du parseur** : le parseur extrait les champs (et peut ne rien
 * trouver alors que la pièce est bien un ticket), le classifieur décide seulement *si* c'est une
 * pièce de dépense. Il additionne des indices indépendants puis compare à un seuil — un indice
 * seul (une date, un nombre à deux décimales) ne suffit jamais.
 *
 * Indices (poids) :
 * - en-tête reconnu dans [LieuxTable] via [ReceiptParser] (+3) ;
 * - date valide (+2) ;
 * - ligne de TVA avec `%` (+2) ;
 * - ligne « TOTAL / TTC / MONTANT / À PAYER » (+2) ;
 * - montant dans le dernier tiers du ticket (+1) ;
 * - code postal en en-tête (+1) ;
 * - mot d'en-tête de ticket ou facture (« TICKET », « FACTURE », « INVOICE », « JUSTIFICATIF », « CAISSE ») (+1) ;
 * - moyen de paiement (CB / espèces) (+1).
 *
 * [SEUIL] = 5 : un ticket plausible montre au minimum un total (+2) et une date (+2) plus un
 * indice corroborant. En dessous, on considère qu'il n'y a pas de ticket — pas de fiche NDF.
 *
 * Verrouillage champs réels (retour Ric 12/12) : le score seul ne suffit plus. Il faut EN PLUS
 * une date valide ET au moins un marqueur d'argent (ligne TVA ou ligne « TOTAL … »). Une photo de
 * document quelconque avec une date et un nombre ne devient donc jamais une fiche NDF.
 * (Le montant TTC du parseur n'est **pas** un indice à part : il vient presque toujours de la
 * ligne de total, le compter deux fois ferait passer « total + date » seul au-dessus du seuil.)
 */
data class DetectionNdf(
    val estTicket: Boolean,
    val score: Int,
    val seuil: Int,
    val indices: List<String>,
)

object ReceiptClassifier {

    /** Seuil de décision, en points d'indices. */
    const val SEUIL = 5

    /** Nombre de lignes d'en-tête examinées (même fenêtre que [ReceiptParser]). */
    private const val LIGNES_ENTETE = 14

    private val RE_MONTANT = Regex("(?<![\\d.,])(\\d{1,4}[.,]\\d{2})(?![\\d.,])")
    private val RE_CODE_POSTAL = Regex("\\b\\d{5}\\b")
    private val MOTS_TICKET = listOf("TICKET", "FACTURE", "INVOICE", "JUSTIFICATIF", "CAISSE", "ADDITION", "NOTE")
    private val CLES_TOTAL = listOf("TOTAL", "TTC", "A PAYER", "NET A PAYER", "MONTANT")

    /** Classe un texte OCR. `null`/blanc ⇒ pas de ticket (jamais d'exception). */
    fun classer(texte: String?): DetectionNdf {
        val t = texte?.takeIf { it.isNotBlank() } ?: return DetectionNdf(false, 0, SEUIL, emptyList())
        val lignes = t.split("\n").map { it.trimEnd('\r') }.filter { it.isNotBlank() }
        val norm = lignes.map { ReceiptParser.normaliser(it) }
        val record = ReceiptParser.parse(t)

        val indices = mutableListOf<String>()
        var score = 0

        if (record.categorie != Categorie.A_CLASSER) {
            score += 3
            indices += "entete:${record.categorie.name}"
        }
        if (record.date != null) {
            score += 2
            indices += "date"
        }
        if (record.tvaParTaux.isNotEmpty()) {
            score += 2
            indices += "tva"
        }
        if (ligneTotal(norm)) {
            score += 2
            indices += "total"
        }
        if (montantEnBas(lignes)) {
            score += 1
            indices += "montant"
        }
        if (norm.take(LIGNES_ENTETE).any { RE_CODE_POSTAL.containsMatchIn(it) }) {
            score += 1
            indices += "adresse"
        }
        if (norm.take(LIGNES_ENTETE).any { n -> MOTS_TICKET.any { it in n } }) {
            score += 1
            indices += "mot-ticket"
        }
        if (record.paiement != null) {
            score += 1
            indices += "paiement"
        }

        // Verrou champs réels : date obligatoire + au moins un marqueur d'argent (TVA ou TOTAL).
        val hasDate = record.date != null
        val hasMoney = record.tvaParTaux.isNotEmpty() || ligneTotal(norm)
        val estTicket = score >= SEUIL && hasDate && hasMoney
        val finalIndices = if (estTicket) indices else indices + listOf(
            if (!hasDate) "rejet:pas-de-date" else "",
            if (!hasMoney) "rejet:pas-de-marqueur-montant" else "",
        ).filter { it.isNotEmpty() }
        return DetectionNdf(estTicket = estTicket, score = score, seuil = SEUIL, indices = finalIndices)
    }

    /** Ligne de total : mot-clé de total sur une ligne qui n'est pas une ligne de TVA. */
    private fun ligneTotal(norm: List<String>): Boolean = norm.any { n ->
        "TVA" !in n && "HORS TAXE" !in n && CLES_TOTAL.any { it in n }
    }

    /**
     * Montant dans le **bas** du ticket (dernier tiers des lignes) : un ticket porte son total en
     * pied. Volontairement indépendant de [ligneTotal] — l'OCR sépare souvent « TOT TTC » et le
     * montant sur des lignes différentes (cas réel Esso).
     */
    private fun montantEnBas(lignes: List<String>): Boolean {
        val denom = (lignes.size - 1).coerceAtLeast(1)
        for ((i, ligne) in lignes.withIndex()) {
            if (i.toDouble() / denom < 0.6) continue
            if (RE_MONTANT.containsMatchIn(ligne)) return true
        }
        return false
    }
}
