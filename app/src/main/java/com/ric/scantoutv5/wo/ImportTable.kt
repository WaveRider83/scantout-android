package com.ric.scantoutv5.wo

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/** Champs canoniques reconnus lors de l'import d'un tableur clients/machines. */
enum class WoField(val label: String) {
    NONE("— Ignorer —"),
    NAME("Nom du client"),
    ADDRESS("Adresse"),
    CP("Code postal"),
    CITY("Ville"),
    PHONE("Téléphone"),
    VAT("N° TVA"),
    SIREN("SIREN"),
    SIRET("SIRET"),
    WSTART("Warranty start"),
    WEND("Warranty end"),
    MODELE("Modèle / machine"),
    SN("SN / série"),
    CONTRACT("Type de contrat"),
    TECH("Technicien"),
    ATTENTION("À l'attention de");

    companion object { fun byName(s: String) = entries.firstOrNull { it.name == s } ?: NONE }
}

data class ImportPreview(
    val headers: List<String>,
    val rows: List<List<String>>,   // jusqu'aux 50 premières lignes de données
    val suggested: Map<Int, String>,
    val signature: String,
    val totalRows: Int,
)

/** Lecture de fichiers .xlsx / .csv sans dépendance lourde. */
object ImportTable {

    // ---------- CSV ----------
    fun readCsv(text: String): List<List<String>> {
        val first = text.lineSequence().firstOrNull() ?: return emptyList()
        val sep = listOf(';', '\t', ',', '|').maxByOrNull { ch -> first.count { it == ch } } ?: ','
        val rows = mutableListOf<List<String>>()
        val field = StringBuilder(); val row = mutableListOf<String>(); var inQuotes = false
        var i = 0
        fun push() { row.add(field.toString().trim()); field.clear() }
        fun pushRow() { push(); rows.add(row.toList()); row.clear() }
        while (i < text.length) {
            val c = text[i]
            when {
                inQuotes && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { field.append('"'); i++ }
                c == '"' -> inQuotes = !inQuotes
                c == sep && !inQuotes -> push()
                (c == '\n' || c == '\r') && !inQuotes -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    if (field.isNotEmpty() || row.isNotEmpty()) pushRow()
                }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) pushRow()
        return rows.filter { r -> r.any { it.isNotBlank() } }
    }

    // ---------- XLSX ----------
    private fun colIndex(cellRef: String): Int {
        var n = 0
        for (c in cellRef) if (c in 'A'..'Z') n = n * 26 + (c - 'A' + 1) else break
        return (n - 1).coerceAtLeast(0)
    }

    private val DATE_BUILTIN = setOf(14, 15, 16, 17, 18, 19, 20, 21, 22, 27, 28, 29, 30, 31, 32, 33, 34, 45, 46, 47, 50, 51, 52, 53, 54, 55, 56, 57, 58)

