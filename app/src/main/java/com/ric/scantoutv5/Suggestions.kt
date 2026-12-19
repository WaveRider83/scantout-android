package com.ric.scantoutv5

import android.content.Context
import java.io.File

/** Origine d'une suggestion, exposée à l'UI (icône de tuile + mode « Branche »). */
enum class SuggestionSource {
    /** Token issu du texte OCR des captures fournies par l'appelant (ancre / fichiers / pages des groupes choisis). */
    OCR,
    /** Nom ou note de groupe explicite fourni par l'appelant (ou de sa branche). */
    GROUP,
    /** Repli : OCR atteint implicitement (pages voisines, parents, sous-groupes) ou index global. */
    RECENT,
}

/** Suggestion de nommage + son origine. Le classement reste porté par [Suggestions]. */
data class Suggestion(val text: String, val source: SuggestionSource)

/**
 * Suggestions de nommage hiérarchisées :
 *  1. OCR de la capture ancre SEULE en premier (renommage d'une capture), puis pages
 *     adjacentes du groupe ; sans ancre : OCR des fichiers fournis (ex. partage d'une sélection) ;
 *  2. suggestions directes de l'élément choisi (nom + notes du/des groupes, OCR de ses pages) ;
 *  3. suggestions des sous-groupes (noms, notes, OCR de leurs pages) ;
 *  4. index global (SuggestIndex) en dernier recours.
 * Déduplication insensible à la casse, premier rang gagnant.
 *
 * Chaque entrée porte sa [SuggestionSource] : seules les captures explicitement fournies
 * (ancre, fichiers, pages de groupes choisis) et les noms/notes de groupes explicites comptent
 * comme « branche » ; le reste (voisins, parents, sous-groupes, index global) est tagué RECENT.
 */
object Suggestions {

    private val snToken = Regex("[A-Za-z0-9][A-Za-z0-9._/-]{2,18}[A-Za-z0-9]")

    /**
     * Tokens des pages données, classés par pertinence :
     *  1. fréquence documentaire (nb de pages où le token apparaît — plus robuste que le
     *     nombre brut d'occurrences, qui favorise un OCR bavard sur une seule page) ;
     *  2. à fréquence égale, page la plus récente d'abord (les pages sont passées dans
     *     l'ordre du groupe, croissant = plus ancien ; derniere occurrence = plus récent) ;
     *  3. puis longueur croissante (tokens courts = souvent plus parlants).
     */
    /** Mots "lisibles" du texte OCR (hors stopwords), triés par fréquence décroissante. Pour nommer depuis le contenu réel de la capture. */
    private val stopwords = setOf(
        "dans","avec","pour","plus","moins","tres","tous","tout","toute","toutes","mais","donc","ainsi","entre","apres","avant","sans","etre","etre","sont","est","les","des","une","les","aux","nos","vos","leur","leurs","cette","cette","celle","celui","comme","lors","cette","sous","sur","par","est","sont",
        "this","that","these","those","with","without","from","into","over","under","been","being","were","they","them","their","there","here","than","then","when","where","which","while","also","each","such","only","other","some","such","have","has","had","not",
        "scan","photo","image","img"
    )
    private val wordRegex = Regex("[\\p{L}][\\p{L}0-9'’-]{3,}")

