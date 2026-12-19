package com.ric.scantoutv5

import android.content.Context
import java.io.File
import org.json.JSONObject

/**
 * Liaison d'un GROUPE à un numéro de série.
 *
 * Le SN est la clé d'index de la base de Ric : il appartient au groupe, pas à la page. Toutes les
 * captures d'un groupe héritent donc de la liaison, y compris celles dont l'OCR n'a rien lu —
 * c'est le groupe qui porte l'identité de la machine, pas chaque photo.
 *
 * Trois états pour un groupe :
 *  - LIÉ : l'utilisateur a validé un SN, il fait foi pour toutes les captures ;
 *  - DÉTECTÉ : des captures du groupe ont livré le même SN, mais rien n'est validé ; on le montre,
 *    on ne l'applique pas ;
 *  - AUCUN : rien à proposer.
 *
 * Objet pur côté logique (vote + fichier), testable en JVM.
 */
object SnLinkStore {

    const val FILE_NAME = "group_sn.json"

    /** Liaison validée : un groupe, un SN, une date. [auto] = posée par la détection, pas à la main. */
    data class Link(val sn: String, val atMs: Long, val auto: Boolean = false)

    /** Résultat d'un vote sur les pages d'un groupe. */
    data class Detected(val sn: String, val votes: Int, val total: Int)

    fun load(f: File): MutableMap<String, Link> {
        val out = LinkedHashMap<String, Link>()
        if (!f.exists()) return out
        return try {
            val o = JSONObject(f.readText())
            o.keys().forEach { gid ->
                val e = o.getJSONObject(gid)
                val sn = e.optString("sn").trim()
                if (sn.isNotEmpty()) out[gid] = Link(sn, e.optLong("at", 0L), e.optBoolean("auto", false))
            }
            out
        } catch (e: Exception) {
            out
        }
    }

    fun save(f: File, map: Map<String, Link>) {
        val o = JSONObject()
        map.forEach { (gid, l) ->
            o.put(gid, JSONObject().put("sn", l.sn).put("at", l.atMs).put("auto", l.auto))
        }
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(f)) { f.writeText(o.toString()); tmp.delete() }
    }

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    fun snOf(context: Context, groupId: String): String? =
        load(file(context))[groupId]?.sn

    /** Liaison du groupe. [auto] distingue une liaison posée par la détection d'un choix manuel. */
    fun link(context: Context, groupId: String, sn: String, auto: Boolean = false) {
        val m = load(file(context))
        m[groupId] = Link(sn.trim(), System.currentTimeMillis(), auto)
        save(file(context), m)
    }

    fun linkOf(context: Context, groupId: String): Link? = load(file(context))[groupId]

    fun unlink(context: Context, groupId: String) {
        val m = load(file(context))
        m.remove(groupId)
        save(file(context), m)
    }

    /** Groupes liés, pour l'affichage et les exports. */
    fun all(context: Context): Map<String, Link> = load(file(context))

    /**
     * Vote sur les SN lus par OCR dans les pages d'un groupe.
     *
     * Le SN majoritaire n'est proposé que s'il est lu sur au moins [MIN_VOTES] captures ET
     * strictement plus souvent que tout autre : un partage à égalité n'est pas une information,
     * c'est deux erreurs d'OCR différentes.
     */
    fun vote(sns: List<String?>): Detected? {
        val counts = LinkedHashMap<String, Int>()
        var total = 0
        for (s in sns) {
            if (s.isNullOrBlank()) continue
            total++
            counts[s] = (counts[s] ?: 0) + 1
        }
        if (total < MIN_VOTES) return null
        val sorted = counts.entries.sortedByDescending { it.value }
        val best = sorted.first()
        val second = sorted.getOrNull(1)?.value ?: 0
        if (best.value < MIN_VOTES || best.value <= second) return null
        return Detected(best.key, best.value, total)
    }

    /** Nombre minimum de lectures concordantes pour proposer un SN. */
    const val MIN_VOTES = 2
}
