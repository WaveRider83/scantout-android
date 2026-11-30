package com.ric.scantoutv5.wo

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

/** Données d'un WO prêt à injecter dans le modèle. */
data class WoData(
    val technician: String,
    val matricule: String,
    val modele: String,
    val sn: String,
    val clientName: String,
    val address: String,
    val attention: String,
    val phone: String,
    val garantieLine: String,
    val warrantyStart: String,
    val warrantyEnd: String,
    val vat: String,
    val contrat: String,
    val callDate: String,
    val callTime: String,
    val down: String, // "0% down" ou "100% down"
    val desc: String,
)

/** TVA intracommunautaire française calculée depuis le SIREN (formule officielle). */
fun tvaFrFromSiren(sirenRaw: String): String? {
    val s = sirenRaw.filter { it.isDigit() }
    if (s.length != 9) return null
    val siren = s.toLong()
    val key = (12 + 3 * (siren % 97)) % 97
    return "FR%02d%s".format(key, s)
}

private const val RPR_BASE = "<w:rFonts w:ascii=\"Aptos Narrow\" w:hAnsi=\"Aptos Narrow\" w:cs=\"Aptos Narrow\"/>" +
    "<w:color w:val=\"000000\"/><w:sz w:val=\"24\"/><w:szCs w:val=\"24\"/>"

private fun rpr(bold: Boolean): String =
    "<w:rFonts w:ascii=\"Aptos Narrow\" w:hAnsi=\"Aptos Narrow\" w:cs=\"Aptos Narrow\"/>" +
        (if (bold) "<w:b/><w:bCs/>" else "") +
        "<w:color w:val=\"000000\"/><w:sz w:val=\"24\"/><w:szCs w:val=\"24\"/>"
private const val RPR = RPR_BASE

private fun esc(s: String): String = buildString(s.length + 16) {
    for (c in s) when (c) {
        '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;")
        '"' -> append("&quot;"); '\'' -> append("&apos;"); else -> append(c)
    }
}

/** Normalise pour comparaison de libellés (tolère ’/', espaces, casse). */
private fun norm(s: String): String =
    s.replace('’', '\'').replace(Regex("\\s+"), " ").trim().lowercase()

private fun unescapeXml(s: String): String = s
    .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
    .replace("&quot;", "\"").replace("&apos;", "'")

private fun stripTags(s: String): String = s.replace(Regex("<[^>]+>"), "")

private fun simpleParagraph(text: String, bold: Boolean = false): String =
    "<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"0\" w:line=\"300\" w:lineRule=\"auto\"/></w:pPr>" +
        "<w:r><w:rPr>" + rpr(bold) + "</w:rPr>" +
        "<w:t xml:space=\"preserve\">" + esc(text) + "</w:t></w:r></w:p>"

/** Reconstruit une cellule : conserve le tcPr d'origine, contenu remplacé. */
private fun replaceCell(originalTc: String, value: String): String {
    val tcPr = Regex("<w:tcPr>.*?</w:tcPr>", RegexOption.DOT_MATCHES_ALL).find(originalTc)?.value ?: ""
    val body = if (value.isEmpty())
        "<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/></w:pPr></w:p>"
    else
        "<w:p><w:pPr><w:spacing w:before=\"0\" w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/></w:pPr>" +
            "<w:r><w:rPr>$RPR</w:rPr><w:t xml:space=\"preserve\">" + esc(value) + "</w:t></w:r></w:p>"
    return "<w:tc>$tcPr$body</w:tc>"
}

private val tcRegex = Regex("<w:tc>.*?</w:tc>", RegexOption.DOT_MATCHES_ALL)

/**
 * Dans le document, repère la cellule dont le texte normalisé == [label] et remplace la cellule
 * SUIVANTE (valeur) par [value]. Remplace toutes les occurrences (tables CM + PM).
 */
private fun fillField(doc: String, label: String, value: String): String {
    val target = norm(label)
    val matches = tcRegex.findAll(doc).toList()
    val sb = StringBuilder()
    var last = 0
    var i = 0
    while (i < matches.size) {
        val cellText = norm(unescapeXml(stripTags(matches[i].value)))
        if (cellText == target) {
            val next = matches.getOrNull(i + 1)
            if (next == null) { i++; continue }
            sb.append(doc, last, next.range.first)
            sb.append(replaceCell(next.value, value))
            last = next.range.last + 1
            i += 2
        } else {
            i += 1
        }
    }
    if (last == 0) return doc // aucune correspondance : document inchangé (loggé par l'appelant via retour)
    sb.append(doc, last, doc.length)
    return sb.toString()
}

