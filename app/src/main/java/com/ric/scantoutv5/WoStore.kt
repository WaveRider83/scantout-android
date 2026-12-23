package com.ric.scantoutv5

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.ric.scantoutv5.receipt.TicketFiche
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Rapport d'intervention (PDF WOFR) indexé par l'app.
 *
 * [pdf] = nom du PDF dans `filesDir/wo/` pour un import par sélecteur (copie app, [src] nul) ou
 * chemin RELATIF dans le dossier local choisi par Ric quand [src] == [SRC_DOSSIER] — dans ce cas
 * le PDF n'est jamais copié dans l'app, l'index seul est conservé.
 */
data class WoRapport(
    val wo: String,
    val date: String? = null, // date d'intervention AAAA-MM-JJ
    val pdf: String? = null, // nom (copie app) ou chemin relatif (dossier source)
    val rapport: String? = null, // n° de rapport du document
    val sn: String? = null, // n° de série matériel lu dans le rapport
    val src: String? = null, // SRC_DOSSIER = dossier local choisi ; null = copie app
    val taille: Long? = null, // taille du PDF au dernier scan (saut des fichiers inchangés)
    val mtime: Long? = null, // mtime du PDF au dernier scan
    val heure: String? = null, // heure de début d'intervention HH:mm
) {
    /** Vrai si le PDF vit dans le dossier local choisi par Ric (jamais copié dans l'app). */
    val depuisDossier: Boolean get() = src == WoStore.SRC_DOSSIER
}

/** Résolution groupe → rapport WOFR : [auto] = liaison automatique à persister (SN + date). */
data class WoLienResolu(val rapport: WoRapport?, val auto: Boolean)

/** PDF trouvé dans le dossier source choisi (DocumentFile + chemin relatif + métadonnées). */
data class WoPdfSource(
    val doc: DocumentFile,
    val relPath: String,
    val size: Long,
    val mtime: Long,
)

/**
 * Index des rapports d'intervention WOFR (`filesDir/wo_reports.json`).
 *
 * Deux sources coexistent :
 *  - le dossier LOCAL choisi par Ric ([Settings.woFolderUri], SAF `OpenDocumentTree`) : le scan
 *    parcourt les `*.pdf` (sous-dossiers inclus), lit le texte ([PdfOcr]) et n'enregistre QUE
 *    l'index (n° WO, date, n° de rapport, SN, chemin relatif, taille/mtime). Le PDF reste dans
 *    son dossier source ; aucun fichier n'y est jamais supprimé ;
 *  - l'import par sélecteur de fichiers (historique) : PDF copiés dans `filesDir/wo/` ([src] nul).
 *
 * La fiche NDF garde sa liaison par date ([lierFiches]) ; le GROUPE est rattaché à son rapport
 * par le SN ([rapportDuGroupe] : [SnLinkStore] / vote OCR + date des captures, liaison persistée
 * dans [WoLinkStore]) pour que le partage et l'export soient déterministes.
 *
 * Même contrat d'écriture que [TicketsStore] : bak → tmp → rename, lecture tolérante.
 */
object WoStore {
    const val FILE_NAME = "wo_reports.json"
    /** Version du format/extraction de l'index. À incrémenter quand l'extraction change :
     *  un index d'une version antérieure est relu en entier au scan suivant. */
    const val VERSION = 4
    private const val ROOT = "rapports"

    /** Source = dossier local choisi par Ric (chemin relatif dans [WoRapport.pdf]). */
    const val SRC_DOSSIER = "dossier"

    fun dossier(context: Context): File = File(context.filesDir, "wo").apply { mkdirs() }
    private fun file(context: Context) = File(context.filesDir, FILE_NAME)
    private fun linkFile(context: Context): File = WoLinkStore.file(context)

    // ---- API applicative (Context) ------------------------------------------------------

    @Synchronized
    fun load(context: Context): List<WoRapport> = readFile(file(context))

    /** Version de l'index sur disque (0 si absent/illisible) : < [VERSION] ⇒ relecture forcée. */
    fun versionIndex(context: Context): Int =
        runCatching { JSONObject(file(context).readText()).optInt("version", 0) }.getOrDefault(0)

