package com.ric.scantoutv5

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.camera2.interop.Camera2Interop
import android.hardware.camera2.CaptureRequest
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.camera.core.FocusMeteringAction
import androidx.compose.ui.geometry.Offset
import java.util.concurrent.TimeUnit
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.RepeatMode
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalFlorist
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.MotionPhotosOn
import androidx.compose.material.icons.filled.BurstMode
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers

private const val HOLD_MS = 650L

@Composable
fun CameraScreen(onOpenCaptures: (String?) -> Unit = {}, onOpenBase: () -> Unit = {}, onOpenTemplates: () -> Unit = {}) {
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

    var focusMode by remember { mutableStateOf(Settings.focusMode(context)) }
    val imageCapture = remember(focusMode) {
        val builder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_16_9)
        if (focusMode == "macro") {
            Camera2Interop.Extender(builder)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, 2.5f) // ~40 cm
        }
        builder.build().apply {
            flashMode = when (Settings.flashStep(context)) {
                1 -> ImageCapture.FLASH_MODE_ON
                2 -> ImageCapture.FLASH_MODE_AUTO
                else -> ImageCapture.FLASH_MODE_OFF
            }
        }
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var zoomRatio by remember { mutableStateOf(1f) }

    var flashStep by remember { mutableStateOf(Settings.flashStep(context)) } // 0=off 1=on 2=auto 3=torche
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
        BackgroundWork.submit("backfill") {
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
        }
      }
    }
    val autoScope = rememberCoroutineScope()
    var hapticsOn by remember { mutableStateOf(Settings.hapticsEnabled(context)) }
    var showAbout by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var lastCaptured by remember { mutableStateOf<File?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var secondShutterPos by remember { mutableStateOf(Settings.secondShutterPos(context)) }
    var holdingShutter by remember { mutableStateOf(false) }
    var burstStep by remember { mutableStateOf<Int?>(null) }
    var stabilizing by remember { mutableStateOf(false) }
    var stabQuality by remember { mutableStateOf(0f) }
    var showValidated by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusTick by remember { mutableStateOf(0) }
    var tapFocusOn by remember { mutableStateOf(Settings.tapFocus(context)) }
    var stabAutoOn by remember { mutableStateOf(Settings.stabAuto(context)) }
    var burstOn by remember { mutableStateOf(Settings.burstEnabled(context)) }
    var burstCount by remember { mutableStateOf(Settings.burstCount(context)) }
    var stabTimeoutMs by remember { mutableStateOf(Settings.stabTimeoutMs(context)) }
    val holdProgress = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(holdingShutter) {
        if (holdingShutter) {
            holdProgress.snapTo(0f)
            holdProgress.animateTo(1f, androidx.compose.animation.core.tween(HOLD_MS.toInt(), easing = androidx.compose.animation.core.LinearEasing))
        } else {
            holdProgress.snapTo(0f)
        }
    }
    val haptics = LocalHapticFeedback.current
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

    // Post-traitement commun (capture simple et rafale) : recadrage, compression, analyse, groupe, historique.
    fun processCaptured(out: File) {
        val pv = previewHolder.view
        if (pv != null) cropToPreviewView(out, pv.width, pv.height)
        if (Settings.autoCompress(context)) {
            BackgroundWork.submit("compress") { CapturesStore.ensureCompressed(context, out) }
        }
        if (Settings.autoAnalyze(context)) {
            autoScope.launch {
                val t0 = System.currentTimeMillis()
                BackgroundWork.begin("ocr")
                try {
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
                } finally { BackgroundWork.end("ocr", System.currentTimeMillis() - t0) }
            }
        }
        val gid = GroupsStore.activeGroupId(context)
        if (gid != activeGroupId) activeGroupId = gid
        if (gid != null) {
            GroupsStore.addPage(context, gid, out.name)
            ContextCompat.getMainExecutor(context).execute {
                groups = GroupsStore.list(context)
                val gname = groups.firstOrNull { it.id == gid }?.name ?: "groupe"
                Toast.makeText(context, "Ajoutée à « $gname »", Toast.LENGTH_SHORT).show()
            }
        } else {
            ContextCompat.getMainExecutor(context).execute {
                Toast.makeText(context, "Capture hors groupe (aucun groupe actif)", Toast.LENGTH_SHORT).show()
            }
        }
        lastCaptured = out
        showValidated = true
    }

    // Prise de vue unique asynchrone (pour la rafale).
    var lastCaptureError: String? = null
    suspend fun takePhotoOnce(): File? = suspendCancellableCoroutine { cont ->
        (context as? android.app.Activity)?.windowManager?.defaultDisplay?.rotation?.let {
            imageCapture.targetRotation = it
        }
        val out = CapturesStore.newCaptureFile(context)
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(out).build(),
            executor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    if (cont.isActive) cont.resume(out)
                }
                override fun onError(exc: ImageCaptureException) {
                    out.delete()
                    lastCaptureError = "${exc.imageCaptureError}: ${exc.message}"
                    android.util.Log.w("ScantoutCam", "capture échouée", exc)
                    if (cont.isActive) cont.resume(null)
                }
            }
        )
    }

    // Rafale « meilleure image » : 4 frames sur ~0,8 s, netteté = variance du Laplacien, on garde la meilleure.
    fun burstCapture() {
        if (capturing) return
        capturing = true
        autoScope.launch {
            val shots = mutableListOf<File>()
            val total = Settings.burstCount(context)
            repeat(total) { i ->
                burstStep = i + 1
                takePhotoOnce()?.let { shots.add(it) }
                if (i < total - 1) kotlinx.coroutines.delay(220)
            }
            burstStep = null
            if (shots.isEmpty()) {
                capturing = false
                Toast.makeText(context, "Échec rafale", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val best = kotlinx.coroutines.withContext(Dispatchers.Default) {
                shots.maxByOrNull { f ->
                    CapturesStore.decodeBitmap(f, 512)?.let { BlurDetector.varianceCentered(it) } ?: -1.0
                } ?: shots.first()
            }
            shots.filter { it != best }.forEach { it.delete() }
            processCaptured(best)
            capturing = false
        }
    }

    // Stab assistée OCR : 3 clichés, top-2 par netteté, départage par richesse OCR (chars + bonus code-barres)
    fun captureBestOfStable() {
        if (capturing) return
        capturing = true
        autoScope.launch {
            val shots = mutableListOf<File>()
            repeat(3) { i ->
                takePhotoOnce()?.let { shots.add(it) }
                if (i < 2) kotlinx.coroutines.delay(250)
            }
            if (shots.isEmpty()) {
                capturing = false
                Toast.makeText(context, "Échec capture" + (lastCaptureError?.let { " ($it)" } ?: ""), Toast.LENGTH_LONG).show()
                return@launch
            }
            var scored = kotlinx.coroutines.withContext(Dispatchers.Default) {
                shots.map { f -> f to (CapturesStore.decodeBitmap(f, 512)?.let { b -> BlurDetector.varianceCentered(b) } ?: -1.0) }
            }
            var best = scored.maxByOrNull { it.second }!!.first
            val top2 = scored.sortedByDescending { it.second }.take(2).map { it.first }
            if (top2.size == 2) {
                suspend fun ocrScore(f: File): Int {
                    return try {
                        val bmp = loadRotatedBitmap(context, f, 1600) ?: return 0
                        val zones = kotlinx.coroutines.withContext(Dispatchers.Main) { OcrEngine.recognize(bmp, withBarcodes = true) }
                        zones.sumOf { it.text.length } + 200 * zones.count { it.isBarcode }
                    } catch (e: Exception) { 0 }
                }
                val s1 = ocrScore(top2[0])
                val s2 = ocrScore(top2[1])
                if (s2 > s1) best = top2[1]
            }
            shots.filter { it != best }.forEach { it.delete() }
            processCaptured(best)
            capturing = false
        }
    }

    fun focusAtPoint(pos: Offset) {
        val cam = camera ?: return
        val view = previewHolder.view ?: return
        val point = view.meteringPointFactory.createPoint(pos.x, pos.y)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF)
            .setAutoCancelDuration(4, TimeUnit.SECONDS)
            .build()
        cam.cameraControl.startFocusAndMetering(action)
        focusPoint = pos
        focusTick++
    }

    fun triggerMainCapture() {
        if (capturing) return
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
                    processCaptured(out)
                    capturing = false
                }
                override fun onError(exc: ImageCaptureException) {
                    capturing = false
                    ContextCompat.getMainExecutor(context).execute {
                        Toast.makeText(context, "Échec capture: ${exc.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }

    // Hybride : attente d'une fenêtre stable (gyro) -> tir unique ; sinon repli sur la rafale.
    fun stableCaptureOrBurst() {
        if (capturing) return
        // Flash actif (on/auto) : un seul cliché, pas de rafale ni de best-of-3
        if (flashStep == 1 || flashStep == 2) {
            capturing = true
            autoScope.launch {
                val f = takePhotoOnce()
                capturing = false
                if (f != null) processCaptured(f) else Toast.makeText(context, "Échec capture", Toast.LENGTH_SHORT).show()
            }
            return
        }
        val stab = Settings.stabAuto(context)
        val burst = Settings.burstEnabled(context)
        if (!stab && !burst) {
            capturing = true
            autoScope.launch {
                val shot = takePhotoOnce()
                capturing = false
                if (shot != null) processCaptured(shot) else Toast.makeText(context, "Échec capture", Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (!stab) { burstCapture(); return }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val gyro = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (sm == null || gyro == null) {
            if (burst) burstCapture()
            else {
                capturing = true
                autoScope.launch { val f = takePhotoOnce(); capturing = false; if (f != null) processCaptured(f) }
            }
            return
        }
        stabilizing = true
        stabQuality = 0f
        val stableAt = kotlinx.coroutines.CompletableDeferred<Unit>()
        var stableSince = 0L
        var lastTier = 0
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val mag = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                val now = System.currentTimeMillis()
                val target = ((0.9f - mag) / 0.9f).coerceIn(0f, 1f)
                if (kotlin.math.abs(target - stabQuality) > 0.05f) stabQuality = target
                val tier = (target * 4f).toInt().coerceIn(0, 4)
                if (tier > lastTier && tier >= 2) {
                    if (Settings.hapticsEnabled(context)) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    lastTier = tier
                } else if (tier < lastTier) lastTier = tier
                if (mag < 0.25f) {
                    if (stableSince == 0L) stableSince = now
                    if (now - stableSince >= 250L) stableAt.complete(Unit)
                } else stableSince = 0L
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        autoScope.launch {
            sm.registerListener(listener, gyro, SensorManager.SENSOR_DELAY_GAME)
            val stable = kotlinx.coroutines.withTimeoutOrNull(Settings.stabTimeoutMs(context)) { stableAt.await() } != null
            sm.unregisterListener(listener)
            stabilizing = false
            stabQuality = 0f
            if (stable) {
                if (Settings.hapticsEnabled(context)) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                captureBestOfStable()
            } else if (Settings.burstEnabled(context)) {
                burstCapture()
            } else {
                capturing = true
                val f = takePhotoOnce()
                capturing = false
                Toast.makeText(context, "Pas stabilisé — cliché quand même", Toast.LENGTH_SHORT).show()
                if (f != null) processCaptured(f)
            }
        }
    }

    // Torche : extinction après 30 s sans toucher l'écran
    val lastTouch = remember { androidx.compose.runtime.mutableStateOf(System.currentTimeMillis()) }
    DisposableEffect(Unit) {
        TorchController.onOff = { if (flashStep == 3) flashStep = 2 }
        onDispose { TorchController.onOff = null; TorchController.attach(null) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(5_000)
            if (flashStep == 3 && System.currentTimeMillis() - lastTouch.value > 30_000) {
                camera?.cameraControl?.enableTorch(false)
                flashStep = 2
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                while (true) {
                    awaitEachGesture {
                        while (true) {
                            val ev = awaitPointerEvent()
                            lastTouch.value = System.currentTimeMillis()
                            if (ev.changes.all { !it.pressed }) break
                        }
                    }
                }
            }
            .onGloballyPositioned { rootSize = it.size }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Final)
                    if (down.isConsumed) return@awaitEachGesture
                    val downTime = System.currentTimeMillis()
                    var totalPan = Offset.Zero
                    var last = down.position
                    var prevSpread = 0f
                    var pinching = false
                    while (true) {
                        val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                        if (ev.changes.all { it.isConsumed }) break  // un enfant (boutons/vignette…) gère
                        val pressed = ev.changes.filter { it.pressed }
                        if (pressed.isEmpty()) {
                            if (!pinching && totalPan.getDistance() < viewConfiguration.touchSlop &&
                                System.currentTimeMillis() - downTime < 300) {
                                if (focusMode == "spot" && Settings.tapFocus(context)) focusAtPoint(down.position)
                            }
                            break
                        }
                        if (pressed.size >= 2) {
                            pinching = true
                            val d = (pressed[0].position - pressed[1].position).getDistance()
                            if (prevSpread > 0f && d > 0f) {
                                val cam = camera
                                if (cam != null) {
                                    val maxZoom = cam.cameraInfo.zoomState.value?.maxZoomRatio ?: 5f
                                    zoomRatio = (zoomRatio * (d / prevSpread)).coerceIn(1f, maxZoom)
                                    cam.cameraControl.setZoomRatio(zoomRatio)
                                }
                            }
                            prevSpread = d
                            pressed.forEach { it.consume() }
                        } else {
                            prevSpread = 0f
                            val ch = pressed[0]
                            totalPan += ch.position - last
                            last = ch.position
                        }
                    }
                }
            }
    ) {
        key(focusMode) {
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
                    val previewBuilder = Preview.Builder()
                        .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_16_9)
                    if (focusMode == "macro") {
                        Camera2Interop.Extender(previewBuilder)
                            .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                            .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, 2.5f) // ~40 cm
                    }
                    val preview = previewBuilder.build().also {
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
                        TorchController.attach(camera?.cameraControl)
                    } catch (e: Exception) {
                        Toast.makeText(ctx, "Caméra indisponible: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            }
        )
        } // key(focusMode)

        // Sélecteur de groupe (haut gauche) + badge traitement de fond
        Row(modifier = Modifier.align(Alignment.TopStart).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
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
                    onEdit = { id -> groupMenuOpen = false; editGroupId = id; TorchController.off() },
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
        Spacer(Modifier.size(8.dp))
        BackgroundWorkBadge()
        }

        // (les réglages rafale/stabilisation sont dans le menu ⚙)

        // Toggles focus / stab auto / rafale (haut droite)
        Row(
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                focusMode = if (focusMode == "spot") "macro" else "spot"
                Settings.setFocusMode(context, focusMode)
            }) {
                Icon(Icons.Default.LocalFlorist, contentDescription = "Mode macro (focus fixe ~40 cm)",
                    tint = if (focusMode == "macro") Color(0xFF00E5FF) else Color(0x55FFFFFF))
            }
            if (focusMode == "spot") {
                IconButton(onClick = {
                    tapFocusOn = !tapFocusOn
                    Settings.setTapFocus(context, tapFocusOn)
                }) {
                    Icon(Icons.Default.CenterFocusStrong, contentDescription = "Mise au point tactile",
                        tint = if (tapFocusOn) Color(0xFF00E5FF) else Color(0x55FFFFFF))
                }
            }
            IconButton(onClick = {
                stabAutoOn = !stabAutoOn
                Settings.setStabAuto(context, stabAutoOn)
            }) {
                Icon(Icons.Default.MotionPhotosOn, contentDescription = "Stabilisation auto au maintien",
                    tint = if (stabAutoOn) Color(0xFF00E5FF) else Color(0x55FFFFFF))
            }
            IconButton(onClick = {
                burstOn = !burstOn
                Settings.setBurstEnabled(context, burstOn)
            }) {
                Icon(Icons.Default.BurstMode, contentDescription = "Rafale au maintien",
                    tint = if (burstOn) Color(0xFF00E5FF) else Color(0x55FFFFFF))
            }
        }

        // Flash / torche (haut droite, sous les toggles)
        IconButton(
            onClick = {
                flashStep = (flashStep + 1) % 4
                // La torche n'est pas mémorisée : au prochain lancement on repart sur flash auto
                Settings.setFlashStep(context, if (flashStep == 3) 2 else flashStep)
                imageCapture.flashMode = when (flashStep) {
                    1 -> ImageCapture.FLASH_MODE_ON
                    2 -> ImageCapture.FLASH_MODE_AUTO
                    else -> ImageCapture.FLASH_MODE_OFF
                }
                camera?.cameraControl?.enableTorch(flashStep == 3)
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 56.dp, end = 8.dp)
        ) {
            Icon(
                when (flashStep) {
                    1 -> Icons.Default.FlashOn
                    2 -> Icons.Default.FlashAuto
                    3 -> Icons.Default.Highlight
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
                        .clickable { onOpenCaptures(file.name) }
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
            IconButton(onClick = { onOpenCaptures(null) }) {
                Icon(Icons.Default.History, contentDescription = "Historique", tint = Color(0xFF00E5FF))
            }
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val t0 = System.currentTimeMillis()
                            var fired = false
                            while (true) {
                                val remaining = HOLD_MS - (System.currentTimeMillis() - t0)
                                val revt = if (!fired) withTimeoutOrNull(remaining.coerceAtLeast(1L)) { awaitPointerEvent() } else awaitPointerEvent()
                                if (revt == null) {
                                    fired = true
                                    holdingShutter = true
                                    if (Settings.hapticsEnabled(context)) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    stableCaptureOrBurst()
                                    holdingShutter = false
                                    continue
                                }
                                val ch = revt.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) {
                                    if (!fired) {
                                        if (Settings.hapticsEnabled(context)) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        triggerMainCapture()
                                    }
                                    break
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (holdingShutter) {
                    Box(Modifier.fillMaxSize().border(2.dp, Color(0xFF00E5FF).copy(alpha = 0.4f + 0.6f * holdProgress.value), CircleShape))
                }
                if (stabilizing) {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        val c = if (stabQuality < 0.5f)
                            androidx.compose.ui.graphics.lerp(Color(0xFFFF5252), Color(0xFFFFD54A), stabQuality / 0.5f)
                        else
                            androidx.compose.ui.graphics.lerp(Color(0xFFFFD54A), Color(0xFF00E676), (stabQuality - 0.5f) / 0.5f)
                        drawArc(
                            color = c,
                            startAngle = -90f,
                            sweepAngle = 360f * stabQuality,
                            useCenter = false,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                        )
                    }
                }
                Text(if (capturing) "…" else "●", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.headlineSmall)
            }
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
                        leadingIcon = { Icon(Icons.Default.BurstMode, contentDescription = null) },
                        text = { Text("Rafale : $burstCount images") },
                        onClick = {
                            burstCount = if (burstCount >= 8) 2 else burstCount + 1
                            Settings.setBurstCount(context, burstCount)
                        }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.MotionPhotosOn, contentDescription = null) },
                        text = { Text("Stab. auto : ${stabTimeoutMs / 1000.0} s max") },
                        onClick = {
                            val steps = listOf(1000L, 1500L, 2000L, 3000L, 4000L, 5000L)
                            val i = steps.indexOf(stabTimeoutMs)
                            stabTimeoutMs = steps[(i + 1) % steps.size]
                            Settings.setStabTimeoutMs(context, stabTimeoutMs)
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
        // Anneau de mise au point (tap-to-focus)
        val density = LocalDensity.current
        val ringHalf = with(density) { 40.dp.toPx().roundToInt() }
        focusPoint?.let { fp ->
            val anim = remember(focusTick) { Animatable(1f) }
            LaunchedEffect(focusTick) {
                anim.snapTo(1f)
                anim.animateTo(0f, androidx.compose.animation.core.tween(1500))
                focusPoint = null
            }
            if (anim.value > 0.02f) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset((fp.x - ringHalf).roundToInt(), (fp.y - ringHalf).roundToInt()) }
                        .size(80.dp)
                        .border(2.dp, Color(0xFF00E5FF).copy(alpha = anim.value), CircleShape)
                )
            }
        }

        // 2e déclencheur : petit, semi-transparent, position libre (drag), tap = photo, maintien = rafale
        if (rootSize.width > 0 && rootSize.height > 0) {
            val btnPx = with(androidx.compose.ui.platform.LocalDensity.current) { 52.dp.toPx() }
            val maxX = (rootSize.width - btnPx).coerceAtLeast(1f)
            val maxY = (rootSize.height - btnPx).coerceAtLeast(1f)
            Box(
                modifier = Modifier
                    .offset { IntOffset((secondShutterPos.first * maxX).roundToInt(), (secondShutterPos.second * maxY).roundToInt()) }
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color(0x55FFFFFF))
                    .border(1.dp, Color(0x99FFFFFF), CircleShape)
                    .pointerInput(rootSize) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            holdingShutter = true
                            var frac = secondShutterPos
                            var totalDrag = androidx.compose.ui.geometry.Offset.Zero
                            var isDrag = false
                            var longFired = false
                            var last = down.position
                            val t0 = System.currentTimeMillis()
                            while (true) {
                                val remaining = HOLD_MS - (System.currentTimeMillis() - t0)
                                val event = if (!longFired && !isDrag) {
                                    withTimeoutOrNull(remaining.coerceAtLeast(1L)) { awaitPointerEvent() }
                                } else awaitPointerEvent()
                                if (event == null) {
                                    longFired = true
                                    holdingShutter = false
                                    if (Settings.hapticsEnabled(context)) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    stableCaptureOrBurst()
                                    continue
                                }
                                val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) {
                                    holdingShutter = false
                                    if (!isDrag && !longFired) {
                                        if (Settings.hapticsEnabled(context)) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (!capturing) {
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
                                                        processCaptured(out)
                                                        capturing = false
                                                    }
                                                    override fun onError(exc: ImageCaptureException) {
                                                        capturing = false
                                                        ContextCompat.getMainExecutor(context).execute {
                                                            Toast.makeText(context, "Échec capture: ${exc.message}", Toast.LENGTH_LONG).show()
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                    if (isDrag) Settings.setSecondShutterPos(context, frac.first, frac.second)
                                    break
                                }
                                val delta = ch.position - last
                                last = ch.position
                                totalDrag += delta
                                if (!isDrag && totalDrag.getDistance() > viewConfiguration.touchSlop) { isDrag = true; holdingShutter = false }
                                if (isDrag) {
                                    ch.consume()
                                    val nx = ((frac.first * maxX + delta.x) / maxX).coerceIn(0f, 1f)
                                    val ny = ((frac.second * maxY + delta.y) / maxY).coerceIn(0f, 1f)
                                    frac = nx to ny
                                    secondShutterPos = frac
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (holdingShutter) {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        val stroke = 3.dp.toPx()
                        drawArc(
                            color = Color(0xFF00E5FF),
                            startAngle = -90f,
                            sweepAngle = 360f * holdProgress.value,
                            useCenter = false,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                        )
                    }
                }
                Icon(
                    Icons.Default.PhotoCamera,
                    contentDescription = "2e déclencheur (tap : photo, maintien : rafale)",
                    tint = if (holdingShutter) Color(0xFF00E5FF) else Color(0xCCFFFFFF),
                    modifier = Modifier.size(26.dp)
                )
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-2).dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color(0xCC05070F)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("${Settings.burstCount(context)}", color = Color(0xFF00E5FF), fontSize = 9.sp, style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        // Capture validée (feedback bref)
        LaunchedEffect(showValidated) { if (showValidated) { kotlinx.coroutines.delay(1200); showValidated = false } }
        if (showValidated) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 140.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(Color(0xCC05070F), androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = "Capture validée", tint = Color(0xFF00E676), modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("VALIDÉE", color = Color(0xFF00E676), style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Indicateur de stabilisation (maintien du 2e déclencheur)
        if (stabilizing) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
                    .background(Color(0xCC05070F), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text("STABILISATION… ${(stabQuality * 100).toInt()}%", color = Color(0xFFFFD54A), style = MaterialTheme.typography.labelLarge)
            }
        }

        // Indicateur de rafale (maintien du 2e déclencheur)
        burstStep?.let { step ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
                    .background(Color(0xCC05070F), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    "RAFALE $step/${Settings.burstCount(context)}",
                    color = Color(0xFF00E5FF),
                    style = MaterialTheme.typography.labelLarge
                )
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
