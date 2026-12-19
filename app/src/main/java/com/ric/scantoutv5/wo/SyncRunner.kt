package com.ric.scantoutv5.wo

import android.content.Context
import android.net.Uri
import com.ric.scantoutv5.AppToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * C4 + déclenchement — actualisation des tables liées à un classeur.
 *
 * Le besoin, réduit à sa plus petite forme : **si le fichier a été modifié ailleurs, on met
 * la base à jour ; sinon on ne fait rien**. Pas d'écriture dans le classeur, pas de
 * suppression de ligne, pas de service de fond.
 *
 * Le rechargement réutilise exactement le chemin de l'import manuel : le mapping mémorisé
 * pour la signature du fichier (`ImportProfiles2`), puis `BaseTable.upsertByKey`, qui met à
 * jour la ligne par sa clé en conservant son identifiant et n'efface jamais rien.
 *
 * Une signature inconnue — colonne renommée, ajoutée, retirée — signifie que le mapping
 * mémorisé ne s'applique plus : on ne devine pas, on s'arrête et on le signale. C'est le seul
 * cas où la table reste en retard, et il demande un passage par « Recharger » qui montre le
 * mapping à valider.
 */
object SyncRunner {

    /** Ce qui a été fait pour une table, en une ligne affichable. */
    data class Outcome(
        val tableId: String,
        val label: String,
        /** Statut de la sonde : ok, changed, unknown, failed, ou `reloaded` / `mapping` / `skipped`. */
        val status: String,
        val added: Int = 0,
        val updated: Int = 0,
        val note: String? = null,
    )

    const val RELOADED = "reloaded"
    const val MAPPING = "mapping"
    const val SKIPPED = "skipped"

    /**
     * Contrôle toutes les tables liées, recharge celles dont le fichier a changé.
     * Ne lève jamais : une table en échec n'empêche pas les autres.
     */
    suspend fun runAll(ctx: Context): List<Outcome> = withContext(Dispatchers.IO) {
        val out = mutableListOf<Outcome>()
        val tables = runCatching { BaseSchema.all(ctx) }.getOrElse { return@withContext emptyList() }
        for (table in tables) {
            val source = table.source ?: continue
            if (source.type != TableSource.TYPE_SAF || !source.persistable) continue
            // Une table liée avant l'arrivée des réglages de synchro n'a pas de `sync` : sans ce
            // défaut, la sonde ne la voyait jamais et les marqueurs restaient vides — le défaut
            // même que C4 devait corriger. On adopte donc les réglages par défaut (ouverture de
            // l'app, fichier gagnant) et on les enregistre.
            val sync = table.sync ?: SyncSettings().also { BaseSchema.setSync(ctx, table.id, it) }
            if (sync.mode != SyncSettings.MODE_APP_OPEN) continue
            out += runCatching { one(ctx, table, source, sync) }
                // Un échec sur une table ne doit pas empêcher les autres : on le note, on continue.
                .getOrElse { Outcome(table.id, table.label, SyncProbe.FAILED, note = "contrôle impossible") }
        }
        out
    }

    private fun one(
        ctx: Context,
        table: TableDef,
        source: TableSource,
        sync: SyncSettings,
    ): Outcome {
        // Toujours relire la table juste avant d'écrire : la sonde met les marqueurs à jour.
        val current = BaseSchema.table(ctx, table.id) ?: return Outcome(table.id, table.label, SKIPPED)
        val reading = SyncProbe.checkAndMark(ctx, current)
        if (!reading.changed) {
            return Outcome(table.id, current.label, reading.status)
        }
        val reloaded = reload(ctx, current, source)
        return reloaded
    }

    /** Recharge une table liée depuis son fichier, sans interface. */
    private fun reload(ctx: Context, table: TableDef, source: TableSource): Outcome {
        val raw = source.uri ?: return Outcome(table.id, table.label, SKIPPED, note = "provenance absente")
        val uri = runCatching { Uri.parse(raw) }.getOrNull()
            ?: return Outcome(table.id, table.label, SKIPPED, note = "provenance illisible")

        val sheets: List<Pair<String, List<List<String>>>> = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                if ((source.displayName ?: "").lowercase().endsWith(".csv")) {
                    val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
                    listOf("Feuille 1" to ImportTable.readCsv(text.removePrefix("\uFEFF")))
                } else {
                    ImportTable.readXlsxSheets(input)
                }
            } ?: emptyList()
        }.getOrElse { emptyList() }

        if (sheets.isEmpty()) {
            return Outcome(table.id, table.label, SyncProbe.FAILED, note = "fichier illisible")
        }
        val chosen = sheets.firstOrNull { it.first == source.sheetName } ?: sheets.first()
        val rows = chosen.second
        if (rows.isEmpty()) return Outcome(table.id, table.label, SKIPPED, note = "feuille vide")

        val headerRow = ImportTable.detectHeaderRow(rows)
        val headers = rows[headerRow].map { it.trim() }
        val signature = ImportTable.signature(headers)
        val mapping = ImportProfiles2.load(ctx, table.id, signature)
            ?: return Outcome(
                table.id, table.label, MAPPING,
                note = "colonnes modifiées : à valider par « Recharger »",
            )

        val fields = table.fields.map { it.id }.toSet()
        val outRows = rows.drop(headerRow + 1)
            .filter { r -> r.any { it.isNotBlank() } }
            .map { r ->
                buildMap {
                    for ((col, fieldId) in mapping) {
                        if (fieldId !in fields) continue
                        val v = r.getOrElse(col) { "" }.trim()
                        if (v.isNotEmpty()) put(fieldId, v)
                    }
                }
            }
            .filter { it.isNotEmpty() }

        if (outRows.isEmpty()) return Outcome(table.id, table.label, SKIPPED, note = "aucune ligne exploitable")

        val (added, updated) = BaseTable.upsertByKey(ctx, table, outRows)
        BaseSchema.setSource(ctx, table.id, source.copy(lastSyncAt = System.currentTimeMillis()))
        return Outcome(table.id, table.label, RELOADED, added = added, updated = updated)
    }

    /** Résume les résultats pour l'utilisateur ; null si rien ne mérite un message. */
    fun summary(outcomes: List<Outcome>): String? {
        val reloaded = outcomes.filter { it.status == RELOADED }
        val toValidate = outcomes.filter { it.status == MAPPING }
        if (reloaded.isEmpty() && toValidate.isEmpty()) return null
        val parts = mutableListOf<String>()
        if (reloaded.isNotEmpty()) {
            val rows = reloaded.sumOf { it.added + it.updated }
            parts += if (reloaded.size == 1) {
                "« ${reloaded.first().label} » actualisée depuis son classeur ($rows ligne(s))."
            } else {
                "${reloaded.size} tables actualisées depuis leur classeur ($rows ligne(s))."
            }
        }
        if (toValidate.isNotEmpty()) {
            parts += if (toValidate.size == 1) {
                "« ${toValidate.first().label} » : les colonnes du classeur ont changé, à valider par « Recharger »."
            } else {
                "${toValidate.size} tables à valider : les colonnes de leur classeur ont changé."
            }
        }
        return parts.joinToString(" ")
    }
}
