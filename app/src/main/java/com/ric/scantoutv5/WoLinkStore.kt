package com.ric.scantoutv5

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Liaison persistée d'un GROUPE à un rapport d'intervention WOFR (`files/group_wo.json`).
 *
 * Pourquoi un fichier à part : le rattachement groupe ↔ rapport se fait par le SN du groupe
 * ([SnLinkStore.snOf] / vote OCR) et le rapport le plus proche de la date du groupe. Sans trace
 * persistée, chaque partage re-résoudrait — et un nouveau rapport arrivé entre-temps changerait
 * ce qui part. La liaison fige donc le choix (auto ou manuel) pour que le partage soit
 * déterministe.
 *
 * Trois états :
 *  - aucune entrée : pas encore résolu → l'app résout par SN et pose une liaison `auto` ;
 *  - liaison `wo` non vide : rapport retenu (auto ou choisi à la main) ;
 *  - liaison `wo` VIDE : l'utilisateur a retiré le rapport → plus aucun n'est rattaché
 *    (l'auto-résolution ne le remet pas).
 *
 * Même contrat d'écriture que les autres stores : tmp → rename, lecture tolérante.
 */
object WoLinkStore {

    const val FILE_NAME = "group_wo.json"

    /** [wo] vide = « aucun rapport » (retrait explicite). [auto] = posé par la résolution SN. */
    data class Link(val wo: String, val auto: Boolean = false)

    fun load(f: File): MutableMap<String, Link> {
        val out = LinkedHashMap<String, Link>()
        if (!f.isFile) return out
        return try {
            val o = JSONObject(f.readText())
            o.keys().forEach { gid ->
                val e = o.optJSONObject(gid) ?: return@forEach
                // Une entrée présente avec `wo` vide est un retrait explicite : on la conserve.
                if (e.has("wo")) out[gid] = Link(e.optString("wo", "").trim(), e.optBoolean("auto", false))
            }
            out
        } catch (e: Exception) {
            out
        }
    }

    fun save(f: File, map: Map<String, Link>) {
        val o = JSONObject()
        map.forEach { (gid, l) -> o.put(gid, JSONObject().put("wo", l.wo).put("auto", l.auto)) }
        f.parentFile?.mkdirs()
        try {
            if (f.isFile) runCatching { f.copyTo(File(f.parentFile, "$FILE_NAME.bak"), overwrite = true) }
            val tmp = File(f.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(f)) {
                runCatching { tmp.copyTo(f, overwrite = true); tmp.delete() }
            }
        } catch (e: Exception) {
            // disque plein / permission : l'ancien fichier reste lisible.
        }
    }

    fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    fun linkOf(context: Context, groupId: String): Link? = load(file(context))[groupId]

    /** Retient [wo] pour ce groupe ([auto] = résolution par SN, false = choix manuel). */
    fun link(context: Context, groupId: String, wo: String, auto: Boolean = false) {
        val m = load(file(context))
        m[groupId] = Link(wo.trim().uppercase(), auto)
        save(file(context), m)
    }

    /** Retrait explicite : le groupe n'aura plus de rapport rattaché (même si un SN correspond). */
    fun retirer(context: Context, groupId: String) {
        val m = load(file(context))
        m[groupId] = Link("", auto = false)
        save(file(context), m)
    }

    /** Oublie toute trace (le groupe redevient résolvable par SN). */
    fun oublier(context: Context, groupId: String) {
        val m = load(file(context))
        m.remove(groupId)
        save(file(context), m)
    }

    /** Partie pure testable JVM : applique l'opération [lien] sur la carte et renvoie la nouvelle. */
    fun avec(map: Map<String, Link>, groupId: String, lien: Link?): Map<String, Link> {
        val m = LinkedHashMap(map)
        if (lien == null) m.remove(groupId) else m[groupId] = lien
        return m
    }
}