private fun signatureBlockXml(profile: WoProfile, cx: Long, cy: Long): String {
    fun p(text: String, bold: Boolean = false, before: Int = 60, sizeHalfPt: Int = 24): String =
        "<w:p><w:pPr><w:spacing w:before=\"$before\" w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/></w:pPr>" +
            "<w:r><w:rPr><w:rFonts w:ascii=\"Aptos Narrow\" w:hAnsi=\"Aptos Narrow\" w:cs=\"Aptos Narrow\"/>" +
            (if (bold) "<w:b/><w:bCs/>" else "") +
            "<w:color w:val=\"000000\"/><w:sz w:val=\"$sizeHalfPt\"/><w:szCs w:val=\"$sizeHalfPt\"/></w:rPr>" +
            "<w:t xml:space=\"preserve\">${esc(text)}</w:t></w:r></w:p>"
    return buildString {
        append(p("Signature", bold = false, before = 320, sizeHalfPt = 20))
        append(
            "<w:p><w:pPr><w:spacing w:before=\"60\" w:after=\"0\" w:line=\"240\" w:lineRule=\"auto\"/></w:pPr>" +
                "<w:r><w:drawing>" +
                "<wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">" +
                "<wp:extent cx=\"$cx\" cy=\"$cy\"/><wp:effectExtent l=\"0\" t=\"0\" r=\"0\" b=\"0\"/>" +
                "<wp:docPr id=\"1001\" name=\"Signature\"/>" +
                "<wp:cNvGraphicFramePr><a:graphicFrameLocks xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" noChangeAspect=\"1\"/></wp:cNvGraphicFramePr>" +
                "<a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">" +
                "<a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
                "<pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
                "<pic:nvPicPr><pic:cNvPr id=\"0\" name=\"signature.png\"/><pic:cNvPicPr/></pic:nvPicPr>" +
                "<pic:blipFill><a:blip r:embed=\"rIdWoSig\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
                "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr>" +
                "</pic:pic></a:graphicData></a:graphic></wp:inline>" +
                "</w:drawing></w:r></w:p>"
        )
        if (profile.name.isNotBlank()) append(p(profile.name, bold = true, before = 40, sizeHalfPt = 26))
        if (profile.role.isNotBlank()) append(p(profile.role, before = 0, sizeHalfPt = 22))
        if (profile.email.isNotBlank()) append(p(profile.email, before = 0, sizeHalfPt = 22))
        if (profile.matricule.isNotBlank()) append(p("Matricule : ${profile.matricule}", before = 0, sizeHalfPt = 22))
    }
}

private fun addRelationship(relsXml: String, id: String, type: String, target: String): String {
    val rel = "<Relationship Id=\"$id\" Type=\"$type\" Target=\"$target\"/>"
    return relsXml.replace("</Relationships>", "$rel</Relationships>")
}

private fun ensurePngContentType(xml: String): String {
    if (Regex("<Default[^>]*Extension=\"png\"", RegexOption.IGNORE_CASE).containsMatchIn(xml)) return xml
    return xml.replace("</Types>",
        "<Default Extension=\"png\" ContentType=\"image/png\"/></Types>")
}

