package com.ric.scantoutv5.receipt

/** Type de capture déduit du texte OCR — règles simples, aucun modèle. */
enum class TypeCapture {
    /** Aucune (ou quasi aucune) donnée textuelle : photo, paysage, plat, selfie… */
    PHOTO,
    /** Plaque/étiquette : très peu de mots, au moins un code type numéro de série. */
    ETIQUETTE,
    /** Ticket de caisse / facture détecté par [ReceiptClassifier] (NDF). */
    TICKET,
    /** Texte structuré sans marqueurs financiers (document, courrier, panneau…). */
    DOCUMENT,
}

/**
 * Classificateur de **type de capture**, purement local, exécuté après OCR (batch ou purge).
 * Ordre de décision : ticket > photo > étiquette > document.
 */
object CaptureTypeClassifier {

    private val RE_CODE = Regex("[A-Za-z0-9][A-Za-z0-9._/-]{5,}")
    private const val MIN_TEXT = 8          // moins de 8 caractères alphanumériques = pas de texte exploitable
    private const val ETIQUETTE_MAX_LIGNES = 10
    private const val ETIQUETTE_MIN_CODE_CHARS = 7

    fun classer(texte: String?): TypeCapture {
        val t = texte?.trim().orEmpty()
        val alnum = t.count { it.isLetterOrDigit() }
        if (alnum < MIN_TEXT) return TypeCapture.PHOTO

        if (ReceiptClassifier.classer(t).estTicket) return TypeCapture.TICKET

        val lignes = t.split("\n").map { it.trimEnd('\r') }.filter { it.isNotBlank() }
        val codes = RE_CODE.findAll(t).map { it.value }.filter { s ->
            s.length >= ETIQUETTE_MIN_CODE_CHARS && s.any(Char::isDigit) && s.any(Char::isLetter)
        }.toList()
        if (lignes.size <= ETIQUETTE_MAX_LIGNES && codes.isNotEmpty() && t.split(Regex("\\s+")).count { it.any(Char::isLetter) } <= 12) {
            return TypeCapture.ETIQUETTE
        }
        return TypeCapture.DOCUMENT
    }
}