    /** Toutes les feuilles du classeur : nom → lignes. */
    fun readXlsxSheets(input: InputStream): List<Pair<String, List<List<String>>>> {
        val tmp = File.createTempFile("wo_import", ".xlsx").apply {
            outputStream().use { out -> input.copyTo(out) }
        }
        try {
            ZipFile(tmp).use { zip ->
                val dbf = DocumentBuilderFactory.newInstance().apply {
                    // Android n'implémente pas toutes les features (secure-processing lève une
                    // ParserConfigurationException) : best-effort, l'essentiel étant de ne pas
                    // expanser les entités.
                    isExpandEntityReferences = false
                    isNamespaceAware = false
                    runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                    runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                    runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                }
                fun parse(name: String) = zip.getEntry(name)?.let { entry ->
                    zip.getInputStream(entry).use { dbf.newDocumentBuilder().parse(it) }
                }

                // shared strings
                val strings = mutableListOf<String>()
                parse("xl/sharedStrings.xml")?.let { doc ->
                    val si = doc.getElementsByTagName("si")
                    for (i in 0 until si.length) {
                        val nodes = (si.item(i) as org.w3c.dom.Element).getElementsByTagName("t")
                        strings.add(buildString { for (j in 0 until nodes.length) append(nodes.item(j).textContent) })
                    }
                }
                // workbook : date1904 + liste des feuilles (nom + rid)
                var date1904 = false
                val sheetDefs = mutableListOf<Pair<String, String>>() // name -> rid
                val wb = parse("xl/workbook.xml")
                if (wb != null) {
                    val pr = wb.getElementsByTagName("workbookPr")
                    if (pr.length > 0) date1904 = (pr.item(0) as org.w3c.dom.Element).getAttribute("date1904") == "true"
                    val sheets = wb.getElementsByTagName("sheet")
                    for (i in 0 until sheets.length) {
                        val el = sheets.item(i) as org.w3c.dom.Element
                        val name = el.getAttribute("name").ifBlank { "Feuille ${i + 1}" }
                        var rid = el.getAttribute("r:id")
                        if (rid.isBlank()) rid = el.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id")
                        sheetDefs.add(name to rid)
                    }
                }
                val relMap = mutableMapOf<String, String>()
                parse("xl/_rels/workbook.xml.rels")?.let { rels ->
                    val relNodes = rels.getElementsByTagName("Relationship")
                    for (i in 0 until relNodes.length) {
                        val el = relNodes.item(i) as org.w3c.dom.Element
                        relMap[el.getAttribute("Id")] = "xl/" + el.getAttribute("Target").removePrefix("/")
                    }
                }
                if (sheetDefs.isEmpty()) sheetDefs.add("Feuille 1" to "xl/worksheets/sheet1.xml")

                // styles : indices dont le format est une date
                val dateStyles = mutableSetOf<Int>()
                parse("xl/styles.xml")?.let { doc ->
                    val custom = mutableMapOf<Int, String>()
                    val numFmts = doc.getElementsByTagName("numFmt")
                    for (i in 0 until numFmts.length) {
                        val el = numFmts.item(i) as org.w3c.dom.Element
                        el.getAttribute("numFmtId").toIntOrNull()?.let { custom[it] = el.getAttribute("formatCode") }
                    }
                    val cellXfs = doc.getElementsByTagName("cellXfs")
                    if (cellXfs.length > 0) {
                        val xfs = (cellXfs.item(0) as org.w3c.dom.Element).getElementsByTagName("xf")
                        for (i in 0 until xfs.length) {
                            val id = (xfs.item(i) as org.w3c.dom.Element).getAttribute("numFmtId").toIntOrNull() ?: continue
                            val isDate = id in DATE_BUILTIN || (custom[id]?.let { Regex("[ymdhHsS]").containsMatchIn(it) } == true)
                            if (isDate) dateStyles.add(i)
                        }
                    }
                }

                val epoch1900 = if (date1904) 24107L else 25569L
                val out = mutableListOf<Pair<String, List<List<String>>>>()
                for ((sheetName, rid) in sheetDefs) {
                    val target = relMap[rid] ?: rid
                    val sheet = parse(target) ?: continue
                    val rows = sheet.getElementsByTagName("row")
                    val sheetRows = mutableListOf<List<String>>()
                    for (r in 0 until rows.length) {
                        val rowEl = rows.item(r) as org.w3c.dom.Element
                        val cells = mutableMapOf<Int, String>()
                        val cellNodes = rowEl.getElementsByTagName("c")
                        for (c in 0 until cellNodes.length) {
                            val cell = cellNodes.item(c) as org.w3c.dom.Element
                            val idx = colIndex(cell.getAttribute("r"))
                            val type = cell.getAttribute("t")
                            val style = cell.getAttribute("s").toIntOrNull()
                            fun childText(tag: String): String {
                                val nl = cell.getElementsByTagName(tag)
                                return if (nl.length > 0) nl.item(0).textContent else ""
                            }
                            val v = when (type) {
                                "s" -> childText("v").toIntOrNull()?.let { strings.getOrNull(it) ?: "" } ?: ""
                                "inlineStr" -> childText("t")
                                "b" -> childText("v")
                                "str" -> childText("v")
                                else -> {
                                    val raw = childText("v")
                                    if (raw.isNotEmpty() && style != null && style in dateStyles) {
                                        val serial = raw.toDoubleOrNull()
                                        if (serial != null) {
                                            val ms = ((serial - epoch1900) * 86400000.0).toLong()
                                            java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.FRANCE).format(java.util.Date(ms))
                                        } else raw
                                    } else raw
                                }
                            }
                            cells[idx] = v.orEmpty().trim()
                        }
                        if (cells.isEmpty()) { sheetRows.add(emptyList()); continue }
                        val width = (cells.keys.maxOrNull() ?: 0) + 1
                        sheetRows.add((0 until width).map { cells[it] ?: "" })
                    }
                    out.add(sheetName to sheetRows.filter { it.any { cell -> cell.isNotBlank() } })
                }
                return out
            }
        } finally {
            tmp.delete()
        }
    }

    fun readXlsx(input: InputStream): List<List<String>> =
        readXlsxSheets(input).firstOrNull()?.second ?: emptyList()

    // ---------- Détection de colonnes ----------
    private fun normHeader(s: String): String {
        val folded = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return folded.replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    private val SYNONYMS: Map<WoField, List<String>> = mapOf(
        WoField.NAME to listOf("nom du client", "client", "raison sociale", "societe", "societe cliente", "nom", "company", "customer", "compagnie", "client final"),
        WoField.ADDRESS to listOf("adresse", "adresse client", "adresse complete", "adresse postale", "adresse de facturation", "adresse d'intervention", "address", "rue"),
        WoField.CP to listOf("code postal", "cp", "postal code", "zip", "cp facturation"),
        WoField.CITY to listOf("ville", "commune", "city", "localite"),
        WoField.PHONE to listOf("telephone", "tel", "mobile", "portable", "phone", "fixe", "tel port", "gsm"),
        WoField.VAT to listOf("tva", "tva intracommunautaire", "n tva", "numero de tva", "tva intra", "vat", "vat number", "tva intracom"),
        WoField.SIREN to listOf("siren", "numero siren", "n siren", "siren client"),
        WoField.SIRET to listOf("siret", "numero siret", "n siret", "siret siege"),
        WoField.WSTART to listOf("warranty start", "debut de garantie", "debut garantie", "date debut garantie", "garantie debut", "garantie depuis", "debut garantie installation"),
        WoField.WEND to listOf("warranty end", "fin de garantie", "fin garantie", "date fin garantie", "garantie jusqu", "garantie jusqu'au", "fin de garantie", "garantie expiration"),
        WoField.MODELE to listOf("modele", "model", "modele machine", "machine", "type machine", "designation", "appareil", "product", "produit"),
        WoField.SN to listOf("sn", "s n", "serial", "serial number", "serie", "numero de serie", "n de serie", "sn machine", "numero serie", "serial no"),
        WoField.CONTRACT to listOf("type de contrat", "contrat", "contract", "type contrat", "contract type", "contrat de maintenance"),
        WoField.TECH to listOf("technicien", "techniciens", "technicien intervenant", "intervenant", "operateur", "intervenant maintenance"),
        WoField.ATTENTION to listOf("attention", "a l'attention de", "contact", "contact client", "interlocuteur", "nom du contact"),
    )

    private fun headerScore(header: String, field: WoField): Int {
        val h = normHeader(header)
        if (h.isEmpty()) return 0
        var best = 0
        for (syn in SYNONYMS[field].orEmpty()) {
            val s = normHeader(syn)
            best = maxOf(best, when {
                h == s -> 100
                h.startsWith(s) || s.startsWith(h) -> 70
                h.contains(s) || s.contains(h) -> 45
                else -> 0
            })
        }
        // bonus SN : valeurs typiques de numéro de série
        return best
    }

    private fun snValueBonus(samples: List<String>): Int {
        if (samples.isEmpty()) return 0
        val good = samples.take(20).count {
            val t = it.trim()
            t.length in 6..22 && t.count { c -> c.isLetterOrDigit() } >= t.length - 1 &&
                t.any { c -> c.isDigit() } && t.any { c -> c.isLetter() }
        }
        return if (good * 2 >= samples.take(20).size) 40 else 0
    }

    fun detectHeaderRow(rows: List<List<String>>): Int {
        var best = 0; var bestScore = -1
        rows.take(10).forEachIndexed { idx, row ->
            val nonEmpty = row.count { it.isNotBlank() }
            val textish = row.count { it.isNotBlank() && it.any { c -> c.isLetter() } }
            val score = nonEmpty * 2 + textish
            if (nonEmpty >= 2 && score > bestScore) { bestScore = score; best = idx }
        }
        return best
    }

    fun analyze(rows: List<List<String>>): ImportPreview {
        if (rows.isEmpty()) return ImportPreview(emptyList(), emptyList(), emptyMap(), signature(emptyList()), 0)
        val headerIdx = detectHeaderRow(rows)
        val headers = rows[headerIdx].map { it.trim() }
        val data = rows.drop(headerIdx + 1).filter { r -> r.any { it.isNotBlank() } }
        val width = rows.maxOf { it.size }
        val headerFull = (0 until width).map { headers.getOrElse(it) { "" } }

        // score global champ x colonne
        val scores = mutableListOf<Triple<Int, WoField, Int>>() // col, field, score
        for (c in 0 until width) {
            val samples = data.take(20).map { it.getOrElse(c) { "" } }.filter { it.isNotBlank() }
            for (f in WoField.entries) {
                if (f == WoField.NONE) continue
                var s = headerScore(headerFull[c], f)
                if (f == WoField.SN && samples.isNotEmpty() && s > 0) s += snValueBonus(samples)
                if (s >= 45) scores.add(Triple(c, f, s))
            }
        }
        // assignation gloutonne sans conflit
        val usedCols = mutableSetOf<Int>(); val usedFields = mutableSetOf<WoField>()
        val mapping = mutableMapOf<Int, String>()
        for ((col, field, _) in scores.sortedByDescending { it.third }) {
            if (col in usedCols || field in usedFields) continue
            mapping[col] = field.name; usedCols.add(col); usedFields.add(field)
        }
        return ImportPreview(
            headers = headerFull,
            rows = data.take(50),
            suggested = mapping,
            signature = signature(headerFull),
            totalRows = data.size
        )
    }

    fun signature(headers: List<String>): String {
        val norm = headers.joinToString("|") { normHeader(it) }
        val md = MessageDigest.getInstance("SHA-256").digest(norm.toByteArray())
        return md.take(12).joinToString("") { "%02x".format(it) }
    }

    /** Applique un mapping colonne→champ à toutes les lignes. */
    fun toClients(rows: List<List<String>>, headerRowIndex: Int, mapping: Map<Int, String>): List<FicheMachine> {
        fun col(row: List<String>, f: WoField): String =
            mapping.entries.firstOrNull { WoField.byName(it.value) == f }?.let { (idx, _) -> row.getOrElse(idx) { "" }.trim() } ?: ""
        val customCols = mapping.entries.filter { MappingKeys.isCustom(it.value) }
        return rows.drop(headerRowIndex + 1)
            .filter { r -> r.any { it.isNotBlank() } }
            .map { r ->
                val addr = buildString {
                    val a = col(r, WoField.ADDRESS); val cp = col(r, WoField.CP); val city = col(r, WoField.CITY)
                    if (a.isNotBlank()) append(a).append(' ')
                    if (cp.isNotBlank() || city.isNotBlank()) append(listOf(cp, city).filter { it.isNotBlank() }.joinToString(" "))
                }.trim()
                val extra = customCols.mapNotNull { (idx, key) ->
                    val v = r.getOrElse(idx) { "" }.trim()
                    if (v.isBlank()) null else MappingKeys.customId(key) to v
                }.toMap()
                FicheMachine(
                    name = col(r, WoField.NAME),
                    address = addr,
                    phone = col(r, WoField.PHONE),
                    attention = col(r, WoField.ATTENTION),
                    vat = col(r, WoField.VAT),
                    siren = col(r, WoField.SIREN),
                    siret = col(r, WoField.SIRET),
                    contract = col(r, WoField.CONTRACT),
                    modele = col(r, WoField.MODELE),
                    sn = col(r, WoField.SN),
                    wStart = col(r, WoField.WSTART),
                    wEnd = col(r, WoField.WEND),
                    extra = extra,
                )
            }
    }

}

