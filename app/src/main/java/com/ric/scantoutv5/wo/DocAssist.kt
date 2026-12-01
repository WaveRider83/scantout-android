package com.ric.scantoutv5.wo

import android.content.Context
import android.net.Uri
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/** Cible d'application d'une valeur détectée dans un document. */
enum class DocTarget { SN, SIREN, PHONE, ADDRESS, DATE, FREE_TEXT, TECHNICIAN, REF, VAT }

data class DocCandidate(val label: String, val value: String, val target: DocTarget)

data class DocAssistResult(val fileName: String, val preview: String, val candidates: List<DocCandidate>)

/**
 * Extraction de texte assistée depuis un document utilisateur (txt, md, log, csv, docx, xlsx…).
 * 100 % local : rien n'est envoyé nulle part. Sert à détecter des valeurs (SN, SIRET, téléphone,
 * adresse…) pour pré-remplir le WO en un tap.
 */
object DocAssist {

    fun analyze(context: Context, uri: Uri): DocAssistResult? {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        if (bytes.isEmpty()) return null
        val displayName = try {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (e: Exception) { null }
        val name = displayName ?: uri.lastPathSegment?.substringAfterLast('/') ?: "document"
        val lower = name.lowercase()
        if (lower.endsWith(".xls") || lower.endsWith(".ods")) {
            return DocAssistResult(name, "(format $lower non supporté — enregistrez en .xlsx ou .csv)", emptyList())
        }
        val tabular = flattenTabular(bytes, lower)
        val text = if (tabular != null) tabular else extractText(bytes)
        if (text == null) return null
        val cleaned = text.replace(' ', ' ').replace(Regex("[ \\t]+"), " ").trim()
        if (cleaned.length < 8) return DocAssistResult(name, "(aucun texte exploitable dans ce fichier)", emptyList())
        return DocAssistResult(name, cleaned.take(400), candidates(cleaned))
    }

    /** Aplatit un CSV/XLSX (cellules → espaces, lignes → sauts de ligne) pour l'analyse. */
    private fun flattenTabular(bytes: ByteArray, lowerName: String): String? {
        return try {
            val rows: List<List<String>> = when {
                lowerName.endsWith(".csv") || lowerName.endsWith(".tsv") ->
                    ImportTable.readCsv(decodeText(bytes))
                lowerName.endsWith(".xlsx") ->
                    ImportTable.readXlsx(ByteArrayInputStream(bytes))
                else -> return null
            }
            rows.filter { r -> r.any { it.isNotBlank() } }
                .joinToString("\n") { r -> r.joinToString("\t") { c -> c.trim() } }
                .ifBlank { null }
        } catch (e: Exception) {
            null
        }
    }

    private fun extractText(bytes: ByteArray): String? {
        val isZip = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        if (isZip) return extractZipText(bytes)
        return decodeText(bytes)
    }

    private fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
            decoder.onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            decoder.onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (e: Exception) {
            String(bytes, Charsets.ISO_8859_1)
        }
    }

    private fun xmlToText(xml: String): String =
        xml.replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'")
            .replace(Regex("\\s+"), " ")

