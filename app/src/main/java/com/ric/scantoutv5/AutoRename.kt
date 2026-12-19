package com.ric.scantoutv5

import android.content.Context
import java.io.File
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Renommage automatique des captures : `<GROUPE>_[SN_]yyMMdd-HHmm[_n].jpg`
 * - GROUPE : slug du nom du groupe (sans accents, [A-Za-z0-9-]) ;
 * - SN : premier token alphanum 5-20 car. (lettre+chiffre) du texte OCR (OcrSelectionStore), sinon absent ;
 * - date : EXIF/mtime via CapturesStore.photoTime.
 * Ne renomme QUE les fichiers au nom automatique (scan_*, ou motif du renommage auto) —
 * un nom choisi à la main n'est jamais écrasé. Captures hors groupe : ignorées.
 */
object AutoRename {
    private val snToken = Regex("[A-Za-z0-9][A-Za-z0-9._/-]{2,18}[A-Za-z0-9]")
    private val defaultName = Regex("(?i)^(scan|img|pxl|photo|screenshot|capture|image|dsc)[-_ ]?\\d+.*")
    private val autoName = Regex("^[A-Za-z0-9-]{1,30}_([A-Za-z0-9._-]{3,24}_)?\\d{6}-\\d{4}(_\\d+)?$")

    fun slug(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^A-Za-z0-9]+"), "-")
            .trim('-').take(24).trim('-')

    fun snOf(text: String?): String? {
        if (text.isNullOrBlank()) return null
        return snToken.findAll(text)
            .map { it.value.trim('-', '_', '.', '/') }
            .filter { it.length in 5..20 && it.any(Char::isLetter) && it.any(Char::isDigit) }
            .maxByOrNull { it.length }
            ?.uppercase(Locale.ROOT)
    }

    private fun stamp(file: File): String {
        val t = runCatching { CapturesStore.photoTime(file) }.getOrDefault(file.lastModified())
        return SimpleDateFormat("yyMMdd-HHmm", Locale.FRANCE).format(Date(t))
    }

    /** Renomme si pertinent. Retourne le nouveau fichier, ou null si inchangé/ignoré. */
    fun maybeRename(context: Context, file: File): File? {
        if (file.parentFile == null) return null
        val group = GroupsStore.groupsOf(context, file.name).firstOrNull() ?: return null
        val slugG = slug(group.name).ifBlank { return null }
        val cur = file.nameWithoutExtension
        if (!defaultName.matches(cur) && !autoName.matches(cur)) return null
        // Le SN appartient au GROUPE : une liaison validée fait foi pour toutes ses captures,
        // même celles où l'OCR n'a rien lu. À défaut, on retombe sur la lecture de la page.
        val sn = SnLinkStore.snOf(context, group.id)
            ?: SnDetect.fromText(context, OcrSelectionStore.loadText(context, file.name))
        val base = if (sn != null) "${slugG}_${sn}_${stamp(file)}" else "${slugG}_${stamp(file)}"
        if (cur == base) return null
        // Renommage + propagation des stores : point unique CaptureRename (fichier, dérivé
        // scans_opt, groups.json, tickets.json, ocr_selection.json, index de suggestions).
        // Politique inchangée : seulement les noms automatiques, jamais un nom choisi à la main.
        return CaptureRename.rename(context, file, base)
    }
}
