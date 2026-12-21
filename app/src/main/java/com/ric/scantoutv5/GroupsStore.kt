package com.ric.scantoutv5

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Brouillon de WO en cours d'édition, rattaché à un groupe. */
data class DocDraft(
    val id: String,
    val name: String, // <groupe>_<template>_<NN>
    val templateId: String,
    val templateName: String,
    val createdAt: Long,
    val updatedAt: Long,
    val fields: Map<String, String>, // état du formulaire (dont tokenOverrides en JSON string)
    val vatReview: Boolean = true // TVA à revoir tant que non validée explicitement
)

/** Un groupe de captures = un « document » multi-pages. */
data class CaptureGroup(
    val id: String,
    val name: String,
    val createdAt: Long,
    val pages: List<String>, // noms de fichiers dans scans/
    val cover: String? = null, // page utilisée comme vignette ; null = première page
    val parentId: String? = null, // null = racine ; sinon id du groupe parent (arborescence illimitée)
    val notes: String = "", // notes libres (fiche groupe)
    val textPage: String? = null, // page dont le texte OCR sert de texte de référence du groupe
    val drafts: List<DocDraft> = emptyList(), // brouillons de WO rattachés au groupe
    val ndf: Boolean = false // groupe déclaré « notes de frais » ; hérité par les descendants (parentId)
)

/**
 * Persistance des groupes dans filesDir/groups.json.
 * N'altère jamais les fichiers captures : uniquement des liens par nom de fichier.
 */
object GroupsStore {
    private const val FILE_NAME = "groups.json"
    const val ACTIVE_KEY = "active_group_id"

    @Synchronized
    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    @Synchronized
    fun load(context: Context): List<CaptureGroup> {
        val f = file(context)
        if (!f.isFile) return emptyList()
        return try {
            parseGroups(f.readText())
        } catch (e: Exception) {
            // ne jamais écraser silencieusement un fichier illisible : on le conserve pour analyse/récupération
            runCatching {
                f.copyTo(File(f.parentFile, "groups.json.corrupt-${System.currentTimeMillis()}"), overwrite = false)
            }
            android.util.Log.e("GroupsStore", "groups.json illisible, sauvegardé en .corrupt-*", e)
            emptyList()
        }
    }