    /** Ajoute ou remplace (même n° WO) et renvoie la liste à jour, triée date puis n° WO. */
    @Synchronized
    fun ajouter(context: Context, r: WoRapport): List<WoRapport> {
        val liste = readFile(file(context)).filterNot { it.wo.equals(r.wo, ignoreCase = true) } +
            r.copy(wo = r.wo.uppercase())
        val tri = liste.sortedWith(compareBy({ it.date ?: "" }, { it.wo }))
        writeFile(file(context), tri)
        return tri
    }

    /** Remplace toute la bibliothèque (scan/relecture). Tri date puis WO. */
    @Synchronized
    fun remplacer(context: Context, rapports: List<WoRapport>): List<WoRapport> {
        val tri = rapports
            .map { it.copy(wo = it.wo.uppercase()) }
            .distinctBy { it.wo }
            .sortedWith(compareBy({ it.date ?: "" }, { it.wo }))
        writeFile(file(context), tri)
        return tri
    }

    /**
     * Retire l'entrée de l'index. Le PDF du dossier source n'est JAMAIS supprimé (l'app n'y a
     * pas d'accès en écriture et n'a pas à effacer un fichier qu'elle n'a pas créé) ; seule la
     * copie créée par l'app pour un import par sélecteur (`filesDir/wo/`, [WoRapport.depuisDossier]
     * faux) est effacée, comme avant — sinon « Relire les PDF » la ré-importerait.
     */
    @Synchronized
    fun supprimer(context: Context, wo: String): List<WoRapport> {
        val f = file(context)
        val r = readFile(f).firstOrNull { it.wo.equals(wo, ignoreCase = true) }
        val liste = retirer(f, wo)
        if (r != null && !r.depuisDossier) {
            r.pdf?.takeIf { it.isNotBlank() }?.let { nom ->
                runCatching { File(dossier(context), nom).delete() }
            }
        }
        return liste
    }

    /** Retire une entrée de l'index [f] sans toucher à aucun PDF. Renvoie la liste à jour. */
    internal fun retirer(f: File, wo: String): List<WoRapport> {
        val avant = readFile(f)
        val liste = avant.filterNot { it.wo.equals(wo, ignoreCase = true) }
        writeFile(f, liste)
        return liste
    }

    /**
     * Liaison par date sur les fiches NDF existantes sans réf. : une fiche dont la date a un
     * rapport unique récupère son n° de WO. Renvoie le nombre de fiches mises à jour.
     */
    @Synchronized
    fun lierFiches(context: Context): Int {
        val rapports = readFile(file(context))
        if (rapports.isEmpty()) return 0
        val fiches = TicketsStore.load(context)
        val maj = LinkedHashMap<String, TicketFiche>()
        fiches.forEach { (nom, f) ->
            if (!f.refExterne.isNullOrBlank()) return@forEach
            val ref = choisirPourFiche(rapports, f.date, f.heure)?.wo ?: return@forEach
            maj[nom] = f.copy(refExterne = ref)
        }
        if (maj.isNotEmpty()) TicketsStore.putAll(context, maj)
        return maj.size
    }

    // ---- Rattachement groupe ↔ rapport WOFR (SN + date) ---------------------------------

