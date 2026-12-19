package com.ric.scantoutv5

import android.content.Context
import com.ric.scantoutv5.wo.BaseRow
import com.ric.scantoutv5.wo.BaseSchema
import com.ric.scantoutv5.wo.BaseTable
import com.ric.scantoutv5.wo.FieldType
import com.ric.scantoutv5.wo.TableDef
import com.ric.scantoutv5.wo.DataRoles
import com.ric.scantoutv5.wo.Profiles

/**
 * Enregistrement d'un sous-numéro lu dans un groupe (une sonde, par exemple) dans la table que
 * l'utilisateur a désignée dans son modèle de fiche ([FicheModelStore.SubRule]).
 *
 * Aucun nom de table ni d'identifiant de champ n'est écrit ici : tout vient du modèle, qui est
 * un fichier de configuration. Sans règle, rien n'est proposé ni écrit.
 *
 * Ce que porte une étiquette de sonde (QR GS1 + texte gravé) :
 *  - `01` + 14 chiffres → **GTIN**, qui identifie le produit ;
 *  - `21` + numéro → le **numéro de série** de la sonde lui-même ;
 *  - une **référence** (`XXXX-0000000/YY`) et une **date** (`2025-01-01`).
 * Le champ machine reçoit le SN de la MACHINE du groupe : c'est le lien vers la table des machines.
 * Ce qui n'est sur aucune face de l'étiquette (modèle, options) se cherche dans les captures
 * voisines du groupe — la page juste avant ou juste après.
 */
object SubStore {

    /**
     * GTIN d'un QR code GS1 : `01` suivi de 14 chiffres. Pas de séparateur garanti avant
     * l'identifiant suivant (`21…`), donc on valide la clé de contrôle plutôt que de se fier
     * aux bornes — un numéro de série collé derrière ne fabrique pas un faux GTIN.
     */
    private val GTIN = Regex("""01(\d{14})""")

    /** Référence gravée sur l'étiquette, ex. `XXXX-0000000/YY`. */
    private val REF = Regex("""\b[A-Z]{2,5}-[A-Z0-9]{2,}(?:/[A-Z0-9]+)?""")

    /** Date de l'étiquette, écrite ISO par le fabricant. */
    private val ISO_DATE = Regex("""\b(20\d{2})-(\d{2})-(\d{2})\b""")

    /** Clé de contrôle GS1 (mod 10) : dernier chiffre = complément pondéré 3/1 des 13 premiers. */
    private fun gtinOk(gtin: String): Boolean {
        if (gtin.length != 14 || gtin.any { !it.isDigit() }) return false
        var sum = 0
        for (i in 0..12) {
            val d = gtin[i] - '0'
            sum += if (i % 2 == 0) d * 3 else d
        }
        return (10 - sum % 10) % 10 == gtin[13] - '0'
    }

    /** Identifiant à écrire dans la table : GTIN si l'étiquette en donne un, sinon le numéro lu. */
    fun identOf(subSn: String, qrText: String?): String {
        val gtin = qrText
            ?.let { t -> GTIN.findAll(t).map { it.groupValues[1] }.firstOrNull { gtinOk(it) } }
        return gtin ?: subSn.trim()
    }

    /**
     * Technicien à inscrire : la colonne de la base qui porte ce rôle pour CETTE machine, sinon le
     * profil de l'app. Chez l'un la table s'appelle « wo », chez l'autre « IB » — c'est la forme
     * des valeurs qui la désigne, jamais son intitulé.
     */
    fun techOf(ctx: Context, machineSn: String): String {
        runCatching {
            val hit = DataRoles.best(DataRoles.Role.TECHNICIEN, BaseSchema.all(ctx)) { id ->
                BaseTable.all(ctx, id).map { it.values }
            } ?: return@runCatching ""
            if (machineSn.isBlank()) return@runCatching ""
            val table = BaseSchema.table(ctx, hit.tableId) ?: return@runCatching ""
            val snCol = DataRoles.best(DataRoles.Role.MACHINE_SN, listOf(table)) { id ->
                BaseTable.all(ctx, id).map { it.values }
            } ?: return@runCatching ""
            BaseTable.all(ctx, hit.tableId)
                .firstOrNull { r -> r.values[snCol.fieldId]?.trim().equals(machineSn.trim(), true) }
                ?.values?.get(hit.fieldId)?.trim().orEmpty()
        }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        return Profiles.technicianName(ctx)
    }

