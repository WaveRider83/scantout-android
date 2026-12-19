package com.ric.scantoutv5

import java.io.File
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Locale

/**
 * Partage système d'un groupe (`ACTION_SEND`) — le complément de l'export local.
 *
 * L'export local écrit directement dans le dossier choisi (SAF). Le partage sert les destinations
 * qu'aucune écriture directe ne peut atteindre : le SAF mesuré sur le S22 ne permet pas d'écrire
 * chez un fournisseur cloud (le droit accordé sur un fichier ne remonte pas à son dossier —
 * `query` / `createDocument` sur le parent lèvent `SecurityException`, et le sélecteur ne propose
 * aucune racine cloud). L'app prépare alors des fichiers locaux et le sélecteur système les passe
 * à l'app de destination, qui les range elle-même.
 *
 * Ce fichier contient la logique PURE de ce partage : liste des fichiers réellement présents,
 * type MIME réel, action (`ACTION_SEND` ou `ACTION_SEND_MULTIPLE`), URI `FileProvider` et poids
 * total. Aucun import Android : tout est vérifiable en JVM (PublishShareTest).
 * Le rendu Compose et l'`Intent` (PublishToCloud.kt) ne font que brancher
 * ces décisions.
 */
/**
 * Un fichier du lot. [groupId]/[groupName]/[groupFolder] sont l'appartenance au groupe et le
 * dossier visé pour ce fichier. Les porter PAR FICHIER (et non par lot) rend l'appartenance
 * vérifiable en JVM : aucun fichier ne peut changer de groupe entre l'aperçu et l'envoi.
 */
