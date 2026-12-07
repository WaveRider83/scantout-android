package com.ric.scantoutv5.wo

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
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

// ---------- Rendu ----------

private val tokenRe = Regex("\\{\\{\\s*([A-Za-z0-9_.\\-]+)\\s*\\}\\}")

private fun resolveRunText(text: String, mapping: Map<String, String>, values: Map<String, String>): List<Pair<String, Boolean>> {
    // retourne liste (texte, estJetonNonResolu)
    val out = mutableListOf<Pair<String, Boolean>>()
    var last = 0
    for (m in tokenRe.findAll(text)) {
        if (m.range.first > last) out += text.substring(last, m.range.first) to false
        val token = m.groupValues[1]
        val src = mapping[token].orEmpty()
        val v = if (src.isNotEmpty()) values[src] else null
        if (v.isNullOrBlank()) out += "{{$token}}" to true else out += v to false
        last = m.range.last + 1
    }
    if (last < text.length) out += text.substring(last) to false
    return out
}

/** Aperçu fidèle du document : même mise en page, jetons résolus via le mapping (identique à la génération). */
@Composable
fun DocPreview(
    context: Context,
    templateId: String,
    mapping: Map<String, String>,
    values: Map<String, String>,
    modifier: Modifier = Modifier,
) {
    val doc = remember(templateId) {
        val f = File(File(context.filesDir, "templates"), "$templateId.docx")
        if (f.isFile) DocPreviewParser.parse(f.readBytes()) else null
    }
    if (doc == null) {
        Text("Modèle illisible.", style = MaterialTheme.typography.bodySmall, modifier = modifier.padding(12.dp))
        return
    }
    var scale by remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    var offset by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var contentSize by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize(1, 1)) }
    var viewport by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize(1, 1)) }
    val clamp: (androidx.compose.ui.geometry.Offset, Float) -> androidx.compose.ui.geometry.Offset = { off, sc ->
        val maxX = kotlin.math.max(0f, contentSize.width * sc - viewport.width.toFloat())
        val maxY = kotlin.math.max(0f, contentSize.height * sc - viewport.height.toFloat())
        androidx.compose.ui.geometry.Offset(off.x.coerceIn(-maxX, 0f), off.y.coerceIn(-maxY, 0f))
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(540.dp)
            .background(Color(0xFF2B2B2B))
            .graphicsLayer { clip = true }
            .onGloballyPositioned { viewport = it.size }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                    val ratio = newScale / scale
                    offset = clamp(androidx.compose.ui.geometry.Offset(offset.x * ratio + pan.x, offset.y * ratio + pan.y), newScale)
                    scale = newScale
                }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = 1f; offset = androidx.compose.ui.geometry.Offset.Zero }) },
    ) {
        Box(
            Modifier
                .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y; transformOrigin = TransformOrigin(0f, 0f); clip = false }
                .onGloballyPositioned { contentSize = it.size }
                .padding(8.dp),
        ) {
            PvPage(doc, mapping, values)
        }
        Text(
            text = "Pincez pour zoomer · touchez 2× pour réinitialiser · ${"%.1f".format(scale)}×",
            color = Color(0xCCFFFFFF),
            fontSize = 11.sp,
            modifier = Modifier.align(Alignment.TopCenter).background(Color(0x66000000)).padding(horizontal = 10.dp, vertical = 3.dp).padding(top = 2.dp),
        )
    }
}

@Composable
private fun PvPage(doc: PvDoc, mapping: Map<String, String>, values: Map<String, String>) {
    val missingColor = Color(0xFFE07B00)
    val pageWDp = doc.pageWTwips / 9f
    val marginL = doc.marginTwips[3] / 9f
    val marginR = doc.marginTwips[1] / 9f
    val marginT = doc.marginTwips[0] / 9f
    val contentW = pageWDp - marginL - marginR

    // largeur réelle de l'écran : on met l'échelle pour que la page tienne en largeur
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val avail = maxWidth.value
        // Échelle minimale pour que le texte reste lisible (audit : lignes de 11 px illisibles)
        val scale = maxOf(avail / pageWDp, 1.15f)
        val s = { v: Float -> v * scale }
        Surface(
            color = Color.White,
            modifier = Modifier
                .width(maxWidth)
                .shadow(4.dp),
        ) {
            Column(Modifier.fillMaxWidth().padding(start = s(marginL).dp, end = s(marginR).dp, top = s(marginT).dp, bottom = s(doc.marginTwips[2] / 9f).dp)) {
                for (block in doc.blocks) {
                    when (block) {
                        is PvBlock.P -> PvParagraph(block.para, mapping, values, missingColor, scale)
                        is PvBlock.T -> PvTableRender(block.table, mapping, values, missingColor, scale, contentW * scale)
                    }
                }
            }
        }
    }
}

