package com.ric.scantoutv5

import android.content.Context
import com.ric.scantoutv5.receipt.TicketFiche
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** Rapport d'intervention (PDF WOFR) déposé dans l'app. */
data class WoRapport(
    val wo: String,
    val date: String? = null, // date d'intervention AAAA-MM-JJ
    val pdf: String? = null, // nom du fichier dans filesDir/wo/
    val rapport: String? = null, // n° de rapport du document
)

/**
 * Bibliothèque des rapports d'intervention WOFR (`filesDir/wo_reports.json` + PDF dans
 * `filesDir/wo/`).
 *
 * On y dépose les PDF (sélecteur multiple ou partage depuis Outlook) ; la fiche NDF fait la
 * liaison seule : la **date d'intervention** du rapport est comparée à la date de la fiche et,
 * s'il n'y a qu'un rapport ce jour-là, son n° de WO remplit « Référence externe ». Aucun
 * rattachement manuel à un groupe.
 *
 * Même contrat d'écriture que [TicketsStore] : bak → tmp → rename, lecture tolérante.
 */
object WoStore {
    const val FILE_NAME = "wo_reports.json"
    private const val VERSION = 1
    private const val ROOT = "rapports"

    fun dossier(context: Context): File = File(context.filesDir, "wo").apply { mkdirs() }
    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    // ---- API applicative (Context) ------------------------------------------------------

    @Synchronized
    fun load(context: Context): List<WoRapport> = readFile(file(context))

    /** Ajoute ou remplace (même n° WO) et renvoie la liste à jour, triée date puis n° WO. */
    @Synchronized
    fun ajouter(context: Context, r: WoRapport): List<WoRapport> {
        val liste = readFile(file(context)).filterNot { it.wo.equals(r.wo, ignoreCase = true) } +
            r.copy(wo = r.wo.uppercase())
        val tri = liste.sortedWith(compareBy({ it.date ?: "" }, { it.wo }))
        writeFile(file(context), tri)
        return tri
    }

    /** Remplace toute la bibliothèque (relecture des PDF avec un nouveau motif). Tri date puis WO. */
    @Synchronized
    fun remplacer(context: Context, rapports: List<WoRapport>): List<WoRapport> {
        val tri = rapports
            .map { it.copy(wo = it.wo.uppercase()) }
            .distinctBy { it.wo }
            .sortedWith(compareBy({ it.date ?: "" }, { it.wo }))
        writeFile(file(context), tri)
        return tri
    }

    /** Retire un rapport et son PDF. Renvoie la liste à jour. */
    @Synchronized
    fun supprimer(context: Context, wo: String): List<WoRapport> {
        val avant = readFile(file(context))
        val r = avant.firstOrNull { it.wo == wo }
        val liste = avant.filterNot { it.wo == wo }
        writeFile(file(context), liste)
        r?.pdf?.let { nom -> runCatching { File(dossier(context), nom).delete() } }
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
            val ref = refUnique(rapports, f.date) ?: return@forEach
            maj[nom] = f.copy(refExterne = ref)
        }
        if (maj.isNotEmpty()) TicketsStore.putAll(context, maj)
        return maj.size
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

    /**
     * Tous les rapports du jour [date] (triés par n° WO), à proposer quand un ticket a plusieurs
     * WO candidats le même jour. Même filtre que [duJour].
     */
    fun candidats(rapports: List<WoRapport>, date: LocalDate?): List<WoRapport> = duJour(rapports, date)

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
                        pdf = o.optString("pdf", "").ifBlank { null },
                        rapport = o.optString("rapport", "").ifBlank { null },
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
                    r.pdf?.let { put("pdf", it) }
                    r.rapport?.let { put("rapport", it) }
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
