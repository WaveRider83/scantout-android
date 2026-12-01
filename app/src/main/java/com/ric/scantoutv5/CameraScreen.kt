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
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.*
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
                AlertDialog(
                    onDismissRequest = { groupMenuOpen = false },
                    title = { Text("Choisir un groupe") },
                    text = {
                        LazyColumn(Modifier.heightIn(max = 460.dp)) {
                            item {
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        activeGroupId = null
                                        GroupsStore.setActiveGroupId(context, null)
                                        groupMenuOpen = false
                                    }.padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.width(12.dp))
                                    Text("Aucun groupe", modifier = Modifier.weight(1f))
                                    if (activeGroupId == null) Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                            items(groupTree, key = { it.first.id }) { (g, depth) ->
                                val subs = subCounts[g.id] ?: 0
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable {
                                            activeGroupId = g.id
                                            GroupsStore.setActiveGroupId(context, g.id)
                                            groupMenuOpen = false
                                        }
                                        .padding(start = (depth * 20).dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (depth > 0) Text("↳", modifier = Modifier.padding(end = 6.dp), color = MaterialTheme.colorScheme.primary)
                                    Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(g.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        Text(
                                            buildString {
                                                append("${g.pages.size} page(s)")
                                                if (subs > 0) append(if (subs == 1) " · 1 sous-dossier" else " · $subs sous-dossiers")
                                                if (g.notes.isNotBlank()) append("  ✎")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (g.id == activeGroupId) Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 4.dp))
                                    IconButton(onClick = { groupMenuOpen = false; editGroupId = g.id }, modifier = Modifier.size(40.dp)) {
                                        Icon(Icons.Default.Edit, contentDescription = "Fiche du groupe", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            item { HorizontalDivider() }
                            item {
                                Row(
                                    Modifier.fillMaxWidth().clickable { groupMenuOpen = false; newGroupName = ""; newGroupDialog = true }.padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.CreateNewFolder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(12.dp))
                                    Text("Nouveau groupe…")
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { groupMenuOpen = false }) { Text("Fermer") } }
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
                    contentDescription = "Dernière capture",
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp, bottom = 96.dp)
                        .size(64.dp)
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
    }

    if (showAbout) {
        AboutDialog(onDismiss = { showAbout = false })
    }

    if (newGroupDialog) {
        AlertDialog(
            onDismissRequest = { newGroupDialog = false },
            title = { Text("Nouveau groupe") },
            text = {
                OutlinedTextField(
                    value = newGroupName,
                    onValueChange = { newGroupName = it },
                    singleLine = true,
                    label = { Text("Nom du groupe") },
                    placeholder = { Text("ex. Devis Dupont") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val g = GroupsStore.create(context, newGroupName.ifBlank { "Groupe " + java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.FRANCE).format(java.util.Date()) })
                    GroupsStore.setActiveGroupId(context, g.id)
                    activeGroupId = g.id
                    groups = GroupsStore.list(context)
                    newGroupDialog = false
                }) { Text("Créer et utiliser") }
            },
            dismissButton = { TextButton(onClick = { newGroupDialog = false }) { Text("Annuler") } }
        )
    }

    if (editGroupId != null) {
        GroupEditScreen(groupId = editGroupId!!, onClose = {
            editGroupId = null
            groups = GroupsStore.list(context)
        })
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
