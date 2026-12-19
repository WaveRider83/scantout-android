package com.ric.scantoutv5.wo

/**
 * Quels fichiers l'import accepte, et que dire quand il refuse.
 *
 * Un `.xlsm` est un `.xlsx` avec macros : même archive OOXML, le lecteur le lit tel quel. Le `.xls`
 * (binaire d'avant 2007) et le `.ods` ne le sont pas. Un refus doit TOUJOURS nommer le fichier :
 * « aucun tableur sélectionné » sans nom laisse l'utilisateur devant un mur.
 */
object ImportNames {

    private val OK = listOf(".xlsx", ".xlsm", ".csv", ".tsv")

    fun supported(name: String): Boolean {
        val n = name.lowercase()
        return OK.any { n.endsWith(it) }
    }

    fun refusal(names: List<String>): String {
        val noms = names.filter { it.isNotBlank() }.joinToString(", ").take(80)
        return if (noms.isBlank()) "Aucun tableur sélectionné (.xlsx, .xlsm, .csv, .tsv)"
        else "« $noms » : format non supporté — enregistre en .xlsx ou .csv"
    }
}
