package com.ric.scantoutv5

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.camera.core.FocusMeteringAction
import androidx.compose.ui.geometry.Offset
import java.util.concurrent.TimeUnit
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalFlorist
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.MotionPhotosOn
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
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PhotoSizeSelectSmall
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.GridOff
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.RequestQuote
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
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
/** Fenêtre du double tap : au-delà, le tap simple agit (S1) ; rayon élargi 96 → 120 px (S6). */
private const val DOUBLE_TAP_MS = 350L
private const val DOUBLE_TAP_SLOP_PX = 120f
/**
 * P2.1 — Péremption de la mesure pour la machine à états d'affichage : le détecteur ne publie que
 * des frames valides, donc le tracker n'apprend la perte que par péremption. 300 ms ≈ 6 périodes du
 * détecteur à 20 fps : une frame sautée ne doit pas faire basculer l'overlay en COASTING.
 */
private const val STALE_NS = 300_000_000L
/** Seuil du niveau : en dessous, la bulle et l'angle passent au vert + haptique. */
private const val NIVEAU_THRESHOLD_DEG = 1.5f
/** Haptique : un coup court quand on repasse sur 0 (à ±0,5°, bruit capteur). */
private const val NIVEAU_HAPTIC_ZERO_DEG = 0.5f
/** Inclinaison qui amène la bulle d'un bord à l'autre de la piste (au-delà : butée). */
private const val NIVEAU_FULL_TILT_DEG = 60f
/** Piste du niveau à bulle : largeur, place réservée à la pastille d'angle, hauteur de la zone tap. */
private val NIVEAU_TRACK_W = 220.dp
private val NIVEAU_TOUCH_H = 96.dp
private val NIVEAU_FLAT_BOX = 210.dp
private const val NIVEAU_HORIZON_OVERSCAN = 60f
private const val FLAT_LOCK_DEG = 2.0f
private const val FLAT_RELEASE_DEG = 3.5f
/** Netteté (variance Laplacienne OCV) au-delà de laquelle on ne relance pas d'AF — à calibrer sur device si besoin. */
private const val AF_SHARP_SKIP = 100f

