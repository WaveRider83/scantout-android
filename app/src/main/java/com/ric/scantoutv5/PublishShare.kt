package com.ric.scantoutv5

import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * C14 — publication vers OneDrive par partage système (`ACTION_SEND`).
 *
 * Constat MESURÉ (C13, S22) : le SAF ne permet pas d'écrire dans OneDrive. Le droit accordé sur un
 * fichier ne remonte pas à son dossier — `query` et `createDocument` sur le parent lèvent
 * `SecurityException` (« requires MANAGE_DOCUMENTS or grantUriPermission »). Le sélecteur de
 * dossiers ne propose pas non plus de racine cloud. La seule voie qui écrit réellement dans
 * OneDrive sans secret est donc le PARTAGE : l'app prépare des fichiers locaux, l'app OneDrive
 * les reçoit et les range elle-même (elle retient le dernier dossier utilisé).
 *
 * Ce fichier contient la logique PURE de cette publication : liste des fichiers réellement
 * présents, type MIME réel, action (`ACTION_SEND` ou `ACTION_SEND_MULTIPLE`), URI `FileProvider`
 * et poids total. Aucun import Android : tout est vérifiable en JVM (PublishShareTest).
 * Le rendu Compose (PublishFolderScreen.kt) et l'`Intent` (PublishToCloud.kt) ne font que brancher
 * ces décisions.
 */
data class PublishItem(val file: File, val name: String, val mime: String) {
    /** Poids réel, relu à chaque appel : un fichier remplacé entre l'aperçu et l'envoi ne ment pas. */
    val size: Long get() = file.length()
}

object PublishShare {

    /** Autorité du provider (cf. AndroidManifest.xml, `android:authorities`). */
    const val AUTHORITY: String = "com.ric.scantoutv5.fileprovider"

    /** Nom de la racine exposée par `res/xml/file_paths.xml` (`<files-path name="publish" …>`). */
    const val ROOT_TAG: String = "publish"

    /** Sous-dossier de `filesDir` où la publication est préparée — copies, jamais les originaux. */
    const val DIR: String = "publish"

    /** Titre neutre du sélecteur : si OneDrive n'est pas installé, les autres cibles sont proposées. */
    const val CHOOSER_TITLE: String = "Envoyer vers…"

    const val ACTION_SEND: String = "android.intent.action.SEND"
    const val ACTION_SEND_MULTIPLE: String = "android.intent.action.SEND_MULTIPLE"

    const val MIME_PDF: String = "application/pdf"
    const val MIME_XLSX: String = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    const val MIME_JSON: String = "application/json"
    const val MIME_JPEG: String = "image/jpeg"
    const val MIME_PNG: String = "image/png"
    const val MIME_UNKNOWN: String = "application/octet-stream"

    /** Type du lot quand les fichiers n'ont pas tous le même type (plusieurs PDF/JSON/xlsx). */
    const val MIME_MIXED: String = "*/*"

