package com.ric.scantoutv5.receipt

import java.util.Locale

/**
 * Récapitulatif HTML d'un partage (carte [NDF 11]) — **Kotlin pur** : aucun import Android, aucun
 * WebView. Le HTML est produit ici, l'appelant n'apporte que des données déjà lues (image en data
 * URI base64, fiche NDF, notes dynamiques, texte OCR).
 *
 * Modèle inspiré du récap notes-frais de Ric : image à côté des informations, montant TTC, TVA
 * **par taux**, paiement, notes ; totaux en tête ; ordre chronologique groupé par mois quand les
 * fiches portent une date.
 *
 * Règles :
 * - tout texte utilisateur est échappé ([echapper]) — un OCR ne doit jamais injecter de balise ;
 * - un bloc vide n'est jamais rendu (pas de « Notes : » sans valeur) ;
 * - les fiches sans date sont regroupées dans une section « Sans date », jamais datées d'office.
 */
data class HtmlCapture(
    val nom: String,
    /** Image déjà encodée, `data:image/jpeg;base64,…` ; `null` = pas d'image rendue. */
    val imageDataUri: String? = null,
    val fiche: TicketFiche? = null,
    val notes: List<TicketChamp> = emptyList(),
    /** Texte OCR de la capture ; `null` ou blanc = bloc OCR omis. */
    val ocr: String? = null,
    /** Date d'affichage préformatée pour le format « capture » (EXIF/mtime, jamais la fiche NDF). */
    val dateLabel: String? = null,
)

/** Un groupe du partage. [titre] `null` = sélection sans regroupement (pas d'en-tête). */
data class HtmlSection(
    val titre: String?,
    val notes: String?,
    val captures: List<HtmlCapture>,
)

/** Un groupe du récap une fois trié par mois. [mois] `null` = section « Sans date ». */
data class HtmlMois(val libelle: String, val captures: List<HtmlCapture>)

object RecapHtml {