private val docExecutorSeq = java.util.concurrent.atomic.AtomicInteger(0)

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun CameraScreen(onOpenCaptures: (String?) -> Unit = {}, onOpenBase: () -> Unit = {}, onOpenTemplates: () -> Unit = {}, onOpenNdf: () -> Unit = {}, onOpenSettings: () -> Unit = {}, onOpenProfile: () -> Unit = {}) {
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

    var focusMode by remember { mutableStateOf(Settings.FOCUS_MODE) }
    // Feuille de réglages caméra ouverte (null = aucune) + tap-focus persisté (P1/P2, déc. 2026).
    var camSheet by remember { mutableStateOf<CamSheet?>(null) }
    var tapFocusOn by remember { mutableStateOf(Settings.tapFocus(context)) }
    val imageCapture = remember(focusMode) {
        // Pas d'AF forcé au binding (CONTROL_AF_MODE_OFF rejetait la session sur certains capteurs) —
        // l'AF est piloté au déclenchement et au tap via Camera2CameraControl.
        val builder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_16_9)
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
    val lastAfAt = remember { mutableLongStateOf(0L) }
    /** Timestamp du dernier focus MANUEL (tap). Un focus manuel verrouille la distance : pas d'AF auto ensuite. */
    val manualFocusAt = remember { mutableLongStateOf(0L) }

    var flashStep by remember { mutableStateOf(Settings.flashStep(context)) } // 0=off 1=on 2=auto 3=torche
    // Mode NDF post-capture : bouton DISTINCT du déclencheur et du cycle flash (jamais %4).
    // Persiste la dernière position UTILISATEUR (aucune détection n'écrit ce réglage).
    // Moteur de détection mémorisé pour le toggle unique (tap = on/off, appui long = OCV<->ML Kit)
    var detectLastEngine by remember { mutableStateOf(if (Settings.docDetectMode(context) != Settings.DOC_DETECT_OFF) Settings.docDetectMode(context) else Settings.DOC_DETECT_OPENCV) }
    var menuOpen by remember { mutableStateOf(false) }
    var activeGroupId by remember { mutableStateOf(GroupsStore.activeGroupId(context)) }
    var groups by remember { mutableStateOf(GroupsStore.list(context)) }
    var groupPickerOpen by remember { mutableStateOf(false) }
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
    var autoCrop by remember { mutableStateOf(Settings.autoCrop(context)) }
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
                main.post { AppToast.post("Compression : $n scan(s) optimisé(s)") }
            } catch (e: Exception) {
                main.post { AppToast.post("Échec compression : ${e.message}") }
            } finally {
                main.post { compressProgress = null; backfillRunning.set(false) }
            }
        }
      }
    }
    val autoScope = rememberCoroutineScope()
    var hapticsOn by remember { mutableStateOf(Settings.hapticsEnabled(context)) }
    var showAbout by remember { mutableStateOf(false) }
    var lastCaptured by remember { mutableStateOf<File?>(null) }
    var capturing by remember { mutableStateOf(false) }
    // Job de la séquence stab en cours (pour annulation au relâché)
    val stabJobRef = remember { java.util.concurrent.atomic.AtomicReference<kotlinx.coroutines.Job?>(null) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var secondShutterPos by remember { mutableStateOf(Settings.secondShutterPos(context)) }
    var optsPanelPos by remember { mutableStateOf(Settings.optionsPanelPos(context)) }
    var optsPanelSize by remember { mutableStateOf(IntSize.Zero) }
    var holdingShutter by remember { mutableStateOf(false) }
    var stabStep by remember { mutableStateOf<Int?>(null) }
    var stabilizing by remember { mutableStateOf(false) }
    var stabQuality by remember { mutableStateOf(0f) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var afState by remember { mutableStateOf(0) } // 0=idle 1=recherche 2=verrouillé 3=échec
    var overlayResetTick by remember { mutableStateOf(0L) }
    // P5.1 — gel de l'overlay (appui long ~450 ms sur le quad). État UI pur : le tracker reçoit le
    // drapeau à chaque recomposition et se contente de figer l'affichage (voir OverlayTracker.frozen).
    var overlayFrozen by remember { mutableStateOf(false) }
    // P5.2 — indicateur « droit » : l'horizon gyro existe déjà (horizonTilt) ; ce drapeau ne fait que
    // l'exposer en pastille compacte dans la chip d'état de l'overlay.
    var levelBadgeOn by remember { mutableStateOf(Settings.levelBadgeEnabled(context)) }
    var droitOn by remember { mutableStateOf(false) }
    val rightIndicator = remember { RightIndicator() }
    var manualAnchored by remember { mutableStateOf(false) }
    // Quad tenu au doigt (repère vue, 4 pts) : non null pendant un glisser/redimensionnement.
    var heldQuad by remember { mutableStateOf<List<Pt>?>(null) }
    val uiDensity = androidx.compose.ui.platform.LocalDensity.current.density
    val drawnQuad = remember { mutableStateOf<List<Pt>?>(null) }
    var pendingManualCommit by remember { mutableStateOf(false) }
    var manualAck by remember { mutableStateOf(0L) }
    var manualAckBase by remember { mutableStateOf(0L) }
    var frameToastShown by remember { mutableStateOf(false) }
    var lineAnchored by remember { mutableStateOf(false) }
    var lastTapAt by remember { mutableStateOf(0L) }
    var lastTapPos by remember { mutableStateOf(Offset.Zero) }
    // Mode « visée » : réticule déplaçable (glisser) ; tap = le cadre s'accroche à la cible visée.
    var aimMode by remember { mutableStateOf(false) }
    var reticleNorm by remember { mutableStateOf(Offset(0.5f, 0.44f)) }
    var aimTapAt by remember { mutableStateOf(0L) }
    var aimTapPos by remember { mutableStateOf(Offset.Zero) }
    var aimTapTick by remember { mutableStateOf(0) }
    val aimPulse = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(aimTapTick) {
        if (aimTapTick > 0) {
            aimPulse.snapTo(1f)
            aimPulse.animateTo(0f, androidx.compose.animation.core.tween(400))
        }
    }
    var focusTick by remember { mutableStateOf(0) }
    // À chaque (re)liaison caméra : AF auto continu, aucun verrou résiduel.
    // Vider manualFocusAt/afState NE SUFFIT PAS : la caméra garde sinon un trigger de focus encore
    // actif (distance figée) alors que le bouton affiche « auto ». On annule donc explicitement.
    LaunchedEffect(camera) {
        if (camera != null) {
            manualFocusAt.longValue = 0L
            afState = 0
            lastAfAt.longValue = 0L
            try { camera?.cameraControl?.cancelFocusAndMetering() } catch (_: Exception) {}
            android.util.Log.d("ScantoutCam", "AF réarmé (liaison caméra) : retour AF continu CameraX")
        }
    }
    // afState==2 = « le DERNIER trigger a réussi », pas un mode : on revient à l'état neutre
    // (AF continu) après une courte confirmation, sinon le bouton reste vert indéfiniment.
    LaunchedEffect(afState) {
        if (afState == 2) {
            kotlinx.coroutines.delay(AfPolicy.JUST_OK_HOLD_MS)
            if (afState == 2) afState = 0
        }
    }
    var stabAutoOn by remember { mutableStateOf(Settings.stabAuto(context)) }
    var niveauOn by remember { mutableStateOf(Settings.niveauEnabled(context)) }
    var gridOn by remember { mutableStateOf(Settings.gridEnabled(context)) }
    // Économie caméra : veille de l'écran caméra après inactivité (carte t_15e7ed70).
    var ecoOn by remember { mutableStateOf(Settings.ecoCameraEnabled(context)) }
    var ecoTimeout by remember { mutableStateOf(Settings.ecoCameraTimeout(context)) }
    var camSleeping by remember { mutableStateOf(false) }
    val camSleepingRef = androidx.compose.runtime.rememberUpdatedState(camSleeping)
    var stabTotal by remember { mutableStateOf(1) }
    val holdProgress = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(holdingShutter) {
        if (holdingShutter) {
            holdProgress.snapTo(0f)
            holdProgress.animateTo(1f, androidx.compose.animation.core.tween(HOLD_MS.toInt(), easing = androidx.compose.animation.core.LinearEasing))
        } else {
            holdProgress.snapTo(0f)
        }
    }
    val executor = remember { Executors.newSingleThreadExecutor() }
    // S1 : actions du tap simple différées hors fenêtre double tap (annulées par un 2e tap).
    val tapScope = rememberCoroutineScope()
    val pendingTap = remember { object { var job: kotlinx.coroutines.Job? = null } }
    val previewHolder = remember { object { var view: PreviewView? = null } }

    // --- Détection document : 0 = OFF, 1 = OpenCV, 2 = ML Kit (comparatif).
    // La session caméra NE reçoit le flux d'analyse que si un mode est actif : OFF ⇒
    // preview + capture seulement, exactement la configuration d'avant ces lots (aucun 3e flux
    // HAL, aucune frame livrée à l'analyseur). Le flux est ajouté/retiré au basculement.
    // Les deux analyseurs partagent l'executor « doc-detect » et UN SEUL est attaché à la fois.
    var docMode by remember { mutableStateOf(Settings.docDetectMode(context)) }
    var frameMargin by remember { mutableStateOf(Settings.docFrameMargin(context)) }
    // Flag de terrain P3 (prior de forme rigide de l'overlay) : OFF par défaut.
    var overlayRigid by remember { mutableStateOf(Settings.overlayRigidPrior(context)) }
    // Flag d'outillage P4 (capture « shake » de calibration gyro) : OFF par défaut.
    val docFrameState = remember { mutableStateOf<DocFrame?>(null) }
    // Trait ancré (double tap sur un long bord) : overlay + pastille dédiés.
    val docLineState = remember { mutableStateOf<List<LineAnchorFrame>>(emptyList()) }
    // Guides magnétiques (filets H/V aimantés) : canal séparé du quad, alimenté en RECHERCHE seulement.
    val docGuideState = remember { mutableStateOf<GuideFrame?>(null) }
    // Accroche magnétique : signal publié par l'analyseur sur les TRANSITIONS seulement (entrée de
    // zone = tick doux + snap ; verrou effectif = tick fort). Consommé par l'overlay.
    val docMagnetState = remember { mutableStateOf<MagnetInfo?>(null) }
    val docCandidate = remember { mutableStateOf<List<Pt>?>(null) }
    // Filets sur lesquels le cadre flottant est RÉELLEMENT calé (bit 0 = filet vertical, bit 1 =
    // horizontal, ≤ 2,5 % de diagonale d'écart — pas la simple proximité d'attraction) : retour
    // visuel « calé » côté GuideOverlay.
    val guideAlignedState = remember { mutableStateOf(0) }
    // Cadre flottant piloté au gyro : porte l'offset (dx, dy) du réticule de RECHERCHE. Vit ici (et
    // non dans l'overlay) pour que les gestes — double tap = recentrage — y aient accès.
    // La marge de clamp couvre la demi-extension du réticule DESSINÉ (34 dp de rayon + 14 dp de
    // chevron = 48 dp) : sans ça, le cadre et ses chevrons sortaient de l'image près des bords.
    val reticleExtentPx = 48f * uiDensity
    val floatingFrame = remember(reticleExtentPx) {
        FloatingFrame(minMarginPx = reticleExtentPx)
    }
    val docAnalyzer = remember {
        DocAnalyzer(
            onFrame = { f -> docFrameState.value = f },
            onLine = { l -> docLineState.value = l },
            onGuides = { g -> docGuideState.value = g },
            onMagnet = { m -> docMagnetState.value = m },
            onManualQuadApplied = { manualAck = manualAck + 1 },
            onCandidate = { q -> docCandidate.value = q },
        )
    }
    val mlKitAnalyzer = remember {
        MlKitDocAnalyzer(
            onFrame = { f -> docFrameState.value = f },
            onUnavailable = { reason ->
                // ML Kit inutilisable : retour OFF + toast, l'app reste pleinement utilisable.
                docMode = Settings.DOC_DETECT_OFF
                Settings.setDocDetectMode(context, Settings.DOC_DETECT_OFF)
                docFrameState.value = null
                AppToast.post("ML Kit indisponible ($reason) — détection doc désactivée")
            }
        )
    }
    val docExecutor = remember {
        val id = docExecutorSeq.incrementAndGet()
        android.util.Log.i("DocDetect", "executor #$id créé (thread doc-detect)")
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "doc-detect").apply { isDaemon = true }
        }
    }
    val sessionRebind = remember { object { var bind: ((Boolean) -> Unit)? = null } }
    val cameraProviderHolder = remember { object { var provider: ProcessCameraProvider? = null } }
    // Le provider arrive de façon ASYNCHRONE. Sans ce drapeau, un bind demandé juste avant de
    // quitter l'écran s'exécute APRÈS le départ : la caméra s'allume derrière l'écran suivant
    // (fiche groupe, historique, réglages) et plus rien ne la referme.
    val screenAlive = remember { java.util.concurrent.atomic.AtomicBoolean(true) }

    val imageAnalysis = remember {
        ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    // Même cadrage que la preview (16:9) ⇒ projection FILL_CENTER exacte.
                    // 960×540 : doubler la linéarité du 640×360 pour les tickets fins (bords de quelques px sinon).
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            android.util.Size(960, 540),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()
            )
            .build()
    }
    fun docModeName(mode: Int): String = when (mode) {
        Settings.DOC_DETECT_OPENCV -> "OpenCV"
        Settings.DOC_DETECT_MLKIT -> "ML Kit"
        else -> "OFF"
    }
    /** Toggle unique « Détection auto » : tap = OFF <-> dernier moteur ; appui long = OCV <-> ML Kit (si ON). */
    fun toggleDetection() {
        val next = if (docMode == Settings.DOC_DETECT_OFF) detectLastEngine else Settings.DOC_DETECT_OFF
        if (next != Settings.DOC_DETECT_OFF) detectLastEngine = next
        docMode = next
        Settings.setDocDetectMode(context, next)
        AppToast.post(if (next == Settings.DOC_DETECT_OFF) "Détection : OFF" else "Détection auto : ${if (next == Settings.DOC_DETECT_MLKIT) "ML Kit" else "OCV"}")
    }
    fun switchEngine() {
        if (docMode == Settings.DOC_DETECT_OFF) return
        val next = if (docMode == Settings.DOC_DETECT_OPENCV) Settings.DOC_DETECT_MLKIT else Settings.DOC_DETECT_OPENCV
        detectLastEngine = next
        docMode = next
        Settings.setDocDetectMode(context, next)
        AppToast.post("Moteur : ${if (next == Settings.DOC_DETECT_MLKIT) "ML Kit" else "OCV"}")
    }
    val docNeedsFrames = docMode != Settings.DOC_DETECT_OFF
    LaunchedEffect(docNeedsFrames) { if (!docNeedsFrames) drawnQuad.value = null }
    // Un seul analyseur attaché au flux, jamais les deux (bascule 0 → 1 → 2 → 0).
    LaunchedEffect(docMode) {
        docAnalyzer.enabled = docMode == Settings.DOC_DETECT_OPENCV
        docAnalyzer.frameMarginPct = Settings.docFrameMargin(context)
        mlKitAnalyzer.enabled = docMode == Settings.DOC_DETECT_MLKIT
        docFrameState.value = null // aucun quad résiduel de l'ancien analyseur
        docGuideState.value = null
        manualAnchored = false
        lineAnchored = false
        docLineState.value = emptyList()
        docAnalyzer.requestManualClear()
        docAnalyzer.requestLineClear()
        when (docMode) {
            Settings.DOC_DETECT_OPENCV -> imageAnalysis.setAnalyzer(docExecutor, docAnalyzer)
            Settings.DOC_DETECT_MLKIT -> imageAnalysis.setAnalyzer(docExecutor, mlKitAnalyzer)
            else -> imageAnalysis.clearAnalyzer()
        }
    }
    // Relâche le cadre « tenu » quand le premier frame MANUEL arrive (évite le saut à l'écran)
    LaunchedEffect(pendingManualCommit, manualAck) {
        // Libère le cadre tenu seulement quand le détecteur a ACCEPTÉ le quad manuel
        // (évite le saut vers l'ancien quad si un mode manuel était déjà actif).
        if (pendingManualCommit && manualAck > manualAckBase) {
            heldQuad = null
            pendingManualCommit = false
        }
    }
    LaunchedEffect(pendingManualCommit) {
        if (pendingManualCommit) {
            kotlinx.coroutines.delay(900)
            // Repli sans détecteur OCV actif (ML Kit / OFF) : aucun ack possible — on GARDE le
            // cadre là où il a été posé plutôt que de revenir à la position détectée.
            if (docMode == Settings.DOC_DETECT_OPENCV) {
                heldQuad = null
                pendingManualCommit = false
            }
        }
    }
    // Rien ne doit tourner derrière ce qui s'affiche par-dessus la préview : feuille de groupe,
    // menu d'options, feuille de réglages caméra, à-propos. Une preview masquée garde le capteur,
    // la LED et l'analyse d'images actifs pour rien.
    val overlayOpen = groupPickerOpen || menuOpen || showAbout || camSheet != null

    LaunchedEffect(docNeedsFrames, overlayOpen) {
        // no-op tant que la caméra n'est pas liée (le bind initial lit déjà docNeedsFrames)
        // ni pendant la veille « économie caméra » (le réveil rebinde avec le bon mode).
        if (!overlayOpen && !groupPickerOpen && !camSleeping) sessionRebind.bind?.invoke(docNeedsFrames)
    }

    // Un écran par-dessus la préview → caméra coupée (unbind) ; refermé → re-bind (sauf veille).
    LaunchedEffect(overlayOpen) {
        if (overlayOpen || groupPickerOpen) {
            try { cameraProviderHolder.provider?.unbindAll() } catch (_: Exception) {}
        } else if (cameraProviderHolder.provider != null && !camSleeping) {
            sessionRebind.bind?.invoke(docNeedsFrames)
        }
    }
    // Réglage « formes rondes » : appliqué à chaud, sans re-binder le flux.
    // Sensibilité contours : appliquée à chaud.
    DisposableEffect(Unit) {
        onDispose {
            // Plus aucun bind ne doit aboutir après ce point (provider asynchrone).
            screenAlive.set(false)
            val id = docExecutorSeq.get()
            android.util.Log.i("DocDetect", "onDispose → teardown doc-detect (executor courant #$id)")
            // 0) Libérer la caméra en quittant l'écran : sans ça le device reste OPEN
            //    (preview + analyse) sur l'écran Historique → ressource et batterie.
            try { cameraProviderHolder.provider?.unbindAll() } catch (_: Throwable) {}
            camera = null
            // 1) Couper la livraison d'images AVANT de fermer les analyseurs.
            docAnalyzer.enabled = false
            mlKitAnalyzer.enabled = false
            try { imageAnalysis.clearAnalyzer() } catch (t: Throwable) {
                android.util.Log.w("DocDetect", "clearAnalyzer: ${t.message}")
            }
            // 2) Libération sérialisée sur le thread d'analyse (FIFO après la dernière frame).
            try {
                docExecutor.execute {
                    try { docAnalyzer.close() } catch (t: Throwable) { android.util.Log.w("DocDetect", "close OCV: ${t.message}") }
                    try { mlKitAnalyzer.close() } catch (t: Throwable) { android.util.Log.w("DocDetect", "close MLKit: ${t.message}") }
                }
            } catch (t: Throwable) {
                android.util.Log.w("DocDetect", "execute close: ${t.message}")
            }
            // 3) Arrêt graceful (la tâche close doit pouvoir tourner) ; forçage asynchrone 1 s plus tard.
            docExecutor.shutdown()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                if (!docExecutor.isTerminated) {
                    android.util.Log.w("DocDetect", "executor #$id non terminé après 1 s → shutdownNow")
                    docExecutor.shutdownNow()
                } else {
                    android.util.Log.i("DocDetect", "executor #$id terminé proprement")
                }
            }, 1000)
        }
    }

    // B: la photo enregistrée = exactement le cadre visible en visée (recadrage centré à l'aspect de l'écran)
    fun cropToPreviewView(file: File, viewW: Int, viewH: Int) {
        if (viewW <= 0 || viewH <= 0) return
        val bmp = CapturesStore.decodeBitmap(file, 10000) ?: return
        val scale = maxOf(viewW.toFloat() / bmp.width, viewH.toFloat() / bmp.height)
        val visW = (viewW / scale).toInt().coerceAtMost(bmp.width)
        val visH = (viewH / scale).toInt().coerceAtMost(bmp.height)
        val x = (bmp.width - visW) / 2
        val y = (bmp.height - visH) / 2
        if (x == 0 && y == 0 && visW == bmp.width && visH == bmp.height) { bmp.recycle(); return } // no-op : ne pas réencoder
        val cropped = android.graphics.Bitmap.createBitmap(bmp, x, y, visW, visH)
        // Préserver la date de prise (les pixels sont déjà orientés par decodeBitmap -> orientation NORMAL)
        val dt = try {
            androidx.exifinterface.media.ExifInterface(file.absolutePath).let {
                it.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: it.getAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME)
            }
        } catch (e: Exception) { null }
        java.io.FileOutputStream(file).use { cropped.compress(android.graphics.Bitmap.CompressFormat.JPEG, Settings.optQuality(context), it) }
        cropped.recycle(); bmp.recycle()
        try {
            val outExif = androidx.exifinterface.media.ExifInterface(file.absolutePath)
            outExif.setAttribute(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL.toString())
            if (!dt.isNullOrBlank()) outExif.setAttribute(androidx.exifinterface.media.ExifInterface.TAG_DATETIME_ORIGINAL, dt)
            outExif.saveAttributes()
        } catch (e: Exception) { android.util.Log.w("ScantoutCam", "EXIF post-crop non écrit: ${e.message}") }
    }

    // Post-traitement commun (capture simple et rafale) : recadrage, compression, analyse, groupe, historique.
    // [gidAtTrigger] = groupe actif au moment du déclenchement (figé par l'appelant) ; null = relecture fraîche.
    //
    // Pause/reprise (Ric 10/12) : tout le post-traitement est une **section prioritaire** — le fond
    // (NDF, BackgroundWork) attend qu'elle soit terminée, et la détection NDF lancée en fin de
    // fonction ne démarre qu'après la libération (elle passe par ForegroundGate.awaitResume).
    fun processCapturedInterne(out0: File, gidAtTrigger: String? = null) {
        var out = out0
        // Assignation au groupe actif AVANT tout traitement lourd (recadrage, compression, OCR) :
        // ces étapes ne doivent pas pouvoir faire perdre le classement de la capture.
        run {
            val gid = gidAtTrigger ?: GroupsStore.activeGroupId(context)
            android.util.Log.d("ScantoutGroup", "capture ${out.name}: gidAtTrigger=$gidAtTrigger store=${GroupsStore.activeGroupId(context)} resolved=$gid (${GroupsStore.list(context).firstOrNull { it.id == gid }?.name ?: "<racine/inconnu>"})")
            if (gid != activeGroupId) activeGroupId = gid
            if (gid == null) {
                android.util.Log.w("ScantoutCam", "capture ${out.name} : aucun groupe actif -> non classee")
                ContextCompat.getMainExecutor(context).execute {
                    AppToast.post("Capture hors groupe (aucun groupe actif)")
                }
            } else {
                GroupsStore.addPage(context, gid, out.name)
                AutoRename.maybeRename(context, out)?.let { renamed ->
                    android.util.Log.d("ScantoutGroup", "auto-rename ${out.name} -> ${renamed.name}")
                    out = renamed
                }
                ContextCompat.getMainExecutor(context).execute {
                    groups = GroupsStore.list(context)
                    val gname = groups.firstOrNull { it.id == gid }?.name ?: "groupe"
                    AppToast.post("Ajoutée à « $gname »")
                }
            }
        }
        // Ajout dans un groupe NDF (déclaré ou hérité) : analyse + nom auto NDF même si la
        // Détection est OFF (décision Ric 21/12/2026). addPage a déjà déclenché le nom d'origine ;
        // si AutoRename vient de renommer, on relance sur le nom final (idempotent : une fiche
        // existante court-circuite l'analyse).
        NdfAuto.surNouvelleCapture(context, out)
        val pv = previewHolder.view
        // Le recadrage ne doit jamais empêcher l'assignation au groupe actif
        if (pv != null) runCatching { cropToPreviewView(out, pv.width, pv.height) }
            .onFailure { android.util.Log.w("ScantoutCam", "cropToPreviewView a échoué: ${it.message}", it) }
        // Quad de recadrage mémorisé en paramètre RÉVERSIBLE (aucun warp cuit dans le JPEG).
        // Coordonnées normalisées dans la photo enregistrée : même fenêtre que cropToPreviewView
        // (FILL_CENTER ; analyse et capture sont toutes deux en 16:9), donc les proportions de la
        // vue SONT celles du fichier écrit. Gate Ric : LOCKED && !approx (support ≥ 0,75 déjà
        // appliqué en amont par SUPPORT_MIN_RATIO). Le quad est lu juste après la prise et un verrou
        // LOCKED est stable (≥ 500 ms) : la latence d'une frame ne déplace pas le cadre.
        // Cadre NON fiable : aucun recadrage (la photo reste entière), mais les quatre coins sont
        // quand même mémorisés (`#quadraw`) pour un recadrage manuel ultérieur.
        if (pv != null) runCatching {
            val f = docFrameState.value
            if (f != null) {
                val q = QuadMapping.toVisibleNormalized(f.quad, f.width, f.height, pv.width, pv.height)
                if (q != null) {
                    if (QuadMapping.fiable(f.lockState, f.approx)) {
                        OcrSelectionStore.saveQuad(context, out.name, q)
                    } else {
                        OcrSelectionStore.saveQuadRaw(context, out.name, q)
                    }
                }
            }
        }.onFailure { android.util.Log.w("ScantoutDoc", "quad non mémorisé: ${it.message}", it) }
        if (Settings.autoCompress(context)) {
            BackgroundWork.submit("compress") { CapturesStore.ensureCompressed(context, out) }
        }
        // Chemin NDF POST-CAPTURE (jamais de détection live) : l'OCR de la détection est forcé ici,
        // il ne dépend JAMAIS de « analyse auto » (désactivée par défaut). Quand l'analyse auto est
        // active, son OCR sert de texte et n'est pas relancé.
        // Politique lue depuis le toggle UTILISATEUR (off/on/auto) figé dans les préférences à la
        // dernière action de l'utilisateur — jamais déduite de l'image. La rafale et le 2e déclencheur
        // repassent tous par ici : une capture = une politique, quel que soit le chemin de prise de vue.
        // Interrupteur unique « Détection auto » (docDetectMode != OFF) : gouverne TOUTE
        // l'analyse à la capture (OCR + NDF + type via batch). OFF = silence complet à la capture.
        val detectionOn = Settings.docDetectMode(context) != Settings.DOC_DETECT_OFF
        // Groupe NDF : surNouvelleCapture (ci-dessus) a déjà lancé l'analyse, quel que soit le
        // mode — le gate OFF ne gouverne que les captures hors groupe NDF.
        val dansGroupeNdf = GroupsStore.captureEstNdf(context, out.name)
        // Détection lancée sur le scope APPLICATIF (thread unique basse priorité), pas sur le
        // rememberCoroutineScope de l'écran : quitter la caméra n'annule plus l'OCR en cours
        // (mesuré S22 : LeftCompositionCancellationException après 3,4–4,7 s → détection perdue,
        // badge jamais affiché), et un seul OCR NDF tourne à la fois en priorité basse.
        if (detectionOn && !dansGroupeNdf) {
            val appCtx = context.applicationContext
            NdfAuto.detectionScope.launch {
            // Pause/reprise : la détection attend la fin de la priorité utilisateur (capture en
            // cours de post-traitement, capture ouverte) — exigence Ric 10/12.
            ForegroundGate.awaitResume("ndf")
            val t0 = System.currentTimeMillis()
            BackgroundWork.begin("ndf")
            try {
                // Toggle unique ON : OCR + classification (fiche proposée si ticket).
                NdfAuto.analyserCapture(appCtx, out)
            } catch (e: Exception) {
                android.util.Log.w("ScantoutCam", "détection NDF échouée pour ${out.name}", e)
            } finally {
                BackgroundWork.end("ndf", System.currentTimeMillis() - t0)
            }
            }
        }
        lastCaptured = out
    }

    /** Capture = section prioritaire : le fond (NDF, BackgroundWork) attend la fin du post-traitement. */
    fun processCaptured(out0: File, gidAtTrigger: String? = null) {
        val leave = ForegroundGate.enter("capture")
        try {
            processCapturedInterne(out0, gidAtTrigger)
        } finally {
            leave()
        }
    }

    // Prise de vue unique asynchrone (pour la rafale).
    var lastCaptureError: String? = null
    /**
     * AF avant déclenchement : verrouille sur le centre du quad OCV (ou le centre du viseur) et ATTEND le résultat.
     * Saute l'AF si l'image est déjà nette (variance Laplacienne OCV ≥ [AF_SHARP_SKIP]) ou si un focus manuel a été fait.
     */
    suspend fun focusBeforeCapture() {
        if (System.currentTimeMillis() - lastAfAt.longValue < 2000L) return // AF déjà frais (< 2 s)
        if (manualFocusAt.longValue > 0L) {
            android.util.Log.d("ScantoutCam", "focusBeforeCapture: AF sauté (focus manuel actif)")
            return
        }
        val sharpNow = docFrameState.value?.sharpness ?: Float.NaN
        if (!sharpNow.isNaN() && sharpNow >= AF_SHARP_SKIP) {
            android.util.Log.d("ScantoutCam", "focusBeforeCapture: AF sauté (image nette, sharpness=$sharpNow)")
            return
        }
        val cam = camera ?: return
        val view = previewHolder.view ?: return
        val w = view.width.coerceAtLeast(1)
        val h = view.height.coerceAtLeast(1)
        var cx = w / 2f
        var cy = h / 2f
        val f = docFrameState.value
        if (f != null) {
            val mapped = DocGeometry.mapToView(f.quad, f.width, f.height, w.toFloat(), h.toFloat())
            if (mapped.size == 4) {
                cx = mapped.sumOf { it.x.toDouble() }.toFloat() / 4f
                cy = mapped.sumOf { it.y.toDouble() }.toFloat() / 4f
            }
        }
        val point = view.meteringPointFactory.createPoint(cx, cy)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF)
            .setAutoCancelDuration(2, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        lastAfAt.longValue = System.currentTimeMillis()
        try {
            kotlinx.coroutines.withTimeoutOrNull(1800L) {
                kotlinx.coroutines.suspendCancellableCoroutine<Unit> { cont ->
                    cam.cameraControl.startFocusAndMetering(action)
                        .addListener({ if (cont.isActive) cont.resumeWith(Result.success(Unit)) },
                            ContextCompat.getMainExecutor(context))
                }
            }
        } catch (_: Exception) { /* on capture quand même */ }
    }

    suspend fun takePhotoOnce(gidAtTrigger: String? = null): File? = suspendCancellableCoroutine { cont ->
        (context as? android.app.Activity)?.windowManager?.defaultDisplay?.rotation?.let {
            imageCapture.targetRotation = it
        }
        val out = CapturesStore.newCaptureFile(context)
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(out).build(),
            executor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    if (cont.isActive) {
                        cont.resume(out)
                    } else {
                        // Coroutine annulée (relâché du déclencheur avant la fin de la
                        // prise de vue) : la photo existe sur disque — ne pas la perdre.
                        // On la rattache au groupe figé au déclenchement, comme processCaptured le ferait.
                        android.util.Log.w("ScantoutCam", "capture ${out.name}: coroutine annulée — traitement forcé côté callback")
                        android.os.Handler(android.os.Looper.getMainLooper()).post { processCaptured(out, gidAtTrigger) }
                    }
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

    // Attente d'une fenêtre stable — multi-capteurs (gyro + accél linéaire, repli accél. brut)
    // croisée avec la netteté globale de l'image (analyse OCV en cours). true si stable, false si timeout.
    suspend fun awaitStableWindow(timeoutMs: Long, updateUi: Boolean): Boolean {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        // Gyro : plus d'abonnement propre (P1.1) — on consomme le flux unique d'ImuSource.
        val imu = ImuSource.get(context)
        val gyro = if (imu.available) imu else null
        val linAcc = sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
        val acc = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (gyro == null && linAcc == null && acc == null) return true
        val stableAt = kotlinx.coroutines.CompletableDeferred<Unit>()
        var stableSince = 0L
        var lastTier = 0
        var gyroMag = 0f
        var linMag = -1f          // <0 = capteur absent
        var accDev = -1f          // écart à la gravité, si pas d'accel linéaire
        fun motionOk(): Boolean {
            if (gyro != null && gyroMag >= 0.25f) return false
            if (linAcc != null && linMag >= 0f && linMag >= 0.4f) return false
            if (linAcc == null && acc != null && accDev >= 0f && accDev >= 0.35f) return false
            return true
        }
        fun imageOk(): Boolean {
            val sh = docFrameState.value?.sharpness ?: return true  // pas d'image analysée : ne bloque pas
            return sh.isNaN() || sh >= AF_SHARP_SKIP * 0.6f
        }
        fun onSample() {
            val now = System.currentTimeMillis()
            val motionScore = if (gyro != null) ((0.9f - gyroMag) / 0.9f).coerceIn(0f, 1f) else 1f
            val target = if (imageOk()) motionScore else motionScore * 0.5f
            if (updateUi) {
                if (kotlin.math.abs(target - stabQuality) > 0.05f) stabQuality = target
                val tier = (target * 4f).toInt().coerceIn(0, 4)
                if (tier > lastTier && tier >= 2) {
                    CamHaptics.play(context, CamHaptics.TICK)
                    lastTier = tier
                } else if (tier < lastTier) lastTier = tier
            }
            if (motionOk() && imageOk()) {
                if (stableSince == 0L) stableSince = now
                if (now - stableSince >= 350L) stableAt.complete(Unit)
            } else stableSince = 0L
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                when (e.sensor.type) {
                    Sensor.TYPE_LINEAR_ACCELERATION -> linMag = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                    Sensor.TYPE_ACCELEROMETER -> {
                        val m = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                        accDev = kotlin.math.abs(m - SensorManager.GRAVITY_EARTH)
                    }
                    else -> return
                }
                onSample()
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val gyroConsumer: (Long, Float, Float, Float) -> Unit = { _, wx, wy, wz ->
            // ImuSource fan-out tourne sur le thread « scantout-imu » : ne jamais écrire
            // l'état Compose (stabQuality…) hors du thread principal.
            val m = sqrt(wx * wx + wy * wy + wz * wz)
            mainHandler.post {
                gyroMag = m
                onSample()
            }
        }
        if (gyro != null) gyro.addListener(gyroConsumer)
        try {
            linAcc?.let { sm?.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
            if (linAcc == null) acc?.let { sm?.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        } catch (e: Exception) {
            gyro?.removeListener(gyroConsumer)
            throw e
        }
        return try {
            kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { stableAt.await() } != null
        } finally {
            gyro?.removeListener(gyroConsumer)
            sm?.unregisterListener(listener)
        }
    }

    // Stab : 1 clic = 1 image ; clic maintenu = jusqu'à 3 tentatives (focus -> attente stab -> contrôle netteté).
    suspend fun captureStabShot(gidAtTrigger: String?, maxAttempts: Int) {
        if (capturing) return
        capturing = true
        var bestFile: File? = null
        var bestScore = -1.0
        try {
            for (attempt in 1..maxAttempts) {
                stabStep = attempt
                if (maxAttempts > 1) AppToast.post("Stabilisation… (tentative $attempt/$maxAttempts)")
                focusBeforeCapture()
                val stable = awaitStableWindow(3000L, updateUi = attempt == 1)
                if (stable) AppToast.post("Stable — capture")
                stabilizing = false
                stabQuality = 0f
                if (stable && Settings.hapticsEnabled(context)) CamHaptics.play(context, CamHaptics.LOCK)
                val f = takePhotoOnce(gidAtTrigger) ?: continue
                val score = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    CapturesStore.decodeBitmap(f, 512)?.let { BlurDetector.varianceCentered(it) } ?: -1.0
                }
                android.util.Log.d("ScantoutCam", "stab tentative $attempt/$maxAttempts netteté=$score")
                if (bestFile == null || score > bestScore) { bestFile?.delete(); bestFile = f; bestScore = score } else f.delete()
                if (score >= AF_SHARP_SKIP) break
                if (attempt < maxAttempts) AppToast.post("Image floue — nouvelle tentative")
            }
        } finally {
            stabStep = null
            capturing = false
        }
        val chosen = bestFile
        if (chosen == null) {
            AppToast.post("Échec capture" + (lastCaptureError?.let { " ($it)" } ?: ""))
            return
        }
        if (maxAttempts > 1 && bestScore < AF_SHARP_SKIP) AppToast.post("Photos floues — meilleure conservée")
        processCaptured(chosen, gidAtTrigger)
    }

    fun focusAtPoint(pos: Offset, manual: Boolean = true) {
        val cam = camera ?: return
        val view = previewHolder.view ?: return
        if (manual) manualFocusAt.longValue = System.currentTimeMillis()
        val point = view.meteringPointFactory.createPoint(pos.x, pos.y)
        // Deux intentions distinctes :
        //  - manuel (tap) : verrou volontaire → AUCUNE auto-annulation, l'AF reste figé où l'utilisateur a visé ;
        //  - auto (OCV / auxiliaire) : trigger ponctuel qui DOIT s'auto-annuler. Sans ça, CameraX garde le
        //    trigger actif, la distance reste figée pour toute la session et l'AF ne ré-accommode plus jamais
        //    au changement de scène — c'était la cause du « bouton AF vert mais AF auto inactif ».
        val cancelMs = AfPolicy.autoCancelMs(manual)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF)
            .apply {
                if (cancelMs == null) disableAutoCancel()
                else setAutoCancelDuration(cancelMs, TimeUnit.MILLISECONDS)
            }
            .build()
        afState = 1
        try {
            val future = cam.cameraControl.startFocusAndMetering(action)
            future.addListener({
                val ok = try { future.get().isFocusSuccessful } catch (_: Exception) { false }
                afState = if (ok) 2 else 3
                android.util.Log.d(
                    "ScantoutCam",
                    "AF ${if (manual) "manuel" else "auto"} ${if (ok) "OK" else "échec"} " +
                        "(autoCancel=${cancelMs?.let { "${it}ms" } ?: "aucun (verrou)"})"
                )
            }, ContextCompat.getMainExecutor(context))
        } catch (_: Exception) { afState = 3 }
        focusPoint = pos
        focusTick++
        lastAfAt.longValue = System.currentTimeMillis()
    }

    /**
     * Tap sur le preview : verrouille la cible OCV sous le doigt, ou la libère si le tap tombe hors
     * de tout quad détecté. La mise au point (AF) reste déclenchée séparément par l'appelant.
     */
    fun docLockTap(viewPos: Offset) {
        val frame = docFrameState.value
        if (frame == null) {
            docAnalyzer.requestUnlock()
            return
        }
        if (rootSize.width <= 0 || rootSize.height <= 0) return
        val p = DocGeometry.unmapFromView(
            Pt(viewPos.x, viewPos.y), frame.width, frame.height,
            rootSize.width.toFloat(), rootSize.height.toFloat()
        ) ?: return
        docAnalyzer.requestLockAt(p.x, p.y)
    }

    fun triggerMainCapture() {
        if (capturing) return
        capturing = true
        val gidAtTrigger = GroupsStore.activeGroupId(context)
        autoScope.launch {
            focusBeforeCapture()
        (context as? android.app.Activity)?.windowManager?.defaultDisplay?.rotation?.let {
            imageCapture.targetRotation = it
        }
        val out = CapturesStore.newCaptureFile(context)
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(out).build(),
            executor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    processCaptured(out, gidAtTrigger)
                    capturing = false
                }
                override fun onError(exc: ImageCaptureException) {
                    capturing = false
                    ContextCompat.getMainExecutor(context).execute {
                        AppToast.post("Échec capture: ${exc.message}")
                    }
                }
            }
        )
        }
    }

    // Auto stab : attente fenêtre stable (gyro), puis N clichés, meilleur gardé
    fun stabCapture(requireFraming: Boolean = false) {
        if (capturing || stabJobRef.get() != null) return
        // Figer le groupe actif MAINTENANT (le déclenchement peut durer plusieurs secondes : attente stab + rafale).
        val gidAtTrigger = GroupsStore.activeGroupId(context)
        android.util.Log.d("ScantoutGroup", "trigger gid=$gidAtTrigger (${GroupsStore.list(context).firstOrNull { it.id == gidAtTrigger }?.name ?: "<racine/inconnu>"})")
        // Politique de capture unifiée (S4) : le maintien ne s'annule PLUS — il capture toujours.
        // Un quad approximé n'est jugé que s'il est FRAIS (< 150 ms) ; une frame périmée ne décide rien.
        if (requireFraming && docMode == Settings.DOC_DETECT_OPENCV) {
            val frame = docFrameState.value
            val fresh = frame != null && frame.postNs != 0L &&
                android.os.SystemClock.elapsedRealtimeNanos() - frame.postNs <= 150_000_000L
            if (fresh && frame?.approx == true) {
                CamHaptics.play(context, CamHaptics.REFUSE)
                AppToast.post("Cadrage incertain — capture quand même")
            } else if (frame == null) {
                AppToast.post("Aucun document détecté — capture centrée")
            } else if (!fresh) {
                AppToast.post("Analyse en retard — capture directe")
            }
        }
        // Flash forcé (ON) : un seul cliché (pas de rafale de flash). Flash auto / torche : la stab fonctionne normalement.
        if (flashStep == 1) {
            capturing = true
            val job = autoScope.launch {
                try {
                    focusBeforeCapture()
                    val f = takePhotoOnce(gidAtTrigger)
                    if (f != null) processCaptured(f, gidAtTrigger) else AppToast.post("Échec capture")
                } finally { capturing = false; stabJobRef.set(null) }
            }
            stabJobRef.set(job)
            return
        }
        if (!Settings.stabAuto(context)) {
            capturing = true
            val job = autoScope.launch {
                try {
                    focusBeforeCapture()
                    val shot = takePhotoOnce(gidAtTrigger)
                    if (shot != null) processCaptured(shot, gidAtTrigger) else AppToast.post("Échec capture")
                } finally { capturing = false; stabJobRef.set(null) }
            }
            stabJobRef.set(job)
            return
        }
        stabilizing = true
        stabQuality = 0f
        stabTotal = if (requireFraming) 3 else 1
        val job = autoScope.launch {
            try {
                captureStabShot(gidAtTrigger, stabTotal)
            } finally {
                stabilizing = false
                stabQuality = 0f
                stabStep = null
                stabJobRef.set(null)
            }
        }
        stabJobRef.set(job)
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

    // --- Économie caméra (t_15e7ed70) : veille de l'écran caméra après inactivité.
    // Inactivité = aucun mouvement capteur + aucune interaction tactile (lastTouch) + aucune
    // capture/stab en cours + aucun document suivi (si la détection doc est active).
    // On ne rajoute AUCUN flux d'analyse : le coût mesuré d'une analyse continue (~1 cœur)
    // dépasserait le gain ; la veille coupe la caméra (unbind) et le réveil rebinde à l'identique.
    val lastActivity = remember { java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis()) }
    fun noteActivity() { lastActivity.set(System.currentTimeMillis()) }

    fun sleepCamera() {
        if (camSleeping) return
        camSleeping = true
        // Couper la session caméra (comme la feuille groupe) : preview + analyse s'arrêtent.
        try { cameraProviderHolder.provider?.unbindAll() } catch (_: Exception) {}
        try { camera?.cameraControl?.enableTorch(false) } catch (_: Exception) {}
        if (flashStep == 3) flashStep = 2
        TorchController.attach(null)
        camera = null
        // État d'analyse remis à zéro : pas de cadre périmé, pas de rafale au réveil.
        docAnalyzer.enabled = false
        mlKitAnalyzer.enabled = false
        docFrameState.value = null
        docLineState.value = emptyList()
        manualAnchored = false
        lineAnchored = false
        docAnalyzer.requestManualClear()
        docAnalyzer.requestLineClear()
        android.util.Log.i("ScantoutEco", "veille caméra (inactivité ${EcoIdle.label(ecoTimeout)})")
    }

    fun wakeCamera() {
        if (!camSleeping) return
        noteActivity()
        // Réarmement de l'analyseur ; le preview est recomposé et rebinde la session une seule fois.
        docAnalyzer.enabled = docMode == Settings.DOC_DETECT_OPENCV
        mlKitAnalyzer.enabled = docMode == Settings.DOC_DETECT_MLKIT
        camSleeping = false
        android.util.Log.i("ScantoutEco", "réveil caméra (mode doc ${docModeName(docMode)})")
    }

    // Capteur de mouvement, enregistré seulement quand l'économie caméra est active.
    // SENSOR_DELAY_UI (~60 ms) suffit : on ne mesure pas la stabilité de prise de vue ici.
    DisposableEffect(ecoOn) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val acc = sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (!ecoOn || sm == null || acc == null) {
            onDispose { }
        } else {
            val listener = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    val v = e.values
                    val mag = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
                    val delta = if (e.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION) mag
                        else kotlin.math.abs(mag - SensorManager.GRAVITY_EARTH)
                    if (EcoIdle.isMotion(delta, null)) noteActivity()
                }
                override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
            }
            sm.registerListener(listener, acc, SensorManager.SENSOR_DELAY_UI)
            // Réveil de la veille par le GYROSCOPE : >= 2 échantillons consécutifs au-delà de
            // 0.8 rad/s (saisir le téléphone, le tourner) → réveil ; filtre le bruit de table.
            val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            var gyroStreak = 0
            val gyroListener = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    if (!camSleepingRef.value) { gyroStreak = 0; return }
                    val v = e.values
                    val mag = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
                    if (mag > 0.8f) {
                        gyroStreak += 1
                        if (gyroStreak >= 2) { gyroStreak = 0; wakeCamera() }
                    } else gyroStreak = 0
                }
                override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
            }
            if (gyro != null) sm.registerListener(gyroListener, gyro, SensorManager.SENSOR_DELAY_UI)
            onDispose {
                sm.unregisterListener(listener)
                if (gyro != null) sm.unregisterListener(gyroListener)
            }
        }
    }

    // Boucle d'inactivité : évaluée 1×/s, jamais pendant une capture ou un menu ouvert.
    LaunchedEffect(ecoOn, ecoTimeout, camSleeping) {
        if (!ecoOn || camSleeping) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(1_000)
            val busy = capturing || stabilizing || holdingShutter || groupPickerOpen || menuOpen ||
                pendingTap.job?.isActive == true
            if (busy) { noteActivity(); continue }
            // Inactivité = ni mouvement capteur (lastActivity) ni toucher (lastTouch).
            // On ne se sert PAS de la présence d'un document : un cadre suivi reste « présent »
            // en permanence (dernier frame mémorisé) et empêcherait toute veille.
            if (EcoIdle.shouldSleep(System.currentTimeMillis(), maxOf(lastActivity.get(), lastTouch.value), ecoTimeout)) {
                sleepCamera()
                return@LaunchedEffect
            }
        }
    }

    // Veille « économie caméra » : on ne compose QUE l'écran de veille — pas de preview, pas
    // d'icônes animées (l'animation AF pulsée redessine sinon à 60 fps et annulerait le gain).
    // Les analyseurs/executor restent composés (déclarés plus haut) : le réveil rebinde, pas de rafale.
    if (camSleeping) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF05070F))
                .clickable { wakeCamera() },
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Bedtime, contentDescription = null,
                    tint = Color(0xFF00E5FF), modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text("Caméra en veille", color = Color(0xFF00E5FF),
                    style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(EcoIdle.sleepHint(ecoTimeout), color = Color(0xCCFFFFFF),
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(20.dp))
                Text("Touchez l'écran ou bougez le téléphone pour réactiver", color = Color(0x99FFFFFF),
                    style = MaterialTheme.typography.labelLarge)
            }
        }
        return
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
                    if (aimMode) {
                        // Mode visée : le glisser déplace le réticule (jamais le cadre), pinch = zoom,
                        // tap = verrouiller le cadre sur la cible visée, double tap = recentrer.
                        var lastAim = down.position
                        var aimPan = Offset.Zero
                        var aimPinch = 0f
                        while (true) {
                            val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                            if (ev.changes.all { it.isConsumed }) break
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                val quick = System.currentTimeMillis() - downTime < 350 &&
                                    aimPan.getDistance() < viewConfiguration.touchSlop
                                if (quick) {
                                    val nowMs = System.currentTimeMillis()
                                    if (nowMs - aimTapAt < DOUBLE_TAP_MS && (down.position - aimTapPos).getDistance() < DOUBLE_TAP_SLOP_PX) {
                                        reticleNorm = Offset(0.5f, 0.44f)
                                        aimTapAt = 0L
                                        CamHaptics.play(context, CamHaptics.TICK)
                                    } else {
                                        aimTapAt = nowMs
                                        aimTapPos = down.position
                                        val w = rootSize.width.toFloat(); val h = rootSize.height.toFloat()
                                        if (docMode != Settings.DOC_DETECT_OPENCV) {
                                            docMode = Settings.DOC_DETECT_OPENCV
                                            Settings.setDocDetectMode(context, Settings.DOC_DETECT_OPENCV)
                                        }
                                        docAnalyzer.requestAutoSelect(reticleNorm.x * w, reticleNorm.y * h, w, h)
                                        CamHaptics.play(context, CamHaptics.TICK)
                                        aimTapTick += 1
                                    }
                                }
                                break
                            }
                            if (pressed.size >= 2) {
                                val d = (pressed[0].position - pressed[1].position).getDistance()
                                if (aimPinch > 0f && d > 0f) {
                                    val cam = camera
                                    if (cam != null) {
                                        val maxZoom = cam.cameraInfo.zoomState.value?.maxZoomRatio ?: 5f
                                        zoomRatio = (zoomRatio * (d / aimPinch)).coerceIn(1f, maxZoom)
                                        cam.cameraControl.setZoomRatio(zoomRatio)
                                    }
                                }
                                aimPinch = d
                                pressed.forEach { it.consume() }
                                continue
                            }
                            aimPinch = 0f
                            val ch = pressed[0]
                            val delta = ch.position - lastAim
                            lastAim = ch.position
                            aimPan += delta
                            if (aimPan.getDistance() > viewConfiguration.touchSlop) {
                                val w = rootSize.width.toFloat(); val h = rootSize.height.toFloat()
                                if (w > 0f && h > 0f) {
                                    reticleNorm = Offset(
                                        (reticleNorm.x + delta.x / w).coerceIn(0.05f, 0.95f),
                                        (reticleNorm.y + delta.y / h).coerceIn(0.05f, 0.95f)
                                    )
                                }
                            }
                            ch.consume()
                        }
                        return@awaitEachGesture
                    }
                    var totalPan = Offset.Zero
                    var last = down.position
                    var prevSpread = 0f
                    var pinching = false
                    // Saisie tactile du cadre OCV : poignée de coin LIBRE (les 3 autres coins restent fixes,
                    // aimantation filets/traits) ou glisser à 1 doigt dans le cadre (translation). Pinch reste = zoom caméra.
                    val grabQuad = drawnQuad.value
                    val handleR = 26f * uiDensity
                    var grabMode = 0 // 0 aucun, 1 translation, 2 poignée de coin
                    var grabCorner = -1
                    if (grabQuad != null) {
                        for (i in 0 until 4) {
                            if ((down.position - Offset(grabQuad[i].x, grabQuad[i].y)).getDistance() <= handleR) {
                                grabMode = 2; grabCorner = i; break
                            }
                        }
                        if (grabMode == 0 &&
                            DocGeometry.pointInPolygon(Pt(down.position.x, down.position.y), grabQuad)
                        ) grabMode = 1
                    }
                    val commitHold = {
                        docAnalyzer.requestDragProbe(0f, 0f, false)
                        docCandidate.value = null
                        val q = heldQuad
                        if (q != null) {
                            docAnalyzer.requestSetManualQuad(q, rootSize.width.toFloat(), rootSize.height.toFloat())
                            manualAnchored = true
                            manualAckBase = manualAck     // référence pour l'ack du quad qu'on vient de poser
                            pendingManualCommit = true   // heldQuad libéré quand le détecteur a appliqué le quad
                        }
                    }
                    // APPUI LONG (≈450 ms, doigt immobile) — 3 intentions, dans cet ordre :
                    //  1. un contour est ancré → le libérer (retour détection auto) ;
                    //  2. le doigt est sur le cadre AFFICHÉ → gel/dégel de l'overlay (P5.1) ;
                    //  3. ailleurs → AUTO-SÉLECTION sous le doigt (ex-double tap : plus grand
                    //     candidat sous le doigt, sinon ancrage d'un trait droit, sinon toast).
                    // Le geste est annulé dès qu'on pince (2 doigts = zoom) ou qu'on dépasse le
                    // touchSlop (glisser = repositionner le cadre). Le double tap ne fait plus
                    // d'auto-sélection : il recentre le cadre flottant (avenant Ric 23:59).
                    var longPressFired = false
                    val longPressHit = grabQuad != null && OverlayGesture.hitsQuad(
                        grabQuad, down.position.x, down.position.y, uiDensity
                    )
                    while (true) {
                        // Doigt immobile : aucun PointerEvent n'arrive. On borne donc l'attente par
                        // l'échéance du long press, seule façon de déclencher sans mouvement.
                        val left = if (!longPressFired && !pinching &&
                            totalPan.getDistance() <= viewConfiguration.touchSlop
                        ) OverlayGesture.LONG_PRESS_MS - (System.currentTimeMillis() - downTime) else -1L
                        val ev = if (left > 0L) {
                            withTimeoutOrNull(left) {
                                awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                            }
                        } else awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                        if (ev == null) {
                            // Échéance atteinte, doigt immobile : appui long consommé.
                            longPressFired = true
                            grabMode = 0
                            pendingTap.job?.cancel()
                            when {
                                manualAnchored -> {
                                    docAnalyzer.requestManualClear()
                                    manualAnchored = false
                                    AppToast.post("Contour effacé")
                                }
                                longPressHit -> {
                                    overlayFrozen = !overlayFrozen
                                    CamHaptics.play(context, CamHaptics.TICK)
                                    AppToast.post(
                                        if (overlayFrozen) "Cadre gelé — appui long pour dégeler" else "Cadre dégelé"
                                    )
                                }
                                else -> {
                                    // Auto-sélection : la détection OCV est nécessaire pour trouver
                                    // les candidats sous le doigt (même bascule qu'avant).
                                    if (docMode != Settings.DOC_DETECT_OPENCV) {
                                        docMode = Settings.DOC_DETECT_OPENCV
                                        Settings.setDocDetectMode(context, Settings.DOC_DETECT_OPENCV)
                                    }
                                    docAnalyzer.requestAutoSelect(down.position.x, down.position.y, rootSize.width.toFloat(), rootSize.height.toFloat())
                                    CamHaptics.play(context, CamHaptics.TICK)
                                }
                            }
                            continue
                        }
                        if (ev.changes.all { it.isConsumed }) break  // un enfant (boutons/vignette…) gère
                        val pressed = ev.changes.filter { it.pressed }
                        if (pressed.isEmpty()) {
                            docAnalyzer.requestDragProbe(0f, 0f, false)
                            docCandidate.value = null
                            commitHold()
                            // P5.1 : un appui long n'est jamais un tap — sinon le gel déclencherait
                            // aussi AF + verrou OCV au relâchement (S1 : un geste = une intention).
                            if (!pinching && !longPressFired && totalPan.getDistance() < viewConfiguration.touchSlop &&
                                System.currentTimeMillis() - downTime < 300) {
                                val nowTap = System.currentTimeMillis()
                                val isDoubleTap = nowTap - lastTapAt < DOUBLE_TAP_MS &&
                                    (down.position - lastTapPos).getDistance() < DOUBLE_TAP_SLOP_PX
                                if (isDoubleTap) {
                                    // 2e tap : le tap simple du 1er tap ne doit pas partir.
                                    pendingTap.job?.cancel()
                                    // AVENANT Ric (23:59) : le double tap RECENTRE le cadre flottant
                                    // (offset → 0, ressort amorti ~200 ms). Il ne fait plus
                                    // l'auto-sélection d'objet/ancrage de trait : celle-ci est passée
                                    // sur l'APPUI LONG (même geste que le gel/dégel, voir plus haut).
                                    floatingFrame.recenter()
                                    CamHaptics.play(context, CamHaptics.TICK)
                                    lastTapAt = 0L
                                } else {
                                    // S1 — un geste = une intention : le tap simple (AF + verrou OCV) ne
                                    // part qu'à l'expiration de la fenêtre double tap. Avant, chaque
                                    // double tap déclenchait AF + verrou/déverrou avant l'ancrage.
                                    lastTapAt = nowTap
                                    lastTapPos = down.position
                                    pendingTap.job?.cancel()
                                    pendingTap.job = tapScope.launch {
                                        kotlinx.coroutines.delay(DOUBLE_TAP_MS)
                                        if (focusMode == "spot" && tapFocusOn) focusAtPoint(down.position, manual = false)
                                        // Verrou de cible OCV : indépendant du réglage AF (le tap garde les deux rôles).
                                        if (!manualAnchored && docMode == Settings.DOC_DETECT_OPENCV) docLockTap(down.position)
                                    }
                                }
                            }
                            break
                        }
                        if (pressed.size >= 2) {
                            commitHold() // 2 doigts = zoom caméra : on fige le cadre tenu avant de pincer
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
                            if (grabMode != 0 && grabQuad != null && totalPan.getDistance() > viewConfiguration.touchSlop) {
                                if (!frameToastShown) {
                                    AppToast.post("Cadre ancré — glissez pour repositionner")
                                    frameToastShown = true
                                }
                                heldQuad = if (grabMode == 1) {
                                    docAnalyzer?.requestDragProbe(rootSize.width.toFloat(), rootSize.height.toFloat(), true)
                                    val d = ch.position - down.position
                                    val moved = grabQuad.map { Pt(it.x + d.x, it.y + d.y) }
                                    val (sdx, sdy) = candidateAxisSnap(moved, docCandidate.value, 18f * uiDensity)
                                    moved.map { Pt(it.x + sdx, it.y + sdy) }
                                } else {
                                    // Coin LIBRE : seul le coin saisi bouge, les 3 autres restent en place ;
                                    // aimantation sur les filets/traits détectés et sur le meilleur candidat.
                                    docAnalyzer?.requestDragProbe(rootSize.width.toFloat(), rootSize.height.toFloat(), true)
                                    val d = ch.position - down.position
                                    val raw = Pt(grabQuad[grabCorner].x + d.x, grabQuad[grabCorner].y + d.y)
                                    val snapped = snapCorner(raw, rootSize, docLineState.value, docGuideState.value, docCandidate.value, 18f * uiDensity)
                                    grabQuad.mapIndexed { i, p -> if (i == grabCorner) snapped else p }
                                }
                            }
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
                    cameraProviderHolder.provider = provider
                    // Écran déjà quitté quand le provider a fini de s'initialiser : on referme.
                    // Sans cette garde, la caméra s'ouvre derrière l'écran suivant et y reste.
                    if (!screenAlive.get()) {
                        try { provider.unbindAll() } catch (_: Throwable) {}
                        return@addListener
                    }
                    logVideoStabilizationModesOnce(ctx)
                    val previewBuilder = Preview.Builder()
                        .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_16_9)
                    // Stabilisation de l'aperçu explicitement DÉSACTIVÉE et prouvée : elle recadre
                    // et décale les pixels affichés par rapport aux frames d'analyse, ce qui
                    // décollerait l'overlay du document. On ne se contente pas de ne rien demander
                    // (défaut) : on l'affirme, et on journalise les modes réellement disponibles au
                    // premier bind (logVideoStabilizationModesOnce).
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        try {
                            previewBuilder.setPreviewStabilizationEnabled(false)
                        } catch (t: Throwable) {
                            android.util.Log.w("ScantoutCam", "setPreviewStabilizationEnabled indisponible : ${t.message}")
                        }
                    }
                    val preview = previewBuilder.build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    // Lie la session avec ou sans le flux d'analyse document selon le toggle.
                    // Rebinder (bascule du toggle) rouvre la caméra : on restaure le zoom courant.
                    val bindSession: (Boolean) -> Unit = { withDoc ->
                        try {
                            provider.unbindAll()
                            camera = if (withDoc) {
                                try {
                                    provider.bindToLifecycle(ctx as androidx.lifecycle.LifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture, imageAnalysis)
                                } catch (e1: Exception) {
                                    android.util.Log.w("ScantoutCam", "bind avec analyse refusé, retry sans analyse", e1)
                                    provider.unbindAll()
                                    provider.bindToLifecycle(ctx as androidx.lifecycle.LifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
                                }
                            } else {
                                provider.bindToLifecycle(ctx as androidx.lifecycle.LifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
                            }
                            TorchController.attach(camera?.cameraControl)
                            if (zoomRatio != 1f) camera?.cameraControl?.setZoomRatio(zoomRatio)
                        } catch (e: Exception) {
                            AppToast.post("Caméra indisponible: ${e.message}")
                        }
                    }
                    sessionRebind.bind = bindSession
                    bindSession(docNeedsFrames)
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            },
            // La vue de préview est libérée (bascule de mode de mise au point) : on coupe le flux
            // ici aussi, sinon l'ancien bind survivrait au nouveau.
            onRelease = {
                try { cameraProviderHolder.provider?.unbindAll() } catch (_: Throwable) {}
            },
        )
        } // key(focusMode)

        // Grille de cadrage : tiers + diagonales, par-dessus le preview, sous le niveau
        if (gridOn) {
            androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                val c = Color(0x40FFFFFF) // alpha 0.25
                val w = size.width
                val h = size.height
                val thin = 1.dp.toPx()
                // Lignes de tiers
                drawLine(c, androidx.compose.ui.geometry.Offset(w / 3f, 0f), androidx.compose.ui.geometry.Offset(w / 3f, h), strokeWidth = thin)
                drawLine(c, androidx.compose.ui.geometry.Offset(2f * w / 3f, 0f), androidx.compose.ui.geometry.Offset(2f * w / 3f, h), strokeWidth = thin)
                drawLine(c, androidx.compose.ui.geometry.Offset(0f, h / 3f), androidx.compose.ui.geometry.Offset(w, h / 3f), strokeWidth = thin)
                drawLine(c, androidx.compose.ui.geometry.Offset(0f, 2f * h / 3f), androidx.compose.ui.geometry.Offset(w, 2f * h / 3f), strokeWidth = thin)
                // Diagonales (plus fines)
                drawLine(c, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(w, h), strokeWidth = thin * 0.8f)
                drawLine(c, androidx.compose.ui.geometry.Offset(w, 0f), androidx.compose.ui.geometry.Offset(0f, h), strokeWidth = thin * 0.8f)
            }
        }

        // Détection document : quad projeté dans la vue (cyan = détecté, vert = aligné).
        // Isolé dans son propre composable : seul lui se recompose à chaque frame analysée.
        // Suit l'état du suivi manuel : verrouillé → ancré (pastilles masquées) ; perte → reset auto
        LaunchedEffect(docFrameState.value) {
            val f = docFrameState.value
            if (f != null && f.manual && f.lockState == com.ric.scantoutv5.DocLockState.LOCKED && !f.approx && !manualAnchored) {
                manualAnchored = true
            } else if (f == null && manualAnchored) {
                manualAnchored = false // suivi perdu (toast déjà émis par l'analyseur)
            }
        }
        // Trait ancré : miroir de l'état de l'analyseur (perte/abandon → toast déjà émis).
        LaunchedEffect(docLineState.value) {
            lineAnchored = docLineState.value.isNotEmpty()
        }
        // Décrochage sur mouvement brusque (S2) : un à-coup (> 4,5 rad/s ≈ 258 °/s) libère TOUT
        // (verrou, contour ancré, traits) en silence — l'overlay qui part est le feedback.
        // 3 rad/s (172 °/s) était atteint en ré-aimant normalement ; plus de toast « accroche perdue ».
        DisposableEffect(Unit) {
            // Gyro : consommateur du flux unique ImuSource (P1.1) — plus d'abonnement dédié.
            val imu = ImuSource.get(context)
            var lastUnlock = 0L
            val consumer: (Long, Float, Float, Float) -> Unit = { _, wx, wy, wz ->
                val mag = sqrt(wx * wx + wy * wy + wz * wz)
                // Même flux, second usage : suspension du balayage Canny en rotation rapide
                // (1,5 rad/s pendant 300 ms) — aucun abonnement gyro supplémentaire.
                docAnalyzer.updateMotion(wx, wy, wz)
                if (mag > 4.5f) {
                    val now = System.currentTimeMillis()
                    if (now - lastUnlock > 1500L) {
                        lastUnlock = now
                        docAnalyzer.requestUnlock()
                    }
                }
            }
            if (imu.available) imu.addListener(consumer)
            onDispose { imu.removeListener(consumer) }
        }
        // Niveau : ligne d'horizon (vert quand horizontal, masquée téléphone à plat)
        var horizonTilt by remember { mutableStateOf(Float.NaN) }
        // Mode « à plat » : écart au plan horizontal en degrés + direction (x, y) normalisée dans le repère écran
        var flatTilt by remember { mutableStateOf(Float.NaN) }
        var flatVecX by remember { mutableFloatStateOf(0f) }
        var flatVecY by remember { mutableFloatStateOf(0f) }
        // Angle vertical du téléphone (0° = téléphone droit, 90° = à plat), adapté à l'orientation écran
        var verticalTilt by remember { mutableStateOf(Float.NaN) }
        // null = téléphone à plat, ligne masquée ; sinon dans le seuil (≤ 1,5°) ou non
        var niveauLevel by remember { mutableStateOf<Boolean?>(null) }
        DocOverlay(docNeedsFrames, docFrameState, overlayResetTick, niveauLevel == true, rigidPrior = overlayRigid, heldQuadState = rememberUpdatedState(heldQuad), drawnQuad = drawnQuad, frozen = overlayFrozen, analyzer = docAnalyzer, floating = floatingFrame, magnetState = docMagnetState, guideState = docGuideState, alignedState = guideAlignedState, simple = true)
        // Réticule de visée (mode « visée ») : déplaçable, tap = verrouiller sur la cible.
        if (aimMode) {
            androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                val c = androidx.compose.ui.geometry.Offset(reticleNorm.x * size.width, reticleNorm.y * size.height)
                val r = 30.dp.toPx()
                val ext = r + 12.dp.toPx()
                val inner = r * 0.35f
                val cyan = Color(0xFF00E5FF)
                val w = 2.5.dp.toPx()
                drawCircle(Color.Black.copy(alpha = 0.55f), radius = r, center = c,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = w + 2.5.dp.toPx()))
                drawCircle(cyan, radius = r, center = c,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = w))
                drawLine(cyan, Offset(c.x - ext, c.y), Offset(c.x - inner, c.y), strokeWidth = w)
                drawLine(cyan, Offset(c.x + inner, c.y), Offset(c.x + ext, c.y), strokeWidth = w)
                drawLine(cyan, Offset(c.x, c.y - ext), Offset(c.x, c.y - inner), strokeWidth = w)
                drawLine(cyan, Offset(c.x, c.y + inner), Offset(c.x, c.y + ext), strokeWidth = w)
                drawCircle(cyan, radius = 2.2.dp.toPx(), center = c)
                val pulse = aimPulse.value
                if (pulse > 0.01f) {
                    drawCircle(Color.White.copy(alpha = pulse * 0.85f),
                        radius = (30 + (1f - pulse) * 36f).dp.toPx(), center = c,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
                }
            }
        }
        // Guides magnétiques : filets H/V aimantés, sous l'overlay du quad (l'analyseur les efface
        // dès qu'un quad est détecté ; ce canal ne touche ni au verrou ni au scoring).
        GuideOverlay(docGuideState, guideAlignedState)
        // Un changement de moteur de détection (OFF → OCV → ML Kit) remet le gel à zéro : sinon on
        // rouvrirait l'overlay déjà gelé, sans raison visible pour l'utilisateur.
        LaunchedEffect(docMode) { overlayFrozen = false }
        // Trait ancré : surlignage au-dessus du cadre OCV (ambre), visible même sans quad.
        LineAnchorOverlay(docLineState, niveauLevel)
        DisposableEffect(Unit) {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val grav = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            var displayRotation = 0
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
            val dispListener = object : android.hardware.display.DisplayManager.DisplayListener {
                override fun onDisplayAdded(id: Int) {}
                override fun onDisplayRemoved(id: Int) {}
                override fun onDisplayChanged(id: Int) { displayRotation = dm?.getDisplay(id)?.rotation ?: displayRotation }
            }
            dm?.registerDisplayListener(dispListener, null)
            displayRotation = dm?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.rotation ?: 0
            var zeroLock = true
            var flatWasLevel = false
            var lastNs = 0L
            val listener = object : SensorEventListener {
                var smooth = Float.NaN
                // Avenant 3 : reset d'orientation du cadre flottant. L'axe dominant de la gravité
                // projetée change (portrait ↔ paysage, franchissement de 45°) ⇒ recentrage par le
                // MÊME chemin que le double tap (ressort amorti). Aucun effet sur rotationDegrees,
                // le mapping FILL_CENTER ni la calibration gyro : c'est un simple offset → 0.
                val axisReset = OrientationAxisReset()
                override fun onSensorChanged(e: SensorEvent) {
                    val gx = e.values[0]; val gy = e.values[1]; val gz = e.values[2]
                    if (axisReset.update(gx, gy, android.os.SystemClock.elapsedRealtime())) {
                        floatingFrame.recenter()
                    }
                    // Tout le niveau (axes écran, angle, bulle, écart) vient d'un calcul pur et
                    // testé : c'est là que se logent les inversions de sens, invisibles à l'œil.
                    val niveau = HorizonLevel.mesure(gx, gy, gz, displayRotation)
                    if (niveau.aPlat) {
                        // Téléphone à plat : plus d'horizon, la bulle prend le relais.
                        flatTilt = niveau.ecartDeg
                        flatVecX = niveau.bulleX
                        flatVecY = niveau.bulleY
                        smooth = Float.NaN
                        lastNs = 0L
                        horizonTilt = Float.NaN
                        // P5.2 : téléphone à plat ⇒ aucun angle d'horizon ⇒ jamais « droit ».
                        rightIndicator.reset()
                        droitOn = false
                        niveauLevel = if (niveauLevel == true) niveau.ecartDeg < FLAT_RELEASE_DEG else niveau.ecartDeg < FLAT_LOCK_DEG
                        // haptique à l'entrée dans le verrouillage à plat
                        if (niveau.ecartDeg < FLAT_LOCK_DEG && !flatWasLevel) {
                            flatWasLevel = true
                            CamHaptics.play(context, CamHaptics.ALIGNED)
                        } else if (niveau.ecartDeg > FLAT_RELEASE_DEG) {
                            flatWasLevel = false
                        }
                        return
                    }
                    flatTilt = Float.NaN
                    flatWasLevel = false
                    // Lissage à constante de temps : à 1 % par événement et 50 Hz, la ligne mettait
                    // plus de deux secondes à rattraper l'inclinaison réelle.
                    val dt = if (lastNs == 0L) 20f else ((e.timestamp - lastNs) / 1_000_000f).coerceIn(1f, 200f)
                    lastNs = e.timestamp
                    smooth = HorizonLevel.lisser(smooth, niveau.angleDeg, dt)
                    // Affichage : angle de l'horizon réel, arrondi au demi-degré ; plus de courbe
                    // « magnétique » qui tassait la valeur (10° réels affichés 8,5°).
                    val deg7raw = smooth
                    // Zone magnétique : accroche autour de 0° (hystérésis 2,5°/4° pour l'haptique)
                    if (zeroLock) { if (kotlin.math.abs(deg7raw) > 4.0f) zeroLock = false } else if (kotlin.math.abs(deg7raw) < 2.5f) zeroLock = true
                    horizonTilt = Math.toRadians(HorizonLevel.arrondi(deg7raw).toDouble()).toFloat()
                    niveauLevel = zeroLock
                    // P5.2 — indicateur « droit » : hystérésis 1° / 2° + maintien 200 ms sur l'angle
                    // RÉEL (non arrondi) — un frémissement ou un passage transitoire de la
                    // verticale ne peut donc pas afficher « DROIT » à tort.
                    droitOn = rightIndicator.update(kotlin.math.abs(deg7raw), System.currentTimeMillis())
                    verticalTilt = niveau.verticalDeg
                }
                override fun onAccuracyChanged(s: Sensor?, a: Int) {}
            }
            if (grav != null) sm?.registerListener(listener, grav, SensorManager.SENSOR_DELAY_GAME)
            onDispose {
                sm?.unregisterListener(listener)
                dm?.unregisterDisplayListener(dispListener)
            }
        }
        // Haptique : un coup court par passage depuis hors-0 vers ≈0 (≤ 0,5°, jamais en boucle)
        var prevNiveauLevel by remember { mutableStateOf<Boolean?>(null) }
        LaunchedEffect(niveauLevel) {
            val cur = niveauLevel
            val crossed = cur == true && prevNiveauLevel == false
            prevNiveauLevel = cur
            if (crossed && niveauOn && Settings.hapticsEnabled(context)) {
                CamHaptics.play(context, CamHaptics.ALIGNED)
            }
        }
        if (niveauOn && !horizonTilt.isNaN()) {
            val tilt = horizonTilt
            val deg = Math.toDegrees(tilt.toDouble()).toFloat()
            // Couleur de la ligne : pendant une stab, dégradé rouge -> jaune -> vert selon la stabilité
            val lineColor = if (stabilizing) {
                val q = stabQuality.coerceIn(0f, 1f)
                if (q < 0.5f) androidx.compose.ui.graphics.lerp(Color(0xFFFF5252), Color(0xFFFFD54A), q / 0.5f)
                else androidx.compose.ui.graphics.lerp(Color(0xFFFFD54A), Color(0xFF00E676), (q - 0.5f) / 0.5f)
            } else if (stabStep != null) Color(0xFF00E676)
            else if (niveauLevel == true) Color(0xFF00E676) else Color(0xCCFFFFFF)
            // Type « Horizon » : grande ligne d'horizon pivotant autour du centre (pas de geste : le niveau ne se désactive plus au doigt, uniquement via le bouton).
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(NIVEAU_TOUCH_H)
            ) {
                androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val cy = h / 2f
                    val over = w * (NIVEAU_HORIZON_OVERSCAN / 100f)
                    rotate(degrees = deg, pivot = androidx.compose.ui.geometry.Offset(w / 2f, cy)) {
                        drawLine(
                            color = lineColor,
                            start = androidx.compose.ui.geometry.Offset(-over, cy),
                            end = androidx.compose.ui.geometry.Offset(w + over, cy),
                            strokeWidth = 3.dp.toPx(),
                            cap = androidx.compose.ui.graphics.StrokeCap.Round
                        )
                        val tick = 14.dp.toPx()
                        drawLine(lineColor, androidx.compose.ui.geometry.Offset(-tick / 2f, cy - tick / 2f), androidx.compose.ui.geometry.Offset(-tick / 2f, cy + tick / 2f), strokeWidth = 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                        drawLine(lineColor, androidx.compose.ui.geometry.Offset(w + tick / 2f, cy - tick / 2f), androidx.compose.ui.geometry.Offset(w + tick / 2f, cy + tick / 2f), strokeWidth = 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                }
            }
        }

        if (niveauOn && !flatTilt.isNaN()) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(NIVEAU_FLAT_BOX)
            ) {
                val locked = niveauLevel == true
                val bubbleColor = if (locked) Color(0xFF00E676) else Color(0xCCFFFFFF)
                androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2f
                    val stroke = 3.dp.toPx()
                    val ring = Color(0x99FFFFFF)
                    drawCircle(ring, radius = r * 0.92f, center = center, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
                    drawCircle(ring, radius = r * 0.58f, center = center, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
                    drawCircle(ring.copy(alpha = 0.45f), radius = r * 0.26f, center = center, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
                    // réticule central
                    val tick = r * 0.10f
                    drawLine(ring, androidx.compose.ui.geometry.Offset(center.x - tick, center.y), androidx.compose.ui.geometry.Offset(center.x + tick, center.y), strokeWidth = stroke)
                    drawLine(ring, androidx.compose.ui.geometry.Offset(center.x, center.y - tick), androidx.compose.ui.geometry.Offset(center.x, center.y + tick), strokeWidth = stroke)
                    // bulle : décalée à l'opposé de la gravité projetée, plafonnée au rayon utile
                    var ox = flatVecX * r * 4.5f
                    var oy = flatVecY * r * 4.5f
                    val maxOff = r * 0.74f
                    val len = kotlin.math.hypot(ox, oy)
                    if (len > maxOff) { ox = ox / len * maxOff; oy = oy / len * maxOff }
                    drawCircle(bubbleColor, radius = r * 0.24f, center = androidx.compose.ui.geometry.Offset(center.x + ox, center.y + oy))
                }
            }
        }

        // Les deux mesures vivent sur le bord gauche, en pilules : au centre elles masquaient
        // justement la zone qu'on cherche à cadrer.
        if (niveauOn) {
            NiveauPanneau(
                angleDeg = if (horizonTilt.isNaN()) Float.NaN else Math.toDegrees(horizonTilt.toDouble()).toFloat(),
                ecartDeg = flatTilt,
                verticalDeg = verticalTilt,
                droit = niveauLevel == true,
                modifier = Modifier.align(Alignment.CenterStart),
            )
        }

        // Détection doc : indication discrète quand un mode est actif, préfixée par le moteur
        // (OCV = contour papier OpenCV, ML Kit = union des boîtes de texte).
        // L'icône ticket NDF est accrochée à ce même état : elle n'existe que si le mode NDF est
        // actif et suit le cadre OCV (verte quand le cadre est VERROUILLÉ et non approximé).
        // Une seule pile en haut au centre : le chip de detection et l'indicateur « droit » se
        // superposaient au meme pixel des que le niveau etait actif (meme offset 100.dp), et le
        // fond translucide de l'un rendait le texte de l'autre illisible.
        val docChipVisible = docMode != Settings.DOC_DETECT_OFF && (overlayFrozen || lineAnchored)
        // L'aplomb se mesure dans la POSTURE, pas dans une seule grandeur : ecran face a soi, c'est
        // le roulis de l'horizon qui compte ; ecran tourne vers le sol (document pose, plaque), le
        // roulis ne veut plus rien dire et c'est l'ecart au plan qui decide de la perspective.
        // Le badge ne lisait que l'horizon : il affichait « 80,0° » (roulis) face a un document
        // pose, et rien du tout quand le telephone etait vraiment a plat.
        val badgePlat = !verticalTilt.isNaN() && verticalTilt > 55f
        val badgeDeg = when {
            verticalTilt.isNaN() -> Float.NaN
            badgePlat -> 90f - verticalTilt
            horizonTilt.isNaN() -> Float.NaN
            else -> Math.toDegrees(horizonTilt.toDouble()).toFloat()
        }
        // « DROIT » n'a de sens qu'en posture face a soi (roulis tenu) ; a plat, l'aplomb du cadre
        // est assure par le redressement, donc le chip donne la valeur sans promettre un verdict.
        val badgeDroit = !badgePlat && droitOn
        if (docChipVisible || (levelBadgeOn && !badgeDeg.isNaN())) {
          Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(4.dp),
              modifier = Modifier
                  .align(Alignment.TopCenter)
                  .padding(top = if (niveauOn) 100.dp else 60.dp),
          ) {
            val docTag = if (docMode == Settings.DOC_DETECT_MLKIT) "ML Kit" else "OCV"
            val docFrameNow = docFrameState.value
            val docLocked = docFrameNow?.lockState == DocLockState.LOCKED
            val docCible = docLocked && docFrameNow?.approx == false
            val (docLabel, docFg, docBg) = when {
                // P5.1 — cadre gelé : état PRIORITAIRE (l'overlay ne suit plus la mesure ; afficher
                // « Document / Recherche » mentirait sur ce que l'utilisateur voit).
                overlayFrozen -> Triple("Cadre gelé ($docTag)", Color(0xFFFFC400), Color(0x9905070F))
                // Trait ancré : état prioritaire (le cadre est aimanté sur ce trait).
                lineAnchored -> Triple(
                    if (docLineState.value.size > 1) "Traits ancrés ×${docLineState.value.size} ($docTag)"
                    else if (docLineState.value.firstOrNull()?.axis == true) "Trait ancré · axe ($docTag)" else "Trait ancré ($docTag)",
                    Color(0xFFFFC400), Color(0x6605070F)
                )
                docFrameNow == null -> Triple("Recherche ($docTag)", Color(0xFFECEFF8), Color(0x6605070F))
                // Quad approximé : jamais l'état vert « aligné » (ce n'est pas une cible fiable).
                docFrameNow.approx -> Triple("Forme approx. ($docTag)", Color(0xFFFF9800), Color(0x6605070F))
                else -> Triple("Document ($docTag)", Color(0xFF00E5FF), Color(0x6605070F))
            }
            if (docChipVisible) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .background(docBg, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                // Cible verrouillée : petit cadenas « bac à sable » dessiné en Canvas (aucun drawable).
                if (docMode != Settings.DOC_DETECT_OFF) {
                    if (docLocked) {
                        LockGlyph(color = docFg, modifier = Modifier.size(10.dp))
                        Spacer(Modifier.size(4.dp))
                    }
                    Text(text = docLabel, color = docFg, style = MaterialTheme.typography.labelSmall)
                }
                // L'indicateur « droit » n'est plus ici : il vit dans son propre chip, juste en dessous.
            }
            }
            // Indicateur « droit » : chip compact, sous le chip de detection s'il est present.
            // « DROIT » n'apparait que sur un aplomb tenu (hysteresis 1°/2° + 200 ms en vertical) ;
            // sinon la valeur brute, pour voir de quel cote on penche.
            if (levelBadgeOn && !badgeDeg.isNaN()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(Color(0x6605070F), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (badgeDroit) "DROIT" else String.format(java.util.Locale.FRANCE, "%.1f°", kotlin.math.abs(badgeDeg)),
                        color = if (badgeDroit) Color(0xFF00E676) else Color(0xFF9EA7B8),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                    )
                }
            }
          }
        }

        // Alignement document : UNE impulsion haptique à la transition non-aligné → aligné
        // (état mémorisé, pas de re-déclenchement tant qu'on reste aligné).
        // derivedStateOf : le parent n'est invalidé que quand le booléen change, pas à chaque frame.
        val docAligned by remember { derivedStateOf {
            val f = docFrameState.value
            docMode != Settings.DOC_DETECT_OFF && f?.aligned == true && !f.approx
        } }
        var prevDocAligned by remember { mutableStateOf(false) }
        LaunchedEffect(docAligned) {
            if (docAligned && !prevDocAligned) {
                CamHaptics.play(context, CamHaptics.ALIGNED)
            }
            prevDocAligned = docAligned
        }
        // AF auto : muet pendant la recherche — se déclenche seulement quand OCV a VÉROUILLÉ
        // une cible (lockState LOCKED), une fois par acquisition.
        val docFramed by remember { derivedStateOf {
            docMode != Settings.DOC_DETECT_OFF &&
                docFrameState.value?.lockState == com.ric.scantoutv5.DocLockState.LOCKED
        } }
        var prevDocFramed by remember { mutableStateOf(false) }
        LaunchedEffect(docFramed) {
            if (docFramed && !prevDocFramed) {
                val frame = docFrameState.value
                if (frame != null && rootSize.width > 0 && rootSize.height > 0) {
                    val mapped = DocGeometry.mapToView(frame.quad, frame.width, frame.height, rootSize.width.toFloat(), rootSize.height.toFloat())
                    if (mapped.size == 4) {
                        val sharp = frame.sharpness
                        if (manualFocusAt.longValue > 0L) {
                            android.util.Log.d("ScantoutDoc", "auto-af sauté : focus manuel actif")
                        } else if (!sharp.isNaN() && sharp >= AF_SHARP_SKIP) {
                            android.util.Log.d("ScantoutDoc", "auto-af sauté : image nette (sharpness=$sharp)")
                        } else {
                            val cx = mapped.sumOf { it.x.toDouble() }.toFloat() / mapped.size
                            val cy = mapped.sumOf { it.y.toDouble() }.toFloat() / mapped.size
                            android.util.Log.d("ScantoutDoc", "auto-af (approx=${frame.approx}, sharpness=${frame.sharpness})")
                            focusAtPoint(Offset(cx, cy), manual = false)
                            AppToast.post("Mise au point sur le document…")
                        }
                    }
                }
            }
            prevDocFramed = docFramed
        }
        // Sélecteur de groupe (haut gauche) + badge traitement de fond
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopStart)
                .padding(start = 8.dp, end = 8.dp, top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
        Box {
            TextButton(
                onClick = { groups = GroupsStore.list(context); groupPickerOpen = true },
                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF00E5FF)),
                modifier = Modifier.background(Color(0x8805070F), androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
            ) {
                Icon(Icons.Default.Folder, contentDescription = "Groupe actif", modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(activeGroup?.name ?: "SANS GROUPE", maxLines = 1,
                    color = if (activeGroup == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (activeGroup == null) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal)
            }
        }
        Spacer(Modifier.size(8.dp))
        BackgroundWorkBadge()
        Spacer(Modifier.weight(1f))
        }

        // Panneau options caméra + détection doc + flash : déplaçable (glisser pour repositionner), position persistée
        if (rootSize.width > 0 && rootSize.height > 0) {
            val maxX = (rootSize.width - optsPanelSize.width).coerceAtLeast(1).toFloat()
            val maxY = (rootSize.height - optsPanelSize.height).coerceAtLeast(1).toFloat()
            Box(
                modifier = Modifier
                    .offset { IntOffset((optsPanelPos.first * maxX).roundToInt(), (optsPanelPos.second * maxY).roundToInt()) }
                    .onGloballyPositioned { optsPanelSize = it.size }
                    .pointerInput(rootSize, optsPanelSize) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var dragging = false
                            var total = androidx.compose.ui.geometry.Offset.Zero
                            var last = down.position
                            var cur = optsPanelPos
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                val delta = ch.position - last
                                last = ch.position
                                total += delta
                                if (!dragging && total.getDistance() > viewConfiguration.touchSlop) dragging = true
                                if (dragging) {
                                    ch.consume()
                                    val nx = ((cur.first * maxX + delta.x) / maxX).coerceIn(0f, 1f)
                                    val ny = ((cur.second * maxY + delta.y) / maxY).coerceIn(0f, 1f)
                                    cur = nx to ny
                                    optsPanelPos = cur
                                }
                            }
                            if (dragging) Settings.setOptionsPanelPos(context, cur.first, cur.second)
                        }
                    }
                    .background(Color(0x6605070F), androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                    .padding(horizontal = 2.dp, vertical = 4.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // ── P1/P2 (déc. 2026, décision Ric) — 4 icônes au lieu de 6.
                    // tap = action directe · APPUI LONG = feuille de réglages de la fonction.
                    // Les toggles niveau / droit / stabilisation ont quitté la barre (feuille Cadrage).
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .combinedClickable(
                                // Trois positions, pas deux : grille seule, niveau seul, rien. Le
                                // deuxieme etat est celui qui manquait — le niveau n'etait joignable
                                // qu'en appui long, alors que c'est l'aide qu'on bascule le plus
                                // souvent entre deux prises. Les deux allumes ensemble (par la
                                // feuille) se rangent sur « rien », l'appui long reste le chemin pour
                                // les combiner.
                                onClick = {
                                    when {
                                        gridOn && !niveauOn -> {
                                            gridOn = false; niveauOn = true
                                        }
                                        !gridOn && niveauOn -> {
                                            gridOn = false; niveauOn = false
                                        }
                                        !gridOn && !niveauOn -> {
                                            gridOn = true; niveauOn = false
                                        }
                                        else -> {
                                            gridOn = false; niveauOn = false
                                        }
                                    }
                                    Settings.setGridEnabled(context, gridOn)
                                    Settings.setNiveauEnabled(context, niveauOn)
                                },
                                onLongClick = { camSheet = CamSheet.CADRAGE },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Le glyphe dit laquelle des trois positions est active : grille, niveau,
                        // ou rien. Une teinte commune aux quatre reglages ne permettait pas de savoir
                        // ce que le tap venait de faire.
                        Icon(
                            when {
                                gridOn -> Icons.Default.GridOn
                                niveauOn -> Icons.Default.HorizontalRule
                                else -> Icons.Default.GridOff
                            },
                            contentDescription = when {
                                gridOn -> "Cadrage : grille ON — tap : niveau, appui long : réglages"
                                niveauOn -> "Cadrage : niveau ON — tap : rien, appui long : réglages"
                                else -> "Cadrage : rien — tap : grille, appui long : réglages"
                            },
                            tint = if (gridOn || niveauOn) Color(0xFF00E5FF) else Color(0x88FFFFFF),
                        )
                    }
            // Détection : l'état de suivi est porté par CETTE icône (couleur = état, cadenas =
            // cible verrouillée) → plus de chip texte permanent dans le viseur.
            val docIconFrame = docFrameState.value
            val docIconLocked = docIconFrame?.lockState == DocLockState.LOCKED && docIconFrame?.approx == false
            val docIconColor = when {
                docMode == Settings.DOC_DETECT_OFF -> Color(0x55FFFFFF)
                overlayFrozen -> Color(0xFFFFC400)
                docIconFrame == null -> Color(0xFFFFC400)
                docIconFrame.approx -> Color(0xFFFF9800)
                else -> Color(0xFF00E5FF)
            }
            val docIconState = when {
                docMode == Settings.DOC_DETECT_OFF -> "OFF"
                overlayFrozen -> "cadre gelé"
                docIconFrame == null -> "recherche"
                docIconFrame.approx -> "forme approximée"
                docIconLocked -> "cadre verrouillé"
                else -> "document"
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .combinedClickable(
                        onClick = { toggleDetection() },
                        onLongClick = { camSheet = CamSheet.DETECTION },
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.DocumentScanner,
                    contentDescription = "Détection : $docIconState" +
                        if (docMode != Settings.DOC_DETECT_OFF) " (${docModeName(docMode)}) — tap : OFF, appui long : réglages"
                        else " — tap : activer, appui long : réglages",
                    tint = docIconColor
                )
                if (docIconLocked) {
                    Box(Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 3.dp)) {
                        LockGlyph(color = Color(0xFF00E5FF), modifier = Modifier.size(11.dp))
                    }
                }
            }
            IconButton(modifier = Modifier.size(48.dp), 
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
            }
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
                    // AF : couleur = MODE (durable) — vert auto continu / rouge verrou manuel /
                    // gris tap-focus coupé — et voyant = RÉSULTAT du dernier trigger (pulsation,
                    // ✓ vert, orange échec). Avant, « auto » et « net » étaient tous les deux verts.
                    val manualLock = manualFocusAt.longValue > 0L
                    val afMode = AfPolicy.mode(manualLock, afState)
                    val afPulse by rememberInfiniteTransition(label = "af").animateFloat(
                        initialValue = 0.35f, targetValue = 1f,
                        animationSpec = infiniteRepeatable(tween(450), RepeatMode.Reverse), label = "afPulse")
                    val afModeColor = when {
                        manualLock -> Color(0xFFFF5252)
                        !tapFocusOn -> Color(0x55FFFFFF)
                        else -> Color(0xFF00E676)
                    }
                    val afTint = when (afMode) {
                        AfMode.SEARCHING -> Color(0xFFFFC107).copy(alpha = afPulse)
                        AfMode.FAILED -> Color(0xFFFFA726)
                        AfMode.JUST_OK -> Color(0xFF00E676)
                        AfMode.LOCKED_MANUAL -> Color(0xFFFF5252)
                        AfMode.AUTO -> afModeColor
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .combinedClickable(
                                onClick = {
                                    // Simple appui : réarmement AF continu (annule verrou + trigger HAL).
                                    manualFocusAt.longValue = 0L
                                    try { camera?.cameraControl?.cancelFocusAndMetering() } catch (_: Exception) {}
                                    afState = 0
                                    lastAfAt.longValue = 0L
                                    AppToast.post("AF automatique réactivé")
                                    android.util.Log.d("ScantoutCam", "AF bouton : AF réarmé")
                                },
                                onLongClick = { camSheet = CamSheet.FOCUS },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Default.CenterFocusStrong,
                                modifier = Modifier.size(18.dp),
                                contentDescription = when (afMode) {
                                    AfMode.LOCKED_MANUAL -> "Focus manuel verrouillé — appui : AF auto, appui long : réglages"
                                    AfMode.SEARCHING -> "AF : recherche…"
                                    AfMode.JUST_OK -> "AF : net (retour AF auto)"
                                    AfMode.FAILED -> "AF : échec (nouvel essai au prochain tap)"
                                    AfMode.AUTO -> if (tapFocusOn) "AF auto continu — appui : réarmer, appui long : réglages"
                                                   else "Tap-focus coupé — appui long : réglages"
                                },
                                tint = afTint,
                            )
                            Text("AF", fontSize = 9.sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                color = afTint, lineHeight = 9.sp)
                        }
                        if (manualLock) {
                            Box(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 2.dp)) {
                                LockGlyph(color = Color(0xFFFF5252), modifier = Modifier.size(11.dp))
                            }
                        }
                    }
            }
        }
        }

        // ── Feuilles de réglages caméra (P1/P2, déc. 2026) ────────────────────────────────
        // Mêmes composables pour l'appui long sur une icône ET pour ⋮ → Réglages caméra.
        // Aucune logique métier dans les feuilles : elles reçoivent l'état + des lambdas.
        camSheet?.let { sheet ->
            val sheetFrame = docFrameState.value
            val sheetLocked = sheetFrame?.lockState == DocLockState.LOCKED && sheetFrame?.approx == false
            val detStateLabel = when {
                docMode == Settings.DOC_DETECT_OFF -> "Détection OFF — aucun calcul, aucun cadre"
                overlayFrozen -> "Cadre gelé (${docModeName(docMode)}) — l'overlay ne suit plus la mesure"
                sheetFrame == null -> "Recherche (${docModeName(docMode)}) — balayage en cours"
                sheetFrame.approx -> "Forme approximée (${docModeName(docMode)}) — cible non fiable"
                sheetLocked -> "Document verrouillé (${docModeName(docMode)}) — cadre stable"
                else -> "Document (${docModeName(docMode)})"
            }
            val detStateColor = when {
                docMode == Settings.DOC_DETECT_OFF -> Color(0xFF9EA7B8)
                overlayFrozen || sheetFrame == null -> Color(0xFFFFC400)
                sheetFrame.approx -> Color(0xFFFF9800)
                else -> Color(0xFF00E5FF)
            }
            val afLockedNow = manualFocusAt.longValue > 0L
            val afStateLabel = when {
                afLockedNow -> "Focus manuel verrouillé — la distance reste figée"
                !tapFocusOn -> "AF continu, tap sur l'écran désactivé"
                afState == 1 -> "AF : recherche…"
                afState == 3 -> "AF : échec du dernier trigger (retente au prochain tap)"
                else -> "AF auto continu — aucun verrou"
            }
            val afStateColor = when {
                afLockedNow -> Color(0xFFFF5252)
                !tapFocusOn -> Color(0xFF9EA7B8)
                afState == 1 -> Color(0xFFFFC107)
                afState == 3 -> Color(0xFFFFA726)
                else -> Color(0xFF00E676)
            }
            when (sheet) {
                CamSheet.CADRAGE -> CadrageSheet(
                    gridOn = gridOn,
                    niveauOn = niveauOn,
                    levelBadgeOn = levelBadgeOn,
                    stabAutoOn = stabAutoOn,
                    onGrid = { gridOn = it; Settings.setGridEnabled(context, it) },
                    onNiveau = { niveauOn = it; Settings.setNiveauEnabled(context, it) },
                    onLevelBadge = {
                        levelBadgeOn = it
                        if (!it) droitOn = false
                        Settings.setLevelBadgeEnabled(context, it)
                    },
                    onStabAuto = { stabAutoOn = it; Settings.setStabAuto(context, it) },
                    onDismiss = { camSheet = null },
                )

                CamSheet.DETECTION -> DetectionSheet(
                    stateLabel = detStateLabel,
                    stateColor = detStateColor,
                    engine = if (docMode == Settings.DOC_DETECT_MLKIT) Settings.DOC_DETECT_MLKIT
                             else Settings.DOC_DETECT_OPENCV,
                    rigid = overlayRigid,
                    autoCrop = autoCrop,
                    margin = frameMargin,
                    onMargin = { m ->
                        frameMargin = m
                        Settings.setDocFrameMargin(context, m)
                        docAnalyzer.frameMarginPct = m
                    },
                    onEngine = { m ->
                        detectLastEngine = m
                        docMode = m
                        Settings.setDocDetectMode(context, m)
                        AppToast.post("Moteur : ${if (m == Settings.DOC_DETECT_MLKIT) "ML Kit" else "OCV"}")
                    },
                    onRigid = { overlayRigid = it; Settings.setOverlayRigidPrior(context, it) },
                    onAutoCrop = { autoCrop = it; Settings.setAutoCrop(context, it) },
                    onDismiss = { camSheet = null },
                )

                CamSheet.FOCUS -> FocusSheet(
                    stateLabel = afStateLabel,
                    stateColor = afStateColor,
                    tapFocusOn = tapFocusOn,
                    manualLocked = afLockedNow,
                    onTapFocus = {
                        tapFocusOn = it
                        Settings.setTapFocus(context, it)
                        AppToast.post(if (it) "Tap-focus activé" else "Tap-focus coupé — AF continu seul")
                    },
                    onLockHere = {
                        val cx = rootSize.width / 2f
                        val cy = rootSize.height / 2f
                        if (cx > 0f && cy > 0f) {
                            focusAtPoint(androidx.compose.ui.geometry.Offset(cx, cy), manual = true)
                            AppToast.post("Focus verrouillé au centre")
                        }
                        camSheet = null
                    },
                    onRelease = {
                        manualFocusAt.longValue = 0L
                        try { camera?.cameraControl?.cancelFocusAndMetering() } catch (_: Exception) {}
                        afState = 0
                        lastAfAt.longValue = 0L
                        AppToast.post("AF automatique réactivé")
                        camSheet = null
                    },
                    onDismiss = { camSheet = null },
                )

                CamSheet.REGLAGES -> CameraSettingsSheet(
                    onDismiss = { camSheet = null },
                    onOpen = { camSheet = it },
                ) {
                    // Section Capture : ex-items du menu ⋮ (QR, compression, vibrations, éco).
                    CamOptionRow(
                        Icons.Default.QrCodeScanner,
                        "QR / codes-barres",
                        if (barcodesOn) "lecture active" else "OFF — forcé par SN ↔ code-barres",
                        if (barcodesOn) CAM_ACCENT else null,
                    ) { CamSwitch(barcodesOn) { barcodesOn = it; Settings.setBarcodesEnabled(context, it) } }
                    CamOptionRow(
                        Icons.Default.PhotoSizeSelectSmall,
                        "Compression q$optQuality",
                        "${optStats.optCount}/${optStats.total} dérivés · " +
                            "${optStats.origBytes / 1_000_000} Mo → ${optStats.optBytes / 1_000_000} Mo (-${optStats.gainPct} %)",
                        if (autoCompress) CAM_ACCENT else null,
                    ) {
                        CamSwitch(autoCompress) {
                            autoCompress = it
                            Settings.setAutoCompress(context, it)
                            if (it) launchBackfill()
                        }
                    }
                    if (autoCompress) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 55.dp, end = 22.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("q$optQuality", modifier = Modifier.widthIn(min = 34.dp),
                                style = MaterialTheme.typography.labelLarge)
                            Slider(
                                value = optQuality.toFloat().coerceIn(60f, 85f),
                                onValueChange = { optQuality = (it / 5f).roundToInt() * 5 },
                                onValueChangeFinished = {
                                    if (optQuality != Settings.optQuality(context)) pendingOptQuality = optQuality
                                },
                                valueRange = 60f..85f,
                                steps = 4,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    CamOptionRow(
                        Icons.Default.Vibration,
                        "Vibrations",
                        "retour haptique des captures et des alignements",
                        if (hapticsOn) CAM_ACCENT else null,
                    ) { CamSwitch(hapticsOn) { hapticsOn = it; Settings.setHapticsEnabled(context, it) } }
                    CamOptionRow(
                        Icons.Default.Bedtime,
                        "Économie caméra",
                        if (ecoOn) "veille après ${EcoIdle.label(ecoTimeout)} sans mouvement ni toucher"
                        else "coupe la caméra après inactivité (batterie)",
                        if (ecoOn) CAM_ACCENT else null,
                    ) {
                        CamSwitch(ecoOn) {
                            ecoOn = it
                            Settings.setEcoCameraEnabled(context, it)
                            if (!it && camSleeping) wakeCamera() else noteActivity()
                        }
                    }
                    if (ecoOn) {
                        CamOptionRow(
                            Icons.Default.Timer,
                            "Veille caméra après",
                            EcoIdle.label(ecoTimeout),
                            null,
                            onClick = {
                                ecoTimeout = EcoIdle.nextPreset(ecoTimeout)
                                Settings.setEcoCameraTimeout(context, ecoTimeout)
                                noteActivity()
                                AppToast.post("Veille caméra : ${EcoIdle.label(ecoTimeout)}")
                            },
                        )
                    }
                }
            }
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
                // Badge vignette : état NDF de la dernière capture (proposition / fiche confirmée).
                val badgeNdfVignette = remember(file, NdfAuto.revision) {
                    NdfAuto.badge(context, file.name)
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp, bottom = 96.dp)
                        .size(64.dp)
                ) {
                    androidx.compose.foundation.Image(
                        bitmap = bmp,
                        contentDescription = "Dernière capture — ouvrir l'historique",
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                            .border(1.5.dp, Color(0xFF00E5FF), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                            .clickable { onOpenCaptures(file.name) }
                    )
                    if (badgeNdfVignette != BadgeNdf.AUCUN) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(3.dp)
                                .background(Color(0xCC05070F), androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                                .padding(2.dp)
                        ) {
                            NdfBadge(badgeNdfVignette, sizeDp = 12)
                        }
                    }
                }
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
            IconButton(modifier = Modifier.size(48.dp), onClick = { onOpenCaptures(null) }) {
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
                            down.consume()
                            val t0 = System.currentTimeMillis()
                            var fired = false
                            while (true) {
                                val remaining = HOLD_MS - (System.currentTimeMillis() - t0)
                                val revt = if (!fired) withTimeoutOrNull(remaining.coerceAtLeast(1L)) { awaitPointerEvent() } else awaitPointerEvent()
                                if (revt == null) {
                                    fired = true
                                    holdingShutter = true
                                    CamHaptics.play(context, CamHaptics.LOCK)
                                    stabCapture(requireFraming = true)
                                    holdingShutter = false
                                    continue
                                }
                                revt.changes.forEach { it.consume() }
                                val ch = revt.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) {
                                    if (!fired) {
                                        CamHaptics.play(context, CamHaptics.TICK)
                                        // Appui simple (sans maintien) : même pipeline que le maintien (stab auto si activée)
                                        stabCapture()
                                    } else {
                                        // Relâché pendant la séquence stab : on l'arrête
                                        stabJobRef.getAndSet(null)?.cancel()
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
                IconButton(modifier = Modifier.size(48.dp), onClick = { menuOpen = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "Options", tint = Color(0xFF00E5FF))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    // Menu volumineux (options caméra + NDF + navigation) : scroll vertical borné,
                    // sinon il déborde de l'écran sans possibilité de défiler.
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier
                            .heightIn(max = 560.dp)
                            .verticalScroll(androidx.compose.foundation.rememberScrollState())
                    ) {
                    // P1/P2 (déc. 2026) — un seul point d'entrée caméra : tout le reste du menu
                    // historique (QR, compression, vibrations, éco, recadrage, prior rigide, calib gyro)
                    // est passé dans les feuilles ci-dessous, accessibles aussi par appui long sur
                    // l'icône correspondante. Un réglage = une implémentation, deux chemins.
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null) },
                        text = {
                            Column {
                                Text("Réglages caméra…")
                                Text(
                                    "cadrage · détection · mise au point · capture",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = { menuOpen = false; camSheet = CamSheet.REGLAGES }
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
                        leadingIcon = { Icon(Icons.Default.RequestQuote, contentDescription = null) },
                        text = { Text("Notes de frais…") },
                        onClick = { menuOpen = false; onOpenNdf() }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.List, contentDescription = null) },
                        text = { Text("Base locale…") },
                        onClick = { menuOpen = false; onOpenBase() }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                        text = {
                            Column {
                                Text("Mon profil…")
                                Text(
                                    TechProfile.get(context).let { if (it.name.isBlank()) "nom, société, signature" else it.headline() },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        },
                        onClick = { menuOpen = false; onOpenProfile() }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        text = { Text("Modèles de documents…") },
                        onClick = { menuOpen = false; onOpenTemplates() }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        text = { Text("Réglages…") },
                        onClick = { menuOpen = false; onOpenSettings() }
                    )
                    DropdownMenuItem(
                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                        text = { Text("À propos") },
                        trailingIcon = if (AvailableUpdate.info != null) {
                            {
                                Icon(
                                    Icons.Default.SystemUpdate,
                                    contentDescription = "Mise à jour disponible",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else null,
                        onClick = { menuOpen = false; showAbout = true }
                    )
                    }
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
                            down.consume()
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
                                event?.changes?.forEach { it.consume() }
                                if (event == null) {
                                    longFired = true
                                    holdingShutter = false
                                    CamHaptics.play(context, CamHaptics.LOCK)
                                    stabCapture(requireFraming = true)
                                    continue
                                }
                                val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) {
                                    holdingShutter = false
                                    if (!isDrag && !longFired) {
                                        // S5 — un seul chemin de capture : le 2e déclencheur passe par
                                        // stabCapture() (AF + stabilisation + groupe figé au déclenchement).
                                        CamHaptics.play(context, CamHaptics.TICK)
                                        stabCapture()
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
                    contentDescription = "2e déclencheur (tap : photo, maintien : stab auto)",
                    tint = if (holdingShutter) Color(0xFF00E5FF) else Color(0xCCFFFFFF),
                    modifier = Modifier.size(26.dp)
                )
            }
        }

        // Indicateur stab / essai : compact, au-dessus du déclencheur (évite le chevauchement avec le toast et le pill doc)
        if (stabilizing || stabStep != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 190.dp)
                    .background(Color(0xCC05070F), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    if (stabilizing) "STABILISATION ${(stabQuality * 100).toInt()}%"
                    else if (stabTotal > 1) "ESSAI $stabStep/$stabTotal" else "STAB",
                    color = Color(0xFFFFD54A),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }


        // Bulle de progression de la compression en masse (barre + %)
        compressProgress?.let { (done, total) ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = if (niveauOn && !horizonTilt.isNaN()) 82.dp else 56.dp)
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

    if (groupPickerOpen) {
        GroupPickerSheet(
            groups = groups,
            activeGroupId = activeGroupId,
            onPick = { id ->
                activeGroupId = id
                GroupsStore.setActiveGroupId(context, id)
                val name = groups.firstOrNull { it.id == id }?.name
                AppToast.post(if (name != null) "« $name » = groupe actif caméra" else "Capture sans groupe")
                groupPickerOpen = false
            },
            onManage = { groupPickerOpen = false; onOpenCaptures(null) },
            onDismiss = { groupPickerOpen = false },
            onGroupsChanged = { groups = GroupsStore.list(context) }
        )
    }
}

/**
 * Journalise UNE fois, au premier bind, la stabilisation que le matériel propose réellement
 * (`CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES`, API 33+). Objectif : **prouver** l'état de la
 * stabilisation au lieu de le supposer — une preview stabilisée décale les pixels affichés par
 * rapport aux frames d'analyse et décollerait l'overlay du document. Lecture seule via
 * CameraManager : aucun coût, aucune dépendance CameraX supplémentaire.
 */
private var videoStabLogged = false

private fun logVideoStabilizationModesOnce(ctx: android.content.Context) {
    if (videoStabLogged) return
    videoStabLogged = true
    try {
        if (android.os.Build.VERSION.SDK_INT < 33) {
            android.util.Log.i(
                "ScantoutCam",
                "stabilisation: preview=off (demandé) | modes vidéo dispo=n/a (SDK ${android.os.Build.VERSION.SDK_INT} < 33)"
            )
            return
        }
        val cm = ctx.getSystemService(android.content.Context.CAMERA_SERVICE)
            as? android.hardware.camera2.CameraManager ?: return
        val id = cm.cameraIdList.firstOrNull { cid ->
            cm.getCameraCharacteristics(cid)
                .get(android.hardware.camera2.CameraCharacteristics.LENS_FACING) ==
                android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
        } ?: return
        val modes = cm.getCameraCharacteristics(id)
            .get(android.hardware.camera2.CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
            ?.joinToString(",") ?: "aucun"
        android.util.Log.i("ScantoutCam", "stabilisation: preview=off (demandé) | modes vidéo dispo=[$modes] cam=$id")
    } catch (t: Throwable) {
        android.util.Log.w("ScantoutCam", "lecture des modes de stabilisation impossible : ${t.message}")
    }
}

/**
 * Pont entre le gyroscope et l'overlay (P1.3) : implémente les deux contrats attendus par
 * [OverlayTracker] et concentre TOUT le remap de repères :
 *
 *  - [rotationBetween] : rotation accumulée (repère capteur `SensorManager`) → vecteur rotation
 *    dans le repère **image brut camera2** (`GyroProjector.deviceToRaw`, via `SENSOR_ORIENTATION`).
 *  - [project] : quad px ÉCRAN → px image redressée (inverse du cadrage FILL_CENTER, réutilise
 *    `DocGeometry`) → `K·ΔR·K⁻¹` en px image (`GyroProjector.project`) → px écran. Ce remap
 *    `brut → redressé` de la ROTATION utilise `rotationDegrees` de la frame ([rotDeg]), donc
 *    portrait et paysage passent par le même chemin : rien n'est calculé deux fois, rien n'est
 *    recalculé par coin.
 *
 * État de frame (dimensions image/vue, rotation) posé par la boucle de dessin : mono-thread, pas
 * de synchronisation nécessaire.
 */
private class OverlayRotator(context: android.content.Context) :
    RotationSource, QuadProjector {

    private val imu = ImuSource.get(context)
    /**
     * Calibration rotation-seule du modèle (P4) : identité tant qu'aucune capture « shake » n'a
     * été fittée pour ce `Build.MODEL` (voir [ImuCalibration.byModel]).
     */
    private val calib = ImuCalibration.forThisDevice()
    private var sensorOrientation = 90
    private var focalRatio = GyroProjector.FALLBACK_FOCAL_RATIO
    private val imgBuf = FloatArray(8)
    private val outBuf = FloatArray(8)

    /** Valeurs réellement utilisées, pour l'outillage de capture de calibration. */
    val focalRatioUsed: Float get() = focalRatio
    val sensorOrientationUsed: Int get() = sensorOrientation

    var rotDeg = 0
        set(v) { field = ((v % 360) + 360) % 360 }
    var imgW = 0
    var imgH = 0
    var viewW = 0f
    var viewH = 0f
    /** Quad témoin de [centerFlow] : tampon réutilisé (appelé à chaque frame de rendu). */
    private val flowQuad = FloatArray(8)

    init {
        loadCharacteristics(context)
        android.util.Log.i("ScantoutDoc", "gyro-calib: modèle=${android.os.Build.MODEL} → ${calib.describe()}")
    }

    /** Vrai si la chaîne gyro est utilisable (capteur présent + géométrie connue). */
    val enabled: Boolean get() = imu.available && imgW > 0 && imgH > 0 && viewW > 0f && viewH > 0f

    private fun loadCharacteristics(ctx: android.content.Context) {
        try {
            val cm = ctx.getSystemService(android.content.Context.CAMERA_SERVICE)
                as? android.hardware.camera2.CameraManager ?: return
            val id = cm.cameraIdList.firstOrNull { cid ->
                cm.getCameraCharacteristics(cid)
                    .get(android.hardware.camera2.CameraCharacteristics.LENS_FACING) ==
                    android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
            } ?: return
            val c = cm.getCameraCharacteristics(id)
            sensorOrientation = c.get(android.hardware.camera2.CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val f = c.get(android.hardware.camera2.CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull()
            val ps = c.get(android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            if (f != null && ps != null && f > 0.1f && ps.width > 0.1f) focalRatio = f / ps.width
            android.util.Log.i(
                "ScantoutDoc",
                String.format(
                    java.util.Locale.US,
                    "gyro-proj: sensorOrientation=%d° focalRatio=%.3f (f=%s mm / largeur=%s mm)",
                    sensorOrientation, focalRatio, f, ps?.width
                )
            )
        } catch (t: Throwable) {
            android.util.Log.w("ScantoutDoc", "caractéristiques caméra indisponibles : ${t.message}")
        }
    }

    override fun rotationBetween(fromNs: Long, toNs: Long): FloatArray? {
        val rv = imu.rotationBetween(fromNs, toNs) ?: return null
        val raw = GyroProjector.deviceToRaw(rv, sensorOrientation)
        // P4 : calibration rotation-seule du modèle, appliquée DANS le repère caméra brut (là où
        // vivent les offsets de montage). Identité ⇒ retour strictement identique à P1.
        return if (calib.isIdentity) raw else calib.apply(raw)
    }

    override fun project(quadScreen: FloatArray, rvRaw: FloatArray): FloatArray? {
        val w = imgW; val h = imgH
        if (w <= 0 || h <= 0 || viewW <= 0f || viewH <= 0f) return null
        val rvUp = GyroProjector.rawToUpright(rvRaw, rotDeg)
        // Focale de l'image : px le long de l'axe x du CAPTEUR (pixels carrés ⇒ identique en y).
        val sensorWidthPx = if (rotDeg == 90 || rotDeg == 270) h else w
        val k = GyroProjector.intrinsics(GyroProjector.focalPx(focalRatio, sensorWidthPx), w, h)
        for (i in 0 until 4) {
            val p = DocGeometry.unmapFromView(
                Pt(quadScreen[i * 2], quadScreen[i * 2 + 1]), w, h, viewW, viewH
            ) ?: return null
            imgBuf[i * 2] = p.x
            imgBuf[i * 2 + 1] = p.y
        }
        val proj = GyroProjector.project(imgBuf, w, h, k, rvUp) ?: return null
        val vp = DocGeometry.mapToView(List(4) { Pt(proj[it * 2], proj[it * 2 + 1]) }, w, h, viewW, viewH)
        if (vp.size != 4) return null
        for (i in 0 until 4) {
            outBuf[i * 2] = vp[i].x
            outBuf[i * 2 + 1] = vp[i].y
        }
        return outBuf
    }

    /**
     * Déplacement du CONTENU de la scène sous le point ([cx], [cy]) en px vue, entre [fromNs] et
     * [toNs] — c'est le flux qui pilote le cadre flottant en RECHERCHE.
     *
     * Réutilise la chaîne exacte de [project] (`K·exp(−θ)·K⁻¹`, remap capteur → redressé → vue) :
     * un petit carré est projeté autour du point, la moyenne des déplacements de ses 4 sommets est
     * le flux cherché. Aucun second capteur, aucune convention de signe réinventée — le cadre
     * flottant bouge donc EXACTEMENT comme le feed-forward du tracker.
     *
     * [out] reçoit `[dx, dy]` (px vue) et `[2]` = module de la rotation mesurée sur la fenêtre
     * (radians), qui sert au seuil de « geste franc ».
     * @return false si la fenêtre gyro n'est pas couverte (démarrage, capteur muet) : l'appelant ne
     *   doit alors rien intégrer (on ne devine pas la rotation manquante).
     */
    fun centerFlow(cx: Float, cy: Float, fromNs: Long, toNs: Long, out: FloatArray): Boolean {
        if (!enabled || toNs <= fromNs) return false
        val rv = imu.rotationBetween(fromNs, toNs) ?: return false
        val raw = GyroProjector.deviceToRaw(rv, sensorOrientation)
        val rr = if (calib.isIdentity) raw else calib.apply(raw)
        val e = FLOW_EPS_PX
        // Tampon réutilisé : la boucle vsync appelle centerFlow à chaque frame (revue N5).
        val q = flowQuad
        q[0] = cx - e; q[1] = cy - e
        q[2] = cx + e; q[3] = cy - e
        q[4] = cx + e; q[5] = cy + e
        q[6] = cx - e; q[7] = cy + e
        val p = project(q, rr) ?: return false
        var sx = 0f
        var sy = 0f
        for (i in 0 until 4) {
            sx += p[i * 2] - q[i * 2]
            sy += p[i * 2 + 1] - q[i * 2 + 1]
        }
        out[0] = sx / 4f
        out[1] = sy / 4f
        out[2] = kotlin.math.sqrt(rv[0] * rv[0] + rv[1] * rv[1] + rv[2] * rv[2])
        return true
    }

    private companion object {
        /** Demi-arête (px vue) du carré témoin projeté : assez grand pour éviter tout dégénéré. */
        const val FLOW_EPS_PX = 8f
    }
}

/**
 * Alpha du trait du réticule de RECHERCHE (cadre flottant) et de ses chevrons.
 * Retour Ric : « rester discret par défaut » — 0,35, haut de la plage demandée (0,25–0,35), pour
 * garder de la marge de lisibilité au soleil.
 */
private const val RETICLE_ALPHA = 0.35f

/**
 * Halo sombre dessiné SOUS le trait : à 35 % d'ambre, le réticule disparaît sur du papier blanc en
 * plein soleil. Le halo rétablit le contraste sur fond clair sans remonter l'opacité du trait.
 */
private const val RETICLE_HALO_ALPHA = 0.28f

/** Repère du centre de l'objectif (point d'origine du cadre), encore plus discret que le cadre. */
private const val RETICLE_ORIGIN_ALPHA = 0.22f

/**
 * Réticule de RECHERCHE (= cadre flottant) : cercle pointillé + 4 chevrons, centré sur [c].
 *
 * Géométrie INCHANGÉE (rayon 34 dp, chevrons jusqu'à 48 dp du centre — c'est cette extension que
 * `FloatingFrame` doit réserver dans sa marge de clamp) ; seule l'opacité change, avec un halo
 * sombre dessous pour rester lisible sur fond clair.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSearchReticle(
    c: androidx.compose.ui.geometry.Offset,
    r: Float
) {
    val w = 2.dp.toPx()
    val haloW = w + 1.5.dp.toPx()
    val ext = r + 14.dp.toPx()
    val inner = r * 0.35f
    val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(16f, 12f), 0f)
    fun ring(color: Color, width: Float) {
        drawCircle(color, radius = r, center = c,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = width, pathEffect = dash))
    }
    fun arms(color: Color, width: Float) {
        drawLine(color, androidx.compose.ui.geometry.Offset(c.x - ext, c.y),
            androidx.compose.ui.geometry.Offset(c.x - inner, c.y), strokeWidth = width)
        drawLine(color, androidx.compose.ui.geometry.Offset(c.x + inner, c.y),
            androidx.compose.ui.geometry.Offset(c.x + ext, c.y), strokeWidth = width)
        drawLine(color, androidx.compose.ui.geometry.Offset(c.x, c.y - ext),
            androidx.compose.ui.geometry.Offset(c.x, c.y - inner), strokeWidth = width)
        drawLine(color, androidx.compose.ui.geometry.Offset(c.x, c.y + inner),
            androidx.compose.ui.geometry.Offset(c.x, c.y + ext), strokeWidth = width)
    }
    val halo = Color.Black.copy(alpha = RETICLE_HALO_ALPHA)
    ring(halo, haloW)
    arms(halo, haloW)
    val amber = Color(0xFFFFC400).copy(alpha = RETICLE_ALPHA)
    ring(amber, w)
    arms(amber, w)
}

/**
 * Overlay « détection document » : projette le quad analysé dans la vue (cadrage FILL_CENTER,
 * identique à la preview) et le trace en cyan, ou en vert quand le document est aligné.
 * Composant séparé pour que seules ces frames recomposent cet overlay, jamais l'écran.
 */
@Composable
private fun DocOverlay(enabled: Boolean, frameState: androidx.compose.runtime.State<DocFrame?>, resetTick: Long = 0L, levelLocked: Boolean = false, rigidPrior: Boolean = false, heldQuadState: androidx.compose.runtime.State<List<Pt>?>? = null, drawnQuad: androidx.compose.runtime.MutableState<List<Pt>?>? = null, frozen: Boolean = false, analyzer: DocAnalyzer? = null, floating: FloatingFrame? = null, magnetState: androidx.compose.runtime.MutableState<MagnetInfo?>? = null, guideState: androidx.compose.runtime.State<GuideFrame?>? = null, alignedState: androidx.compose.runtime.MutableState<Int>? = null, simple: Boolean = false) {
    if (!enabled) return
    val frame = frameState.value
    val tracker = remember { OverlayTracker() }
    // Mémoire d'affichage du cadre simplifié : garde le dernier cadre quelques centaines de ms
    // pour qu'une mesure ratée isolée ne fasse pas clignoter le verrou.
    val simpleHold = remember { SimpleHold() }
    // P5.1 : gel/dégel piloté par l'appui long (état UI). Affectation à chaque recomposition : le
    // gel prend effet à la passe de dessin suivante et se lève de même.
    tracker.frozen = frozen
    // P3 : prior de forme rigide, piloté par le flag Settings (OFF par défaut). Affectation à
    // chaque recomposition : un basculement du menu prend effet sur la mesure suivante.
    tracker.rigidPrior = rigidPrior
    // Couche gyro (P1) : source unique [ImuSource] + projection K·ΔR·K⁻¹. Sans gyroscope (ou sans
    // géométrie connue), `project` renvoie null et le tracker se comporte EXACTEMENT comme avant.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val rotator = remember { OverlayRotator(ctx) }
    val imu = remember { ImuSource.get(ctx) }
    DisposableEffect(imu) {
        imu.retain()
        onDispose {
            imu.release()
            tracker.rotationSource = null
            tracker.projector = null
        }
    }
    LaunchedEffect(rotator) {
        tracker.rotationSource = rotator
        tracker.projector = rotator
    }
    // P4.2 : outil de capture de calibration (« shake ») armé par le flag Settings. Armé ⇒ chaque
    // quad publié + chaque échantillon gyro partent dans un CSV de filesDir (GyroCalibCapture) ;
    // désarmé ⇒ aucune écriture, aucun abonnement. Aucun effet sur l'overlay lui-même.
    DisposableEffect(Unit) { onDispose { GyroCalibCapture.stop() } }
    // Taille de la vue : le tracker travaille en px ÉCRAN (contrat de OverlayTracker) → on lui passe
    // le quad déjà projeté (mapToView), et le dessin n'applique plus aucune projection.
    val viewSize = remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    LaunchedEffect(viewSize.value) { if (viewSize.value.width > 0) tracker.reset() }
    // Mémorise les dernières métadonnées d'image connues (dimensions, couleur) pour le fondu de sortie
    val meta = remember { androidx.compose.runtime.mutableStateOf<DocFrame?>(null) }
    if (frame != null) meta.value = frame
    // Détection -> tracker, drainée dans la boucle de rendu ci-dessous (plus de LaunchedEffect
    // par frame : une coroutine de moins par image, et un seul point d'entrée main thread).
    val fedPostNs = remember { longArrayOf(-1L) }
    // Instant (elapsedRealtimeNanos) de la dernière mesure réellement injectée : sert à la
    // péremption P2.1 qui alimente COASTING/LOST/RESET.
    val fedAtNs = remember { longArrayOf(0L) }
    // Double tap → P2.4 : on repart du quad AFFICHÉ (état LOCKED forcé, correction en cours
    // annulée) sans perdre la position : `resync` ne touche pas à la géométrie affichée.
    LaunchedEffect(resetTick) { if (resetTick != 0L) tracker.resync() }
    // Boucle de rendu : interpolation temporelle à chaque vsync (60/120 Hz)
    var out by remember { mutableStateOf<OverlayTracker.Out?>(null) }
    val lastDrawnPostNs = remember { longArrayOf(0L) }
    // Compteur debug de jitter : position du dessin précédent, pour mesurer le déplacement par
    // coin entre deux dessins (px écran) — publié en p95 dans le log perf (DocLatency).
    val jitPrev = remember { FloatArray(8) }
    val jitHasPrev = remember { booleanArrayOf(false) }
    // Cadre flottant (RECHERCHE) : offset courant publié au dessin, tampon de flux gyro et instant
    // du pas précédent. `floatPos` est un état Compose : sa mise à jour invalide le Canvas.
    val floatPos = remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val flowBuf = remember { FloatArray(3) }
    // Tampon de projection ÉCRAN réutilisé (une projection à la fois dans la boucle) : évite les
    // listes + Pt alloués par frame pour les filets et l'accroche magnétique (revue N5).
    val projBuf = remember { FloatArray(2) }
    val lastFlowNs = remember { longArrayOf(0L) }
    // Hystérésis du « geste franc » (0,75 rad/s à l'entrée, 0,50 à la sortie) : porte à ÉTAT, donc
    // mémorisée avec la boucle de dessin et remise à zéro en même temps que le cadre flottant.
    val decisiveGate = remember { DecisiveGate() }
    LaunchedEffect(Unit) {
        // Diagnostic device (tag ScantoutGyroAImant) : état précédent des TRANSITIONS qui expliquent
        // un saut du cadre flottant, plus l'horodatage du dernier point (throttle 250 ms).
        var dbgAttX = false
        var dbgAttY = false
        var dbgDecisive = false
        val dbgLastNs = longArrayOf(0L)
        while (true) {
            androidx.compose.runtime.withFrameNanos {
                // Horloge unique de la boucle de dessin : elapsedRealtimeNanos, même base que
                // imageInfo.timestamp (imageNs) et que les timestamps IMU à venir.
                val drawNs = android.os.SystemClock.elapsedRealtimeNanos()
                // Latence image → premier dessin (M1/M6) : une mesure par nouvelle frame.
                val pub = meta.value
                // Géométrie de la projection gyro pour CETTE frame (image redressée + vue + rotation).
                if (pub != null) {
                    rotator.imgW = pub.width
                    rotator.imgH = pub.height
                    rotator.rotDeg = pub.rotDeg
                    rotator.viewW = viewSize.value.width.toFloat()
                    rotator.viewH = viewSize.value.height.toFloat()
                }
                // -----------------------------------------------------------------------------
                // CADRE FLOTTANT (RECHERCHE uniquement). L'offset (dx, dy) du réticule est intégré
                // au flux gyro déjà calculé pour le tracker (même source IMU, même projection) :
                //  - geste franc (|ω| > seuil) ⇒ le cadre colle au contenu ;
                //  - en dessous ⇒ aucune vitesse injectée, le cadre NE DÉRIVE PAS, seule l'inertie
                //    acquise s'éteint par friction ;
                //  - aimantation sur les FILETS des guides (priorité) quand il en approche.
                // La position est republiée à l'analyseur en px image redressée : c'est elle qui
                // décide de l'accroche magnétique sur les quads candidats.
                // -----------------------------------------------------------------------------
                val ff = floating
                val vsNow = viewSize.value
                // ÉTAT COURANT du verrou : lu sur `frameState`, pas sur `meta`. L'analyseur ne publie
                // QUE des frames valides, donc `null` = RECHERCHE sans quad (même convention que le
                // Canvas de l'overlay). `meta` conserve la dernière frame connue pour le fondu de
                // sortie et sert uniquement de REPLI GÉOMÉTRIQUE (dimensions/rotation) : il n'est
                // jamais remis à null, donc décider l'état sur lui gelait le cadre flottant et
                // l'aimantation dès le PREMIER verrou de la session (revue B1).
                val liveNow = frameState.value
                val geoNow = meta.value
                val searchingNow = liveNow == null || liveNow.lockState == DocLockState.SEARCH
                if (ff != null && vsNow.width > 0 && vsNow.height > 0) {
                    val vw = vsNow.width.toFloat()
                    val vh = vsNow.height.toFloat()
                    val imgW = geoNow?.width ?: analyzer?.uprightWidth() ?: 0
                    val imgH = geoNow?.height ?: analyzer?.uprightHeight() ?: 0
                    if (searchingNow && imgW > 0 && imgH > 0) {
                        rotator.imgW = imgW
                        rotator.imgH = imgH
                        rotator.rotDeg = geoNow?.rotDeg ?: analyzer?.uprightRotDeg() ?: 0
                        rotator.viewW = vw
                        rotator.viewH = vh
                        val dtMs = if (lastFlowNs[0] != 0L)
                            ((drawNs - lastFlowNs[0]) / 1_000_000f).coerceIn(1f, 100f) else 16.667f
                        val flowOk = lastFlowNs[0] != 0L && rotator.centerFlow(
                            vw / 2f + ff.dx, vh / 2f + ff.dy, lastFlowNs[0], drawNs, flowBuf
                        )
                        val decisive = flowOk &&
                            decisiveGate.update(flowBuf[2] / (dtMs / 1000f))
                        // Aimantation sur les filets : le réticule est rappelé sur le filet dès que
                        // son écart passe sous 13 % de la diagonale de la vue (rappel amorti, il
                        // glisse — il ne saute pas). Projection SCALAIRE (aucune liste/Pt alloué
                        // par frame — revue N5).
                        var attractX: Float? = null
                        var attractY: Float? = null
                        val g = guideState?.value
                        if (g != null && g.width > 0 && g.height > 0) {
                            val reach = FloatingFramePolicy.ATTRACT_DIST_RATIO *
                                kotlin.math.hypot(vw, vh)
                            val gxImg = g.v
                            if (gxImg != null && DocGeometry.mapPointToView(
                                    gxImg, g.height / 2f, g.width, g.height, vw, vh, projBuf
                                )
                            ) {
                                val target = projBuf[0] - vw / 2f
                                if (kotlin.math.abs(target - ff.dx) < reach) attractX = target
                            }
                            val gyImg = g.h
                            if (gyImg != null && DocGeometry.mapPointToView(
                                    g.width / 2f, gyImg, g.width, g.height, vw, vh, projBuf
                                )
                            ) {
                                val target = projBuf[1] - vh / 2f
                                if (kotlin.math.abs(target - ff.dy) < reach) attractY = target
                            }
                        }
                        ff.step(
                            dtMs, vw, vh,
                            if (flowOk) flowBuf[0] else 0f,
                            if (flowOk) flowBuf[1] else 0f,
                            decisive, attractX, attractY
                        )
                        // ------------------------------------------------------------------
                        // Diagnostic device (tag ScantoutGyroAImant). Ne logue QUE les transitions
                        // (entrée/sortie d'aimantation par axe, entrée/sortie de geste franc) plus un
                        // point toutes les 250 ms tant qu'un axe est aimanté — de quoi lire un saut
                        // au décrochage sans noyer le logcat : dy doit être CONTINU sur la frame où
                        // attY passe de 1 à 0, et v doit y valoir (0,0).
                        // ------------------------------------------------------------------
                        val attXNow = attractX != null
                        val attYNow = attractY != null
                        if (attXNow != dbgAttX || attYNow != dbgAttY || decisive != dbgDecisive ||
                            (attXNow || attYNow) && drawNs - dbgLastNs[0] > 250_000_000L
                        ) {
                            dbgLastNs[0] = drawNs
                            android.util.Log.i(
                                "ScantoutGyroAImant",
                                java.lang.String.format(
                                    java.util.Locale.US,
                                    "attX=%s attY=%s dec=%s ω=%.2f flow=(%.1f,%.1f) off=(%.1f,%.1f) " +
                                        "v=(%.0f,%.0f) butee=(%s,%s)",
                                    if (attXNow) "1" else "0",
                                    if (attYNow) "1" else "0",
                                    if (decisive) "1" else "0",
                                    if (flowOk) flowBuf[2] / (dtMs / 1000f) else 0f,
                                    if (flowOk) flowBuf[0] else 0f,
                                    if (flowOk) flowBuf[1] else 0f,
                                    ff.dx, ff.dy, ff.vx, ff.vy,
                                    if (kotlin.math.abs(ff.dx) >= ff.maxDx - 0.5f) "1" else "0",
                                    if (kotlin.math.abs(ff.dy) >= ff.maxDy - 0.5f) "1" else "0"
                                )
                            )
                            dbgAttX = attXNow
                            dbgAttY = attYNow
                            dbgDecisive = decisive
                        }
                        // Retour visuel « calé sur le filet » (chevrons verts) : UNIQUEMENT quand le
                        // cadre est effectivement dessus (≤ 2,5 % de diagonale), pas dès l'entrée
                        // dans la zone d'attraction (13 %) — sinon on affiche « calé » sur un cadre
                        // encore décalé (revue N6).
                        val alignTol = FloatingFramePolicy.ALIGNED_DIST_RATIO *
                            kotlin.math.hypot(vw, vh)
                        val mask = (if (attractX != null &&
                            kotlin.math.abs(attractX - ff.dx) <= alignTol) 1 else 0) or
                            (if (attractY != null &&
                                kotlin.math.abs(attractY - ff.dy) <= alignTol) 2 else 0)
                        if (alignedState != null && alignedState.value != mask) alignedState.value = mask
                        // Le cadre flottant republié en px IMAGE REDRESSÉE : l'accroche magnétique
                        // des quads y travaille (même repère que DocFrame.quad).
                        // Le point de recherche reste le CENTRE DE L'IMAGE. Il suivait auparavant le
                        // cadre flottant, qui dérive avec la gyro : la détection finissait par
                        // chercher en bas de l'écran et n'accrochait plus ce qu'on visait.
                        val uw = analyzer?.uprightWidth() ?: 0
                        val uh = analyzer?.uprightHeight() ?: 0
                        if (uw > 0 && uh > 0) analyzer?.setFloatingFrame(uw / 2f, uh / 2f)
                        if (floatPos.value.x != ff.dx || floatPos.value.y != ff.dy) {
                            floatPos.value = androidx.compose.ui.geometry.Offset(ff.dx, ff.dy)
                        }
                        // Signal d'accroche magnétique (transitions seulement, publié par
                        // l'analyseur) : entrée de zone = snap du réticule sur le candidat (+ tick
                        // doux si son propre anti-spam le permet) ; verrou acquis = tick FORT (le
                        // verrou lui-même suit le circuit habituel).
                        magnetState?.value?.let { mi ->
                            magnetState.value = null
                            if (mi.locked) {
                                CamHaptics.play(ctx, CamHaptics.LOCK)
                                ff.reset()
                                decisiveGate.reset()
                            } else {
                                // Tick doux : cycle propre à l'haptique (ré-armé par l'analyseur).
                                if (mi.tick) CamHaptics.play(ctx, CamHaptics.TICK)
                                // Snap visuel : indépendant du ré-armement haptique (revue N4) et
                                // sans allocation de liste (projection scalaire, revue N5). Il
                                // s'efface quand un filet guide a déjà la priorité.
                                if (mi.zoneEntry && attractX == null && attractY == null &&
                                    DocGeometry.mapPointToView(
                                        mi.cx, mi.cy, imgW, imgH, vw, vh, projBuf
                                    )
                                ) {
                                    ff.snapTo(projBuf[0] - vw / 2f, projBuf[1] - vh / 2f)
                                }
                            }
                        }
                    } else {
                        // Hors RECHERCHE (verrou, cadre ancré, détection OFF) : le cadre flottant
                        // n'a plus de sens — le quad détecté (ou rien) occupe l'écran.
                        ff.reset()
                        decisiveGate.reset()
                        analyzer?.clearFloatingFrame()
                        if (floatPos.value.x != 0f || floatPos.value.y != 0f) {
                            floatPos.value = androidx.compose.ui.geometry.Offset.Zero
                        }
                        if (alignedState != null && alignedState.value != 0) alignedState.value = 0
                    }
                    lastFlowNs[0] = drawNs
                }
                if (pub != null && pub.postNs != 0L && pub.postNs != lastDrawnPostNs[0]) {
                    lastDrawnPostNs[0] = pub.postNs
                    DocLatency.add(DocLatency.K.DRAW, pub.postNs, drawNs)
                    // Latence PERÇUE : prise de vue → pixels à l'écran. 0 = horodatage image
                    // inconnu (producteur ML Kit) → pas d'échantillon plutôt qu'un faux chiffre.
                    if (pub.imageNs != 0L) DocLatency.add(DocLatency.K.IMGNOW, pub.imageNs, drawNs)
                }
                // Détection → tracker, une fois par nouvelle publication (drain dans la boucle).
                // Coordonnées converties en px ÉCRAN ici : les seuils du tracker (SNAP, MOVE_ENTER…)
                // sont écrits en px écran, les nourrir en px image les multipliait par ~4,83.
                val key = pub?.postNs ?: -1L
                if (key != fedPostNs[0] && pub != null && pub.quad.size == 4) {
                    val vs = viewSize.value
                    val p = if (vs.width > 0 && vs.height > 0)
                        DocGeometry.mapToView(pub.quad, pub.width, pub.height, vs.width.toFloat(), vs.height.toFloat())
                    else emptyList()
                    if (p.size == 4) {
                        fedPostNs[0] = key
                        fedAtNs[0] = drawNs
                        // P4.2 : capture de calibration — quad en px IMAGE (repère du fit, pas celui
                        // de l'affichage) + géométrie de la frame, uniquement si l'outil est armé.
                        if (GyroCalibCapture.active && pub.quad.size == 4) {
                            val q = pub.quad
                            val imgPx = FloatArray(8) { i ->
                                if (i % 2 == 0) q[i / 2].x else q[i / 2].y
                            }
                            GyroCalibCapture.onQuad(
                                pub, rotator.focalRatioUsed, rotator.sensorOrientationUsed, imgPx
                            )
                        }
                        tracker.viewWidthPx = vs.width.toFloat()
                        tracker.viewHeightPx = vs.height.toFloat()
                        tracker.onFrame(
                            FloatArray(8) { i ->
                                val pt = p[i / 2]
                                if (i % 2 == 0) pt.x else pt.y
                            },
                            // Heure de PRISE DE VUE de l'image mesurée (base elapsedRealtimeNanos) :
                            // les vitesses du tracker sont alors des px/s réels. Repli sur l'instant
                            // de dessin si le producteur n'horodate pas son image (ML Kit).
                            if (pub.imageNs != 0L) pub.imageNs else drawNs,
                            // P3 : confiance par coin de la mesure (même ordre que le quad, la
                            // projection mapToView ne réordonne rien). Zéros = inconnue (ML Kit).
                            pub.conf
                        )
                    }
                }
                // P2.1 : le détecteur ne publie QUE des frames valides (jamais null) ⇒ sans ce
                // signal de péremption, le tracker ne saurait jamais qu'il a perdu la mesure et
                // l'overlay resterait affiché indéfiniment sur une détection morte. Grâce de
                // STALE_MS (≈6 périodes du détecteur à 20 fps) : une frame sautée ne déclenche
                // pas COASTING.
                if (fedPostNs[0] != -1L && (pub == null || drawNs - fedAtNs[0] > STALE_NS)) {
                    tracker.onFrame(null, drawNs)
                }
                // Aimantation renforcée : tel droit + objet centré dans le viseur → accroche franche.
                val f = meta.value
                tracker.boost = levelLocked && f != null && run {
                    var cx = 0f; var cy = 0f
                    f.quad.forEach { cx += it.x; cy += it.y }
                    val kx = (cx / 4f - f.width / 2f) / f.width
                    val ky = (cy / 4f - f.height / 2f) / f.height
                    kotlin.math.abs(kx) < 0.12f && kotlin.math.abs(ky) < 0.12f
                }
                val sampled = tracker.sample(drawNs)
                out = sampled
                // Source unique du hit-test = géométrie réellement affichée (ou tenue au doigt).
                // Écrit dans la boucle de frame (logique), pas dans le Canvas (phase dessin).
                drawnQuad?.let { dq ->
                    val heldQ = heldQuadState?.value
                    dq.value = when {
                        heldQ != null -> heldQ.toList()
                        sampled != null -> List(4) { Pt(sampled.x[it * 2], sampled.x[it * 2 + 1]) }
                        else -> null
                    }
                }
                // P7 — haptique sur les TRANSITIONS de cible (rien en régime permanent) : perte de
                // verrou, re-verrouillage, bascule de quad ⇒ un tic court [CamHaptics.TICK]. Le
                // réglage « Vibrations » reste maître (garde dans CamHaptics) ; aucun autre
                // feedback du viseur ne se déclenche sur ces trois transitions (capture = LOCK /
                // TICK, alignement = ALIGNED, refus = REFUSE).
                when (tracker.takeEvent()) {
                    OverlayTracker.Event.TARGET_LOST,
                    OverlayTracker.Event.TARGET_REGAINED,
                    OverlayTracker.Event.TARGET_SWITCHED -> CamHaptics.play(ctx, CamHaptics.TICK)
                    else -> Unit
                }
                // P2.1 : comptage des états d'affichage (transitions/min = critère de validation
                // §8 « pas de LOST/RESET parasite sur pan lent »).
                if (sampled != null) DocLatency.overlayState(sampled.state.ordinal)
                // p95 de déplacement par coin : ce que l'œil voit réellement bouger (clamp et
                // zone morte comprises). Pas d'échantillon quand le cadre est FIGÉ (maintien au
                // doigt) ou GELÉ (appui long), ni absent — sinon on mesurerait un mouvement que
                // l'écran n'affiche pas.
                val heldNow = heldQuadState?.value != null
                if (sampled != null && jitHasPrev[0] && !heldNow && !sampled.frozen) {
                    for (c in 0 until 4) {
                        DocLatency.addJitter(
                            kotlin.math.hypot(
                                sampled.x[c * 2] - jitPrev[c * 2],
                                sampled.x[c * 2 + 1] - jitPrev[c * 2 + 1]
                            )
                        )
                    }
                    sampled.x.copyInto(jitPrev)
                } else {
                    jitHasPrev[0] = sampled != null
                    if (sampled != null) sampled.x.copyInto(jitPrev)
                }
            }
        }
    }
    androidx.compose.foundation.Canvas(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { viewSize.value = it.size }
    ) {
        val held = heldQuadState?.value
        // ── Rendu SIMPLIFIÉ ────────────────────────────────────────────────────────────────
        // Le cadre complet (quadrilatère teinté, réticule flottant, badge d'état, cinq couleurs)
        // occupait la vue sans aider à décider quoi viser. Version retenue : quatre coins en L,
        // une seule teinte, et RIEN tant qu'aucune cible n'est reconnue. L'utilisateur ne voit
        // donc jamais un cadre qui hésite : soit il y a un objet, soit il n'y en a pas.
        // Mémoire d'affichage : garde le dernier cadre 450 ms. Sans elle, une mesure ratée sur deux
        // faisait clignoter le verrou (vert, blanc, vert...) alors que la cible n'avait pas bougé.
        val hold = simpleHold
        val holdX = hold.x
        val holdY = hold.y
        val holdAt = hold.at
        val holdEtat = hold.etat
        if (simple) {
            val fs = frameState.value
            val maintenant = android.os.SystemClock.elapsedRealtime()
            val frais: List<androidx.compose.ui.geometry.Offset>? = when {
                held != null -> held.map { androidx.compose.ui.geometry.Offset(it.x, it.y) }
                fs != null -> DocGeometry.mapToView(fs.quad, fs.width, fs.height, size.width, size.height)
                    .map { androidx.compose.ui.geometry.Offset(it.x, it.y) }
                else -> null
            }
            if (frais != null && frais.size == 4) {
                for (i in 0 until 4) {
                    holdX[i] = frais[i].x
                    holdY[i] = frais[i].y
                }
                holdAt[0] = maintenant
                holdEtat[0] = when {
                    fs == null || fs.approx -> 0
                    fs.lockState == com.ric.scantoutv5.DocLockState.LOCKED || fs.aligned -> 2
                    else -> 1
                }
            }
            val perdu = maintenant - holdAt[0]
            // Le vert (accroche ferme) se garde plus longtemps que l'orange (analyse) : une frame
            // ratée ne doit pas faire retomber un verrou solide en « analyse en cours ».
            val garde = holdAt[0] != 0L && perdu <= if (holdEtat[0] == 2) 2_000L else 450L
            if (frais == null && !garde) {
                // Repère de visée : une croix fixe, immobile, jamais animée. Elle dit où regarder
                // sans jamais prétendre avoir trouvé un objet.
                val cx = size.width / 2f
                val cy = size.height / 2f
                val r = 7.dp.toPx()
                val c0 = Color(0xFFECEFF8).copy(alpha = 0.40f)
                drawLine(c0, androidx.compose.ui.geometry.Offset(cx - r, cy), androidx.compose.ui.geometry.Offset(cx + r, cy), strokeWidth = 1.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(c0, androidx.compose.ui.geometry.Offset(cx, cy - r), androidx.compose.ui.geometry.Offset(cx, cy + r), strokeWidth = 1.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                return@Canvas
            }
            val o = out
            val pts: List<androidx.compose.ui.geometry.Offset> = frais?.takeIf { it.size == 4 }
                ?: List(4) { androidx.compose.ui.geometry.Offset(holdX[it], holdY[it]) }
            // La couleur NE CHANGE PAS pendant la retenue : c'est justement l'alternance
            // vert/blanc d'une frame sur deux qui clignotait.
            val base = when (holdEtat[0]) {
                2 -> Color(0xFF00E676)   // accroche ferme
                1 -> Color(0xFFFFA726)   // analyse en cours
                else -> Color(0x99FFFFFF)
            }
            // La visibilité ne dépend QUE de la mesure du détecteur : l'alpha du suiveur tombait à
            // zéro dès qu'il perdait le quad une frame, et faisait disparaître un verrou pourtant
            // tenu par le détecteur — c'est ce décrochage « trop rapide ».
            val col = base.copy(alpha = when {
                held != null || frais != null -> 1f
                holdEtat[0] == 2 -> 0.85f   // verrou retenu : toujours franc
                else -> 0.55f              // cadre retenu : présent, mais pas mesuré
            })
            val stroke = 2.5.dp.toPx()
            for (i in 0 until 4) {
                val prev = pts[(i + 3) % 4]
                val cur = pts[i]
                val next = pts[(i + 1) % 4]
                val lp = kotlin.math.hypot(prev.x - cur.x, prev.y - cur.y)
                val ln = kotlin.math.hypot(next.x - cur.x, next.y - cur.y)
                val l = minOf(lp, ln) * 0.22f
                val a = androidx.compose.ui.geometry.Offset(
                    cur.x + (prev.x - cur.x) / lp * l,
                    cur.y + (prev.y - cur.y) / lp * l
                )
                val b = androidx.compose.ui.geometry.Offset(
                    cur.x + (next.x - cur.x) / ln * l,
                    cur.y + (next.y - cur.y) / ln * l
                )
                drawLine(col, a, cur, strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(col, cur, b, strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
            return@Canvas
        }
        // Cadre flottant DÉCALÉ : on l'affiche aussi quand un quad a déjà été vu (sinon l'offset
        // deviendrait invisible dès le premier verrou, alors qu'il est LA position de visée en
        // RECHERCHE). Aucun dessin quand il est au centre : le réticule d'origine suffit.
        val ffo = floatPos.value
        if (held == null && frameState.value == null &&
            (kotlin.math.abs(ffo.x) > 1f || kotlin.math.abs(ffo.y) > 1f)
        ) {
            val c2 = androidx.compose.ui.geometry.Offset(size.width / 2f + ffo.x, size.height / 2f + ffo.y)
            drawSearchReticle(c2, 34.dp.toPx())
            drawCircle(Color(0xFFFFC400).copy(alpha = RETICLE_ORIGIN_ALPHA), radius = 2.5.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f))
            return@Canvas
        }
        if (held == null && meta.value == null) {
            // Recherche de contours : réticule pointillé (ambre) = centre de visée. En RECHERCHE il
            // est FLOTTANT : sa position est le centre de l'écran + l'offset gyro (inertie,
            // aimantation sur les filets) — il suit le contenu quand on pivote franchement.
            val fo = floatPos.value
            val c = androidx.compose.ui.geometry.Offset(size.width / 2f + fo.x, size.height / 2f + fo.y)
            // Repère du centre de l'objectif : un point discret rappelle d'où le cadre est parti
            // (sans lui, un cadre décalé se lit comme un bug de cadrage).
            if (kotlin.math.abs(fo.x) > 1f || kotlin.math.abs(fo.y) > 1f) {
                drawCircle(
                    Color(0xFFFFC400).copy(alpha = RETICLE_ORIGIN_ALPHA), radius = 2.5.dp.toPx(),
                    center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f)
                )
            }
            drawSearchReticle(c, 34.dp.toPx())
            return@Canvas
        }
        val o = out
        val m = meta.value
        if (held == null && (o == null || m == null)) return@Canvas
        // Le tracker sort déjà des coordonnées ÉCRAN (quad projeté en amont) : aucune projection ici.
        val mapped = held?.map { androidx.compose.ui.geometry.Offset(it.x, it.y) }
            ?: List(4) { androidx.compose.ui.geometry.Offset(o!!.x[it * 2], o!!.x[it * 2 + 1]) }
        val alpha = if (held != null) 1f else o!!.alpha
        val approx = m?.approx ?: false
        // P5.1 — cadre gelé : ambre + pointillés, pour que l'immobilité soit lue comme un ÉTAT
        // voulu et non comme une détection perdue (la chip d'état affiche « Cadre gelé »).
        val frozenNow = held == null && o!!.frozen
        val col = when {
            held != null -> Color(0xFF00E5FF)
            frozenNow -> Color(0xFFFFC400)
            m!!.approx -> Color(0xFFFF9800)      // approximé : orange, jamais vert/cyan
            m.lockState == com.ric.scantoutv5.DocLockState.SEARCH -> Color(0xFFFFC400) // recherche : ambre
            m.aligned -> Color(0xFF00E676)
            else -> Color(0xFF00E5FF)
        }.copy(alpha = alpha)
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(mapped[0].x, mapped[0].y)
            for (i in 1 until 4) lineTo(mapped[i].x, mapped[i].y)
            close()
        }
        val strokeDash = approx || frozenNow
        drawPath(path, color = col.copy(alpha = col.alpha * (if (approx) 0.9f else 0.28f)),
            style = if (strokeDash) {
                androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 2.5.dp.toPx(),
                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(14f, 10f))
                )
            } else {
                androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
            })
        // P5.1 — badge « gelé » DANS le cadre : pictogramme pause sur pastille sombre. Redondant
        // avec la chip d'état exprès : le gel est un état modal, il doit se voir sans lire le texte.
        if (frozenNow) {
            var cx = 0f; var cy = 0f
            mapped.forEach { cx += it.x; cy += it.y }
            val c = Offset(cx / 4f, cy / 4f)
            drawCircle(Color(0x8A05070F), radius = 15.dp.toPx(), center = c)
            val bh = 14.dp.toPx()
            val bw = 3.5.dp.toPx()
            drawLine(Color(0xFFFFC400), Offset(c.x - 4.dp.toPx(), c.y - bh / 2f), Offset(c.x - 4.dp.toPx(), c.y + bh / 2f),
                strokeWidth = bw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(Color(0xFFFFC400), Offset(c.x + 4.dp.toPx(), c.y - bh / 2f), Offset(c.x + 4.dp.toPx(), c.y + bh / 2f),
                strokeWidth = bw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
        // P2.1 — état LOST : correction gelée à 60 % d'opacité ⇒ indicateur explicite au centre du
        // cadre, pour que l'utilisateur voie que le cadre n'est plus mesuré (jamais mentir).
        if (held == null && o!!.state == OverlayTracker.State.LOST) {
            var cx = 0f; var cy = 0f
            mapped.forEach { cx += it.x; cy += it.y }
            val badge = androidx.compose.ui.geometry.Offset(cx / 4f, cy / 4f)
            val amber = Color(0xFFFFC400).copy(alpha = 0.9f)
            drawCircle(amber, radius = 5.dp.toPx(), center = badge)
            drawCircle(amber, radius = 13.dp.toPx(), center = badge,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
        }
        if (approx) {
            for (p in mapped) drawCircle(col, radius = 3.dp.toPx(), center = p)
            for (p in mapped) {
                drawCircle(Color.White.copy(alpha = 0.92f), radius = 11.dp.toPx(), center = p)
                drawCircle(Color(0xFF00E5FF), radius = 11.dp.toPx(), center = p,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx()))
            }
            return@Canvas
        }
        // équerres de cadrage aux 4 coins (halo + trait net)
        val arm = 26.dp.toPx()
        val stroke = 4.dp.toPx()
        val halo = 6.5.dp.toPx()
        for (i in 0 until 4) {
            val p = mapped[i]
            val prev = mapped[(i + 3) % 4]
            val nxt = mapped[(i + 1) % 4]
            val vPrev = prev - p; val vNext = nxt - p
            val lPrev = kotlin.math.hypot(vPrev.x, vPrev.y)
            val lNext = kotlin.math.hypot(vNext.x, vNext.y)
            if (lPrev < 1f || lNext < 1f) continue
            val uPrev = androidx.compose.ui.geometry.Offset(vPrev.x / lPrev, vPrev.y / lPrev)
            val uNext = androidx.compose.ui.geometry.Offset(vNext.x / lNext, vNext.y / lNext)
            val a = androidx.compose.ui.geometry.Offset(p.x + uPrev.x * arm, p.y + uPrev.y * arm)
            val b = androidx.compose.ui.geometry.Offset(p.x + uNext.x * arm, p.y + uNext.y * arm)
            listOf(halo to col.copy(alpha = col.alpha * 0.30f), stroke to col).forEach { (w, c) ->
                drawLine(c, a, p, strokeWidth = w, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(c, p, b, strokeWidth = w, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
            drawCircle(col, radius = 2.5.dp.toPx(), center = p)
        }
    }
}

/**
 * Surlignage du TRAIT ancré (double tap sur un long bord) : halo + trait ambre, extrémités en
 * pastilles, et deux ergots perpendiculaires au milieu (repère visuel « trait = axe »).
 * Aucun état de lissage : la position vient de l'analyseur (~20 fps), déjà suivie au flux optique.
 */
@Composable
private fun LineAnchorOverlay(lineState: androidx.compose.runtime.State<List<LineAnchorFrame>>, niveauLevel: Boolean? = null) {
    val frames = lineState.value
    androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
      for (frame in frames) {
        val mapped = DocGeometry.mapToView(
            listOf(frame.p0, frame.p1), frame.width, frame.height, size.width, size.height
        ).map { androidx.compose.ui.geometry.Offset(it.x, it.y) }
        if (mapped.size != 2) continue
        val a = mapped[0]
        val b = mapped[1]
        // Trait d'axe quand le tel est droit : vert transparent (validé, rien à corriger).
        val col = if (frame.axis && niveauLevel == true) Color(0x5500E676) else if (frame.axis) Color(0xFFFFC400) else Color(0xFFFF9100)
        // halo large puis trait net
        drawLine(col.copy(alpha = 0.22f), a, b, strokeWidth = 16.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(col, a, b, strokeWidth = 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        // extrémités
        drawCircle(col, radius = 4.5.dp.toPx(), center = a)
        drawCircle(col, radius = 4.5.dp.toPx(), center = b)
        // ergots perpendiculaires au milieu du segment (axe de calage)
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = kotlin.math.hypot(dx, dy)
        if (len > 1f) {
            val nx = -dy / len
            val ny = dx / len
            val mid = androidx.compose.ui.geometry.Offset((a.x + b.x) / 2f, (a.y + b.y) / 2f)
            val arm = 10.dp.toPx()
            drawLine(
                col.copy(alpha = 0.85f),
                androidx.compose.ui.geometry.Offset(mid.x - nx * arm, mid.y - ny * arm),
                androidx.compose.ui.geometry.Offset(mid.x + nx * arm, mid.y + ny * arm),
                strokeWidth = 2.dp.toPx(),
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        }
      }
    }
}

/**
 * Guides magnétiques : deux filets ambre en pointillés longs, traversant l'écran, aimantés sur les
 * arêtes fortes de l'image (bords de feuille/ticket, colonnes et lignes de texte).
 *
 * Outil de CADRAGE : aucun tap, aucun verrou, aucune haptique. L'analyseur ne publie des guides
 * qu'en RECHERCHE et les efface (flux null) dès qu'un quad fermé ou approximé apparaît.
 */
@Composable
private fun GuideOverlay(
    guideState: androidx.compose.runtime.State<GuideFrame?>,
    alignedState: androidx.compose.runtime.State<Int>? = null
) {
    androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
        val g = guideState.value ?: return@Canvas
        if (g.width <= 0 || g.height <= 0) return@Canvas
        val vw = size.width
        val vh = size.height
        if (vw <= 0f || vh <= 0f) return@Canvas
        if (g.v == null && g.h == null) return@Canvas
        val mask = alignedState?.value ?: 0
        // Lisibilité (retour Ric : invisibles sur fond clair) : alpha plein, trait 3,5 dp et halo
        // sombre — un filet ambre mince se perdait sur un mur blanc.
        val amber = Color(0xFFFFC400)
        val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(26f, 16f), 0f)
        val style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.5.dp.toPx(), pathEffect = dash)
        val haloStyle = androidx.compose.ui.graphics.drawscope.Stroke(
            width = 7.dp.toPx(), pathEffect = dash
        )
        fun chevrons(center: androidx.compose.ui.geometry.Offset, vertical: Boolean, on: Boolean) {
            if (!on) return
            // « Calé sur le filet » : deux chevrons verts plein, à 1/4 et 3/4 du filet. Affichés
            // seulement quand le cadre est RÉELLEMENT dessus (masque calculé avec le seuil de
            // 2,5 % de diagonale), pas dès qu'il entre dans la zone d'attraction de 8 % (revue N6).
            val col = Color(0xFF00E676)
            val arm = 9.dp.toPx()
            for (f in floatArrayOf(0.25f, 0.75f)) {
                val c = if (vertical) androidx.compose.ui.geometry.Offset(center.x, vh * f)
                else androidx.compose.ui.geometry.Offset(vw * f, center.y)
                if (vertical) {
                    drawLine(col, androidx.compose.ui.geometry.Offset(c.x - arm, c.y - arm),
                        androidx.compose.ui.geometry.Offset(c.x, c.y), strokeWidth = 2.5.dp.toPx())
                    drawLine(col, androidx.compose.ui.geometry.Offset(c.x + arm, c.y - arm),
                        androidx.compose.ui.geometry.Offset(c.x, c.y), strokeWidth = 2.5.dp.toPx())
                } else {
                    drawLine(col, androidx.compose.ui.geometry.Offset(c.x - arm, c.y - arm),
                        androidx.compose.ui.geometry.Offset(c.x, c.y), strokeWidth = 2.5.dp.toPx())
                    drawLine(col, androidx.compose.ui.geometry.Offset(c.x - arm, c.y + arm),
                        androidx.compose.ui.geometry.Offset(c.x, c.y), strokeWidth = 2.5.dp.toPx())
                }
            }
        }
        // Même projection que le quad (PreviewView FILL_CENTER) : 1 point suffit pour un filet droit.
        g.v?.let { x ->
            val p = DocGeometry.mapToView(
                listOf(Pt(x, g.height / 2f)), g.width, g.height, vw, vh
            ).firstOrNull()
            if (p != null) {
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(p.x, 0f)
                    lineTo(p.x, vh)
                }
                drawPath(path, color = Color.Black.copy(alpha = 0.35f), style = haloStyle)
                drawPath(path, color = amber, style = style)
                chevrons(androidx.compose.ui.geometry.Offset(p.x, p.y), vertical = true, on = (mask and 1) != 0)
            }
        }
        g.h?.let { y ->
            val p = DocGeometry.mapToView(
                listOf(Pt(g.width / 2f, y)), g.width, g.height, vw, vh
            ).firstOrNull()
            if (p != null) {
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(0f, p.y)
                    lineTo(vw, p.y)
                }
                drawPath(path, color = Color.Black.copy(alpha = 0.35f), style = haloStyle)
                drawPath(path, color = amber, style = style)
                chevrons(androidx.compose.ui.geometry.Offset(p.x, p.y), vertical = false, on = (mask and 2) != 0)
            }
        }
    }
}

/**
 * Petit cadenas « bac à sable » dessiné en Canvas : corps arrondi + anse en arc.
 * Aucun drawable n'est ajouté au projet (contrainte du lot verrouillage de cible).
 */
@Composable
private fun LockGlyph(color: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val bodyTop = h * 0.44f
        // anse : demi-arc ouvert au-dessus du corps
        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(w * 0.24f, h * 0.04f),
            size = androidx.compose.ui.geometry.Size(w * 0.52f, h * 0.56f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = h * 0.13f,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        )
        // corps arrondi (cadenas fermé)
        drawRoundRect(
            color = color,
            topLeft = androidx.compose.ui.geometry.Offset(0f, bodyTop),
            size = androidx.compose.ui.geometry.Size(w, h - bodyTop),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.25f, w * 0.25f)
        )
    }
}

/**
 * Aimantation d'un coin de cadre pendant le drag : candidat le plus proche parmi
 *  - les filets magnétiques (GuideFrame.v / .h), projetés en repère vue ;
 *  - les traits ancrés (LineAnchorFrame), projection point→segment.
 * Seuil [maxDist] en px écran. Renvoie le point inchangé si rien n'est à portée.
 */
private fun snapCorner(p: Pt, root: androidx.compose.ui.unit.IntSize, lines: List<LineAnchorFrame>, guides: GuideFrame?, candidate: List<Pt>?, maxDist: Float): Pt {
    val vw = root.width.toFloat(); val vh = root.height.toFloat()
    if (vw <= 0f || vh <= 0f) return p
    var bestX = p.x; var bestY = p.y; var bestD = maxDist
    // 1) Filets filets H/V : accroche par axe indépendant.
    guides?.let { g ->
        if (g.width > 0 && g.height > 0) {
            g.v?.let { gx ->
                DocGeometry.mapToView(listOf(Pt(gx, g.height / 2f)), g.width, g.height, vw, vh).firstOrNull()?.let { m ->
                    val d = kotlin.math.abs(m.x - p.x)
                    if (d < bestD) { bestD = d; bestX = m.x }
                }
            }
            g.h?.let { gy ->
                DocGeometry.mapToView(listOf(Pt(g.width / 2f, gy)), g.width, g.height, vw, vh).firstOrNull()?.let { m ->
                    val d = kotlin.math.abs(m.y - p.y)
                    if (d < bestD) { bestD = d; bestY = m.y }
                }
            }
        }
    }
    // 2) Bords du candidat détecté (même non validé) : projection orthogonale sur ses 4 arêtes.
    if (candidate != null && candidate.size == 4) {
        for (i in 0 until 4) {
            val a = candidate[i]; val b = candidate[(i + 1) % 4]
            val dx = b.x - a.x; val dy = b.y - a.y
            val len2 = dx * dx + dy * dy
            if (len2 < 1f) continue
            val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
            val px = a.x + t * dx; val py = a.y + t * dy
            val d = kotlin.math.hypot(p.x - px, p.y - py)
            if (d < bestD) { bestD = d; bestX = px; bestY = py }
        }
    }
    // 3) Traits ancrés : projection orthogonale sur le segment (les deux axes bougent ensemble).
    for (l in lines) {
        val m = DocGeometry.mapToView(listOf(l.p0, l.p1), l.width, l.height, vw, vh)
        if (m.size != 2) continue
        val ax = m[0].x; val ay = m[0].y
        val bx = m[1].x; val by = m[1].y
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        if (len2 < 1f) continue
        var t = ((p.x - ax) * dx + (p.y - ay) * dy) / len2
        t = t.coerceIn(0f, 1f)
        val px = ax + t * dx; val py = ay + t * dy
        val d = kotlin.math.hypot(p.x - px, p.y - py)
        if (d < bestD) { bestD = d; bestX = px; bestY = py }
    }
    return Pt(bestX, bestY)
}

/**
 * Aimantation translation (cadre entier) vers le bord d'un candidat quad : recale dx (arêtes
 * quasi-verticales) et dy (arêtes quasi-horizontales) sur l'arête en vis-à-vis la plus proche,
 * indépendamment. Renvoie le décalage à ajouter (0f si rien à portée).
 */
private fun candidateAxisSnap(q: List<Pt>, candidate: List<Pt>?, maxDist: Float): Pair<Float, Float> {
    if (candidate == null || candidate.size != 4 || q.size != 4) return 0f to 0f
    fun edgeDir(a: Pt, b: Pt) = kotlin.math.abs(a.x - b.x) <= kotlin.math.abs(a.y - b.y) // true = quasi-verticale
    // arêtes quasi-verticales → alignement en X ; quasi-horizontales → en Y
    val heldV = listOf(Pair(0, 3), Pair(1, 2)) // (haut-gauche..bas-gauche, haut-droite..bas-droite) approx
    val heldH = listOf(Pair(0, 1), Pair(3, 2))
    var bestDx = 0f; var bestDxD = maxDist
    var bestDy = 0f; var bestDyD = maxDist
    for (i in 0 until 4) {
        val j = (i + 1) % 4
        val ca = candidate[i]; val cb = candidate[j]
        if (edgeDir(ca, cb) && (kotlin.math.abs((cb.y - ca.y)) > 40f)) {
            val cx = (ca.x + cb.x) / 2f
            for ((a, b) in heldV) {
                val hx = (q[a].x + q[b].x) / 2f
                val d = kotlin.math.abs(cx - hx)
                if (d < bestDxD) { bestDxD = d; bestDx = cx - hx }
            }
        } else if (!edgeDir(ca, cb) && kotlin.math.abs(cb.x - ca.x) > 40f) {
            val cy = (ca.y + cb.y) / 2f
            for ((a, b) in heldH) {
                val hy = (q[a].y + q[b].y) / 2f
                val d = kotlin.math.abs(cy - hy)
                if (d < bestDyD) { bestDyD = d; bestDy = cy - hy }
            }
        }
    }
    return bestDx to bestDy
}

/** Dernier cadre dessiné, retenu quelques centaines de ms (anti-clignotement du verrou). */
private class SimpleHold {
    val x = FloatArray(4)
    val y = FloatArray(4)
    val at = longArrayOf(0L)
    /** 0 = rien, 1 = analyse en cours (orange), 2 = accroche ferme (vert). */
    val etat = intArrayOf(0)
}
