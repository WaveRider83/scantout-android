@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.ric.scantoutv5

import com.ric.scantoutv5.theme.Rayons

import com.ric.scantoutv5.theme.Couleur

import android.graphics.BitmapFactory
import android.content.ClipData
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Deselect
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.HighlightAlt
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PostAdd
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Rotate90DegreesCw
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.ViewColumn
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import androidx.compose.ui.state.ToggleableState
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext as LCtx
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.ric.scantoutv5.receipt.NotesCapture
import com.ric.scantoutv5.receipt.TicketChamp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun ocrTextOf(context: android.content.Context, f: File): String? =
    OcrSelectionStore.textOf(context, f.name)

private fun groupsShareText(context: android.content.Context, sections: List<ShareSection>?): String =
    sections.orEmpty().filter { it.title != null }.joinToString("\n\n") { sec ->
        buildString {
            append("=== "); append(sec.title); append(" ===")
            if (!sec.notes.isNullOrBlank()) { append("\nNotes : "); append(sec.notes) }
            append("\n"); append("${sec.files.size} capture(s)")
        }
    }

private fun sharePlainText(context: android.content.Context, files: List<File>, sections: List<ShareSection>? = null): String {
    // Notes dynamiques de TOUTES les captures en une seule lecture (clé = nom de fichier).
    val notes = runCatching { CaptureNotes.loadAll(context) }.getOrDefault(emptyMap())
    fun noteOf(f: File): String? = NotesCapture.texte(notes[f.name].orEmpty())
    // Fiche de la capture : modèle « fiche capture » du groupe parent (SN du groupe).
    val allGroups = runCatching { GroupsStore.list(context) }.getOrDefault(emptyList())
    fun ficheOf(f: File): String = allGroups.firstOrNull { g -> g.pages.contains(f.name) }
        ?.let { g -> ficheCaptureLines(context, g.id, SnLinkStore.snOf(context, g.id)) }
        .orEmpty()
        .joinToString("\n") { (k, v) -> "$k : $v" }
    fun block(f: File): String = buildString {
        append("— ").append(f.name).append(" —\n")
        ficheOf(f).takeIf { it.isNotBlank() }?.let { append(it).append("\n") }
        append(ocrTextOf(context, f)?.trim()?.takeIf { it.isNotEmpty() } ?: "(pas d'OCR)")
        noteOf(f)?.let { append("\nNotes :\n").append(it) }
    }
    if (sections != null) {
        return sections.joinToString("\n\n") { sec ->
            buildString {
                sec.title?.let { append("=== ").append(it).append(" ===\n") }
                sec.notes?.takeIf { it.isNotBlank() }?.let { append("Notes : ").append(it).append("\n") }
                // Fiche du groupe : champs du modèle remplis depuis la base, avant les captures.
                ficheGroupLines(context, sec.groupId, sec.sn).forEach { (k, v) ->
                    append(k).append(" : ").append(v).append("\n")
                }
                sec.files.forEachIndexed { i, f -> if (i > 0) append("\n\n"); append(block(f)) }
            }.trimEnd()
        }
    }
    return files.joinToString("\n\n") { block(it) }
}

internal suspend fun ocrCaptureFile(context: android.content.Context, f: File): Boolean = withContext(Dispatchers.Default) {
    runCatching {
        // Une sélection déjà validée (même vide) n'est jamais réécrite par un OCR automatique.
        if (OcrSelectionStore.estAnalysee(context, f.name)) return@runCatching false
        // Mesure du coût réel : décodage/réduction de l'image d'un côté, reconnaissance ML Kit de
        // l'autre. Sans ce partage, la latence « la fiche met 4 s à arriver » ne peut pas être
        // attribuée, et toute optimisation serait une devinette.
        val t0 = System.currentTimeMillis()
        val rot = OcrSelectionStore.loadRotation(context, f.name)
        val bmp = loadRotatedBitmap(context, f, 1600, rot) ?: return@runCatching false
        val tDecode = System.currentTimeMillis() - t0
        val zones = OcrEngine.recognize(bmp, Settings.barcodesEnabled(context))
        val tOcr = System.currentTimeMillis() - t0 - tDecode
        android.util.Log.i("OcrLatency", "decode=${tDecode}ms ocr=${tOcr}ms total=${System.currentTimeMillis() - t0}ms w=${bmp.width} h=${bmp.height}")
        val text = zones.joinToString("\n") { it.text }.trim()
        if (text.isBlank()) return@runCatching false
        // Écriture atomique conditionnelle : si l'utilisateur a désélectionné des zones pendant
        // l'OCR, sa sélection validée prime et ce résultat est ignoré.
        OcrSelectionStore.saveOcrResult(context, f.name, zones.map { it.text }, text)
    }.getOrElse { e -> android.util.Log.w("ShareOcr", "OCR échoué pour ${f.name}", e); false }
}

/**
 * Post-traitement d'une capture IMPORTÉE (image ou page de PDF), même rituel que la caméra :
 * compression auto éventuelle et, quand la détection auto est active, OCR + classification sur
 * le scope applicatif (pausé hors premier plan par [ForegroundGate]). À appeler APRÈS
 * l'assignation au groupe éventuel : l'analyse peut renommer la capture, et [GroupsStore.addPage]
 * déclenche déjà l'analyse NDF d'un groupe NDF (les pages d'un groupe NDF sont ignorées ici).
 */
internal fun postImportProcessing(context: android.content.Context, files: List<File>) {
    if (files.isEmpty()) return
    val appCtx = context.applicationContext
    files.forEach { f ->
        if (Settings.autoCompress(appCtx)) {
            BackgroundWork.submit("import-compress") { CapturesStore.ensureCompressed(appCtx, f) }
        }
    }
    if (Settings.docDetectMode(appCtx) == Settings.DOC_DETECT_OFF) return
    NdfAuto.detectionScope.launch {
        ForegroundGate.awaitResume("ndf")
        val t0 = System.currentTimeMillis()
        BackgroundWork.begin("ndf")
        try {
            files.forEach { f ->
                if (f.isFile && !GroupsStore.captureEstNdf(appCtx, f.name) &&
                    !OcrSelectionStore.estAnalysee(appCtx, f.name)
                ) {
                    runCatching { NdfAuto.analyserCapture(appCtx, f) }
                        .onFailure { android.util.Log.w("ScantoutImport", "OCR import échoué pour ${f.name}", it) }
                }
            }
        } finally {
            BackgroundWork.end("ndf", System.currentTimeMillis() - t0)
        }
    }
}

// OCR à la volée pour les captures sans texte, avant génération PDF/partage.
private suspend fun analyzeMissingOcr(context: android.content.Context, files: List<File>, onProgress: (Int, Int) -> Unit) {
    // « Sans OCR » = jamais analysée : une capture dont l'utilisateur a tout désélectionné porte
    // la trace d'analyse et ne doit pas être ré-OCRisée (elle ré-sélectionnerait toutes les zones).
    val todo = files.filter { !OcrSelectionStore.estAnalysee(context, it.name) }
    if (todo.isEmpty()) return
    withContext(Dispatchers.Default) {
        todo.forEachIndexed { i, f ->
            withContext(Dispatchers.Main) { onProgress(i + 1, todo.size) }
            ocrCaptureFile(context, f)
        }
    }
}

// PDF : une page par capture, image au-dessus du texte OCR.
private fun sanitizeFileName(raw: String): String {
    val cleaned = raw.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .replace(Regex("\\s+"), "_").trim('_').take(60)
    return cleaned.ifBlank { "captures_ocr" }
}

private val snToken = Regex("[A-Za-z0-9][A-Za-z0-9._/-]{2,18}[A-Za-z0-9]")



// Noms de groupes concernés par la sélection, par nombre de fichiers décroissants (ou groupIds explicites).
private fun groupNameSuggestions(context: android.content.Context, files: List<File>, groupIds: List<String> = emptyList()): List<String> {
    val groups = GroupsStore.list(context)
    val byId = groups.associateBy { it.id }
    val names = LinkedHashSet<String>()
    if (groupIds.isNotEmpty()) {
        groupIds.mapNotNull { byId[it]?.name?.trim() }.filter { it.isNotEmpty() }.forEach { names.add(it) }
    } else {
        val counts = HashMap<String, Int>()
        files.forEach { f -> GroupsStore.groupsOf(context, f.name).forEach { g -> counts[g.id] = (counts[g.id] ?: 0) + 1 } }
        counts.entries.sortedByDescending { it.value }.forEach { (id, _) -> byId[id]?.name?.trim()?.takeIf { it.isNotEmpty() }?.let(names::add) }
    }
    return names.toList()
}

internal data class ShareSection(
    val title: String?,
    val notes: String?,
    val files: List<File>,
    /** Groupe d'origine : c'est lui qui porte le SN et les champs du modèle de fiche. */
    val groupId: String? = null,
    val sn: String? = null,
)

/**
 * Champs de la fiche du GROUPE, remplis depuis la base (modèle groupe + valeurs saisies).
 * Le SN est exclu : le bandeau du groupe l'affiche déjà.
 */
internal fun ficheGroupLines(
    context: android.content.Context, groupId: String?, sn: String?,
): List<Pair<String, String>> = ficheLines(context, groupId, sn, FicheModelStore.DEFAULT_GROUP_ID)

/** Champs de la fiche de CAPTURE (modèle capture), mêmes valeurs de base. */
internal fun ficheCaptureLines(
    context: android.content.Context, groupId: String?, sn: String?,
): List<Pair<String, String>> = ficheLines(context, groupId, sn, FicheModelStore.DEFAULT_CAPTURE_ID)

private fun ficheLines(
    context: android.content.Context, groupId: String?, sn: String?, modelId: String,
): List<Pair<String, String>> {
    if (groupId == null) return emptyList()
    val model = FicheModelStore.byId(context, modelId) ?: return emptyList()
    val client = sn?.let { runCatching { com.ric.scantoutv5.wo.FichesMachines.findBySn(context, it) }.getOrNull() }
    val free = FicheFreeValues.of(context, groupId)
    return FicheExport.valuesFor(context, model, sn, client, free)
        .filter { it.source != "sn" && it.text != null }
        .map { it.label to it.text.orEmpty() }
}

// Sections par groupe (ordre arborescence) ; null si la sélection ne couvre qu'un seul groupe.
private fun buildShareSections(context: android.content.Context, files: List<File>, extraGroupIds: List<String> = emptyList()): List<ShareSection> {
    val groups = GroupsStore.list(context)
    val byId = groups.associateBy { it.id }
    val byParent = groups.groupBy { it.parentId }
    val ordered = mutableListOf<Pair<CaptureGroup, List<File>>>()
    val used = mutableSetOf<String>()
    fun pathOf(g: CaptureGroup): String {
        val parts = mutableListOf<String>()
        var cur: CaptureGroup? = g
        var guard = 0
        while (cur != null && guard++ < 10) { parts.add(0, cur.name); cur = cur.parentId?.let { byId[it] } }
        return parts.joinToString(" / ")
    }
    fun dfs(g: CaptureGroup) {
        val member = files.filter { it.name in g.pages && it.name !in used }
        if (member.isNotEmpty()) { member.forEach { used.add(it.name) }; ordered.add(g to member) }
        byParent[g.id]?.forEach { dfs(it) }
    }
    byParent[null]?.forEach { dfs(it) }
    val rest = files.filter { it.name !in used }
    val sections = ordered.map { (g, fs) ->
        ShareSection(
            pathOf(g), g.notes.trim().takeIf { it.isNotBlank() }, fs,
            groupId = g.id, sn = SnLinkStore.snOf(context, g.id),
        )
    }.toMutableList()
    if (rest.isNotEmpty()) sections.add(ShareSection("Sans groupe", null, rest))
    // groupes sélectionnés sans aucune page (ex. groupe vide) : page de garde dédiée
    val emittedIds = ordered.map { it.first.id }.toSet()
    for (gid in extraGroupIds) {
        if (gid in emittedIds) continue
        val g = byId[gid] ?: continue
        sections.add(
            ShareSection(
                pathOf(g), g.notes.trim().takeIf { it.isNotBlank() }, emptyList(),
                groupId = g.id, sn = SnLinkStore.snOf(context, g.id),
            )
        )
    }
    return sections
}

// Scope applicatif pour les tâches lancées depuis un dialogue qui va se fermer
private val appShareScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

private enum class PdfLayout(val key: String, val cols: Int, val rows: Int) {
    GRID_2X1("2x1", 2, 1),
    GRID_2X2("2x2", 2, 2),
    GRID_2X3("2x3", 2, 3),
    FULL_PAGE("1", 1, 1);
    val perPage: Int get() = cols * rows
    companion object {
        fun fromKey(k: String?): PdfLayout = values().firstOrNull { it.key == k } ?: GRID_2X2
    }
}

/**
 * Style HTML effectif : **automatique**, sans préférence utilisateur (décision Ric 21/12/2026 —
 * « si ndf le partage html se fait au bon format automatiquement ») : rendu « ndf » dès que la
 * sélection contient une fiche NDF ou une capture d'un groupe NDF, sinon « capture ».
 */
internal fun resolveShareHtmlStyle(ndfPresent: Boolean): String = if (ndfPresent) "ndf" else "capture"

private fun buildSharePdf(context: android.content.Context, files: List<File>, baseName: String, sections: List<ShareSection>? = null, layout: PdfLayout = PdfLayout.GRID_2X2, qualityMaxDim: Int = 1280, images: ImageSet = ImageSet.ORIGINALES): File? = runCatching {
    val doc = android.graphics.pdf.PdfDocument()
    // recadrages mémorisés, lus une seule fois pour tout le document
    // Recadrages effectifs (NDF 7b) : `#crop` manuel, sinon quad `#quad` de la détection —
    // lecture unique du store.
    val crops = OcrSelectionStore.loadAllEffectiveCrops(context)
    // notes dynamiques des captures, lues une seule fois pour tout le document
    val notesCaptures = runCatching { CaptureNotes.loadAll(context) }.getOrDefault(emptyMap())
    val pageW = PdfKit.PAGE_W; val pageH = PdfKit.PAGE_H; val margin = PdfKit.MARGIN
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    val bandPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(24, 28, 38) }
    val bandPaint2 = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(32, 37, 50) }
    val accentPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(0, 229, 255) }
    val bandKicker = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; isFakeBoldText = true; color = android.graphics.Color.rgb(0, 229, 255); letterSpacing = 0.22f }
    val bandAncestor = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f; isFakeBoldText = true; color = android.graphics.Color.rgb(150, 160, 180) }
    val bandTitle = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 22f; isFakeBoldText = true; color = android.graphics.Color.WHITE }
    val bandSub = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = android.graphics.Color.rgb(180, 188, 205) }
    val bandNotes = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = android.graphics.Color.rgb(226, 232, 244) }
    val linePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(0, 229, 255); strokeWidth = 2.5f }
    val footPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f; color = android.graphics.Color.rgb(140, 146, 160) }
    val borderPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 1.5f; color = android.graphics.Color.rgb(205, 212, 224) }

    var page: android.graphics.pdf.PdfDocument.Page? = null
    var canvas: android.graphics.Canvas? = null
    var pageNum = 0
    fun freshPage() {
        pageNum += 1
        page = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
        canvas = page!!.canvas
    }
    var skipFooter = false
    fun finishPage() {
        page?.let { p ->
            if (!skipFooter) {
                val c = p.canvas
                c.drawRect(margin, (pageH - 26).toFloat(), pageW - margin, (pageH - 25.2f), linePaint.apply { strokeWidth = 0.8f; color = android.graphics.Color.rgb(215, 220, 230) })
                c.drawText(baseName.take(60), margin, pageH - 12f, footPaint)
                val label = "page $pageNum"
                c.drawText(label, pageW - margin - footPaint.measureText(label), pageH - 12f, footPaint)
            }
            skipFooter = false
            doc.finishPage(p)
        }; page = null
    }
    fun ellipsizeLocal(s: String, p: android.graphics.Paint, maxW: Float): String {
        if (p.measureText(s) <= maxW) return s
        var cut = s
        while (cut.isNotEmpty() && p.measureText(cut + "…") > maxW) cut = cut.dropLast(1)
        return cut + "…"
    }
    fun drawSectionHeader(sec: ShareSection) {
        freshPage(); skipFooter = true
        val c = canvas!!
        c.drawRect(0f, 0f, pageW.toFloat(), pageH.toFloat(), bandPaint)
        c.drawRect(0f, 300f, pageW.toFloat(), 304f, accentPaint)
        c.drawText("G R O U P E", margin, 84f, bandKicker)
        var y = 122f
        val segs = (sec.title ?: "").split(" / ").map { it.trim() }.filter { it.isNotEmpty() }
        if (segs.isEmpty()) {
            // pas de titre -> on ne dessine rien de plus
        } else {
            val maxX = pageW.toFloat() - margin
            var x = margin
            segs.forEachIndexed { i, seg ->
                val isLeaf = i == segs.lastIndex
                val p = if (isLeaf) bandTitle else bandAncestor
                val segW = p.measureText(seg)
                if (x > margin && x + segW > maxX) { y += 26f; x = margin }
                c.drawText(seg, x, y, p)
                x += segW
                if (!isLeaf) {
                    val sep = "  ›  "
                    val sepW = bandSub.measureText(sep)
                    if (x + sepW <= maxX) { c.drawText(sep, x, y, bandSub); x += sepW } else { y += 26f; x = margin }
                }
            }
            y += 28f
        }
        y += 6f
        val snLabel = sec.sn
        c.drawText(
            "${sec.files.size} capture(s)" + (snLabel?.let { "  ·  SN $it" } ?: ""),
            margin, y, bandSub,
        )
        // Fiche du groupe : les champs du modèle « fiche groupe », remplis depuis la base pour
        // le SN de CE groupe. C'est la fiche qui accompagne les captures, pas un formulaire à part.
        y += 22f
        val fiche = ficheGroupLines(context, sec.groupId, sec.sn)
        if (fiche.isNotEmpty()) {
            val labelW = 150f
            val valX = margin + labelW + 10f
            val maxValW = pageW - margin - valX
            var shownCount = 0
            for ((k, v) in fiche) {
                if (shownCount >= 12) { c.drawText("…", valX, y, bandSub); break }
                val label = ellipsizeLocal(k, bandSub, labelW)
                val value = ellipsizeLocal(v, bandNotes, maxValW)
                c.drawText(label, margin, y, bandSub)
                c.drawText(value, valX, y, bandNotes)
                y += 17f
                shownCount += 1
            }
        }
        sec.notes?.let { notes ->
            val lines = PdfKit.wrapText(bandNotes, notes, pageW - 2 * margin - 32f)
            val boxTop = y + 22f
            val boxH = lines.size * 16f + 26f
            val bg = android.graphics.RectF(margin, boxTop, pageW - margin, boxTop + boxH)
            c.drawRoundRect(bg, 10f, 10f, bandPaint2)
            c.drawRect(margin, boxTop + 10f, margin + 3f, boxTop + boxH - 10f, accentPaint)
            var ny = boxTop + 21f
            for (line in lines) { c.drawText(line, margin + 14f, ny, bandNotes); ny += 16f }
        }
        val bottom = "Généré le " + java.text.SimpleDateFormat("dd/MM/yyyy à HH:mm", java.util.Locale.FRANCE).format(java.util.Date())
        c.drawText(bottom, margin, pageH - 48f, bandSub)
        finishPage()
    }

    // Grille selon le layout choisi. Images bornées à qualityMaxDim px (loadRotatedBitmap), sauf
    // recadrage : décodage à la résolution native du dérivé (renderDecodeMaxDim), sinon la zone
    // rognée sortirait sous-échantillonnée. Dessinées directement (alpha composité sur la page
    // blanche, pas de round-trip JPEG).
    fun shortDate(f: File): String {
        val t = CapturesStore.exifTime(f) ?: f.lastModified()
        return java.text.SimpleDateFormat("dd/MM/yy", java.util.Locale.FRANCE).format(java.util.Date(t))
    }
    fun ellipsize(s: String, p: android.graphics.Paint, maxW: Float): String {
        if (p.measureText(s) <= maxW) return s
        var cut = s
        while (cut.isNotEmpty() && p.measureText(cut + "…") > maxW) cut = cut.dropLast(1)
        return cut + "…"
    }
    val cellCaption = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; isFakeBoldText = true; color = android.graphics.Color.rgb(30, 34, 46) }
    val cellDate = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 7f; color = android.graphics.Color.rgb(120, 128, 150) }
    val gap = 12f
    val gridTop = margin + 4f
    val gridBottom = pageH - margin - 22f
    val cellW = (pageW - 2 * margin - gap * (layout.cols - 1)) / layout.cols
    val cellH = (gridBottom - gridTop - gap * (layout.rows - 1)) / layout.rows
    // OCR in-cell : texte complet, jamais tronqué. La hauteur d'image cède la place au texte ;
    // la hauteur de chaque rangée = max des cellules de la rangée ; saut de page si nécessaire.
    val ocrPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = android.graphics.Color.rgb(60, 66, 80) }
    val ocrLineH = 11.5f
    val captionH = 16f
    val usableH = gridBottom - gridTop

    val sectionList = sections ?: buildShareSections(context, files)
    // Fiche de capture de chaque page : modèle « fiche capture » du groupe parent, avec SON SN.
    val ficheCache = HashMap<String, List<Pair<String, String>>>()
    val groupByPage = HashMap<String, CaptureGroup>()
    GroupsStore.list(context).forEach { g -> g.pages.forEach { p -> groupByPage[p] = g } }
    fun ficheFor(f: File): List<Pair<String, String>> = ficheCache.getOrPut(f.name) {
        val g = groupByPage[f.name] ?: return@getOrPut emptyList()
        ficheCaptureLines(context, g.id, SnLinkStore.snOf(context, g.id))
    }
    for (sec in sectionList) {
        if (sec.title != null) drawSectionHeader(sec)
        for (chunk in sec.files.chunked(layout.perPage)) {
            freshPage()
            var y = gridTop
            var rowStart = 0
            while (rowStart < chunk.size) {
                val rowItems = chunk.subList(rowStart, minOf(rowStart + layout.cols, chunk.size))
                // Pré-calcul OCR par cellule de la rangée (texte OCR + notes dynamiques de la
                // capture : la note suit la capture dans tout export, jamais oubliée).
                val cellOcr = rowItems.map { f ->
                    val ocr = ocrTextOf(context, f)?.takeIf { it.isNotBlank() }
                    val note = NotesCapture.texte(notesCaptures[f.name].orEmpty())
                        ?.lines()?.joinToString("\n") { "• $it" }
                    // Fiche de la capture : champs du modèle « fiche capture », remplis pour le
                    // groupe parent. Ils passent AVANT l'OCR — la fiche se lit d'abord.
                    val fiche = ficheFor(f).joinToString("\n") { (k, v) -> "$k : $v" }
                        .takeIf { it.isNotBlank() }
                    listOfNotNull(fiche, ocr, note).joinToString("\n").takeIf { it.isNotBlank() }
                        ?.let { PdfKit.wrapText(ocrPaint, it, cellW) } ?: emptyList()
                }
                val maxLines = cellOcr.maxOf { it.size }
                val ocrBlockH = if (maxLines == 0) 0f else 4f + maxLines * ocrLineH
                val baseH = if (layout == PdfLayout.FULL_PAGE) usableH else cellH
                var imgH = if (maxLines == 0) baseH - captionH
                           else (baseH - captionH - ocrBlockH).coerceAtLeast(baseH * 0.33f)
                var rowH = captionH + ocrBlockH + imgH
                if (rowH > usableH) { // texte seul dépasse la page : image à 0, texte paginé plus bas
                    imgH = (usableH - captionH - ocrBlockH).coerceAtLeast(0f)
                    rowH = captionH + ocrBlockH + imgH
                }
                if (y > gridTop && y + rowH > gridBottom) { finishPage(); freshPage(); y = gridTop }
                for ((j, f) in rowItems.withIndex()) {
                    val i = rowStart + j
                    val col = i % layout.cols
                    val cellX = margin + col * (cellW + gap)
                    val cellY = y
                    val ocrAll = cellOcr[j]
                    val cellImgH = imgH
                    if (cellImgH > 0f) loadRotatedBitmap(context, sourceImage(context, f, images), renderDecodeMaxDim(crops[f.name], 0, qualityMaxDim))?.let { full ->
                        val bmp = cropBitmap(full, crops[f.name])
                        val scale = minOf(cellW / bmp.width, cellImgH / bmp.height, 1f)
                        val w = bmp.width * scale; val h = bmp.height * scale
                        val left = cellX + (cellW - w) / 2f
                        val top = cellY + (cellImgH - h) / 2f
                        val dst = android.graphics.RectF(left, top, left + w, top + h)
                        canvas!!.drawRect(dst, borderPaint)
                        canvas!!.drawBitmap(bmp, null, dst, paint)
                        if (bmp !== full) full.recycle()
                        bmp.recycle()
                    }
                    var ty = cellY + cellImgH + 11f
                    val dateStr = shortDate(f)
                    val dateW = cellDate.measureText(dateStr)
                    canvas!!.drawText(ellipsize(f.name, cellCaption, cellW - dateW - 8f), cellX, ty, cellCaption)
                    canvas!!.drawText(dateStr, cellX + cellW - dateW, ty, cellDate)
                    if (ocrAll.isNotEmpty()) {
                        var oy = ty + 4f + ocrLineH
                        var idx = 0
                        while (idx < ocrAll.size) {
                            if (oy + ocrLineH > gridBottom + 0.5f) {
                                // débordement : suite sur une page dédiée, texte complet
                                finishPage(); freshPage()
                                var cy = margin + 16f
                                canvas!!.drawText("OCR — ${f.name} (suite)", margin, cy, cellCaption)
                                cy += 18f
                                while (idx < ocrAll.size) {
                                    if (cy + ocrLineH > pageH - margin - 20f) { finishPage(); freshPage(); cy = margin + 16f }
                                    canvas!!.drawText(ocrAll[idx], margin, cy, ocrPaint)
                                    cy += ocrLineH; idx++
                                }
                                break
                            }
                            canvas!!.drawText(ocrAll[idx], cellX, oy, ocrPaint)
                            oy += ocrLineH; idx++
                        }
                    }
                }
                y += rowH + gap
                rowStart += layout.cols
            }
            finishPage()
        }
    }
    val dir = java.io.File(context.cacheDir, "update").apply { mkdirs() }
    val out = java.io.File(dir, "$baseName.pdf")
    out.outputStream().use { stream ->
        // PdfDocument attend un OutputStream ; on écrit depuis les pages déjà finies
        doc.writeTo(stream)
    }
    doc.close()
    out
}.getOrNull()

/**
 * Récapitulatif HTML autonome (carte NDF 11) : aucune WebView, aucun fichier annexe — les images
 * sont encodées en data URI base64. Le rendu est fait par [com.ric.scantoutv5.receipt.RecapHtml]
 * (Kotlin pur, testé en JVM) ; ici on ne fait que rassembler les données déjà présentes :
 * fiche NDF ([TicketsStore]), notes dynamiques ([CaptureNotes]), texte OCR et image rendue
 * (rotation + recadrage effectif, comme le PDF).
 */
internal fun buildShareHtml(
    context: android.content.Context,
    files: List<File>,
    baseName: String,
    sections: List<ShareSection>? = null,
    qualityMaxDim: Int = 1280,
    images: ImageSet = ImageSet.ORIGINALES,
): File? = runCatching {
    val safe = sanitizeFileName(baseName)
    val fiches = runCatching { TicketsStore.load(context) }.getOrDefault(emptyMap())
    val notes = runCatching { CaptureNotes.loadAll(context) }.getOrDefault(emptyMap())
    val crops = OcrSelectionStore.loadAllEffectiveCrops(context)
    val rotations = OcrSelectionStore.loadAllRotations(context)

    fun imageDataUri(f: File): String? = runCatching {
        val bmp = loadPdfBitmap(context, sourceImage(context, f, images), qualityMaxDim, crops[f.name]) ?: return@runCatching null
        val bytes = java.io.ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, bytes)
        bmp.recycle()
        "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(bytes.toByteArray())
    }.getOrNull()

    // Groupe parent de chaque page : c'est lui qui porte le SN et les champs de fiche.
    val allGroups = GroupsStore.list(context)
    val groupByPage = HashMap<String, CaptureGroup?>()
    fun groupByPageOf(name: String): CaptureGroup? =
        if (groupByPage.containsKey(name)) groupByPage[name]
        else allGroups.firstOrNull { it.pages.contains(name) }.also { groupByPage[name] = it }

    fun captureOf(f: File): com.ric.scantoutv5.receipt.HtmlCapture {
        val t = runCatching { CapturesStore.exifTime(f) ?: f.lastModified() }.getOrNull()
        return com.ric.scantoutv5.receipt.HtmlCapture(
            nom = f.name,
            imageDataUri = imageDataUri(f),
            fiche = fiches[f.name],
            notes = notes[f.name].orEmpty(),
            ocr = ocrTextOf(context, f),
            // Date du ticket (fiche) si elle existe, sinon date de capture EXIF/mtime.
            dateLabel = fiches[f.name]?.date?.let { d ->
                String.format(java.util.Locale.FRANCE, "%02d/%02d/%04d", d.dayOfMonth, d.monthValue, d.year)
            } ?: t?.let {
                java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.FRANCE).format(java.util.Date(it))
            },
            dateCapture = t?.let {
                java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
            },
            // Fiche de la capture : modèle « fiche capture » du groupe parent.
            champs = groupByPageOf(f.name)?.let { g ->
                ficheCaptureLines(context, g.id, SnLinkStore.snOf(context, g.id))
            }.orEmpty(),
        )
    }

    val rawSections = sections ?: buildShareSections(context, files)
    val htmlSections = rawSections.map { sec ->
        com.ric.scantoutv5.receipt.HtmlSection(
            titre = sec.title,
            notes = sec.notes,
            captures = sec.files.map { captureOf(it) },
            // Fiche du groupe : ses champs ouvrent le bandeau, avant les captures.
            champs = ficheGroupLines(context, sec.groupId, sec.sn),
        )
    }
    val horodatage = generatedStampLabel(java.util.Date())
    // NDF présent = au moins une fiche NDF OU une capture d'un groupe NDF, sur les captures ET
    // sur les sections (un partage de groupes peut n'avoir aucune capture dans `files`).
    val toutesCapturesHtml = htmlSections.flatMap { it.captures }
    fun estNdfDe(nom: String): Boolean =
        groupByPageOf(nom)?.let { g -> GroupsStore.estNdf(allGroups, g.id) } == true
    val ndfPresent = toutesCapturesHtml.any { fiches.containsKey(it.nom) } ||
        toutesCapturesHtml.any { estNdfDe(it.nom) } ||
        rawSections.any { sec ->
            sec.files.isNotEmpty() && sec.groupId?.let { GroupsStore.estNdf(allGroups, it) } == true
        }
    val html = if (resolveShareHtmlStyle(ndfPresent) == "ndf") {
        com.ric.scantoutv5.receipt.RecapHtml.render(
            titre = baseName.trim().ifBlank { "Récapitulatif" },
            sections = htmlSections,
            genereLe = horodatage,
        )
    } else {
        com.ric.scantoutv5.receipt.RecapHtml.renderCapture(
            titre = baseName.trim().ifBlank { "Récapitulatif" },
            sections = htmlSections,
            genereLe = horodatage,
        )
    }
    val dir = java.io.File(context.cacheDir, "update").apply { mkdirs() }
    val out = java.io.File(dir, "$safe.html")
    out.writeText(html, Charsets.UTF_8)
    out
}.getOrNull()

/**
 * Staging des PDF WOFR rattachés aux groupes visés (SN + date, liaison persistée) dans
 * `filesDir/publish`, pour les joindre au partage (PDF / HTML / Image). Un PDF attendu mais
 * introuvable (dossier source injoignable, PDF supprimé) est signalé, sans bloquer le partage.
 */
