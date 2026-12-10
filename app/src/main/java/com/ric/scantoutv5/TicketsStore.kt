package com.ric.scantoutv5

import android.content.Context
import com.ric.scantoutv5.receipt.StatutFiche
import com.ric.scantoutv5.receipt.TicketChamp
import com.ric.scantoutv5.receipt.TicketFiche
import com.ric.scantoutv5.receipt.TicketsTva
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/**
 * Persistance des fiches NDF dans `filesDir/tickets.json`, clé = nom de fichier de la capture.
 *
 * Même contrat que [GroupsStore] :
 * - écriture atomique : copie de l'état courant en `tickets.json.bak`, écriture dans
 *   `tickets.json.tmp`, puis rename (repli copie+suppression si rename échoue) ;
 * - lecture tolérante : une fiche illisible est ignorée, un fichier illisible est conservé en
 *   `tickets.json.corrupt-<ts>` et jamais écrasé silencieusement ;
 * - toutes les opérations sont `@Synchronized`.
 *
 * Hooks câblés (obligations de la carte) :
 * - renommage de capture → [GroupsStore.renamePageEverywhere] (point unique) appelle [renameKey] ;
 * - suppression de capture / cascade de groupe → [CapturesStore.deleteScan] appelle [remove].
 *
 * Le modèle ([TicketFiche]) et les totaux (`totauxTickets`) sont du Kotlin pur dans le package
 * `receipt` ; ce store travaille sur un [File] pour que les tests JVM exercent le vrai code de
 * persistance, sans `Context`.
 */
object TicketsStore {
    const val FILE_NAME = "tickets.json"
    private const val VERSION = 1
    private const val ROOT = "tickets"

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    // ---- API applicative (Context) ------------------------------------------------------

    @Synchronized
    fun load(context: Context): Map<String, TicketFiche> = readFile(file(context))

    @Synchronized
    fun get(context: Context, captureName: String): TicketFiche? = readFile(file(context))[captureName]

    @Synchronized
    fun has(context: Context, captureName: String): Boolean = readFile(file(context)).containsKey(captureName)

    /** Crée ou remplace la fiche d'une capture. */
    @Synchronized
    fun put(context: Context, captureName: String, fiche: TicketFiche) = put(file(context), captureName, fiche)

    @Synchronized
    fun putAll(context: Context, fiches: Map<String, TicketFiche>) = putAll(file(context), fiches)

    /** Supprime la fiche d'une capture. Renvoie true si une fiche existait. */
    @Synchronized
    fun remove(context: Context, captureName: String): Boolean = remove(file(context), captureName)

    /**
     * Passe une fiche de [StatutFiche.EN_COURS] à [StatutFiche.DISPO] (« en cours » → « dispo »).
     *
     * Appelé quand l'utilisateur ferme l'écran fiche : c'est le contrôle humain, il ne conditionne
     * plus la création de la fiche. Renvoie true si une fiche existait (et a été marquée).
     */
    @Synchronized
    fun marquerDispo(context: Context, captureName: String): Boolean =
        marquerDispo(file(context), captureName)

    /**
     * Hook renommage : la clé suit le fichier. Si [newName] porte déjà une fiche, elle est
     * remplacée par celle du fichier renommé (le fichier renommé est le survivant — un nom de
     * capture est unique sur disque). Renvoie true si la clé existait.
     */
    @Synchronized
    fun renameKey(context: Context, oldName: String, newName: String): Boolean =
        renameKey(file(context), oldName, newName)

    /** Vide le store (les captures ne sont pas touchées). */
    @Synchronized
    fun clear(context: Context) = clear(file(context))

    internal fun clear(f: File) = writeFile(f, emptyMap())

    // ---- Cœur testable (aucune dependence à Context) ------------------------------------

    internal fun put(f: File, captureName: String, fiche: TicketFiche) {
        if (captureName.isBlank()) return
        val all = readFile(f).toMutableMap()
        all[captureName] = fiche
        writeFile(f, all)
    }

    internal fun putAll(f: File, fiches: Map<String, TicketFiche>) {
        val all = readFile(f).toMutableMap()
        fiches.forEach { (k, v) -> if (k.isNotBlank()) all[k] = v }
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
        val fiche = all[oldName] ?: return false
        val next = all.toMutableMap()
        next.remove(oldName)
        next[newName] = fiche
        writeFile(f, next)
        return true
    }

    /**
     * Cœur de [marquerDispo] : renvoie false (aucune écriture) si la capture n'a pas de fiche ;
     * ne réécrit pas le fichier si la fiche est déjà [StatutFiche.DISPO].
     */
    internal fun marquerDispo(f: File, captureName: String): Boolean {
        val all = readFile(f)
        val fiche = all[captureName] ?: return false
        if (fiche.statut == StatutFiche.DISPO) return true
        writeFile(f, all + (captureName to fiche.copy(statut = StatutFiche.DISPO)))
        return true
    }

    /** Lit `tickets.json` ; fichier absent = vide ; fichier illisible = vidé + copie .corrupt-*. */
    internal fun readFile(f: File): Map<String, TicketFiche> {
        if (!f.isFile) return emptyMap()
        return try {
            val root = JSONObject(f.readText())
            val obj = root.optJSONObject(ROOT) ?: return emptyMap()
            val out = LinkedHashMap<String, TicketFiche>()
            obj.keys().forEach { key ->
                val o = obj.optJSONObject(key) ?: return@forEach
                runCatching { parseFiche(o) }.getOrNull()?.let { out[key] = it }
            }
            out
        } catch (e: Exception) {
            // on ne remplace jamais un fichier perdu : copie de sauvegarde pour analyse
            runCatching {
                f.copyTo(File(f.parentFile, "$FILE_NAME.corrupt-${System.currentTimeMillis()}"), overwrite = false)
            }
            emptyMap()
        }
    }