    /**
     * SN du groupe : SN lié ([SnLinkStore.snOf], manuel ou auto), sinon vote OCR des captures.
     */
    fun snGroupe(context: Context, groupId: String): String? {
        SnLinkStore.snOf(context, groupId)?.takeIf { it.isNotBlank() }?.let { return it }
        val g = GroupsStore.byId(context, groupId) ?: return null
        if (g.pages.isEmpty()) return null
        // Une seule lecture du store OCR pour tout le groupe (pas un parse par page).
        val texts = runCatching { OcrSelectionStore.allTexts(context) }.getOrNull() ?: return null
        return runCatching { SnDetect.votes(context, g.pages.map { texts[it] })?.sn }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /**
     * Date du groupe = date de ses captures (EXIF de la première page qui en porte un), repli
     * `createdAt` du groupe. `null` si rien n'est datable.
     */
    fun dateGroupe(context: Context, groupId: String): LocalDate? {
        val g = GroupsStore.byId(context, groupId) ?: return null
        val dir = CapturesStore.scansDir(context)
        val exif = g.pages.firstNotNullOfOrNull { p ->
            runCatching { CapturesStore.exifTime(File(dir, p)) }.getOrNull()
        }
        val ms = exif ?: g.createdAt
        if (ms <= 0L) return null
        return runCatching {
            Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
        }.getOrNull()
    }

    /**
     * Rapport WOFR rattaché au groupe :
     *  1. lien persisté ([WoLinkStore]) : manuel/auto s'il désigne un rapport présent ; lien
     *     explicite VIDE = l'utilisateur l'a retiré (jamais re-résolu) ;
     *  2. sinon résolution automatique ([resoudre]) : SN + date, et à défaut un rapport WOFR
     *     unique à la date du groupe — le meilleur candidat est retenu puis la liaison est
     *     persistée (auto) pour que le partage suivant soit identique.
     *
     * [snConnu]/[dateConnue] évitent de relire le groupe quand l'appelant les a déjà.
     */
    fun rapportDuGroupe(
        context: Context,
        groupId: String,
        snConnu: String? = null,
        dateConnue: LocalDate? = null,
    ): WoRapport? {
        val rapports = load(context)
        if (rapports.isEmpty()) return null
        val lien = runCatching { WoLinkStore.linkOf(context, groupId) }.getOrNull()
        if (lien != null) {
            if (lien.wo.isBlank()) return null
            val direct = rapports.firstOrNull { it.wo.equals(lien.wo, ignoreCase = true) }
            if (direct != null) return direct
            if (!lien.auto) return null // lien manuel vers un rapport retiré de l'index : on ne remplace pas
        }
        val sn = snConnu?.takeIf { it.isNotBlank() } ?: snGroupe(context, groupId)
        val date = dateConnue ?: dateGroupe(context, groupId)
        val res = resoudre(rapports, null, sn, date)
        val best = res.rapport ?: return null
        runCatching { WoLinkStore.link(context, groupId, best.wo, auto = true) }
        return best
    }

    /** Rapports liés à plusieurs groupes visés (partage multi-groupes), sans doublon de WO. */
    fun rapportsDuGroupe(context: Context, groupIds: Collection<String>): List<WoRapport> =
        groupIds.mapNotNull { gid -> runCatching { rapportDuGroupe(context, gid) }.getOrNull() }
            .distinctBy { it.wo.uppercase() }

    // ---- Dossier source local (SAF) -----------------------------------------------------

    private fun arbreSource(context: Context): DocumentFile? {
        val uri = Settings.woFolderUri(context)?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: return null
        return runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull()
    }

    /**
     * Liste récursive des `*.pdf` d'un arbre SAF (dossier choisi), triée par chemin relatif.
     * Chaque entrée porte son DocumentFile, son chemin relatif (`sous/dossier/nom.pdf`), sa
     * taille et son mtime — de quoi sauter un fichier inchangé au scan suivant.
     */
    fun listerPdfs(context: Context, treeUri: Uri): List<WoPdfSource> {
        val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull() ?: return emptyList()
        val out = ArrayList<WoPdfSource>()
        fun walk(dir: DocumentFile, prefix: String) {
            val children = runCatching { dir.listFiles() }.getOrNull() ?: return
            for (c in children) {
                val name = runCatching { c.name }.getOrNull() ?: continue
                val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                val isDir = runCatching { c.isDirectory }.getOrDefault(false)
                if (isDir) {
                    walk(c, rel)
                } else if (name.endsWith(".pdf", ignoreCase = true)) {
                    out.add(
                        WoPdfSource(
                            doc = c,
                            relPath = rel,
                            size = runCatching { c.length() }.getOrDefault(0L),
                            mtime = runCatching { c.lastModified() }.getOrDefault(0L),
                        )
                    )
                }
            }
        }
        walk(root, "")
        return out.sortedBy { it.relPath }
    }

    /** Document SAF d'un rapport du dossier source, résolu par son chemin relatif (jamais deviné). */
    fun documentSource(context: Context, r: WoRapport): DocumentFile? {
        if (!r.depuisDossier) return null
        val rel = r.pdf?.takeIf { it.isNotBlank() } ?: return null
        var cur: DocumentFile = arbreSource(context) ?: return null
        val segs = rel.split('/').filter { it.isNotBlank() }
        if (segs.isEmpty()) return null
        for ((i, seg) in segs.withIndex()) {
            cur = runCatching { cur.findFile(seg) }.getOrNull() ?: return null
            if (i < segs.lastIndex && !runCatching { cur.isDirectory }.getOrDefault(false)) return null
        }
        return cur.takeIf { runCatching { it.isFile }.getOrDefault(false) }
    }

    /**
     * Copie le PDF d'un rapport depuis sa source RÉELLE vers [dest] : dossier source relu via
     * SAF (droit vérifié à chaque fois) ou copie app dans `filesDir/wo/`. Ne supprime jamais la
     * source. Renvoie false si la source est injoignable (droit perdu, PDF supprimé).
     */
    fun copierPdf(context: Context, r: WoRapport, dest: File): Boolean = runCatching {
        dest.parentFile?.mkdirs()
        if (r.depuisDossier) {
            val doc = documentSource(context, r) ?: return@runCatching false
            val ins = context.contentResolver.openInputStream(doc.uri) ?: return@runCatching false
            ins.use { input -> dest.outputStream().use { out -> input.copyTo(out) } }
            dest.length() > 0
        } else {
            val nom = r.pdf?.takeIf { it.isNotBlank() } ?: return@runCatching false
            val src = File(dossier(context), nom)
            if (!src.isFile || !src.canRead()) return@runCatching false
            src.copyTo(dest, overwrite = true)
            dest.length() > 0
        }
    }.getOrDefault(false)

    /** Nom de fichier envoyé pour le PDF d'un rapport (nom source aplati, suffixe `.pdf`). */
    fun nomPdf(r: WoRapport): String {
        val brut = (r.pdf ?: "${r.wo}.pdf").substringAfterLast('/').ifBlank { "${r.wo}.pdf" }
        val avecExt = if (brut.endsWith(".pdf", ignoreCase = true)) brut else "$brut.pdf"
        return PublishShare.flatName(avecExt)
    }

    /**
     * Copie le PDF du rapport dans le dossier de publication [dir] (staging temporaire, comme
     * `files/publish/`) — utilisé par les partages et `prepareFiles`. `null` = source injoignable.
     */
    fun stagerPourPartage(
        context: Context,
        r: WoRapport,
        dir: File = File(context.filesDir, PublishShare.DIR),
    ): File? {
        runCatching { dir.mkdirs() }
        val out = File(dir, nomPdf(r))
        return if (copierPdf(context, r, out) && out.length() > 0) out else null
    }

    /** Copie de travail (cacheDir) pour les exports qui écrivent en flux depuis un File. */
    fun copierVersCache(context: Context, r: WoRapport): File? {
        val dir = File(context.cacheDir, "wo_stage").apply { mkdirs() }
        val out = File(dir, nomPdf(r))
        return if (copierPdf(context, r, out) && out.length() > 0) out else null
    }

    // ---- logique pure (testable JVM) ----------------------------------------------------

    /** Rapports dont la date d'intervention est [date], triés par n° WO. */
    fun duJour(rapports: List<WoRapport>, date: LocalDate?): List<WoRapport> {
        if (date == null) return emptyList()
        val iso = date.toString()
        return rapports.filter { it.date == iso }.sortedBy { it.wo }
    }

    /** N° WO à retenir pour [date] : seulement s'il n'y a qu'un seul rapport ce jour-là. */
    fun refUnique(rapports: List<WoRapport>, date: LocalDate?): String? =
        duJour(rapports, date).singleOrNull()?.wo

    /** Écart maximal (jours) au-delà duquel un rapport n'est plus « le plus proche » d'un ticket. */
    const val ECART_MAX_JOURS = 7

    /**
     * Rapport WOFR proposé automatiquement pour une fiche NDF ([date] + [heure] du ticket) :
     *  1. même date : les rapports du jour, celui dont l'heure de début est la plus proche de
     *     l'heure du ticket (sans heure de ticket ou sans heure de rapport : premier par n° WO) ;
     *  2. aucune intervention ce jour-là : le rapport le plus proche en date, dans la fenêtre
     *     [ECART_MAX_JOURS] (à distance égale, le plus récent, puis par n° WO) ;
     *  3. sinon `null` (jamais de lien au-delà de la fenêtre).
     */
    fun choisirPourFiche(
        rapports: List<WoRapport>,
        date: LocalDate?,
        heure: LocalTime? = null,
    ): WoRapport? {
        if (date == null) return null
        val duJour = duJour(rapports, date)
        if (duJour.isNotEmpty()) {
            if (heure == null) return duJour.first()
            val cible = heure.hour * 60 + heure.minute
            return duJour.minWithOrNull(
                compareBy<WoRapport> { r ->
                    r.heure?.let { parseHeureMinutes(it) }?.let { kotlin.math.abs(it - cible) } ?: Int.MAX_VALUE
                }.thenBy { it.wo }
            )
        }
        return rapports.mapNotNull { r ->
            val d = r.date?.let { s -> runCatching { LocalDate.parse(s) }.getOrNull() } ?: return@mapNotNull null
            val ecart = kotlin.math.abs(ChronoUnit.DAYS.between(d, date).toInt())
            if (ecart > ECART_MAX_JOURS) null else r to ecart
        }.minWithOrNull(
            compareBy<Pair<WoRapport, Int>> { it.second }
                .thenByDescending { it.first.date ?: "" }
                .thenBy { it.first.wo }
        )?.first
    }

    /** Minutes depuis minuit d'une heure `HH:mm` (null si illisible). */
    fun parseHeureMinutes(h: String?): Int? {
        val m = h?.trim()?.split(':') ?: return null
        if (m.size != 2) return null
        val hh = m[0].toIntOrNull() ?: return null
        val mm = m[1].toIntOrNull() ?: return null
        if (hh !in 0..23 || mm !in 0..59) return null
        return hh * 60 + mm
    }

    /**
     * Tous les rapports du jour [date] (triés par n° WO), à proposer quand un ticket a plusieurs
     * WO candidats le même jour. Même filtre que [duJour].
     */
    fun candidats(rapports: List<WoRapport>, date: LocalDate?): List<WoRapport> = duJour(rapports, date)

    /**
     * Rapport de l'index dont le n° WO correspond à [ref] (casse et espaces ignorés). `null` si
     * [ref] est vide ou absent de l'index (la fiche garde alors le champ seul, sans ligne PDF).
     */
    fun rapportPourRef(rapports: List<WoRapport>, ref: String?): WoRapport? {
        val cible = ref?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return rapports.firstOrNull { it.wo.equals(cible, ignoreCase = true) }
    }

    /**
     * La référence externe d'une fiche peut-elle être (re)liée automatiquement par sa date/heure ?
     * Oui si le champ est vide, ou si la valeur a été posée par l'app ([auto] vrai). Une référence
     * saisie à la main (ou choisie explicitement) n'est JAMAIS écrasée.
     */
    fun peutEcraserRef(refActuelle: String?, auto: Boolean): Boolean =
        refActuelle.isNullOrBlank() || auto

    /**
     * Nombre de fiches sans référence externe dont la date a au moins deux rapports WO — celles
     * qui demandent un choix explicite (jamais d'auto-liaison ambiguë).
     */
    fun fichesAClotter(
        fiches: Map<String, TicketFiche>,
        rapports: List<WoRapport>,
        dateDe: (String, TicketFiche) -> LocalDate?,
    ): Int = fiches.count { (nom, f) ->
        f.refExterne.isNullOrBlank() && candidats(rapports, dateDe(nom, f)).size >= 2
    }

    /** Rapports dont le SN correspond à [sn] (casse et espaces ignorés), triés par n° WO. */
    fun rapportsPourSn(rapports: List<WoRapport>, sn: String?): List<WoRapport> =
        rapports.filter { WoReport.memeSn(it.sn, sn) }.sortedBy { it.wo }

    /**
     * Rapport à retenir pour un groupe de SN [sn] et de date [dateGroupe] : le plus proche de la
     * date du groupe ; à distance égale, l'intervention la plus récente ; sans date de groupe,
     * la plus récente. Jamais de choix demandé.
     */
    fun choisirPourSn(rapports: List<WoRapport>, sn: String?, dateGroupe: LocalDate?): WoRapport? {
        val cands = rapportsPourSn(rapports, sn)
        if (cands.isEmpty()) return null
        val avecDistance = cands.sortedWith(
            compareBy<WoRapport> { r ->
                val d = r.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                if (d == null || dateGroupe == null) Int.MAX_VALUE
                else kotlin.math.abs(ChronoUnit.DAYS.between(d, dateGroupe).toInt())
            }.thenByDescending { it.date ?: "" }.thenBy { it.wo }
        )
        return avecDistance.first()
    }

    /**
     * Résolution complète groupe → rapport (partie pure, testée JVM) :
     *  - lien persisté présent : vide = retrait explicite (aucun rapport) ; sinon le rapport
     *    désigné s'il existe encore, et un lien MANUEL vers un rapport disparu ne se remplace pas ;
     *  - sans lien exploitable : [choisirPourSn] par SN + date ; à défaut, le rapport WOFR
     *    UNIQUE de la date du groupe (détection auto sur la fiche groupe : SN non lu ou sans
     *    rapport, mais un seul rapport ce jour-là) ; `auto = true` quand c'est lui qui a choisi
     *    (l'appelant persiste alors la liaison).
     */
    fun resoudre(
        rapports: List<WoRapport>,
        lien: WoLinkStore.Link?,
        sn: String?,
        dateGroupe: LocalDate?,
    ): WoLienResolu {
        if (lien != null) {
            if (lien.wo.isBlank()) return WoLienResolu(null, false)
            val direct = rapports.firstOrNull { it.wo.equals(lien.wo, ignoreCase = true) }
            if (direct != null) return WoLienResolu(direct, false)
            if (!lien.auto) return WoLienResolu(null, false)
        }
        val best = choisirPourSn(rapports, sn, dateGroupe)
            ?: duJour(rapports, dateGroupe).singleOrNull()
        return WoLienResolu(best, best != null)
    }

    // ---- persistance (File pur, testable JVM) -------------------------------------------

    internal fun readFile(f: File): List<WoRapport> {
        if (!f.isFile) return emptyList()
        return try {
            val arr = JSONObject(f.readText()).optJSONArray(ROOT) ?: return emptyList()
            val out = ArrayList<WoRapport>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val wo = o.optString("wo", "").takeIf { it.isNotBlank() } ?: continue
                out.add(
                    WoRapport(
                        wo = wo,
                        date = o.optString("date", "").ifBlank { null },
                        heure = o.optString("heure", "").ifBlank { null },
                        pdf = o.optString("pdf", "").ifBlank { null },
                        rapport = o.optString("rapport", "").ifBlank { null },
                        sn = o.optString("sn", "").ifBlank { null },
                        src = o.optString("src", "").ifBlank { null },
                        taille = if (o.has("taille")) o.optLong("taille") else null,
                        mtime = if (o.has("mtime")) o.optLong("mtime") else null,
                    )
                )
            }
            out
        } catch (e: Exception) {
            runCatching {
                f.copyTo(File(f.parentFile, "$FILE_NAME.corrupt-${System.currentTimeMillis()}"), overwrite = false)
            }
            emptyList()
        }
    }

    internal fun writeFile(f: File, rapports: List<WoRapport>) {
        val arr = JSONArray()
        rapports.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("wo", r.wo)
                    r.date?.let { put("date", it) }
                    r.heure?.let { put("heure", it) }
                    r.pdf?.let { put("pdf", it) }
                    r.rapport?.let { put("rapport", it) }
                    r.sn?.let { put("sn", it) }
                    r.src?.let { put("src", it) }
                    r.taille?.let { put("taille", it) }
                    r.mtime?.let { put("mtime", it) }
                }
            )
        }
        val root = JSONObject().put("version", VERSION).put(ROOT, arr)
        f.parentFile?.mkdirs()
        try {
            if (f.isFile) runCatching { f.copyTo(File(f.parentFile, "$FILE_NAME.bak"), overwrite = true) }
            val tmp = File(f.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(f)) {
                runCatching { tmp.copyTo(f, overwrite = true); tmp.delete() }
            }
        } catch (e: Exception) {
            // disque plein / permission : les .bak et .tmp permettent de remonter l'état.
        }
    }
}
