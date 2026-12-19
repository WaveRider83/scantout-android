package com.ric.scantoutv5

/**
 * Format de partage (carte NDF 11). Le dernier choix est mémorisé dans [Settings.shareFormat] et
 * pré-sélectionné à la réouverture du dialogue.
 *
 * [requiresFiles] : format impossible sans capture (Image). [usesOcr] : le texte OCR entre dans le
 * livrable, donc l'analyse des captures sans OCR est proposée avant l'export.
 * [requiresGroupBranch] : le livrable se construit sur un groupe, pas sur une sélection hétérogène.
 *
 * Fichier sans import Android : la relecture de la préférence et la liste des clés sont testables
 * en JVM. Toute nouvelle entrée est mémorisable **de fait** — aucune liste de clés à tenir à jour
 * ailleurs (c'est ce doublon qui faisait retomber « Fichiers du groupe » sur PDF).
 */
internal enum class ShareFormat(
    val key: String,
    val label: String,
    val aide: String,
    val requiresFiles: Boolean = false,
    val usesOcr: Boolean = false,
    val requiresGroupBranch: Boolean = false,
) {
    IMAGE("image", "Image", "Captures en JPEG ; texte OCR et notes dans le corps du message.", requiresFiles = true),
    PDF("pdf", "PDF", "Une page par capture : image, texte OCR et notes."),
    TEXTE("texte", "Texte", "Texte seul : OCR et notes, aucune pièce jointe.", usesOcr = true),
    HTML("html", "HTML", "Récapitulatif autonome : images, montants, TVA et notes.", usesOcr = true),
    FICHIERS(
        "fichiers", "Fichiers du groupe",
        "Un envoi : les images originales, le texte OCR (.txt) de chaque capture et le récap HTML.",
        usesOcr = true, requiresGroupBranch = true,
    ),
    ZIP(
        "zip", "ZIP",
        "Une archive : le lot du groupe avec ses dossiers, pour un stockage qui ne reçoit qu'un fichier.",
        usesOcr = true, requiresGroupBranch = true,
    );

    companion object {
        /** Format par défaut : PDF, l'ancien bouton principal. */
        val DEFAUT: ShareFormat = PDF

        /** Clés mémorisables (une par format, dans l'ordre du menu). */
        val keys: List<String> get() = entries.map { it.key }

        /** Relit une clé : une valeur inconnue ou absente retombe sur [DEFAUT], jamais sur un autre format. */
        fun fromKey(k: String?): ShareFormat = entries.firstOrNull { it.key == k } ?: DEFAUT
    }
}