private fun joindreWofr(context: android.content.Context, groupIds: List<String>): List<java.io.File> {
    if (groupIds.isEmpty()) return emptyList()
    val out = ArrayList<java.io.File>()
    val rapports = runCatching { WoStore.rapportsDuGroupe(context, groupIds) }.getOrDefault(emptyList())
    for (r in rapports) {
        val f = runCatching { WoStore.stagerPourPartage(context, r) }.getOrNull()
        if (f != null && f.isFile && f.length() > 0) out.add(f)
        else AppToast.post("PDF WOFR ${r.wo} introuvable dans le dossier source — partage sans ce PDF")
    }
    return out
}

private suspend fun shareCaptures(context: android.content.Context, files: List<File>, format: ShareFormat, baseName: String, sections: List<ShareSection>? = null, layout: PdfLayout = PdfLayout.GRID_2X2, qualityMaxDim: Int = 1280, groupId: String? = null, images: ImageSet = Settings.shareImageSet(context), groupIds: List<String> = emptyList()) {
    if (files.isEmpty() && sections.isNullOrEmpty()) return
    // « Fichiers du groupe » : images selon le jeu choisi (compressées par défaut) + .txt OCR +
    // HTML + tout fichier déjà rangé dans le groupe, préparés dans le staging de publication puis
    // passés au sélecteur système (seule voie qui remplit un dossier cloud).
    if (format == ShareFormat.ZIP) {
        // Portée = les groupes cochés (chacun emmène ses sous-groupes), pas la racine de la branche.
        val cibles = groupIds.ifEmpty { listOfNotNull(groupId) }
        if (cibles.isEmpty()) {
            AppToast.post("Format réservé à un ou plusieurs groupes")
            return
        }
        ShareProgress.start("Préparation de l'archive…", 0)
        val zip = try {
            ExportOneDrive.buildGroupZip(context, cibles, baseName, images) { done, total, etape ->
                ShareProgress.update(done, etape, total)
            }
        } finally {
            ShareProgress.stop()
        }
        val archive = zip.archive
        if (archive == null) {
            AppToast.post("Aucun fichier à archiver pour ce groupe")
            return
        }
        val renommes = if (zip.renamed > 0) " · ${zip.renamed} renommage(s) pour doublon" else ""
        val woManque = if (zip.woManquants > 0) " · ${zip.woManquants} PDF WOFR manquant(s)" else ""
        AppToast.post("ZIP : ${zip.entries} fichier(s), ${zip.groups} dossier(s) — ${PublishShare.formatSize(zip.bytes)}$renommes$woManque")
        val uri = FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", archive)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            if (baseName.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, baseName.trim())
            clipData = android.content.ClipData.newUri(context.contentResolver, "archive", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Partager l'archive"))
        return
    }
    if (format == ShareFormat.FICHIERS) {
        if (groupId == null) {
            AppToast.post("Format réservé à un seul groupe")
            return
        }
        ShareProgress.start("Préparation des fichiers…", 0)
        val plan = try {
            withContext(Dispatchers.IO) { PublishToCloud.prepareFiles(context, groupId, files, baseName, images) }
        } finally {
            ShareProgress.stop()
        }
        if (plan.items.isEmpty()) {
            AppToast.post("Aucun fichier à envoyer pour ce groupe")
            return
        }
        val manquantes = if (plan.missing > 0) " · ${plan.missing} capture(s) sans fichier" else ""
        val woManque = if (plan.woManquant) " · PDF WOFR manquant (dossier source injoignable)" else ""
        AppToast.post("${plan.items.size} fichier(s) préparés — ${PublishShare.formatSize(PublishShare.totalBytes(plan.items))}$manquantes$woManque")
        if (!PublishToCloud.send(context, plan.items)) AppToast.post("Aucune application pour cet envoi")
        return
    }
    var plainText = withContext(Dispatchers.IO) { if (files.isEmpty()) groupsShareText(context, sections) else sharePlainText(context, files, sections) }
    val safe = sanitizeFileName(baseName)
    if (format == ShareFormat.PDF) {
        ShareProgress.start("Génération du PDF…", 0)
        val pdfFile = try {
            withContext(Dispatchers.IO) { buildSharePdf(context, files, safe, sections, layout, qualityMaxDim, images) }
        } finally {
            ShareProgress.stop()
        }
        if (pdfFile != null) {
            // Le PDF WOFR rattaché au groupe accompagne le document généré (envoi multiple).
            val woPdfs = withContext(Dispatchers.IO) { joindreWofr(context, (groupIds + listOfNotNull(groupId)).distinct()) }
            val envoi = listOf(pdfFile) + woPdfs
            val uris = envoi.map { FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", it) }
            val intent = Intent(PublishShare.actionFor(uris.size)).apply {
                type = "application/pdf"
                if (uris.size == 1) {
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                } else {
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                }
                if (plainText.isNotBlank()) putExtra(Intent.EXTRA_TEXT, plainText)
                if (baseName.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, baseName.trim())
                clipData = android.content.ClipData.newUri(context.contentResolver, "pdf", uris.first()).apply {
                    uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) }
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, if (files.isEmpty()) "Partager le groupe" else "Partager ${files.size} capture(s) en PDF"))
            return
        }
    }
    if (format == ShareFormat.HTML) {
        // Vérification NDF au partage HTML (décision Ric 21/12/2026, groupes NDF seulement) :
        // si jamais fait (pas de fiche, ou nom auto hors format), OCR date+lieu, fiche NDF et
        // renommage AAAA-MM-JJ_VILLE AVANT de construire le HTML — puis les nouveaux noms
        // remplacent les anciens dans files/sections. Action explicite : jamais gatée OFF.
        var fichiersHtml = files
        var sectionsHtml = sections
        var renommesHtml = false
        run {
            val groups = GroupsStore.list(context)
            val noms = NdfAuto.nomsNdf(
                groups,
                files.map { it.name } + sections.orEmpty().flatMap { sec -> sec.files.map { it.name } },
            )
            if (noms.isNotEmpty()) {
                ShareProgress.start("Vérification des captures NDF…", noms.size)
                val renommes = HashMap<String, String>()
                try {
                    noms.forEachIndexed { i, nom ->
                        ShareProgress.update(i, "Vérification $nom", noms.size)
                        val nouveau = runCatching { NdfAuto.verifierCaptureNdf(context, nom) }.getOrDefault(nom)
                        if (nouveau != nom) renommes[nom] = nouveau
                    }
                } finally {
                    ShareProgress.stop()
                }
                if (renommes.isNotEmpty()) {
                    val dir = CapturesStore.scansDir(context)
                    fichiersHtml = fichiersHtml.map { f -> renommes[f.name]?.let { File(dir, it) } ?: f }
                    sectionsHtml = sectionsHtml?.map { sec ->
                        sec.copy(files = sec.files.map { f -> renommes[f.name]?.let { File(dir, it) } ?: f })
                    }
                    plainText = withContext(Dispatchers.IO) {
                        if (fichiersHtml.isEmpty()) groupsShareText(context, sectionsHtml)
                        else sharePlainText(context, fichiersHtml, sectionsHtml)
                    }
                    renommesHtml = true
                }
            }
        }
        if (renommesHtml) AppToast.post("NDF : noms vérifiés (${fichiersHtml.size} capture(s))")
        val htmlFile = withContext(Dispatchers.IO) { buildShareHtml(context, fichiersHtml, baseName, sectionsHtml, qualityMaxDim, images) }
        if (htmlFile != null) {
            // Le PDF WOFR rattaché au groupe accompagne le récap HTML (envoi multiple, type mixte).
            val woPdfs = withContext(Dispatchers.IO) { joindreWofr(context, (groupIds + listOfNotNull(groupId)).distinct()) }
            val envoi = listOf(htmlFile) + woPdfs
            val uris = envoi.map { FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", it) }
            val intent = Intent(PublishShare.actionFor(uris.size)).apply {
                type = if (woPdfs.isEmpty()) "text/html" else "*/*"
                if (uris.size == 1) {
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                } else {
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                }
                if (plainText.isNotBlank()) putExtra(Intent.EXTRA_TEXT, plainText)
                if (baseName.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, baseName.trim())
                clipData = android.content.ClipData.newUri(context.contentResolver, "recap", uris.first()).apply {
                    uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) }
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Partager le récap HTML"))
            return
        }
        // HTML impossible (décodage/écriture) : repli texte plutôt qu'un partage vide.
        AppToast.post("HTML indisponible — partage en texte")
    }
    // TEXTE explicite, repli HTML échoué, ou Image sans capture possible (groupe vide) : texte seul.
    if (format == ShareFormat.TEXTE || format == ShareFormat.HTML || files.isEmpty()) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, plainText)
            if (baseName.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, baseName.trim())
        }
        context.startActivity(Intent.createChooser(intent, "Partager le groupe"))
        return
    }
    val cacheDir = java.io.File(context.cacheDir, "update").apply { mkdirs() }
    val uris = ArrayList(withContext(Dispatchers.IO) {
        // Recadrage effectif (NDF 7b) + rotations, lus une seule fois pour tout le lot.
        val crops = OcrSelectionStore.loadAllEffectiveCrops(context)
        val rotations = OcrSelectionStore.loadAllRotations(context)
        val optDir = CapturesStore.optDir(context)
        val out = mutableListOf<android.net.Uri>()
        files.forEachIndexed { i, f ->
            // Nom daté : le tri reste chronologique même si le stockage cible réécrit les dates.
            val iso = PublishShare.isoDate(CapturesStore.exifTime(f))
            val stem = if (files.size == 1) "$safe" else "${safe}_${i + 1}"
            val name = if (iso != null) "${iso}_$stem" else stem
            // Original : rendu avec recadrage + rotation sur une COPIE (le fichier source reste intact).
            if (images.hasOriginals) {
                val dest = java.io.File(cacheDir, "$name.jpg")
                val rendu = renderCaptureJpeg(context, f, dest, crops[f.name], rotations[f.name] ?: 0)
                out += FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", rendu ?: f)
            }
            // Compressé : le dérivé de `scans_opt/` s'il existe. Absent, on rend une version
            // réduite plutôt que de perdre la capture — le lot ne ment jamais sur son contenu.
            if (images.hasCompressed) {
                val opt = java.io.File(optDir, f.name)
                if (opt.isFile && opt.canRead()) {
                    // Le nom du fichier envoyé porte la date : copie datée plutôt que l'URI brut.
                    val send = if (iso == null) opt else runCatching {
                        opt.copyTo(java.io.File(cacheDir, "${name}_c.jpg"), overwrite = true)
                    }.getOrDefault(opt)
                    out += FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", send)
                } else {
                    val dest = java.io.File(cacheDir, "${name}_c.jpg")
                    val rendu = renderCaptureJpeg(context, f, dest, crops[f.name], rotations[f.name] ?: 0, maxDim = qualityMaxDim)
                    out += FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", rendu ?: f)
                }
            }
        }
        out
    })
    // Le PDF WOFR rattaché au groupe s'ajoute au lot d'URI (envoi déjà multiple).
    val woPdfs = withContext(Dispatchers.IO) { joindreWofr(context, (groupIds + listOfNotNull(groupId)).distinct()) }
    val woUris = woPdfs.map { FileProvider.getUriForFile(context, "com.ric.scantoutv5.fileprovider", it) }
    uris.addAll(woUris)
    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = if (woUris.isEmpty()) "image/jpeg" else "*/*"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        if (plainText.isNotBlank()) putExtra(Intent.EXTRA_TEXT, plainText)
        if (baseName.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, baseName.trim())
        clipData = android.content.ClipData.newUri(context.contentResolver, "captures", uris.first()).apply {
            uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) }
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Partager ${uris.size} image(s)"))
}

@Composable
private fun RenameCaptureDialog(file: File, suggestions: List<Suggestion>, onDismiss: () -> Unit, onRenamed: (File) -> Unit, refreshSuggestions: (() -> List<Suggestion>)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Nom NDF proposé (AAAA-MM-JJ_LIEU) : UNIQUEMENT pour une capture détectée NDF, et seulement
    // pré-rempli — jamais imposé. La date de la capture sert de repli quand l'OCR n'en porte pas.
    val texteOcr = remember(file.absolutePath) { ocrTextOf(context, file) }
    fun datePhoto(): java.time.LocalDate? = runCatching {
        java.time.Instant.ofEpochMilli(CapturesStore.photoTime(file))
            .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    }.getOrNull()
    val proposition = remember(file.absolutePath, texteOcr) {
        if (texteOcr != null && com.ric.scantoutv5.receipt.texteEstNdf(texteOcr)) {
            com.ric.scantoutv5.receipt.NdfName.nomAuto(texteOcr, datePhoto())
        } else null
    }
    var name by remember(file.absolutePath) {
        mutableStateOf(
            if (proposition != null && !com.ric.scantoutv5.receipt.NdfName.estNomNdf(file.name)) proposition
            else file.nameWithoutExtension
        )
    }
    var dynSuggestions by remember(file.absolutePath) { mutableStateOf(suggestions) }
    var nomAutoEnCours by remember(file.absolutePath) { mutableStateOf(false) }
    var nomAutoMessage by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    LaunchedEffect(file.absolutePath) {
        // N'OCR que si la capture n'a jamais été analysée : une capture dont toutes les zones ont
        // été désélectionnées ne doit pas être ré-OCRisée (cela re-sélectionnerait tout).
        if (!OcrSelectionStore.estAnalysee(context, file.name)) {
            if (ocrCaptureFile(context, file) && refreshSuggestions != null) {
                dynSuggestions = refreshSuggestions()
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renommer la capture") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nom") },
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), name) })
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            if (nomAutoEnCours) return@OutlinedButton
                            nomAutoEnCours = true
                            nomAutoMessage = null
                            scope.launch {
                                val propose = withContext(Dispatchers.IO) {
                                    var texte = ocrTextOf(context, file)
                                    if (texte.isNullOrBlank() && !OcrSelectionStore.estAnalysee(context, file.name) &&
                                        ocrCaptureFile(context, file)
                                    ) {
                                        texte = ocrTextOf(context, file)
                                    }
                                    val fiche = TicketsStore.get(context, file.name)
                                    com.ric.scantoutv5.receipt.NdfName.nomAuto(
                                        texte, datePhoto(), fiche?.ville, fiche,
                                    )
                                }
                                if (propose != null) {
                                    name = propose
                                    nomAutoMessage = null
                                } else {
                                    nomAutoMessage = "OCR illisible ou date absente"
                                }
                                nomAutoEnCours = false
                            }
                        },
                        enabled = !nomAutoEnCours,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(if (nomAutoEnCours) "Lecture OCR…" else "Nom auto", style = MaterialTheme.typography.labelMedium)
                    }
                    nomAutoMessage?.let { msg ->
                        Text(
                            msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                if (proposition != null) {
                    Text(
                        if (name == proposition) "Nom NDF proposé (modifiable)"
                        else "Proposition « $proposition » — bouton Nom auto dans le champ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                SuggestionChips(dynSuggestions, onPick = { name = it }, modifier = Modifier.fillMaxWidth(), rememberKey = "rename")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (CaptureRename.baseSure(name) == file.nameWithoutExtension) {
                    onDismiss()
                    return@TextButton
                }
                // Point unique : fichier + dérivé scans_opt + groups.json/tickets.json +
                // ocr_selection.json + index de suggestions.
                val target = CaptureRename.rename(context, file, name)
                onDismiss()
                if (target != null) {
                    onRenamed(target)
                } else {
                    AppToast.post("Renommage impossible : nom vide ou fichier verrouillé")
                }
            }) { Text("Renommer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

/**
 * Renommage groupé : un nom de base, la sélection est numérotée **dans l'ordre d'affichage**
 * (`base.jpg`, `base_2.jpg`, …). Chaque capture passe par [CaptureRename.rename], donc
 * `groups.json`, la fiche NDF, l'OCR et le dérivé `scans_opt/` suivent le nouveau nom.
 * Aucune écriture réseau : renommer reste strictement local.
 */
@Composable
private fun RenameSelectionDialog(
    files: List<File>,
    suggestions: List<Suggestion>,
    onDismiss: () -> Unit,
    onRenamed: (ok: Int, unchanged: Int) -> Unit,
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(suggestions.firstOrNull()?.text ?: "") }
    val base = CaptureRename.baseSure(name)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renommer ${files.size} capture(s)") },
        text = {
            Column {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text("Nom de base") },
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), name) }
                )
                SuggestionChips(suggestions, onPick = { name = it }, modifier = Modifier.fillMaxWidth(), rememberKey = "rename-selection")
                val wanted = CaptureRename.seriesNames(name, files.size)
                if (wanted.isNotEmpty()) {
                    val apercu = wanted.take(3).map { "$it.jpg" }
                    Text(
                        "Ordre d'affichage : " + apercu.joinToString(", ") + if (files.size > 3) ", …" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Text(
                        "Un nom déjà pris reçoit un suffixe ; une capture déjà nommée ainsi n'est pas touchée.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = base.isNotBlank() && files.isNotEmpty(),
                onClick = {
                    var ok = 0
                    var unchanged = 0
                    val noms = CaptureRename.seriesNames(name, files.size)
                    files.forEachIndexed { i, f ->
                        val wanted = noms.getOrNull(i) ?: return@forEachIndexed
                        if (CaptureRename.rename(context, f, wanted) != null) ok++ else unchanged++
                    }
                    onRenamed(ok, unchanged)
                }
            ) { Text("Renommer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun ShareFormatDialog(files: List<File>, groupIds: List<String> = emptyList(), sectionsOverride: List<ShareSection>? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // Après une actualisation intelligente, les fichiers renommés remplacent les anciens ici :
    // le partage lancé ensuite porte le nom final et les images existent encore.
    var fichiersCourants by remember(files) { mutableStateOf(files) }
    var sectionsCourantes by remember(sectionsOverride) { mutableStateOf(sectionsOverride) }
    val sections = remember(fichiersCourants, groupIds, sectionsCourantes) {
        if (sectionsCourantes != null) sectionsCourantes
        else {
            val secs = buildShareSections(context, fichiersCourants, groupIds)
            if (groupIds.isNotEmpty() || secs.size > 1) secs else null
        }
    }
    val groupNameSugs = remember(fichiersCourants, groupIds) { groupNameSuggestions(context, fichiersCourants, groupIds) }
    val allSuggestions = remember(fichiersCourants, groupIds) {
        (groupNameSugs.map { Suggestion(it, SuggestionSource.GROUP) }
            + Suggestions.default(context, files = fichiersCourants, groupIds = groupIds))
            .distinctBy { it.text.uppercase() }
    }
    // Format du partage (NDF 11) : menu déroulant, dernier choix mémorisé et pré-sélectionné.
    var format by remember { mutableStateOf(ShareFormat.fromKey(Settings.shareFormat(context))) }
    var formatOpen by remember { mutableStateOf(false) }
    // Groupe d'accroche du format « Fichiers du groupe » : la racine de la branche sélectionnée
    // (fiche d'un groupe = lui + ses sous-groupes). Calculé hors main thread : une sélection
    // hétérogène n'a pas de dossier commun et le format reste indisponible.
    var branchGroupId by remember(groupIds) { mutableStateOf(groupIds.singleOrNull()) }
    LaunchedEffect(groupIds) {
        branchGroupId = withContext(Dispatchers.IO) {
            PublishShare.branchRoot(PublishToCloud.refs(GroupsStore.list(context)), groupIds)
        }
    }
    var pdfLayoutKey by remember { mutableStateOf(Settings.pdfLayout(context)) }
    var pdfQuality by remember { mutableStateOf(Settings.pdfQualityMaxDim(context)) }
    // Jeu d'images de l'envoi : vaut pour TOUS les formats (compressées par défaut, mémorisé).
    var images by remember { mutableStateOf(Settings.shareImageSet(context)) }
    var name by remember(files) { mutableStateOf(groupNameSugs.firstOrNull() ?: allSuggestions.firstOrNull()?.text ?: "captures_ocr") }
    val missingOcr = remember(fichiersCourants) {
        // Capture « sans OCR » = jamais analysée ; une capture dont l'utilisateur a tout
        // désélectionné a été validée vide et ne doit pas être comptée (ni ré-OCRisée).
        fichiersCourants.count { !OcrSelectionStore.estAnalysee(context, it.name) }
    }
    var analyzeMissing by remember { mutableStateOf(true) }
    var analyzing by remember { mutableStateOf(false) }
    var analyzeProgress by remember { mutableStateOf(0 to 0) }
    // Groupes visés par le partage. Une sélection de captures ne désigne aucun groupe directement :
    // on remonte aux groupes de ces captures (plusieurs si la sélection en mélange), et chaque
    // groupe emmène ses sous-groupes. Sans ça, « Partager en ZIP » ne savait pas quoi archiver.
    val cibles = remember(fichiersCourants, groupIds, branchGroupId) {
        val direct = groupIds.ifEmpty { listOfNotNull(branchGroupId) }
        if (direct.isNotEmpty()) direct
        else runCatching {
            fichiersCourants.flatMap { GroupsStore.groupsOf(context, it.name) }.map { it.id }.distinct()
        }.getOrDefault(emptyList())
    }
    // Actualisation intelligente proposée ici aussi (décision Ric 21/12/2026) : format HTML sur
    // un/des groupe(s) NDF dont des captures n'ont pas encore de fiche ou portent un nom auto
    // hors format AAAA-MM-JJ_VILLE.
    var aActualiser by remember { mutableStateOf<List<String>>(emptyList()) }
    var groupesNdfCibles by remember { mutableStateOf<List<String>>(emptyList()) }
    var actualisationEnCours by remember { mutableStateOf(false) }
    var actualisationRev by remember { mutableIntStateOf(0) }
    LaunchedEffect(format, fichiersCourants, cibles, actualisationRev) {
        if (format == ShareFormat.HTML) {
            val res = withContext(Dispatchers.IO) {
                val gids = NdfAuto.groupesNdf(context, cibles)
                gids to NdfAuto.capturesAActualiser(context, fichiersCourants.map { it.name }, gids)
            }
            groupesNdfCibles = res.first
            aActualiser = res.second
        } else {
            groupesNdfCibles = emptyList()
            aActualiser = emptyList()
        }
    }
    // Poids prévu du partage : mesuré sur les pièces qui partent telles quelles (images selon le
    // jeu choisi, textes OCR), recalculé à chaque changement de format ou de jeu d'images.
    var poids by remember { mutableStateOf<ExportOneDrive.LotSize?>(null) }
    LaunchedEffect(format, images, fichiersCourants, cibles) {
        poids = null
        poids = withContext(Dispatchers.IO) {
            if (cibles.isNotEmpty() && (format == ShareFormat.ZIP || format == ShareFormat.FICHIERS)) {
                ExportOneDrive.lotSize(context, cibles, images)
            } else {
                ExportOneDrive.selectionSize(context, fichiersCourants, images)
            }
        }
    }
    val suggestions = allSuggestions
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (fichiersCourants.isEmpty()) "Partager ${groupIds.size} groupe(s)" else "Partager ${fichiersCourants.size} capture(s)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // Menu déroulant : le format mémorisé est déjà sélectionné (Settings.shareFormat).
                ExposedDropdownMenuBox(expanded = formatOpen, onExpandedChange = { formatOpen = it }) {
                    OutlinedTextField(
                        value = format.label,
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text("Format") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = formatOpen) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(),
                    )
                    ExposedDropdownMenu(expanded = formatOpen, onDismissRequest = { formatOpen = false }) {
                        ShareFormat.entries.forEach { f ->
                            val indisponible = (f.requiresFiles && fichiersCourants.isEmpty()) ||
                                (f.requiresGroupBranch && if (f == ShareFormat.ZIP) cibles.isEmpty() else (groupIds.isEmpty() && branchGroupId == null))
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when {
                                            f.requiresGroupBranch && if (f == ShareFormat.ZIP) cibles.isEmpty() else (groupIds.isEmpty() && branchGroupId == null) -> "${f.label} (un ou plusieurs groupes)"
                                            indisponible -> "${f.label} (captures requises)"
                                            else -> f.label
                                        }
                                    )
                                },
                                enabled = !indisponible,
                                onClick = {
                                    format = f
                                    Settings.setShareFormat(context, f.key)
                                    formatOpen = false
                                },
                            )
                        }
                    }
                }
                Text(
                    format.aide,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nom") },
                    trailingIcon = { CopyIconButton(modifier = Modifier.size(48.dp), name) })
                                    SuggestionChips(suggestions, onPick = { name = it }, modifier = Modifier.fillMaxWidth(), rememberKey = "share")
                if (format.usesOcr && missingOcr > 0) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = analyzeMissing, onCheckedChange = { analyzeMissing = it }, enabled = !analyzing)
                        Text(
                            if (analyzing) "Analyse ${analyzeProgress.first}/${analyzeProgress.second}…" else "Analyser les $missingOcr capture(s) sans OCR",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                if (format == ShareFormat.PDF) {
                    Spacer(Modifier.height(8.dp))
                    Text("Disposition", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), maxItemsInEachRow = 4) {
                        listOf(
                            "2x1" to ("2×1" to Icons.Outlined.ViewColumn),
                            "2x2" to ("2×2" to Icons.Outlined.GridView),
                            "2x3" to ("2×3" to Icons.Outlined.GridOn),
                            "1" to ("1/page" to Icons.Outlined.ViewAgenda),
                        ).forEach { (key, pair) ->
                            val (label, icon) = pair
                            FilterChip(
                                selected = pdfLayoutKey == key,
                                onClick = { pdfLayoutKey = key; Settings.setPdfLayout(context, key) },
                                label = { Text(label) },
                                leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }
                }
                if (format == ShareFormat.HTML && aActualiser.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = Rayons.Small,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(Rayons.Small)
                            .clickable(enabled = !actualisationEnCours) {
                                if (actualisationEnCours) return@clickable
                                actualisationEnCours = true
                                val appCtx = context.applicationContext
                                val gids = groupesNdfCibles
                                val n = aActualiser.size
                                AppToast.post("Actualisation intelligente : $n capture(s)…")
                                ShareProgress.start("Actualisation NDF…", 0)
                                appShareScope.launch {
                                    try {
                                        val renommes = LinkedHashMap<String, String>()
                                        for (gid in gids) {
                                            val res = NdfAuto.actualiserGroupe(appCtx, gid) { d, total, _ ->
                                                ShareProgress.update(d, "Actualisation NDF", total)
                                            }
                                            renommes.putAll(res.renommes)
                                        }
                                        if (renommes.isNotEmpty()) {
                                            val dir = CapturesStore.scansDir(appCtx)
                                            fichiersCourants = fichiersCourants.map { f ->
                                                renommes[f.name]?.let { File(dir, it) } ?: f
                                            }
                                            sectionsCourantes = sectionsCourantes?.map { sec ->
                                                sec.copy(files = sec.files.map { f ->
                                                    renommes[f.name]?.let { File(dir, it) } ?: f
                                                })
                                            }
                                        }
                                        AppToast.post("Actualisation intelligente : $n capture(s) traitée(s)")
                                    } catch (t: Throwable) {
                                        AppToast.post("Actualisation impossible : ${t.message ?: t::class.java.simpleName}")
                                    } finally {
                                        ShareProgress.stop()
                                        actualisationEnCours = false
                                        actualisationRev++
                                    }
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            if (actualisationEnCours) "⟳ Actualisation intelligente en cours…"
                            else "⟳ Actualisation intelligente : ${aActualiser.size} capture(s)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (format == ShareFormat.PDF || format == ShareFormat.HTML || format == ShareFormat.FICHIERS) {
                    Spacer(Modifier.height(4.dp))
                    Text("Qualité", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(800 to "Légère", 1280 to "Standard", 1600 to "Max").forEach { (dim, label) ->
                            FilterChip(selected = pdfQuality == dim, onClick = { pdfQuality = dim; Settings.setPdfQualityMaxDim(context, dim) }, label = { Text(label) })
                        }
                    }
                }
                // Compression : choix proposé POUR TOUS LES FORMATS. Il dit quelles images
                // composent l'envoi — fichiers joints (Image), lot du groupe (Fichiers du groupe),
                // ou source des images intégrées au PDF et au HTML.
                Spacer(Modifier.height(8.dp))
                Text("Images", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Pastilles compactes (padding 8 dp au lieu des 24 dp d'un FilterChip) : les trois
                // choix tiennent sur UNE ligne du dialogue, aucun libellé tronqué.
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ImageSet.entries.forEach { s ->
                        val on = images == s
                        Text(
                            s.label,
                            fontSize = 11.sp,
                            maxLines = 1,
                            fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal,
                            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(Rayons.Small)
                                .background(
                                    if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .clickable { images = s; Settings.setShareImageSet(context, s) }
                                .padding(horizontal = 8.dp, vertical = 7.dp)
                                .semantics { contentDescription = "Images : ${s.label}" },
                        )
                    }
                }
                Text(
                    if (format == ShareFormat.FICHIERS) "Compressées = les fichiers _c ; le reste du lot (.txt OCR, HTML, fichiers du groupe) est toujours joint."
                    else if (images == ImageSet.LES_DEUX) "Chaque capture part deux fois : originale et compressée."
                    else "Source des images envoyées ou intégrées.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    poidsLibelle(format, poids, fichiersCourants.size, groupIds.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            fun startExport() {
                if (analyzing) return
                val fmt = format
                val gid = branchGroupId
                analyzing = true
                if (fmt == ShareFormat.PDF) AppToast.post("Génération du PDF…")
                if (fmt == ShareFormat.HTML || fmt == ShareFormat.FICHIERS) AppToast.post("Génération du HTML…")
                val needOcr = fmt.usesOcr && analyzeMissing && missingOcr > 0
                if (!needOcr) onDismiss()
                appShareScope.launch {
                    try {
                        if (needOcr) {
                            analyzeMissingOcr(context, fichiersCourants) { done, total -> analyzeProgress = done to total }
                        }
                        onDismiss()
                        shareCaptures(context, fichiersCourants, fmt, name, sections, PdfLayout.fromKey(pdfLayoutKey), pdfQuality, gid, images, cibles)
                    } catch (t: Throwable) {
                        // Un partage qui échoue doit le dire : sans ce filet, l'exception mourait dans
                        // la portée et l'écran redevenait muet, sans fichier et sans message.
                        ShareProgress.stop()
                        AppToast.post("Partage impossible : ${t.message ?: t::class.java.simpleName}")
                    }
                }
            }
            TextButton(onClick = { startExport() }, enabled = !analyzing) { Text("Partager") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        }
    )
}

private enum class ViewMode { GRID, LIST, COMPACT, DETAIL }

/**
 * Ligne « poids prévu » du dialogue de partage. Elle ne compte que ce qui est **mesuré** : images
 * (selon le jeu choisi) et textes OCR. Ce qui sera généré (PDF, synthèse HTML) est annoncé à part,
 * jamais estimé — un chiffre inventé sur un envoi de 100 Mo fait plus de mal que pas de chiffre.
 */
internal fun poidsLibelle(
    format: ShareFormat,
    p: ExportOneDrive.LotSize?,
    captures: Int,
    groupes: Int,
): String {
    if (p == null) return "Poids : calcul…"
    val images = "${PublishShare.formatSize(p.imagesBytes)} — ${p.images} image(s)"
    val textes = if (p.textes > 0) "${p.textes} texte(s) OCR (${PublishShare.formatSize(p.textesBytes)})" else "aucun texte OCR"
    return when (format) {
        ShareFormat.IMAGE -> "Poids : $images"
        ShareFormat.TEXTE -> "Poids : $textes"
        ShareFormat.PDF -> "Source : $images · PDF généré à l'envoi"
        ShareFormat.HTML -> "Images intégrées : $images · HTML généré à l'envoi"
        ShareFormat.FICHIERS, ShareFormat.ZIP -> {
            val dossiers = if (p.dossiers > 0) " · ${p.dossiers} dossier(s)" else if (groupes > 1) " · $groupes groupe(s)" else ""
            val suffixe = if (format == ShareFormat.ZIP) "archive générée à l'envoi" else "envoyé tel quel"
            "Lot : $images · $textes$dossiers · $suffixe"
        }
    }
}

private fun fmtDate(f: File): String = fmtDateMs(CapturesStore.photoTime(f))

private fun fmtDateMs(ms: Long): String =
    java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))

private fun toast(context: android.content.Context, msg: String) =
    AppToast.post(msg)

private fun fmtSize(f: File): String {
    val kb = f.length() / 1024.0
    return if (kb < 1024) "%.0f Ko".format(kb) else "%.1f Mo".format(kb / 1024.0)
}

fun loadRotatedBitmap(context: android.content.Context, file: java.io.File, maxDim: Int = 1600, rotation: Int? = null, forceOriginal: Boolean = false): android.graphics.Bitmap? {
    val src = if (forceOriginal) file else CapturesStore.displayFile(context, file)
    val b = CapturesStore.decodeBitmap(src, maxDim) ?: return null
    val rot = rotation ?: OcrSelectionStore.loadRotation(context, file.name)
    return if (rot % 360 == 0) b else rotateBitmapTop(b, rot.toFloat())
}

/** Rectangle de recadrage (proportions l,t,r,b ∈ 0..1) → pixels dans un bitmap w×h. Plein cadre si null. */
internal fun cropRectOf(w: Int, h: Int, crop: FloatArray?): android.graphics.Rect {
    if (crop == null || crop.size != 4 || w <= 0 || h <= 0) return android.graphics.Rect(0, 0, w, h)
    val l = crop[0].coerceIn(0f, 1f); val t = crop[1].coerceIn(0f, 1f)
    val r = crop[2].coerceIn(0f, 1f); val b = crop[3].coerceIn(0f, 1f)
    val x = (l * w).toInt().coerceIn(0, w - 1)
    val y = (t * h).toInt().coerceIn(0, h - 1)
    val rw = ((r - l) * w).toInt().coerceIn(1, w - x)
    val rh = ((b - t) * h).toInt().coerceIn(1, h - y)
    return android.graphics.Rect(x, y, x + rw, y + rh)
}

/** Recadre un bitmap ; retourne `src` lui-même quand aucun recadrage (ou plein cadre) n'est demandé. */
internal fun cropBitmap(src: android.graphics.Bitmap, crop: FloatArray?): android.graphics.Bitmap {
    if (crop == null || crop.size != 4) return src
    val r = cropRectOf(src.width, src.height, crop)
    if (r.left == 0 && r.top == 0 && r.right >= src.width && r.bottom >= src.height) return src
    return runCatching { android.graphics.Bitmap.createBitmap(src, r.left, r.top, r.width(), r.height()) }.getOrDefault(src)
}

/**
 * Fichier réellement lu pour une image intégrée (PDF, HTML) : le dérivé de `scans_opt/` quand on
 * demande du compressé, sinon l'original. Un dérivé absent retombe sur l'original — l'image ne
 * doit jamais manquer dans un document, seule sa définition change.
 */
internal fun sourceImage(context: android.content.Context, f: File, images: ImageSet): File {
    if (images != ImageSet.COMPRESSEES) return f
    val opt = File(CapturesStore.optDir(context), f.name)
    return if (opt.isFile && opt.canRead()) opt else f
}

/** Bitmap pour les PDF : fichier réel (pas le dérivé), orientation EXIF + rotation mémorisée + recadrage. */
internal fun loadPdfBitmap(context: android.content.Context, file: java.io.File, maxDim: Int, crop: FloatArray?): android.graphics.Bitmap? {
    val b = CapturesStore.decodeBitmap(file, maxDim) ?: return null
    val rot = ((OcrSelectionStore.loadRotation(context, file.name)) % 360 + 360) % 360
    val rotated = if (rot == 0) b else rotateBitmapTop(b, rot.toFloat())
    return cropBitmap(rotated, crop)
}

/**
 * Rendu JPEG **effectif** d'une capture pour le partage / l'enregistrement image (NDF 7b) :
 * rotation mémorisée + recadrage effectif (`#crop` manuel sinon quad `#quad`).
 *
 * Non destructif : le JPEG source et le dérivé d'affichage ne sont jamais modifiés, on écrit une
 * copie rendue dans [dest]. Sans rotation ni recadrage, le dérivé d'affichage est copié tel quel
 * (rendu inchangé, aucune ré-encodage JPEG).
 */
private fun renderCaptureJpeg(
    context: android.content.Context,
    file: java.io.File,
    dest: java.io.File,
    crop: FloatArray?,
    rotation: Int,
    maxDim: Int = 2048,
): java.io.File? {
    val rot = ((rotation % 360) + 360) % 360
    // Les notes dynamiques de la capture sont brûlées dans le JPEG : un partage « image » emporte
    // les notes avec lui, pas seulement les formats texte/PDF/HTML.
    val notes = runCatching { NotesCapture.texte(CaptureNotes.load(context, file.name)) }.getOrNull()
    if (crop == null && rot == 0 && notes == null) {
        val src = CapturesStore.displayFile(context, file)
        return if (runCatching { src.copyTo(dest, overwrite = true) }.isSuccess) dest else null
    }
    // Recadrage/rotation ⇒ décodage à la résolution native du dérivé (sinon le recadrage hérite du
    // sous-échantillonnage inSampleSize et perd la moitié de sa résolution).
    val bmp = loadRotatedBitmap(context, file, renderDecodeMaxDim(crop, rot, maxDim), rot) ?: return null
    val recadre = cropBitmap(bmp, crop)
    val rendu = if (notes != null) appendNotesBand(recadre, notes) else recadre
    val ok = runCatching {
        java.io.FileOutputStream(dest).use { out -> rendu.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, out) }
    }.isSuccess
    if (rendu !== recadre) rendu.recycle()
    if (recadre !== bmp) recadre.recycle()
    bmp.recycle()
    return if (ok) dest else null
}

/**
 * Ajoute sous l'image un bandeau blanc « NOTES » avec le texte des notes dynamiques de la
 * capture. Rendu vectoriel (StaticLayout) : pas de dépendance supplémentaire. Ne modifie jamais
 * le bitmap source.
 */
private fun appendNotesBand(src: android.graphics.Bitmap, notes: String): android.graphics.Bitmap {
    val w = src.width
    val pad = (w * 0.04f).toInt().coerceAtLeast(16)
    val textSizePx = (w / 42f).coerceAtLeast(24f)
    val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(33, 33, 33)
        textSize = textSizePx
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.NORMAL)
    }
    val headerPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(97, 97, 97)
        this.textSize = paint.textSize * 0.72f
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT_BOLD, android.graphics.Typeface.BOLD)
        letterSpacing = 0.12f
    }
    val textWidth = w - 2 * pad
    val layout = android.text.StaticLayout.Builder
        .obtain(notes, 0, notes.length, paint, textWidth)
        .setLineSpacing(0f, 1.18f)
        .build()
    val headerH = (headerPaint.textSize * 1.6f).toInt()
    val bandH = pad + headerH + layout.height + pad
    val out = android.graphics.Bitmap.createBitmap(w, src.height + bandH, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(out)
    canvas.drawColor(android.graphics.Color.WHITE)
    canvas.drawBitmap(src, 0f, 0f, null)
    canvas.drawText("NOTES", pad.toFloat(), src.height + pad + headerH * 0.62f, headerPaint)
    canvas.save()
    canvas.translate(pad.toFloat(), src.height + pad + headerH.toFloat())
    layout.draw(canvas)
    canvas.restore()
    return out
}