    private val MOIS_FR = java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)

    /** Échappement HTML minimal mais suffisant : `&` d'abord, puis les délimiteurs. */
    fun echapper(texte: String): String = buildString(texte.length + 16) {
        texte.forEach { c ->
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }

    /** « 12,40 € » ; « — » quand le montant n'est pas renseigné. */
    fun montant(v: Double?): String =
        if (v == null || !v.isFinite()) "—" else String.format(Locale.FRANCE, "%.2f €", v)

    /** « 20 % », « 5,5 % » — jamais de décimale inutile. */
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

    /**
     * Groupe les captures par mois, du plus récent au plus ancien, chronologique à l'intérieur
     * (date, puis heure, captures sans heure en fin de journée). Les captures sans fiche datée
     * vont dans « Sans date » en dernier. Ordre stable entre captures de même date (ordre d'entrée).
     */
    fun grouperParMois(captures: List<HtmlCapture>): List<HtmlMois> {
        // Index d'entrée conservé comme départage stable entre captures de même date/heure.
        val (datees, sansDate) = captures.withIndex().partition { it.value.fiche?.date != null }
        val parMois = LinkedHashMap<java.time.YearMonth, MutableList<IndexedValue<HtmlCapture>>>()
        datees.sortedWith(
            compareBy(
                { it.value.fiche!!.date },
                { it.value.fiche!!.heure ?: java.time.LocalTime.MAX },
                { it.index },
            )
        ).forEach { e -> parMois.getOrPut(java.time.YearMonth.from(e.value.fiche!!.date!!)) { mutableListOf() }.add(e) }
        val out = parMois.entries.sortedByDescending { it.key }.map { (mois, liste) ->
            val brut = mois.format(MOIS_FR)
            HtmlMois(brut.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.FRENCH) else it.toString() },
                liste.map { it.value })
        }.toMutableList()
        if (sansDate.isNotEmpty()) out += HtmlMois("Sans date", sansDate.map { it.value })
        return out
    }

    private const val CSS = """
    :root { color-scheme: light dark; }
    * { box-sizing: border-box; }
    body { margin: 0; padding: 24px; font-family: -apple-system, "Segoe UI", Roboto, Arial, sans-serif;
           background: #f5f6f8; color: #16181d; }
    .wrap { max-width: 980px; margin: 0 auto; }
    h1 { font-size: 22px; margin: 0 0 4px; }
    .meta { color: #6b7280; font-size: 13px; margin-bottom: 16px; }
    .totaux { background: #fff; border: 1px solid #e5e7eb; border-radius: 12px; padding: 14px 16px;
              margin-bottom: 20px; }
    .totaux h2 { font-size: 15px; margin: 0 0 8px; }
    .totaux table { border-collapse: collapse; font-size: 14px; }
    .totaux td { padding: 2px 16px 2px 0; }
    .totaux td:first-child { color: #6b7280; }
    h2.mois { font-size: 16px; margin: 22px 0 8px; }
    .groupe-notes { margin: -4px 0 10px; color: #4b5563; font-size: 13px; font-style: italic; }
    .carte { display: flex; gap: 14px; background: #fff; border: 1px solid #e5e7eb; border-radius: 12px;
             padding: 12px; margin-bottom: 12px; }
    .carte img { width: 240px; max-width: 40%; height: auto; border-radius: 8px; object-fit: contain;
                 background: #f3f4f6; align-self: flex-start; }
    .infos { flex: 1; min-width: 0; }
    .nom { font-weight: 600; font-size: 14px; margin-bottom: 6px; word-break: break-word; }
    .infos table { border-collapse: collapse; font-size: 13px; }
    .infos td { padding: 1px 14px 1px 0; vertical-align: top; }
    .infos td:first-child { color: #6b7280; white-space: nowrap; }
    .notes { margin: 8px 0 0; font-size: 13px; }
    .notes li { margin: 2px 0; }
    .alerte { color: #b91c1c; font-size: 13px; margin-top: 6px; }
    .ocrtitre { font-size: 11px; font-weight: 700; color: #6b7280; text-transform: uppercase;
                letter-spacing: .08em; margin-top: 8px; }
    pre.ocr { white-space: pre-wrap; word-break: break-word; margin: 4px 0 0; max-height: 280px; overflow: auto;
          background: #f9fafb; border: 1px solid #e5e7eb; border-radius: 8px; padding: 8px; font-size: 12px; }
    @media print { body { background: #fff; padding: 0; } .carte, .totaux { break-inside: avoid; } }
    """


    private const val CSS_CAPTURE = """
    :root { color-scheme: light dark; }
    * { box-sizing: border-box; }
    body { margin: 0; padding: 24px; font-family: -apple-system, "Segoe UI", Roboto, Arial, sans-serif;
           background: #f5f6f8; color: #16181d; }
    .wrap { max-width: 1080px; margin: 0 auto; }
    h1 { font-size: 22px; margin: 0 0 4px; }
    .meta { color: #6b7280; font-size: 13px; margin-bottom: 16px; }
    .band { background: #1f2937; color: #fff; border-radius: 10px; padding: 12px 14px; margin: 18px 0 12px; }
    .band .path { font-weight: 700; font-size: 14px; }
    .band .count { color: #9ca3af; font-size: 12px; margin-top: 2px; }
    .band .gnotes { color: #e5e7eb; font-size: 12px; font-style: italic; margin-top: 6px; }
    .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(280px, 1fr)); gap: 14px; }
    .cell { background: #fff; border: 1px solid #e5e7eb; border-radius: 12px; padding: 10px;
            display: flex; flex-direction: column; gap: 6px; }
    .cell a img { width: 100%; height: auto; max-height: 300px; object-fit: contain; background: #f3f4f6;
                  border-radius: 8px; display: block; }
    .cap { display: flex; justify-content: space-between; gap: 8px; font-size: 12px; }
    .cap b { font-size: 12px; word-break: break-word; }
    .cap span { color: #6b7280; white-space: nowrap; }
    .notes { margin: 0; font-size: 12px; padding-left: 18px; }
    .notes li { margin: 2px 0; }
    .ocrtitre { font-size: 10px; font-weight: 700; color: #6b7280; text-transform: uppercase; letter-spacing: .08em; }
    pre.ocr { white-space: pre-wrap; word-break: break-word; margin: 2px 0 0; max-height: 240px; overflow: auto;
              background: #f9fafb; border: 1px solid #e5e7eb; border-radius: 8px; padding: 8px; font-size: 11px; }
    @media print { body { background: #fff; padding: 0; } .cell, .band { break-inside: avoid; } }
    """

    /**
     * Format « capture » (défaut) : mise en page proche du PDF — un bandeau par groupe (chemin,
     * nombre de captures, notes de groupe) puis une grille de cellules image + nom + date +
     * OCR visible + notes. Aucune donnée fiche NDF n'est imposée ; les notes dynamiques, si
     * présentes, sont affichées. Pour la version complète fiche NDF (montants, TVA), voir [render].
     */
    fun renderCapture(titre: String, sections: List<HtmlSection>, genereLe: String): String {
        val captures = sections.flatMap { it.captures }
        return buildString {
            append("<!doctype html>\n<html lang=\"fr\">\n<head>\n<meta charset=\"utf-8\">\n")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
            append("<title>").append(echapper(titre)).append("</title>\n<style>").append(CSS_CAPTURE).append("</style>\n")
            append("</head>\n<body>\n<div class=\"wrap\">\n")
            append("<h1>").append(echapper(titre)).append("</h1>\n")
            append("<div class=\"meta\">").append(echapper(genereLe)).append(" · ")
                .append(captures.size).append(" capture(s)</div>\n")
            sections.forEach { sec ->
                if (!sec.titre.isNullOrBlank()) {
                    append("<div class=\"band\"><div class=\"path\">").append(echapper(sec.titre)).append("</div>\n")
                    append("<div class=\"count\">").append(sec.captures.size).append(" capture(s)</div>\n")
                    sec.notes?.takeIf { it.isNotBlank() }?.let {
                        append("<div class=\"gnotes\">").append(echapper(it)).append("</div>\n")
                    }
                    append("</div>\n")
                }
                append("<div class=\"grid\">\n")
                sec.captures.forEach { c ->
                    append("<div class=\"cell\">\n")
                    c.imageDataUri?.takeIf { it.isNotBlank() }?.let { uri ->
                        append("<a href=\"").append(echapper(uri)).append("\" download=\"").append(echapper(c.nom))
                            .append("\" title=\"Télécharger l'image\"><img alt=\"").append(echapper(c.nom))
                            .append("\" src=\"").append(echapper(uri)).append("\"></a>\n")
                    }
                    append("<div class=\"cap\"><b>").append(echapper(c.nom)).append("</b>")
                    c.dateLabel?.takeIf { it.isNotBlank() }?.let { append("<span>").append(echapper(it)).append("</span>") }
                    append("</div>\n")
                    val notes = NotesCapture.lignes(c.notes)
                    if (notes.isNotEmpty()) {
                        append("<ul class=\"notes\">\n")
                        notes.forEach { append("<li>").append(echapper(it)).append("</li>\n") }
                        append("</ul>\n")
                    }
                    c.ocr?.takeIf { it.isNotBlank() }?.let {
                        append("<div class=\"ocrtitre\">Texte OCR</div><pre class=\"ocr\">").append(echapper(it)).append("</pre>\n")
                    }
                    append("</div>\n")
                }
                append("</div>\n")
            }
            append("</div>\n</body>\n</html>\n")
        }
    }

    /**
     * Document HTML autonome (aucune ressource externe : images en data URI). [titre] est le nom
     * choisi par l'utilisateur ; [genereLe] une chaîne déjà formatée (l'appelant garde la locale).
     */
    fun render(
        titre: String,
        sections: List<HtmlSection>,
        genereLe: String,
    ): String {
        val captures = sections.flatMap { it.captures }
        val fiches = captures.mapNotNull { it.fiche }
        val totaux = totauxTickets(fiches)
        val multiSection = sections.size > 1 || sections.any { it.titre != null }
        return buildString {
            append("<!doctype html>\n<html lang=\"fr\">\n<head>\n<meta charset=\"utf-8\">\n")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
            append("<title>").append(echapper(titre)).append("</title>\n<style>").append(CSS).append("</style>\n")
            append("</head>\n<body>\n<div class=\"wrap\">\n")
            append("<h1>").append(echapper(titre)).append("</h1>\n")
            append("<div class=\"meta\">").append(echapper(genereLe)).append(" · ")
                .append(captures.size).append(" capture(s)")
            if (totaux.nb > 0) append(" · ").append(totaux.nb).append(" fiche(s) NDF")
            append("</div>\n")
            if (totaux.nb > 0) {
                append("<div class=\"totaux\"><h2>Totaux</h2><table>\n")
                append("<tr><td>Tickets</td><td>").append(totaux.nb).append("</td></tr>\n")
                append("<tr><td>TTC</td><td>").append(montant(totaux.ttc)).append("</td></tr>\n")
                append("<tr><td>TVA</td><td>").append(montant(totaux.tva)).append("</td></tr>\n")
                totaux.tvaParTaux.forEach { (taux, m) ->
                    append("<tr><td>TVA ").append(pourcent(taux)).append("</td><td>")
                        .append(montant(m)).append("</td></tr>\n")
                }
                append("<tr><td>Carte</td><td>").append(montant(totaux.carte)).append("</td></tr>\n")
                append("<tr><td>Hors carte</td><td>").append(montant(totaux.horsCarte)).append("</td></tr>\n")
                if (totaux.sansMontant > 0) {
                    append("<tr><td>Sans montant</td><td>").append(totaux.sansMontant).append("</td></tr>\n")
                }
                append("</table></div>\n")
            }
            sections.forEach { sec ->
                val blocs = if (fiches.isEmpty()) listOf(HtmlMois("", sec.captures)) else grouperParMois(sec.captures)
                if (multiSection && !sec.titre.isNullOrBlank()) {
                    append("<h2 class=\"mois\">").append(echapper(sec.titre)).append("</h2>\n")
                    sec.notes?.takeIf { it.isNotBlank() }?.let {
                        append("<p class=\"groupe-notes\">").append(echapper(it)).append("</p>\n")
                    }
                }
                blocs.forEach { mois ->
                    if (fiches.isNotEmpty() && mois.libelle.isNotBlank()) {
                        append("<h2 class=\"mois\">").append(echapper(mois.libelle)).append("</h2>\n")
                    }
                    mois.captures.forEach { c -> append(carteHtml(c)) }
                }
            }
            append("</div>\n</body>\n</html>\n")
        }
    }

    /** Une carte du récap (image + informations + notes + OCR replié). */
    private fun carteHtml(c: HtmlCapture): String = buildString {
        append("<article class=\"carte\">\n")
        c.imageDataUri?.takeIf { it.isNotBlank() }?.let { uri ->
            append("<a href=\"").append(echapper(uri)).append("\" download=\"").append(echapper(c.nom))
                .append("\" title=\"Télécharger l'image\"><img alt=\"").append(echapper(c.nom))
                .append("\" src=\"").append(echapper(uri)).append("\"></a>\n")
        }
        append("<div class=\"infos\">\n<div class=\"nom\">").append(echapper(c.nom)).append("</div>\n")
        val f = c.fiche
        if (f != null) {
            append("<table>\n")
            ligne("Date", dateHeure(f))
            f.lieu?.takeIf { it.isNotBlank() }?.let { ligne("Lieu", it) }
            f.ville?.takeIf { it.isNotBlank() }?.let { ligne("Ville", it) }
            f.type?.takeIf { it.isNotBlank() }?.let { ligne("Type", it) }
            ligne("TTC", montant(f.ttc))
            f.tvaParTaux.forEach { t -> ligne("TVA ${pourcent(t.taux)}", montant(t.montant)) }
            ligne("Paiement", when (f.carte) { true -> "Carte"; false -> "Espèces"; null -> "—" })
            f.refExterne?.takeIf { it.isNotBlank() }?.let { ligne("Référence", it) }
            append("</table>\n")
        }
        val notes = NotesCapture.lignes(c.notes)
        if (notes.isNotEmpty()) {
            append("<ul class=\"notes\">\n")
            notes.forEach { append("<li>").append(echapper(it)).append("</li>\n") }
            append("</ul>\n")
        }
        f?.noteAnomalie?.takeIf { it.isNotBlank() }?.let {
            append("<div class=\"alerte\">⚠ ").append(echapper(it)).append("</div>\n")
        }
        c.ocr?.takeIf { it.isNotBlank() }?.let {
            append("<div class=\"ocrtitre\">Texte OCR</div><pre class=\"ocr\">").append(echapper(it)).append("</pre>\n")
        }
        append("</div>\n</article>\n")
    }

    private fun StringBuilder.ligne(label: String, valeur: String) {
        append("<tr><td>").append(echapper(label)).append("</td><td>")
            .append(echapper(valeur)).append("</td></tr>\n")
    }
}
