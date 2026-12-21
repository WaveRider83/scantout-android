package com.ric.scantoutv5.wo

import androidx.compose.ui.text.style.TextAlign
import java.util.zip.ZipInputStream
import kotlin.math.max

/** Aperçu fidèle d'un .docx : page, marges, tableaux, couleurs, tailles, alignements —
 *  les jetons {{token}} sont résolus via le mapping du modèle, comme à la génération. */

data class PvRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val sizeHalfPt: Int = 22,
    val color: Long? = null, // 0xRRGGBB, null = défaut
)

data class PvPara(
    val runs: List<PvRun>,
    val align: TextAlign = TextAlign.Start,
    val beforePt: Float = 0f,
    val afterPt: Float = 0f,
    val lineMultiple: Float = 1f,
    val fill: Long? = null,
)

data class PvCell(val paras: List<PvPara>, val fill: Long? = null, val vCenter: Boolean = true)

data class PvTable(
    val gridWidths: List<Int>, // twips
    val rows: List<List<PvCell>>,
    val indentTwips: Int = 0,
)

sealed class PvBlock {
    data class P(val para: PvPara) : PvBlock()
    data class T(val table: PvTable) : PvBlock()
}

data class PvDoc(
    val blocks: List<PvBlock>,
    val pageWTwips: Int,
    val pageHTwips: Int,
    val marginTwips: IntArray, // top, right, bottom, left
)

object DocPreviewParser {

    private fun unescape(s: String) = s
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&amp;", "&")

    private val paraRe = Regex("<w:p\\b[^>]*?/>|<w:p\\b[^>]*>.*?</w:p>", RegexOption.DOT_MATCHES_ALL)
    private val tableRe = Regex("<w:tbl\\b[^>]*?/>|<w:tbl\\b[^>]*>.*?</w:tbl>", RegexOption.DOT_MATCHES_ALL)

