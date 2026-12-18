package com.ric.scantoutv5

/**
 * Plan d'export local : l'arborescence des groupes aplatie en profondeur (DFS), parents d'abord.
 *
 * Décision Ric (18/12/2026) : **un groupe = un dossier, même vide**. Un groupe sans capture doit
 * produire SON dossier (et celui de ses ancêtres) dans l'export, sans qu'on y invente de fichier.
 * Le plan liste donc TOUS les groupes, avec ou sans `pages` ; c'est l'écriture (`ExportOneDrive`
 * → `writeGroup`) qui décide de ne déposer aucun fichier dans un groupe vide.
 *
 * Fonction pure (aucun Android) : testable en JVM, `ExportPlanTreeTest`.
 */
internal data class ExportGroupPlan(
    val id: String,
    /** Nom brut du groupe (le repli/nettoyage des segments se fait à l'écriture). */
    val name: String,
    /** Fil d'Ariane, parents d'abord : la suite de dossiers à créer sous la racine choisie. */
    val crumbs: List<String>,
    val pages: List<String>,
    val notes: String?,
) {
    /** Groupe sans capture : son dossier existe, il reste vide (aucun PDF/HTML inventé). */
    val isEmpty: Boolean get() = pages.isEmpty()
}

/** Coût de progression d'un groupe : 1 cran pour un dossier vide, le reste au prorata des captures. */
internal fun exportPlanWeight(plan: ExportGroupPlan): Int =
    if (plan.isEmpty) 1 else plan.pages.size * 3 + 2

/**
 * Tous les groupes, en profondeur, parents avant enfants, frères dans l'ordre de création.
 *
 * Les groupes non vides comme les vides sont retenus : c'est la seule façon d'obtenir une
 * arborescence exportée = miroir de l'arbre des groupes (y compris les feuilles vides).
 */
internal fun planExportTree(groups: List<CaptureGroup>): List<ExportGroupPlan> {
    val byParent = groups.groupBy { it.parentId }
    val out = mutableListOf<ExportGroupPlan>()
    fun walk(parentId: String?, prefix: List<String>) {
        (byParent[parentId] ?: emptyList()).sortedBy { it.createdAt }.forEach { g ->
            val crumbs = prefix + g.name
            out += ExportGroupPlan(
                id = g.id,
                name = g.name,
                crumbs = crumbs,
                pages = g.pages,
                notes = g.notes.trim().takeIf { it.isNotBlank() },
            )
            walk(g.id, crumbs)
        }
    }
    walk(null, emptyList())
    return out
}

/**
 * Sous-arbre d'un groupe : lui-même puis tous ses descendants, dans l'ordre du plan (parents
 * avant enfants, frères par date de création).
 *
 * C'est la portée exacte que « la synchro locale » écrit quand on la lance sur un groupe — et donc
 * celle que l'archive ZIP doit reproduire : un dossier par groupe, au chemin complet.
 * Liste vide si le groupe n'est pas dans [plans] (identifiant périmé).
 */
internal fun subtreePlans(plans: List<ExportGroupPlan>, groupId: String): List<ExportGroupPlan> =
    plansFor(plans, listOf(groupId))

/**
 * Union des sous-arbres d'une sélection de groupes, dans l'ordre du plan (parents avant enfants),
 * sans doublon : choisir « B » et son parent ne doit pas produire deux fois les mêmes pièces.
 * Un groupe sélectionné emmène ses descendants — c'est la portée de la synchro locale.
 * Liste vide si aucun identifiant ne correspond.
 */
internal fun plansFor(plans: List<ExportGroupPlan>, groupIds: Collection<String>): List<ExportGroupPlan> {
    if (groupIds.isEmpty()) return emptyList()
    val roots = plans.filter { it.id in groupIds }
    if (roots.isEmpty()) return emptyList()
    val garde = roots.flatMap { root ->
        plans.filter { p ->
            p.crumbs.size >= root.crumbs.size && p.crumbs.subList(0, root.crumbs.size) == root.crumbs
        }
    }
    return plans.filter { p -> garde.any { it.id == p.id } }
}

/**
 * Même sélection, mais **sans le chemin de l'arbre** : les ancêtres du groupe coché n'ont rien à
 * faire dans l'archive — ils n'ont pas été demandés.
 *
 * - un seul groupe coché : son contenu part directement à la racine de l'archive (ses
 *   sous-dossiers gardent leur nom, lui-même n'apparaît pas) — l'archive s'appelle déjà comme
 *   lui, un dossier du même nom ne ferait que doubler le répertoire au dézippage ;
 * - plusieurs groupes cochés : chacun garde un dossier à son nom, sinon leurs contenus se
 *   mélangeraient à la racine.
 *
 * Le groupe le plus haut l'emporte, donc cocher un parent et son enfant ne recrée pas de chemin
 * en double.
 */
internal fun plansRelatifs(plans: List<ExportGroupPlan>, groupIds: Collection<String>): List<ExportGroupPlan> {
    val choisis = plansFor(plans, groupIds).filter { it.id in groupIds }
    if (choisis.isEmpty()) return emptyList()
    val portee = plansFor(plans, groupIds)
    val seul = choisis.size == 1
    return portee.map { p ->
        // Racine la moins profonde dont ce groupe descend : cocher un parent et son enfant garde
        // l'enfant à sa place sous le parent, au lieu d'en faire un second dossier de tête.
        val racine = choisis
            .filter { p.crumbs.size >= it.crumbs.size && p.crumbs.subList(0, it.crumbs.size) == it.crumbs }
            .minByOrNull { it.crumbs.size }
        val coupe = when {
            racine == null -> 0
            seul -> racine.crumbs.size
            else -> racine.crumbs.size - 1
        }
        p.copy(crumbs = p.crumbs.drop(coupe))
    }
}