/** Profils de correspondance par signature de fichier (imports répétés en 1 tap). */
data class ImportProfile(
    val signature: String,
    val savedAt: Long,
    val headers: List<String>?,
    val mapping: Map<Int, String>,
)

/** Mappings mémorisés (format de fichier -> colonnes->champs). Ancien format : {sig: {col: field}} ; nouveau : {sig: {map:{...}, headers:[...], savedAt:ts}}. Tous deux lisibles. */
object ImportProfiles {
    private const val FILE = "wo_import_profiles.json"
    private fun file(ctx: Context) = File(ctx.filesDir, FILE)
    private const val MAX = 50

    private fun isNewFormat(o: org.json.JSONObject): Boolean = o.has("map")

    private fun parseEntry(signature: String, o: org.json.JSONObject): ImportProfile {
        return if (isNewFormat(o)) {
            val m = o.getJSONObject("map")
            val mapping = buildMap { for (k in m.keys()) put(k.toInt(), m.getString(k)) }
            val headers = o.optJSONArray("headers")?.let { a -> (0 until a.length()).map { a.getString(it) } }
            ImportProfile(signature, o.optLong("savedAt", 0L), headers, mapping)
        } else {
            val mapping = buildMap { for (k in o.keys()) put(k.toInt(), o.getString(k)) }
            ImportProfile(signature, 0L, null, mapping)
        }
    }

