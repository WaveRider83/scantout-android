package com.ric.scantoutv5

import android.content.Context
import com.ric.scantoutv5.receipt.CaptureTypeClassifier
import com.ric.scantoutv5.receipt.ReceiptClassifier
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ré-analyse la bibliothèque contre le classifieur strict : toute fiche NDF dont le texte OCR
 * n'est plus reconnu comme un ticket est supprimée (fiches héritées des versions avant le verrou
 * « date + marqueur montant »). Un backup horodaté de tickets.json est écrit avant toute
 * modification (`tickets.json.bak-<yyyyMMdd-HHmmss>`).
 *
 * Effets de bord : les détections mémorisées ([NdfDetectStore]) des captures purgées sont
 * effacées (elles ne doivent pas ressusciter en « en cours ») ; le type de capture est recalculé
 * pour toutes les captures OCR connues ([CaptureTypeStore]).
 */
object NdfPurge {

    data class Result(val supprimees: Int, val conservees: Int, val backup: String?)

    /** Bloquant — appeler hors thread principal. */
    fun reanalyser(context: Context): Result {
        val ctx = context.applicationContext
        // 1) Backup horodaté
        val src = File(ctx.filesDir, TicketsStore.FILE_NAME)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val backup = if (src.isFile) {
            val dest = File(ctx.filesDir, "${TicketsStore.FILE_NAME}.bak-$stamp")
            runCatching { src.copyTo(dest, overwrite = false) }.getOrNull()?.name
        } else null

        // 2) Tri des fiches existantes
        val fiches = TicketsStore.load(ctx)
        var supprimees = 0
        for ((nom, _) in fiches) {
            val texte = OcrSelectionStore.textOf(ctx, nom)
            val ok = texte != null && ReceiptClassifier.classer(texte).estTicket
            if (!ok) {
                TicketsStore.remove(ctx, nom)
                NdfDetectStore.remove(ctx, nom)
                supprimees++
            }
        }

        // 3) Recalcule le type de toutes les captures disposant d'un texte OCR (utile aussi pour
        //    les captures sans fiche : photos, étiquettes…).
        val types = mutableMapOf<String, com.ric.scantoutv5.receipt.TypeCapture>()
        OcrSelectionStore.allTexts(ctx).forEach { (nom, texte) ->
            if (!texte.isNullOrBlank()) types[nom] = CaptureTypeClassifier.classer(texte)
        }
        CaptureTypeStore.putAll(ctx, types)

        return Result(supprimees = supprimees, conservees = fiches.size - supprimees, backup = backup)
    }
}
