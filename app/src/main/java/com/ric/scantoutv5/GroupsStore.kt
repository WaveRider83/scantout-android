package com.ric.scantoutv5

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Un groupe de captures = un « document » multi-pages. */
data class CaptureGroup(
    val id: String,
    val name: String,
    val createdAt: Long,
    val pages: List<String>, // noms de fichiers dans scans/
    val cover: String? = null, // page utilisée comme vignette ; null = première page
    val parentId: String? = null, // null = racine ; sinon id du groupe parent (arborescence illimitée)
    val notes: String = "" // notes libres (fiche groupe)
)

/**
 * Persistance des groupes dans filesDir/groups.json.
 * N'altère jamais les fichiers captures : uniquement des liens par nom de fichier.
 */
object GroupsStore {
    private const val FILE_NAME = "groups.json"
    const val ACTIVE_KEY = "active_group_id"

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    @Synchronized
    fun load(context: Context): List<CaptureGroup> {
        val f = file(context)
        if (!f.isFile) return emptyList()
        return try {
            val arr = JSONObject(f.readText()).getJSONArray("groups")
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                CaptureGroup(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    pages = o.optJSONArray("pages")?.let { p -> (0 until p.length()).map { p.getString(it) } } ?: emptyList(),
                    cover = o.optString("cover", "").ifBlank { null },
                    parentId = o.optString("parentId", "").ifBlank { null },
                    notes = o.optString("notes", "")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun persist(context: Context, groups: List<CaptureGroup>, activeId: String?) {
        val arr = JSONArray()
        groups.forEach { g ->
            arr.put(JSONObject().apply {
                put("id", g.id); put("name", g.name); put("createdAt", g.createdAt)
                if (g.cover != null) put("cover", g.cover)
                if (g.parentId != null) put("parentId", g.parentId)
                if (g.notes.isNotBlank()) put("notes", g.notes)
                put("pages", JSONArray(g.pages))
            })
        }
        val root = JSONObject().put("groups", arr)
        if (activeId != null) root.put(ACTIVE_KEY, activeId)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(root.toString())
        tmp.renameTo(file(context))
    }

    private fun loadRaw(context: Context): Pair<List<CaptureGroup>, String?> {
        val f = file(context)
        if (!f.isFile) return emptyList<CaptureGroup>() to null
        return try {
            val o = JSONObject(f.readText())
            val groups = load(context)
            groups to if (o.has(ACTIVE_KEY)) o.optString(ACTIVE_KEY, "").ifBlank { null } else null
        } catch (e: Exception) {
            load(context) to null
        }
    }

    fun list(context: Context): List<CaptureGroup> = load(context)

    fun byId(context: Context, id: String?): CaptureGroup? =
        if (id == null) null else load(context).firstOrNull { it.id == id }

    fun activeGroupId(context: Context): String? = loadRaw(context).second

    fun setActiveGroupId(context: Context, id: String?) {
        persist(context, load(context), id)
    }

    @Synchronized
    fun create(context: Context, name: String, parentId: String? = null): CaptureGroup {
        val g = CaptureGroup(UUID.randomUUID().toString(), name.trim().ifBlank { "Groupe" }, System.currentTimeMillis(), emptyList(), parentId = parentId)
        val (groups, active) = loadRaw(context)
        persist(context, groups + g, active)
        return g
    }

    @Synchronized
    fun setNotes(context: Context, id: String, notes: String) {
        val (groups, active) = loadRaw(context)
        persist(context, groups.map { if (it.id == id) it.copy(notes = notes.trim()) else it }, active)
    }

    @Synchronized
    fun rename(context: Context, id: String, name: String) {
        val (groups, active) = loadRaw(context)
        persist(context, groups.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }) else it }, active)
    }

    @Synchronized
    fun addPage(context: Context, groupId: String, fileName: String) {
        val (groups, active) = loadRaw(context)
        val updated = groups.map { g ->
            if (g.id == groupId && fileName !in g.pages) g.copy(pages = g.pages + fileName) else g
        }
        // une page n'appartient qu'à un seul groupe : retirer des autres
        val cleaned = updated.map { g -> if (g.id != groupId) g.copy(pages = g.pages.filter { it != fileName }) else g }
        persist(context, cleaned, active)
    }

    @Synchronized
    fun addPages(context: Context, groupId: String, fileNames: List<String>) {
        fileNames.forEach { addPage(context, groupId, it) }
    }

    /** Déplace un groupe sous un parent (null = racine). Refuse les cycles. Renvoie true si appliqué. */
    @Synchronized
    fun setParent(context: Context, id: String, parentId: String?): Boolean {
        if (id == parentId) return false
        val (groups, active) = loadRaw(context)
        if (groups.none { it.id == id }) return false
        if (parentId != null) {
            var cur: String? = parentId
            val seen = HashSet<String>()
            while (cur != null) {
                if (cur == id) return false // cycle : parent serait dans la descendance de id
                if (!seen.add(cur)) break
                cur = groups.firstOrNull { it.id == cur }?.parentId
            }
            if (groups.none { it.id == parentId }) return false
        }
        persist(context, groups.map { g -> if (g.id == id) g.copy(parentId = parentId) else g }, active)
        return true
    }