    private fun readRoot(ctx: Context): org.json.JSONObject =
        runCatching { org.json.JSONObject(file(ctx).readText()) }.getOrElse { org.json.JSONObject() }

    fun load(ctx: Context, signature: String): Map<Int, String>? = runCatching {
        val o = readRoot(ctx).optJSONObject(signature) ?: return null
        parseEntry(signature, o).mapping
    }.getOrNull()

    fun listAll(ctx: Context): List<ImportProfile> = runCatching {
        val root = readRoot(ctx)
        root.keys().asSequence().mapNotNull { sig ->
            runCatching { parseEntry(sig, root.getJSONObject(sig)) }.getOrNull()
        }.sortedByDescending { it.savedAt }.toList()
    }.getOrElse { emptyList() }

    fun save(ctx: Context, signature: String, mapping: Map<Int, String>, headers: List<String>? = null) {
        val root = readRoot(ctx)
        val old = root.optJSONObject(signature)
        val obj = org.json.JSONObject()
        val m = org.json.JSONObject()
        mapping.forEach { (k, v) -> m.put(k.toString(), v) }
        obj.put("map", m)
        val hdrs = headers ?: old?.optJSONArray("headers")
        if (hdrs != null) obj.put("headers", hdrs)
        obj.put("savedAt", System.currentTimeMillis())
        root.put(signature, obj)
        trim(root)
        file(ctx).writeText(root.toString())
    }

    fun update(ctx: Context, signature: String, mapping: Map<Int, String>) = save(ctx, signature, mapping, null)

    fun delete(ctx: Context, signature: String) {
        val root = readRoot(ctx)
        root.remove(signature)
        file(ctx).writeText(root.toString())
    }

    private fun trim(root: org.json.JSONObject) {
        val keys = root.keys().asSequence().toList()
        if (keys.size <= MAX) return
        val entries = keys.mapNotNull { k -> runCatching { k to (root.getJSONObject(k).optLong("savedAt", 0L)) }.getOrNull() }
        entries.sortedBy { it.second }.take(entries.size - MAX).forEach { root.remove(it.first) }
    }
}