/** Génère le docx WO à partir de assets/wo_template.docx. Retourne le fichier (cache/wo/). */
fun buildWoDoc(context: Context, data: WoData, outName: String, profile: WoProfile? = null): File {
    val entries = linkedMapOf<String, ByteArray>()
    context.assets.open("wo_template.docx").use { input ->
        ZipInputStream(input).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                entries[e.name] = zis.readBytes()
                e = zis.nextEntry
            }
        }
    }
    var doc = String(entries.getValue("word/document.xml"), Charsets.UTF_8)

    // En-tête libre avant le premier tableau (comme dans l'exemple WO_REBUFA_ELSA)
    val machineLine = listOf(data.modele.trim(), data.sn.trim()).filter { it.isNotEmpty() }
        .joinToString("   ")
    val descOneLine = data.desc.replace(Regex("\\s+"), " ").trim()
    val machineLineFull = if (descOneLine.isNotEmpty() && machineLine.isNotEmpty()) "$machineLine      $descOneLine" else machineLine.ifEmpty { descOneLine }
    val header = buildString {
        if (data.garantieLine.isNotBlank()) append(simpleParagraph(data.garantieLine.trim(), bold = true))
        if (data.clientName.isNotBlank()) append(simpleParagraph(data.clientName.trim()))
        if (data.attention.isNotBlank()) append(simpleParagraph(data.attention.trim()))
        if (data.address.isNotBlank()) append(simpleParagraph(data.address.trim()))
        if (data.phone.isNotBlank()) append(simpleParagraph(data.phone.trim()))
        if (machineLineFull.isNotBlank()) append(simpleParagraph(machineLineFull))
    }
    val tblIdx = doc.indexOf("<w:tbl>")
    if (tblIdx >= 0 && header.isNotEmpty()) {
        doc = doc.substring(0, tblIdx) + header + doc.substring(tblIdx)
    }

    val fields = listOf(
        "Nom du ou des techniciens en charge de l’intervention" to data.technician,
        "Matricule" to data.matricule,
        "Modèle" to data.modele,
        "SN" to data.sn,
        "Nom du client" to data.clientName,
        "Adresse (nouveau client)" to data.address,
        "Warranty start (nouveau client)" to data.warrantyStart,
        "Warranty End (nouveau client)" to data.warrantyEnd,
        "Numéro de TVA (nouveau client)" to data.vat,
        "Type de contrat (nouveau client)" to data.contrat,
        "Type de contrat (nouveau client ou changement du type de contrat)" to data.contrat,
        "Date de l’appel client" to data.callDate,
        "Heure d'appel client" to data.callTime,
        "100%down ou 0% down" to data.down,
        "descriptif de la panne" to data.desc.replace(Regex("\\s+"), " ").trim(),
    )
    for ((label, value) in fields) doc = fillField(doc, label, value)

    entries["word/document.xml"] = doc.toByteArray(Charsets.UTF_8)

    // --- Signature du profil (image PNG) ---
    if (profile != null) {
        val sig = WoProfiles.signatureFile(context, profile)
        if (sig != null) {
            val png = sig.readBytes()
            val bmp = android.graphics.BitmapFactory.decodeByteArray(png, 0, png.size)
            var cx = ((bmp?.width ?: 600) * 9525L).coerceAtMost(1_900_000L)
            var cy = if (bmp != null && bmp.width > 0) (cx * bmp.height / bmp.width) else (cx * 3 / 8)
            val sigBlock = signatureBlockXml(profile, cx, cy)
            var docStr = String(entries.getValue("word/document.xml"), Charsets.UTF_8)
            val sectIdx = docStr.lastIndexOf("<w:sectPr")
            docStr = if (sectIdx >= 0) docStr.substring(0, sectIdx) + sigBlock + docStr.substring(sectIdx)
                     else docStr.replace("</w:body>", sigBlock + "</w:body>")
            entries["word/document.xml"] = docStr.toByteArray(Charsets.UTF_8)
            entries["word/media/wo_signature.png"] = png
            val relsName = "word/_rels/document.xml.rels"
            val rels = String(entries.getValue(relsName), Charsets.UTF_8)
            entries[relsName] = addRelationship(rels, "rIdWoSig",
                "http://schemas.openxmlformats.org/officeDocument/2006/relationships/image",
                "media/wo_signature.png").toByteArray(Charsets.UTF_8)
            val ctName = "[Content_Types].xml"
            entries[ctName] = ensurePngContentType(String(entries.getValue(ctName), Charsets.UTF_8)).toByteArray(Charsets.UTF_8)
        }
    }

    val outDir = File(context.cacheDir, "wo").apply { mkdirs() }
    val out = File(outDir, outName)
    ZipOutputStream(FileOutputStream(out)).use { zos ->
        for ((name, bytes) in entries) {
            zos.putNextEntry(ZipEntry(name))
            zos.write(bytes)
            zos.closeEntry()
        }
    }
    return out
}