    private fun extractZipText(bytes: ByteArray): String? {
        val parts = mutableListOf<String>()
        var isSpreadsheet = false
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
                var entry = zin.nextEntry
                val buf = ByteArray(64 * 1024)
                while (entry != null) {
                    val n = entry.name
                    val wanted = n == "word/document.xml" ||
                        n == "xl/sharedStrings.xml" ||
                        (n.startsWith("xl/worksheets/") && n.endsWith(".xml"))
                    if (wanted) {
                        if (n.startsWith("xl/")) isSpreadsheet = true
                        val out = StringBuilder()
                        var read: Int
                        while (zin.read(buf).also { read = it } != -1) out.append(String(buf, 0, read, Charsets.UTF_8))
                        parts += xmlToText(out.toString())
                    }
                    zin.closeEntry()
                    entry = zin.nextEntry
                }
            }
        } catch (e: Exception) {
            return null
        }
        val joined = parts.joinToString("\n").trim()
        if (joined.isBlank() && isSpreadsheet) return "(classeur détecté — utilisez « Importer un tableau » pour charger les lignes)"
        return joined.ifBlank { null }
    }

    private val reVat = Regex("""\bFR\s?[0-9A-Za-z]{2}\s?(?:\d[\s.]?){9}\b""", RegexOption.IGNORE_CASE)
    private val reSirenSiret = Regex("""\b(?:\d[ .]?){8}\d(?:[ .]?\d{5})?\b""")
    private val rePhone = Regex("""(?:(?:\+|00)33|0)\s?[1-9](?:[\s.\-]?\d{2}){4}\b""")
    private val reEmail = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val reDate = Regex("""\b\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}\b""")
    private val reToken = Regex("""[A-Za-z0-9][A-Za-z0-9._/\-]{5,}""")
    private val reRef = Regex("""\b[A-Z]{2,5}-[\d ]{5,12}\b""")
    private val reEngineer = Regex("""(?:nom de l[’']ing[ée]nieur|ing[ée]nieur|technicien(?:\s*\(s\))?|intervenant|op[ée]rateur)[^A-Za-zÀ-ÿ0-9]{0,12}([A-ZÀ-Ý][A-Za-zÀ-ÿ.'\-]{1,30}(?:\s+[A-Za-zÀ-ÿ.'\-]{1,30})?)""", RegexOption.IGNORE_CASE)
    private val reMsDate = Regex("""date[^:\n]{0,40}?(?:m\s*/\s*s|maintenance|intervention)[^:\n]{0,10}:?\s*(\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4})""", RegexOption.IGNORE_CASE)
    private val reSnLabel = Regex("""(?:n[°o.]?\s*(?:de\s+)?s[ée]rie|s\s*/\s*n|serial(?:\s*number)?)[^A-Za-z0-9]{0,12}((?=[A-Za-z0-9./\-]{4,})[A-Za-z0-9./\-]*\d[A-Za-z0-9./\-]*)""", RegexOption.IGNORE_CASE)
    private val reCpVille = Regex("""\b(\d{5})\s+([A-Za-zÀ-ÿ][A-Za-zÀ-ÿ' .\-]{2,40})""")

    private fun normDigits(s: String) = s.filter { it.isDigit() }

    fun candidates(text: String): List<DocCandidate> {
        val out = mutableListOf<DocCandidate>()
        val seen = HashSet<String>()
        fun add(label: String, value: String, target: DocTarget) {
            val key = "$target|$value"
            if (seen.add(key)) out += DocCandidate(label, value, target)
        }

        reVat.findAll(text).take(3).forEach { m ->
            add("TVA ${m.value.uppercase().replace(" ", "")}", m.value.uppercase().replace(" ", ""), DocTarget.VAT)
        }
        val siretSeen = mutableListOf<String>()
        reSirenSiret.findAll(text).forEach { m ->
            val d = normDigits(m.value)
            when (d.length) {
                9 -> { siretSeen += d; add("SIREN $d", d, DocTarget.SIREN) }
                14 -> { siretSeen += d; add("SIRET $d", d, DocTarget.SIREN) }
            }
        }
        rePhone.findAll(text).take(3).forEach { m ->
            add("Tél ${m.value.trim()}", m.value.trim(), DocTarget.PHONE)
        }
        // Extraction par étiquettes (rapports de maintenance remplis)
        reEngineer.findAll(text).take(3).forEach { m ->
            val name = m.groupValues[1].trim().replace(Regex("\\s+"), " ")
            if (name.length >= 3) add("Ingénieur : $name", name, DocTarget.TECHNICIAN)
        }
        reMsDate.findAll(text).take(2).forEach { m ->
            add("Date M/S : ${m.groupValues[1]}", m.groupValues[1], DocTarget.DATE)
        }
        reRef.findAll(text).take(3).forEach { m ->
            val v = m.value.replace(" ", "")
            add("Réf. $v", v, DocTarget.REF)
        }
        reSnLabel.findAll(text).take(3).forEach { m ->
            add("SN (étiquette) ${m.groupValues[1]}", m.groupValues[1], DocTarget.SN)
        }
        text.lines().forEach { line ->
            val l = line.trim()
            if (l.length in 12..90 && reCpVille.containsMatchIn(l) && l.any(Char::isLetter)) {
                add("Adresse : " + l.take(46), l, DocTarget.ADDRESS)
            }
        }
        reDate.findAll(text).take(3).forEach { m ->
            add("Date ${m.value}", m.value, DocTarget.DATE)
        }
        val fiscalDigits = (reVat.findAll(text).flatMap { reSirenSiret.findAll(it.value) }.map { normDigits(it.value) } +
            reVat.findAll(text).map { normDigits(it.value) } +
            reVat.findAll(text).map { normDigits(it.value).takeLast(9) }).filter { it.isNotBlank() }.toSet() + siretSeen
        reToken.findAll(text).forEach { m ->
            val t = m.value.trim('.', '-', '/', '_')
            val hasLetter = t.any(Char::isLetter)
            val hasDigit = t.any(Char::isDigit)
            val digits = normDigits(t)
            if (hasLetter && hasDigit && t.length >= 6 && !reDate.matches(t) && !t.matches(Regex("[A-Za-z]{2,5}-[\\d ]{4,}"))) {
                val low = t.lowercase()
                val isFiscalNoise = fiscalDigits.any { fd -> digits.length >= 9 && (digits == fd || digits.endsWith(fd) || fd.endsWith(digits)) }
                if (!low.contains('@') && !isFiscalNoise) add("SN $t", t, DocTarget.SN)
            }
        }
        if (text.length > 40) add("Texte : " + text.take(46).replace("\n", " ").trim() + "…", text.take(300).trim(), DocTarget.FREE_TEXT)

        // Cap par cible pour ne pas noyer l'écran
        return out.groupBy { it.target }.flatMap { (_, v) -> v.take(4) }
    }
}
