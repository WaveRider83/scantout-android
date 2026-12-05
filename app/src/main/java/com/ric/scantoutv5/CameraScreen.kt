package com.ric.scantoutv5

import android.Manifest
import android.content.pm.PackageManager
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PhotoSizeSelectSmall
import androidx.compose.material3.*
import kotlin.math.roundToInt
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers

@Composable
fun CameraScreen(onOpenCaptures: () -> Unit, onOpenBase: () -> Unit = {}, onOpenTemplates: () -> Unit = {}) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> hasCameraPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) launcher.launch(Manifest.permission.CAMERA)
    }

    if (!hasCameraPermission) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Permission caméra requise")
                Spacer(Modifier.height(8.dp))
                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Autoriser") }
            }
        }
        return
    }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_16_9)
            .build()
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var zoomRatio by remember { mutableStateOf(1f) }

    var flashMode by remember { mutableStateOf(ImageCapture.FLASH_MODE_OFF) }
    var menuOpen by remember { mutableStateOf(false) }
    var activeGroupId by remember { mutableStateOf(GroupsStore.activeGroupId(context)) }
    var groupMenuOpen by remember { mutableStateOf(false) }
    var editGroupId by remember { mutableStateOf<String?>(null) }
    var newGroupDialog by remember { mutableStateOf(false) }
    var newGroupName by remember { mutableStateOf("") }
    var newGroupAtRoot by remember { mutableStateOf(false) }
    var newGroupParent by remember { mutableStateOf<String?>(null) }
    var deleteGroupId by remember { mutableStateOf<String?>(null) }
    var groups by remember { mutableStateOf(GroupsStore.list(context)) }
    val activeGroup = groups.firstOrNull { it.id == activeGroupId }
    // Arborescence pour le sélecteur : ordre DFS + profondeur (inclut les groupes vides)
    val groupTree = remember(groups) {
        val byParent = groups.groupBy { it.parentId }
        val out = ArrayList<Pair<CaptureGroup, Int>>(groups.size)
        val seen = mutableSetOf<String>()
        fun walk(parentId: String?, depth: Int) {
            byParent[parentId].orEmpty().forEach { g ->
                if (!seen.add(g.id)) return@forEach // cycle éventuel : éviter la boucle infinie
                out.add(g to depth)
                walk(g.id, depth + 1)
            }
        }
        walk(null, 0)
        groups.filter { it.id !in seen }.forEach { out.add(it to 0) } // orphelins éventuels
        out
    }
    val subCounts = remember(groups) { groups.groupBy { it.parentId }.mapValues { it.value.size } }
    var barcodesOn by remember { mutableStateOf(Settings.barcodesEnabled(context)) }
    var autoAnalyze by remember { mutableStateOf(Settings.autoAnalyze(context)) }
    var autoCompress by remember { mutableStateOf(Settings.autoCompress(context)) }
    var compressProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val backfillRunning = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    var optQuality by remember { mutableStateOf(Settings.optQuality(context)) }
    var pendingOptQuality by remember { mutableStateOf<Int?>(null) }
    val optStats = remember(autoCompress, compressProgress == null, optQuality) { CapturesStore.optStats(context) }
    val launchBackfill: () -> Unit = {
      if (backfillRunning.compareAndSet(false, true)) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread {
            try {
                val n = CapturesStore.backfillCompressed(context) { done, total ->
                    main.post { compressProgress = done to total }
                }
                main.post { Toast.makeText(context, "Compression : $n scan(s) optimisé(s)", Toast.LENGTH_LONG).show() }
            } catch (e: Exception) {
                main.post { Toast.makeText(context, "Échec compression : ${e.message}", Toast.LENGTH_LONG).show() }
            } finally {
                main.post { compressProgress = null; backfillRunning.set(false) }
            }
        }.start()
      }
    }
    val autoScope = rememberCoroutineScope()
    var hapticsOn by remember { mutableStateOf(Settings.hapticsEnabled(context)) }
    var showAbout by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var lastCaptured by remember { mutableStateOf<File?>(null) }
    var capturing by remember { mutableStateOf(false) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val previewHolder = remember { object { var view: PreviewView? = null } }

    // B: la photo enregistrée = exactement le cadre visible en visée (recadrage centré à l'aspect de l'écran)
    fun cropToPreviewView(file: File, viewW: Int, viewH: Int) {
        if (viewW <= 0 || viewH <= 0) return
        val bmp = CapturesStore.decodeBitmap(file, 10000) ?: return
        val scale = maxOf(viewW.toFloat() / bmp.width, viewH.toFloat() / bmp.height)
        val visW = (viewW / scale).toInt().coerceAtMost(bmp.width)
        val visH = (viewH / scale).toInt().coerceAtMost(bmp.height)
        if (visW >= bmp.width && visH >= bmp.height) { bmp.recycle(); return }
        val x = (bmp.width - visW) / 2
        val y = (bmp.height - visH) / 2
        val cropped = android.graphics.Bitmap.createBitmap(bmp, x, y, visW, visH)
        java.io.FileOutputStream(file).use { cropped.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
        cropped.recycle(); bmp.recycle()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoomChange, _ ->
                    val cam = camera ?: return@detectTransformGestures
                    val maxZoom = cam.cameraInfo.zoomState.value?.maxZoomRatio ?: 5f
                    val newZoom = (zoomRatio * zoomChange).coerceIn(1f, maxZoom)
                    zoomRatio = newZoom
                    cam.cameraControl.setZoomRatio(newZoom)
                }
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
                previewHolder.view = previewView
                val future = ProcessCameraProvider.getInstance(ctx)
                future.addListener({
                    val provider = future.get()
                    val preview = Preview.Builder()
                        .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_16_9)
                        .build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    try {
                        provider.unbindAll()
                        camera = provider.bindToLifecycle(
                            ctx as androidx.lifecycle.LifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageCapture
                        )
                    } catch (e: Exception) {
                        Toast.makeText(ctx, "Caméra indisponible: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            }
        )

        // Sélecteur de groupe (haut gauche)
        Box(modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
            TextButton(
                onClick = { groups = GroupsStore.list(context); groupMenuOpen = true },
                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF00E5FF)),
                modifier = Modifier.background(Color(0x8805070F), androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
            ) {
                Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(activeGroup?.name ?: "Sans groupe", maxLines = 1)
            }
            if (groupMenuOpen) {
                GroupExplorerDialog(
                    groups = groups,
                    activeGroupId = activeGroupId,
                    onSelectActive = { id ->
                        activeGroupId = id
                        GroupsStore.setActiveGroupId(context, id)
                    },
                    onEdit = { id -> groupMenuOpen = false; editGroupId = id },
                    onDeleteRequest = { id -> groupMenuOpen = false; deleteGroupId = id },
                    onNewSubgroup = { parentId ->
                        groupMenuOpen = false
                        newGroupParent = parentId
                        newGroupAtRoot = false
                        newGroupName = ""
                        newGroupDialog = true
                    },
                    onDismiss = { groupMenuOpen = false }
                )
            }
        }

        // Flash (haut droite, sous la status bar)
        IconButton(
            onClick = {
                flashMode = when (flashMode) {
                    ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_ON
                    ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_AUTO
                    else -> ImageCapture.FLASH_MODE_OFF
                }
                imageCapture.flashMode = flashMode
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
        ) {
            Icon(
                when (flashMode) {
                    ImageCapture.FLASH_MODE_ON -> Icons.Default.FlashOn
                    ImageCapture.FLASH_MODE_AUTO -> Icons.Default.FlashAuto
                    else -> Icons.Default.FlashOff
                },
                contentDescription = "Flash",
                tint = Color(0xFFFFEB3B)
            )
        }

        // Vignette dernière capture
        lastCaptured?.let { file ->
            val bmp = remember(file) {
                CapturesStore.decodeBitmap(file)?.let { b ->
                    val rot = OcrSelectionStore.loadRotation(context, file.name)
                    (if (rot % 360 == 0) b else rotateBitmapTop(b, rot.toFloat())).asImageBitmap()
                }
            }
            if (bmp != null) {
                androidx.compose.foundation.Image(
                    bitmap = bmp,
                    contentDescription = "Dernière capture — ouvrir l'historique",
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp, bottom = 96.dp)
                        .size(64.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .border(1.5.dp, Color(0xFF00E5FF), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .clickable { onOpenCaptures() }
                )
            }
        }

        // Barre de menu bas : Historique | Capture | options (engrenage)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0xCC05070F))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onOpenCaptures) {
                Icon(Icons.Default.History, contentDescription = "Historique", tint = Color(0xFF00E5FF))
            }
            Button(
                onClick = {
                    if (capturing) return@Button
                    capturing = true
                    (context as? android.app.Activity)?.windowManager?.defaultDisplay?.rotation?.let {
                        imageCapture.targetRotation = it
                    }
                    val out = CapturesStore.newCaptureFile(context)
                    imageCapture.takePicture(
                        ImageCapture.OutputFileOptions.Builder(out).build(),
                        executor,
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                val pv = previewHolder.view
                                if (pv != null) cropToPreviewView(out, pv.width, pv.height)
                                if (Settings.autoCompress(context)) {
                                    Thread { CapturesStore.ensureCompressed(context, out) }.start()
                                }
                                if (Settings.autoAnalyze(context)) {
                                    autoScope.launch {
                                        kotlinx.coroutines.withContext(Dispatchers.Default) {
                                            runCatching {
                                                val bmp = loadRotatedBitmap(context, out, 1600) ?: return@runCatching
                                                val zones = OcrEngine.recognize(bmp, Settings.barcodesEnabled(context) || Settings.snBarcodePair(context))
                                                val text = zones.joinToString("\n") { it.text }.trim()
                                                if (text.isNotBlank()) {
                                                    OcrSelectionStore.save(context, out.name, zones.map { it.text })
                                                    OcrSelectionStore.saveText(context, out.name, text)
                                                }
                                            }
                                        }
                                    }
                                }
                                activeGroupId?.let { gid ->
                                    GroupsStore.addPage(context, gid, out.name)
                                    ContextCompat.getMainExecutor(context).execute {
                                        groups = GroupsStore.list(context)
                                        val gname = groups.firstOrNull { it.id == gid }?.name ?: "groupe"
                                        Toast.makeText(context, "Ajoutée à « $gname »", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                capturing = false
                                lastCaptured = out
                            }
                            override fun onError(exc: ImageCaptureException) {
                                capturing = false
                                ContextCompat.getMainExecutor(context).execute {
                                    Toast.makeText(context, "Échec capture: ${exc.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    )
                },
                enabled = !capturing,
                modifier = Modifier.size(64.dp)
            ) { Text(if (capturing) "…" else "●", style = MaterialTheme.typography.headlineSmall) }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "Options", tint = Color(0xFF00E5FF))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.QrCodeScanner, contentDescription = null) },
                        text = { Text(if (barcodesOn) "QR / codes-barres : ON" else "QR / codes-barres : OFF (forcé par SN↔code-barres)") },
                        onClick = {
                            barcodesOn = !barcodesOn
                            Settings.setBarcodesEnabled(context, barcodesOn)
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.AutoFixHigh, contentDescription = null) },
                        text = { Text(if (autoAnalyze) "Analyse auto à la capture : ON" else "Analyse auto à la capture : OFF") },
                        onClick = {
                            autoAnalyze = !autoAnalyze
                            Settings.setAutoAnalyze(context, autoAnalyze)
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.PhotoSizeSelectSmall, contentDescription = null) },
                        text = {
                            Column {
                                Text(if (autoCompress) "Compression q$optQuality : ON" else "Compression : OFF")
                                Text(
                                    "${optStats.optCount}/${optStats.total} dérivés · ${optStats.origBytes / 1_000_000} Mo → ${optStats.optBytes / 1_000_000} Mo (-${optStats.gainPct} %)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = {
                            autoCompress = !autoCompress
                            Settings.setAutoCompress(context, autoCompress)
                            if (autoCompress) launchBackfill()
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.PhotoSizeSelectSmall, contentDescription = null) },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "q$optQuality",
                                    modifier = Modifier.widthIn(min = 34.dp),
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Slider(
                                    value = optQuality.toFloat().coerceIn(60f, 85f),
                                    onValueChange = { optQuality = (it / 5f).roundToInt() * 5 },
                                    onValueChangeFinished = {
                                        if (optQuality != Settings.optQuality(context)) pendingOptQuality = optQuality
                                    },
                                    valueRange = 60f..85f,
                                    steps = 4,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        },
                        onClick = {}
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Vibration, contentDescription = null) },
                        text = { Text(if (hapticsOn) "Vibrations : ON" else "Vibrations : OFF") },
                        onClick = {
                            hapticsOn = !hapticsOn
                            Settings.setHapticsEnabled(context, hapticsOn)
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Brightness6, contentDescription = null) },
                        text = { Text(if (Settings.darkTheme(context)) "Thème : sombre" else "Thème : clair") },
                        onClick = {
                            Settings.setDarkTheme(context, !Settings.darkTheme(context))
                            menuOpen = false
                            (context as? android.app.Activity)?.recreate()
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.List, contentDescription = null) },
                        text = { Text("Base locale…") },
                        onClick = { menuOpen = false; onOpenBase() }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        text = { Text("Modèles de documents…") },
                        onClick = { menuOpen = false; onOpenTemplates() }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                        text = { Text("À propos") },
                        onClick = { menuOpen = false; showAbout = true }
                    )
                    DropdownMenuItem(
                        text = { Text("Effacer l'historique…") },
                        onClick = { menuOpen = false; confirmClear = true }
                    )
                }
            }
        }
        // Bulle de progression de la compression en masse (barre + %)
        compressProgress?.let { (done, total) ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
                    .background(Color(0xCC05070F), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (total > 0) "Compression… $done/$total (${done * 100 / total}%)" else "Compression…",
                        color = Color(0xFF00E5FF),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { if (total > 0) done.toFloat() / total else 0f },
                        modifier = Modifier.width(220.dp),
                        color = Color(0xFF00E5FF),
                        trackColor = Color(0x33FFFFFF)
                    )
                }
            }
        }
    }

    if (pendingOptQuality != null) {
        val target = pendingOptQuality!!
        AlertDialog(
            onDismissRequest = { optQuality = Settings.optQuality(context); pendingOptQuality = null },
            title = { Text("Recalculer les dérivés ?") },
            text = { Text("Passer les dérivés en q$target ? Tous les fichiers de scans_opt seront effacés puis régénérés (originaux conservés). Les annotations OCR ne sont pas perdues.") },
            confirmButton = {
                TextButton(onClick = {
                    Settings.setOptQuality(context, target)
                    pendingOptQuality = null
                    if (autoCompress) launchBackfill()
                }) { Text("Recalculer") }
            },
            dismissButton = {
                TextButton(onClick = { optQuality = Settings.optQuality(context); pendingOptQuality = null }) { Text("Annuler") }
            }
        )
    }

    if (showAbout) {
        AboutDialog(onDismiss = { showAbout = false })
    }

    if (newGroupDialog) {
        val parentGroup = groups.firstOrNull { it.id == newGroupParent }
        AlertDialog(
            onDismissRequest = { newGroupDialog = false },
            title = { Text(if (parentGroup != null && !newGroupAtRoot) "Sous-groupe de « ${parentGroup.name} »" else "Nouveau groupe") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newGroupName,
                        onValueChange = { newGroupName = it },
                        singleLine = true,
                        label = { Text("Nom du groupe") },
                        placeholder = { Text("ex. Devis Dupont") },
                    trailingIcon = { CopyIconButton(newGroupName) })
                    if (parentGroup != null) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth().clickable { newGroupAtRoot = !newGroupAtRoot }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = newGroupAtRoot, onCheckedChange = { newGroupAtRoot = it })
                            Spacer(Modifier.width(8.dp))
                            Text("Créer à la racine (pas dans « ${parentGroup.name} »)")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val parent = if (newGroupAtRoot) null else newGroupParent
                    val g = GroupsStore.create(context, newGroupName.ifBlank { "Groupe " + java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.FRANCE).format(java.util.Date()) }, parentId = parent)
                    GroupsStore.setActiveGroupId(context, g.id)
                    activeGroupId = g.id
                    groups = GroupsStore.list(context)
                    newGroupDialog = false
                    newGroupAtRoot = false
                    newGroupParent = null
                }) { Text("Créer et utiliser") }
            },
            dismissButton = { TextButton(onClick = { newGroupDialog = false; newGroupParent = null }) { Text("Annuler") } }
        )
    }

    if (deleteGroupId != null) {
        val dg = groups.firstOrNull { it.id == deleteGroupId }
        AlertDialog(
            onDismissRequest = { deleteGroupId = null },
            title = { Text("Supprimer « ${dg?.name ?: ""} » ?") },
            text = { Text("Le groupe ET ses ${dg?.pages?.size ?: 0} photo(s) seront supprimés définitivement.") },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        GroupsStore.delete(context, deleteGroupId!!, false)
                        if (activeGroupId == deleteGroupId) { activeGroupId = null; GroupsStore.setActiveGroupId(context, null) }
                        groups = GroupsStore.list(context)
                        deleteGroupId = null
                    }) { Text("Dégrouper") }
                    TextButton(onClick = {
                        GroupsStore.delete(context, deleteGroupId!!, deletePages = true)
                        if (activeGroupId == deleteGroupId) { activeGroupId = null; GroupsStore.setActiveGroupId(context, null) }
                        groups = GroupsStore.list(context)
                        deleteGroupId = null
                    }) { Text("Tout supprimer", color = MaterialTheme.colorScheme.error) }
                }
            },
            dismissButton = { TextButton(onClick = { deleteGroupId = null }) { Text("Annuler") } }
        )
    }

    if (editGroupId != null) {
        GroupEditScreen(groupId = editGroupId!!, onClose = {
            editGroupId = null
            groups = GroupsStore.list(context)
        }, onOpenTemplates = onOpenTemplates, onOpenBase = onOpenBase)
        return
    }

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
                    lastCaptured = null
                    confirmClear = false
                    Toast.makeText(context, "Historique effacé", Toast.LENGTH_SHORT).show()
                }) { Text("Effacer") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Annuler") } }
        )
    }
}
