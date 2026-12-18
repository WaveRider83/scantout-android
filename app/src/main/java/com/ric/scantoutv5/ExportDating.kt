package com.ric.scantoutv5

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Datage des fichiers exportés avec la **date de prise de vue** (ajout Ric 18/12) — partie PURE,
 * sans aucun import Android : tout est vérifiable en JVM (`ExportDatingTest`).
 *
 * Le problème : l'export local écrit par SAF (`DocumentFile` + `openOutputStream`), donc chaque
 * fichier reçoit la date d'écriture. Ric veut le comportement d'un copier-coller manuel : l'image
 * exportée garde la date de sa capture (EXIF, repli mtime source), pas la date de l'export.
 *
 * La seule façon de poser une date est `File.setLastModified`, qui exige un **chemin réel**.
 * D'où deux morceaux, chacun décidé sans jamais faire échouer l'export :
 *  1. traduire un docId SAF d'ExternalStorageProvider (`primary:Documents/…`) en chemin
 *     (`/storage/emulated/0/Documents/…`). Les volumes non résolubles (carte SD, USB) restent
 *     non datés — comportement actuel de l'export, sans erreur ;
 *  2. décider « datage actif ? » = `MANAGE_EXTERNAL_STORAGE` accordé **et** cible résoluble.
 *     Sans permission, l'export se fait exactement comme avant : les fichiers portent la date
 *     de l'export. Aucune exception n'est jamais remontée : au pire le datage est inactif.
 *
 * Les `.txt`, HTML et PDF **ne sont pas datés** (décision Ric) : ils sont générés à l'export et
 * portent donc la date de l'export — c'est leur sens.
 */
object ExportDating {

    /** Autorité SAF des volumes de stockage : la seule dont les docId sont des chemins. */
    const val EXTERNAL_STORAGE_AUTHORITY: String = "com.android.externalstorage.documents"

    /** Préfixe de docId du volume interne : `primary:Documents/…`. */
    const val PRIMARY_PREFIX: String = "primary:"

    /** Racine réelle du volume interne (ce que `primary:` désigne). */
    const val PRIMARY_ROOT: String = "/storage/emulated/0"

    /** Ce que fait le datage pour un export, décidé UNE fois avant d'écrire quoi que ce soit. */
    enum class Mode {
        /** Permission accordée et cible résoluble : chaque image écrite reçoit sa date de prise. */
        ACTIVE,

        /** `MANAGE_EXTERNAL_STORAGE` non accordé : l'export se fait, sans datage. */
        NO_PERMISSION,

        /** Permission accordée mais dossier non résoluble (carte SD, USB, fournisseur tiers). */
        UNRESOLVED,
    }

    /** Issue du datage d'UN fichier. Aucune valeur ne signifie « échec de l'export ». */
    enum class Outcome {
        /** Date de prise de vue posée sur le fichier destination. */
        DATED,

        /** Aucune date source (ni EXIF, ni mtime) : on n'invente pas de date. */
        NO_DATE,

        /** Chemin destination non résoluble (SD/USB) : fichier laissé à la date de l'export. */
        UNRESOLVED,

        /** `setLastModified` a refusé : fichier laissé à la date de l'export. */
        FAILED,

        /** Datage inactif (permission non accordée) : comportement historique de l'export. */
        INACTIVE,
    }

    /**
     * Décision pure « datage actif ? » : la permission **et** une cible résoluble.
     * La permission seule ne suffit pas (un dossier sur carte SD resterait non datable).
     */
    fun mode(allFilesGranted: Boolean, treePath: String?): Mode = when {
        !allFilesGranted -> Mode.NO_PERMISSION
        treePath.isNullOrBlank() -> Mode.UNRESOLVED
        else -> Mode.ACTIVE
    }

    /**
     * Date à poser sur le fichier destination : EXIF de la capture, sinon mtime de la source,
     * sinon `null`. **Jamais** de date inventée : un `null` laisse le fichier à la date de
     * l'export (et le bilan le dit).
     */
    fun captureDate(exifMs: Long?, mtimeMs: Long?): Long? = when {
        exifMs != null && exifMs > 0L -> exifMs
        mtimeMs != null && mtimeMs > 0L -> mtimeMs
        else -> null
    }

