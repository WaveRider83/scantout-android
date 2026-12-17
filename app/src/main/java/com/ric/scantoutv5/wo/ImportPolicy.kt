package com.ric.scantoutv5.wo

/**
 * Politique de lecture appliquée à la table cible au moment d'un import.
 *
 * Isolé de Compose pour être testable en JVM : une table déjà liée à un classeur ne perd
 * jamais sa lecture seule ni sa provenance par simple changement de provenance. Un import
 * local sur une table liée la **détache** explicitement (provenance effacée), et une baisse
 * de la lecture seule passe par une confirmation dont le libellé dit que l'app n'écrit
 * jamais dans le classeur.
 */
object ImportPolicy {
    const val KIND_LOCAL = "local"

    /**
     * Lecture seule proposée par défaut pour `table` lors d'un import de type `kind`.
     * - table déjà liée : on conserve la politique en vigueur (aucune baisse silencieuse) ;
     * - table libre : cochée pour saf/link, décochée pour un fichier local.
     */
    fun defaultReadOnly(kind: String, table: TableDef?): Boolean =
        if (table?.source != null) table.readOnly else kind != KIND_LOCAL

    /** Un import local sur une table liée efface la provenance : « Recharger » devient impossible. */
    fun detachesSource(kind: String, table: TableDef?): Boolean =
        kind == KIND_LOCAL && table?.source != null

    /** Vrai si l'import doit être confirmé explicitement avant d'écrire. */
    fun requiresConfirmation(kind: String, table: TableDef?, readOnlyChoice: Boolean): Boolean =
        detachesSource(kind, table) || (table?.readOnly == true && !readOnlyChoice)

    /**
     * Texte de confirmation, ou null si l'import ne change ni la provenance ni la politique
     * de lecture. Jamais de mention laissant croire que l'app écrit dans le classeur.
     */
    fun confirmationMessage(kind: String, table: TableDef?, readOnlyChoice: Boolean): String? {
        if (!requiresConfirmation(kind, table, readOnlyChoice)) return null
        val parts = mutableListOf<String>()
        if (detachesSource(kind, table)) {
            val name = table?.source?.displayName?.let { "« $it »" } ?: "un classeur"
            parts += "Cette table est liée à $name. Importer un fichier local va la détacher : " +
                "la provenance du classeur sera oubliée et « Recharger » ne sera plus disponible."
        }
        if (table?.readOnly == true && !readOnlyChoice) {
            parts += "La table deviendra éditable : la prochaine synchro remplacera les valeurs " +
                "saisies localement. L'app n'écrit jamais dans le classeur."
        }
        return parts.joinToString("\n\n").ifBlank { null }
    }
}
