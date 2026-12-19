package com.ric.scantoutv5

import android.content.Context
import com.ric.scantoutv5.wo.FicheMachine

/**
 * Valeurs d'une fiche de modèle pour un groupe donné.
 *
 * Ce fichier n'a PAS de rendu propre : le document sorti est celui du partage déjà présent
 * (`CapturesScreen.buildSharePdf` / `buildShareHtml` / `sharePlainText`), qui reprend les champs
 * résolus ici. Un second export donnerait deux vérités à maintenir pour le même contenu.
 */
object FicheExport {

    /**
     * Champs du [model] renseignés pour [sn] : valeurs de la base (tables `wo`, `Captures OCR`…)
     * et valeurs libres saisies sur la fiche du groupe ([free], clé = `source`).
     * Aucune valeur n'est inventée : ce que la base ne donne pas sort avec `text == null`.
     */
    fun valuesFor(
        ctx: Context,
        model: FicheModelStore.Model?,
        sn: String?,
        client: FicheMachine?,
        free: Map<String, String> = emptyMap(),
    ): List<FicheValues.Value> {
        if (model == null) return emptyList()
        val hints = model.fields.mapNotNull { it.table?.takeIf { t -> t.isNotBlank() } }.distinct()
        val tables = if (hints.isEmpty()) emptyList() else SnDetect.tables(ctx)
        val rows = if (hints.isEmpty()) emptyMap() else SnDetect.rowsFor(ctx, hints)
        return FicheValues.resolve(model, client, sn, tables, rows, free)
    }
}