fun rotateBitmapTop(src: android.graphics.Bitmap, degrees: Float): android.graphics.Bitmap {
    if (degrees % 360f == 0f) return src
    val m = android.graphics.Matrix().apply { postRotate(degrees) }
    val bounds = android.graphics.RectF(0f, 0f, src.width.toFloat(), src.height.toFloat())
    m.mapRect(bounds)
    val out = android.graphics.Bitmap.createBitmap(bounds.width().toInt(), bounds.height().toInt(), android.graphics.Bitmap.Config.ARGB_8888)
    m.postTranslate(-bounds.left, -bounds.top)
    val c = android.graphics.Canvas(out)
    c.drawColor(android.graphics.Color.WHITE)
    c.drawBitmap(src, m, null)
    return out
}

/** Surbrillance de drop sans changer la chaîne de modifiers (évite le détachement du nœud porteur du geste). */
@Composable
private fun Modifier.dropHighlight(active: Boolean, radius: Float = 12f, strokeDp: Float = 2f): Modifier =
    this.drawWithContent {
        drawContent()
        if (active) {
            drawRoundRect(
                color = Couleur.primary,
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeDp.dp.toPx())
            )
        }
    }

@Composable
fun GroupMenu(onRename: (() -> Unit)?, onCover: (() -> Unit)?, onShare: (() -> Unit)?, onUngroup: (() -> Unit)?, onDelete: () -> Unit, onNewSubgroup: (() -> Unit)?, onEdit: (() -> Unit)? = null, buttonSize: Dp = 48.dp, iconSize: Dp = 24.dp) {
    var open by remember { mutableStateOf(false) }
    @Composable
    fun item(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, action: (() -> Unit)?, tint: androidx.compose.ui.graphics.Color? = null) {
        if (action != null) DropdownMenuItem(
            leadingIcon = { Icon(icon, contentDescription = null, tint = tint ?: androidx.compose.material3.LocalContentColor.current) },
            text = { Text(label, color = tint ?: androidx.compose.ui.graphics.Color.Unspecified) },
            onClick = { open = false; action() }
        )
    }
    Box {
        IconButton(modifier = Modifier.size(buttonSize), onClick = { open = true }) {
            Icon(Icons.Outlined.MoreVert, contentDescription = "Options du groupe", modifier = Modifier.size(iconSize))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            item(Icons.AutoMirrored.Outlined.ReceiptLong, "Fiche du groupe…", onEdit)
            item(Icons.Outlined.DriveFileRenameOutline, "Renommer…", onRename)
            item(Icons.Outlined.CreateNewFolder, "Nouveau sous-groupe…", onNewSubgroup)
            item(Icons.Outlined.AddPhotoAlternate, "Image de couverture…", onCover)
            item(Icons.Outlined.Share, "Partager / Exporter…", onShare)
            item(Icons.Outlined.LinkOff, "Dégrouper (garder les photos)", onUngroup)
            HorizontalDivider()
            item(Icons.Outlined.DeleteOutline, "Supprimer le groupe et ses photos", onDelete, MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun DragHandleIcon(onDragStart: (Rect?) -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var handleBounds by remember { mutableStateOf<Rect?>(null) }
    // Zone tactile 40 dp transparente ; la pastille visuelle (30 dp, fond 40 %) est centrée dedans.
    // `handleBounds` = zone tactile entière, pour que le drop/drag suive le doigt même hors pastille.
    Box(
        modifier = modifier
            .size(40.dp)
            .onGloballyPositioned { handleBounds = it.boundsInRoot() }
            .dragHandleGesture(
                onHold = { if (Settings.hapticsEnabled(ctx)) haptics.performHapticFeedback(HapticFeedbackType.LongPress); onDragStart(handleBounds) }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(30.dp).background(Color(0x66000000), Rayons.Circle),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Outlined.DragIndicator,
                contentDescription = "Maintenir puis glisser pour déplacer",
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun groupCountText(group: CaptureGroup, subCount: Int, totalPages: Int = group.pages.size): String {
    val base = if (totalPages <= 1) "1 page" else "$totalPages page(s)"
    return if (subCount > 0) base + if (subCount == 1) " · 1 sous-dossier" else " · $subCount sous-dossiers"
    else base
}

@Composable
private fun GroupThumb(group: CaptureGroup, modifier: Modifier = Modifier, rounded: Boolean = true, showBadge: Boolean = true, folderBadge: Boolean = true, subCount: Int = 0,
                       crops: Map<String, FloatArray> = emptyMap()) {
    val context = LocalContext.current
    val scansDir = remember { CapturesStore.scansDir(context) }
    val first = remember(group.pages, group.cover) { GroupsStore.effectiveCover(group, scansDir) }
        ?.let { File(scansDir, it).takeIf { f -> f.exists() } }
    val crop = first?.let { crops[it.name] }
    val cropKey = crop?.takeIf { it.size == 4 }?.joinToString(",") { "%.4f".format(it) } ?: ""
    val bmp = remember(first?.absolutePath, group.pages, cropKey) {
        first?.let { f -> ThumbCache.load(context, f, 512, crop = crop) }?.asImageBitmap()
    }
    Box(modifier
        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), RoundedCornerShape(if (rounded) 12.dp else 0.dp))
        .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.75f), RoundedCornerShape(if (rounded) 12.dp else 0.dp))
        .clipToBounds()) {
        if (bmp != null) {
            Image(bitmap = bmp, contentDescription = group.name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color(0x33000000)))
        } else {
            Icon(Icons.Outlined.Folder, contentDescription = null,
                modifier = Modifier.align(Alignment.Center).size(44.dp),
                tint = MaterialTheme.colorScheme.primary)
        }
        if (showBadge && folderBadge) {
            Icon(Icons.Outlined.Folder, contentDescription = "Groupe", tint = Couleur.primary,
                modifier = Modifier.align(Alignment.TopStart).padding(4.dp).size(18.dp)
                    .background(Color(0x99000000), androidx.compose.foundation.shape.CircleShape).padding(2.dp))
        }
        if (showBadge && crop != null) {
            CropBadge(
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                    .background(Color(0x99000000), androidx.compose.foundation.shape.CircleShape).padding(2.dp)
            )
        }
        Text("${group.pages.size + subCount}", color = Color.White, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                .background(Color(0xCC000000), Rayons.Small)
                .padding(horizontal = 6.dp, vertical = 1.dp))
    }
}

private fun Modifier.tapOrLongPress(onTap: () -> Unit, onLongPress: () -> Unit, onDoubleTap: (() -> Unit)? = null, clickLabel: String = "Ouvrir"): Modifier =
    this
        .semantics {
            role = Role.Button
            onClick(label = clickLabel) { onTap(); true }
        }
        .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }, onLongPress = { onLongPress() }, onDoubleTap = { onDoubleTap?.invoke() }) }

// onDrag reçoit la position LOCALE du doigt (le parent convertit en coordonnées racine)
private fun Modifier.dragHandleGesture(onHold: () -> Unit): Modifier =
    this.pointerInput(Unit) {
        val slop = viewConfiguration.touchSlop
        val holdMs = 400L
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // Phase 1 : maintenir immobile ~400 ms pour armer le drag (sinon ce n'est pas un drag)
            var armed = false
            val deadline = System.currentTimeMillis() + holdMs
            while (!armed) {
                val remaining = deadline - System.currentTimeMillis()
                val ev = withTimeoutOrNull(remaining.coerceAtLeast(1L)) { awaitPointerEvent() }
                if (ev == null) {
                    armed = true
                    onHold()
                    break
                }
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: continue
                if (!ch.pressed) return@awaitEachGesture
                if ((ch.position - down.position).getDistance() > slop) return@awaitEachGesture
            }
            // Phase 2 : consommer tout jusqu'au relâchement, sans logique — le suivi est fait par la racine
            while (true) {
                val ev = awaitPointerEvent()
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: continue
                ev.changes.forEach { it.consume() }
                if (!ch.pressed) return@awaitEachGesture
            }
        }
    }

/** Suivi raciné du drag : actif seulement quand `armed()` est vrai ; suit le doigt jusqu'au relâchement. */
private fun Modifier.dragTrackerGesture(armed: () -> Boolean, onMove: (Offset) -> Unit, onDrop: (Offset) -> Unit): Modifier =
    this.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val id = down.id
            // attendre l'armement (hold sur la poignée) ; ne rien consommer avant
            while (true) {
                val ev = awaitPointerEvent()
                val ch = ev.changes.firstOrNull { it.id == id }
                if (ch == null || !ch.pressed) return@awaitEachGesture
                if (armed()) break
            }
            while (true) {
                val ev = awaitPointerEvent()
                val ch = ev.changes.firstOrNull { it.id == id } ?: continue
                ev.changes.forEach { it.consume() }
                if (!ch.pressed) { onDrop(ch.position); return@awaitEachGesture }
                onMove(ch.position)
            }
        }
    }

@Composable
private fun ExpandChevron(expanded: Boolean, onClick: (() -> Unit)? = null) {
    val label = if (expanded) "Replier le groupe" else "Déplier le groupe"
    @Composable
    fun visual() {
        Box(
            Modifier.size(28.dp).background(Color(0x99000000), androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
    }
    if (onClick != null) {
        // Zone tactile 40 dp, visuel 28 dp (les modes liste utilisent ExpandChevronButton à gauche).
        Box(
            Modifier.size(40.dp).clickable(onClickLabel = label, onClick = onClick),
            contentAlignment = Alignment.Center
        ) { visual() }
    } else visual()
}

/** Chevron d'explorateur placé à gauche de la vignette/nom (LIST/COMPACT) : zone de tap 40 dp, rotation plié/déplié. */
@Composable
private fun ExpandChevronButton(expanded: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = if (expanded) "Replier le groupe" else "Déplier le groupe"
    val angle by animateFloatAsState(if (expanded) 90f else 0f, label = "chevron")
    Box(
        modifier = modifier.size(40.dp).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = angle }
        )
    }
}

@Composable
private fun FicheGroupButton(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onOpen,
        modifier = modifier.size(48.dp).background(Color(0xB3000000), androidx.compose.foundation.shape.CircleShape)) {
        Icon(Icons.AutoMirrored.Outlined.ReceiptLong,
            contentDescription = "Ouvrir la fiche du groupe",
            tint = Color(0xFFE8F4FF),
            modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun GroupGridItem(group: CaptureGroup, selectionMode: Boolean, isChecked: Boolean, expanded: Boolean,
                          isActive: Boolean, onActivate: () -> Unit,
                          onToggle: () -> Unit, onOpen: () -> Unit, onLongPress: () -> Unit,
                          onRename: () -> Unit, onCover: () -> Unit, onShare: () -> Unit, onUngroup: () -> Unit, onDelete: () -> Unit,
                          onNewSubgroup: () -> Unit, onEdit: () -> Unit,
                          onDragStart: (Rect?) -> Unit,
                          dragging: Boolean = false, depth: Int = 0, subCount: Int = 0, totalPages: Int = -1,
                          crops: Map<String, FloatArray> = emptyMap()) {
    Column(horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().alpha(if (dragging) 0.35f else 1f)) {
        Box(Modifier.then(if (isActive || isChecked) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, Rayons.Medium) else Modifier)) {
            GroupThumb(group, Modifier.fillMaxWidth().aspectRatio(1f).tapOrLongPress(
            onTap = { if (selectionMode) onToggle() else onActivate() },
            onLongPress = onLongPress,
            onDoubleTap = { if (!selectionMode) onEdit() }, clickLabel = "Ouvrir le groupe"), showBadge = !selectionMode, subCount = subCount, crops = crops)
            if (selectionMode) {
                Checkbox(checked = isChecked, onCheckedChange = { onToggle() }, modifier = Modifier.align(Alignment.TopStart).semantics { contentDescription = "Sélectionner le groupe ${group.name}" })
            } else {
                Box(Modifier.align(Alignment.TopStart).padding(2.dp)) { FicheGroupButton(onEdit) }
                Box(Modifier.align(Alignment.TopEnd)) {
                    GroupMenu(onRename = onRename, onCover = onCover, onShare = onShare, onUngroup = onUngroup, onDelete = onDelete, onNewSubgroup = onNewSubgroup, onEdit = { onEdit() })
                }
            }
            Box(Modifier.align(Alignment.BottomStart).padding(4.dp)) { ExpandChevron(expanded, onOpen) }
            if (selectionMode) DragHandleIcon(onDragStart, Modifier.align(Alignment.BottomEnd).padding(2.dp))
        }
        Text((if (depth > 0) "↳ ".repeat(depth) else "") + group.name, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = if (selectionMode) Modifier else Modifier.clickable { onRename() })
        Text("${groupCountText(group, subCount, totalPages.takeIf { it >= 0 } ?: group.pages.size)} · ${fmtDateMs(CapturesStore.newestPageTime(LocalContext.current, group.pages, group.createdAt))}",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/**
 * Guides d'arbre façon explorateur : un niveau = 20 dp. `continues[k]` indique si le trait
 * vertical du niveau k continue sous la ligne (faux = fin de branche pour le dernier enfant).
 * Le dernier niveau porte le coude horizontal qui relie l'entrée au trait de son parent.
 */
@Composable
private fun TreeGuides(continues: List<Boolean>) {
    val line = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val stroke = 1.6.dp
    continues.forEachIndexed { level, cont ->
        val ownLevel = level == continues.lastIndex
        Box(
            Modifier.width(20.dp).fillMaxHeight().drawBehind {
                val x = 8.dp.toPx()
                val w = stroke.toPx()
                val cy = size.height / 2f
                if (ownLevel) {
                    // Montée jusqu'au centre (+ descente si un frère suit), puis coude vers l'entrée.
                    drawLine(line, Offset(x, 0f), Offset(x, if (cont) size.height else cy), strokeWidth = w)
                    drawLine(line, Offset(x, cy), Offset(20.dp.toPx(), cy), strokeWidth = w)
                } else if (cont) {
                    drawLine(line, Offset(x, 0f), Offset(x, size.height), strokeWidth = w)
                }
            }
        )
    }
}

@Composable
private fun GroupListRow(group: CaptureGroup, selectionMode: Boolean, isChecked: Boolean, expanded: Boolean,
                         isActive: Boolean, onActivate: () -> Unit,
                         onToggle: () -> Unit, onOpen: () -> Unit, onLongPress: () -> Unit,
                         onRename: () -> Unit, onCover: () -> Unit, onShare: () -> Unit, onUngroup: () -> Unit, onDelete: () -> Unit,
                         onNewSubgroup: () -> Unit, onEdit: () -> Unit,
                         onDragStart: (Rect?) -> Unit,
                         dragging: Boolean = false, depth: Int = 0, subCount: Int = 0, totalPages: Int = -1,
                         crops: Map<String, FloatArray> = emptyMap(), compact: Boolean = false,
                         branch: List<Boolean> = emptyList()) {
    val rowMin = if (compact) 44.dp else 48.dp
    val thumbSize = if (compact) 36.dp else 40.dp
    val vPad = if (compact) 1.dp else 2.dp
    val meta = "${groupCountText(group, subCount, totalPages.takeIf { it >= 0 } ?: group.pages.size)} · ${fmtDateMs(CapturesStore.newestPageTime(LocalContext.current, group.pages, group.createdAt))}"
    Row(
        Modifier.fillMaxWidth().heightIn(min = rowMin).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TreeGuides(if (branch.size == depth) branch else List(depth) { true })
        Row(
        Modifier.weight(1f)
            .alpha(if (dragging) 0.35f else 1f)
            .clipToBounds()
            .background(MaterialTheme.colorScheme.primary.copy(alpha = if (isActive || isChecked) 0.25f else 0.09f), Rayons.Medium)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = if (isActive || isChecked) 1f else 0.22f), Rayons.Medium)
            .tapOrLongPress(
            onTap = { if (selectionMode) onToggle() else onActivate() },
            onLongPress = onLongPress,
            onDoubleTap = { if (!selectionMode) onEdit() }, clickLabel = "Ouvrir le groupe")
            .padding(vertical = vPad, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Checkbox(checked = isChecked, onCheckedChange = { onToggle() }, modifier = Modifier.size(36.dp).semantics { contentDescription = "Sélectionner le groupe ${group.name}" })
        }
        // Chevron à gauche : lecture explorateur parent → enfants (zone de tap 40 dp).
        ExpandChevronButton(expanded, onOpen)
        GroupThumb(group, Modifier.size(thumbSize), showBadge = !selectionMode, folderBadge = false, subCount = subCount, crops = crops)
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (expanded) Icons.Outlined.FolderOpen else Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(if (compact) 14.dp else 16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(group.name,
                    style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = if (selectionMode) Modifier else Modifier.weight(1f, fill = false).clickable { onRename() })
            }
            Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (selectionMode) DragHandleIcon(onDragStart)
        if (!selectionMode) IconButton(onClick = onEdit, modifier = Modifier.size(40.dp)) {
            Icon(Icons.AutoMirrored.Outlined.ReceiptLong, contentDescription = "Ouvrir la fiche du groupe",
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        }
        if (!selectionMode) {
            GroupMenu(onRename = onRename, onCover = onCover, onShare = onShare, onUngroup = onUngroup, onDelete = onDelete, onNewSubgroup = onNewSubgroup, onEdit = { onEdit() }, buttonSize = 40.dp, iconSize = 20.dp)
        }
    }
    }
}

@Composable
private fun GroupDetailCard(group: CaptureGroup, selectionMode: Boolean, isChecked: Boolean, expanded: Boolean,
                            isActive: Boolean, onActivate: () -> Unit,
                            onToggle: () -> Unit, onOpen: () -> Unit, onLongPress: () -> Unit,
                            onRename: () -> Unit, onCover: () -> Unit, onShare: () -> Unit, onUngroup: () -> Unit, onDelete: () -> Unit,
                            onNewSubgroup: () -> Unit, onEdit: () -> Unit,
                            onDragStart: (Rect?) -> Unit,
                            dragging: Boolean = false, depth: Int = 0, subCount: Int = 0, totalPages: Int = -1,
                            crops: Map<String, FloatArray> = emptyMap(), branch: List<Boolean> = emptyList()) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        TreeGuides(if (branch.size == depth) branch else List(depth) { true })
        Card(
        modifier = Modifier.weight(1f).alpha(if (dragging) 0.35f else 1f).tapOrLongPress(
            onTap = { if (selectionMode) onToggle() else onActivate() },
            onLongPress = onLongPress,
            onDoubleTap = { if (!selectionMode) onEdit() }, clickLabel = "Ouvrir le groupe"),
        shape = Rayons.Medium,
        border = androidx.compose.foundation.BorderStroke(if (isActive || isChecked) 2.5.dp else 1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = if (isActive || isChecked) 1f else 0.35f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = if (isActive || isChecked) 0.22f else 0.08f))
    ) {
        Column {
            Box {
                GroupThumb(group, Modifier.fillMaxWidth().height(80.dp), showBadge = !selectionMode, subCount = subCount, crops = crops)
                if (selectionMode) {
                    Checkbox(checked = isChecked, onCheckedChange = { onToggle() },
                        modifier = Modifier.align(Alignment.TopStart).padding(4.dp).semantics { contentDescription = "Sélectionner le groupe ${group.name}" })
                } else {
                    Box(Modifier.align(Alignment.TopStart).padding(6.dp)) { FicheGroupButton(onEdit) }
                    Box(Modifier.align(Alignment.TopEnd)) {
                        GroupMenu(onRename = onRename, onCover = onCover, onShare = onShare, onUngroup = onUngroup, onDelete = onDelete, onNewSubgroup = onNewSubgroup, onEdit = { onEdit() })
                    }
                }
                Box(Modifier.align(Alignment.BottomStart).padding(8.dp)) { ExpandChevron(expanded, onOpen) }
                if (selectionMode) DragHandleIcon(onDragStart, Modifier.align(Alignment.BottomEnd).padding(2.dp))
            }
            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(group.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = if (selectionMode) Modifier else Modifier.clickable { onRename() })
                    Text("${groupCountText(group, subCount, totalPages.takeIf { it >= 0 } ?: group.pages.size)} · ${fmtDateMs(CapturesStore.newestPageTime(LocalContext.current, group.pages, group.createdAt))}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // SN du groupe : une liaison validée couvre TOUTES les captures du groupe,
                    // y compris celles où l'OCR n'a rien lu. Sans liaison, on montre le SN détecté
                    // sur plusieurs pages sans l'appliquer.
                    val ctxSn = LocalContext.current
                    var snRev by remember(group.id) { mutableStateOf(0) }
                    var showModel by remember(group.id) { mutableStateOf(false) }
                    if (showModel) {
                        FicheModelSheet(
                            modelId = FicheModelStore.DEFAULT_GROUP_ID,
                            onDismiss = { showModel = false },
                            onChanged = { snRev++ },
                        )
                    }
                    val snState = remember(group.id, group.pages.size, snRev) {
                        val linked = SnLinkStore.snOf(ctxSn, group.id)
                        if (linked != null) Triple(linked, null, 0)
                        else {
                            val d = SnLinkStore.vote(group.pages.map {
                                SnDetect.fromText(ctxSn, OcrSelectionStore.loadText(ctxSn, it))
                            })
                            Triple(null, d?.sn, d?.votes ?: 0)
                        }
                    }
                    when {
                        snState.first != null -> {
                            // Champ principal du modèle : mis en évidence, trouvé ou non dans la base.
                            val linkedSn = snState.first!!
                            val model = remember(group.id, snRev) {
                                FicheModelStore.byId(ctxSn, FicheModelStore.DEFAULT_GROUP_ID)
                            }
                            val inBase = remember(linkedSn, model?.primary) {
                                runCatching { com.ric.scantoutv5.wo.FichesMachines.findBySn(ctxSn, linkedSn) }
                                    .getOrNull()
                            }
                            val primaryLabel = model?.fields?.firstOrNull { it.source == model.primary }?.label ?: "SN"
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(8.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(if (inBase != null) Couleur.success else Couleur.warning)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (inBase != null) "$primaryLabel ${snState.first} · trouvé en base"
                                    else "$primaryLabel ${snState.first} · introuvable en base",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (inBase != null) Couleur.success else Couleur.warning,
                                    maxLines = 1,
                                    modifier = Modifier.combinedClickable(
                                        onClick = {
                                            SnLinkStore.unlink(ctxSn, group.id)
                                            snRev++
                                            AppToast.post("SN délié du groupe ${group.name}")
                                        },
                                        onLongClick = { showModel = true },
                                    ),
                                )
                            }
                            // Champs complémentaires du modèle : une ligne compacte par champ
                            // RENSEIGNÉ seulement — une fiche ne grandit pas avec les champs vides.
                            if (model != null && inBase != null) {
                                FicheValues.resolve(model, inBase)
                                    .filter { it.source != model.primary && it.found && it.text != null }
                                    .take(2)
                                    .forEach { v ->
                                        Text(
                                            "${v.label} : ${v.text}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            modifier = Modifier.padding(start = 14.dp),
                                        )
                                    }
                            }
                        }
                        snState.second != null -> Text(
                            "SN détecté ${snState.second} (${snState.third} lectures) — toucher pour lier",
                            style = MaterialTheme.typography.labelSmall,
                            color = Couleur.warning,
                            maxLines = 1,
                            modifier = Modifier.clickable {
                                SnLinkStore.link(ctxSn, group.id, snState.second!!)
                                snRev++
                                AppToast.post("SN ${snState.second} lié à ${group.name}")
                            },
                        )
                    }
                }
            }
        }
        }
    }
}

private sealed class HistEntry { abstract val key: String; abstract val time: Long; abstract val depth: Int }
private class CaptureEntry(val file: File, override val depth: Int = 0) : HistEntry() {
    override val key get() = "f:" + file.name
    override val time get() = CapturesStore.photoTime(file)
}
private class GroupEntry(val group: CaptureGroup, override val depth: Int = 0, val oldest: Long) : HistEntry() {
    override val key get() = "g:" + group.id
    override val time get() = oldest
}


/** Badge discret « recadrée » sur une vignette. */
@Composable
private fun CropBadge(modifier: Modifier = Modifier, sizeDp: Int = 16, tint: Color = Couleur.primary) {
    Icon(
        Icons.Outlined.Crop,
        contentDescription = "Capture recadrée",
        modifier = modifier.size(sizeDp.dp),
        tint = tint
    )
}

/** Badge discret « note » : la capture porte une note dynamique (stockée avec son OCR). */
@Composable
private fun NoteBadge(modifier: Modifier = Modifier, sizeDp: Int = 16) {
    Icon(
        Icons.AutoMirrored.Outlined.StickyNote2,
        contentDescription = "Note",
        modifier = modifier.size(sizeDp.dp),
        tint = Color(0xFFFFC857)
    )
}

/** Badge discret « fiche NDF » : fiche en cours (créée automatiquement, teinte tertiaire) ou dispo. */
@Composable
internal fun NdfBadge(badge: BadgeNdf, modifier: Modifier = Modifier, sizeDp: Int = 16) {
    val enCours = badge == BadgeNdf.EN_COURS
    Icon(
        Icons.AutoMirrored.Outlined.ReceiptLong,
        contentDescription = if (enCours) "Fiche NDF en cours" else "Fiche NDF disponible",
        modifier = modifier.size(sizeDp.dp),
        tint = if (enCours) MaterialTheme.colorScheme.tertiary else Couleur.primary,
    )
}

