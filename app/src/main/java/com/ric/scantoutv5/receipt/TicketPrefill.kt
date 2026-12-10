package com.ric.scantoutv5.receipt

/**
 * Pré-remplissage d'une [TicketFiche] à partir du résultat du parseur OCR ([ReceiptRecord]).
 *
 * Règle de la série NDF : la fiche est **pré-remplie** depuis l'OCR quand il existe, mais rien
 * n'est inventé. Le type de paiement n'est repris que lorsqu'il est connu ; les notes dynamiques
 * (`champs`) et la note d'anomalie restent vides — ils sont à la main de l'utilisateur.
 *
 * Kotlin pur (aucun import Android) : verrouillé par les tests JVM de ce package.
 */
fun ticketFromRecord(record: ReceiptRecord?): TicketFiche {
    if (record == null) return TicketFiche()
    return TicketFiche(
        date = record.date,
        heure = record.heure,
        lieu = record.lieu,
        ville = record.ville,
        type = record.type,
        ttc = record.montantTtc,
        tvaParTaux = record.tvaParTaux.map { TicketsTva(taux = it.taux, montant = it.montant) },
        carte = when (record.paiement) {
            Paiement.CB -> true
            Paiement.ESPECES -> false
            null -> null
        },
        refExterne = record.referenceExterne,
    )
}

/**
 * Une capture est « NDF » si son texte OCR se classe en ticket (autre qu'[Categorie.A_CLASSER]).
 * Utilisé pour n'afficher le point d'entrée fiche que sur les captures réellement détectées.
 */
fun texteEstNdf(texte: String?): Boolean {
    val t = texte?.takeIf { it.isNotBlank() } ?: return false
    return ReceiptParser.parse(t).categorie != Categorie.A_CLASSER
}