    /** Tree URI SAF (`content://…documents/tree/primary%3ADocuments`) → chemin racine, ou `null`. */
    fun treeUriToPath(treeUri: String?): String? = docIdOf(treeUri, "tree")?.let(::docIdToPath)

    /**
     * Document URI SAF du fichier réellement écrit
     * (`…/tree/primary%3ADocuments/document/primary%3ADocuments%2FGroupe%2Fimg.jpg`) → chemin.
     *
     * On résout le **document rendu** et non « racine + nom » : le fournisseur peut renommer un
     * doublon (`img (1).jpg`), et deviner le nom donnerait un chemin faux — donc une date posée
     * au mauvais endroit, ou pas posée du tout sur le vrai fichier.
     */
    fun documentUriToPath(documentUri: String?): String? = docIdOf(documentUri, "document")?.let(::docIdToPath)

    /**
     * docId → chemin réel. **Seul le volume interne est résolu** (`primary:`) : c'est le seul dont
     * on connaisse la racine de façon fiable. Un identifiant de volume amovible (`1234-ABCD:…`),
     * une racine de fournisseur cloud / Downloads, ou une remontée `..` rendent `null` — l'appelant
     * garde alors le comportement actuel de l'export, sans erreur.
     */
    fun docIdToPath(docId: String?): String? {
        val id = docId ?: return null
        if (!id.startsWith(PRIMARY_PREFIX)) return null
        val parts = id.removePrefix(PRIMARY_PREFIX).trim('/')
            .split('/')
            .filter { it.isNotEmpty() }
        // Une remontée de répertoire n'est jamais un chemin de destination légitime.
        if (parts.any { it == "." || it == ".." }) return null
        return if (parts.isEmpty()) PRIMARY_ROOT else PRIMARY_ROOT + "/" + parts.joinToString("/")
    }

    // ---------- Bilan ----------

    /**
     * Compte honnête du datage d'un export. `images` = fichiers image que l'export a eu à traiter
     * (écrits OU laissés inchangés parce que déjà à jour) ; les documents (`.txt`, HTML, PDF) n'y
     * entrent pas — ils ne sont jamais datés.
     */
    data class Tally(
        val images: Int = 0,
        val dated: Int = 0,
        val noDate: Int = 0,
        val unresolved: Int = 0,
        val failed: Int = 0,
        val inactive: Int = 0,
    ) {
        fun with(outcome: Outcome): Tally = when (outcome) {
            Outcome.DATED -> copy(images = images + 1, dated = dated + 1)
            Outcome.NO_DATE -> copy(images = images + 1, noDate = noDate + 1)
            Outcome.UNRESOLVED -> copy(images = images + 1, unresolved = unresolved + 1)
            Outcome.FAILED -> copy(images = images + 1, failed = failed + 1)
            Outcome.INACTIVE -> copy(images = images + 1, inactive = inactive + 1)
        }

        fun plus(other: Tally): Tally = Tally(
            images = images + other.images,
            dated = dated + other.dated,
            noDate = noDate + other.noDate,
            unresolved = unresolved + other.unresolved,
            failed = failed + other.failed,
            inactive = inactive + other.inactive,
        )
    }

    /** Mode + bilan d'un export, portés ensemble dans le résultat (écran, statut mémorisé). */
    data class Dating(val mode: Mode = Mode.NO_PERMISSION, val tally: Tally = Tally()) {
        /** Fusionne le bilan d'un groupe dans celui d'un export multi-groupes (le mode est commun). */
        fun plus(other: Dating): Dating = Dating(mode, tally.plus(other.tally))

        /** Phrase de bilan ; vide quand l'export n'a traité aucune image. */
        val label: String get() = datingLabel(mode, tally)
    }

