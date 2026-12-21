package com.ric.scantoutv5

import com.ric.scantoutv5.wo.BaseRow

/**
 * Clés de persistance du champ lié (« Rechercher par ») dans `Settings.ficheLookupField`.
 *
 * - Fiche capture : l'id du groupe de la capture s'il existe, sinon le nom de fichier — forme
 *   HISTORIQUE, à ne pas changer (les choix déjà enregistrés doivent rester relus).
 * - Fiche groupe : préfixe `grp:` devant l'id du groupe, pour que la fiche groupe et la fiche
 *   capture d'un même groupe ne se volent pas leur choix.
 */
object FicheLookupKeys {
    const val GROUPE_PREFIXE = "grp:"

    fun groupe(groupId: String): String = GROUPE_PREFIXE + groupId

    fun capture(groupId: String?, fileName: String): String =
        groupId?.takeIf { it.isNotBlank() } ?: fileName
}

/**
 * Recherche d'un enregistrement de la base par un champ lié au modèle de fiche capture
 * (SN par défaut, Customer, GTIN, Model(MES)…). Pur et testable en JVM.
 */
object FicheLookup {

    /** Comparaison : casse, accents et espaces indifférents. */
    fun normalize(s: String): String = Texte.fold(s)

    /**
     * Première ligne dont la colonne [source] vaut [value] (comparaison normalisée).
     * Renvoie null si la valeur est vide, la colonne absente ou aucune ligne ne correspond.
     */
    fun find(rows: List<BaseRow>, source: String, value: String): BaseRow? {
        val v = normalize(value)
        if (v.isEmpty() || source.isBlank()) return null
        return rows.firstOrNull { r -> normalize(r.values[source].orEmpty()) == v }
    }

    private fun fieldKey(field: String): String =
        normalize(field).replace(Regex("[^a-z0-9]+"), "_").trim('_')

    private fun isGtin(k: String): Boolean =
        k in setOf("gtin", "ean", "code_barre", "codebarre", "code_produit", "code_produits") || k.contains("gtin")

    private fun isSn(k: String): Boolean =
        k == "sn" || k == "serial" || k == "serial_number" || k.startsWith("sn_") || k.endsWith("_sn")

    private fun isWo(k: String): Boolean =
        k == "wo" || k.startsWith("wo_") || k.endsWith("_wo") || k.contains("work_order") ||
            k == "num_intervention" || k == "ref" || k == "reference" || k == "ref_externe" || k.endsWith("_ref")

    private val GTIN_RE = Regex("""(?<!\d)(?:\d{8}|\d{12}|\d{13}|\d{14})(?!\d)""")
    private val SN_TOKEN_RE = Regex("""[A-Za-z0-9][A-Za-z0-9._/-]{3,39}""")
    private val WO_RE = Regex(
        """(?<![A-Z0-9])WO\s?[A-Z]{2}\s*[-_–—]?\s*\d{6,}(?![A-Z0-9])""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Valeurs candidates pour le champ [field] (source du champ lié), tirées du texte OCR de la
     * capture ([ocrText]) et des valeurs du groupe ([groupValues] : SN du groupe, champs de la
     * fiche capture, fiche NDF, nom du groupe, champs libres).
     *
     * Extraction selon le champ : GTIN = suites de 8/12/13/14 chiffres ; SN = jetons contenant au
     * moins un chiffre (le filtre « existe dans la base » fait le tri ensuite) ; WO = références
     * WOFR (`WOFR-00012345`, `WOFR_00012345`…) ; autres champs = valeurs du groupe telles
     * quelles. Doublons éliminés casse/accents/espaces normalisés, ordre d'apparition conservé.
     */
    fun candidates(ocrText: String?, groupValues: List<String>, field: String): List<String> {
        val key = fieldKey(field)
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        fun add(raw: String?) {
            val t = raw?.trim().orEmpty()
            if (t.isEmpty()) return
            val n = normalize(t)
            if (n.isEmpty() || !seen.add(n)) return
            out.add(t)
        }
        fun extractGtin(s: String) = GTIN_RE.findAll(s).forEach { add(it.value) }
        fun extractSn(s: String) = SN_TOKEN_RE.findAll(s).forEach { m ->
            val t = m.value.trimEnd('.', '-', '/', '_')
            if (t.length >= 4 && t.any { it.isDigit() }) add(t)
        }
        fun extractWo(s: String) = WO_RE.findAll(s).forEach { add(WoReport.normaliserWo(it.value)) }

        when {
            isGtin(key) -> {
                groupValues.forEach { extractGtin(it) }
                ocrText?.let { extractGtin(it) }
            }
            isSn(key) -> {
                groupValues.forEach { v ->
                    val t = v.trim()
                    if (t.isNotEmpty() && t.none { it.isWhitespace() } && t.any { it.isDigit() }) add(t)
                    else extractSn(t)
                }
                ocrText?.let { extractSn(it) }
            }
            isWo(key) -> {
                groupValues.forEach { v ->
                    val t = v.trim()
                    if (WO_RE.matches(t)) add(WoReport.normaliserWo(t)) else extractWo(t)
                }
                ocrText?.let { extractWo(it) }
            }
            else -> groupValues.forEach { add(it) }
        }
        return out
    }
}
