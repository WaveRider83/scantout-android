package com.ric.scantoutv5.wo

import android.content.Context
import com.ric.scantoutv5.CapturesStore
import com.ric.scantoutv5.CaptureGroup
import com.ric.scantoutv5.GroupsStore
import com.ric.scantoutv5.OcrSelectionStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Synchronise la table « Captures OCR » (auto) : une ligne par capture, groupée par
 * arborescence (groupe racine → sous-groupes), hors groupes pour les captures libres.
 * Réécriture complète et idempotente ; les OCR proviennent de OcrSelectionStore.
 */
object OcrCapturesSync {
    fun sync(ctx: Context): Int {
        val table = BaseSchema.ocrCapturesTable(ctx)
        val groups = GroupsStore.list(ctx)
        val byParent = groups.groupBy { it.parentId }
        val scans = CapturesStore.scansDir(ctx)
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.FRANCE)
        val now = System.currentTimeMillis()
        val rows = mutableListOf<BaseRow>()

        fun addRow(fileName: String, groupe: String, sousGroupe: String) {
            val f = File(scans, fileName)
            val ocr = OcrSelectionStore.textOf(ctx, fileName)?.let {
                it.replace(Regex("\\s+"), " ").trim().take(3000)
            }.orEmpty()
            val date = if (f.exists()) fmt.format(Date(CapturesStore.photoTime(f))) else ""
            rows += BaseRow(
                id = fileName,
                values = mapOf(
                    "fichier" to fileName,
                    "groupe" to groupe,
                    "sousgroupe" to sousGroupe,
                    "date" to date,
                    "ocr" to ocr,
                ),
                createdAt = now, updatedAt = now,
            )
        }

        fun walk(g: CaptureGroup, path: List<String>) {
            val cur = path + g.name
            val root = cur.first()
            val sub = if (cur.size > 1) cur.drop(1).joinToString(" / ") else ""
            g.pages.forEach { addRow(it, root, sub) }
            byParent[g.id]?.forEach { walk(it, cur) }
        }
        groups.filter { it.parentId == null }.forEach { walk(it, emptyList()) }

        val grouped = groups.flatMap { it.pages }.toSet()
        CapturesStore.list(ctx).filter { it.name !in grouped }
            .forEach { addRow(it.name, "(hors groupe)", "") }

        val distinct = rows.associateBy { it.id }.values.toList()
        BaseTable.saveAll(ctx, table.id, distinct)
        return distinct.size
    }
}
