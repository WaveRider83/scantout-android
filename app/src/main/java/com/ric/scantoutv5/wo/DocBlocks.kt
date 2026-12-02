package com.ric.scantoutv5.wo

import android.content.Context
import java.io.File
import java.io.StringReader
import java.util.zip.ZipInputStream

/** Un paragraphe du document avec son index GLOBAL (identique à DocParagraphs.list / replaceText). */
data class DocPara(val index: Int, val text: String, val bold: Boolean, val sizeHalfPt: Int)

/** Bloc de document : paragraphe seul, ou tableau (lignes → cellules → paragraphes). */
sealed class DocBlock {
    data class P(val p: DocPara) : DocBlock()
    data class T(val rows: List<List<List<DocPara>>>) : DocBlock()
}

/**
 * Découpe les text parts du .docx (document + headers/footers) en blocs paragraphes/tableaux.
 * La numérotation globale des paragraphes est identique à DocParagraphs.list / replaceText :
 * même ordre de parcours (parts en ordre zip, paragraphes en ordre document, cellules incluses).
 */
object DocBlocks {
    private val partRegex = Regex("word/(document|header\\d*|footer\\d*)\\.xml")

    private fun isTextPart(name: String): Boolean {
        if (!name.startsWith("word/") || !name.endsWith(".xml")) return false
        val core = name.removePrefix("word/").removeSuffix(".xml")
        if (core == "document") return true
        if (core.startsWith("header") || core.startsWith("footer")) {
            val digits = core.substring(6)
            return digits.isNotEmpty() && digits.all { it.isDigit() }
        }
        return false
    }

    private fun xmlUnescape(s: String) = s
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&amp;", "&")

    private fun paraText(pXml: String): String {
        val sb = StringBuilder()
        var i = 0
        while (true) {
            val s = pXml.indexOf("<w:t", i)
            if (s < 0) break
            val gt = pXml.indexOf('>', s)
            if (gt < 0) break
            val next = pXml.getOrNull(s + 4)
            if (next != '>' && next != ' ' && next != '/') { i = s + 4; continue }
            if (pXml[gt - 1] == '/') { i = gt + 1; continue }
            val end = pXml.indexOf("</w:t>", gt)
            if (end < 0) break
            sb.append(xmlUnescape(pXml.substring(gt + 1, end)))
            i = end + 6
        }
        return sb.toString()
    }

    private fun paraStyle(pXml: String): Pair<Boolean, Int> {
        val bold = Regex("<w:b(\\s|/|>)").containsMatchIn(pXml) || pXml.contains("<w:pStyle w:val=\"Heading")
        val sz = Regex("""<w:sz w:val="(\d+)"""").find(pXml)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return bold to sz
    }

    /** Prochain <w:p…> avec frontière valide. Retourne (début, fin) ou null. */
    private fun nextPara(xml: String, from: Int): Pair<Int, Int>? {
        var i = from
        while (true) {
            val s = xml.indexOf("<w:p", i)
            if (s < 0) return null
            val c = xml.getOrNull(s + 4)
            if (c != ' ' && c != '>' && c != '/') { i = s + 4; continue }
            val gt = xml.indexOf('>', s)
            if (gt < 0) return null
            if (xml[gt - 1] == '/') return s to gt + 1
            val end = xml.indexOf("</w:p>", gt)
            if (end < 0) return null
            return s to end + 6
        }
    }

    private fun nextTable(xml: String, from: Int): Pair<Int, Int>? {
        val s = xml.indexOf("<w:tbl", from)
        if (s < 0) return null
        val c = xml.getOrNull(s + 6)
        if (c != '>' && c != ' ') return nextTable(xml, s + 6)
        val end = xml.indexOf("</w:tbl>", s)
        if (end < 0) return null
        return s to end + "</w:tbl>".length
    }

    fun structure(ctx: Context, id: String): List<DocBlock> {
        val bytes = File(File(ctx.filesDir, "templates"), "$id.docx").takeIf { it.isFile }?.readBytes()
            ?: return emptyList()
        val out = mutableListOf<DocBlock>()
        var idx = 0

        fun para(pXml: String): DocPara {
            val (b, sz) = paraStyle(pXml)
            return DocPara(idx++, paraText(pXml), b, sz)
        }

        fun emitParas(xml: String, from: Int, to: Int, sink: (DocPara) -> Unit) {
            var i = from
            while (true) {
                val p = nextPara(xml, i) ?: break
                if (p.first >= to) break
                sink(para(xml.substring(p.first, p.second)))
                i = p.second
            }
        }

        fun parseTable(tbl: String): DocBlock.T {
            val rows = mutableListOf<List<List<DocPara>>>()
            var ri = 0
            while (true) {
                val rs = tbl.indexOf("<w:tr", ri)
                if (rs < 0) break
                val rc = tbl.getOrNull(rs + 5)
                if (rc != '>' && rc != ' ' && rc != '/') { ri = rs + 5; continue }
                if (rc == '/') { val gt = tbl.indexOf('>', rs); if (gt < 0) break; ri = gt + 1; continue }
                val re = tbl.indexOf("</w:tr>", rs)
                val rowEnd = if (re < 0) tbl.length else re + "</w:tr>".length
                val rowXml = tbl.substring(rs, rowEnd)
                // cellules
                val cells = mutableListOf<List<DocPara>>()
                var ci = 0
                while (true) {
                    val cs = rowXml.indexOf("<w:tc", ci)
                    if (cs < 0) break
                    val cc = rowXml.getOrNull(cs + 5)
                    if (cc != '>' && cc != ' ' && cc != '/') { ci = cs + 5; continue }
                    if (cc == '/') { val gt = rowXml.indexOf('>', cs); if (gt < 0) break; cells.add(emptyList()); ci = gt + 1; continue }
                    val ce = rowXml.indexOf("</w:tc>", cs)
                    val cellEnd = if (ce < 0) rowXml.length else ce + "</w:tc>".length
                    val cellXml = rowXml.substring(cs, cellEnd)
                    val paras = mutableListOf<DocPara>()
                    emitParas(cellXml, 0, cellXml.length) { paras.add(it) }
                    cells.add(paras)
                    ci = cellEnd
                }
                if (cells.isNotEmpty()) rows.add(cells)
                ri = rowEnd
            }
            return DocBlock.T(rows)
        }

        try {
            ZipInputStream(bytes.inputStream()).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (isTextPart(e.name)) {
                        val xml = zis.readBytes().toString(Charsets.UTF_8)
                        var i = 0
                        while (true) {
                            val p = nextPara(xml, i)
                            val t = nextTable(xml, i)
                            when {
                                p == null && t == null -> break
                                t != null && (p == null || t.first < p.first) -> {
                                    emitParas(xml, i, t.first) { out += DocBlock.P(it) }
                                    out += parseTable(xml.substring(t.first, t.second))
                                    i = t.second
                                }
                                else -> {
                                    out += DocBlock.P(para(xml.substring(p!!.first, p.second)))
                                    i = p.second
                                }
                            }
                        }
                    }
                    e = zis.nextEntry
                }
            }
        } catch (_: Exception) {
        }
        return out
    }
}