    /** Type MIME réel, déduit de l'extension (« .PDF » majuscule comprise). */
    fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "pdf" -> MIME_PDF
        "xlsx" -> MIME_XLSX
        "json" -> MIME_JSON
        "jpg", "jpeg" -> MIME_JPEG
        "png" -> MIME_PNG
        else -> MIME_UNKNOWN
    }

    /**
     * Nom de fichier envoyé : aplati et stable. Un « / » dans un nom de groupe créerait une
     * arborescence côté OneDrive et ferait empiler les doublons ; on le remplace donc par « _ »
     * (le nom affiché reste lisible : `Clients_2026_Fiche.pdf`, jamais un identifiant opaque).
     */
    fun flatName(raw: String): String {
        val flat = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim('.', ' ')
            .take(120)
        return flat.ifBlank { "publication.pdf" }
    }

    /**
     * Plan de publication : SEULEMENT les fichiers réellement présents et lisibles.
     *
     * Un fichier annoncé mais absent (fiche non générée, base jamais créée) est écarté sans
     * inventer d'entrée : l'aperçu « ce qui part » doit être vrai.
     */
    fun plan(candidates: List<File>): List<PublishItem> =
        candidates
            .filter { it.isFile && it.canRead() }
            .map { PublishItem(it, it.name, mimeOf(it.name)) }

    /**
     * `ACTION_SEND` quand il n'y a qu'un fichier (extra `EXTRA_STREAM` scalaire), `ACTION_SEND_MULTIPLE`
     * au-delà (extra liste). Un seul fichier envoyé en `SEND_MULTIPLE` est refusé par plusieurs
     * cibles (dont OneDrive) : le choix est donc une règle, pas un détail.
     */
    fun actionFor(count: Int): String = if (count == 1) ACTION_SEND else ACTION_SEND_MULTIPLE

    /** Type du lot : le type commun s'il est unique, sinon le générique tous-types (jamais un type mensonger). */
    fun typeFor(items: List<PublishItem>): String {
        if (items.isEmpty()) return MIME_MIXED
        val types = items.map { it.mime }.distinct()
        return if (types.size == 1) types.first() else MIME_MIXED
    }

    fun totalBytes(items: List<PublishItem>): Long = items.sumOf { it.size }

    /** Poids lisible (décimal, comme les Réglages) : « 812 ko », « 1,4 Mo ». */
    fun formatSize(bytes: Long): String = when {
        bytes >= 1_000_000_000L -> String.format(Locale.FRANCE, "%.1f Go", bytes / 1_000_000_000.0)
        bytes >= 1_000_000L -> String.format(Locale.FRANCE, "%.1f Mo", bytes / 1_000_000.0)
        bytes >= 1_000L -> String.format(Locale.FRANCE, "%.0f ko", bytes / 1_000.0)
        else -> "$bytes o"
    }

    /**
     * URI `content://` du fichier, dans la forme exacte qu'attend `FileProvider` :
     * `content://<autorité>/<tag encodé>/<chemin encodé, « / » conservés>`.
     *
     * Elle est construite ici (et non par `FileProvider.getUriForFile`) pour être vérifiable en
     * JVM : le provider relit l'URI avec `getEncodedPath()`, découpe au premier « / », décode le
     * tag puis le chemin — d'où les « / » laissés séparateurs et tout le reste encodé.
     */
    fun contentUri(item: PublishItem, authority: String = AUTHORITY, rootTag: String = ROOT_TAG): String =
        "content://$authority/${encodeComponent(rootTag)}/${encodePath(item.name)}"

    /** Ligne d'aperçu : « Fiche_captures.pdf — 812 ko ». */
    fun describe(item: PublishItem): String = "${item.name} — ${formatSize(item.size)}"

    /** Aperçu complet, AVANT (ce qui part) comme APRÈS (ce qui est parti) : une ligne par fichier + total. */
    fun listing(items: List<PublishItem>): String {
        if (items.isEmpty()) return "Aucun fichier."
        val lines = items.map { describe(it) }
        return (lines + "Total : ${items.size} fichier(s) — ${formatSize(totalBytes(items))}").joinToString("\n")
    }

    /** Résumé d'une ligne pour l'état durable (« 3 fichier(s) — 1,4 Mo) : a.pdf, b.json »). */
    fun summary(items: List<PublishItem>, maxNames: Int = 4): String {
        if (items.isEmpty()) return "aucun fichier"
        val names = items.take(maxNames).joinToString(", ") { it.name }
        val more = if (items.size > maxNames) " +${items.size - maxNames}" else ""
        return "${items.size} fichier(s) — ${formatSize(totalBytes(items))} : $names$more"
    }

    /** Encode un segment unique (le tag de racine) : rien à conserver. */
    internal fun encodeComponent(component: String): String = encode(component, keepSlash = false)

    /** Encode un chemin : « / » reste séparateur, tout le reste est encodé en UTF-8. */
    internal fun encodePath(path: String): String = encode(path, keepSlash = true)

    private fun encode(s: String, keepSlash: Boolean): String {
        val out = StringBuilder(s.length)
        for (ch in s) {
            val keep = ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
                ch == '-' || ch == '_' || ch == '.' || ch == '~' || (keepSlash && ch == '/')
            if (keep) {
                out.append(ch)
            } else {
                for (b in ch.toString().toByteArray(StandardCharsets.UTF_8)) {
                    out.append('%').append(HEX[(b.toInt() shr 4) and 0x0f]).append(HEX[b.toInt() and 0x0f])
                }
            }
        }
        return out.toString()
    }

    private val HEX = "0123456789ABCDEF".toCharArray()
}
