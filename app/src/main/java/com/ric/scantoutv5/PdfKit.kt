package com.ric.scantoutv5

import android.graphics.Paint

/**
 * Socle partagé pour les deux générateurs de PDF (buildSharePdf dans CapturesScreen.kt —
 * fiche de partage plein écran par capture avec OCR — et buildFichePdf dans ExportOneDrive.kt —
 * fiche récapitulative avec grille de vignettes).
 *
 * Ce qui est réellement commun entre les deux implémentations :
 *  - format de page A4 portrait (595 x 842 pt) et marge 36 pt ;
 *  - la fonction de césure de ligne (wrap) — logique identique, seul le Paint change ;
 *  - la colorimétrie d'accent (cyan #00E5FF) et la famille de gris « slate ».
 *
 * Ce qui DIVERGE volontairement (ne pas unifier sans décision produit) :
 *  - Mise en page : partage = une page par capture + texte OCR + pied de page paginé sur
 *    fond blanc avec bande sombre de section (« GROUPE ») ; fiche d'export = page de titre
 *    « Fiche captures » + grille de vignettes 150x110 + légendes, sans pied de page.
 *  - En-tête / titre : « GROUPE / <titre> » sur bandeau sombre vs « Fiche captures » + sous-titre.
 *  - Encadré notes : fond sombre (226,232,244 texte sur 32,37,50) vs fond clair (242,244,248),
 *    interlignage 16f vs 13f, police 11f vs 9.5f.
 *  - Dates : « dd/MM/yyyy à HH:mm » (share) vs « dd/MM/yyyy HH:mm » (OneDrive).
 *  - Sortie : File dans cacheDir (share) vs ByteArray (SAF OneDrive).
 *  - Décodage bitmap : loadRotatedBitmap(maxDim=1600, rotation EXIF) vs CapturesStore.decodeBitmap(400).
 */
internal object PdfKit {
    const val PAGE_W = 595
    const val PAGE_H = 842
    const val MARGIN = 36f

    /** Césure de texte identique dans les deux implémentations historiques. */
    fun wrapText(paint: Paint, text: String, maxWidth: Float): List<String> {
        val out = mutableListOf<String>()
        for (raw in text.lines()) {
            var line = raw.trim()
            if (line.isEmpty()) { out.add(""); continue }
            while (line.isNotEmpty()) {
                var count = paint.breakText(line, true, maxWidth, null)
                if (count <= 0) count = line.length
                if (count < line.length) {
                    val sp = line.lastIndexOf(' ', count)
                    if (sp > 0) count = sp
                }
                out.add(line.substring(0, count).trim())
                line = line.substring(count).trimStart()
            }
        }
        return out
    }
}