    private fun attr(xml: String, name: String): String? =
        Regex("""$name="([^"]*)"""").find(xml)?.groupValues?.get(1)

    private fun parseColor(v: String?): Long? {
        if (v == null) return null
        val h = v.trim().removePrefix("#")
        if (h.length != 6) return null
        return h.toLongOrNull(16)
    }

    private fun parseRuns(pXml: String): List<PvRun> {
        val out = mutableListOf<PvRun>()
        val runRe = Regex("<w:r\\b[^>]*?/>|<w:r\\b[^>]*>.*?</w:r>", RegexOption.DOT_MATCHES_ALL)
        for (m in runRe.findAll(pXml)) {
            val r = m.value
            if (r.contains("<w:delText")) continue
            val rpr = Regex("<w:rPr>.*?</w:rPr>", RegexOption.DOT_MATCHES_ALL).find(r)?.value ?: ""
            fun flag(tag: String): Boolean {
                val m2 = Regex("<w:$tag(\\s[^>]*)?/?>").find(rpr) ?: return false
                val v = attr(m2.value, "w:val") ?: return true
                return !(v == "0" || v == "false" || v == "off" || v == "none")
            }
            val underline = run {
                val m2 = Regex("<w:u(\\s[^>]*)?/>").find(rpr) ?: return@run false
                val v = attr(m2.value, "w:val") ?: "single"
                v != "none" && v != "0"
            }
            val size = Regex("""<w:sz(?:\s[^>]*)?w:val="(\d+)"""").find(rpr)?.groupValues?.get(1)?.toIntOrNull() ?: 22
            val color = parseColor(attr(rpr, "w:val")?.let {
                // w:color w:val="..." : cible le bon attribut en cherchant le tag complet
                Regex("""<w:color[^>]*w:val="([^"]+)"""").find(rpr)?.groupValues?.get(1)
            } ?: Regex("""<w:color[^>]*w:val="([^"]+)"""").find(rpr)?.groupValues?.get(1))
            val sb = StringBuilder()
            var i = 0
            while (true) {
                val tIdx = r.indexOf("<w:t", i)
                val brIdx = r.indexOf("<w:br", i)
                val tabIdx = r.indexOf("<w:tab", i)
                val next = listOf(tIdx, brIdx, tabIdx).filter { it >= 0 }.minOrNull() ?: break
                when (next) {
                    tIdx -> {
                        val gt = r.indexOf('>', tIdx)
                        if (gt < 0) break
                        if (r.getOrNull(gt - 1) == '/') { i = gt + 1; continue }
                        val end = r.indexOf("</w:t>", gt); if (end < 0) break
                        sb.append(unescape(r.substring(gt + 1, end))); i = end + 6
                    }
                    brIdx -> { sb.append('\n'); val gt = r.indexOf('>', brIdx); i = if (gt < 0) brIdx + 5 else gt + 1 }
                    else -> { sb.append('\t'); i = tabIdx + 6 }
                }
            }
            if (sb.isNotEmpty() || r.contains("<w:br")) {
                out += PvRun(sb.toString(), flag("b"), flag("i"), underline, size, color)
            }
        }
        return out
    }

    private fun parsePara(pXml: String): PvPara {
        val ppr = Regex("<w:pPr>.*?</w:pPr>", RegexOption.DOT_MATCHES_ALL).find(pXml)?.value ?: ""
        val jcVal = Regex("""<w:jc[^>]*w:val="([^"]+)"""").find(ppr)?.groupValues?.get(1) ?: "left"
        val align = when (jcVal) {
            "center" -> TextAlign.Center
            "right", "end" -> TextAlign.End
            "both", "distribute" -> TextAlign.Justify
            else -> TextAlign.Start
        }
        fun twip(name: String): Float =
            Regex("""<w:spacing[^>]*w:$name="(\d+)"""").find(ppr)?.groupValues?.get(1)?.toFloatOrNull()?.let { it / 20f } ?: 0f
        val lineRaw = Regex("""<w:spacing[^>]*w:line="(\d+)"""").find(ppr)?.groupValues?.get(1)?.toIntOrNull() ?: 240
        val lineRule = Regex("""<w:spacing[^>]*w:lineRule="([^"]+)"""").find(ppr)?.groupValues?.get(1) ?: "auto"
        val lineMultiple = if (lineRule == "auto") lineRaw / 240f else max(lineRaw / 240f, 1f)
        val fill = parseColor(Regex("""<w:shd[^>]*w:fill="([^"]+)"""").find(ppr)?.groupValues?.get(1))?.takeUnless { it == 0xFFFFFFL }
        var runs = parseRuns(pXml)
        if (ppr.contains("<w:numPr>")) {
            runs = listOf(PvRun("•  ", sizeHalfPt = runs.maxOfOrNull { it.sizeHalfPt } ?: 22)) + runs
        }
        return PvPara(runs, align, twip("before"), twip("after"), lineMultiple, fill)
    }

    fun parse(bytes: ByteArray): PvDoc? {
        var xml: String? = null
        try {
            ZipInputStream(bytes.inputStream()).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (e.name == "word/document.xml") { xml = zis.readBytes().toString(Charsets.UTF_8); break }
                    e = zis.nextEntry
                }
            }
        } catch (_: Exception) { return null }
        val doc = xml ?: return null

        val sect = Regex("<w:sectPr.*?</w:sectPr>", RegexOption.DOT_MATCHES_ALL).find(doc)?.value ?: ""
        val pageW = Regex("""<w:pgSz[^>]*w:w="(\d+)"""").find(sect)?.groupValues?.get(1)?.toIntOrNull() ?: 11906
        val pageH = Regex("""<w:pgSz[^>]*w:h="(\d+)"""").find(sect)?.groupValues?.get(1)?.toIntOrNull() ?: 16838
        val mTop = Regex("""<w:pgMar[^>]*w:top="(\d+)"""").find(sect)?.groupValues?.get(1)?.toIntOrNull() ?: 1440
        val mRight = Regex("""<w:pgMar[^>]*w:right="(\d+)"""").find(sect)?.groupValues?.get(1)?.toIntOrNull() ?: 1440
        val mBottom = Regex("""<w:pgMar[^>]*w:bottom="(\d+)"""").find(sect)?.groupValues?.get(1)?.toIntOrNull() ?: 1440
        val mLeft = Regex("""<w:pgMar[^>]*w:left="(\d+)"""").find(sect)?.groupValues?.get(1)?.toIntOrNull() ?: 1440

        val bodyMatch = Regex("<w:body>(.*)</w:body>", RegexOption.DOT_MATCHES_ALL).find(doc) ?: return null
        val body = bodyMatch.groupValues[1]

        val blocks = mutableListOf<PvBlock>()
        var i = 0
        while (i < body.length) {
            val rest = body.substring(i)
            val tRel = tableRe.find(rest)?.range?.first
            val pRel = paraRe.find(rest)?.range?.first
            when {
                tRel == null && pRel == null -> break
                tRel != null && (pRel == null || tRel < pRel) -> {
                    val tblXml = tableRe.find(rest)!!.value
                    blocks += PvBlock.T(parseTable(tblXml))
                    i += tRel + tblXml.length
                }
                else -> {
                    val paraXml = paraRe.find(rest)!!.value
                    blocks += PvBlock.P(parsePara(paraXml))
                    i += pRel!! + paraXml.length
                }
            }
        }
        return PvDoc(blocks, pageW, pageH, intArrayOf(mTop, mRight, mBottom, mLeft))
    }

    private fun parseTable(tblXml: String): PvTable {
        val cols = Regex("""<w:gridCol[^>]*w:w="(\d+)"""").findAll(tblXml).map { it.groupValues[1].toInt() }.toList()
        val indent = Regex("""<w:tblInd[^>]*w:w="(\d+)"""").find(tblXml)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val rows = mutableListOf<List<PvCell>>()
        val rowRe = Regex("<w:tr\\b[^>]*?/>|<w:tr\\b[^>]*>.*?</w:tr>", RegexOption.DOT_MATCHES_ALL)
        for (rm in rowRe.findAll(tblXml)) {
            val rowXml = rm.value
            val cells = mutableListOf<PvCell>()
            val tcRe = Regex("<w:tc\\b[^>]*?/>|<w:tc\\b[^>]*>.*?</w:tc>", RegexOption.DOT_MATCHES_ALL)
            for (cm in tcRe.findAll(rowXml)) {
                val tcXml = cm.value
                val fill = parseColor(Regex("""<w:shd[^>]*w:fill="([^"]+)"""").find(tcXml)?.groupValues?.get(1))?.takeUnless { it == 0xFFFFFFL }
                val vAlign = Regex("""<w:vAlign[^>]*w:val="([^"]+)"""").find(tcXml)?.groupValues?.get(1) != "bottom"
                val paras = paraRe.findAll(tcXml).map { parsePara(it.value) }.toList().ifEmpty { listOf(PvPara(emptyList())) }
                cells += PvCell(paras, fill, vAlign)
            }
            if (cells.isNotEmpty()) rows += cells
        }
        return PvTable(cols, rows, indent)
    }
}