    /** Lecture pure d'un groups.json (sans Context) — verrouillée par les tests JVM. */
    internal fun parseGroups(raw: String): List<CaptureGroup> {
        val arr = JSONObject(raw).getJSONArray("groups")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            CaptureGroup(
                id = o.getString("id"),
                name = o.getString("name"),
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                pages = o.optJSONArray("pages")?.let { p -> (0 until p.length()).map { p.getString(it) } } ?: emptyList(),
                cover = o.optString("cover", "").ifBlank { null },
                parentId = o.optString("parentId", "").ifBlank { null }?.takeUnless { it == "null" },
                notes = o.optString("notes", ""),
                textPage = o.optString("textPage", "").ifBlank { null },
                drafts = parseDrafts(o.optJSONArray("drafts")),
                ndf = o.optBoolean("ndf", false),
            )
        }
    }

    /** Sérialisation pure des groupes ; la clé `ndf` n'est écrite que si vrai. */
    internal fun serializeGroups(groups: List<CaptureGroup>): JSONArray {
        val arr = JSONArray()
        groups.forEach { g ->
            arr.put(JSONObject().apply {
                put("id", g.id); put("name", g.name); put("createdAt", g.createdAt)
                if (g.cover != null) put("cover", g.cover)
                if (g.parentId != null) put("parentId", g.parentId)
                if (g.notes.isNotBlank()) put("notes", g.notes)
                if (g.textPage != null) put("textPage", g.textPage)
                if (g.ndf) put("ndf", true)
                if (g.drafts.isNotEmpty()) {
                    put("drafts", JSONArray().apply {
                        g.drafts.forEach { d ->
                            put(JSONObject().apply {
                                put("id", d.id); put("name", d.name)
                                put("templateId", d.templateId); put("templateName", d.templateName)
                                put("createdAt", d.createdAt); put("updatedAt", d.updatedAt)
                                put("vatReview", d.vatReview)
                                put("fields", JSONObject(d.fields))
                            })
                        }
                    })
                }
                put("pages", JSONArray(g.pages))
            })
        }
        return arr
    }

    @Synchronized
    private fun persist(context: Context, groups: List<CaptureGroup>, activeId: String? = null, clearActive: Boolean = false) {
        val arr = serializeGroups(groups)
        val root = JSONObject().put("groups", arr)
        // ACTIVE_KEY : seule l'activation explicite (setActiveGroupId / suppressions) peut la modifier.
        // Sinon on conserve la valeur SUR DISQUE au moment de l'écriture — jamais la valeur relue
        // en mémoire, qui peut être périmée (race : addPage en vol écrase l'activation récente).
        if (!clearActive) {
            val keep = activeId ?: run {
                val f = File(context.filesDir, FILE_NAME)
                if (f.isFile) runCatching { JSONObject(f.readText()).optString(ACTIVE_KEY, "").ifBlank { null } }.getOrNull() else null
            }
            if (keep != null) root.put(ACTIVE_KEY, keep)
        }
        val target = File(context.filesDir, FILE_NAME)
        // backup avant écrasement : le .bak permet de remonter un état précédent en cas de souci
        if (target.isFile) runCatching { target.copyTo(File(context.filesDir, "$FILE_NAME.bak"), overwrite = true) }
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(root.toString())
        if (!tmp.renameTo(target)) {
            // renameTo a échoué : copier puis supprimer le .tmp plutôt que perdre l'écriture
            runCatching { tmp.copyTo(target, overwrite = true); tmp.delete() }
                .onFailure { android.util.Log.e("GroupsStore", "persist: impossible d'écrire groups.json", it) }
        }
    }

    @Synchronized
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

    @Synchronized
    fun list(context: Context): List<CaptureGroup> = load(context)

    /** Descendants d'un groupe : liste de (chemin "A › B", groupe), ordre stable (DFS). */
    @Synchronized
    fun subtree(context: Context, id: String): List<Pair<String, CaptureGroup>> {
        val all = load(context)
        val byParent = all.groupBy { it.parentId }
        val out = mutableListOf<Pair<String, CaptureGroup>>()
        fun walk(parentId: String, prefix: String) {
            byParent[parentId].orEmpty().forEach { child ->
                val path = if (prefix.isEmpty()) child.name else "$prefix › ${child.name}"
                out.add(path to child)
                walk(child.id, path)
            }
        }
        walk(id, "")
        return out
    }

    @Synchronized
    fun byId(context: Context, id: String?): CaptureGroup? =
        if (id == null) null else load(context).firstOrNull { it.id == id }

    @Synchronized
    fun activeGroupId(context: Context): String? = loadRaw(context).second

    @Synchronized
    fun setActiveGroupId(context: Context, id: String?) {
        val name = id?.let { x -> load(context).firstOrNull { it.id == x }?.name }
        android.util.Log.d("ScantoutGroup", "setActiveGroupId -> $id ($name)")
        persist(context, load(context), activeId = id, clearActive = id == null)
    }

    @Synchronized
    fun create(context: Context, name: String, parentId: String? = null): CaptureGroup {
        val g = CaptureGroup(UUID.randomUUID().toString(), name.trim().ifBlank { "Groupe" }, System.currentTimeMillis(), emptyList(), parentId = parentId)
        val (groups, active) = loadRaw(context)
        persist(context, groups + g)
        SuggestIndex.setGroup(context, g)
        return g
    }

    @Synchronized
    fun setNotes(context: Context, id: String, notes: String) {
        val (groups, active) = loadRaw(context)
        val updated = groups.map { if (it.id == id) it.copy(notes = notes.trim()) else it }
        persist(context, updated)
        updated.firstOrNull { it.id == id }?.let { SuggestIndex.setGroup(context, it) }
    }

    @Synchronized
    fun rename(context: Context, id: String, name: String) {
        val (groups, active) = loadRaw(context)
        val updated = groups.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }) else it }
        persist(context, updated)
        updated.firstOrNull { it.id == id }?.let { SuggestIndex.setGroup(context, it) }
    }

    /**
     * Déclare (ou retire) le groupe comme « groupe de notes de frais ». N'écrit que la coche :
     * plus de rattrapage silencieux ici — l'actualisation intelligente est **proposée** par le
     * dialogue de l'écran du groupe (décision Ric 21/12/2026).
     */
    @Synchronized
    fun setNdf(context: Context, id: String, ndf: Boolean) {
        val (groups, _) = loadRaw(context)
        persist(context, groups.map { if (it.id == id) it.copy(ndf = ndf) else it })
    }

    /**
     * Vrai si [id] est un groupe NDF : soit déclaré lui-même, soit descendant d'un groupe
     * déclaré (remontée de `parentId`). Fonction pure, testable en JVM.
     */
    fun estNdf(groups: List<CaptureGroup>, id: String?): Boolean {
        if (id == null) return false
        val byId = groups.associateBy { it.id }
        val seen = HashSet<String>()
        var cur = byId[id]
        while (cur != null && seen.add(cur.id)) {
            if (cur.ndf) return true
            cur = cur.parentId?.let { byId[it] }
        }
        return false
    }

    @Synchronized
    fun estNdf(context: Context, id: String?): Boolean = estNdf(load(context), id)

    /** Vrai si la capture appartient à un groupe NDF (direct ou hérité). */
    @Synchronized
    fun captureEstNdf(context: Context, fileName: String): Boolean {
        val groups = load(context)
        return groups.filter { fileName in it.pages }.any { estNdf(groups, it.id) }
    }

    @Synchronized
    fun addPage(context: Context, groupId: String, fileName: String) {
        val (groups, active) = loadRaw(context)
        addPageCore(
            groups = groups,
            groupId = groupId,
            fileName = fileName,
            persist = { cleaned ->
                android.util.Log.d("ScantoutGroup", "addPage $fileName -> $groupId (${cleaned.firstOrNull { it.id == groupId }?.pages?.size ?: -1} pages)")
                persist(context, cleaned)
            },
            declencherNdf = { gid, name -> NdfAuto.surAjoutDansGroupe(context, gid, name) },
        )
    }

    /**
     * Cœur pur de [addPage], testable en JVM (aucun Context) : une page n'appartient qu'à un
     * seul groupe (retirée des autres), puis **après** la persistance, le déclencheur NDF est
     * appelé si le groupe est NDF (déclaré ou hérité). Toute capture ajoutée à un groupe NDF
     * (photo, import, dépôt, déplacement, « Nouvelle capture ») passe par ici : c'est le point
     * unique de l'analyse + nom auto NDF.
     */
    internal fun addPageCore(
        groups: List<CaptureGroup>,
        groupId: String,
        fileName: String,
        persist: (List<CaptureGroup>) -> Unit,
        declencherNdf: (groupId: String, fileName: String) -> Unit,
    ) {
        val updated = groups.map { g ->
            if (g.id == groupId && fileName !in g.pages) g.copy(pages = g.pages + fileName) else g
        }
        // une page n'appartient qu'à un seul groupe : retirer des autres
        val cleaned = updated.map { g -> if (g.id != groupId) g.copy(pages = g.pages.filter { it != fileName }) else g }
        persist(cleaned)
        if (estNdf(cleaned, groupId)) declencherNdf(groupId, fileName)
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
        persist(context, groups.map { g -> if (g.id == id) g.copy(parentId = parentId) else g })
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
        persist(context, next, clearActive = active == groupId)
        SuggestIndex.removeGroup(context, groupId)
    }

    /** Définit la page de couverture ; null = première page. */
    @Synchronized
    fun setCover(context: Context, id: String, page: String?) {
        val (groups, active) = loadRaw(context)
        persist(context, groups.map { g ->
            if (g.id != id) g
            else g.copy(cover = page)
        })
    }

    /** Définit la page dont le texte OCR sert de référence au groupe ; null = aucune. */
    @Synchronized
    fun setTextPage(context: Context, id: String, page: String?) {
        val (groups, active) = loadRaw(context)
        persist(context, groups.map { g ->
            if (g.id != id) g
            else if (page == null || page in g.pages) g.copy(textPage = page) else g
        })
    }

    /** Page de couverture effective : choix utilisateur s'il est encore valide, sinon la page la plus ancienne (date EXIF si dispo). dir = dossier scans pour lire les dates. */
    @Synchronized
    fun effectiveCover(g: CaptureGroup, dir: java.io.File? = null): String? {
        g.cover?.let { c ->
            if (dir == null) return c
            if (java.io.File(dir, c).exists()) return c
            // couverture supprimée du disque → retomber sur le défaut
        }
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
            if (g.id == groupId) g.copy(pages = g.pages - fileName, cover = g.cover?.takeIf { it != fileName }, textPage = g.textPage?.takeIf { it != fileName }) else g
        })
    }

    @Synchronized
    fun removePageEverywhere(context: Context, fileName: String) {
        val (groups, active) = loadRaw(context)
        persist(context, groups.map { g -> g.copy(pages = g.pages.filter { it != fileName }, cover = g.cover?.takeIf { it != fileName }, textPage = g.textPage?.takeIf { it != fileName }) })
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
        })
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
        })
    }

    /** Supprime le groupe ET ses sous-groupes (cascade) ; si deletePages, supprime aussi les fichiers captures. */
    @Synchronized
    fun delete(context: Context, groupId: String, deletePages: Boolean) {
        val (groups, active) = loadRaw(context)
        val target = groups.find { it.id == groupId } ?: return
        // descendants (cascade)
        val doomed = HashSet<String>()
        fun collect(id: String) {
            if (!doomed.add(id)) return
            groups.filter { it.parentId == id }.forEach { collect(it.id) }
        }
        collect(groupId)
        if (deletePages) {
            val dir = CapturesStore.scansDir(context)
            groups.filter { it.id in doomed }.flatMap { it.pages }.distinct().forEach { name ->
                CapturesStore.deleteScan(context, File(dir, name)); SuggestIndex.removeCapture(context, name)
            }
        }
        val remaining = groups.filter { it.id !in doomed }
        persist(context, remaining, clearActive = active != null && active in doomed)
        doomed.forEach { SuggestIndex.removeGroup(context, it) }
    }

    /** Supprime tous les groupes (sans toucher aux fichiers). */
    @Synchronized
    fun deleteAll(context: Context) {
        load(context).forEach { SuggestIndex.removeGroup(context, it.id) }
        persist(context, emptyList(), clearActive = true)
    }

    /** Propage un renommage de fichier dans tous les groupes. */
    @Synchronized
    fun renamePageEverywhere(context: Context, oldName: String, newName: String) {
        val (groups, active) = loadRaw(context)
        persist(context, groups.map { g ->
            g.copy(
                pages = g.pages.map { if (it == oldName) newName else it },
                cover = g.cover?.let { if (it == oldName) newName else it },
                textPage = g.textPage?.let { if (it == oldName) newName else it }
            )
        })
        // Hook NDF : la fiche tickets.json est cléée par nom de fichier — elle doit suivre.
        // C'est ICI le point unique de propagation des renommages (AutoRename, CaptureDetail).
        TicketsStore.renameKey(context, oldName, newName)
        // Une détection en attente (ou refusée) suit le fichier de la même façon.
        NdfDetectStore.renameKey(context, oldName, newName)
        CaptureTypeStore.renameKey(context, oldName, newName)
    }

    /** Noms de fichiers appartenant à au moins un groupe. */
    @Synchronized
    fun groupedFileNames(context: Context): Set<String> =
        load(context).flatMap { it.pages }.toSet()

    /** Groupes auxquels appartient un fichier. */
    @Synchronized
    fun groupsOf(context: Context, fileName: String): List<CaptureGroup> =
        load(context).filter { fileName in it.pages }

    @Synchronized
    private fun parseDrafts(arr: JSONArray?): List<DocDraft> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            try {
                val o = arr.getJSONObject(i)
                val fields = o.optJSONObject("fields")?.let { f ->
                    f.keys().asSequence().associateWith { k -> f.optString(k, "") }
                } ?: emptyMap()
                DocDraft(
                    id = o.getString("id"),
                    name = o.optString("name", "brouillon"),
                    templateId = o.optString("templateId", ""),
                    templateName = o.optString("templateName", ""),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                    fields = fields,
                    vatReview = o.optBoolean("vatReview", true),
                )
            } catch (e: Exception) { null }
        }
    }

    @Synchronized
    private fun sanitizeNamePart(x: String): String = x.replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').ifBlank { "doc" }

    /** Nom de brouillon : <groupe>_<template>_<NN>. */
    @Synchronized
    fun draftNameFor(groupName: String, templateName: String, index: Int): String =
        "%s_%02d".format(sanitizeNamePart(groupName) + "_" + sanitizeNamePart(templateName), index.coerceAtLeast(1))

    /** Nom proposé pour un nouveau brouillon : index = 1 + nb de brouillons existants pour ce modèle. */
    @Synchronized
    fun nextDraftName(context: Context, groupId: String, groupName: String, templateId: String, templateName: String): String {
        val g = byId(context, groupId)
        val idx = (g?.drafts?.count { it.templateId == templateId } ?: 0) + 1
        return draftNameFor(groupName, templateName, idx)
    }

    @Synchronized
    fun saveDraft(context: Context, groupId: String, draft: DocDraft): Boolean {
        val (groups, active) = loadRaw(context)
        var found = false
        val updated = groups.map { g ->
            if (g.id != groupId) return@map g
            found = true
            val others = g.drafts.filterNot { it.id == draft.id }
            g.copy(drafts = others + draft.copy(updatedAt = System.currentTimeMillis()))
        }
        if (!found) return false
        persist(context, updated)
        return true
    }

    @Synchronized
    fun deleteDraft(context: Context, groupId: String, draftId: String) {
        val (groups, active) = loadRaw(context)
        val updated = groups.map { g -> if (g.id == groupId) g.copy(drafts = g.drafts.filterNot { it.id == draftId }) else g }
        persist(context, updated)
    }

    @Synchronized
    fun draftsOf(context: Context, groupId: String?): List<DocDraft> =
        if (groupId == null) emptyList() else byId(context, groupId)?.drafts.orEmpty()

    @Synchronized
    fun draft(context: Context, groupId: String?, draftId: String?): DocDraft? =
        if (groupId == null || draftId == null) null else byId(context, groupId)?.drafts?.firstOrNull { it.id == draftId }
}