    /**
     * « Dégrouper » : les pages remontent dans le groupe parent (ou deviennent libres à la racine),
     * les sous-groupes sont promus au niveau du groupe supprimé.
     */
    @Synchronized
    fun ungroup(context: Context, groupId: String) {
        val (groups, active) = loadRaw(context)
        val target = groups.find { it.id == groupId } ?: return
        val parentId = target.parentId
        var next = groups.map { g ->
            when {
                g.id == parentId -> g.copy(pages = (g.pages + target.pages).distinct())
                g.parentId == groupId -> g.copy(parentId = parentId)
                else -> g
            }
        }
        next = next.filter { it.id != groupId }
        persist(context, next, if (active == groupId) null else active)
    }

    /** Définit la page de couverture ; null = première page. */
    @Synchronized
    fun setCover(context: Context, id: String, page: String?) {
        val (groups, active) = loadRaw(context)
        persist(context, groups.map { g ->
            if (g.id != id) g
            else if (page == null || page in g.pages) g.copy(cover = page) else g
        }, active)
    }

    /** Page de couverture effective : choix utilisateur s'il est encore valide, sinon la page la plus ancienne (date EXIF si dispo). dir = dossier scans pour lire les dates. */
    fun effectiveCover(g: CaptureGroup, dir: java.io.File? = null): String? {
        g.cover?.takeIf { it in g.pages }?.let { return it }
        if (dir != null && g.pages.size > 1) {
            g.pages.minByOrNull { p ->
                runCatching { CapturesStore.photoTime(java.io.File(dir, p)) }.getOrDefault(Long.MAX_VALUE)
            }?.let { return it }
        }
        return g.pages.firstOrNull()
    }

    @Synchronized
    fun removePage(context: Context, groupId: String, fileName: String) {
        val (groups, active) = loadRaw(context)
        persist(context, groups.map { g ->
            if (g.id == groupId) g.copy(pages = g.pages - fileName, cover = g.cover?.takeIf { it != fileName }) else g
        }, active)
    }

    @Synchronized
    fun removePageEverywhere(context: Context, fileName: String) {
        val (groups, active) = loadRaw(context)
        persist(context, groups.map { g -> g.copy(pages = g.pages.filter { it != fileName }, cover = g.cover?.takeIf { it != fileName }) }, active)
    }

    /** Réinsère fileName à l'index cible (parmi les pages du groupe). */
    @Synchronized
    fun movePageTo(context: Context, groupId: String, fileName: String, targetIndex: Int) {
        val (groups, active) = loadRaw(context)
        persist(context, groups.map { g ->
            if (g.id != groupId) return@map g
            val idx = g.pages.indexOf(fileName)
            if (idx < 0) return@map g
            val list = g.pages.toMutableList()
            list.removeAt(idx)
            list.add(targetIndex.coerceIn(0, list.size), fileName)
            g.copy(pages = list)
        }, active)
    }

    @Synchronized
    fun movePage(context: Context, groupId: String, fileName: String, delta: Int) {
        val (groups, active) = loadRaw(context)
        persist(context, groups.map { g ->
            if (g.id != groupId) return@map g
            val pages = g.pages.toMutableList()
            val i = pages.indexOf(fileName)
            val j = i + delta
            if (i < 0 || j < 0 || j >= pages.size) g else {
                val tmp = pages[i]; pages[i] = pages[j]; pages[j] = tmp
                g.copy(pages = pages)
            }
        }, active)
    }

    /** Supprime le groupe ; si deletePages, supprime aussi les fichiers captures. */
    @Synchronized
    fun delete(context: Context, groupId: String, deletePages: Boolean) {
        val (groups, active) = loadRaw(context)
        val target = groups.find { it.id == groupId } ?: return
        if (deletePages) {
            val dir = CapturesStore.scansDir(context)
            target.pages.forEach { name -> File(dir, name).delete() }
        }
        // les sous-groupes remontent au niveau du groupe supprimé (jamais perdus, jamais supprimés en cascade)
        val promoted = groups.map { g -> if (g.parentId == groupId) g.copy(parentId = target.parentId) else g }
            .filter { it.id != groupId }
        persist(context, promoted, if (active == groupId) null else active)
    }

    /** Supprime tous les groupes (sans toucher aux fichiers). */
    @Synchronized
    fun deleteAll(context: Context) {
        persist(context, emptyList(), null)
    }

    /** Propage un renommage de fichier dans tous les groupes. */
    @Synchronized
    fun renamePageEverywhere(context: Context, oldName: String, newName: String) {
        val (groups, active) = loadRaw(context)
        persist(context, groups.map { g -> g.copy(pages = g.pages.map { if (it == oldName) newName else it }) }, active)
    }

    /** Noms de fichiers appartenant à au moins un groupe. */
    fun groupedFileNames(context: Context): Set<String> =
        load(context).flatMap { it.pages }.toSet()

    /** Groupes auxquels appartient un fichier. */
    fun groupsOf(context: Context, fileName: String): List<CaptureGroup> =
        load(context).filter { fileName in it.pages }
}
