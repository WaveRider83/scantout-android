package com.ric.scantoutv5

import android.content.Context
import java.io.File
import org.json.JSONObject

/** Table des valeurs libres : id de groupe → (source du champ → valeur saisie). */
typealias FreeBook = LinkedHashMap<String, LinkedHashMap<String, String>>

/**
 * Valeurs saisies à la main pour les champs LIBRES d'un modèle de fiche.
 *
 * Un champ libre ne vient d'aucune table : c'est un intitulé inventé par l'utilisateur (« N° de
 * commande », « Étage », « Intervention ») dont la valeur se tape sur la fiche du groupe. Elle est
 * donc stockée PAR GROUPE — deux machines n'ont pas la même valeur pour le même intitulé.
 */
object FicheFreeValues {

    const val FILE_NAME = "fiche_free_values.json"

    fun load(f: File): FreeBook {
        val out = FreeBook()
        if (!f.exists()) return out
        runCatching {
            val o = JSONObject(f.readText())
            o.keys().forEach { gid ->
                val per = LinkedHashMap<String, String>()
                val g = o.optJSONObject(gid) ?: return@forEach
                g.keys().forEach { k -> per[k] = g.optString(k) }
                out[gid] = per
            }
        }
        return out
    }

    fun save(f: File, book: FreeBook) {
        val o = JSONObject()
        book.forEach { (gid, per) ->
            val g = JSONObject()
            per.forEach { (k, v) -> g.put(k, v) }
            o.put(gid, g)
        }
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(f)) { f.writeText(o.toString()); tmp.delete() }
    }

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    fun of(context: Context, groupId: String?): Map<String, String> {
        if (groupId == null) return emptyMap()
        return load(file(context))[groupId] ?: emptyMap()
    }

    /** Enregistre (ou efface, si [value] est vide) la valeur d'un champ libre pour un groupe. */
    fun set(context: Context, groupId: String, source: String, value: String) {
        val book = load(file(context))
        val per = book.getOrPut(groupId) { LinkedHashMap() }
        if (value.isBlank()) per.remove(source) else per[source] = value
        if (per.isEmpty()) book.remove(groupId)
        save(file(context), book)
    }
}
