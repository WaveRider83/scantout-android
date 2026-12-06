package com.ric.scantoutv5

import android.content.Context
import java.io.File

/**
 * Suggestions de nommage hiérarchisées :
 *  1. OCR de la capture ancre SEULE en premier (renommage d'une capture), puis pages
 *     adjacentes du groupe ; sans ancre : OCR des fichiers fournis (ex. partage d'une sélection) ;
 *  2. suggestions directes de l'élément choisi (nom + notes du/des groupes, OCR de ses pages) ;
 *  3. suggestions des sous-groupes (noms, notes, OCR de leurs pages) ;
 *  4. index global (SuggestIndex) en dernier recours.
 * Déduplication insensible à la casse, premier rang gagnant.
 */
object Suggestions {

    private val snToken = Regex("[A-Za-z0-9][A-Za-z0-9._/-]{2,18}[A-Za-z0-9]")

    private fun tokensOf(context: Context, pageNames: List<String>): List<String> {
        val freq = LinkedHashMap<String, Int>()
        for (name in pageNames) {
            val text = OcrSelectionStore.loadText(context, name)?.takeIf { it.isNotBlank() } ?: continue
            for (m in snToken.findAll(text)) {
                val t = m.value.trim('-', '_', '.', '/')
                if (t.length in 5..20 && t.any { it.isLetter() } && t.any { it.isDigit() }) {
                    freq[t] = (freq[t] ?: 0) + 1
                }
            }
        }
        return freq.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.length })
            .map { it.key }
    }

    private fun groupDirectTokens(g: CaptureGroup): List<String> =
        listOf(g.name.trim()) + g.notes.lines().map { it.trim() }.filter { it.isNotBlank() }.map { it.take(60) }

    /** Pages du groupe par distance croissante depuis [anchorName] (ancre d'abord). */
    private fun nearestPages(group: CaptureGroup, anchorName: String): List<String> {
        val pages = group.pages
        val idx = pages.indexOf(anchorName)
        if (idx < 0) return pages
        val out = mutableListOf(anchorName)
        var d = 1
        while (out.size < pages.size) {
            var added = false
            if (idx - d >= 0) { out += pages[idx - d]; added = true }
            if (idx + d < pages.size) { out += pages[idx + d]; added = true }
            if (!added) break
            d++
        }
        return out
    }

    fun ranked(
        context: Context,
        anchor: File? = null,
        files: List<File> = emptyList(),
        groupIds: List<String> = emptyList(),
    ): List<String> {
        val out = LinkedHashSet<String>()
        fun addAll(list: List<String>) { list.forEach { t -> val k = t.trim(); if (k.isNotEmpty()) out.add(k) } }

        val groups = GroupsStore.list(context)
        val byId = groups.associateBy { it.id }
        val selected = groupIds.mapNotNull { byId[it] }

        // 1a. OCR de la capture en cours, seul (prioritaire)
        if (anchor != null) {
            addAll(tokensOf(context, listOf(anchor.name)))
            // 1b. Pages voisines du même groupe (moins prioritaires)
            val groupOfAnchor = selected.firstOrNull { anchor.name in it.pages }
                ?: GroupsStore.groupsOf(context, anchor.name).firstOrNull()
            val near = groupOfAnchor?.let { nearestPages(it, anchor.name).drop(1).take(6) } ?: emptyList()
            addAll(tokensOf(context, near))
        } else {
            addAll(tokensOf(context, files.map { it.name }))
        }

        // 2. Direct : éléments choisis (groupes explicites) — nom, notes, pages propres
        for (g in selected) {
            addAll(groupDirectTokens(g))
            addAll(tokensOf(context, g.pages))
        }
        // sans groupe explicite mais avec fichiers : rien de plus ici (déjà tier 1)

        // 3. Sous-groupes (noms, notes, OCR de leurs pages)
        for (g in selected) {
            for ((_, sub) in GroupsStore.subtree(context, g.id)) {
                addAll(groupDirectTokens(sub))
                addAll(tokensOf(context, sub.pages))
            }
        }
        // ancre sans groupe explicite : inclure quand même le groupe de l'ancre et ses sous-groupes
        if (selected.isEmpty() && anchor != null) {
            GroupsStore.groupsOf(context, anchor.name).forEach { g ->
                addAll(groupDirectTokens(g))
                addAll(tokensOf(context, g.pages.filter { it != anchor.name }))
                for ((_, sub) in GroupsStore.subtree(context, g.id)) {
                    addAll(groupDirectTokens(sub))
                    addAll(tokensOf(context, sub.pages))
                }
            }
        }

        // 4. Index global en dernier recours
        addAll(SuggestIndex.suggest(context))

        // dédup insensible à la casse, premier rang gagnant
        val seen = HashSet<String>()
        return out.filter { seen.add(it.uppercase()) }
    }
}