    /**
     * Valeur d'identité telle qu'elle sera ÉCRITE : le GTIN quand le modèle branche la colonne
     * d'identité sur `gtin`, le numéro de série de la sonde quand il la branche sur `sn`.
     * `status` et `add` doivent répondre la même chose, sinon la ligne écrite reste « introuvable ».
     */
    fun identityOf(rule: FicheModelStore.SubRule, subSn: String, qrText: String?): String =
        if (rule.fieldOf(FicheModelStore.SRC_GTIN) == null) snOf(subSn, qrText) else identOf(subSn, qrText)

    /**
     * Numéro de série de la sonde elle-même : le numéro lu s'il figure bien dans le QR, sinon le
     * jeton qui suit l'identifiant GS1 `21`. Un `21` suivi uniquement de chiffres est écarté — il
     * appartient au GTIN voisin, pas au numéro de série.
     */
    fun snOf(subSn: String, qrText: String?): String {
        val lu = subSn.trim()
        val t = qrText ?: return lu
        if (lu.isNotEmpty() && t.contains(lu, ignoreCase = true)) return lu
        val m = Regex("""21([A-Za-z0-9]{4,})""").findAll(t)
            .map { it.groupValues[1] }
            .firstOrNull { cand -> cand.any { !it.isDigit() } }
        return m ?: lu
    }

    /** Référence de l'étiquette, si elle en porte une. */
    fun refOf(qrText: String?): String? = qrText
        ?.let { t -> REF.findAll(t).map { it.value }.firstOrNull { it.length >= 6 } }

    /** Date de l'étiquette, ramenée au format des autres lignes de la base (jj/mm/aaaa). */
    fun dateOf(qrText: String?): String? = qrText
        ?.let { ISO_DATE.find(it) }
        ?.let { m -> "${m.groupValues[3]}/${m.groupValues[2]}/${m.groupValues[1]}" }

    /**
     * Modèle quand l'étiquette ne le porte pas : sur la capture voisine, un modèle est un jeton
     * unique et court (`CV1-8A`). Un texte d'écran (« Version 1.04.00c.3003 », une page de
     * réglages) n'en est pas un : dans le doute on ne remplit rien.
     */
    fun modelOf(neighbours: List<String>): String? = neighbours.asSequence()
        .map { it.trim() }
        .firstOrNull { t ->
            t.length in 3..24 && t.none { it.isWhitespace() } &&
                t.all { it.isLetterOrDigit() || it in "-./_" } &&
                t.count { it.isLetter() } >= 3
        }

    private fun fieldId(table: TableDef, label: String): String? =
        table.fields.firstOrNull { it.label.equals(label, ignoreCase = true) }?.id

    /** Le champ existe-t-il ? Sinon il est créé — jamais comme clé (plusieurs lignes le partagent). */
    private fun ensureField(ctx: Context, tableId: String, label: String): TableDef? {
        if (label.isBlank()) return BaseSchema.table(ctx, tableId)
        val table = BaseSchema.table(ctx, tableId) ?: return null
        val existing = table.fields.firstOrNull { it.label.equals(label, ignoreCase = true) }
        if (existing != null) {
            if (existing.key) {
                // Une colonne de valeur (SN machine, référence…) n'est jamais une clé : plusieurs
                // lignes de la table la partagent. La sonde est identifiée par son GTIN.
                BaseSchema.updateField(ctx, tableId, existing.id, key = false)
                SnDetect.invalidate()
                return BaseSchema.table(ctx, tableId) ?: table
            }
            return table
        }
        BaseSchema.addField(ctx, tableId, label, FieldType.TEXT, key = false)
        SnDetect.invalidate()
        return BaseSchema.table(ctx, tableId)
    }

    /** État d'une sonde dans la table d'accueil, vu du groupe courant. */
    enum class Status {
        /** Aucune ligne ne porte ce GTIN : la sonde n'existe pas encore. */
        ABSENT,

        /** Le produit est en base, mais aucune ligne n'est rattachée à la machine du groupe. */
        UNLINKED,

        /** Une ligne porte le GTIN ET le SN de cette machine. */
        LINKED,
    }