@Composable
private fun PvParagraph(p: PvPara, mapping: Map<String, String>, values: Map<String, String>, missingColor: Color, scale: Float) {
    if (p.runs.isEmpty()) {
        // paragraphe vide : espace vertical
        Box(Modifier.fillMaxWidth().padding(vertical = (p.beforePt + p.afterPt).dp * scale))
        return
    }
    val baseSize = (p.runs.maxOf { it.sizeHalfPt } / 2f)
    val lineH = baseSize * p.lineMultiple * 1.25f
    androidx.compose.foundation.layout.Column {
        androidx.compose.foundation.text.BasicText(
            text = buildAnnotated(p.runs, mapping, values, missingColor, scale),
            style = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontSize = (baseSize * scale).sp,
                lineHeight = (lineH * scale).sp,
                textAlign = p.align,
                color = Color(0xFF242424),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .let { m -> if (p.fill != null) m.background(Color(p.fill or 0xFF000000)) else m }
                .padding(top = p.beforePt.dp * scale, bottom = p.afterPt.dp * scale),
        )
    }
}

private fun buildAnnotated(runs: List<PvRun>, mapping: Map<String, String>, values: Map<String, String>, missingColor: Color, scale: Float): androidx.compose.ui.text.AnnotatedString {
    if (runs.any { it.text.contains("{{") }) {
    }
    val b = androidx.compose.ui.text.AnnotatedString.Builder()
    for (r in runs) {
        val baseColor = r.color?.let { Color(it or 0xFF000000) } ?: Color(0xFF242424)
        val sizeSp = (r.sizeHalfPt / 2f * scale).sp
        val weight = if (r.bold) FontWeight.Bold else FontWeight.Normal
        val style = if (r.italic) FontStyle.Italic else FontStyle.Normal
        val deco = if (r.underline) TextDecoration.Underline else null
        val parts = resolveRunText(r.text, mapping, values)
        for ((t, missing) in parts) {
            if (t.isEmpty()) continue
            b.pushStyle(androidx.compose.ui.text.SpanStyle(
                color = if (missing) missingColor else baseColor,
                fontWeight = if (missing) FontWeight.Bold else weight,
                fontStyle = style,
                textDecoration = deco,
                fontSize = sizeSp,
                fontFamily = FontFamily.SansSerif,
            ))
            b.append(t)
            b.pop()
        }
    }
    return b.toAnnotatedString()
}

@Composable
private fun PvTableRender(t: PvTable, mapping: Map<String, String>, values: Map<String, String>, missingColor: Color, scale: Float, totalWidthDp: Float) {
    val total = t.gridWidths.sum().coerceAtLeast(1)
    Column(Modifier.fillMaxWidth()) {
        for (row in t.rows) {
            Row(Modifier.fillMaxWidth()) {
                var ci = 0
                for (cell in row) {
                    val wUnits = t.gridWidths.getOrElse(ci) { total / row.size }
                    val wDp = totalWidthDp * (wUnits.toFloat() / total)
                    ci++
                    Box(
                        Modifier
                            .width(wDp.dp)
                            .background(cell.fill?.let { Color(it or 0xFF000000) } ?: Color.Transparent)
                            .border(BorderStroke(0.6.dp, Color(0xFF9E9E9E)))
                            .padding(horizontal = 4.dp * scale + 1.dp, vertical = 2.dp),
                        contentAlignment = if (cell.vCenter) Alignment.CenterStart else Alignment.TopStart,
                    ) {
                        Column {
                            for (para in cell.paras) PvParagraph(para, mapping, values, missingColor, scale)
                        }
                    }
                }
            }
        }
    }
}