    fun ocrWords(text: String?, limit: Int = 10): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        val freq = LinkedHashMap<String, Int>()
        val canon = LinkedHashMap<String, String>()
        for (m in wordRegex.findAll(text)) {
            val w = m.value.trim('-', '\'', '’').trim()
            if (w.length < 4) continue
            val lw = w.lowercase()
            if (lw in stopwords || lw.all { it.isDigit() }) continue
            freq[lw] = (freq[lw] ?: 0) + 1
            canon.putIfAbsent(lw, w)
        }
        return freq.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key.length })
            .take(limit)
            .map { canon[it.key]!! }
    }

    private fun tokensOf(context: Context, pageNames: List<String>): List<String> {
        val freq = HashMap<String, Int>()
        val lastSeen = HashMap<String, Int>()
        pageNames.forEachIndexed { idx, name ->
            val text = OcrSelectionStore.loadText(context, name)?.takeIf { it.isNotBlank() } ?: return@forEachIndexed
            val seenInPage = HashSet<String>()
            for (m in snToken.findAll(text)) {
                val t = m.value.trim('-', '_', '.', '/')
                if (t.length in 5..20 && t.any { it.isLetter() } && t.any { it.isDigit() }) {
                    if (seenInPage.add(t)) freq[t] = (freq[t] ?: 0) + 1
                    lastSeen[t] = idx
                }
            }
        }
        return freq.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.value }
                    .thenByDescending { lastSeen[it.key] ?: 0 }
                    .thenBy { it.key.length }
            )
            .map { it.key }
    }

    /** Sous-groupes (DFS) calculés depuis une liste déjà chargée — évite un re-parse groups.json. */
    private fun subtreeOf(all: List<CaptureGroup>, rootId: String): List<CaptureGroup> {
        val byParent = all.groupBy { it.parentId }
        val out = mutableListOf<CaptureGroup>()
        fun walk(id: String) { byParent[id].orEmpty().forEach { child -> out += child; walk(child.id) } }
        walk(rootId)
        return out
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

    /** Accumulateur ordonné + dédup insensible à la casse, premier rang gagnant. */
    private class Acc {
        private val map = LinkedHashMap<String, Suggestion>()
        fun add(list: List<String>, source: SuggestionSource) {
            list.forEach { raw ->
                val k = raw.trim()
                if (k.isNotEmpty()) map.putIfAbsent(k.uppercase(), Suggestion(k, source))
            }
        }
        fun addAll(list: List<Suggestion>) {
            list.forEach { s ->
                val k = s.text.trim()
                if (k.isNotEmpty()) map.putIfAbsent(k.uppercase(), if (k == s.text) s else s.copy(text = k))
            }
        }
        fun toList(): List<Suggestion> = map.values.toList()
        val isEmpty: Boolean get() = map.isEmpty()
    }

    fun rankedTyped(
        context: Context,
        anchor: File? = null,
        files: List<File> = emptyList(),
        groupIds: List<String> = emptyList(),
        includeGlobal: Boolean = true,
    ): List<Suggestion> {
        val out = Acc()

        val groups = GroupsStore.list(context)
        val byId = groups.associateBy { it.id }
        val selected = groupIds.mapNotNull { byId[it] }
        val explicitPages = selected.flatMap { it.pages }.toSet()

        // 1a. OCR de la capture en cours, seul (prioritaire)
        if (anchor != null) {
            out.add(tokensOf(context, listOf(anchor.name)), SuggestionSource.OCR)
            // 1b. Pages voisines du même groupe (moins prioritaires) — atteintes implicitement
            val groupOfAnchor = selected.firstOrNull { anchor.name in it.pages }
                ?: GroupsStore.groupsOf(context, anchor.name).firstOrNull()
            val near = groupOfAnchor?.let { nearestPages(it, anchor.name).drop(1).take(6) } ?: emptyList()
            out.add(tokensOf(context, near), SuggestionSource.RECENT)
            out.add(ocrWords(OcrSelectionStore.loadText(context, anchor.name), 12), SuggestionSource.OCR)
        } else {
            out.add(tokensOf(context, files.map { it.name }), SuggestionSource.OCR)
            for (f in files.take(4)) out.add(ocrWords(OcrSelectionStore.loadText(context, f.name), 6), SuggestionSource.OCR)
        }

        // 2. Direct : éléments choisis (groupes explicites) — nom, notes, pages propres
        for (g in selected) {
            out.add(groupDirectTokens(g), SuggestionSource.GROUP)
            out.add(tokensOf(context, g.pages), SuggestionSource.OCR)
        }
        // sans groupe explicite mais avec fichiers : rien de plus ici (déjà tier 1)

        // 2bis. Parent direct des groupes sélectionnés / du groupe de l'ancre : nom, notes, OCR
        val parentIds = LinkedHashSet<String>()
        for (g in selected) g.parentId?.let { parentIds += it }
        if (selected.isEmpty()) {
            if (anchor != null) {
                GroupsStore.groupsOf(context, anchor.name).forEach { g -> g.parentId?.let { parentIds += it } }
            } else {
                GroupsStore.activeGroupId(context)?.let { act -> byId[act]?.parentId?.let { parentIds += it } }
            }
        }
        for (pid in parentIds) {
            val p = byId[pid] ?: continue
            out.add(groupDirectTokens(p), SuggestionSource.GROUP)
            out.add(tokensOf(context, p.pages), SuggestionSource.RECENT)
        }

        // 3. Sous-groupes (noms, notes, OCR de leurs pages) — liste déjà chargée, pas de re-parse
        for (g in selected) {
            for (sub in subtreeOf(groups, g.id)) {
                out.add(groupDirectTokens(sub), SuggestionSource.GROUP)
                out.add(
                    tokensOf(context, sub.pages),
                    if (sub.pages.all { it in explicitPages }) SuggestionSource.OCR else SuggestionSource.RECENT,
                )
            }
        }
        // ancre sans groupe explicite : inclure quand même le groupe de l'ancre et ses sous-groupes
        if (selected.isEmpty() && anchor != null) {
            GroupsStore.groupsOf(context, anchor.name).forEach { g ->
                out.add(groupDirectTokens(g), SuggestionSource.GROUP)
                out.add(tokensOf(context, g.pages.filter { it != anchor.name }), SuggestionSource.RECENT)
                for (sub in subtreeOf(groups, g.id)) {
                    out.add(groupDirectTokens(sub), SuggestionSource.GROUP)
                    out.add(tokensOf(context, sub.pages), SuggestionSource.RECENT)
                }
            }
        }

        // 4. Index global en dernier recours, plafonné : au-delà de ~40 entrées c'est du bruit
        if (includeGlobal) out.add(SuggestIndex.suggest(context, limit = 40), SuggestionSource.RECENT)

        return out.toList()
    }

    /** Variante texte (compatibilité) : mêmes entrées, mêmes rangs. */
    fun ranked(
        context: Context,
        anchor: File? = null,
        files: List<File> = emptyList(),
        groupIds: List<String> = emptyList(),
        includeGlobal: Boolean = true,
    ): List<String> = rankedTyped(context, anchor, files, groupIds, includeGlobal).map { it.text }

    /** Tokens classés par date : pages déjà triées de la plus récente à la plus ancienne ; le token vu dans la page la plus récente passe d'abord. */
    private fun tokensByDate(context: Context, pageNamesNewestFirst: List<String>): List<String> {
        val freq = HashMap<String, Int>()
        val firstSeen = HashMap<String, Int>()
        pageNamesNewestFirst.forEachIndexed { idx, name ->
            val text = OcrSelectionStore.loadText(context, name)?.takeIf { it.isNotBlank() } ?: return@forEachIndexed
            val seenInPage = HashSet<String>()
            for (m in snToken.findAll(text)) {
                val t = m.value.trim('-', '_', '.', '/')
                if (t.length in 5..20 && t.any { it.isLetter() } && t.any { it.isDigit() }) {
                    if (seenInPage.add(t)) freq[t] = (freq[t] ?: 0) + 1
                    if (t !in firstSeen) firstSeen[t] = idx
                }
            }
        }
        return freq.keys.sortedWith(
            compareBy<String> { firstSeen[it] ?: Int.MAX_VALUE }   // page la plus récente d'abord
                .thenByDescending { freq[it] ?: 0 }                  // puis fréquence décroissante
                .thenBy { it.length }
        )
    }

    /**
     * Suggestions limitées à la CHAÎNE du groupe actif : ses ancêtres jusqu'au parent en position
     * racine incluse, le groupe actif lui-même, et ses sous-groupes. Aucune prise en compte des
     * captures hors groupe, des groupes hors branche, ni de l'index global.
     * Classement par date (pages les plus récentes d'abord), fréquence à date égale.
     * Les noms/notes sont tagués GROUP, l'OCR de la branche OCR : tout est « branche ».
     */
    fun rankedForActiveGroup(context: Context, groupId: String): List<Suggestion> {
        val groups = GroupsStore.list(context)
        val byId = groups.associateBy { it.id }
        val active = byId[groupId] ?: return emptyList()

        // Chaîne d'ancêtres : du parent en position racine jusqu'au parent direct de l'actif
        val chain = ArrayDeque<CaptureGroup>()
        var cur: CaptureGroup? = active.parentId?.let { byId[it] }
        var guard = 0
        while (cur != null && guard++ < 64) {
            chain.addFirst(cur)
            cur = cur.parentId?.let { byId[it] }
        }
        val branch = chain.toList() + listOf(active) + subtreeOf(groups, active.id)

        val out = Acc()

        // 1. Noms et notes de la branche : l'actif d'abord, puis ses sous-groupes, puis les ancêtres (du plus proche au plus haut)
        out.add(groupDirectTokens(active), SuggestionSource.GROUP)
        for (g in subtreeOf(groups, active.id)) out.add(groupDirectTokens(g), SuggestionSource.GROUP)
        for (g in chain.toList().asReversed()) out.add(groupDirectTokens(g), SuggestionSource.GROUP)
        // 2. OCR des pages de toute la chaîne + branche, de la plus récente à la plus ancienne (mtime du fichier)
        val allPages = branch.flatMap { g ->
            g.pages.map { File(CapturesStore.scansDir(context), it) }
        }.filter { it.exists() }
        out.add(tokensByDate(context, allPages.sortedByDescending { it.lastModified() }.map { it.name }), SuggestionSource.OCR)

        return out.toList()
    }

    /** Alias explicite (texte) : suggestions pour une branche de groupe. */
    fun rankedForGroup(context: Context, groupId: String): List<String> =
        rankedForActiveGroup(context, groupId).map { it.text }

    /**
     * POINT D'ENTRÉE UNIQUE des suggestions de nommage.
     * Règle : si des groupes explicites sont fournis → rankedTyped() sur eux.
     * Sinon → branches des groupes auxquels APPARTIENNENT les fichiers (par fréquence, 2 max),
     *        sinon branche du groupe actif, PUIS le reste (fichiers, ancre, parent, index global).
     * Tout écran qui veut des suggestions par défaut doit appeler ceci — pas ranked() directement.
     */
    fun default(context: Context, anchor: File? = null, files: List<File> = emptyList(), groupIds: List<String> = emptyList(), includeGlobal: Boolean = true): List<Suggestion> {
        val base = rankedTyped(context, anchor = anchor, files = files, groupIds = groupIds, includeGlobal = includeGlobal)
        if (groupIds.isNotEmpty()) return base
        val out = Acc()
        // Groupes des fichiers partagés/renommés (les plus fréquents d'abord)
        val fileGroups = files.flatMap { f -> GroupsStore.groupsOf(context, f.name).map { it.id } }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(2)
        for (gid in fileGroups) out.addAll(rankedForActiveGroup(context, gid))
        if (out.isEmpty) {
            GroupsStore.activeGroupId(context)?.let { out.addAll(rankedForActiveGroup(context, it)) }
        }
        out.addAll(base)
        return out.toList()
    }
}