    /** Où en est cette sonde : absente, produit connu sans lien, ou rattachée à cette machine. */
    fun status(
        ctx: Context,
        rule: FicheModelStore.SubRule,
        subSn: String,
        qrText: String?,
        machineSn: String?,
    ): Status {
        val table = BaseSchema.table(ctx, rule.tableId) ?: return Status.ABSENT
        val idId = fieldId(table, rule.idField) ?: return Status.ABSENT
        val mId = fieldId(table, rule.machineField) ?: return Status.ABSENT
        // La même valeur que celle écrite par `add` : le GTIN quand l'identité est mappée dessus,
        // le numéro de série de la sonde quand c'est lui qui porte l'identité.
        val ident = identityOf(rule, subSn, qrText)
        val machine = machineSn?.trim().orEmpty()
        val same = BaseTable.all(ctx, rule.tableId).filter {
            it.values[idId]?.trim().equals(ident, ignoreCase = true)
        }
        if (same.isEmpty()) return Status.ABSENT
        return if (machine.isNotEmpty() && same.any {
                it.values[mId]?.trim().equals(machine, ignoreCase = true)
            }
        ) Status.LINKED else Status.UNLINKED
    }

    /**
     * Ajoute la sonde [subSn] (étiquette lue dans [qrText]) rattachée à la machine [machineSn].
     * [neighbours] : textes des captures juste avant et juste après, quand le QR ne suffit pas.
     * Renvoie `null` en cas de succès, sinon le message à afficher.
     */
    fun add(
        ctx: Context,
        rule: FicheModelStore.SubRule,
        subSn: String,
        qrText: String?,
        machineSn: String?,
        neighbours: List<String> = emptyList(),
    ): String? {
        val machine = machineSn?.trim().orEmpty()
        if (machine.isEmpty()) return "SN de la machine inconnu"
        var table = ensureField(ctx, rule.tableId, rule.idField) ?: return "Table non modifiable"
        val idId = fieldId(table, rule.idField) ?: return "Champ identité introuvable"
        val mId = fieldId(table, rule.machineField) ?: return "Champ « SN » introuvable"
        // Chaque champ branché dans le modèle reçoit sa source ; un champ absent reste vide.
        rule.fill.keys.forEach { champ -> table = ensureField(ctx, table.id, champ) ?: table }

        val ident = identityOf(rule, subSn, qrText)
        if (ident.isBlank()) return "Numéro vide"

        // La sonde elle-même (21 du QR) quand le modèle lui a donné une colonne.
        val snSonde = snOf(subSn, qrText)
        val technicien = techOf(ctx, machine)

        val filled = linkedMapOf(idId to ident)
        rule.fill.forEach { (champ, source) ->
            val fid = fieldId(table, champ) ?: return@forEach
            val v = when (source) {
                FicheModelStore.SRC_GTIN -> ident
                FicheModelStore.SRC_SN -> snSonde
                FicheModelStore.SRC_MACHINE -> machine
                FicheModelStore.SRC_REF -> refOf(qrText)
                FicheModelStore.SRC_DATE -> dateOf(qrText)
                FicheModelStore.SRC_MODEL -> modelOf(neighbours)
                FicheModelStore.SRC_TECH -> technicien
                else -> null
            }
            if (!v.isNullOrBlank()) filled[fid] = v
        }
        // Le lien vers la machine est le but de l'opération : il n'est jamais facultatif.
        filled[mId] = machine

        val rows = BaseTable.all(ctx, rule.tableId)
        // La sonde est identifiée par son GTIN : une ligne existante est complétée plutôt que
        // dupliquée. À GTIN égal, on prend la ligne encore libre, sinon la première.
        val same = rows.indices.filter {
            rows[it].values[idId]?.trim().equals(ident, ignoreCase = true)
        }
        val idx = same.firstOrNull { rows[it].values[mId].isNullOrBlank() } ?: same.firstOrNull() ?: -1
        val next: List<BaseRow> = if (idx >= 0) {
            // Ce qui est déjà saisi à la main n'est pas écrasé : les trous sont comblés, et le
            // lien vers la machine du groupe est posé.
            val keep = rows[idx].values.filterValues { it.isNotBlank() }
            rows.toMutableList().also { l ->
                l[idx] = l[idx].copy(
                    updatedAt = System.currentTimeMillis(),
                    values = filled + keep.plus(mId to machine),
                )
            }
        } else {
            rows + BaseRow(
                BaseRow.newId(),
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                values = filled,
            )
        }
        var failure: String? = null
        runCatching { BaseTable.saveAll(ctx, rule.tableId, next) }
            .onFailure { failure = "Enregistrement impossible" }
        if (failure != null) return failure
        SnDetect.invalidate()
        return null
    }
}
