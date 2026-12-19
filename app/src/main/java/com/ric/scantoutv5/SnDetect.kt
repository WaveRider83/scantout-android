package com.ric.scantoutv5

import android.content.Context
import com.ric.scantoutv5.wo.BaseSchema
import com.ric.scantoutv5.wo.BaseRow
import com.ric.scantoutv5.wo.BaseTable
import com.ric.scantoutv5.wo.TableDef

/**
 * Lecture du numéro de série, guidée par la base, en UN seul point.
 *
 * Trois lectures différentes cohabitaient (fiche, carte de groupe, renommage, liste de captures) :
 * elles ne donnaient pas le même numéro pour la même page, et les lectures génériques ramassaient
 * n'importe quel token mixte — « 1.00.00a », un numéro de commande, un nom de fichier — donc un
 * numéro d'un AUTRE format que celui des SN de la base.
 *
 * Règle unique, appliquée partout :
 *  - si la base fournit des formes de SN ([SnFormat.shapesOf]), on ne retient qu'un token dont la
 *    silhouette existe en base, et on préfère celui réellement présent ; aucun repli générique,
 *    c'est ce repli qui produisait les faux numéros ;
 *  - si la base n'est pas exploitable (aucune forme), on garde l'ancienne lecture générique pour
 *    ne jamais bloquer une capture.
 *
 * L'index (formes + numéros connus) est gardé en mémoire et invalidé quand un fichier de base
 * change : la lecture d'un texte ne fait donc aucune I/O après le premier appel.
 */
object SnDetect {

    data class Index(
        val shapes: Set<String>,
        val sns: Set<String>,
        /** empreinte des fichiers de base : dès qu'elle change, l'index est reconstruit. */
        val stamp: Long,
    )

    private val EMPTY = Index(emptySet(), emptySet(), -1L)

    @Volatile private var cached: Index? = null

    private fun stamp(ctx: Context): Long {
        val dir = ctx.filesDir ?: return 0L
        val files = dir.listFiles { f ->
            f.name == "base_schema.json" || (f.name.startsWith("base_data_") && f.name.endsWith(".json"))
        } ?: return 0L
        var max = 0L
        for (f in files) max = maxOf(max, f.lastModified())
        return max
    }

    @Synchronized
    fun index(ctx: Context): Index {
        val st = stamp(ctx)
        cached?.let { if (it.stamp == st) return it }
        val shapes = LinkedHashSet<String>()
        val sns = LinkedHashSet<String>()
        runCatching {
            for (t in BaseSchema.all(ctx)) {
                // La clé de la table est le SN quand la table en a un ; sinon on ne devine pas.
                val keyId = t.fields.firstOrNull { it.key }?.id ?: continue
                for (r in BaseTable.all(ctx, t.id)) {
                    val v = r.values[keyId]?.trim().orEmpty()
                    if (v.isEmpty()) continue
                    sns.add(v.uppercase())
                    SnFormat.shapeOf(v)?.let { shapes.add(it) }
                }
            }
        }
        val idx = if (shapes.isEmpty() && sns.isEmpty()) EMPTY.copy(stamp = st)
        else Index(shapes, sns, st)
        cached = idx
        return idx
    }

    /** Ce numéro existe-t-il dans la clé d'une table ? (vérification qui fait foi, sans I/O) */
    fun inBase(ctx: Context, sn: String?): Boolean =
        !sn.isNullOrBlank() && index(ctx).sns.contains(sn.trim().uppercase())

    /**
     * SN lu dans un texte OCR, un nom de groupe ou des notes.
     * Ne rend JAMAIS un numéro d'un autre format que ceux de la base.
     */
    fun fromText(ctx: Context, text: String?): String? {
        if (text.isNullOrBlank()) return null
        val idx = index(ctx)
        if (idx.shapes.isEmpty()) return AutoRename.snOf(text)
        return SnFormat.pick(text, idx.shapes) { cand -> idx.sns.contains(cand.uppercase()) }
    }

    /** Lecture d'un lot de textes (les pages d'un groupe), dans l'ordre. */
    fun fromTexts(ctx: Context, texts: List<String?>): List<String?> = texts.map { fromText(ctx, it) }

    /** Vote sur les pages d'un groupe. */
    fun votes(ctx: Context, texts: List<String?>): SnLinkStore.Detected? =
        SnLinkStore.vote(fromTexts(ctx, texts))

    // ── Résolution des champs de la fiche ────────────────────────────────────────────

    /**
     * Table désignée par un champ de modèle. Le champ stocke le LABEL de la table (fichiers
     * existants) mais on accepte aussi l'id : un modèle ne doit pas casser parce que la table a
     * été renommée.
     */
    fun tableOf(tables: List<TableDef>, hint: String?): TableDef? {
        if (hint.isNullOrBlank()) return null
        return tables.firstOrNull { it.id == hint }
            ?: tables.firstOrNull { it.label.equals(hint, ignoreCase = true) }
    }

    /** Lignes des seules tables citées par le modèle — pas toute la base à chaque affichage. */
    fun rowsFor(ctx: Context, hints: Collection<String?>): Map<String, List<BaseRow>> {
        val tables = runCatching { BaseSchema.all(ctx) }.getOrDefault(emptyList())
        val ids = hints.mapNotNull { tableOf(tables, it)?.id }.distinct()
        return ids.associateWith { id -> runCatching { BaseTable.all(ctx, id) }.getOrDefault(emptyList()) }
    }

    fun tables(ctx: Context): List<TableDef> =
        runCatching { BaseSchema.all(ctx) }.getOrDefault(emptyList())

    /** Purge mémoire (tests, restauration de base). */
    fun invalidate() {
        cached = null
    }

    // ── Autres tables ────────────────────────────────────────────────────────────────

    /**
     * Tables dont la CLÉ contient exactement cette valeur.
     *
     * Un numéro peut être un SN d'un autre constructeur, avec une autre forme que celle des
     * machines de la table principale : s'il existe dans une autre table, c'est une piste de
     * liaison à proposer — jamais à appliquer d'office.
     */
    fun tablesWith(ctx: Context, value: String?): List<TableDef> {
        val v = value?.trim()?.uppercase().orEmpty()
        if (v.isEmpty()) return emptyList()
        return runCatching {
            BaseSchema.all(ctx).filter { t ->
                val keyId = t.fields.firstOrNull { it.key }?.id ?: return@filter false
                BaseTable.all(ctx, t.id).any { it.values[keyId]?.trim()?.uppercase() == v }
            }
        }.getOrDefault(emptyList())
    }

}
