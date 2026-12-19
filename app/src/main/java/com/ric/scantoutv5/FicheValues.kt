package com.ric.scantoutv5

import com.ric.scantoutv5.wo.BaseRow
import com.ric.scantoutv5.wo.TableDef
import com.ric.scantoutv5.wo.FicheMachine

/**
 * Valeurs d'une fiche : pour un SN donné, quelles valeurs le modèle peut-il afficher, et le champ
 * principal est-il trouvé dans la base ?
 *
 * Séparé du stockage et de l'écran pour être testable : la correspondance source → champ de la
 * base est pure, aucune dépendance Android.
 */
object FicheValues {

    data class Value(val label: String, val source: String, val text: String?, val found: Boolean)

    /** Valeur d'une source pour une machine, ou null si la base n'a rien. */
    fun valueOf(client: FicheMachine?, source: String): String? {
        if (client == null) return null
        val v = when (source) {
            "sn" -> client.sn
            "modele" -> client.modele
            "matricule" -> client.extra["matricule"]
            "client_nom" -> client.name
            "adresse" -> client.address
            "telephone" -> client.phone
            "attention" -> client.attention
            "siren" -> client.siren
            "siret" -> client.siret
            "tva" -> client.vat
            "contrat" -> client.contract
            // Le modèle nomme ces champs « wty_start » / « wty_end » (TemplateSources) ; les anciens
            // noms restent acceptés pour ne pas perdre les modèles déjà enregistrés.
            "wty_start", "wstart" -> client.wStart
            "wty_end", "wend" -> client.wEnd
            else -> client.extra[source]
        }
        return v?.takeIf { it.isNotBlank() }
    }

    /**
     * Remplit les champs d'un modèle. Le champ principal (index) est placé en tête et son état
     * « trouvé / non trouvé » est explicite : c'est lui qui dit si la fiche est reliée à une
     * machine connue.
     *
     * [rowsByTable] : lignes des tables citées par le modèle (id de table → lignes). C'est ce qui
     * permet d'afficher les champs venus d'une AUTRE table (import SEF, IB…), retrouvés par le SN
     * de la fiche — sans lui, ces champs étaient ajoutés au modèle mais jamais rendus.
     */
    fun resolve(
        model: FicheModelStore.Model,
        client: FicheMachine?,
        sn: String? = null,
        tables: List<TableDef> = emptyList(),
        rowsByTable: Map<String, List<BaseRow>> = emptyMap(),
        free: Map<String, String> = emptyMap(),
    ): List<Value> {
        val out = model.fields.map { f ->
            when (f.kind) {
                // Note : rien à chercher, saisie libre sur la fiche.
                FicheModelStore.KIND_NOTE -> Value(f.label, f.source, null, true)
                // Champ libre : la valeur est celle saisie POUR CE GROUPE, pas celle d'une table.
                FicheModelStore.KIND_FREE -> {
                    val v = free[f.source]?.takeIf { it.isNotBlank() }
                    Value(f.label, f.source, v, v != null)
                }
                else -> {
                    val rows = f.table?.takeIf { it.isNotBlank() }
                        ?.let { hint -> SnDetect.tableOf(tables, hint)?.let { t -> rowsByTable[t.id] } }
                    val v = (if (rows != null) valueFromRows(rows, sn, f.source) else null)
                        ?: valueOf(client, f.source)
                        // Le SN choisi vaut même quand la machine est absente de la base : sans ce
                        // repli, une fiche « SN inconnu » n'affichait nulle part le numéro choisi.
                        ?: sn?.takeIf { f.source == "sn" && it.isNotBlank() }
                    Value(f.label, f.source, v, v != null)
                }
            }
        }
        val primary = out.firstOrNull { it.source == model.primary }
        return if (primary == null) out else listOf(primary) + out.filter { it !== primary }
    }

    /**
     * Valeur d'un champ appartenant à une AUTRE table : on retrouve la ligne qui porte le SN de
     * la fiche, puis on lit la colonne demandée. Aucune colonne n'est supposée s'appeler « sn » :
     * c'est la ligne qui CONTIENT la valeur qui est la bonne.
     */
    fun valueFromRows(rows: List<BaseRow>, sn: String?, field: String): String? {
        if (sn.isNullOrBlank()) return null
        val n = sn.trim()
        val row = rows.firstOrNull { r -> r.values.values.any { it.trim().equals(n, ignoreCase = true) } }
            ?: return null
        return row.values[field]?.takeIf { it.isNotBlank() }
    }

    /** Le champ principal est-il renseigné dans la base ? */
    fun primaryFound(model: FicheModelStore.Model, client: FicheMachine?): Boolean {
        val v = valueOf(client, model.primary)
        return v != null
    }
}