data class PublishItem(
    val file: File,
    val name: String,
    val mime: String,
    val groupId: String? = null,
    val groupName: String? = null,
    val groupFolder: List<String>? = null,
) {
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

    /** Titre neutre du sélecteur : aucune app n'est visée, les cibles installées sont proposées. */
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
     * arborescence côté destination et ferait empiler les doublons ; on le remplace donc par « _ »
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
    fun plan(
        candidates: List<File>,
        groupId: String? = null,
        groupName: String? = null,
        groupFolder: List<String>? = null,
    ): List<PublishItem> =
        candidates
            .filter { it.isFile && it.canRead() }
            .map { PublishItem(it, it.name, mimeOf(it.name), groupId, groupName, groupFolder) }

    /**
     * `ACTION_SEND` quand il n'y a qu'un fichier (extra `EXTRA_STREAM` scalaire), `ACTION_SEND_MULTIPLE`
     * au-delà (extra liste). Un seul fichier envoyé en `SEND_MULTIPLE` est refusé par plusieurs
     * cibles (dont certaines apps de stockage) : le choix est donc une règle, pas un détail.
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

    /**
     * Longueur maximale d'un segment de nom. Bornée parce que la cible E5 est la MÊME arborescence
     * que l'Explorateur Windows : 56 + « [gid8] » (11) + le reste du chemin doit rester bien sous
     * les ~260 caractères qu'un PC sait écrire.
     */
    const val SEGMENT_MAX: Int = 56

    /** Profondeur maximale suivie dans l'arbre des groupes (garde-fou anti-cycle, décision Ric). */
    const val MAX_DEPTH: Int = 64

    /** Racine du dossier local : inconnue de l'app — c'est Ric qui la choisit dans le sélecteur. */
    const val ROOT_PLACEHOLDER: String = "…"

    /** Replié ASCII : accents retirés (NFD + marques combinantes). Casse conservée. */
    fun asciiFold(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    /**
     * Segment utilisable comme nom de dossier ou de fichier sur Windows ET sur Android :
     * ASCII replié, caractères interdits remplacés par « _ », espaces compactés, borné.
     * Ne dépend d'aucun état : deux appels sur le même nom donnent le même résultat.
     */
    fun segment(raw: String, max: Int = SEGMENT_MAX): String {
        val cleaned = asciiFold(raw)
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.', ' ')
        val bounded = cleaned.take(max).trim('.', ' ')
        return bounded.ifBlank { "_" }
    }

    /**
     * Segments de dossier d'un groupe : ses ANCÊTRES puis lui-même, chacun replié ASCII avec la
     * règle de [segment] (décision Ric : l'arborescence exportée reproduit celle de l'app,
     * `<parent>/<enfant>/<petit-enfant>`). Aucun identifiant ajouté : le dossier porte le nom du
     * groupe, sinon il ne « reproduit » plus l'arbre de l'app — les collisions de noms repliés sont
     * donc réelles et refusées ([siblingCollisions]), jamais fusionnées en silence.
     */
    fun segments(breadcrumb: List<String>): List<String> =
        breadcrumb.filter { it.isNotBlank() }.map { segment(it) }

    /**
     * Nom du fichier fiche déposé dans le dossier du groupe : fil d'Ariane replié, à plat.
     * Le préfixe de groupe RESTE dans le nom (décision Ric) et le dossier ne le remplace jamais :
     * il s'y ajoute. Identique quel que soit le périmètre choisi, donc jamais de doublon créé en
     * passant de « ce groupe » à « tous les groupes ».
     */
    fun fileName(breadcrumb: List<String>): String =
        segment(breadcrumb.filter { it.isNotBlank() }.joinToString(" - ")) + ".pdf"

    /**
     * Suffixe de la version compressée d'une capture, dans le MÊME dossier que l'original :
     * `scan_1701.jpg` → `scan_1701_c.jpg` (décision Ric : un seul envoi par groupe, donc un seul
     * geste de sélection dans la destination ; deux sous-dossiers imposeraient deux sélections).
     */
    const val COMPRESSED_SUFFIX: String = "_c"

    /** Nom de la copie compressée d'une capture : suffixe inséré avant l'extension. */
    fun compressedName(page: String): String {
        val ext = page.substringAfterLast('.', "")
        val base = if (ext.isEmpty()) page else page.dropLast(ext.length + 1)
        return if (ext.isEmpty()) base + COMPRESSED_SUFFIX else base + COMPRESSED_SUFFIX + "." + ext
    }

    /**
     * Copie dans [staging] les images d'un lot : pour chaque capture, l'ORIGINAL (`scans/`, qualité
     * complète) puis sa version COMPRESSÉE (`scans_opt/`, suffixe `_c`) — d'où deux fichiers par
     * capture, distingués par un suffixe stable, donc jamais de doublon d'un envoi à l'autre.
     *
     * Une capture absente de `scans/` est ignorée (aucune entrée inventée) ; un compressé manquant
     * ne prive pas l'original. Aucun fichier source n'est modifié ni déplacé.
     */
    fun stageCaptures(pages: List<String>, originals: File, compressed: File, staging: File): List<File> {
        staging.mkdirs()
        val out = mutableListOf<File>()
        for (page in pages) {
            val original = File(originals, page)
            if (!original.isFile || !original.canRead()) continue
            val dst = File(staging, flatName(page))
            original.copyTo(dst, overwrite = true)
            out += dst
            val opt = File(compressed, page)
            if (opt.isFile && opt.canRead()) {
                val cDst = File(staging, flatName(compressedName(page)))
                opt.copyTo(cDst, overwrite = true)
                out += cDst
            }
        }
        return out
    }

    /**
     * Copie dans [staging] les ORIGINAUX d'un lot — **sans** les versions compressées `_c`.
     *
     * C'est le contenu images du format de partage « Fichiers du groupe » : un seul jeu d'images
     * (les originaux, copiés binairement donc EXIF intact), les `.txt` OCR et le HTML de synthèse
     * venant à côté. Une capture absente de `scans/` est ignorée (aucune entrée inventée) et aucun
     * fichier source n'est modifié ni déplacé.
     */
    fun stageOriginals(pages: List<String>, originals: File, staging: File): List<File> {
        staging.mkdirs()
        val out = mutableListOf<File>()
        for (page in pages) {
            val original = File(originals, page)
            if (!original.isFile || !original.canRead()) continue
            val dst = File(staging, flatName(page))
            if (runCatching { original.copyTo(dst, overwrite = true) }.isSuccess) out += dst
        }
        return out
    }

    /**
     * Nom daté `AAAA-MM-JJ_nom.jpg` : là où la date de fichier est écrasée (upload OneDrive), le
     * nom garde le tri chronologique. Sans date connue, le nom reste inchangé — on n'invente rien.
     */
    fun datedName(page: String, isoDate: String?): String =
        if (isoDate.isNullOrBlank()) flatName(page) else flatName("${isoDate}_$page")

    /** Date locale (AAAA-MM-JJ) d'un instant epoch ms ; `null` si l'instant n'est pas exploitable. */
    fun isoDate(epochMs: Long?): String? =
        if (epochMs == null || epochMs <= 0L) null
        else runCatching {
            java.time.Instant.ofEpochMilli(epochMs)
                .atZone(java.time.ZoneId.systemDefault())
                .toLocalDate()
                .toString()
        }.getOrNull()

    /**
     * Table des entrées d'une archive : chaque pièce sous les dossiers de son groupe. Le partage
     * système ne sait pas transporter de dossier — l'archive est la seule voie qui le fasse.
     *
     * Deux pièces qui tomberaient sur le même chemin sont départagées par `-2`, `-3`… et le
     * nombre de renommages est REMONTÉ : un lot ne change jamais de nom en silence.
     */
    data class ZipEntries(val entries: List<Pair<String, File>>, val renamed: Int = 0)

    /** Chemin d'une pièce dans l'archive : dossiers du groupe puis nom du fichier. */
    fun zipPath(item: PublishItem): String {
        val dirs = item.groupFolder.orEmpty().filter { it.isNotBlank() }
        return (dirs + item.name).joinToString("/")
    }

    fun zipEntries(items: List<PublishItem>): ZipEntries {
        val used = HashSet<String>()
        val out = mutableListOf<Pair<String, File>>()
        var renamed = 0
        for (item in items) {
            var path = zipPath(item)
            if (!used.add(path)) {
                renamed++
                val dot = path.lastIndexOf('.')
                val stem = if (dot > 0) path.substring(0, dot) else path
                val ext = if (dot > 0) path.substring(dot) else ""
                var n = 2
                while (!used.add("$stem-$n$ext")) n++
                path = "$stem-$n$ext"
            }
            out += path to item.file
        }
        return ZipEntries(out, renamed)
    }

    /**
     * Écrit l'archive et renvoie sa taille en octets, `null` si l'écriture échoue. Les entrées
     * gardent l'ordre reçu (trié en amont) : la même sélection donne toujours la même archive.
     *
     * [directories] sont écrites en tête, une par dossier, y compris **vides** : l'archive doit
     * refléter l'arbre des groupes comme le fait la synchro locale (« un groupe = un dossier, même
     * vide »). Un chemin sans `/` final est complété.
     */
    fun writeZip(
        entries: List<Pair<String, File>>,
        out: File,
        directories: List<String> = emptyList(),
    ): Long? = runCatching {
        out.parentFile?.mkdirs()
        java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(out.outputStream())).use { zip ->
            for (d in directories.map { if (it.endsWith("/")) it else "$it/" }.distinct().sorted()) {
                zip.putNextEntry(java.util.zip.ZipEntry(d))
                zip.closeEntry()
            }
            for ((path, file) in entries) {
                if (!file.isFile) continue
                zip.putNextEntry(java.util.zip.ZipEntry(path))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        out.length()
    }.getOrNull()

    /**
     * Copie dans [staging] les images de [pages] selon [set] : fichiers de `scans/` (originaux),
     * fichiers de `scans_opt/` déposés sous leur nom `_c`, ou les deux.
     *
     * Un original absent est ignoré ; un dérivé manquant ne remplace JAMAIS l'original (il n'y a
     * pas de repli silencieux : le lot ne contient que ce qui existe réellement).
     *
     * [dates] associe une capture à sa date de prise (AAAA-MM-JJ) : le fichier déposé est alors
     * préfixé de cette date, pour que le tri reste juste chez un stockage qui réécrit les dates.
     */
    fun stageSet(
        pages: List<String>,
        originals: File,
        compressed: File,
        staging: File,
        set: ImageSet,
        dates: Map<String, String> = emptyMap(),
    ): List<File> {
        staging.mkdirs()
        val out = mutableListOf<File>()
        for (page in pages) {
            val iso = dates[page]
            if (set.hasOriginals) {
                val src = File(originals, page)
                if (src.isFile && src.canRead()) {
                    val dst = File(staging, datedName(page, iso))
                    if (runCatching { src.copyTo(dst, overwrite = true) }.isSuccess) out += dst
                }
            }
            if (set.hasCompressed) {
                val src = File(compressed, page)
                if (src.isFile && src.canRead()) {
                    val dst = File(staging, datedName(compressedName(page), iso))
                    if (runCatching { src.copyTo(dst, overwrite = true) }.isSuccess) out += dst
                }
            }
        }
        return out
    }

    /** Chemin visé tel qu'affiché ; `null`/vide = envoi à plat (sauvegarde complète). */
    fun targetPath(segments: List<String>?): String =
        if (segments.isNullOrEmpty()) "$ROOT_PLACEHOLDER (à plat)"
        else "$ROOT_PLACEHOLDER/" + segments.joinToString("/")

    /**
     * Groupe d'accroche d'un lot de partage : si [ids] forme une BRANCHE de l'arbre (un groupe et
     * ses descendants, cas de la fiche d'un groupe), rend l'identifiant de la racine de cette
     * branche. Une sélection hétérogène (plusieurs branches sans ancêtre commun) rend `null` :
     * aucun dossier ne peut alors porter le lot, le format « Fichiers du groupe » est indisponible.
     */
    fun branchRoot(groups: List<GroupRef>, ids: List<String>): String? {
        val byId = groups.associateBy { it.id }
        val set = ids.filter { byId.containsKey(it) }.distinct()
        if (set.isEmpty()) return null
        fun ancestorsOf(id: String): Set<String> {
            val out = mutableSetOf<String>()
            var cur = byId[id]
            var guard = 0
            while (cur != null && guard++ < MAX_DEPTH) {
                out += cur.id
                cur = cur.parentId?.let { byId[it] }
            }
            return out
        }
        val ancestors = set.associateWith { ancestorsOf(it) }
        val roots = set.filter { candidate -> set.all { ancestors[it]!!.contains(candidate) } }
        return roots.singleOrNull()
    }

    /** Fil d'Ariane d'un groupe, parents d'abord ; liste vide si l'identifiant est inconnu. */
    fun breadcrumb(groups: List<GroupRef>, id: String?): List<String> {
        if (id == null) return emptyList()
        val byId = groups.associateBy { it.id }
        val out = ArrayDeque<String>()
        var cur = byId[id]
        var guard = 0
        while (cur != null && guard++ < MAX_DEPTH) {
            out.addFirst(cur.name)
            cur = cur.parentId?.let { byId[it] }
        }
        return out.toList()
    }

    /**
     * Collisions de dossiers entre FRÈRES (même parent) : deux noms qui se replient identiquement
     * désigneraient le même dossier de destination. Rend la collision pour CHAQUE groupe concerné.
     */
    fun siblingCollisions(groups: List<GroupRef>): Map<String, FolderCollision> {
        val out = mutableMapOf<String, FolderCollision>()
        for ((_, siblings) in groups.groupBy { it.parentId ?: "" }) {
            for ((seg, same) in siblings.groupBy { segment(it.name) }) {
                if (same.size < 2) continue
                for (g in same) {
                    val other = same.first { it.id != g.id }
                    out[g.id] = FolderCollision(seg, other.id, other.name)
                }
            }
        }
        return out
    }

    /** Vrai si le nom désigne la copie compressée d'une capture (`..._c.jpg`). */
    fun isCompressed(name: String): Boolean = name.contains(COMPRESSED_SUFFIX + ".")

    /** Compte d'un lot image : originaux, compressés, volume total — ce que l'écran annonce. */
    data class Tally(val originals: Int, val compressed: Int, val documents: Int, val bytes: Long) {
        val total: Int get() = originals + compressed + documents
    }

    /** Extensions comptées comme images : les seules à avoir un dérivé compressé. */
    fun isImage(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "heic")

    fun tally(items: List<PublishItem>): Tally {
        val compressed = items.count { isCompressed(it.name) }
        val images = items.count { isImage(it.name) }
        return Tally(images - compressed, compressed, items.size - images, totalBytes(items))
    }

    private val HEX = "0123456789ABCDEF".toCharArray()
}

// ---------- Modèle pur du partage ----------

/** Référence minimale d'un groupe — modèle pur, hors Android et hors `GroupsStore`. */
data class GroupRef(val id: String, val name: String, val parentId: String?)

/**
 * Collision de noms de dossiers entre deux FRÈRES (même parent) : `Secteur Alpha` et
 * `Secteur Nimes` se replient tous deux en `Secteur Nimes`. Refus explicite, jamais de fusion
 * silencieuse (décision Ric).
 */
data class FolderCollision(val segment: String, val otherId: String, val otherName: String)