    /** Écrit `tickets.json` de façon atomique (bak → tmp → rename). */
    internal fun writeFile(f: File, tickets: Map<String, TicketFiche>) {
        val obj = JSONObject()
        tickets.forEach { (k, v) -> obj.put(k, jsonOf(v)) }
        val root = JSONObject().put("version", VERSION).put(ROOT, obj)
        f.parentFile?.mkdirs()
        try {
            if (f.isFile) runCatching { f.copyTo(File(f.parentFile, "$FILE_NAME.bak"), overwrite = true) }
            val tmp = File(f.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(f)) {
                // renameTo a échoué : copier puis supprimer le .tmp plutôt que perdre l'écriture
                runCatching { tmp.copyTo(f, overwrite = true); tmp.delete() }
            }
        } catch (e: Exception) {
            // disque plein / permission : les .bak et .tmp permettent de remonter l'état.
            // Pas de Log ici : writeFile est du code testé en JVM pure (android.util.Log y est
            // « not mocked »). L'appelant applicatif peut journaliser s'il le souhaite.
        }
    }

    internal fun jsonOf(f: TicketFiche): JSONObject = JSONObject().apply {
        // Le statut n'est écrit que s'il s'écarte du défaut : un `tickets.json` sans « statut » se
        // relit comme DISPO (fiches validées d'avant la détection automatique).
        if (f.statut != StatutFiche.DISPO) put("statut", f.statut.name)
        f.date?.let { put("date", it.toString()) }
        f.heure?.let { put("heure", it.toString()) }
        f.lieu?.takeIf { it.isNotBlank() }?.let { put("lieu", it) }
        f.ville?.takeIf { it.isNotBlank() }?.let { put("ville", it) }
        f.type?.takeIf { it.isNotBlank() }?.let { put("type", it) }
        f.ttc?.takeIf { it.isFinite() }?.let { put("ttc", it) }
        f.carte?.let { put("carte", it) }
        f.refExterne?.takeIf { it.isNotBlank() }?.let { put("refExterne", it) }
        f.noteAnomalie?.takeIf { it.isNotBlank() }?.let { put("noteAnomalie", it) }
        f.link?.let { put("link", it) }
        if (f.tvaParTaux.isNotEmpty()) {
            put("tvaParTaux", JSONArray().apply {
                f.tvaParTaux.forEach { l ->
                    // JSON interdit les nombres non finis : on n'écrit jamais NaN/Infinity.
                    if (!l.taux.isFinite()) return@forEach
                    put(JSONObject().apply {
                        put("taux", l.taux)
                        l.montant?.takeIf { it.isFinite() }?.let { put("montant", it) }
                    })
                }
            })
        }
        if (f.champs.isNotEmpty()) {
            put("champs", JSONArray().apply {
                f.champs.forEach { c ->
                    put(JSONObject().apply {
                        c.nom?.takeIf { it.isNotBlank() }?.let { put("nom", it) }
                        put("valeur", c.valeur)
                    })
                }
            })
        }
    }

    internal fun parseFiche(o: JSONObject): TicketFiche = TicketFiche(
        date = o.optString("date", "").ifBlank { null }?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        heure = o.optString("heure", "").ifBlank { null }?.let { runCatching { LocalTime.parse(it) }.getOrNull() },
        lieu = o.optString("lieu", "").ifBlank { null },
        ville = o.optString("ville", "").ifBlank { null },
        type = o.optString("type", "").ifBlank { null },
        ttc = optFiniteDouble(o, "ttc"),
        carte = if (o.has("carte") && !o.isNull("carte")) o.optBoolean("carte") else null,
        refExterne = o.optString("refExterne", "").ifBlank { null },
        noteAnomalie = o.optString("noteAnomalie", "").ifBlank { null },
        link = o.optString("link", "").ifBlank { null },
        tvaParTaux = o.optJSONArray("tvaParTaux")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val l = arr.optJSONObject(i) ?: return@mapNotNull null
                // un taux non numérique ou absent rend la ligne inutilisable
                val taux = optFiniteDouble(l, "taux") ?: return@mapNotNull null
                TicketsTva(
                    taux = taux,
                    montant = optFiniteDouble(l, "montant"),
                )
            }
        } ?: emptyList(),
        champs = o.optJSONArray("champs")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val c = arr.optJSONObject(i) ?: return@mapNotNull null
                TicketChamp(
                    nom = c.optString("nom", "").ifBlank { null },
                    valeur = c.optString("valeur", ""),
                )
            }
        } ?: emptyList(),
        // Statut absent (fichier d'avant la détection auto) ou inconnu : fiche validée. On ne
        // dégrade jamais une fiche lisible en brouillon à cause d'une valeur qu'on ne comprend pas.
        statut = if (o.optString("statut", "") == StatutFiche.EN_COURS.name) StatutFiche.EN_COURS else StatutFiche.DISPO,
    )

    /**
     * Lit un double optionnel ; toute valeur non finie (JSON corrompu `"oups"`, NaN/∞ injecté)
     * devient `null`. `JSONObject` interdit de réécrire un nombre non fini : sans cette garde,
     * une seule fiche corrompue rendait le store inécrivable (`JSONException` à chaque `put`).
     */
    private fun optFiniteDouble(o: JSONObject, name: String): Double? =
        if (o.has(name) && !o.isNull(name)) o.optDouble(name).takeIf { it.isFinite() } else null
}