    /**
     * « 42/43 images datées (date de prise de vue) » + le détail de ce qui n'a pas pu l'être ;
     * ou l'explication du datage inactif. Vide s'il n'y a aucune image (rien à datrer).
     */
    fun datingLabel(mode: Mode, tally: Tally): String {
        if (tally.images == 0) return ""
        return when (mode) {
            Mode.NO_PERMISSION ->
                "dates des fichiers : date de l'export (accès aux fichiers non accordé)"
            Mode.UNRESOLVED ->
                "dates des fichiers : date de l'export (dossier non résoluble — carte SD ou USB)"
            Mode.ACTIVE -> buildString {
                append("${tally.dated}/${tally.images} images datées (date de prise de vue)")
                if (tally.noDate > 0) append(", ${tally.noDate} sans date source")
                if (tally.unresolved > 0) append(", ${tally.unresolved} chemin non résoluble")
                if (tally.failed > 0) append(", ${tally.failed} date non posée")
            }
        }
    }

    // ---------- Décodage / analyse d'URI (sans android.net.Uri) ----------

    /** Décode les `%XX` d'un segment ; `null` si l'encodage est invalide. */
    private fun decode(raw: String): String? {
        if ('%' !in raw) return raw
        val out = StringBuilder(raw.length)
        val bytes = ByteArrayOutputStream()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '%') {
                if (i + 2 >= raw.length) return null
                val hi = hex(raw[i + 1])
                val lo = hex(raw[i + 2])
                if (hi < 0 || lo < 0) return null
                bytes.write(hi * 16 + lo)
                i += 3
                // Une suite d'octets encodés forme UN caractère UTF-8 : on ne décode qu'en fin de suite.
                if (i >= raw.length || raw[i] != '%') {
                    out.append(String(bytes.toByteArray(), StandardCharsets.UTF_8))
                    bytes.reset()
                }
            } else {
                out.append(c)
                i += 1
            }
        }
        return out.toString()
    }

    private fun hex(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    /** docId porté par un URI `content://<autorité>/tree/<docId>` ou `…/document/<docId>`. */
    private fun docIdOf(uri: String?, kind: String): String? {
        val raw = uri?.trim().orEmpty()
        if (!raw.startsWith("content://", ignoreCase = true)) return null
        val rest = raw.substring("content://".length)
        val authority = rest.substringBefore('/')
        if (!authority.equals(EXTERNAL_STORAGE_AUTHORITY, ignoreCase = true)) return null
        val segments = rest.substringAfter('/', "").split('/')
        val at = segments.indexOfFirst { it == kind }
        if (at < 0 || at + 1 >= segments.size) return null
        return decode(segments[at + 1])?.takeIf { it.isNotBlank() }
    }
}

/**
 * Applique le datage à UN fichier écrit par l'export. Pure (le chemin réel et l'écriture de date
 * sont injectables) : les tests vérifient qu'un refus ou une cible non résoluble ne lève jamais.
 */
internal class ExportDatingSink(
    private val mode: ExportDating.Mode,
    private val resolve: (String?) -> String? = ExportDating::documentUriToPath,
    private val setDate: (String, Long) -> Boolean = { path, ms -> File(path).setLastModified(ms) },
) {

    /**
     * Pose [dateMs] sur le fichier destination.
     *
     * Ne lève **jamais** : permission refusée, chemin non résoluble, date absente ou refus du
     * système rendent seulement une issue « non daté ». Le datage ne doit jamais bloquer l'export.
     */
    fun date(documentUri: String?, dateMs: Long?): ExportDating.Outcome = try {
        when {
            mode != ExportDating.Mode.ACTIVE -> ExportDating.Outcome.INACTIVE
            dateMs == null || dateMs <= 0L -> ExportDating.Outcome.NO_DATE
            else -> {
                val path = resolve(documentUri)
                when {
                    path.isNullOrBlank() -> ExportDating.Outcome.UNRESOLVED
                    setDate(path, dateMs) -> ExportDating.Outcome.DATED
                    else -> ExportDating.Outcome.FAILED
                }
            }
        }
    } catch (e: Exception) {
        ExportDating.Outcome.FAILED
    }
}
