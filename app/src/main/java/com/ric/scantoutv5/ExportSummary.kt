package com.ric.scantoutv5

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Petites décisions PURES de l'export local (aucun Android, testables en JVM) :
 *  - l'horodatage de génération imprimé dans chaque HTML/PDF ;
 *  - la règle de reprise « même nom + même taille ⇒ on saute le fichier » ;
 *  - le libellé final « X écrits, Y inchangés » partagé par tous les écrans.
 *
 * Les garder ici évite que la règle de reprise ou le format de date divergent entre
 * l'écriture des fichiers, l'écran Réglages, la fiche de groupe et l'écran captures.
 */

/** « Généré le 18/12/2026 à 14:05 » — locale FR, telle qu'elle apparaît dans les HTML exportés. */
internal fun generatedStampLabel(date: Date, locale: Locale = Locale.FRANCE): String =
    "Généré le " + SimpleDateFormat("dd/MM/yyyy 'à' HH:mm", locale).format(date)

/**
 * Un fichier destination déjà à jour (même nom, même taille) n'est pas réécrit : c'est la
 * reprise simple de l'export. Aucune comparaison de contenu n'est faite (pas de journal).
 *
 * [alwaysRewrite] : les documents REGÉNÉRÉS à chaque export (HTML horodaté, fiche PDF) sont
 * toujours réécrits — leur taille ne bouge pas d'un export à l'autre, seule leur date de
 * génération change.
 */
internal fun shouldSkipWrite(existingSize: Long?, incomingSize: Long, alwaysRewrite: Boolean = false): Boolean =
    !alwaysRewrite && existingSize != null && existingSize == incomingSize

/** « 12 écrits, 45 inchangés » (+ échecs seulement s'il y en a). */
internal fun exportTallyLabel(written: Int, unchanged: Int, failed: Int = 0): String =
    "$written écrits, $unchanged inchangés" + if (failed > 0) ", $failed en échec" else ""

/** Libellé final d'un export, identique dans tous les écrans et dans le statut mémorisé. */
internal fun exportResultMessage(result: ExportOneDrive.Result): String = when (result) {
    is ExportOneDrive.Result.Ok ->
        "${result.groups} groupe(s) : " + exportTallyLabel(result.filesCopied, result.unchanged, result.failed) +
            datingSuffix(result.dating)
    is ExportOneDrive.Result.Cancelled ->
        "Export annulé — " + exportTallyLabel(result.filesCopied, result.unchanged, result.failed) +
            datingSuffix(result.dating)
    ExportOneDrive.Result.NeedFolder -> "Dossier local non configuré"
    is ExportOneDrive.Result.Error -> "Échec de l'export : ${result.message}"
}

/**
 * Bilan du datage ajouté au message final quand des images ont été traitées : « · 42/43 images
 * datées (date de prise de vue) » — ou l'explication de son inactivité. Vide s'il n'y a aucune
 * image (rien à dater, le message reste exactement celui d'avant).
 */
internal fun datingSuffix(dating: ExportDating.Dating): String =
    dating.label.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