/** Vignette décodée en arrière-plan (cache disque + LRU mémoire). */
@Composable
private fun rememberThumb(context: Context, file: java.io.File, rotation: Int, maxDim: Int, crop: FloatArray? = null): androidx.compose.ui.graphics.ImageBitmap? {
    val cropKey = crop?.takeIf { it.size == 4 }?.joinToString(",") { "%.4f".format(it) } ?: ""
    val state = androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null, file.absolutePath, file.lastModified(), rotation, maxDim, cropKey
    ) {
        value = kotlinx.coroutines.withContext(Dispatchers.IO) {
            ThumbCache.load(context, file, maxDim, rotation, crop)?.asImageBitmap()
        }
    }
    return state.value
}

// Chemin complet d'un groupe (racine → groupe), séparateur « › » ; null si le groupe n'existe plus.
internal fun groupPathLabel(groups: List<CaptureGroup>, id: String?): String? {
    if (id == null) return null
    val byId = groups.associateBy { it.id }
    val parts = mutableListOf<String>()
    var cur: CaptureGroup? = byId[id]
    var guard = 0
    while (cur != null && guard++ < 64) {
        parts.add(0, cur.name)
        cur = cur.parentId?.let { byId[it] }
    }
    return if (parts.isEmpty()) null else parts.joinToString(" › ")
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CapturesScreen(onBack: () -> Unit, onOpenTemplates: (() -> Unit)? = null, onOpenBase: (() -> Unit)? = null, focusName: String? = null) {
    val context = LocalContext.current
    var captures by remember { mutableStateOf(CapturesStore.list(context)) }
    var orderMode by remember { mutableStateOf(Settings.orderMode(context)) }
    // Filtre « groupe actif » : session seulement (pas persisté) ; actif = liste limitée au sous-arbre.
    var filterActiveOnly by remember { mutableStateOf(false) }
    // Types de capture (PHOTO/ÉTIQUETTE/TICKET/DOCUMENT) pour le tri « Type » : une seule lecture JSON.
    val captureTypes = remember(captures) { CaptureTypeStore.load(context) }
    val manualOrder = remember { mutableStateOf(Settings.manualOrder(context)) }
    fun entryKey(e: HistEntry): String = when (e) {
        is CaptureEntry -> "f:" + e.file.name
        is GroupEntry -> "g:" + e.group.id
    }
    fun typeRank(e: HistEntry): Int = when (e) {
        is CaptureEntry -> captureTypes[e.file.name]?.ordinal ?: 99
        // Groupe : rang de sa page la mieux classée (un groupe de tickets avant un groupe de photos).
        is GroupEntry -> e.group.pages.mapNotNull { captureTypes[it]?.ordinal }.minOrNull() ?: 99
    }
    fun sortItems(items: List<HistEntry>): List<HistEntry> = when (orderMode) {
        Settings.ORDER_DATE_ASC -> items.sortedBy { it.time }
        Settings.ORDER_NAME -> items.sortedWith(compareBy({ when (it) {
            is CaptureEntry -> it.file.name.lowercase()
            is GroupEntry -> it.group.name.lowercase()
        } }, { it.time }))
        // Types absents (capture_types.json vide) → tout à égalité, départage par date décroissante.
        Settings.ORDER_TYPE -> items.sortedWith(compareBy({ typeRank(it) }, { -it.time }))
        Settings.ORDER_CUSTOM -> {
            val idx = manualOrder.value.withIndex().associate { it.value to it.index }
            items.sortedWith(compareBy({ idx[entryKey(it)] ?: Int.MAX_VALUE }, { -it.time }))
        }
        else -> items.sortedByDescending { it.time }
    }
    var groups by remember { mutableStateOf(GroupsStore.list(context)) }
    var activeGroupId by remember { mutableStateOf(GroupsStore.activeGroupId(context)) }
    fun markGroupActive(id: String) {
        android.util.Log.d("ScantoutGroup", "history markGroupActive id=$id (name=${groups.firstOrNull { it.id == id }?.name ?: "?"})")
        GroupsStore.setActiveGroupId(context, id)
        activeGroupId = id
        GroupsStore.list(context).firstOrNull { it.id == id }?.let { toast(context, "« ${it.name} » = groupe actif caméra") }
    }
    fun toggleActiveGroup(g: CaptureGroup) {
        if (activeGroupId == g.id) {
            // Pas de désélection : le groupe actif reste actif tant qu'un autre n'est pas choisi (ou qu'il n'est pas supprimé).
            toast(context, "« ${g.name} » reste le groupe actif caméra")
            return
        }
        GroupsStore.setActiveGroupId(context, g.id)
        activeGroupId = g.id
        toast(context, "« ${g.name} » = groupe actif caméra")
    }
    var expandedGroups by remember { mutableStateOf(Settings.expandedGroups(context)) }
    fun setExpanded(ids: Set<String>) { expandedGroups = ids; Settings.setExpandedGroups(context, ids) }
    var renameGroup by remember { mutableStateOf<CaptureGroup?>(null) }
    var editGroupId by remember { mutableStateOf<String?>(null) }
    var coverGroup by remember { mutableStateOf<CaptureGroup?>(null) }
    var deleteGroup by remember { mutableStateOf<CaptureGroup?>(null) }
    var movePicker by remember { mutableStateOf(false) }
    var actionsSheetOpen by remember { mutableStateOf(false) }
    /** Renommage groupé de la sélection (nom de base + numérotation). */
    var bulkRenameOpen by remember { mutableStateOf(false) }
    var historyGroupPickerOpen by remember { mutableStateOf(false) }
    var showNewGroupFromSel by remember { mutableStateOf(false) }
    var showNewParentFromSel by remember { mutableStateOf(false) }
    var newSubGroupOf by remember { mutableStateOf<CaptureGroup?>(null) }
    var createAtRoot by remember { mutableStateOf(false) }
    var newGroupFromPicker by remember { mutableStateOf(false) }
    var pickerParentId by remember { mutableStateOf<String?>(null) }
    val activeGroupForCreate = groups.firstOrNull { it.id == activeGroupId }

    // --- Export local : état UNIQUE porté par ExportManager (process-wide) ---
    val exportState by ExportManager.state.collectAsState()
    val exportRunning = exportState as? ExportUiState.Running
    val exportInFlight = exportRunning != null
    val exportProgress = exportRunning?.fraction ?: -1f
    val exportLabel = when {
        exportRunning == null -> ""
        exportRunning.known -> "Export local… ${exportRunning.done}/${exportRunning.total} · ${exportRunning.label}"
        else -> exportRunning.label
    }
    fun runLocalExport() {
        if (exportInFlight) return
        // Le Manager refuse un second export : l'écran observe alors celui qui tourne déjà.
        ExportManager.start(context, ExportTarget.All) { msg -> toast(context, msg) }
    }
    fun refreshGroups() {
        groups = GroupsStore.list(context)
        val ids = groups.map { it.id }.toSet()
        if (!ids.containsAll(expandedGroups)) {
            setExpanded(expandedGroups.intersect(ids))
        }
    }
    // Même effet que la ligne « Sans groupe » du sélecteur.
    fun clearActiveGroup() {
        GroupsStore.setActiveGroupId(context, null)
        activeGroupId = null
        filterActiveOnly = false
        refreshGroups()
        toast(context, "Capture sans groupe")
    }
    var expandScrollTarget by remember { mutableStateOf<String?>(null) }
    fun toggleExpand(id: String) {
        val expanding = id !in expandedGroups
        setExpanded(if (expanding) expandedGroups + id else expandedGroups - id)
        if (expanding) expandScrollTarget = id
    }

    // --- glisser-déposer : réordonner les pages / déplacer une capture vers un groupe ---
    val groupsLive = rememberUpdatedState(groups)
    val itemBounds = remember { mutableStateMapOf<String, Rect>() }
    val groupBounds = remember { mutableStateMapOf<String, Rect>() }
    var dragFile by remember { mutableStateOf<String?>(null) }
    var dragGroupId by remember { mutableStateOf<String?>(null) }
    var dragGroupDesc by remember { mutableStateOf(emptySet<String>()) }
    var pendingMove by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var dragOverExit by remember { mutableStateOf(false) }
    var exitBounds by remember { mutableStateOf<Rect?>(null) }
    var dragSourceGroup by remember { mutableStateOf<String?>(null) }
    var dragOverGroupId by remember { mutableStateOf<String?>(null) }
    var dragOverPage by remember { mutableStateOf<String?>(null) }
    val dragPoint = remember { mutableStateOf(Offset.Zero) }
    var dragArmed by remember { mutableStateOf(false) }
    var edgeScroll by remember { mutableStateOf(0) }
    var listBounds by remember { mutableStateOf<Rect?>(null) }
    var rootCoords by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    val edgeZonePx = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.toPx() }

    fun dragStarted(f: File, handle: Rect? = null) {
        dragFile = f.name
        dragGroupId = null
        dragSourceGroup = groupsLive.value.firstOrNull { it.pages.contains(f.name) }?.id
        dragOverGroupId = null
        dragOverPage = null
        dragOverExit = false
        edgeScroll = 0
        dragPoint.value = handle?.center ?: itemBounds[f.name]?.center ?: Offset.Zero
        dragArmed = true
    }

    fun collectDescendants(id: String): Set<String> {
        val all = groupsLive.value
        val out = HashSet<String>()
        fun walk(cur: String) { all.forEach { if (it.parentId == cur && out.add(it.id)) walk(it.id) } }
        walk(id)
        return out
    }
    fun dragGroupStarted(id: String, handle: Rect? = null) {
        dragGroupId = id
        dragFile = null
        dragSourceGroup = null
        dragOverGroupId = null
        dragOverPage = null
        dragOverExit = false
        edgeScroll = 0
        dragGroupDesc = collectDescendants(id)
        dragPoint.value = handle?.center ?: groupBounds[id]?.center ?: Offset.Zero
        dragArmed = true
    }

    fun topLevelKeys(): List<String> {
        val grouped = groupsLive.value.flatMap { it.pages }.toSet()
        val items = captures.filter { it.name !in grouped }.map { CaptureEntry(it) } +
            groupsLive.value.map { GroupEntry(it, 0, CapturesStore.newestPageTime(context, it.pages, it.createdAt)) }
        return sortItems(items).map { entryKey(it) }
    }

    fun insertBeforeRect(r: Rect): Boolean {
        val p = dragPoint.value
        val dy = p.y - r.center.y
        return if (kotlin.math.abs(dy) > r.height * 0.25f) dy < 0 else p.x < r.center.x
    }

    fun globalReorder(dragKey: String, targetKey: String, before: Boolean) {
        val cur = topLevelKeys().toMutableList()
        cur.remove(dragKey)
        var idx = cur.indexOf(targetKey)
        if (idx < 0) cur.add(dragKey) else {
            if (!before) idx += 1
            cur.add(idx.coerceIn(0, cur.size), dragKey)
        }
        manualOrder.value = cur
        Settings.setManualOrder(context, cur)
        if (orderMode != Settings.ORDER_CUSTOM) {
            orderMode = Settings.ORDER_CUSTOM
            Settings.setOrderMode(context, Settings.ORDER_CUSTOM)
        }
    }

    fun exitHit(p: Offset): Boolean =
        ((dragFile != null && dragSourceGroup != null) || dragGroupId != null) &&
            exitBounds?.let { androidx.compose.ui.geometry.Rect(it.left - 40f, it.top - 300f, it.right + 40f, it.bottom + 40f).contains(p) } == true

    /** Cible sous un point, résolue sur les rects COURANTS des entrées affichées. */
    fun resolveDropAt(p: Offset): DragDrop.DropTarget {
        val liveGroups = groupsLive.value.map { it.id }.toSet()
        val livePages = captures.map { it.name }.toSet() + groupsLive.value.flatMap { it.pages }
        val draggedPages: Set<String> = dragGroupId?.let { gid ->
            groupsLive.value.filter { it.id == gid || it.id in dragGroupDesc }.flatMap { it.pages }.toSet()
        } ?: emptySet()
        return DragDrop.resolve(
            x = p.x, y = p.y,
            groups = groupBounds.filterKeys { it in liveGroups }
                .mapValues { (_, r) -> DragDrop.DragRect(r.left, r.top, r.right, r.bottom) },
            pages = itemBounds.filterKeys { it in livePages }
                .mapValues { (_, r) -> DragDrop.DragRect(r.left, r.top, r.right, r.bottom) },
            excludedGroups = dragGroupDesc,
            excludedPages = draggedPages + listOfNotNull(dragFile),
            dragSourceGroup = dragSourceGroup,
            dragGroupId = dragGroupId,
        )
    }

    fun dragMoved(absPos: Offset) {
        dragPoint.value = absPos
        val p = absPos
        dragOverExit = exitHit(p)
        val t = resolveDropAt(p)
        dragOverGroupId = t.groupId
        dragOverPage = t.pageName
        val lb = listBounds
        edgeScroll = if (lb == null) 0 else DragDrop.zoneEdge(p.y, lb.top, lb.bottom, edgeZonePx)
    }

    fun dragEnded(dropPos: Offset) {
        dragArmed = false
        dragPoint.value = dropPos
        // Cible résolue AU MOMENT DU DROP : pendant un auto-scroll le doigt est immobile, aucun
        // `dragMoved` n'a eu lieu depuis que la liste a défilé — les cibles mémorisées étaient
        // périmées (dépôt dans le groupe voisin).
        val dropTarget = resolveDropAt(dropPos)
        val overGroupNow = dropTarget.groupId
        val hitNow = dropTarget.pageName
        dragOverExit = exitHit(dropPos)
        val gd = dragGroupId
        if (gd != null) {
            val gdName = groupsLive.value.firstOrNull { it.id == gd }?.name ?: "ce groupe"
            if (dragOverExit) {
                // sortir le groupe de son parent -> racine (confirmation)
                pendingMove = "Sortir « $gdName » à la racine ?" to {
                    GroupsStore.setParent(context, gd, null)
                    refreshGroups()
                    toast(context, "« $gdName » sorti à la racine")
                }
            } else if (overGroupNow != null) {
                val target = groupsLive.value.firstOrNull { it.id == overGroupNow }
                if (target != null) {
                    // drop sur un groupe = toujours imbriquer dedans (option choisie)
                    pendingMove = "Imbriquer « $gdName » dans « ${target.name} » ?" to {
                        if (GroupsStore.setParent(context, gd, target.id)) {
                            setExpanded(expandedGroups + target.id)
                            toast(context, "« $gdName » imbriqué dans « ${target.name} »")
                        } else {
                            toast(context, "Impossible : cela créerait un cycle")
                        }
                        refreshGroups()
                    }
                } else {
                    toast(context, "Cible introuvable — déplacement annulé")
                }
            } else if (hitNow != null) {
                // déposer un groupe sur une page -> même niveau que le groupe qui la contient (confirmation)
                val holder = groupsLive.value.firstOrNull { it.pages.contains(hitNow) }
                val rootDrop = holder == null
                val gdName = groupsLive.value.firstOrNull { it.id == gd }?.name ?: "ce groupe"
                val destParent = holder?.parentId
                val destLabel = if (rootDrop || destParent == null) "la racine" else "« ${groupsLive.value.firstOrNull { it.id == destParent }?.name ?: "?"} »"
                pendingMove = "Déplacer « $gdName » vers $destLabel ?" to {
                    if (GroupsStore.setParent(context, gd, destParent)) {
                        if (rootDrop) toast(context, "« $gdName » déplacé à la racine")
                        if (holder != null) {
                            globalReorder("g:" + gd, "g:" + holder.id, before = insertBeforeRect(groupBounds[holder.id] ?: Rect(0f, 0f, 0f, 0f)))
                        }
                        refreshGroups()
                    } else {
                        toast(context, "Impossible : cela créerait un cycle")
                    }
                }
            } else {
                // aucun groupe ni page sous le doigt : on le dit, au lieu d'un drop silencieux
                toast(context, "Déposer sur un groupe ou une capture pour déplacer")
            }
        } else {
            val f = dragFile
            if (f != null) {
                val src = dragSourceGroup
                val overGroup = overGroupNow
                val hit = hitNow
                val targetGroupOfHit = hit?.let { hf -> groupsLive.value.firstOrNull { it.pages.contains(hf) }?.id }
                when {
                    dragOverExit && src != null -> {
                        pendingMove = "Retirer cette capture du groupe ?" to {
                            GroupsStore.removePage(context, src, f)
                            refreshGroups()
                            toast(context, "Capture retirée du groupe")
                        }
                    }
                    overGroup != null -> {
                        val gName = groupsLive.value.firstOrNull { it.id == overGroup }?.name ?: "ce groupe"
                        pendingMove = "Déplacer cette capture vers « $gName » ?" to {
                            if (src != null) GroupsStore.removePage(context, src, f)
                            GroupsStore.addPage(context, overGroup, f)
                            val ok = GroupsStore.list(context).firstOrNull { it.id == overGroup }?.pages?.contains(f) == true
                            refreshGroups()
                            toast(context, if (ok) "Capture déplacée vers « $gName »" else "Déplacement annulé")
                        }
                    }
                    hit != null && targetGroupOfHit != null -> {
                        if (src == targetGroupOfHit) {
                            val g = groupsLive.value.first { it.id == src }
                            pendingMove = "Repositionner cette capture ?" to {
                                GroupsStore.movePageTo(context, src!!, f, g.pages.indexOf(hit))
                                refreshGroups()
                            }
                        } else {
                            val gName = groupsLive.value.firstOrNull { it.id == targetGroupOfHit }?.name ?: "ce groupe"
                            pendingMove = "Déplacer cette capture vers « $gName » ?" to {
                                if (src != null) GroupsStore.removePage(context, src, f)
                                GroupsStore.addPage(context, targetGroupOfHit, f)
                                val g2 = GroupsStore.list(context).firstOrNull { it.id == targetGroupOfHit }
                                val idx = g2?.pages?.indexOf(hit) ?: -1
                                if (idx >= 0) GroupsStore.movePageTo(context, targetGroupOfHit, f, idx)
                                val ok = GroupsStore.list(context).firstOrNull { it.id == targetGroupOfHit }?.pages?.contains(f) == true
                                refreshGroups()
                                toast(context, if (ok) "Capture déplacée vers « $gName »" else "Déplacement annulé")
                            }
                        }
                    }
                    hit != null && targetGroupOfHit == null -> {
                        val hitName = hit
                        pendingMove = (if (src != null) "Sortir cette capture du groupe et la réordonner ?" else "Réordonner cette capture ?") to {
                            if (src != null) GroupsStore.removePage(context, src, f)
                            globalReorder("f:" + f, "f:" + hitName, insertBeforeRect(itemBounds[hitName] ?: Rect(0f, 0f, 0f, 0f)))
                            refreshGroups()
                        }
                    }
                    else -> toast(context, "Déposer sur une capture ou un groupe pour déplacer")
                }
                refreshGroups()
            }
        }
        dragFile = null
        dragGroupId = null
        dragGroupDesc = emptySet()
        edgeScroll = 0
        dragOverGroupId = null
        dragOverPage = null
        dragOverExit = false
    }
    var filterText by remember { mutableStateOf("") }
    // Les pages groupées vivent dans leur groupe ; `entries` (ci-dessous) donne l'ordre visuel complet.
    val entries = remember(captures, groups, orderMode, expandedGroups, manualOrder.value, filterText, filterActiveOnly, activeGroupId, captureTypes) {
        val grouped = groups.flatMap { it.pages }.toSet()
        val groupIds = groups.map { it.id }.toSet()
        // un groupe dont le parent n'existe plus est remonté à la racine (sinon il devient invisible)
        val childrenOf = groups.groupBy { g -> g.parentId?.takeIf { it in groupIds } }
        val dir = CapturesStore.scansDir(context)
        // Filtre « groupe actif » : sous-arbre (groupe + descendants) calculé AVANT la construction de la
        // liste — les autres branches ne sont pas rendues du tout. Filtrer après coup ferait réapparaître
        // les captures d'un autre groupe partageant une page (clés LazyColumn dupliquées → crash).
        val scope: Set<String>? = if (!filterActiveOnly) null else activeGroupId?.let { id ->
            val ids = HashSet<String>()
            fun addSubtree(pid: String) { childrenOf[pid].orEmpty().forEach { ids.add(it.id); addSubtree(it.id) } }
            groups.firstOrNull { it.id == id }?.let { ids.add(it.id); addSubtree(id) }
            ids
        }
        fun inScope(g: com.ric.scantoutv5.CaptureGroup): Boolean = scope == null || g.id in scope
        val roots: List<HistEntry> = if (scope != null) {
            childrenOf[null].orEmpty().filter { inScope(it) }
                .map { GroupEntry(it, 0, CapturesStore.newestPageTime(context, it.pages, it.createdAt)) }
        } else {
            captures.filter { it.name !in grouped }.map { CaptureEntry(it, 0) } +
                (childrenOf[null].orEmpty().map { GroupEntry(it, 0, CapturesStore.newestPageTime(context, it.pages, it.createdAt)) })
        }
        fun rec(parentId: String?, depth: Int): List<HistEntry> = buildList {
            val grp = if (parentId == null) roots
                else childrenOf[parentId].orEmpty().filter { inScope(it) }
                    .map { GroupEntry(it, depth, CapturesStore.newestPageTime(context, it.pages, it.createdAt)) }
            for (e in sortItems(grp)) {
                add(e)
                // Filtre « groupe actif » : on déplie tout pour que le sous-arbre soit entièrement listé
                // (l'utilisateur ne voit alors que ce sous-arbre, le repli n'a plus de sens).
                if (e is GroupEntry && (e.group.id in expandedGroups || filterActiveOnly)) {
                    // pages du groupe : tri chronologique selon l'ordre choisi ; ordre manuel en mode « personnalisé »
                    val groupPages = e.group.pages.map { File(dir, it) }.filter { it.exists() }
                    val orderedPages = when (orderMode) {
                        Settings.ORDER_DATE_ASC -> groupPages.sortedBy { CapturesStore.photoTime(it) }
                        Settings.ORDER_DATE_DESC -> groupPages.sortedByDescending { CapturesStore.photoTime(it) }
                        Settings.ORDER_NAME -> groupPages.sortedBy { it.name.lowercase() }
                        Settings.ORDER_TYPE -> groupPages.sortedWith(compareBy({ captureTypes[it.name]?.ordinal ?: 99 }, { -CapturesStore.photoTime(it) }))
                        else -> groupPages
                    }
                    orderedPages.forEach { f -> add(CaptureEntry(f, depth + 1)) }
                    addAll(rec(e.group.id, depth + 1))
                }
            }
        }
        // distinctBy : une page partagée entre deux groupes ne doit jamais produire deux clés LazyColumn.
        val flat = rec(null, 0).distinctBy { it.key }
        val q = filterText.trim()
        if (q.isEmpty()) flat else flat.filter { e ->
            when (e) {
                is CaptureEntry -> e.file.name.contains(q, ignoreCase = true)
                is GroupEntry -> e.group.name.contains(q, ignoreCase = true)
            }
        }
    }
    // Guides d'arbre : pour chaque entrée et chaque niveau de profondeur, le trait vertical
    // continue-t-il sous la ligne ? (faux = dernier enfant, fin de branche).
    val branchMap = remember(entries) {
        val res = HashMap<String, List<Boolean>>(entries.size)
        entries.forEachIndexed { i, e ->
            res[e.key] = List(e.depth) { k ->
                var cont = false
                var j = i + 1
                while (j < entries.size) {
                    val dj = entries[j].depth
                    if (dj == k + 1) { cont = true; break }
                    if (dj <= k) break
                    j++
                }
                cont
            }
        }
        res
    }
    fun branchOf(key: String, depth: Int): List<Boolean> =
        branchMap[key]?.takeIf { it.size == depth } ?: List(depth) { true }
    val groupTotals = remember(groups) {
        val byParent = groups.groupBy { it.parentId }
        val memo = HashMap<String, Int>()
        fun total(g: com.ric.scantoutv5.CaptureGroup): Int =
            memo.getOrPut(g.id) { g.pages.size + byParent[g.id].orEmpty().sumOf { total(it) } }
        groups.associate { it.id to total(it) }
    }
    // Génération des métadonnées OCR (#rot/#crop) : incrémentée au retour de la fiche pour
    // invalider rotationMap/cropMap même quand la liste de captures est structurellement égale.
    var ocrGen by remember { mutableStateOf(0) }
    // Rotations lues en une seule passe (évite de relire le JSON par item)
    val rotationMap = remember(captures, ocrGen) { OcrSelectionStore.loadAllRotations(context) }
    // Recadrages lus en une seule passe (clé = nom de fichier). Effectifs : `#crop` manuel sinon
    // quad `#quad` mémorisé par la détection (NDF 7b) — les vignettes montrent le même cadrage
    // que la fiche capture.
    val cropMap = remember(captures, ocrGen) { OcrSelectionStore.loadAllEffectiveCrops(context) }
    // Badges NDF (détection POST-CAPTURE) : calculés **hors du thread principal** (lecture disque
    // + classifieur sur Dispatchers.Default), avec verdict mémorisé par capture. Mesuré avant ce
    // correctif sur le S22 : ~640–700 ms de blocage du main thread à chaque entrée dans
    // l'historique (433 captures). NdfAuto.revision rafraîchit les badges quand une détection
    // arrive en arrière-plan ou change d'état (confirmation / refus).
    val ndfBadgesBruts = NdfAuto.rememberBadges(context, captures.map { it.name }, version = ocrGen)
    val ndfBadges = remember(ndfBadgesBruts) { ndfBadgesBruts.filterValues { it != BadgeNdf.AUCUN } }
    // Captures qui portent une note dynamique : lecture + parse de `ocr_selection.json` hors du
    // thread principal (même patron que les badges NDF). `ocrGen` force le recalcul au retour
    // d'une capture (note éditée dans la fiche capture ou la fiche NDF).
    val capturesAvecNote = CaptureNotes.rememberNamesWithNote(context, captures.map { it.name }, version = ocrGen)
    var selected by remember { mutableStateOf<File?>(null) }
    /** Ouvre la fiche capture et aligne le groupe actif sur le groupe propriétaire (racine → Sans groupe). */
    fun openCapture(f: java.io.File) {
        selected = f
        val gid = groups.firstOrNull { f.name in it.pages }?.id
        if (gid != activeGroupId) {
            GroupsStore.setActiveGroupId(context, gid)
            android.util.Log.d("ScantoutGroup", "openCapture -> activeGroupId=$gid")
            activeGroupId = gid
        }
    }

    // Capture ouverte = priorité utilisateur : le fond (NDF, BackgroundWork) se met en pause.
    ForegroundPriority("vue-capture", enabled = selected != null)
    var viewMode by remember { mutableStateOf(runCatching { ViewMode.valueOf(Settings.viewMode(context)) }.getOrDefault(ViewMode.GRID)) }
    var denseGrid by remember { mutableStateOf(Settings.denseGrid(context)) }
    var ocrUnderThumbs by remember { mutableStateOf(Settings.ocrUnderThumbs(context)) }
    var confirmClear by remember { mutableStateOf(false) }
    // Première ligne OCR par capture : UNE passe sur `ocr_selection.json` (jamais de lecture par cellule,
    // cf. coût mesuré 792 ms du parse par item). Sert au texte sous les vignettes.
    val ocrFirstLines = remember(captures, ocrGen, ocrUnderThumbs) {
        if (!ocrUnderThumbs) emptyMap() else OcrSelectionStore.allTexts(context)
            .mapValues { (_, t) -> t.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty() }
            .filterValues { it.isNotEmpty() }
    }
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = Settings.scrollPos(context, "GRID"))
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = Settings.scrollPos(context, "LIST"))
    val detailState = rememberLazyListState(initialFirstVisibleItemIndex = Settings.scrollPos(context, "DETAIL"))
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { ForegroundGate.awaitResume("ocr-sync"); BackgroundWork.run("ocr-sync") { runCatching { com.ric.scantoutv5.wo.OcrCapturesSync.sync(context) } } } }
    var prevViewMode by remember { mutableStateOf(viewMode) }
    LaunchedEffect(viewMode) {
        Settings.setViewMode(context, viewMode.name)
        if (viewMode != prevViewMode) {
            prevViewMode = viewMode
            listBounds = null
            when (viewMode) {
                ViewMode.GRID -> gridState.scrollToItem(0, 0)
                ViewMode.DETAIL -> detailState.scrollToItem(0, 0)
                else -> listState.scrollToItem(0, 0)
            }
        }
    }
    LaunchedEffect(edgeScroll) {
        if (edgeScroll == 0) return@LaunchedEffect
        while (edgeScroll != 0) {
            val step = edgeScroll * 56f
            if (viewMode == ViewMode.GRID) gridState.scroll(androidx.compose.foundation.MutatePriority.Default) { scrollBy(step) }
            else if (viewMode == ViewMode.DETAIL) detailState.scroll(androidx.compose.foundation.MutatePriority.Default) { scrollBy(step) }
            else listState.scroll(androidx.compose.foundation.MutatePriority.Default) { scrollBy(step) }
            // Le doigt immobile ne produit plus de movement : la cible sous le doigt change avec le
            // défilement, on la recalcule pour que le surlignage suive la liste.
            if (dragArmed) {
                val t = resolveDropAt(dragPoint.value)
                dragOverGroupId = t.groupId
                dragOverPage = t.pageName
            }
            delay(16)
        }
    }
    LaunchedEffect(gridState) { snapshotFlow { gridState.firstVisibleItemIndex }.collectLatest { Settings.setScrollPos(context, "GRID", it) } }
    LaunchedEffect(listState) { snapshotFlow { listState.firstVisibleItemIndex }.collectLatest { Settings.setScrollPos(context, "LIST", it) } }
    LaunchedEffect(detailState) { snapshotFlow { detailState.firstVisibleItemIndex }.collectLatest { Settings.setScrollPos(context, "DETAIL", it) } }
    // Ne scroller que le mode de vue actif (scrollToItem suspend à l'infini sur un layout non composé)
    suspend fun scrollAllTo(idx: Int, animate: Boolean = false) {
        when (viewMode) {
            ViewMode.GRID -> if (animate) gridState.animateScrollToItem(idx) else gridState.scrollToItem(idx)
            ViewMode.LIST, ViewMode.COMPACT -> if (animate) listState.animateScrollToItem(idx) else listState.scrollToItem(idx)
            ViewMode.DETAIL -> if (animate) detailState.animateScrollToItem(idx) else detailState.scrollToItem(idx)
        }
    }
    // À l'ouverture de l'historique : déplie les groupes contenant la dernière capture et y défile
    var jumpDone by remember { mutableStateOf(false) }
    LaunchedEffect(entries) {
        if (jumpDone) return@LaunchedEffect
        // Priorité à la dernière capture du groupe actif (lui + sous-groupes) ; sinon la plus récente globale
        val activePathGroups: List<CaptureGroup> = activeGroupId?.let { id ->
            val out = mutableListOf<CaptureGroup>()
            val byParent = groups.groupBy { it.parentId }
            groups.firstOrNull { it.id == id }?.let { out.add(it) }
            fun addRec(pid: String) { byParent[pid].orEmpty().forEach { out.add(it); addRec(it.id) } }
            addRec(id)
            out
        }.orEmpty()
        val scopeNames = activePathGroups.flatMap { it.pages }.toSet()
        val newest = (if (scopeNames.isNotEmpty()) captures.filter { it.name in scopeNames } else emptyList())
            .maxByOrNull { CapturesStore.photoTime(it) }
            ?: captures.maxByOrNull { CapturesStore.photoTime(it) }
            ?: return@LaunchedEffect
        if (filterText.isNotBlank()) return@LaunchedEffect // filtre actif : pas de saut auto
        val missing = groups.filter { it.pages.contains(newest.name) }
            .flatMap { g -> generateSequence(g) { it2 -> it2.parentId?.let { p -> groups.firstOrNull { x -> x.id == p } } }.map { it.id } }
            .filter { it !in expandedGroups }
            .toSet()
        if (missing.isNotEmpty()) {
            // Déplie les groupes puis redonne la main ; l'effet sera relancé par le changement d'`entries`
            setExpanded(expandedGroups + missing)
            return@LaunchedEffect
        }
        // Laisse la grille/liste se composer après le dépliement avant de défiler (sinon scroll sans effet)
        kotlinx.coroutines.delay(150)
        val idx = entries.indexOfFirst { it is CaptureEntry && it.file.name == newest.name }
        if (idx >= 0) {
            scrollAllTo(idx)
            jumpDone = true // une seule tentative : ne jamais contredire une navigation manuelle ensuite
        }
    }
    // Filtre actif : revenir en haut, la position sauvegardée n'a pas de sens hors contexte
    LaunchedEffect(filterText) {
        if (filterText.isNotBlank()) scrollAllTo(0)
    }
    // Deep-link « dernière capture » : déplier les groupes, se positionner, ouvrir la capture
    var focusHandled by remember(focusName) { mutableStateOf(false) }
    LaunchedEffect(focusName, entries) {
        val name = focusName ?: return@LaunchedEffect
        if (focusHandled) return@LaunchedEffect
        if (filterText.isNotEmpty()) { filterText = ""; return@LaunchedEffect }
        val missing = groups.filter { it.pages.contains(name) }
            .flatMap { g -> generateSequence(g) { g2 -> g2.parentId?.let { p -> groups.firstOrNull { x -> x.id == p } } }.map { it.id } }
            .filter { it !in expandedGroups }
            .toSet()
        if (missing.isNotEmpty()) { setExpanded(expandedGroups + missing); return@LaunchedEffect }
        val idx = entries.indexOfFirst { it is CaptureEntry && it.file.name == name }
        if (idx >= 0) scrollAllTo(idx)
        captures.firstOrNull { it.name == name }?.let { openCapture(it) }
        focusHandled = true
    }

    // Après dépliage d'un groupe bas d'écran : amener le groupe en haut pour voir ses enfants
    LaunchedEffect(entries, expandScrollTarget) {
        val target = expandScrollTarget ?: return@LaunchedEffect
        val idx = entries.indexOfFirst { it is GroupEntry && it.group.id == target }
        if (idx >= 0) scrollAllTo(idx, animate = true)
        expandScrollTarget = null
    }
    // Rafraîchit la liste au retour au premier plan (captures faites/importées ailleurs)
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                captures = CapturesStore.list(context)
                refreshGroups()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    var selectionMode by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(setOf<String>()) }
    var checkedGroups by remember { mutableStateOf(setOf<String>()) }
    var showWo by remember { mutableStateOf(false) }
    var woSource by remember { mutableStateOf<String?>(null) }
    var woSourceGroup by remember { mutableStateOf<String?>(null) }
    var woDraftId by remember { mutableStateOf<String?>(null) }
    var woInitialTemplateId by remember { mutableStateOf<String?>(null) }
    var docPickerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(selected, editGroupId, showWo) {
        if (selected != null || editGroupId != null || showWo) TorchController.off()
    }
    fun groupAllPageNames(g: CaptureGroup): List<String> {
        val byParent = groups.groupBy { it.parentId }
        val out = mutableListOf<String>()
        fun walk(gg: CaptureGroup) { out.addAll(gg.pages); byParent[gg.id]?.forEach { walk(it) } }
        walk(g)
        return out
    }
    fun groupSelected(g: CaptureGroup): Boolean = g.id in checkedGroups
    /** Groupes cochés dont aucun ancêtre n'est coché (les sous-groupes cochés remontent avec leur parent coché). */
    fun topSelectedGroups(): List<CaptureGroup> {
        val byId = groups.associateBy { it.id }
        fun hasSelectedAncestor(g: CaptureGroup): Boolean {
            var cur = g.parentId; var guard = 0
            while (cur != null && guard++ < 100) { if (cur in checkedGroups) return true; cur = byId[cur]?.parentId }
            return false
        }
        return groups.filter { it.id in checkedGroups && !hasSelectedAncestor(it) }
    }
    fun selectedPaths(): Set<String> {
        val dir = CapturesStore.scansDir(context)
        val fromGroups = topSelectedGroups()
            .flatMap { groupAllPageNames(it) }
            .map { File(dir, it).absolutePath }
        return checked + fromGroups
    }
    /** Inclure les sous-groupes lors du cochage d'un groupe. */
    var includeSubGroups by remember { mutableStateOf(true) }
    /** Groupes du sous-arbre (racine incluse) de g. */
    fun subtreeGroups(g: CaptureGroup): List<CaptureGroup> {
        val byParent = groups.groupBy { it.parentId }
        val out = mutableListOf(g)
        fun walk(gg: CaptureGroup) { byParent[gg.id]?.forEach { out.add(it); walk(it) } }
        walk(g)
        return out
    }
    /** Ids du sous-arbre (racine incluse) de g. */
    fun toggleGroup(g: CaptureGroup) {
        val targetGroups = if (includeSubGroups) subtreeGroups(g) else listOf(g)
        val dir = CapturesStore.scansDir(context)
        val pagePaths = targetGroups.flatMap { it.pages }.map { File(dir, it).absolutePath }.toSet()
        if (g.id in checkedGroups) {
            checkedGroups = checkedGroups - targetGroups.map { it.id }
            checked = checked - pagePaths
        } else {
            checkedGroups = checkedGroups + targetGroups.map { it.id }
            checked = checked + pagePaths
        }
    }
    fun isDescendantOf(candidateId: String, ancestorId: String): Boolean {
        val byId = groups.associateBy { it.id }
        var cur = byId[candidateId]?.parentId
        var guard = 0
        while (cur != null && guard++ < 100) { if (cur == ancestorId) return true; cur = byId[cur]?.parentId }
        return false
    }
    fun clearSelection() { checked = emptySet(); checkedGroups = emptySet() }
    var confirmDelete by remember { mutableStateOf(false) }
    var importPending by remember { mutableStateOf<List<File>?>(null) }
    var importNewGroup by remember { mutableStateOf(false) }
    val importUiScope = rememberCoroutineScope()
    // Sélecteur image ET PDF : OpenDocument (GetContent n'accepte qu'un seul type MIME).
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            if (PdfImport.estPdf(context, uri)) {
                AppToast.post("Import du PDF…")
                // Rendu du PDF dans le scope applicatif : il survit à la sortie de l'historique
                // pendant l'import. L'UI (liste + sélecteur de groupe) n'est mise à jour que si
                // l'écran est encore là (scope de l'écran annulé à la sortie) ; sinon les pages
                // restent dans scans/ et s'affichent au retour dans l'historique.
                PdfImport.importScope.launch {
                    val files = PdfImport.importer(context, uri)
                    if (files.isNullOrEmpty()) {
                        AppToast.post("PDF illisible ou sans page — rien n'a été importé")
                    } else if (importUiScope.isActive) {
                        importUiScope.launch {
                            captures = CapturesStore.list(context)
                            importPending = files
                        }
                    } else {
                        AppToast.post("PDF importé : ${files.size} page(s) dans l'historique")
                    }
                }
            } else {
                val f = CapturesStore.importFromUri(context, uri)
                if (f != null) {
                    captures = CapturesStore.list(context)
                    importPending = listOf(f)
                } else {
                    toast(context, "Import impossible : image illisible")
                }
            }
        }
    }

    BackHandler(enabled = showWo || selected != null || selectionMode) {
        if (showWo) {
            showWo = false
            woSource = null
            woSourceGroup = null
            woDraftId = null
            clearSelection()
            selectionMode = false
        } else if (selected != null) {
            selected = null
            captures = CapturesStore.list(context)
        } else {
            selectionMode = false
            clearSelection()
        }
    }

    fun toggleCheck(f: File) {
        checked = if (f.absolutePath in checked) checked - f.absolutePath else checked + f.absolutePath
    }

    // Toutes les captures cochées (y compris celles dans des groupes), dans l'ordre visuel affiché.
    fun selectedFiles(): List<File> {
        val paths = selectedPaths()
        if (paths.isEmpty()) return emptyList()
        val order = entries.mapNotNull { (it as? CaptureEntry)?.file?.absolutePath }
        return captures.filter { it.absolutePath in paths }
            .sortedWith(compareBy({ order.indexOf(it.absolutePath).let { i -> if (i >= 0) i else Int.MAX_VALUE } }, { it.lastModified() }))
    }

    var shareDialog by remember { mutableStateOf<Pair<List<File>, List<String>>?>(null) }
    fun shareFiles(files: List<File>, groupIds: List<String> = emptyList()) {
        if (files.isEmpty() && groupIds.isEmpty()) {
            toast(context, "Aucune capture sélectionnée")
            return
        }
        shareDialog = files to groupIds
    }

    fun groupPages(g: CaptureGroup): List<File> =
        g.pages.map { File(CapturesStore.scansDir(context), it) }.filter { it.exists() }

    /** Captures de tout le sous-arbre du groupe (racine incluse, ordre DFS) + ses ids (pour le PDF hiérarchisé). */
    fun subtreeShareData(g: CaptureGroup): Pair<List<File>, List<String>> {
        val dir = CapturesStore.scansDir(context)
        val subs = subtreeGroups(g)
        val files = subs.flatMap { it.pages.map { p -> File(dir, p) } }.filter { it.exists() }
        // Une seule cible : le groupe demandé. Les sous-groupes sont déjà couverts par la portée
        // (`plansFor`), et les énumérer ici ferait croire à un partage multi-groupes — d'où un
        // dossier par groupe au lieu du contenu directement dans l'archive.
        return files to listOf(g.id)
    }

    val current = selected
    if (showWo) {
        com.ric.scantoutv5.wo.MachinesScreen(sourcePath = woSource, sourceGroupId = woSourceGroup, initialDraftId = woDraftId, onBack = {
            showWo = false
            woSource = null
            woSourceGroup = null
            woDraftId = null
            woInitialTemplateId = null
            clearSelection()
            selectionMode = false
        }, initialTemplateId = woInitialTemplateId)
        return
    }
    if (current != null) {
        CaptureDetail(file = current, siblings = captures, onSelect = { selected = it }, onBack = {
            selected = null
            captures = CapturesStore.list(context)
            refreshGroups()
            ocrGen++
        }, onRenamed = { newFile ->
            // Le renommage et sa propagation (groups.json, tickets.json, ocr_selection.json, index)
            // sont faits par CaptureRename ; ici on ne rafraîchit que l'écran.
            selected = newFile
            captures = CapturesStore.list(context)
            ocrGen++
            refreshGroups()
        })
        return
    }

    fun moveSelectionTo(targetId: String?, targetNameOverride: String? = null) {
                    val dir = CapturesStore.scansDir(context)
                    val targetName = targetNameOverride
                        ?: targetId?.let { id -> groups.firstOrNull { it.id == id }?.name }
                        ?: targetId?.let { id -> runCatching { GroupsStore.list(context).firstOrNull { g -> g.id == id }?.name }.getOrNull() }
                    // Groupes entièrement sélectionnés (via leurs pages) : on déplace le groupe, pas ses pages
                    val topMost = topSelectedGroups()
                    // Pages à déplacer à plat = checked hors pages des groupes déplacés
                    val movedPaths = topMost.flatMap { g -> groupAllPageNames(g).map { File(dir, it).absolutePath } }.toSet()
                    val flatPaths = checked - movedPaths
                    val names = captures.filter { it.absolutePath in flatPaths }.map { it.name }
                    var refused = 0
                    if (targetId == null) {
                        if (names.isNotEmpty()) groups.forEach { g -> names.forEach { n -> if (g.pages.contains(n)) GroupsStore.removePage(context, g.id, n) } }
                    } else {
                        if (names.isNotEmpty()) {
                            groups.forEach { g -> names.forEach { n -> if (g.pages.contains(n) && g.id != targetId) GroupsStore.removePage(context, g.id, n) } }
                            GroupsStore.addPages(context, targetId, names)
                        }
                    }
                    // Ré-apparentage des groupes cochés (racines de la sélection)
                    val reparent = topMost.map { it.id }
                    var skipped = 0
                    reparent.forEach { gid ->
                        if (gid == targetId || (targetId != null && isDescendantOf(targetId, gid))) {
                            skipped++ // groupe ciblé lui-même ou descendant du groupe déplacé : impossible
                            return@forEach
                        }
                        if (!GroupsStore.setParent(context, gid, targetId)) refused++
                    }
                    // Place les groupes déplacés en fin d'ordre manuel pour une position déterministe
                    if (reparent.isNotEmpty() && orderMode == Settings.ORDER_CUSTOM) {
                        val keys = reparent.map { "g:$it" }
                        manualOrder.value = (manualOrder.value - keys) + keys
                        Settings.setManualOrder(context, manualOrder.value)
                    }
                    toast(context, when {
                        refused > 0 -> "Déplacé, mais $refused groupe(s) refusé(s) (cycle)"
                        skipped > 0 && reparent.isNotEmpty() -> "Impossible ici : la cible est le groupe lui-même ou l'un de ses sous-groupes"
                        targetId == null -> "Retiré des groupes"
                        else -> "Déplacé vers « $targetName »"
                    })
                    if (targetId != null) {
                        // Déplie la destination pour montrer le groupe arrivé (session uniquement)
                        setExpanded(expandedGroups + targetId)
                    }
                    refreshGroups()
                    clearSelection()
                    selectionMode = false
                    movePicker = false
        }

    /**
     * Publie les groupes sélectionnés, l'un après l'autre (ExportManager n'accepte qu'un export
     * à la fois). Les captures libres ne se publient pas : la publication suit l'arborescence
     * des groupes, donc on demande de les ranger d'abord. Rien n'est supprimé, ni en local ni
     * sur le Drive : c'est le même export que l'icône de synchronisation d'une fiche de groupe.
     */
    fun publishSelection() {
        val ids = topSelectedGroups().map { it.id }
        if (ids.isEmpty()) {
            toast(context, "Sélectionne au moins un groupe : la publication suit les groupes")
            return
        }
        if (Settings.publishTargetUri(context) == null) {
            toast(context, "Aucun dossier d'export — à choisir dans Réglages › Export local")
            return
        }
        val launched = ExportManager.publishGroups(context, ids) { msg -> AppToast.post(msg) }
        if (!launched) {
            toast(context, "Une synchronisation est déjà en cours")
            return
        }
        clearSelection()
        selectionMode = false
        toast(context, "Publication de ${ids.size} groupe(s) lancée")
    }

    // Option A : crée un groupe PARENT au niveau du parent commun et y remonte les groupes sélectionnés entiers
    fun fullySelectedTopGroups(): List<CaptureGroup> = topSelectedGroups()
    fun createParentForSelection(name: String) {
        val dir = CapturesStore.scansDir(context)
        val topMost = fullySelectedTopGroups()
        val moveIds = topMost.map { it.id }
        val byId = groups.associateBy { it.id }
        val parents = moveIds.map { byId[it]?.parentId }.distinct()
        val common = if (parents.size == 1) parents.firstOrNull() else null
        val g = GroupsStore.create(context, name.ifBlank { "Nouveau groupe" }, parentId = common)
        val movedPaths = topMost.flatMap { gg -> groupAllPageNames(gg).map { File(dir, it).absolutePath } }.toSet()
        val loose = captures.filter { it.absolutePath in checked && it.absolutePath !in movedPaths }.map { it.name }
        if (loose.isNotEmpty()) {
            groups.forEach { gg -> loose.forEach { n -> if (gg.pages.contains(n) && gg.id != g.id) GroupsStore.removePage(context, gg.id, n) } }
            GroupsStore.addPages(context, g.id, loose)
        }
        var skipped = 0
        moveIds.forEach { gid ->
            if (gid == g.id || isDescendantOf(g.id, gid)) { skipped++; return@forEach }
            if (!GroupsStore.setParent(context, gid, g.id)) skipped++
        }
        setExpanded(expandedGroups + g.id)
        markGroupActive(g.id)
        refreshGroups()
        showNewParentFromSel = false
        clearSelection(); selectionMode = false
        toast(context, if (skipped > 0) "Parent « $name » créé ($skipped refusé(s))" else "Groupe parent « $name » créé")
    }

    Column(Modifier.fillMaxSize()
        .onGloballyPositioned { rootCoords = it }
        .dragTrackerGesture(
            armed = { dragArmed },
            // Les bounds des cibles sont en coordonnées RACINE ; la position du pointeur est
            // locale à ce Column (décalé par safeDrawingPadding) → conversion obligatoire.
            onMove = { pos -> dragMoved(rootCoords?.localToRoot(pos) ?: pos) },
            onDrop = { pos ->
                val p = rootCoords?.localToRoot(pos) ?: pos
                dragPoint.value = p
                dragArmed = false
                dragEnded(p)
            }
        )
    ) {
    Box(Modifier.weight(1f).fillMaxWidth()) {
    Column(Modifier.fillMaxSize()) {
        // En-tête fixe (jamais de scroll horizontal) : retour, titre + N captures, filtre,
        // sélection multiple (Checklist), menu ⋮ (Affichage, Tri, groupes, import, export, effacer).
        val captureCount = entries.count { it is CaptureEntry }
        var filterOpen by remember { mutableStateOf(false) }
        var moreOpen by remember { mutableStateOf(false) }
        var affichageOpen by remember { mutableStateOf(false) }
        var triOpen by remember { mutableStateOf(false) }
        fun setOrder(mode: String) {
            if (mode == Settings.ORDER_CUSTOM && manualOrder.value.isEmpty()) {
                val topKeys = entries.filter { it !is CaptureEntry || it.depth == 0 }.map { entryKey(it) }
                manualOrder.value = topKeys
                Settings.setManualOrder(context, topKeys)
            }
            orderMode = mode
            Settings.setOrderMode(context, mode)
        }
        val lastSync = Settings.exportLastSync(context)
        val syncStatus = when {
            exportInFlight -> exportLabel
            lastSync == null -> "Dernier export : jamais"
            else -> {
                val (ts, msg) = lastSync
                "Dernier export : " + java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.FRANCE).format(java.util.Date(ts)) + " — " + msg.take(80)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(modifier = Modifier.size(48.dp), onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Retour") }
            if (selectionMode) {
                val selCount = checked.size + checkedGroups.size
                Text("$selCount sélectionnée${if (selCount > 1) "s" else ""}", style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.weight(1f))
                IconButton(modifier = Modifier.size(48.dp), onClick = { shareFiles(selectedFiles(), checkedGroups.toList()) }) {
                    Icon(Icons.Outlined.Share, modifier = Modifier.size(20.dp), contentDescription = "Partager la sélection",
                        tint = if (checked.isNotEmpty() || checkedGroups.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(modifier = Modifier.size(48.dp), onClick = { selectionMode = false; clearSelection() }) {
                    Icon(Icons.Outlined.Close, modifier = Modifier.size(20.dp), contentDescription = "Quitter la sélection")
                }
            } else {
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Historique", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Spacer(Modifier.width(6.dp))
                        BackgroundWorkBadge()
                    }
                    Text("$captureCount capture${if (captureCount > 1) "s" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                IconButton(modifier = Modifier.size(48.dp), onClick = { filterOpen = !filterOpen }) {
                    Icon(Icons.Outlined.Search, modifier = Modifier.size(20.dp),
                        contentDescription = if (filterOpen) "Masquer le filtre" else "Filtrer",
                        tint = if (filterOpen || filterText.isNotEmpty() || filterActiveOnly) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
                IconButton(modifier = Modifier.size(48.dp), onClick = { selectionMode = true }) {
                    Icon(Icons.Outlined.Checklist, modifier = Modifier.size(20.dp), contentDescription = "Sélection multiple",
                        tint = MaterialTheme.colorScheme.onSurface)
                }
                // Import direct depuis la barre haute (image ou PDF) : sorti du menu ⋮, où il
                // était enfoui. Ouvre le sélecteur système (OpenDocument image/* + application/pdf).
                IconButton(modifier = Modifier.size(48.dp), onClick = { importLauncher.launch(arrayOf("image/*", "application/pdf")) }) {
                    Icon(Icons.Outlined.AddPhotoAlternate, modifier = Modifier.size(20.dp),
                        contentDescription = "Importer une image ou un PDF", tint = MaterialTheme.colorScheme.primary)
                }
                Box {
                    IconButton(modifier = Modifier.size(48.dp), onClick = { moreOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, modifier = Modifier.size(20.dp),
                            contentDescription = "Options de l'historique", tint = MaterialTheme.colorScheme.primary)
                    }
                    DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Affichage") },
                            leadingIcon = { Icon(Icons.Outlined.ViewAgenda, modifier = Modifier.size(20.dp), contentDescription = null) },
                            trailingIcon = { Icon(Icons.Outlined.ChevronRight, modifier = Modifier.size(20.dp), contentDescription = null) },
                            onClick = { moreOpen = false; affichageOpen = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Tri") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.List, modifier = Modifier.size(20.dp), contentDescription = null) },
                            trailingIcon = { Icon(Icons.Outlined.ChevronRight, modifier = Modifier.size(20.dp), contentDescription = null) },
                            onClick = { moreOpen = false; triOpen = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Nouveau groupe…") },
                            leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, modifier = Modifier.size(20.dp), contentDescription = null) },
                            onClick = {
                                moreOpen = false
                                newGroupFromPicker = false
                                pickerParentId = activeGroupId
                                createAtRoot = activeGroupId == null
                                showNewGroupFromSel = true
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(if (exportInFlight) "Arrêter l'export" else "Exporter maintenant")
                                    Text(syncStatus, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                                }
                            },
                            leadingIcon = { Icon(Icons.Outlined.CloudUpload, modifier = Modifier.size(20.dp), contentDescription = null,
                                tint = if (exportInFlight) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) },
                            onClick = {
                                moreOpen = false
                                if (exportInFlight) {
                                    ExportManager.stop()
                                    toast(context, "Annulation de l'export…")
                                } else if (Settings.publishTargetUri(context) != null) runLocalExport()
                                else toast(context, "Aucun dossier d'export — à choisir dans Réglages › Export local")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Fiche du groupe actif") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.ReceiptLong, modifier = Modifier.size(20.dp), contentDescription = null,
                                tint = if (activeGroupId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
                            onClick = {
                                moreOpen = false
                                if (activeGroupId != null) editGroupId = activeGroupId
                                else AppToast.post("Touchez d'abord un groupe pour l'activer")
                            }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Effacer l'historique…", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, modifier = Modifier.size(20.dp), contentDescription = null,
                                tint = MaterialTheme.colorScheme.error) },
                            onClick = { moreOpen = false; confirmClear = true }
                        )
                    }
                    // Sous-menu « Affichage » : densité, texte OCR, mode d'affichage (4).
                    DropdownMenu(expanded = affichageOpen, onDismissRequest = { affichageOpen = false }) {
                        Text("AFFICHAGE", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp))
                        DropdownMenuItem(
                            text = { Text(if (denseGrid) "Densité : Compacte" else "Densité : Confortable") },
                            leadingIcon = { Icon(Icons.Outlined.GridView, modifier = Modifier.size(20.dp), contentDescription = null) },
                            trailingIcon = { Icon(Icons.Outlined.Check, modifier = Modifier.size(20.dp), contentDescription = null,
                                tint = if (denseGrid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0f)) },
                            onClick = {
                                denseGrid = !denseGrid
                                Settings.setDenseGrid(context, denseGrid)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (ocrUnderThumbs) "Vignettes : texte OCR visible" else "Vignettes : sans texte OCR") },
                            leadingIcon = { Icon(Icons.Outlined.Description, modifier = Modifier.size(20.dp), contentDescription = null) },
                            trailingIcon = { Icon(Icons.Outlined.Check, modifier = Modifier.size(20.dp), contentDescription = null,
                                tint = if (ocrUnderThumbs) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0f)) },
                            onClick = {
                                ocrUnderThumbs = !ocrUnderThumbs
                                Settings.setOcrUnderThumbs(context, ocrUnderThumbs)
                            }
                        )
                        HorizontalDivider()
                        Text("MODE", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp))
                        listOf(
                            ViewMode.GRID to ("Vignettes" to Icons.Outlined.GridView),
                            ViewMode.LIST to ("Liste" to Icons.AutoMirrored.Outlined.ViewList),
                            ViewMode.COMPACT to ("Détails compacts" to Icons.AutoMirrored.Outlined.List),
                            ViewMode.DETAIL to ("Grandes cartes" to Icons.Outlined.ViewAgenda)
                        ).forEach { (mode, info) ->
                            val (label, icon) = info
                            DropdownMenuItem(
                                text = { Text(label) },
                                leadingIcon = { Icon(icon, modifier = Modifier.size(20.dp), contentDescription = null) },
                                trailingIcon = if (viewMode == mode) {
                                    { Icon(Icons.Outlined.Check, modifier = Modifier.size(20.dp), contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                                } else null,
                                onClick = { viewMode = mode; affichageOpen = false }
                            )
                        }
                    }
                    // Sous-menu « Tri ».
                    DropdownMenu(expanded = triOpen, onDismissRequest = { triOpen = false }) {
                        Text("TRI", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp))
                        listOf(
                            Settings.ORDER_DATE_DESC to "Date EXIF ↓",
                            Settings.ORDER_DATE_ASC to "Date EXIF ↑",
                            Settings.ORDER_NAME to "Nom",
                            Settings.ORDER_TYPE to "Type de capture",
                            Settings.ORDER_CUSTOM to "Personnalisé (glisser-déposer)"
                        ).forEach { (mode, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                trailingIcon = if (orderMode == mode) {
                                    { Icon(Icons.Outlined.Check, modifier = Modifier.size(20.dp), contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                                } else null,
                                onClick = { setOrder(mode); triOpen = false }
                            )
                        }
                    }
                }
            }
        }

        // Bandeau permanent « Groupe actif » : tap → sélecteur, ✕ → « Sans groupe »
        val activeGroupPath = remember(activeGroupId, groups) { groupPathLabel(groups, activeGroupId) }
        Row(
            Modifier.fillMaxWidth()
                .background(
                    if (activeGroupPath != null) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                )
                .clickable(onClickLabel = "Choisir le groupe actif") { historyGroupPickerOpen = true }
                .padding(start = 12.dp)
                .semantics {
                    contentDescription = if (activeGroupPath != null)
                        "Groupe actif : $activeGroupPath. Toucher pour changer de groupe"
                    else "Sans groupe. Toucher pour choisir un groupe"
                }
                .heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (activeGroupPath != null) Icons.Outlined.Folder else Icons.Outlined.FolderOff,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (activeGroupPath != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(6.dp))
            if (activeGroupPath != null) {
                Text("Groupe actif : ", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(activeGroupPath, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                IconButton(modifier = Modifier.size(40.dp), onClick = { clearActiveGroup() }) {
                    Icon(Icons.Outlined.Close, modifier = Modifier.size(16.dp), contentDescription = "Retirer le groupe actif")
                }
            } else {
                Text("Sans groupe — toucher pour choisir", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
            }
        }

        if (exportInFlight) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(exportLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.weight(1f))
                if (exportProgress >= 0f) {
                    LinearProgressIndicator(progress = { exportProgress }, modifier = Modifier.width(64.dp).height(4.dp))
                } else {
                    LinearProgressIndicator(modifier = Modifier.width(64.dp).height(4.dp))
                }
            }
        }

        // Ligne haute permanente : sélection globale (tri-state) + filtre par nom + compteur
        val visibleCaptures = entries.filterIsInstance<CaptureEntry>().map { it.file.absolutePath }
        val visibleGroupIds = entries.filterIsInstance<GroupEntry>().map { it.group.id }
        val totalVisible = visibleCaptures.size + visibleGroupIds.size
        val selVisible = visibleCaptures.count { it in checked } + visibleGroupIds.count { it in checkedGroups }
        val allVisibleChecked = totalVisible > 0 && selVisible == totalVisible
        val headerCheckState = when {
            allVisibleChecked -> ToggleableState.On
            selVisible > 0 -> ToggleableState.Indeterminate
            else -> ToggleableState.Off
        }
        val filterFocus = remember { FocusRequester() }
        fun toggleSelectAll() {
            selectionMode = true
            if (allVisibleChecked) {
                checked = emptySet()
                checkedGroups = emptySet()
            } else {
                val dir = CapturesStore.scansDir(context)
                val visGroups = entries.filterIsInstance<GroupEntry>().map { it.group }
                val targetGroups = visGroups.flatMap { if (includeSubGroups) subtreeGroups(it) else listOf(it) }
                val pagePaths = targetGroups.flatMap { it.pages }.map { File(dir, it).absolutePath }
                checked = checked + visibleCaptures + pagePaths
                checkedGroups = checkedGroups + targetGroups.map { it.id }
            }
        }
        val selGroupCount = checkedGroups.size
        val selCaptureCount = checked.size
        val selTotal = selGroupCount + checked.size
        Row(
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                .padding(horizontal = 8.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TriStateCheckbox(
                state = headerCheckState,
                enabled = totalVisible > 0,
                onClick = { toggleSelectAll() }
            )
            Text(
                "Tout",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clickable(onClickLabel = if (allVisibleChecked) "Tout désélectionner" else "Tout sélectionner") { toggleSelectAll() }
                    .padding(start = 2.dp, end = 6.dp, top = 10.dp, bottom = 10.dp)
            )
            IconButton(
                modifier = Modifier.size(48.dp),
                onClick = { includeSubGroups = !includeSubGroups }
            ) {
                Icon(
                    Icons.Outlined.AccountTree,
                    contentDescription = if (includeSubGroups) "Cochage : groupe + sous-groupes" else "Cochage : groupe seul",
                    tint = if (includeSubGroups) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.weight(1f))
            if (selTotal > 0) {
                Text(
                    text = buildString {
                        if (selGroupCount > 0) append("$selGroupCount groupe").let { if (selGroupCount > 1) append("s") }.let { append(" · ") }
                        append("$selCaptureCount capture")
                        if (selCaptureCount > 1) append("s")
                    }.trimEnd(' ', '·').trim(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                IconButton(modifier = Modifier.size(48.dp), onClick = {
                    checked = emptySet(); checkedGroups = emptySet(); selectionMode = false
                }) {
                    Icon(Icons.Outlined.Deselect, contentDescription = "Tout désélectionner", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
            } else {
                Text(
                    text = if (totalVisible > 1) "$totalVisible éléments" else "$totalVisible élément",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Spacer(Modifier.width(8.dp))
            }
        }
        // Champ Filtrer déplié par 🔍 de l'en-tête (et chip « Groupe actif » si un groupe est actif).
        if (filterOpen || filterText.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = filterText,
                    onValueChange = { filterText = it },
                    singleLine = true,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .focusRequester(filterFocus)
                        .background(MaterialTheme.colorScheme.surface, Rayons.XL)
                        .semantics { contentDescription = "Filtrer les captures" }
                        .padding(horizontal = 10.dp),
                    decorationBox = { innerTextField ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
                            Icon(Icons.Outlined.Search, contentDescription = "Filtrer", tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp).clip(Rayons.Bubble).clickable { filterFocus.requestFocus() }.padding(5.dp))
                            Spacer(Modifier.width(6.dp))
                            Box(Modifier.weight(1f)) {
                                if (filterText.isEmpty()) {
                                    Text("Filtrer…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                innerTextField()
                            }
                            if (filterText.isNotEmpty()) {
                                IconButton(onClick = { filterText = "" }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Effacer le filtre", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                )
                if (activeGroupId != null) {
                    Spacer(Modifier.width(6.dp))
                    FilterChip(
                        selected = filterActiveOnly,
                        onClick = { filterActiveOnly = !filterActiveOnly },
                        label = { Text("Groupe actif", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(Icons.Outlined.FilterList, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                }
            }
        }

        if (movePicker) {
            GroupPickerSheet(
                groups = groups,
                activeGroupId = null,
                onPick = {},
                onManage = {},
                onDismiss = { movePicker = false },
                selectionCount = checked.size + checkedGroups.size,
                pickTarget = { targetId -> movePicker = false; moveSelectionTo(targetId) },
                onPickNewFolder = { parentId ->
                    movePicker = false
                    newGroupFromPicker = true
                    pickerParentId = parentId
                    createAtRoot = (parentId == null)
                    showNewGroupFromSel = true
                },
                onNewParent = { movePicker = false; showNewParentFromSel = true },
            )
        }

        if (historyGroupPickerOpen) {
            GroupPickerSheet(
                groups = groups,
                activeGroupId = activeGroupId,
                onPick = { id ->
                    if (id != null) {
                        markGroupActive(id)
                    } else {
                        clearActiveGroup()
                    }
                    historyGroupPickerOpen = false
                },
                onManage = { historyGroupPickerOpen = false },
                onDismiss = { historyGroupPickerOpen = false },
                onGroupsChanged = { refreshGroups() },
                showManage = false,
            )
        }


        if (entries.isEmpty()) {
            EmptyCapturesState()
        } else {
            // SN du groupe PARENT, indexé par nom de page : une capture affiche toujours le SN de
            // son groupe, même quand l'OCR ne lit rien sur la page. Un numéro lu sur la page et
            // différent est un sous-objet, pas l'identité de la capture.
            val linkedByPage = remember(groups) {
                val links = SnLinkStore.all(context)
                val m = HashMap<String, String>()
                for (g in groups) links[g.id]?.sn?.let { s -> g.pages.forEach { p -> if (p !in m) m[p] = s } }
                m
            }
            when (viewMode) {
                ViewMode.GRID -> LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(if (denseGrid) 4 else 3),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = if (selectionMode) 96.dp else 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).onGloballyPositioned { listBounds = it.boundsInRoot() }
                ) {
                    items(entries, key = { it.key }) { entry ->
                        DisposableEffect(entry.key) {
                            onDispose {
                                when (entry) {
                                    is GroupEntry -> groupBounds.remove(entry.group.id)
                                    is CaptureEntry -> itemBounds.remove(entry.file.name)
                                }
                            }
                        }
                        if (entry is GroupEntry) {
                            Box(Modifier
                                .onGloballyPositioned { groupBounds[entry.group.id] = it.boundsInRoot() }
                                .dropHighlight(dragOverGroupId == entry.group.id, radius = 14f)) {
                            GroupGridItem(entry.group, selectionMode, groupSelected(entry.group), expanded = entry.group.id in expandedGroups, subCount = groups.count { it.parentId == entry.group.id }, crops = cropMap,
                                isActive = entry.group.id == activeGroupId, onActivate = { toggleActiveGroup(entry.group) },
                                onToggle = { toggleGroup(entry.group) },
                                onOpen = { toggleExpand(entry.group.id) },
                                onLongPress = { selectionMode = true; toggleGroup(entry.group) },
                                onRename = { renameGroup = entry.group },
                                onCover = { coverGroup = entry.group },
                                onShare = { shareDialog = subtreeShareData(entry.group) },
                                onUngroup = { GroupsStore.delete(context, entry.group.id, false); refreshGroups(); toast(context, "Groupe dégroupé, photos conservées") },
                                onDelete = { deleteGroup = entry.group },
                                onDragStart = { b -> dragGroupStarted(entry.group.id, b) },
                                onNewSubgroup = { newSubGroupOf = entry.group },
                                onEdit = { editGroupId = entry.group.id },
                                dragging = dragGroupId == entry.group.id,
                                depth = entry.depth,
                                totalPages = groupTotals[entry.group.id] ?: entry.group.pages.size)
                            }
                            return@items
                        }
                        val file = (entry as CaptureEntry).file
                        val depth = entry.depth; val indented = depth > 0
                        val bmp = rememberThumb(context, file, rotationMap[file.name] ?: 0, 512, cropMap[file.name])
                        val isChecked = file.absolutePath in checked
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { itemBounds[file.name] = it.boundsInRoot() }
                            .alpha(if (dragFile == file.name) 0.35f else 1f)
                            .dropHighlight(dragOverPage == file.name, radius = 10f)
                            .then(if (isChecked) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f), Rayons.Card) else Modifier)) {
                            Box {
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = file.name,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                            .tapOrLongPress(
                                                onTap = { if (selectionMode) toggleCheck(file) else openCapture(file) },
                                                onLongPress = { selectionMode = true; checked = checked + file.absolutePath }, clickLabel = "Ouvrir la capture")
                                    )
                                }
                                if (selectionMode) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { toggleCheck(file) },
                                        modifier = Modifier.align(Alignment.TopStart).semantics { contentDescription = "Sélectionner la capture ${file.name}" }
                                    )
                                }
                                if (indented) {
                                    Icon(Icons.Outlined.Folder, contentDescription = "Page de groupe",
                                        modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(18.dp),
                                        tint = Couleur.primary)
                                }
                                ndfBadges[file.name]?.let { badge ->
                                    NdfBadge(badge, Modifier.align(Alignment.TopStart).padding(2.dp), 18)
                                }
                                if (file.name in capturesAvecNote) {
                                    NoteBadge(Modifier.align(Alignment.BottomEnd).padding(3.dp), 14)
                                }
                                if (cropMap[file.name] != null) {
                                    CropBadge(Modifier.align(Alignment.BottomStart).padding(3.dp))
                                }
                                if (selectionMode) DragHandleIcon({ b -> dragStarted(file, b) },
                                    Modifier.align(Alignment.BottomEnd).padding(2.dp))
                            }
                            Text(fmtDate(file), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                modifier = if (depth > 0) Modifier.padding(start = (depth * 18).dp) else Modifier)
                        }
                    }
                }
                ViewMode.LIST -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 2.dp, bottom = if (selectionMode) 96.dp else 12.dp),
                    modifier = Modifier.weight(1f).navigationBarsPadding().onGloballyPositioned { listBounds = it.boundsInRoot() }
                ) {
                    items(entries, key = { it.key }) { entry ->
                        DisposableEffect(entry.key) {
                            onDispose {
                                when (entry) {
                                    is GroupEntry -> groupBounds.remove(entry.group.id)
                                    is CaptureEntry -> itemBounds.remove(entry.file.name)
                                }
                            }
                        }
                        if (entry is GroupEntry) {
                            Box(Modifier
                                .onGloballyPositioned { groupBounds[entry.group.id] = it.boundsInRoot() }
                                .dropHighlight(dragOverGroupId == entry.group.id, radius = 12f)) {
                            GroupListRow(entry.group, selectionMode, groupSelected(entry.group), expanded = entry.group.id in expandedGroups, subCount = groups.count { it.parentId == entry.group.id }, crops = cropMap,
                                isActive = entry.group.id == activeGroupId, onActivate = { toggleActiveGroup(entry.group) },
                                onToggle = { toggleGroup(entry.group) },
                                onOpen = { toggleExpand(entry.group.id) },
                                onLongPress = { selectionMode = true; toggleGroup(entry.group) },
                                onRename = { renameGroup = entry.group },
                                onCover = { coverGroup = entry.group },
                                onShare = { shareDialog = groupPages(entry.group) to listOf(entry.group.id) },
                                onUngroup = { GroupsStore.delete(context, entry.group.id, false); refreshGroups(); toast(context, "Groupe dégroupé, photos conservées") },
                                onDelete = { deleteGroup = entry.group },
                                onDragStart = { b -> dragGroupStarted(entry.group.id, b) },
                                onNewSubgroup = { newSubGroupOf = entry.group },
                                onEdit = { editGroupId = entry.group.id },
                                dragging = dragGroupId == entry.group.id,
                                depth = entry.depth,
                                compact = false,
                                branch = branchOf(entry.key, entry.depth),
                                totalPages = groupTotals[entry.group.id] ?: entry.group.pages.size)
                            }
                            return@items
                        }
                        val file = (entry as CaptureEntry).file
                        val depth = entry.depth
                        val branch = branchOf(entry.key, depth)
                        val bmp = rememberThumb(context, file, rotationMap[file.name] ?: 0, 512, cropMap[file.name])
                        val isChecked = file.absolutePath in checked
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).height(IntrinsicSize.Min),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TreeGuides(branch)
                            Row(
                            Modifier
                                .weight(1f)
                                .onGloballyPositioned { itemBounds[file.name] = it.boundsInRoot() }
                                .alpha(if (dragFile == file.name) 0.35f else 1f)
                                .dropHighlight(dragOverPage == file.name, radius = 10f)
                                .then(if (isChecked) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f), Rayons.Card) else Modifier)
                                .tapOrLongPress(
                                                onTap = { if (selectionMode) toggleCheck(file) else openCapture(file) },
                                                onLongPress = { selectionMode = true; checked = checked + file.absolutePath }, clickLabel = "Ouvrir la capture")
                                .padding(vertical = 2.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selectionMode) {
                                Checkbox(checked = isChecked, onCheckedChange = { toggleCheck(file) }, modifier = Modifier.size(36.dp).semantics { contentDescription = "Sélectionner la capture ${file.name}" })
                            }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = file.name,
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(6.dp))
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(fmtDate(file), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    Spacer(Modifier.width(6.dp))
                                    Text(fmtSize(file), style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f))
                                    if (cropMap[file.name] != null) CropBadge(sizeDp = 12)
                                    if (file.name in capturesAvecNote) {
                                        Spacer(Modifier.width(3.dp)); NoteBadge(sizeDp = 12)
                                    }
                                    ndfBadges[file.name]?.let { NdfBadge(it, sizeDp = 14) }
                                }
                                if (ocrUnderThumbs) {
                                    val ocrLine = ocrFirstLines[file.name]
                                    if (!ocrLine.isNullOrBlank()) {
                                        Text(ocrLine, style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary, maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            if (selectionMode) DragHandleIcon({ b -> dragStarted(file, b) })
                            }
                        }
                        HorizontalDivider()
                    }
                }
                ViewMode.COMPACT -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 2.dp, bottom = if (selectionMode) 96.dp else 2.dp),
                    modifier = Modifier.weight(1f).onGloballyPositioned { listBounds = it.boundsInRoot() }
                ) {
                    items(entries, key = { it.key }) { entry ->
                        DisposableEffect(entry.key) {
                            onDispose {
                                when (entry) {
                                    is GroupEntry -> groupBounds.remove(entry.group.id)
                                    is CaptureEntry -> itemBounds.remove(entry.file.name)
                                }
                            }
                        }
                        if (entry is GroupEntry) {
                            Box(Modifier
                                .onGloballyPositioned { groupBounds[entry.group.id] = it.boundsInRoot() }
                                .dropHighlight(dragOverGroupId == entry.group.id, radius = 12f)) {
                            GroupListRow(entry.group, selectionMode, groupSelected(entry.group), expanded = entry.group.id in expandedGroups, subCount = groups.count { it.parentId == entry.group.id }, crops = cropMap,
                                isActive = entry.group.id == activeGroupId, onActivate = { toggleActiveGroup(entry.group) },
                                onToggle = { toggleGroup(entry.group) },
                                onOpen = { toggleExpand(entry.group.id) },
                                onLongPress = { selectionMode = true; toggleGroup(entry.group) },
                                onRename = { renameGroup = entry.group },
                                onCover = { coverGroup = entry.group },
                                onShare = { shareDialog = groupPages(entry.group) to listOf(entry.group.id) },
                                onUngroup = { GroupsStore.delete(context, entry.group.id, false); refreshGroups(); toast(context, "Groupe dégroupé, photos conservées") },
                                onDelete = { deleteGroup = entry.group },
                                onDragStart = { b -> dragGroupStarted(entry.group.id, b) },
                                onNewSubgroup = { newSubGroupOf = entry.group },
                                onEdit = { editGroupId = entry.group.id },
                                dragging = dragGroupId == entry.group.id,
                                depth = entry.depth,
                                compact = true,
                                branch = branchOf(entry.key, entry.depth),
                                totalPages = groupTotals[entry.group.id] ?: entry.group.pages.size)
                            }
                            return@items
                        }
                        val file = (entry as CaptureEntry).file
                        val depth = entry.depth
                        val branch = branchOf(entry.key, depth)
                        val bmp = rememberThumb(context, file, rotationMap[file.name] ?: 0, 256, cropMap[file.name])
                        val isChecked = file.absolutePath in checked
                        val sn = remember(file.name, ocrUnderThumbs) {
                            if (!ocrUnderThumbs) "" else SnDetect.fromText(context, OcrSelectionStore.loadText(context, file.name)).orEmpty()
                        }
                        val parentSn = linkedByPage[file.name]
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 44.dp).height(IntrinsicSize.Min),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TreeGuides(branch)
                            Row(
                                Modifier
                                    .weight(1f)
                                    .onGloballyPositioned { itemBounds[file.name] = it.boundsInRoot() }
                                    .dropHighlight(dragOverPage == file.name, radius = 10f)
                                    .then(if (isChecked) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f), Rayons.Card) else Modifier)
                                    .tapOrLongPress(
                                        onTap = { if (selectionMode) toggleCheck(file) else openCapture(file) },
                                        onLongPress = { selectionMode = true; checked = checked + file.absolutePath }, clickLabel = "Ouvrir la capture")
                                    .padding(vertical = 1.dp, horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (selectionMode) {
                                    Checkbox(checked = isChecked, onCheckedChange = { toggleCheck(file) }, modifier = Modifier.size(36.dp).semantics { contentDescription = "Sélectionner la capture ${file.name}" })
                                }
                                if (bmp != null) {
                                    Image(bitmap = bmp, contentDescription = file.name, modifier = Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)))
                                }
                                Spacer(Modifier.width(6.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(file.name, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f))
                                        if (cropMap[file.name] != null) CropBadge(sizeDp = 12)
                                        if (file.name in capturesAvecNote) {
                                            Spacer(Modifier.width(3.dp)); NoteBadge(sizeDp = 12)
                                        }
                                        ndfBadges[file.name]?.let { NdfBadge(it, sizeDp = 14) }
                                    }
                                    // 2e ligne unique : SN (groupe puis page) + date + taille.
                                    val snTxt = parentSn ?: sn.takeIf { it.isNotBlank() }
                                    val extraSn = if (parentSn != null && sn.isNotBlank() && sn != parentSn) " · page : $sn" else ""
                                    val meta = buildString {
                                        if (snTxt != null) append("SN $snTxt$extraSn · ")
                                        append(fmtDate(file)); append(" · "); append(fmtSize(file))
                                    }
                                    Text(meta, style = MaterialTheme.typography.labelSmall,
                                        color = if (snTxt != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                }
                                if (selectionMode) {
                                    Spacer(Modifier.width(2.dp))
                                    DragHandleIcon({ b -> dragStarted(file, b) })
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                }
                ViewMode.DETAIL -> LazyColumn(
                    state = detailState,
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = if (selectionMode) 96.dp else 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).onGloballyPositioned { listBounds = it.boundsInRoot() }
                ) {
                    items(entries, key = { it.key }) { entry ->
                        DisposableEffect(entry.key) {
                            onDispose {
                                when (entry) {
                                    is GroupEntry -> groupBounds.remove(entry.group.id)
                                    is CaptureEntry -> itemBounds.remove(entry.file.name)
                                }
                            }
                        }
                        if (entry is GroupEntry) {
                            Box(Modifier
                                .onGloballyPositioned { groupBounds[entry.group.id] = it.boundsInRoot() }
                                .dropHighlight(dragOverGroupId == entry.group.id, radius = 14f)) {
                            GroupDetailCard(entry.group, selectionMode, groupSelected(entry.group), expanded = entry.group.id in expandedGroups, subCount = groups.count { it.parentId == entry.group.id }, crops = cropMap,
                                isActive = entry.group.id == activeGroupId, onActivate = { toggleActiveGroup(entry.group) },
                                onToggle = { toggleGroup(entry.group) },
                                onOpen = { toggleExpand(entry.group.id) },
                                onLongPress = { selectionMode = true; toggleGroup(entry.group) },
                                onRename = { renameGroup = entry.group },
                                onCover = { coverGroup = entry.group },
                                onShare = { shareDialog = groupPages(entry.group) to listOf(entry.group.id) },
                                onUngroup = { GroupsStore.delete(context, entry.group.id, false); refreshGroups(); toast(context, "Groupe dégroupé, photos conservées") },
                                onDelete = { deleteGroup = entry.group },
                                onDragStart = { b -> dragGroupStarted(entry.group.id, b) },
                                onNewSubgroup = { newSubGroupOf = entry.group },
                                onEdit = { editGroupId = entry.group.id },
                                dragging = dragGroupId == entry.group.id,
                                depth = entry.depth,
                                branch = branchOf(entry.key, entry.depth),
                                totalPages = groupTotals[entry.group.id] ?: entry.group.pages.size)
                            }
                            return@items
                        }
                        val file = (entry as CaptureEntry).file
                        val depth = entry.depth; val indented = depth > 0
                        val branch = branchOf(entry.key, depth)
                        val bmp = rememberThumb(context, file, rotationMap[file.name] ?: 0, 512, cropMap[file.name])
                        val isChecked = file.absolutePath in checked
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                            TreeGuides(branch)
                            Card(
                            modifier = Modifier
                                .weight(1f)
                                .onGloballyPositioned { itemBounds[file.name] = it.boundsInRoot() }
                                .alpha(if (dragFile == file.name) 0.35f else 1f)
                                .dropHighlight(dragOverPage == file.name, radius = 12f)
                                .then(if (isChecked) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, Rayons.Medium) else Modifier)
                                .tapOrLongPress(
                                                onTap = { if (selectionMode) toggleCheck(file) else openCapture(file) },
                                                onLongPress = { selectionMode = true; checked = checked + file.absolutePath }, clickLabel = "Ouvrir la capture")
                        ) {
                            Column {
                                Box {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = file.name,
                                            modifier = Modifier.fillMaxWidth().height(96.dp)
                                        )
                                    }
                                    if (selectionMode) {
                                        Checkbox(
                                            checked = isChecked,
                                            onCheckedChange = { toggleCheck(file) },
                                            modifier = Modifier.align(Alignment.TopStart).padding(4.dp).semantics { contentDescription = "Sélectionner la capture ${file.name}" }
                                        )
                                    }
                                    if (selectionMode) DragHandleIcon({ b -> dragStarted(file, b) },
                                        Modifier.align(Alignment.BottomEnd).padding(2.dp))
                                    if (cropMap[file.name] != null) {
                                        CropBadge(Modifier.align(Alignment.BottomStart).padding(6.dp))
                                    }
                                    if (file.name in capturesAvecNote) {
                                        NoteBadge(Modifier.align(Alignment.BottomEnd).padding(6.dp), 14)
                                    }
                                }
                                Row(
                                    Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(fmtDate(file), style = MaterialTheme.typography.bodyMedium)
                                        Text("${fmtSize(file)} · ${file.name}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1)
                                        if (ocrUnderThumbs) {
                                            val ocrLine = ocrFirstLines[file.name]
                                            if (!ocrLine.isNullOrBlank()) {
                                                Text(ocrLine, style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary, maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
        if ((dragFile != null && dragSourceGroup != null) || dragGroupId != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 0.dp)
                    .onGloballyPositioned { exitBounds = it.boundsInRoot() }
                    .background(if (dragOverExit) MaterialTheme.colorScheme.primary else Color(0xCC101418))
                    .padding(vertical = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (dragGroupId != null) "Relâcher ici pour sortir à la racine" else "Relâcher ici pour sortir du groupe",
                    color = if (dragOverExit) MaterialTheme.colorScheme.onPrimary else Color.White,
                    maxLines = 1
                )
            }
        }
    }
        if (selectionMode) {
            ExtendedFloatingActionButton(
                onClick = { actionsSheetOpen = true },
                icon = { Icon(Icons.Outlined.MoreVert, contentDescription = null) },
                text = { Text("Actions (${checked.size + checkedGroups.size})") },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 20.dp).navigationBarsPadding()
            )
        }
    }

    if (actionsSheetOpen) {
        val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { actionsSheetOpen = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${checked.size + checkedGroups.size} élément(s) sélectionné(s)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { actionsSheetOpen = false }) { Icon(Icons.Outlined.Close, contentDescription = "Fermer") }
                }
                @Composable
                fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, sub: String, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
                    Row(
                        Modifier.fillMaxWidth().clip(Rayons.Card).clickable { actionsSheetOpen = false; onClick() }.padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(icon, contentDescription = null, tint = tint)
                        Column(Modifier.padding(start = 16.dp)) {
                            Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                ActionRow(Icons.Outlined.PostAdd, "Document", "Générer un document depuis la sélection") {
                    val topGroup = topSelectedGroups().firstOrNull()
                    woSourceGroup = topGroup?.id
                    woDraftId = null
                    woSource = if (topGroup != null) null else captures.filter { it.absolutePath in checked }
                        .minByOrNull { CapturesStore.photoTime(it) }?.absolutePath
                    if (woSource == null && woSourceGroup == null) { toast(context, "Sélectionne des captures ou un groupe") } else docPickerOpen = true
                }
                ActionRow(Icons.Outlined.Share, "Partager", "Partager les captures / groupes") { shareFiles(selectedFiles(), checkedGroups.toList()) }
                ActionRow(Icons.Outlined.DriveFileRenameOutline, "Renommer", "Nommer la sélection à la suite : base, base_2, …") {
                    if (selectedFiles().isEmpty()) toast(context, "Sélectionne au moins une capture à renommer")
                    else bulkRenameOpen = true
                }
                ActionRow(Icons.Outlined.Folder, "Déplacer", "Déplacer vers un groupe…") { movePicker = true }
                ActionRow(Icons.Outlined.CreateNewFolder, "Nouveau groupe", "Créer un groupe avec la sélection") { newGroupFromPicker = false; pickerParentId = null; createAtRoot = false; showNewGroupFromSel = true }
                ActionRow(Icons.Outlined.CloudUpload, "Publier", "Publier les groupes sélectionnés (export local, rien n'est supprimé)") { publishSelection() }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                ActionRow(Icons.Outlined.DeleteOutline, "Supprimer", "Supprimer définitivement", tint = MaterialTheme.colorScheme.error) { confirmDelete = true }
            }
        }
    }

    if (docPickerOpen) {
        val docTemplates = com.ric.scantoutv5.wo.TemplateStore.list(context)
        AlertDialog(
            onDismissRequest = { docPickerOpen = false },
            title = { Text("Créer un document") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    if (woSourceGroup != null) {
                        var draftBump by remember { mutableStateOf(0) }
                        var draftToDelete by remember { mutableStateOf<com.ric.scantoutv5.DocDraft?>(null) }
                        val drafts = remember(woSourceGroup, docPickerOpen, draftBump) {
                            com.ric.scantoutv5.GroupsStore.draftsOf(context, woSourceGroup)
                        }
                        if (drafts.isNotEmpty()) {
                            var onlyVat by remember { mutableStateOf(false) }
                            val vatCount = drafts.count { it.vatReview }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 2.dp)) {
                                Text("Brouillons du groupe :", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                if (vatCount > 0) {
                                    FilterChip(
                                        selected = onlyVat,
                                        onClick = { onlyVat = !onlyVat },
                                        label = { Text("TVA à revoir ($vatCount)", fontSize = 11.sp) },
                                    )
                                }
                            }
                            val shown = if (onlyVat) drafts.filter { it.vatReview } else drafts
                            shown.sortedByDescending { it.updatedAt }.forEach { d ->
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    TextButton(onClick = { woDraftId = d.id; docPickerOpen = false; showWo = true },
                                        modifier = Modifier.weight(1f)) {
                                        Column(Modifier.fillMaxWidth()) {
                                            Text(d.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.FRANCE).format(java.util.Date(d.updatedAt)),
                                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                if (d.vatReview) {
                                                    Text("   ⚠ TVA à revoir", style = MaterialTheme.typography.labelSmall,
                                                        color = androidx.compose.ui.graphics.Color(0xFFB45309))
                                                }
                                            }
                                        }
                                    }
                                    IconButton(modifier = Modifier.size(48.dp), onClick = { draftToDelete = d }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Supprimer ce brouillon",
                                            tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                            if (draftToDelete != null) {
                                AlertDialog(
                                    onDismissRequest = { draftToDelete = null },
                                    title = { Text("Supprimer le brouillon ?") },
                                    text = { Text(draftToDelete!!.name) },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            com.ric.scantoutv5.GroupsStore.deleteDraft(context, woSourceGroup ?: return@TextButton, draftToDelete!!.id)
                                            draftToDelete = null
                                            draftBump++
                                        }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) }
                                    },
                                    dismissButton = { TextButton(onClick = { draftToDelete = null }) { Text("Annuler") } },
                                )
                            }
                            androidx.compose.material3.HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        }
                    }
                    Text("Choisis le modèle à utiliser :", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
                    TextButton(onClick = { woInitialTemplateId = null; woDraftId = null; docPickerOpen = false; showWo = true },
                        modifier = Modifier.fillMaxWidth()) {
                        Text("Formulaire vide (sans modèle)", modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                    }
                    docTemplates.forEach { t ->
                        TextButton(onClick = { woInitialTemplateId = t.id; woDraftId = null; docPickerOpen = false; showWo = true },
                            modifier = Modifier.fillMaxWidth()) {
                            Text(t.name, modifier = Modifier.weight(1f), maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                        }
                    }
                    if (docTemplates.isEmpty()) {
                        Text("Aucun modèle enregistré — crée-en un via WO › Réglages › Gérer les modèles.",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { docPickerOpen = false }) { Text("Annuler") } }
        )
    }

    if (editGroupId != null) {
        GroupEditScreen(
            groupId = editGroupId!!,
            onClose = { editGroupId = null; refreshGroups() },
            onCreateDocument = { gid ->
                editGroupId = null
                woSourceGroup = gid
                woSource = null
                woDraftId = null
                woInitialTemplateId = null
                docPickerOpen = true
            },
            onOpenTemplates = onOpenTemplates,
            onOpenBase = onOpenBase,
        )
        return
    }

    shareDialog?.let { (files, groupIds) -> ShareFormatDialog(files, groupIds) { shareDialog = null } }

    if (confirmDelete) {
        ConfirmDeleteSelectionDialog(
            checkedCount = checked.size,
            groupCount = checkedGroups.size,
            onConfirm = {
                captures.filter { it.absolutePath in checked }.forEach {
                    GroupsStore.removePageEverywhere(context, it.name)
                    OcrSelectionStore.remove(context, it.name)
                    CapturesStore.deleteScan(context, it)
                }
                topSelectedGroups().forEach { g -> groupAllPageNames(g).forEach { n -> SuggestIndex.removeCapture(context, n) } }
                topSelectedGroups().forEach { g -> GroupsStore.delete(context, g.id, deletePages = true) }
                captures = CapturesStore.list(context)
                refreshGroups()
                clearSelection()
                selectionMode = false
                confirmDelete = false
            },
            onDismiss = { confirmDelete = false }
        )
    }

    if (bulkRenameOpen) {
        // Figée à l'ouverture : l'ordre d'affichage (donc la numérotation) ne bouge pas si la
        // sélection est modifiée derrière le dialogue.
        val renFiles = remember { selectedFiles() }
        RenameSelectionDialog(
            files = renFiles,
            suggestions = remember { Suggestions.default(context, files = renFiles, includeGlobal = false) },
            onDismiss = { bulkRenameOpen = false },
            onRenamed = { ok, unchanged ->
                bulkRenameOpen = false
                clearSelection()
                selectionMode = false
                captures = CapturesStore.list(context)
                refreshGroups()
                ocrGen++
                toast(
                    context,
                    buildString {
                        append("$ok capture(s) renommée(s)")
                        if (unchanged > 0) append(" · $unchanged inchangée(s)")
                    }
                )
            }
        )
    }

    newSubGroupOf?.let { parent ->
        val subSuggestions = remember(parent.id) { Suggestions.rankedForActiveGroup(context, parent.id) }
        SuggestNameDialog(
            title = "Nouveau sous-groupe de « ${parent.name} »",
            initial = "",
            suggestions = subSuggestions,
            confirmLabel = "Créer",
            onDismiss = { newSubGroupOf = null },
            onConfirm = { name ->
                val g = GroupsStore.create(context, name, parentId = parent.id)
                markGroupActive(g.id)
                setExpanded(expandedGroups + parent.id)
                refreshGroups()
                toast(context, "Sous-groupe « $name » créé")
                newSubGroupOf = null
            }
        )
    }

    if (showNewParentFromSel) {
        val parentSelFiles = remember(checked) { captures.filter { it.absolutePath in selectedPaths() } }
        val parentSuggestions = remember(parentSelFiles) { Suggestions.default(context, files = parentSelFiles, includeGlobal = false) }
        SuggestNameDialog(
            title = "Nouveau groupe parent",
            initial = "",
            suggestions = parentSuggestions,
            confirmLabel = "Créer le parent",
            onDismiss = { showNewParentFromSel = false },
            onConfirm = { name -> createParentForSelection(name) }
        )
    }
    if (showNewGroupFromSel) {
        val selFiles = captures.filter { it.absolutePath in selectedPaths() }
        val suggestions = remember(checked) { Suggestions.default(context, files = selFiles, includeGlobal = false) }
        val createParentName = if (newGroupFromPicker)
            pickerParentId?.let { pid -> groups.firstOrNull { it.id == pid }?.name }
        else activeGroupForCreate?.name
        SuggestNameDialog(
            title = "Nouveau groupe",
            initial = "",
            suggestions = suggestions,
            confirmLabel = "Créer",
            onDismiss = { showNewGroupFromSel = false; newGroupFromPicker = false },
            parentName = createParentName,
            atRoot = createAtRoot,
            onAtRootChange = { createAtRoot = it },
            onConfirm = { name ->
                val parentId = when {
                    createAtRoot -> null
                    newGroupFromPicker -> pickerParentId
                    else -> activeGroupId
                }
                val g = GroupsStore.create(context, name.ifBlank { "Nouveau groupe" }, parentId = parentId)
                if (checked.isNotEmpty() || checkedGroups.isNotEmpty()) {
                    moveSelectionTo(g.id, g.name)  // déplace la sélection dans le nouveau dossier
                } else {
                    toast(context, "Groupe « $name » créé")
                }
                markGroupActive(g.id)
                refreshGroups()
                showNewGroupFromSel = false
                newGroupFromPicker = false
            }
        )
    }

    renameGroup?.let { g ->
        val pages = groupPages(g)
        val suggestions = remember(g.id, pages.size) { Suggestions.default(context, files = pages, groupIds = listOf(g.id), includeGlobal = false) }
        SuggestNameDialog(
            title = "Renommer le groupe",
            initial = g.name,
            suggestions = suggestions,
            confirmLabel = "Renommer",
            onDismiss = { renameGroup = null },
            onConfirm = { name ->
                GroupsStore.rename(context, g.id, name)
                refreshGroups()
                renameGroup = null
            }
        )
    }

    deleteGroup?.let { g ->
        AlertDialog(
            onDismissRequest = { deleteGroup = null },
            title = { Text("Supprimer « ${g.name} » ?") },
            text = { Text("${g.pages.size} page(s) à la racine de ce groupe. Les sous-groupes ET leurs photos seront aussi supprimés définitivement. « Dégrouper seulement » conserve tout.") },
            confirmButton = {
                TextButton(onClick = {
                    GroupsStore.delete(context, g.id, true)
                    captures = CapturesStore.list(context)
                    refreshGroups()
                    toast(context, "Groupe et photos supprimés")
                    deleteGroup = null
                }) { Text("Supprimer les photos", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = {
                    GroupsStore.ungroup(context, g.id)
                    refreshGroups()
                    toast(context, "Groupe dégroupé, photos conservées")
                    deleteGroup = null
                }) { Text("Dégrouper seulement") }
            }
        )
    }

    coverGroup?.let { g ->
        GroupCoverDialog(
            group = g,
            pages = groupPages(g),
            onPick = { page ->
                GroupsStore.setCover(context, g.id, page)
                refreshGroups()
                coverGroup = null
            },
            onDismiss = { coverGroup = null }
        )
    }

    if (!importNewGroup) importPending?.let { importedPages ->
        ImportTargetDialog(
            groups = groups,
            activeId = activeGroupId,
            onPick = { targetId ->
                if (targetId != null) {
                    importedPages.forEach { GroupsStore.addPage(context, targetId, it.name) }
                    refreshGroups()
                    val gname = GroupsStore.list(context).firstOrNull { it.id == targetId }?.name ?: "groupe"
                    val n = importedPages.size
                    toast(
                        context,
                        if (n > 1) "$n pages ajoutées à « $gname »" else "1 page ajoutée à « $gname »",
                    )
                } else {
                    val n = importedPages.size
                    toast(
                        context,
                        if (n > 1) "$n pages importées hors groupe" else "1 page importée hors groupe",
                    )
                }
                postImportProcessing(context, importedPages)
                importPending = null
            },
            onDismiss = {
                importPending?.let { postImportProcessing(context, it) }
                importPending = null
            },
            onNewGroup = { createAtRoot = false; importNewGroup = true },
        )
    }

    if (importNewGroup) {
        val imported = importPending
        val importSuggestions = remember(imported) { imported?.let { Suggestions.default(context, files = it, includeGlobal = false) } ?: emptyList() }
        SuggestNameDialog(
            title = "Nouveau groupe",
            initial = "",
            suggestions = importSuggestions,
            confirmLabel = "Créer",
            onDismiss = { importNewGroup = false },
            parentName = activeGroupForCreate?.name,
            atRoot = createAtRoot,
            onAtRootChange = { createAtRoot = it },
            onConfirm = { name ->
                val parentId = if (createAtRoot) null else activeGroupId
                val g = GroupsStore.create(context, name, parentId = parentId)
                imported?.forEach {
                    GroupsStore.addPage(context, g.id, it.name)
                }
                imported?.let { postImportProcessing(context, it) }
                markGroupActive(g.id)
                refreshGroups()
                toast(context, "Groupe « $name » créé")
                importNewGroup = false
                importPending = null
            }
        )
    }

    pendingMove?.let { (title, action) ->
        PendingMoveDialog(title = title, onConfirm = { pendingMove = null; action() }, onDismiss = { pendingMove = null })
    }

    // « Effacer l'historique… » (menu ⋮) : confirmation et purge conservées (déplacées depuis le menu caméra).
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Effacer l'historique ?") },
            text = { Text("Toutes les captures seront supprimées définitivement.") },
            confirmButton = {
                TextButton(onClick = {
                    CapturesStore.deleteAll(context)
                    GroupsStore.deleteAll(context)
                    activeGroupId = null
                    groups = emptyList()
                    captures = emptyList()
                    filterActiveOnly = false
                    expandedGroups = emptySet()
                    Settings.setExpandedGroups(context, emptySet())
                    confirmClear = false
                    toast(context, "Historique effacé")
                }) { Text("Effacer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Annuler") } }
        )
    }

}
}

@Composable
internal fun CaptureDetail(
    file: File,
    siblings: List<File> = emptyList(),
    onSelect: (File) -> Unit = {},
    onBack: () -> Unit,
    onRenamed: (File) -> Unit = {},
) {
    val context = LocalContext.current
    androidx.activity.compose.BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    // OCR courant : toute relance (rotation 90°, ré-analyse) annule l'analyse en cours au lieu
    // de la laisser écrire des zones de l'image d'avant. `ocrGen` identifie le dernier
    // lancement : lui seul remet `loading` à false (un ancien job annulé ne l'éteint pas).
    val ocrJob = remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val ocrGen = remember { intArrayOf(0) }

    var showOriginal by remember(file.absolutePath) { mutableStateOf(false) }
    val hasOpt = remember(file.absolutePath) { CapturesStore.optFile(context, file).exists() }
    var bitmap by remember(file.absolutePath, OcrSelectionStore.loadRotation(context, file.name), showOriginal) { mutableStateOf(loadRotatedBitmap(context, file, forceOriginal = showOriginal)) }
    // Recadrage mémorisé (proportions sur l'image APRÈS rotation) et mode d'édition
    var crop by remember(file.absolutePath) { mutableStateOf(OcrSelectionStore.loadCrop(context, file.name)) }
    // Quad de recadrage mémorisé (NDF 7b) : rectangle de rendu quand aucun recadrage manuel.
    // Jamais cuit dans le JPEG — supprimer #crop/#quad restitue la photo entière.
    var quadBounds by remember(file.absolutePath) { mutableStateOf(if (Settings.autoCrop(context)) QuadMapping.boundsOf(OcrSelectionStore.loadQuad(context, file.name)) else null) }
    // Recadrage EFFECTIF affiché : le manuel (#crop) fait foi, sinon le quad de la détection.
    val effectiveCrop = crop ?: quadBounds
    fun refreshCropState() {
        crop = OcrSelectionStore.loadCrop(context, file.name)
        quadBounds = if (Settings.autoCrop(context)) QuadMapping.boundsOf(OcrSelectionStore.loadQuad(context, file.name)) else null
    }
    // Cadre proposé dès l'ouverture : le recadrage mémorisé s'il existe, sinon le cadre retenu
    // par la détection quand il était fiable (#quad) — un simple relevé (#quadraw) n'est pas
    // proposé, il n'a jamais été appliqué au rendu.
    val recadrageAuto = remember(file.absolutePath) { Settings.autoCrop(context) }
    val prefilledCrop = remember(file.absolutePath) {
        (crop?.let { Rect(it[0], it[1], it[2], it[3]) }
            ?: OcrSelectionStore.loadQuad(context, file.name)
                ?.takeIf { recadrageAuto }
                ?.let { QuadMapping.boundsOf(it) }
                ?.let { Rect(it[0], it[1], it[2], it[3]) })
            ?: Rect(0.1f, 0.1f, 0.9f, 0.9f)
    }
    // Un cadre fiable (verrouillé et accroché, celui qui s'affiche en vert), le recadrage auto
    // laissé actif, et aucun recadrage manuel : le détail s'ouvre directement en recadrage, cadre
    // pré-rempli. Un geste de moins, rien d'écrit avant le ✓. Réglage désactivé, cadre seulement
    // relevé, ou recadrage manuel déjà posé = l'écran reste en lecture.
    var cropMode by remember(file.absolutePath) {
        mutableStateOf(
            CropGate.ouvreEnRecadrage(
                recadrageAutoActif = recadrageAuto,
                cadreFiable = OcrSelectionStore.loadQuad(context, file.name) != null,
                recadrageManuel = crop != null,
            )
        )
    }
    var cropDraft by remember(file.absolutePath) { mutableStateOf(prefilledCrop) }
    var cropDragMode by remember { mutableStateOf(-1) }
    // Image affichée = bitmap tourné recadré (plein cadre pendant l'édition du recadrage)
    val viewBitmap = remember(bitmap, effectiveCrop, cropMode) { bitmap?.let { cropBitmap(it, if (cropMode) null else effectiveCrop) } }
    val viewImage = remember(viewBitmap) { viewBitmap?.asImageBitmap() }


    var zones by remember { mutableStateOf<List<TextZone>>(emptyList()) }
    var selectedIds by remember { mutableStateOf(setOf<Int>()) }
    var loading by remember { mutableStateOf(false) }
    var editedText by remember { mutableStateOf("") }
    // L'utilisateur a touché la sélection ou le texte : seule cette interaction persiste le
    // texte validé (une simple ouverture ne doit pas créer un `#text` vide qui ferait passer la
    // capture pour « validée »).
    var userTouched by remember(file.absolutePath) { mutableStateOf(false) }
    // Dernier texte déjà écrit par nous : évite une double écriture du même texte (sélection
    // persistée explicitement puis LaunchedEffect(editedText)).
    var lastSavedText by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var blurry by remember { mutableStateOf(false) }
    var ppRunning by remember { mutableStateOf(false) }
    var ppResults by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var snPair by remember { mutableStateOf(Settings.snBarcodePair(context)) }
    var hlDoubts by remember { mutableStateOf(Settings.highlightDoubts(context)) }
    var showQrZone by remember { mutableStateOf(Settings.showBarcodeZone(context)) }
    var restored by remember { mutableStateOf(false) }
    var shareDetailDialog by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var reanalyzeConfirm by remember { mutableStateOf(false) }
    var deleteConfirm by remember { mutableStateOf(false) }
    // Fiche NDF : point d'entrée visible uniquement si la capture est reconnue comme note de frais
    // (fiche créée automatiquement, en cours ou dispo, ou OCR classé en ticket). Aucune analyse
    // n'est relancée ici.
    var showFiche by remember { mutableStateOf(false) }
    var badgeNdf by remember(file.name) {
        mutableStateOf(NdfAuto.badge(context, file.name, OcrSelectionStore.textOf(context, file.name)))
    }
    // Rafraîchissement : la détection post-capture écrit la fiche en arrière-plan (NdfAuto.revision
    // change). Sans cela, l'état NDF restait celui du premier affichage — l'icône fiche n'apparaissait
    // pas sur une capture tout juste détectée, et un état périmé pouvait rester affiché.
    LaunchedEffect(file.name, NdfAuto.revision) {
        badgeNdf = withContext(kotlinx.coroutines.Dispatchers.Default) {
            NdfAuto.badge(context.applicationContext, file.name)
        }
    }
    val estNdf = badgeNdf != BadgeNdf.AUCUN
    // Note dynamique de la capture : MÊME donnée que la section « Notes dynamiques » de la fiche
    // NDF — stockée avec l'OCR ([CaptureNotes]), jamais recopiée dans tickets.json. Écriture
    // debouncée (une frappe ne relit/écrit pas 70 Ko de `ocr_selection.json` par caractère) et
    // vidée à la fermeture de l'écran.
    var noteChamps by remember(file.name) { mutableStateOf(CaptureNotes.load(context, file.name)) }
    var noteDirty by remember(file.name) { mutableStateOf(false) }
    LaunchedEffect(noteChamps) {
        if (!noteDirty) return@LaunchedEffect
        kotlinx.coroutines.delay(400)
        CaptureNotes.save(context, file.name, noteChamps)
        noteDirty = false
    }
    DisposableEffect(file.name) {
        onDispose { if (noteDirty) CaptureNotes.save(context, file.name, noteChamps) }
    }

    fun normPp(s: String) = s.filter { !it.isWhitespace() }.uppercase()
    // Réinjecte les caractères PP-OCR dans la trame ML Kit (espaces/séparateurs conservés).
    // Retourne null si les longueurs (hors espaces) ne correspondent pas.
    fun mergeKeepLayout(ml: String, pp: String): String? {
        val ppChars = pp.filter { it.isLetterOrDigit() }
        val mlCore = ml.count { it.isLetterOrDigit() }
        if (ppChars.isEmpty() || ppChars.length != mlCore) return null
        val sb = StringBuilder()
        var i = 0
        for (c in ml) {
            if (c.isLetterOrDigit()) { sb.append(ppChars[i]); i++ } else sb.append(c)
        }
        return sb.toString()
    }
    fun doubtful(z: TextZone): Boolean = !z.isBarcode &&
        Regex("[A-Za-z0-9]{4,}").findAll(z.text).any { m ->
            val t = m.value; t.any(Char::isDigit) && t.any { it in "0O1lI5S8B" }
        }
    // Contrôle SN/QR : si une ligne OCR contient la valeur d'un code-barres (comparaison alphanum),
    // on corrige en place uniquement les caractères concernés. Sinon la ligne est laissée telle quelle.
    // Aligne la valeur du code-barres sur la ligne OCR par fenêtre glissante (tolère les substitutions OCR),
    // remplace la fenêtre par la valeur exacte, et nettoie un glyphe-piège résiduel (« I » de logo) collé après « SN ».
    fun correctLineWithBarcodes(line: String, barcodes: List<TextZone>): String {
        val idxMap = mutableListOf<Int>()
        val normSb = StringBuilder()
        for ((i, c) in line.withIndex()) {
            if (c.isLetterOrDigit()) { normSb.append(c.uppercaseChar()); idxMap.add(i) }
        }
        val nz = normSb.toString()
        if (nz.isEmpty()) return line
        for (b in barcodes) {
            val nb = b.text.uppercase().filter { it.isLetterOrDigit() }
            if (nb.length < 6 || nz.length < nb.length) continue
            var bestAt = -1; var bestMatch = -1
            for (i in 0..nz.length - nb.length) {
                var m = 0
                for (j in nb.indices) if (nz[i + j] == nb[j]) m++
                if (m > bestMatch) { bestMatch = m; bestAt = i }
            }
            if (bestMatch < (nb.length * 3 + 4) / 5) continue  // < 60 % de caractères identiques : pas la même chaîne
            val from = idxMap[bestAt]
            val to = idxMap[bestAt + nb.length - 1] + 1
            var prefix = line.substring(0, from)
            prefix = prefix.replace(Regex("""(?i)(S[/ ]?N)[Il1|]\s*$"""), "$1 ")
            val corrected = prefix + b.text.trim() + line.substring(to)
            return corrected
        }
        return line
    }

    fun applyBarcodeCorrections(zones: List<TextZone>, keepBarcodes: Boolean): List<TextZone> {
        val barcodes = zones.filter { it.isBarcode }
        return zones.mapNotNull { z ->
            if (z.isBarcode) { if (keepBarcodes) z else null }
            else {
                val corrected = correctLineWithBarcodes(z.text, barcodes)
                if (corrected != z.text) z.copy(text = corrected) else z
            }
        }
    }

    // Affichage : corrections SN + charge brute pour les zones code-barres (rawValue)
    fun displayZones(z: List<TextZone>): List<TextZone> =
        (if (snPair) applyBarcodeCorrections(z, showQrZone) else z)
            .map { it2 -> if (it2.isBarcode && !it2.rawValue.isNullOrEmpty()) it2.copy(text = it2.rawValue) else it2 }

    fun shownZones(): List<TextZone> {
        val base = displayZones(zones)
        return if (showQrZone) base else base.filter { !it.isBarcode }
    }

    fun renderWithPp(sel: List<TextZone>, pp: Map<Int, String>): String =
        sel.flatMap { z ->
            val lines = mutableListOf(z.text)
            if (snPair && z.isBarcode) {
                val raw = z.text.trim()
                val sn = OcrEngine.sanitizeSn(z.rawValue ?: z.text).trim()
                if (sn.isNotEmpty() && sn != raw) lines.add("SN " + sn)
            }
            pp[z.id]?.let { ppText ->
                val merged = mergeKeepLayout(z.text, ppText)
                if (merged != null && normPp(merged) != normPp(z.text)) lines[lines.size - 1] = merged
            }
            lines
        }.joinToString("\n")
    var zoom by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    fun restoreSelection(result: List<TextZone>, resetSelection: Boolean = false): Pair<Set<Int>, Boolean> {
        if (resetSelection) {
            // « Re-analyser l'OCR » / « Lancer l'OCR » : réinitialiser la sélection = toutes les
            // zones visibles de la nouvelle analyse (sinon un texte tout désélectionné laissait
            // une sélection vide et la re-analyse ne sélectionnait rien).
            ppResults = emptyMap()
            val ids = shownZones().map { it.id }.toSet()
            selectedIds = ids
            editedText = renderWithPp(shownZones().filter { it.id in ids }, emptyMap())
            return ids to false
        }
        userTouched = false
        val saved = OcrSelectionStore.load(context, file.name)
        val norm = { t: String -> t.lowercase().filter { !it.isWhitespace() } }
        val remaining = saved.map { norm(it) }.toMutableList()
        val ids = mutableSetOf<Int>()
        val shown = displayZones(result)
        fun candidates(z: TextZone): List<String> = buildList {
            add(norm(z.text))
            if (z.isBarcode) {
                add(norm(OcrEngine.sanitizeSn(z.text)))
                z.rawValue?.let { add(norm(it)) }
            }
        }
        for (z in shown) {
            val idx = candidates(z).firstNotNullOfOrNull { c -> remaining.indexOf(c).takeIf { it >= 0 } }
            if (idx != null && idx >= 0) { ids.add(z.id); remaining.removeAt(idx) }
        }
        selectedIds = ids
        val validated = OcrSelectionStore.loadText(context, file.name)
        val base = shown.filter { it.id in ids }
        editedText = validated ?: renderWithPp(base, emptyMap())
        lastSavedText = editedText
        return ids to (validated != null)
    }

    fun runOcr(resetSelection: Boolean = false) {
        val srcBmp = bitmap ?: return
        // Une analyse encore en cours appartient à l'image d'avant (rotation) : on l'annule
        // avant de relancer, sinon deux OCR concurrents écrivent zones/texte/bitmap.
        ocrJob.value?.cancel()
        val gen = ++ocrGen[0]
        loading = true
        ocrJob.value = scope.launch {
            try {
                val withBarcodes = Settings.barcodesEnabled(context) || snPair
                var finalBmp: android.graphics.Bitmap = srcBmp
                var result: List<TextZone> = OcrEngine.recognize(srcBmp, withBarcodes)
                ensureActive()
                // 180° automatique uniquement si PP-OCR (confiance par ligne) préfère nettement l'image retournée.
                fun ppConfidence(bmp: android.graphics.Bitmap, res: List<TextZone>): Double {
                    val lines = res.filter { !it.isBarcode && it.text.length >= 4 }
                        .sortedByDescending { it.box.width().toLong() * it.box.height() }
                        .take(4)
                    var sum = 0.0; var wsum = 0.0
                    for (l in lines) {
                        val r = PpOcrRec.recognize(context, bmp, l.box) ?: continue
                        val wgt = l.text.length.toDouble()
                        sum += r.confidence * wgt; wsum += wgt
                    }
                    return if (wsum == 0.0) 0.0 else sum / wsum
                }
                run {
                    val flipped = rotateBitmapTop(srcBmp, 180f)
                    val flippedRes = OcrEngine.recognize(flipped, withBarcodes)
                    val c0 = ppConfidence(srcBmp, result)
                    val cF = ppConfidence(flipped, flippedRes)
                    if (c0 > 0.0 && cF > c0 * 1.2 && cF >= 0.55) {
                        finalBmp = flipped; result = flippedRes
                        ppResults = emptyMap()
                        bitmap = flipped
                        zoom = 1f; pan = androidx.compose.ui.geometry.Offset.Zero
                        val cur = OcrSelectionStore.loadRotation(context, file.name)
                        OcrSelectionStore.saveRotation(context, file.name, cur + 180)
                        OcrSelectionStore.rotateCrop(context, file.name, 180)
                        // Le quad de recadrage (NDF 7a) tourne avec la photo, sinon il désignerait
                        // une autre zone après une rotation (il vit dans le repère du fichier).
                        OcrSelectionStore.rotateQuad(context, file.name, 180)
                        refreshCropState()
                    }
                }

                blurry = withContext(Dispatchers.Default) { BlurDetector.isBlurry(finalBmp) }
                ensureActive()
                zones = result
                val (savedIds, _) = restoreSelection(result, resetSelection)
                restored = true
                if (resetSelection) {
                    // Action explicite : la nouvelle analyse valide toutes les zones visibles.
                    userTouched = true
                    val sel = shownZones().filter { it.id in savedIds }
                    val txt = renderWithPp(sel, emptyMap())
                    OcrSelectionStore.saveSelection(context, file.name, sel.map { it.text }, txt)
                    lastSavedText = txt
                }
                val ids = savedIds
                val shownResult = displayZones(result)
                val targets = shownResult.filter { it.id in ids && !it.isBarcode && doubtful(it) }
                if (targets.isNotEmpty()) {
                    // Enfant du job OCR : annulé avec lui (une rotation ne laisse pas un
                    // raffinement PP-OCR écrire les zones de l'image d'avant).
                    launch {
                        ppRunning = true
                        try {
                            val pp = mutableMapOf<Int, String>()
                            withContext(Dispatchers.Default) {
                                for (z in targets) PpOcrRec.recognize(context, finalBmp, z.box)?.let { pp[z.id] = it.text }
                            }
                            ppResults = ppResults + pp
                            val sel = displayZones(result).filter { it.id in ids }
                            // Ne pas écraser un texte validé/mémorisé par la ré-analyse PP-OCR, sauf
                            // re-analyse explicite (resetSelection).
                            if (resetSelection || OcrSelectionStore.loadText(context, file.name) == null) {
                                editedText = renderWithPp(sel, ppResults)
                            }
                        } finally {
                            ppRunning = false
                        }
                    }
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (e: Exception) {
                restored = true
                AppToast.post("OCR échoué: ${e.message}")
            } finally {
                if (ocrGen[0] == gen) {
                    loading = false
                    ocrJob.value = null
                }
            }
        }
    }

    // Rotation 90° horaire commune à TOUS les modes de la fiche capture (lecture, recadrage,
    // icône de la barre haute) : rotation non destructive (paramètre #rot + recadrage/quad qui
    // suivent), bitmap tourné, OCR relancé. En recadrage, le cadre `cropDraft` pivote aussi dans
    // le même sens (même repère que l'image affichée) via le helper pur testé rotateRect.
    fun rotate90() {
        val b = bitmap
        if (b == null) {
            AppToast.post("Image indisponible")
            return
        }
        val rot = (OcrSelectionStore.loadRotation(context, file.name) + 90) % 360
        OcrSelectionStore.saveRotation(context, file.name, rot)
        // le recadrage mémorisé suit la rotation (même repère que l'affichage)
        OcrSelectionStore.rotateCrop(context, file.name, 90)
        OcrSelectionStore.rotateQuad(context, file.name, 90)
        refreshCropState()
        if (cropMode) {
            val c = cropDraft
            OcrSelectionStore.rotateRect(floatArrayOf(c.left, c.top, c.right, c.bottom), 90)?.let { r ->
                cropDraft = Rect(r[0], r[1], r[2], r[3])
            }
        }
        bitmap = rotateBitmapTop(b, 90f)
        ppResults = emptyMap()
        zoom = 1f; pan = androidx.compose.ui.geometry.Offset.Zero
        // runOcr() annule l'OCR encore en cours (image d'avant) avant de relancer : pas de
        // relance concurrente, et la rotation est déjà appliquée ci-dessus.
        runOcr()
    }

    LaunchedEffect(file.absolutePath) { runOcr() }

    val ambiguousTokens = remember(editedText) {
        Regex("[A-Za-z0-9]{4,}").findAll(editedText).map { it.value }
            .filter { t -> t.any { it.isDigit() } && (t.contains('O') || t.contains('0') || t.contains('o')) }
            .distinct().toList()
    }



    fun refreshAfterSelectionChange() {
        val sel = shownZones().filter { it.id in selectedIds }
        val txt = renderWithPp(sel, ppResults)
        editedText = txt
        userTouched = true
        // Zones + texte validé + trace `#ocr` en une écriture atomique : la désélection (même
        // totale, texte "") est persistée et l'analyse automatique ne la réécrira plus.
        OcrSelectionStore.saveSelection(context, file.name, sel.map { it.text }, txt)
        lastSavedText = txt
        val missing = sel.filter { doubtful(it) && it.id !in ppResults }
        val bmp = bitmap
        if (missing.isNotEmpty() && bmp != null) {
            scope.launch {
                ppRunning = true
                val texts = mutableMapOf<Int, String>()
                withContext(Dispatchers.Default) {
                    for (z in missing) PpOcrRec.recognize(context, bmp, z.box)?.takeIf { it.text.isNotBlank() }?.let { texts[z.id] = it.text }
                }
                ppResults = ppResults + texts
                editedText = renderWithPp(shownZones().filter { it.id in selectedIds }, ppResults)
                ppRunning = false
            }
        }
    }

    if (showFiche) {
        com.ric.scantoutv5.receipt.TicketFicheScreen(captureName = file.name, onClose = {
            showFiche = false
            // Fermeture de l'écran fiche = contrôle humain : la fiche passe « en cours » → « dispo ».
            badgeNdf = NdfAuto.badge(context, file.name)
            // La fiche NDF édite la MÊME note (source de vérité unique) : on relit l'état à la
            // fermeture pour que l'édition faite là-bas apparaisse ici, et inversement.
            if (noteDirty) { CaptureNotes.save(context, file.name, noteChamps); noteDirty = false }
            noteChamps = CaptureNotes.load(context, file.name)
        })
        return
    }

    Column(Modifier.fillMaxSize()) {
        // TopAppBar 1 ligne : retour · nom + sous-titre date · groupe · SN · Fiche NDF (si NDF) · ⋮
        val idx = siblings.indexOfFirst { it.absolutePath == file.absolutePath }
        val captureTime = remember(file.absolutePath) { CapturesStore.photoTime(file) }
        val captureGroupObj = remember(file.absolutePath, file.lastModified()) {
            GroupsStore.groupsOf(context, file.name).firstOrNull()
        }
        val captureGroup = captureGroupObj?.name
        // SN de la capture : celui du GROUPE PARENT fait foi et reste affiché même si la page a lu
        // autre chose. Un numéro de page différent est un sous-objet, pas l'identité de la capture.
        val parentSn = remember(file.absolutePath, captureGroupObj?.id, file.lastModified()) {
            captureGroupObj?.let { SnLinkStore.snOf(context, it.id) }
        }
        val pageSn = remember(file.absolutePath, file.lastModified()) {
            SnDetect.fromText(context, OcrSelectionStore.loadText(context, file.name))
        }
        val captureSn = parentSn ?: pageSn
        val sousObjetSn = pageSn?.takeIf { parentSn != null && it != parentSn }
        val captureSnInBase = remember(captureSn) {
            captureSn?.let { runCatching { com.ric.scantoutv5.wo.FichesMachines.findBySn(context, it) }.getOrNull() }
        }
        val dateLabel = remember(captureTime) {
            SimpleDateFormat("d MMM yyyy · HH:mm", Locale.FRANCE).format(Date(captureTime))
                .replaceFirstChar { it.uppercase() }
        }
        var detailMenuOpen by remember { mutableStateOf(false) }
        @Composable fun detailMenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color? = null, enabled: Boolean = true, action: () -> Unit) {
            DropdownMenuItem(
                text = { Text(label, color = tint ?: MaterialTheme.colorScheme.onSurface) },
                leadingIcon = { Icon(icon, modifier = Modifier.size(20.dp), contentDescription = null, tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant) },
                enabled = enabled,
                onClick = { detailMenuOpen = false; action() }
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(modifier = Modifier.size(48.dp), onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Retour")
            }
            Column(Modifier.weight(1f).padding(end = 4.dp)) {
                Text(
                    file.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sn = captureSn
                val subtitle = buildString {
                    append(dateLabel)
                    append(" · ")
                    append(captureGroup ?: "hors groupe")
                    if (sn != null) {
                        append(" · SN $sn")
                        if (captureSnInBase == null) append(" (introuvable en base)")
                    }
                    sousObjetSn?.let { append(" · sous-objet $it") }
                }
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (sn != null && captureSnInBase == null) Couleur.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (estNdf) {
                FilledTonalButton(
                    onClick = {
                        if (editedText.isNotBlank()) OcrSelectionStore.saveText(context, file.name, editedText)
                        showFiche = true
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(40.dp)
                ) {
                    NdfBadge(badgeNdf, Modifier, 18)
                    Spacer(Modifier.width(4.dp))
                    Text("Fiche NDF", style = MaterialTheme.typography.labelMedium)
                }
            }
            // Rotation toujours accessible : barre haute, indépendante du mode (lecture ou
            // recadrage) et du défilement de la fiche.
            IconButton(modifier = Modifier.size(48.dp), onClick = { rotate90() }) {
                Icon(Icons.Outlined.Rotate90DegreesCw, contentDescription = "Pivoter de 90°",
                    tint = MaterialTheme.colorScheme.primary)
            }
            Box {
                IconButton(modifier = Modifier.size(48.dp), onClick = { detailMenuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Options de la capture", tint = MaterialTheme.colorScheme.primary)
                }
                DropdownMenu(expanded = detailMenuOpen, onDismissRequest = { detailMenuOpen = false }) {
                    detailMenuItem(Icons.Outlined.Share, "Partager") {
                        // LaunchedEffect(editedText) persiste déjà le texte ; ne jamais écraser l'OCR
                        // stocké avec un "" tant que runOcr()/restoreSelection() n'a pas rempli editedText.
                        if (editedText.isNotBlank()) OcrSelectionStore.saveText(context, file.name, editedText)
                        shareDetailDialog = true
                    }
                    detailMenuItem(Icons.Outlined.DriveFileRenameOutline, "Renommer") { renameDialog = true }
                    if (hasOpt) {
                        detailMenuItem(Icons.Outlined.SwapHoriz, if (showOriginal) "Voir le dérivé" else "Voir l'original") {
                            showOriginal = !showOriginal
                        }
                    }
                    detailMenuItem(Icons.Outlined.AutoAwesome, "Re-analyser l'OCR", enabled = !loading) {
                        if (OcrSelectionStore.loadText(context, file.name) != null) {
                            reanalyzeConfirm = true
                        } else {
                            OcrSelectionStore.saveText(context, file.name, null)
                            runOcr(resetSelection = true)
                        }
                    }
                    HorizontalDivider()
                    detailMenuItem(Icons.Outlined.DeleteOutline, "Supprimer", tint = MaterialTheme.colorScheme.error) { deleteConfirm = true }
                }
            }
        }

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Fiche NDF : créée automatiquement après la capture (NdfAuto) quand le classifieur
        // reconnaît un ticket ou une facture. Plus de bouton manuel « Forcer » : un point
        // d'entrée unique, l'icône badge de la barre d'outils.
        val curBitmap = viewBitmap
        if (curBitmap != null && viewImage != null) {
            val bmpSafe = curBitmap
            val aspect = bmpSafe.width.toFloat() / bmpSafe.height.toFloat()
            // Cadre du recadrage dans le repère du bitmap COMPLET : les zones OCR y sont exprimées
            // (le recadrage effectif = manuel #crop sinon quad de détection #quad — les zones OCR
            // doivent être ramenées dans les deux cas, sinon elles sont perdues hors cadre)
            val cropFrame = cropRectOf(bitmap?.width ?: bmpSafe.width, bitmap?.height ?: bmpSafe.height, if (cropMode) null else effectiveCrop)
            val maxH = 340.dp
            BoxWithConstraints(
                Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
            // le cadre grandit en layout avec le zoom jusqu'à la largeur écran, puis relais graphique
            val w0 = minOf(maxWidth, maxH * aspect)
            val cap = (maxWidth / w0).coerceAtLeast(1f)
            val layoutZoom = minOf(zoom, cap)
            val layerZoom = zoom / layoutZoom
            val w = w0 * layoutZoom
            val h = w / aspect
            // Un seul détecteur pour tap, pincement, déplacement et balayage. Deux détecteurs
            // voisins se volaient le geste : celui du tap avalait le glissement, et la fiche
            // ouverte depuis un groupe ne passait plus d'une capture à l'autre.
            // viewSize n'est PAS une clé de pointerInput : sous le plafond `cap`, chaque pas de
            // zoom change la taille du cadre (layoutZoom) donc viewSize — le détecteur était
            // relancé en pleine pince et le geste mourait après le premier pas.
            val gestures = if (cropMode) Modifier else Modifier
                    .pointerInput(idx, siblings.size) {
                        val slop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var moved = false
                            var accX = 0f
                            while (true) {
                                val event = awaitPointerEvent()
                                val panChange = event.calculatePan()
                                val zoomChange = event.calculateZoom()
                                if (event.changes.count { it.pressed } >= 2) {
                                    // pincement : l'image se met à l'échelle et se déplace ;
                                    // bornes recalées sur le zoom d'après, pas celui d'avant
                                    val nz = (zoom * zoomChange).coerceIn(1f, 8f)
                                    zoom = nz
                                    val lz = nz / minOf(nz, cap)
                                    val maxPanX = viewSize.width * (lz - 1f) / 2f
                                    val maxPanY = viewSize.height * (lz - 1f) / 2f
                                    pan = Offset(
                                        (pan.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                        (pan.y + panChange.y).coerceIn(-maxPanY, maxPanY)
                                    )
                                    moved = true
                                } else {
                                    val lz = zoom / minOf(zoom, cap)
                                    val maxPanX = viewSize.width * (lz - 1f) / 2f
                                    val maxPanY = viewSize.height * (lz - 1f) / 2f
                                    accX += panChange.x
                                    if (kotlin.math.abs(accX) > slop ||
                                        kotlin.math.abs(panChange.y) > slop
                                    ) moved = true
                                    if (zoom > 1.01f) {
                                        pan = Offset(
                                            (pan.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                            (pan.y + panChange.y).coerceIn(-maxPanY, maxPanY)
                                        )
                                    } else if (siblings.size > 1 && kotlin.math.abs(accX) > 260f) {
                                        // À zoom 1 le glissement horizontal ne déplace rien : on
                                        // l'utilise pour passer d'une capture à l'autre.
                                        if (accX > 0f) {
                                            if (idx > 0) onSelect(siblings[idx - 1])
                                        } else if (idx in 0 until siblings.size - 1) {
                                            onSelect(siblings[idx + 1])
                                        }
                                        accX = 0f
                                    }
                                }
                                if (panChange != Offset.Zero) event.changes.forEach { it.consume() }
                                if (event.changes.none { it.pressed }) break
                            }
                            if (!moved) {
                                val offset = down.position
                            if (viewSize.width == 0) return@awaitEachGesture
                            val cx = viewSize.width / 2f
                            val cy = viewSize.height / 2f
                            val lz = zoom / minOf(zoom, cap)
                            // position dans le repere de l'image non transformee
                            val lx = (offset.x - cx - pan.x) / lz + cx
                            val ly = (offset.y - cy - pan.y) / lz + cy
                            val sx = bmpSafe.width.toFloat() / viewSize.width
                            val sy = bmpSafe.height.toFloat() / viewSize.height
                            // repère du bitmap complet = repère du bitmap affiché + origine du recadrage
                            val ix = lx * sx + cropFrame.left
                            val iy = ly * sy + cropFrame.top
                            val hit = shownZones().lastOrNull { z ->
                                ix >= z.box.left && ix <= z.box.right && iy >= z.box.top && iy <= z.box.bottom
                            }
                            if (hit != null) {
                                selectedIds = if (hit.id in selectedIds) selectedIds - hit.id else selectedIds + hit.id
                                refreshAfterSelectionChange()
                            }
                            }
                        }
                    }
            Box(
                Modifier
                    .size(w, h)
                    .onGloballyPositioned { viewSize = it.size }
                    .then(gestures)
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = layerZoom,
                            scaleY = layerZoom,
                            translationX = pan.x,
                            translationY = pan.y
                        )
                ) {
                Image(
                    bitmap = viewImage,
                    contentDescription = file.name,
                    modifier = Modifier.fillMaxSize()
                )
                if (viewSize != IntSize.Zero) {
                    Canvas(Modifier.fillMaxSize()) {
                        val sx = size.width / bmpSafe.width
                        val sy = size.height / bmpSafe.height
                        shownZones().forEach { z ->
                            // zone ramenée dans le repère de l'image recadrée ; hors cadre = non dessinée
                            val l = (z.box.left - cropFrame.left) * sx
                            val t = (z.box.top - cropFrame.top) * sy
                            val r = (z.box.right - cropFrame.left) * sx
                            val b = (z.box.bottom - cropFrame.top) * sy
                            val vl = l.coerceAtLeast(0f); val vt = t.coerceAtLeast(0f)
                            val vr = r.coerceAtMost(size.width); val vb = b.coerceAtMost(size.height)
                            if (vr <= vl || vb <= vt) return@forEach
                            val sel = z.id in selectedIds
                            drawRect(
                                color = if (sel) Color(0x66FFEB3B) else Color(0x33000000),
                                topLeft = Offset(vl, vt),
                                size = Size(vr - vl, vb - vt)
                            )
                            drawRect(
                                color = if (sel) Color(0xFFFFEB3B) else Color(0xFF80DEEA),
                                topLeft = Offset(vl, vt),
                                size = Size(vr - vl, vb - vt),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = if (sel) 5f else 2f)
                            )
                        }
                    }
                }
                }
                // Éditeur de recadrage : voile hors sélection + rectangle + 4 poignées d'angle.
                // Un tap simple (sans glissement) bascule la zone OCR sous le doigt, comme en
                // lecture : quand la détection auto + recadrage auto ouvrent le détail en
                // recadrage, l'utilisateur peut quand même désélectionner les zones.
                if (cropMode) {
                    Canvas(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(file.absolutePath) {
                                val minS = 0.06f
                                val th = 30.dp.toPx()
                                val slop = viewConfiguration.touchSlop
                                fun grab(p: Offset): Int {
                                    val c = cropDraft
                                    val l = c.left * size.width; val t = c.top * size.height
                                    val r = c.right * size.width; val b = c.bottom * size.height
                                    return when {
                                        p.x <= l + th && p.y <= t + th -> 1 // haut-gauche
                                        p.x >= r - th && p.y <= t + th -> 2 // haut-droite
                                        p.x <= l + th && p.y >= b - th -> 3 // bas-gauche
                                        p.x >= r - th && p.y >= b - th -> 4 // bas-droite
                                        p.x > l && p.x < r && p.y > t && p.y < b -> 0 // déplacement
                                        else -> -1
                                    }
                                }
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val start = down.position
                                    cropDragMode = grab(start)
                                    var dragging = false
                                    var last = start
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        if (!dragging && (change.position - start).getDistance() > slop) dragging = true
                                        if (dragging) {
                                            val delta = change.position - last
                                            last = change.position
                                            change.consume()
                                            if (cropDragMode < 0 || viewSize.width == 0 || viewSize.height == 0) continue
                                            val cur = cropDraft
                                            val dx = delta.x / viewSize.width
                                            val dy = delta.y / viewSize.height
                                            var l = cur.left; var t = cur.top; var r = cur.right; var b = cur.bottom
                                            when (cropDragMode) {
                                                0 -> {
                                                    val nw = r - l; val nh = b - t
                                                    l = (l + dx).coerceIn(0f, 1f - nw); r = l + nw
                                                    t = (t + dy).coerceIn(0f, 1f - nh); b = t + nh
                                                }
                                                1 -> { l = (l + dx).coerceIn(0f, r - minS); t = (t + dy).coerceIn(0f, b - minS) }
                                                2 -> { r = (r + dx).coerceIn(l + minS, 1f); t = (t + dy).coerceIn(0f, b - minS) }
                                                3 -> { l = (l + dx).coerceIn(0f, r - minS); b = (b + dy).coerceIn(t + minS, 1f) }
                                                4 -> { r = (r + dx).coerceIn(l + minS, 1f); b = (b + dy).coerceIn(t + minS, 1f) }
                                            }
                                            cropDraft = Rect(l, t, r, b)
                                        }
                                    }
                                    if (!dragging && viewSize.width > 0 && viewSize.height > 0) {
                                        // Tap : même repère que le bitmap complet (ici l'image est
                                        // affichée en plein cadre, sans zoom ni pan).
                                        val ix = start.x * bmpSafe.width / viewSize.width
                                        val iy = start.y * bmpSafe.height / viewSize.height
                                        val hit = shownZones().lastOrNull { z ->
                                            ix >= z.box.left && ix <= z.box.right && iy >= z.box.top && iy <= z.box.bottom
                                        }
                                        if (hit != null) {
                                            selectedIds = if (hit.id in selectedIds) selectedIds - hit.id else selectedIds + hit.id
                                            refreshAfterSelectionChange()
                                        }
                                    }
                                    cropDragMode = -1
                                }
                            }
                    ) {
                        val c = cropDraft
                        val l = c.left * size.width; val t = c.top * size.height
                        val r = c.right * size.width; val b = c.bottom * size.height
                        val scrim = Color(0x99000000)
                        drawRect(scrim, Offset(0f, 0f), Size(size.width, t))
                        drawRect(scrim, Offset(0f, b), Size(size.width, size.height - b))
                        drawRect(scrim, Offset(0f, t), Size(l, b - t))
                        drawRect(scrim, Offset(r, t), Size(size.width - r, b - t))
                        drawRect(Color.White, Offset(l, t), Size(r - l, b - t),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f))
                        val hs = 18f
                        for ((hx, hy) in listOf(l to t, r to t, l to b, r to b)) {
                            drawRect(Color.White, Offset(hx - hs / 2f, hy - hs / 2f), Size(hs, hs))
                        }
                    }
                }
            }
            if (siblings.size > 1) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(8.dp)
                        .background(Color(0x99000000), Rayons.Bubble)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("${idx + 1}/${siblings.size}", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
            }
        }

        // Barre d'icônes compacte sous l'image
        if (cropMode) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(modifier = Modifier.size(48.dp), onClick = {
                    val l = cropDraft.left.coerceIn(0f, 1f)
                    val t = cropDraft.top.coerceIn(0f, 1f)
                    val r = cropDraft.right.coerceIn(0f, 1f)
                    val b = cropDraft.bottom.coerceIn(0f, 1f)
                    OcrSelectionStore.saveCrop(context, file.name, floatArrayOf(l, t, r, b))
                    refreshCropState()
                    cropMode = false
                    zoom = 1f; pan = androidx.compose.ui.geometry.Offset.Zero
                    AppToast.post("Recadrage appliqué")
                }) { Icon(Icons.Outlined.Check, contentDescription = "Valider le recadrage", tint = Couleur.primary) }
                IconButton(modifier = Modifier.size(48.dp), onClick = { cropMode = false }) {
                    Icon(Icons.Outlined.Close, contentDescription = "Annuler le recadrage", tint = Couleur.texte)
                }
                // Rotation en mode recadrage : l'image ET cropDraft tournent de 90° horaire
                // (rotate90() fait pivoter le cadre du même sens).
                IconButton(modifier = Modifier.size(48.dp), onClick = { rotate90() }) {
                    Icon(Icons.Outlined.Rotate90DegreesCw, contentDescription = "Pivoter de 90°", tint = Couleur.texte)
                }
                OutlinedButton(
                    onClick = {
                        // Réinitialiser = retirer le recadrage MANUEL ; le quad automatique de la
                        // détection (NDF 7b) reste le cadrage de rendu (aucune donnée détruite,
                        // #quad intact → réversible).
                        OcrSelectionStore.saveCrop(context, file.name, null)
                        crop = null
                        cropDraft = quadBounds?.let { Rect(it[0], it[1], it[2], it[3]) } ?: Rect(0.1f, 0.1f, 0.9f, 0.9f)
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) { Text("Réinitialiser", style = MaterialTheme.typography.labelMedium) }
                OutlinedButton(
                    onClick = {
                        val src = bitmap
                        if (src == null) { AppToast.post("Image indisponible"); return@OutlinedButton }
                        val l = cropDraft.left.coerceIn(0f, 1f); val t = cropDraft.top.coerceIn(0f, 1f)
                        val r = cropDraft.right.coerceIn(0f, 1f); val b = cropDraft.bottom.coerceIn(0f, 1f)
                        if (r - l < 0.02f || b - t < 0.02f) { AppToast.post("Zone trop petite"); return@OutlinedButton }
                        val cropped = cropBitmap(src, floatArrayOf(l, t, r, b))
                        val target = CapturesStore.newCaptureFile(context)
                        val ok = runCatching {
                            java.io.FileOutputStream(target).use { out ->
                                cropped.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, out)
                            }
                        }.isSuccess
                        if (ok) {
                            // Une page n'appartient qu'à un seul groupe : on prend le groupe source, sinon le groupe actif.
                            val all = GroupsStore.list(context)
                            val srcGroup = all.firstOrNull { file.name in it.pages }
                            val destGroup = srcGroup ?: all.firstOrNull { it.id == GroupsStore.activeGroupId(context) }
                            if (destGroup != null) {
                                GroupsStore.addPage(context, destGroup.id, target.name)
                            }
                            AppToast.post(
                                if (destGroup != null) "Nouvelle capture ajoutée à « ${destGroup.name} »"
                                else "Nouvelle capture créée (aucun groupe)"
                            )
                            cropMode = false
                        } else {
                            runCatching { target.delete() }
                            AppToast.post("Échec de la création")
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) { Text("Nouvelle capture", style = MaterialTheme.typography.labelMedium) }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        // Pré-remplissage du cadre : recadrage effectif, sinon les quatre coins relevés à la
                        // prise quand le cadre n'était pas fiable (#quadraw) — « pour un recadrage ultérieur ».
                        cropDraft = effectiveCrop?.let { Rect(it[0], it[1], it[2], it[3]) }
                            ?: OcrSelectionStore.loadQuadRaw(context, file.name)?.let { QuadMapping.boundsOf(it) }
                                ?.let { Rect(it[0], it[1], it[2], it[3]) }
                            ?: Rect(0.1f, 0.1f, 0.9f, 0.9f)
                        zoom = 1f; pan = androidx.compose.ui.geometry.Offset.Zero
                        cropMode = true
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Outlined.Crop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Rogner", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { rotate90() },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Outlined.Rotate90DegreesCw, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pivoter", style = MaterialTheme.typography.labelMedium)
                }
                if (hasOpt) {
                    FilterChip(
                        selected = showOriginal,
                        onClick = { showOriginal = !showOriginal },
                        label = { Text(if (showOriginal) "Original" else "Dérivé", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.semantics {
                            stateDescription = if (showOriginal) "Affichage original — toucher pour voir le dérivé q${Settings.optQuality(context)}" else "Affichage q${Settings.optQuality(context)} compressé — toucher pour voir l'original"
                        }
                    )
                }
            }
        }
        if (blurry) {
            Text(
                "⚠ Photo floue — stabilisez l'appareil ou rapprochez-vous, puis reprenez la capture.",
                color = Couleur.accent,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }

        LaunchedEffect(editedText) {
            // Persiste uniquement une modification utilisateur (ou la fin d'une ré-analyse PP) :
            // jamais le texte issu de la simple restauration à l'ouverture.
            if (restored && userTouched && editedText != lastSavedText) {
                OcrSelectionStore.saveText(context, file.name, editedText)
                OcrSelectionStore.markAnalyzed(context, file.name)
                lastSavedText = editedText
            }
        }

        var ocrExpanded by remember { mutableStateOf(true) }
        var ocrMenuOpen by remember { mutableStateOf(false) }
        val doubtCount = shownZones().count { doubtful(it) }
        @Composable fun ocrToggleItem(label: String, on: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, action: () -> Unit) {
            DropdownMenuItem(
                text = { Text(label) },
                leadingIcon = { Icon(icon, modifier = Modifier.size(20.dp), contentDescription = null, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
                trailingIcon = if (on) {
                    { Icon(Icons.Outlined.Check, modifier = Modifier.size(20.dp), contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                } else null,
                onClick = { ocrMenuOpen = false; action() }
            )
        }
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            shape = Rayons.Medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(modifier = Modifier.size(40.dp), onClick = { ocrExpanded = !ocrExpanded }) {
                    Icon(
                        if (ocrExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        contentDescription = if (ocrExpanded) "Replier le texte OCR" else "Déplier le texte OCR"
                    )
                }
                Text("Texte OCR", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (doubtCount > 0) {
                    Text("$doubtCount doute${if (doubtCount > 1) "s" else ""}",
                        style = MaterialTheme.typography.labelSmall, color = Couleur.accent, maxLines = 1)
                    Spacer(Modifier.width(4.dp))
                }
                CopyIconButton(text = editedText, label = "Copier le texte OCR", buttonSize = 40.dp, iconSize = 18.dp)
                Box {
                    IconButton(modifier = Modifier.size(40.dp), onClick = { ocrMenuOpen = true }) {
                        Icon(Icons.Outlined.MoreVert, modifier = Modifier.size(20.dp), contentDescription = "Options du texte OCR")
                    }
                    DropdownMenu(expanded = ocrMenuOpen, onDismissRequest = { ocrMenuOpen = false }) {
                        ocrToggleItem("SN ↔ code-barres", snPair, Icons.Outlined.QrCodeScanner) {
                            snPair = !snPair; Settings.setSnBarcodePair(context, snPair); refreshAfterSelectionChange()
                        }
                        ocrToggleItem("Doutes surlignés", hlDoubts, Icons.Outlined.HighlightAlt) {
                            hlDoubts = !hlDoubts; Settings.setHighlightDoubts(context, hlDoubts)
                        }
                        ocrToggleItem("Zone QR visible", showQrZone, Icons.Outlined.QrCode2) {
                            showQrZone = !showQrZone; Settings.setShowBarcodeZone(context, showQrZone); refreshAfterSelectionChange()
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Tout sélectionner") },
                            leadingIcon = { Icon(Icons.Outlined.SelectAll, modifier = Modifier.size(20.dp), contentDescription = null) },
                            onClick = { ocrMenuOpen = false; selectedIds = shownZones().map { it.id }.toSet(); refreshAfterSelectionChange() }
                        )
                        DropdownMenuItem(
                            text = { Text("Aucune zone") },
                            leadingIcon = { Icon(Icons.Outlined.Deselect, modifier = Modifier.size(20.dp), contentDescription = null) },
                            onClick = { ocrMenuOpen = false; selectedIds = emptySet(); refreshAfterSelectionChange() }
                        )
                    }
                }
            }
            if (ocrExpanded) {
                Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp).padding(bottom = 8.dp)) {
                    // Actions de sélection des zones visibles directement dans la carte (elles
                    // restent aussi dans le menu ⋮) : Ric ne les trouvait pas dans le menu.
                    if (zones.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { selectedIds = shownZones().map { it.id }.toSet(); refreshAfterSelectionChange() },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.heightIn(min = 40.dp),
                            ) {
                                Icon(Icons.Outlined.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Tout sélectionner", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { selectedIds = emptySet(); refreshAfterSelectionChange() },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.heightIn(min = 40.dp),
                            ) {
                                Icon(Icons.Outlined.Deselect, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Aucune zone", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                        }
                    }
                    if (!loading && zones.isEmpty() && editedText.isBlank()) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Outlined.DocumentScanner, contentDescription = null,
                                modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            Text("Aucun texte validé", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { runOcr(resetSelection = true) }) { Text("Lancer l'OCR") }
                        }
                    } else {
                        OutlinedTextField(
                            value = editedText,
                            onValueChange = { editedText = it; userTouched = true },
                            modifier = Modifier.fillMaxWidth().height(170.dp),
                            label = { Text("Texte (éditable)") }
                        )
                        if (hlDoubts && editedText.isNotBlank()) {
                            val doubt = "0O1lI5S8B2Z6"
                            val ann = buildAnnotatedString {
                                for (c in editedText) {
                                    if (c in doubt) withStyle(SpanStyle(color = Couleur.accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)) { append(c) } else append(c)
                                }
                            }
                            Text(ann, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), style = MaterialTheme.typography.bodySmall)
                            Text("Ambre = caractère à vérifier", style = MaterialTheme.typography.labelSmall, color = Couleur.texteSecondaire)
                        }
                    }
                    if (ambiguousTokens.isNotEmpty()) {
                        Text(
                            "À vérifier (0/O) : " + ambiguousTokens.joinToString(", "),
                            color = Couleur.accent,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        )
                    }
                }
            }
        }

        // ---- Carte Notes ---------------------------------------------------------------
        // Champs nommés ou libres, stockés avec l'OCR de la capture : les mêmes lignes sont
        // éditables dans la fiche NDF et sont incluses dans TOUT partage/export
        // (texte, PDF, récap OneDrive, HTML à venir).
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            shape = Rayons.Medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NoteBadge(sizeDp = 16)
                Spacer(Modifier.width(6.dp))
                Text("Notes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (noteChamps.isNotEmpty()) {
                    Text(
                        "${noteChamps.size} ligne${if (noteChamps.size > 1) "s" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                if (estNdf) "Partagée avec la fiche NDF" else "Stockée avec la capture",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                noteChamps.forEachIndexed { index, champ ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = champ.nom.orEmpty(),
                            onValueChange = { v ->
                                noteChamps = noteChamps.toMutableList().also { it[index] = champ.copy(nom = v.takeIf { n -> n.isNotBlank() }) }
                                noteDirty = true
                            },
                            label = { Text("Nom (optionnel)") }, singleLine = true, modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = champ.valeur,
                            onValueChange = { v ->
                                noteChamps = noteChamps.toMutableList().also { it[index] = champ.copy(valeur = v) }
                                noteDirty = true
                            },
                            label = { Text("Valeur") }, singleLine = true, modifier = Modifier.weight(1.3f)
                        )
                        IconButton(
                            modifier = Modifier.size(40.dp),
                            onClick = { noteChamps = noteChamps.filterIndexed { i, _ -> i != index }; noteDirty = true }
                        ) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Retirer la ligne de note")
                        }
                    }
                }
                TextButton(onClick = { noteChamps = noteChamps + TicketChamp(nom = null, valeur = ""); noteDirty = true }) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Ajouter", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // ---- Carte Fiche capture (toujours dépliée) --------------------------------------
        FicheCaptureSection(file = file, sn = captureSn)

        // Case « Justificatif NDF » : pour les captures que la détection auto n'a pas classées
        // (ou refusées à tort). Cochée = fiche NDF existante (auto ou manuelle). Cocher crée la
        // fiche préremplie depuis le texte OCR affiché (aucun OCR relancé) ; décocher la supprime
        // et mémorise le refus.
        Row(
            Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = estNdf,
                onCheckedChange = { coche ->
                    val appCtx = context.applicationContext
                    if (coche) {
                        if (editedText.isNotBlank()) OcrSelectionStore.saveText(context, file.name, editedText)
                        val texte = editedText
                        scope.launch {
                            withContext(Dispatchers.IO) { NdfAuto.declarer(appCtx, file.name, texte) }
                            badgeNdf = NdfAuto.badge(appCtx, file.name, texte)
                        }
                    } else {
                        scope.launch {
                            withContext(Dispatchers.IO) { NdfAuto.refuser(appCtx, file.name) }
                            badgeNdf = BadgeNdf.AUCUN
                        }
                    }
                }
            )
            Column(Modifier.weight(1f)) {
                Text("Justificatif NDF", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Coche si la capture est un ticket à inclure dans les notes de frais (fiche créée si absente)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        }
    }
    if (shareDetailDialog) {
        ShareFormatDialog(listOf(file)) { shareDetailDialog = false }
    }
    if (reanalyzeConfirm) {
        AlertDialog(
            onDismissRequest = { reanalyzeConfirm = false },
            title = { Text("Re-analyser ?") },
            text = { Text("Un texte OCR a été mémorisé pour cette capture. La re-analyse va l'écraser définitivement.") },
            confirmButton = {
                TextButton(onClick = {
                    reanalyzeConfirm = false
                    OcrSelectionStore.saveText(context, file.name, null)
                    runOcr(resetSelection = true)
                }) { Text("Re-analyser") }
            },
            dismissButton = { TextButton(onClick = { reanalyzeConfirm = false }) { Text("Annuler") } }
        )
    }
    if (deleteConfirm) {
        AlertDialog(
            onDismissRequest = { deleteConfirm = false },
            title = { Text("Supprimer cette capture ?") },
            text = { Text(file.name, maxLines = 1) },
            confirmButton = {
                TextButton(onClick = {
                    deleteConfirm = false
                    GroupsStore.removePageEverywhere(context, file.name)
                    OcrSelectionStore.remove(context, file.name)
                    CapturesStore.deleteScan(context, file)
                    onBack()
                }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteConfirm = false }) { Text("Annuler") } }
        )
    }
    if (renameDialog) {
        // Suggestions = textes OCR validés de TOUTES les captures du groupe du fichier, sinon du fichier seul
        val groupForFile = GroupsStore.groupsOf(context, file.name).firstOrNull()
        RenameCaptureDialog(
            file = file,
            suggestions = Suggestions.default(context, anchor = file, files = listOf(file), groupIds = listOfNotNull(groupForFile?.id)),
            refreshSuggestions = { Suggestions.default(context, anchor = file, files = listOf(file), groupIds = listOfNotNull(groupForFile?.id)) },
            onDismiss = { renameDialog = false },
            onRenamed = { newFile -> renameDialog = false; onRenamed(newFile) }
        )
    }
}

@Composable
private fun GroupCoverDialog(
    group: CaptureGroup,
    pages: List<File>,
    onPick: (page: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scansDir = remember { CapturesStore.scansDir(context) }
    val current = GroupsStore.effectiveCover(group, scansDir)
    val sortedPages = remember(pages) { pages.sortedBy { CapturesStore.photoTime(it) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Image de couverture") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                TextButton(onClick = { onPick(null) }) { Text("La plus ancienne (par défaut)") }
                Text("Pages du groupe", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                @Composable fun grid(files: List<File>) {
                    files.chunked(3).forEach { row ->
                        Row {
                            row.forEach { f ->
                                val bmp = remember(f.absolutePath) {
                                    loadRotatedBitmap(context, f, 256, OcrSelectionStore.loadRotation(context, f.name))?.asImageBitmap()
                                }
                                Box(Modifier
                                    .padding(4.dp)
                                    .size(96.dp)
                                    .clip(Rayons.Card)
                                    .border(if (f.name == current) 3.dp else 1.dp,
                                        if (f.name == current) MaterialTheme.colorScheme.primary else Color(0x33FFFFFF),
                                        Rayons.Card)
                                    .clickable { onPick(f.name) }) {
                                    if (bmp != null) Image(bmp, contentDescription = f.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                }
                            }
                        }
                    }
                }
                grid(sortedPages)
                GroupsStore.subtree(context, group.id).forEach { (path, sg) ->
                    val subFiles = sg.pages.map { File(scansDir, it) }.filter { it.exists() }
                        .sortedBy { runCatching { CapturesStore.photoTime(it) }.getOrDefault(Long.MAX_VALUE) }
                    if (subFiles.isNotEmpty()) {
                        Text("Sous-groupe : $path", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                        grid(subFiles)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } }
    )
}

/** Sélecteur de groupe pour l'import d'une capture : navigation par fil d'Ariane,
 *  recherche plate, groupe actif proposé par défaut. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportTargetDialog(
    groups: List<CaptureGroup>,
    activeId: String?,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
    onNewGroup: () -> Unit,
) {
    fun pathTo(id: String?): List<CaptureGroup> {
        val byId = groups.associateBy { it.id }
        val path = mutableListOf<CaptureGroup>()
        var cur = id?.let { byId[it] }
        var guard = 0
        while (cur != null && guard++ < 100) { path.add(0, cur); cur = cur.parentId?.let { byId[it] } }
        return path
    }
    var path by remember { mutableStateOf(pathTo(activeId)) }
    var query by remember { mutableStateOf("") }
    val currentId = path.lastOrNull()?.id
    val children = remember(groups, currentId) { groups.filter { it.parentId == currentId }.sortedBy { it.name.lowercase() } }
    val results = if (query.isBlank()) null else
        groups.filter { it.name.contains(query.trim(), ignoreCase = true) }.sortedBy { it.name.lowercase() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter à un groupe ?") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                // Fil d'Ariane : Racine › … segments cliquables
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { path = emptyList() }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                        Text("Racine", maxLines = 1)
                    }
                    path.forEachIndexed { i, g ->
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp))
                        TextButton(onClick = { path = path.take(i + 1) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                            Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Rechercher un groupe…") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Rechercher un groupe" },
                )
                val list = results ?: children
                LazyColumn(Modifier.fillMaxWidth().height(280.dp)) {
                    items(list, key = { it.id }) { g ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (results != null) onPick(g.id) else path = path + g
                            }.padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Text(g.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (results == null) {
                                Icon(Icons.Outlined.ChevronRight, contentDescription = "Ouvrir")
                            } else {
                                TextButton(onClick = { onPick(g.id) }) { Text("Choisir") }
                            }
                        }
                        HorizontalDivider()
                    }
                    if (list.isEmpty()) {
                        item {
                            Text(
                                if (results != null) "Aucun groupe ne correspond" else "Aucun sous-groupe ici",
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                TextButton(onClick = onNewGroup) { Text("Nouveau groupe…") }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { onPick(null) }, enabled = true) { Text("Aucun groupe") }
                TextButton(onClick = { onPick(currentId) }, enabled = currentId != null) {
                    Text(if (currentId == null) "Choisir ici" else "Ajouter ici")
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fermer") } }
    )
}


@Composable
private fun EmptyCapturesState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.PhotoCamera, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(8.dp))
            Text("Aucune capture pour l'instant", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Prends une photo depuis la caméra", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun ConfirmDeleteSelectionDialog(checkedCount: Int, groupCount: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(buildString { append("Supprimer "); append(checkedCount); append(" capture(s)"); if (groupCount > 0) append(" et $groupCount groupe(s) (pages incluses)"); append(" ?") }) },
        text = { Text("Cette action est définitive.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Supprimer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

@Composable
private fun PendingMoveDialog(title: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text("Confirmer cette action ?") },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Confirmer") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        }
    )
}

/**
 * Fiche de la capture : TOUJOURS dépliée. Champs du modèle « Fiche capture », remplis depuis la
 * base en retrouvant l'enregistrement par le champ lié choisi (« Rechercher par » : SN par
 * défaut, ou Customer, GTIN, Model(MES)… du modèle). Les champs libres se saisissent ici.
 * Le bloc « Rechercher par » + suggestions est partagé avec la fiche groupe ([FicheLookupBlock]).
 */
@Composable
private fun FicheCaptureSection(file: File, sn: String?) {
    val ctx = LocalContext.current
    var rev by remember { mutableStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    var showModel by remember { mutableStateOf(false) }
    val model = remember(rev) { FicheModelStore.byId(ctx, FicheModelStore.DEFAULT_CAPTURE_ID) }
    if (model == null) return
    val group = remember(file.name, rev) { GroupsStore.groupsOf(ctx, file.name).firstOrNull() }
    val freeFields = model.fields.filter { it.kind == FicheModelStore.KIND_FREE }
    if (showModel) {
        FicheModelSheet(
            modelId = FicheModelStore.DEFAULT_CAPTURE_ID,
            onDismiss = { showModel = false },
            onChanged = { rev++ },
        )
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = Rayons.Medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Fiche capture", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Box {
                IconButton(modifier = Modifier.size(40.dp), onClick = { menuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, modifier = Modifier.size(20.dp), contentDescription = "Options de la fiche capture")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Modèle…") },
                        leadingIcon = { Icon(Icons.Outlined.Description, modifier = Modifier.size(20.dp), contentDescription = null) },
                        onClick = { menuOpen = false; showModel = true }
                    )
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp)) {
            // Bloc « Rechercher par » + valeur + suggestions, partagé avec la fiche groupe.
            val lk = FicheLookupBlock(
                model = model,
                persistKey = FicheLookupKeys.capture(group?.id, file.name),
                resetKey = file.name,
                suggestKey = group?.id,
                ocrKey = file.name,
                ocrText = { ocrTextOf(ctx, file) },
                sn = sn,
                rev = rev,
                freeKey = group?.id,
                groupValues = {
                    val gv = ArrayList<String>()
                    val gid = group?.id
                    if (gid != null) {
                        SnLinkStore.snOf(ctx, gid)?.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                        runCatching {
                            SnDetect.votes(ctx, group?.pages.orEmpty().map { p -> OcrSelectionStore.textOf(ctx, p) })?.sn
                        }.getOrNull()?.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                        group?.name?.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                    }
                    val pages = (listOf(file.name) + group?.pages.orEmpty()).distinct().toSet()
                    runCatching { TicketsStore.load(ctx) }.getOrDefault(emptyMap())
                        .filterKeys { it in pages }
                        .values.forEach { f ->
                            f.date?.toString()?.let { gv.add(it) }
                            f.lieu?.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                            f.ville?.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                            f.refExterne?.takeIf { it.isNotBlank() }?.let { gv.add(it) }
                            f.champs.forEach { c -> c.valeur.takeIf { it.isNotBlank() }?.let { gv.add(it) } }
                        }
                    gv
                },
            )
            FicheShownRows(lk.shown)
            // Champs libres : valeur propre au groupe, écrite à la frappe.
            freeFields.forEach { fld ->
                val gid = group?.id
                var draft by remember(gid, fld.source) { mutableStateOf(lk.free[fld.source].orEmpty()) }
                OutlinedTextField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        if (gid != null) FicheFreeValues.set(ctx, gid, fld.source, it)
                    },
                    label = { Text(fld.label) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
