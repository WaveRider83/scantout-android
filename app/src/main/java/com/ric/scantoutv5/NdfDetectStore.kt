package com.ric.scantoutv5

import android.content.Context
import com.ric.scantoutv5.receipt.TicketFiche
import org.json.JSONObject
import java.io.File

/** État d'une détection NDF post-capture, indépendant de `tickets.json`. */
enum class StatutNdf {
    /**
     * **Hérité de NDF 4** : détection en attente de confirmation humaine. Le flux courant n'en
     * écrit plus (la fiche est créée directement dans `tickets.json`, statut « en cours ») ;
     * la valeur reste lisible pour migrer les fichiers existants ([com.ric.scantoutv5.NdfAuto.migrerPropositions]).
     */
    PROPOSITION,

    /** L'utilisateur a refusé/supprimé la fiche : plus aucun badge, aucune recréation automatique. */
    REFUS,
}

/**
 * @param statut état courant.
 * @param score score du classifieur ([com.ric.scantoutv5.receipt.ReceiptClassifier]) au moment de la détection.
 * @param fiche fiche pré-remplie en arrière-plan (null si l'OCR n'a rien donné d'exploitable).
 */
data class EtatNdf(val statut: StatutNdf, val score: Int = 0, val fiche: TicketFiche? = null)

/**
 * Persistance des **détections** NDF dans `filesDir/ndf_detect.json`, clé = nom de fichier de la
 * capture. Fichier séparé de `tickets.json` à dessein : une détection n'est pas une fiche, elle ne
 * doit compter ni dans les totaux ni dans les exports. Seule une confirmation humaine écrit dans
 * [TicketsStore] — c'est la règle « Refus » de la carte.
 *
 * Même contrat que [GroupsStore] / [TicketsStore] :
 * - écriture atomique (`.bak` → `.tmp` → rename, repli copie+suppression) ;
 * - lecture tolérante (entrée illisible ignorée, fichier illisible copié en `.corrupt-<ts>`) ;
 * - toutes les opérations sont `@Synchronized`.
 *
 * Cœur sur [File] pour que les tests JVM exercent la vraie persistance, sans `Context`.
 */
object NdfDetectStore {
    const val FILE_NAME = "ndf_detect.json"
    private const val VERSION = 1
    private const val ROOT = "detections"

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    // ---- API applicative (Context) ------------------------------------------------------

    @Synchronized
    fun load(context: Context): Map<String, EtatNdf> = readFile(file(context))

    @Synchronized
    fun etat(context: Context, captureName: String): EtatNdf? = readFile(file(context))[captureName]

    @Synchronized
    fun put(context: Context, captureName: String, etat: EtatNdf) = put(file(context), captureName, etat)

    @Synchronized
    fun remove(context: Context, captureName: String): Boolean = remove(file(context), captureName)

    /** Hook renommage : la détection suit le fichier (point unique : [GroupsStore.renamePageEverywhere]). */
    @Synchronized
    fun renameKey(context: Context, oldName: String, newName: String): Boolean =
        renameKey(file(context), oldName, newName)

    @Synchronized
    fun clear(context: Context) = clear(file(context))

    internal fun clear(f: File) = writeFile(f, emptyMap())

    // ---- Cœur testable (aucune dépendance à Context) ------------------------------------

    internal fun put(f: File, captureName: String, etat: EtatNdf) {
        if (captureName.isBlank()) return
        val all = readFile(f).toMutableMap()
        all[captureName] = etat
        writeFile(f, all)
    }

    internal fun remove(f: File, captureName: String): Boolean {
        val all = readFile(f)
        if (!all.containsKey(captureName)) return false
        writeFile(f, all - captureName)
        return true
    }

    internal fun renameKey(f: File, oldName: String, newName: String): Boolean {
        if (oldName == newName) return false
        val all = readFile(f)
        val etat = all[oldName] ?: return false
        val next = all.toMutableMap()
        next.remove(oldName)
        next[newName] = etat
        writeFile(f, next)
        return true
    }

    internal fun readFile(f: File): Map<String, EtatNdf> {
        if (!f.isFile) return emptyMap()
        return try {
            val obj = JSONObject(f.readText()).optJSONObject(ROOT) ?: return emptyMap()
            val out = LinkedHashMap<String, EtatNdf>()
            obj.keys().forEach { key ->
                val o = obj.optJSONObject(key) ?: return@forEach
                runCatching { parseEtat(o) }.getOrNull()?.let { out[key] = it }
            }
            out
        } catch (e: Exception) {
            runCatching {
                f.copyTo(File(f.parentFile, "$FILE_NAME.corrupt-${System.currentTimeMillis()}"), overwrite = false)
            }
            emptyMap()
        }
    }

    internal fun writeFile(f: File, etats: Map<String, EtatNdf>) {
        val obj = JSONObject()
        etats.forEach { (k, v) -> obj.put(k, jsonOf(v)) }
        val root = JSONObject().put("version", VERSION).put(ROOT, obj)
        f.parentFile?.mkdirs()
        try {
            if (f.isFile) runCatching { f.copyTo(File(f.parentFile, "$FILE_NAME.bak"), overwrite = true) }
            val tmp = File(f.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(f)) runCatching { tmp.copyTo(f, overwrite = true); tmp.delete() }
        } catch (e: Exception) {
            // disque plein / permission : .bak et .tmp permettent de remonter l'état.
            // Pas de Log ici (code testé en JVM pure : android.util.Log y est « not mocked »).
        }
    }

    internal fun jsonOf(etat: EtatNdf): JSONObject = JSONObject().apply {
        put("statut", etat.statut.name)
        put("score", etat.score)
        etat.fiche?.let { put("fiche", TicketsStore.jsonOf(it)) }
    }

    internal fun parseEtat(o: JSONObject): EtatNdf = EtatNdf(
        statut = runCatching { StatutNdf.valueOf(o.optString("statut")) }.getOrDefault(StatutNdf.PROPOSITION),
        score = o.optInt("score", 0),
        fiche = o.optJSONObject("fiche")?.let { runCatching { TicketsStore.parseFiche(it) }.getOrNull() },
    )
}
