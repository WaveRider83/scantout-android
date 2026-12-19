package com.ric.scantoutv5

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import org.opencv.android.OpenCVLoader
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Core
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfInt
import org.opencv.core.Point
import org.opencv.core.MatOfPoint2f
import org.opencv.core.MatOfInt4
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.CLAHE
import org.opencv.imgproc.Imgproc
import org.opencv.video.Video
import java.util.Locale

/**
 * Quad détecté, exprimé dans l'image redressée (repère écran) + état d'alignement.
 * [width]/[height] = dimensions de l'image redressée (base de projection vers la vue).
 */
data class DocFrame(
    val quad: List<Pt>,
    val width: Int,
    val height: Int,
    val tiltDeg: Float,
    val aligned: Boolean,
    /** Variance du Laplacien (netteté) ; NaN hors OpenCV. */
    val sharpness: Float = Float.NaN,
    /** Verrou de cible : RECHERCHE → CADÉ → VERROUILLÉ. */
    val lockState: DocLockState = DocLockState.SEARCH,
    /** Âge du verrou en ms (0 hors VERROUILLÉ). */
    val lockAgeMs: Long = 0L,
    /**
     * Quad APPROXIMÉ (contour ouvert) : aucune haptique dédiée ni capture ni AF automatique
     * (`QuadMapping.fiable` l'exclut). Depuis le mode unique relâché il PEUT faire avancer la
     * machine de verrou, à condition d'être cohérent d'une frame à l'autre (voir
     * `approxLockable` / `isApproxStable` dans l'analyseur).
     */
    val approx: Boolean = false,
    /** true si ce quad est issu d'un ancrage manuel (double tap), pas de la détection auto. */
    val manual: Boolean = false,
    /** Horodatage `elapsedRealtimeNanos` de la publication vers l'UI (mesure latence main→draw). */
    val postNs: Long = 0L,
    /**
     * Horodatage `elapsedRealtimeNanos` de la PRISE DE VUE de l'image analysée
     * (`ImageProxy.imageInfo.timestamp`, même base d'horloge). 0 = inconnu (ML Kit, frames
     * synthétiques) : les consommateurs doivent alors retomber sur leur propre horloge.
     */
    val imageNs: Long = 0L,
    /**
     * Rotation (degrés, `ImageProxy.imageInfo.rotationDegrees`) de la trame dont est issu [quad] :
     * l'image redressée est tournée d'autant par rapport au capteur. Nécessaire au remap d'axes de
     * la projection gyro (P1.3). 0 = inconnu / déjà dans le repère capteur.
     */
    val rotDeg: Int = 0,
    /**
     * Confiance de forme PAR COIN (P3), même ordre que [quad] : 0 = coin non observé (occulté,
     * flou, inventé par approxPolyDP), 1 = arêtes adjacentes entièrement couvertes par un contour.
     * Calculée par [DocGeometry.cornerSupport].
     *
     * Sémantique du défaut : tableau de ZÉROS = confiance INCONNUE (producteur qui ne la calcule
     * pas : ML Kit, quads manuels non suivis) — le consommateur doit alors traiter les quatre coins
     * comme également dignes de foi (poids neutre), pas comme des coins morts.
     *
     * Note : `FloatArray` ⇒ l'égalité structurelle de cette data class devient une égalité de
     * RÉFÉRENCE dès que `conf` est fourni. Deux frames de contenu identique ne sont donc plus
     * `==`, ce qui peut seulement autoriser une recomposition Compose de plus (jamais une de
     * moins) ; aucun code ne décide sur l'égalité de [DocFrame].
     */
    val conf: FloatArray = FloatArray(4),
)

/**
 * Candidat quad de la détection : géométrie, score de forme et confiance par coin.
 * Le type (au lieu du `Pair<List<Pt>, Double>` historique) existe pour transporter [conf] du
 * contour jusqu'au quad publié sans avoir à recalculer le support une seconde fois.
 */
class QuadCand(
    val pts: List<Pt>,
    val score: Double,
    /** Confiance par coin ∈ [0,1], null si non calculée. */
    val conf: FloatArray? = null
)

/** Machine d'état du verrou de cible : recherche libre, puis cadre, puis cible tenue. */
enum class DocLockState { SEARCH, FRAMED, LOCKED }

/**
 * Trait rectiligne ancré par double tap, exprimé en repère ÉCRAN (redressé) pour l'overlay.
 * [axis] = trait quasi horizontal/vertical (fiable comme axe de redressement du cadre) ;
 * sinon le trait n'est qu'un repère visuel (bande de recherche + surlignage).
 */
data class LineAnchorFrame(
    val p0: Pt,
    val p1: Pt,
    val width: Int,
    val height: Int,
    val axis: Boolean
)

/**
 * Guides magnétiques (filets H/V) en repère ÉCRAN (image redressée) : [v] = x du filet vertical,
 * [h] = y du filet horizontal, null quand aucune arête crédible n'a été trouvée sur cet axe.
 *
 * Outil d'ALIGNEMENT uniquement : jamais un quad, jamais un verrou, jamais de haptique ni de tap.
 * [width]/[height] sont les dimensions de l'image redressée (même base de projection que
 * [DocFrame]) et servent à projeter le filet dans la vue ([DocGeometry.mapToView]).
 */
data class GuideFrame(
    val v: Float?,
    val h: Float?,
    val width: Int,
    val height: Int
)

/**
 * Analyseur CameraX OpenCV : Canny + contours → plus grand quad convexe ≥ 4 coins.
 *
 * Chemin OFF : [enabled] = false ⇒ la frame est fermée immédiatement, aucun Mat alloué, aucun
 * appel OpenCV (coût = un booléen par frame). Les Mats sont réutilisés d'une frame à l'autre.
 * Le résultat est publié sur le thread principal (cadence mesurée par [DocLatency]).
 */
class DocAnalyzer(
    private val onFrame: (DocFrame?) -> Unit,
    private val onLine: (List<LineAnchorFrame>) -> Unit = {},
    private val onGuides: (GuideFrame?) -> Unit = {},
    private val onMagnet: (MagnetInfo) -> Unit = {},
    private val onManualQuadApplied: () -> Unit = {},
    private val onCandidate: (List<Pt>?) -> Unit = {}
) : ImageAnalysis.Analyzer, AutoCloseable {
    /** Sonde drag (aimantation) : si non nulle, publie le meilleur candidat quad (repère ÉCRAN) toutes les 3 frames. */
    @Volatile private var probeView: FloatArray? = null
    /** Active/coupe la sonde de drag ; viewW/viewH en px vue. */
    fun requestDragProbe(viewW: Float, viewH: Float, active: Boolean) {
        probeView = if (active) floatArrayOf(viewW, viewH) else null
        if (!active) main.post { if (!closed) onCandidate(null) }
    }

    @Volatile
    var enabled: Boolean = false


    private val main = Handler(Looper.getMainLooper())
    private var lastAttemptAt = 0L
    /** `imageInfo.timestamp` de l'image en cours d'analyse (base elapsedRealtimeNanos). */
    private var imageTsNs = 0L
    private var lastValidAt = 0L
    private var lastEmitted: DocFrame? = null
    private var lastLogAt = 0L

    @Volatile
    private var closed = false
    private var openCvState = 0 // 0 = pas tenté, 1 = OK, -1 = échec

    private var gray: Mat? = null
    private var blurred: Mat? = null
    private var edges: Mat? = null
    private var enhanced: Mat? = null
    // Alloués après chargement de la lib native (Mat/Imgproc lèvent UnsatisfiedLinkError avant).
    private var hierarchy: Mat? = null
    private var kernel: Mat? = null
    private var adaptive: Mat? = null
    private var lap: Mat? = null
    private var clahe: CLAHE? = null
    // Stabilisation inter-frames du quad cible (évite les sauts de cible)
    private var lastQuad: List<Pt>? = null
    private var lastQuadRot = -1
    private var lastQuadAt = 0L
    /** Voie de détection retenue à la dernière frame (canny / adaptive / approx), pour le log. */
    private var lastPath = "none"
    private var rejArea = 0
    private var rejShape = 0
    private var seenContours = 0
    /** Compteur de frames analysées (index des lignes `detect[n]`). */
    private var frameCount = 0L
    /**
     * Log plein régime : les [BURST_FRAMES] premières frames sont journalisées à chaque analyse
     * (mesure de la médiane sur 20 frames consécutives), puis 1 ligne/s comme avant.
     */
    private var logBurst = BURST_FRAMES
    // Verrou de cible : RECHERCHE → CADÉ (>= 4 frames) → VERROUILLÉ (>= 500 ms de CADÉ)
    private var lockState = DocLockState.SEARCH
    private var seenStreak = 0
    private var framedAt = 0L
    private var lockedAt = 0L
    /** Quads FERMÉS stabilisés récents (critère de stabilité du verrou progressif). */
    private val lockHist = ArrayList<List<Pt>>()
    /** Dernière frame où une cible était valide (perte du verrou mesurée en DURÉE, pas en frames). */
    private var lastValidStepAt = 0L
    /** Horodatage de la 1re frame valide de la série courante (mesure d'acquisition du verrou). */
    private var seenSinceAt = 0L
    /** Nombre de paliers de recherche consommés par la dernière acquisition initiale (mesure R5). */
    private var acquireSteps = 0
    /**
     * Candidats de la dernière frame, avec leurs DEUX repères (une seule liste par frame, revue
     * B3-c) : `.first` = candidat en repère CAPTEUR brut (celui de [lastQuad], du verrouillage au
     * tap et de la continuité magnétique), `.second` = ses sommets en repère ÉCRAN/redressé (hit-test
     * du tap et accroche magnétique, comme le centre du cadre flottant).
     */
    private var lastCandsUpright: List<Pair<QuadCand, List<Pt>>> = emptyList()
    /**
     * Centre du cadre flottant (px image REDRESSÉE, même repère que [DocFrame.quad]) poussé par
     * l'overlay. `NaN` = cadre flottant inactif (overlay démonté, mode OFF) : aucune accroche.
     */
    @Volatile private var floatCenterX = Float.NaN
    @Volatile private var floatCenterY = Float.NaN
    /** Dimensions (px) de l'image redressée de la dernière frame analysée ; 0 = inconnu. */
    @Volatile private var uprightW = 0
    @Volatile private var uprightH = 0
    /** Rotation (degrés) appliquée pour passer de l'image brute à l'image redressée. */
    @Volatile private var uprightRot = 0
    /** Candidat retenu par l'accroche magnétique à la frame courante. */
    private var magnetCand: QuadCand? = null
    private var magnetCandUpright: List<Pt>? = null
    /**
     * Continuité inter-frames du candidat magnétique : un candidat n'est adopté comme cible
     * qu'après [MagneticSnap.STABLE_FRAMES] frames cohérentes et dans le rayon du quad suivi.
     * Remis à zéro hors RECHERCHE et hors zone.
     */
    private val magnetGate = MagnetCandGate()
    private var magnetInZone = false
    private var magnetArmedAt = 0L
    private var magnetLockSent = false
    /** Quad approximé de la frame PRÉCÉDENTE (repère capteur) : cohérence inter-frames du mode ouvert. */
    private var lastApprox: List<Pt>? = null
    private var lastApproxAt = 0L
    /** Confiance par coin du dernier quad publié par [stabilize] (null = inconnue). */
    private var lastConf: FloatArray? = null
    /** Quad approximé de la dernière frame (contour ouvert), null quand un quad fermé est trouvé. */
    private var approxQuad: List<Pt>? = null
    /** Compteur de frames pour le throttle du calcul de netteté. */
    private var sharpTick = 0L
    /** Dernière netteté mesurée (variance du Laplacien), recalculée 1 frame sur [SHARPNESS_EVERY]. */
    private var lastSharpness = Float.NaN
    /** Trame grise précédente (clone) pour le suivi LK des coins en VERROUILLÉ. */
    private var lkPrev: Mat? = null
    /** Tampon de ligne réutilisé pour la copie du plan Y (aucune allocation par frame). */
    private var rowBuf: ByteArray? = null
    /** Tampon de ligne de la trame réduite (demi-résolution, VERROUILLÉ). */
    private var rowBufHalf: ByteArray? = null
    /**
     * Trame grise RÉDUITE (÷2 en largeur et hauteur), remplie dans la même passe de copie que
     * [gray] : la détection en VERROUILLÉ coûte 4× moins de pixels sans payer de resize.
     * [gray] reste en pleine résolution (LK, netteté, Hough).
     */
    private var grayHalf: Mat? = null
    /** Jeux de matrices de travail du balayage (plein cadre + réduit), voir [findQuadCandidates]. */
    private var fullSetCache: SweepSet? = null
    private var halfSetCache: SweepSet? = null
    private var halfSetW = 0
    private var halfSetH = 0
    /** Vrai si le dernier balayage a tourné sur la trame réduite (coordonnées à ×2). */
    private var lastSweepHalf = false
    /** Masque des passes Canny réellement lancées à la dernière frame (bits 0..2). */
    private var sweepMask = 0
    /** Passes Canny sautées par le throttle depuis le démarrage (mesure). */
    private var sweepSkippedPasses = 0L
    /** Frames où le balayage a été suspendu (rotation rapide) depuis le démarrage (mesure). */
    private var sweepSuspendedFrames = 0L
    /** Début de la rotation rapide en cours (`elapsedRealtimeNanos`), 0 = pas de rotation rapide. */
    @Volatile private var fastSinceNs = 0L
    /** Fenêtre glissante des durées de pipeline (ms) pour moyenner + p95 dans les logs. */
    private val perfRing = FloatArray(PERF_WINDOW)
    private var perfCount = 0
    private var perfIndex = 0
    /**
     * Marge appliquée au cadre PUBLIÉ, en % de sa taille (positive = plus large). Réglée depuis
     * les préférences utilisateur ; n'influence pas la détection elle-même, seulement le cadre
     * affiché et celui transmis, pour que l'utilisateur puisse cadrer un peu plus serré ou plus
     * large selon les tickets.
     */
    @Volatile var frameMarginPct: Float = 0f

    /** Tap en attente (repère image redressée), consommé par [analyze]. */
    private var pendingLockAt: Pt? = null
    /** Trame de l'analyse courante, pour la re-détection locale d'un tap sans candidat. */
    private var tapSrc: org.opencv.core.Mat? = null
    @Volatile
    private var pendingUnlock = false

    // --- Coins manuels (double tap) : l'utilisateur pose 4 coins, suivi Lucas-Kanade ---
    @Volatile private var pendingAutoSelect: FloatArray? = null  // viewX, viewY, viewW, viewH
    @Volatile private var pendingManualClear = false
    @Volatile private var pendingSetManualQuad: FloatArray? = null  // 8 coords vue + viewW, viewH
    private var manualReanchorTick = 0L
    private val MANUAL_REANCHOR_EVERY = 20L
    private val MANUAL_REANCHOR_BLEND = 0.6f
    private val manualPts = ArrayList<Pt>(4)                     // repère capteur (brut)
    private var manualPrev: Mat? = null
    private var manualLost = IntArray(4)
    /** Horodatage de la perte de chaque coin (0 = vu) : abandon après [MANUAL_LOST_MS]. */
    private var manualLostAt = LongArray(4)
    private var manualLockedAt = 0L

    // --- Trait ancré (double tap sur un long bord, HoughLinesP) : UN SEUL trait, suivi LK ---
    @Volatile private var pendingLineClear = false
    /** Trait ancré actif. Repère CAPTEUR : 2 points INTÉRIEURS (25 % et 75 % du segment ancré). */
    /** Angle non orienté d'un segment, normalisé [0, 180) — un trait n'a pas de sens. */
    private fun lineAngle(a: Pt, b: Pt): Float {
        var deg = Math.toDegrees(kotlin.math.atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat()
        deg = ((deg % 180f) + 180f) % 180f
        return deg
    }

    /** Écart angulaire minimal entre 2 angles de droite, [0, 90]. */
    private fun angleDiffDeg(a: Float, b: Float): Float {
        var d = kotlin.math.abs(a - b) % 180f
        if (d > 90f) d = 180f - d
        return d
    }

    /** Angle du trait dans le repère REDRESSÉ (invariant à la rotation du téléphone). */
    private fun angleInUpright(a: Pt, b: Pt, rotationDeg: Int, srcW: Int, srcH: Int): Float {
        val up = DocGeometry.rotateToUpright(listOf(a, b), rotationDeg, srcW, srcH).first
        return lineAngle(up[0], up[1])
    }

    /** Trait ancré (multi-trait) : chaque ancre suit ses 2 points intérieurs (25/75 %). */
    private class LineAnchor(var a: Pt, var b: Pt) {
        var prev: Mat? = null
        var lost = 0
        var reanchorTick = 0L
        /** Angle du trait (repère redressé) à l'ancrage — référence pour la détection de dérive. NaN = non initialisé. */
        var baseAngle: Float = Float.NaN
    }
    private val lineAnchors = ArrayList<LineAnchor>()
    private val MAX_LINE_ANCHORS = 4
    private var lineWasEmitted = false
    // --- Guides magnétiques (filets H/V aimantés sur les arêtes) ---
    /** Profils d'énergie d'arêtes (moyenne Canny par colonne / par ligne), réutilisés par frame. */
    private var guideCols = FloatArray(0)
    private var guideRows = FloatArray(0)
    private var guideColMat: Mat? = null
    private var guideRowMat: Mat? = null
    /** Résultat des guides de la frame courante (repère écran) ; null = pas d'arête crédible. */
    private var guideV: Float? = null
    private var guideH: Float? = null
    /** Vrai si [guideV]/[guideH] sont exploitables pour CETTE frame (profils calculés ou réutilisés). */
    private var guideComputed = false
    private var guideWasEmitted = false
    /** Coût mesuré du calcul des guides (ms) — journalisé et régulé par [guideBudget]. */
    private var guideMs = 0.0
    private val guideBudget = GuideBudget()
    /** Rotation de l'image courante (repère capteur → écran), pour les guides calculés au fond. */
    private var imageRotDeg = 0
    /** Palier d'élargissement de la bande de recherche autour du trait (>= size ⇒ pleine image). */
    private var bandStep = 0
    /** Palier de recherche partant du centre (ou du trait) puis s'élargissant. */
    private var centerStep = 0

    /**
     * Tap sur le preview (coordonnées de l'image redressée) : verrouille le candidat sous le doigt,
     * ou libère la cible si le tap ne tombe sur aucun candidat. La requête est appliquée sur le
     * thread d'analyse, seul écrivain de l'état de suivi.
     */
    fun requestLockAt(uprightX: Float, uprightY: Float) {
        pendingLockAt = Pt(uprightX, uprightY)
    }

    /** Libère la cible suivie (tap hors de tout quad, ou plus rien à suivre). */
    fun requestUnlock() {
        pendingUnlock = true
    }

    /** Sélection auto : double tap sur l'objet → ancre un quad (candidat sous le doigt), sinon pose le 1er coin. */
    fun requestAutoSelect(viewX: Float, viewY: Float, viewW: Float, viewH: Float) {
        pendingAutoSelect = floatArrayOf(viewX, viewY, viewW, viewH)
    }

    /** Efface les coins manuels et repasse en détection automatique. */
    fun requestManualClear() {
        pendingManualClear = true
    }

    /** Pose directe d'un quad manuel (repère vue) : glisser/redimensionner tactile du cadre. */
    fun requestSetManualQuad(viewQuad: List<Pt>, viewW: Float, viewH: Float) {
        if (viewQuad.size != 4) return
        pendingSetManualQuad = floatArrayOf(
            viewQuad[0].x, viewQuad[0].y, viewQuad[1].x, viewQuad[1].y,
            viewQuad[2].x, viewQuad[2].y, viewQuad[3].x, viewQuad[3].y, viewW, viewH
        )
    }

    /** Détache le trait ancré (double tap sur le trait) : retour à la détection auto. */
    fun requestLineClear() {
        pendingLineClear = true
    }

    /**
     * Alimente la vitesse angulaire (rad/s, repère capteur) depuis le flux gyro **déjà abonné**
     * par l'UI (`ImuSource`) : sert uniquement à suspendre le balayage pendant une rotation
     * rapide. Appelé sur le thread « scantout-imu » ⇒ n'écrit que [fastSinceNs] (volatile).
     */
    fun updateMotion(wx: Float, wy: Float, wz: Float) {
        val mag = kotlin.math.sqrt(wx * wx + wy * wy + wz * wz)
        fastSinceNs = SweepPolicy.trackFast(fastSinceNs, mag, SystemClock.elapsedRealtimeNanos())
    }

    /**
     * Position du cadre flottant (px image REDRESSÉE), poussée par l'overlay à chaque vsync.
     * Consommée en RECHERCHE pour l'accroche magnétique : le premier candidat du balayage dont le
     * bord passe à moins de `MagneticSnap.SNAP_DIST_RATIO × diagonale` du centre du cadre devient
     * la cible préférée (verrouillage direct par le circuit habituel, sans tap).
     */
    fun setFloatingFrame(cx: Float, cy: Float) {
        floatCenterX = cx
        floatCenterY = cy
    }

    /** Cadre flottant inactif : plus d'accroche (changement de mode, sortie de l'écran caméra). */
    fun clearFloatingFrame() {
        floatCenterX = Float.NaN
        floatCenterY = Float.NaN
    }

    /** Dimensions (px) de l'image redressée de la dernière frame analysée (0 = pas encore de frame). */
    fun uprightWidth(): Int = uprightW
    fun uprightHeight(): Int = uprightH
    /** Rotation (degrés) de l'image redressée de la dernière frame (0 = inconnu). */
    fun uprightRotDeg(): Int = uprightRot

    /** Publication d'un signal d'accroche (transitions uniquement) sur le thread principal. */
    private fun emitMagnet(cx: Float, cy: Float, zoneEntry: Boolean, locked: Boolean, tick: Boolean = false) {
        val info = MagnetInfo(cx, cy, zoneEntry, locked, tick)
        main.post { if (!closed) onMagnet(info) }
    }

    /** « 101 » = passes Canny 1 et 3 lancées, 2 sautée par le throttle (bits masqués). */
    private fun maskStr(mask: Int): String =
        "${if (mask and 1 != 0) 1 else 0}${if (mask and 2 != 0) 1 else 0}${if (mask and 4 != 0) 1 else 0}"

    override fun analyze(image: ImageProxy) {
        var t0 = 0L
        try {
            if (!enabled || closed) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastAttemptAt < MIN_INTERVAL_MS) return
            lastAttemptAt = now
            if (!ensureOpenCv()) return

            t0 = SystemClock.elapsedRealtimeNanos()
            // Horodatage de prise de vue de CETTE image (base elapsedRealtimeNanos, comme t0) :
            // transporté jusqu'à l'overlay pour que le tracker raisonne sur la vraie base de temps
            // de la mesure et non sur l'heure du callback (voir DocFrame.imageNs).
            imageTsNs = image.imageInfo.timestamp
            DocLatency.add(DocLatency.K.IMG, image.imageInfo.timestamp, t0)
            // Un tap/double tap en attente force la détection PLEINE résolution (le hit-test a
            // besoin de candidats frais) ; sinon, en VERROUILLÉ, la détection tourne sur la trame
            // réduite (÷2) : LK ne se sert pas de cette résolution et l'acquisition est déjà faite.
            val wantTap = pendingAutoSelect != null || pendingLockAt != null || pendingUnlock
            val halfDetect = lockState == DocLockState.LOCKED && !wantTap
            val src = toGray(image, halfDetect) ?: return
            val rotationDeg = image.imageInfo.rotationDegrees
            imageRotDeg = rotationDeg
            // Guides : résultat remis à zéro à chaque frame ; seule la détection en RECHERCHE
            // (pleine résolution, balayage exécuté) le renseignera.
            guideComputed = false
            val srcW = src.cols()
            val srcH = src.rows()
            // Dimensions de l'image REDRESSÉE : base du repère publié à l'overlay (DocFrame) et du
            // cadre flottant (accroche magnétique) — l'UI en a besoin même en RECHERCHE, où aucun
            // DocFrame n'est publié.
            val swapDims = rotationDeg == 90 || rotationDeg == 270
            uprightW = if (swapDims) srcH else srcW
            uprightH = if (swapDims) srcW else srcH
            uprightRot = rotationDeg
            // Trait(s) ancré(s) : libération explicite demandée (changement de mode…).
            if (pendingLineClear) {
                pendingLineClear = false
                if (lineAnchors.isNotEmpty()) {
                    clearLineAnchors()
                    AppToast.post("Traits détachés")
                }
            }
            // S2 — décrochage unifié : secousse, tap hors cible… libèrent TOUT (verrou, coins
            // manuels, traits) en silence ; l'overlay qui disparaît est le seul feedback.
            // Consommé AVANT [handleManual], sinon un contour ancré survivait à la secousse.
            if (pendingUnlock) {
                pendingUnlock = false
                releaseAll()
            }
            // Sonde d'aimantation (drag en cours côté UI) : publie le meilleur candidat (repère écran),
            // sans interférer avec le suivi. 3 frames sur 4 sautées pour limiter le coût.
            probeView?.let { pv ->
                if (frameCount % 6L == 0L) {
                    try {
                        val useHalf = halfDetect && grayHalf != null
                        val detSrc = if (useHalf) grayHalf!! else src
                        val set = if (useHalf) halfSet(srcW, srcH) else fullSet()
                        val raw = if (set == null) emptyList() else findQuadCandidates(detSrc, set)
                        val best = raw.maxByOrNull { DocGeometry.polygonArea(it.pts) }
                        val qView = best?.let { c ->
                            val scaled = if (useHalf) c.pts.map { Pt(it.x * 2f, it.y * 2f) } else c.pts
                            val up = DocGeometry.rotateToUpright(scaled, rotationDeg, srcW, srcH).first
                            DocGeometry.mapToView(up, uprightW, uprightH, pv[0], pv[1])
                        }
                        main.post { if (!closed) onCandidate(qView) }
                    } catch (t: Throwable) {
                        Log.w(TAG, "sonde drag : ${t.message}")
                    }
                }
            }
            // Mode coins manuels prioritaire : suivi LK, court-circuite la détection auto.
            if (handleManual(now, rotationDeg, srcW, srcH, src)) { clearGuides(); return }
            // Trait ancré : suivi LK des 2 points intérieurs (25 % / 75 % du segment).
            if (lineAnchors.isNotEmpty()) for (anchor in lineAnchors) trackAnchorLine(src, anchor)
            // Balayage des traits perdus après le suivi (évite la modif pendant l'itération).
            val dead = lineAnchors.filter { it.lost > LINE_LOST_FRAMES }
            if (dead.isNotEmpty()) {
                dead.forEach { it.prev?.release() }
                lineAnchors.removeAll(dead.toSet())
                AppToast.post(if (lineAnchors.isEmpty()) "Trait perdu — retour à la détection auto" else "Un trait perdu — ${lineAnchors.size} restant(s)")
            }
            // Angle dévié (> LINE_ANGLE_KILL_DEG par rapport à l'ancrage) = trait mal suivi → on le retire.
            if (lineAnchors.isNotEmpty()) {
                val drifted = lineAnchors.filter { !it.baseAngle.isNaN() && angleDiffDeg(angleInUpright(it.a, it.b, rotationDeg, srcW, srcH), it.baseAngle) > LINE_ANGLE_KILL_DEG }
                if (drifted.isNotEmpty()) {
                    drifted.forEach { it.prev?.release() }
                    lineAnchors.removeAll(drifted.toSet())
                    AppToast.post(if (lineAnchors.isEmpty()) "Trait retiré (angle modifié)" else "Trait retiré (angle modifié) — ${lineAnchors.size} restant(s)")
                }
            }
            // Suivi LK en VERROUILLÉ : on saute la détection complète (CLAHE + bilateral + Canny +
            // seuillages) 2 frames sur 3 et on suit les 4 coins au flux optique ; une frame sur
            // [LK_REDETECT_EVERY] relance la détection pour recaler. Un tap/double tap en attente
            // force aussi la détection (le hit-test a besoin de candidats frais).
            val canTrack = !wantTap && lockState == DocLockState.LOCKED && lastQuad != null &&
                lastQuadRot == rotationDeg && lkPrev != null &&
                frameCount % LK_REDETECT_EVERY != 0L
            val tracked = if (canTrack) trackLockedQuad(src) else null
            if (tracked != null) lastPath = "lk"
            // Suspension du balayage en rotation rapide (|ω| > 1,5 rad/s pendant ≥ 300 ms) : en
            // mouvement, LK + prédiction portent le cadre ; balayer 3 passes Canny sur une image
            // floue ne rend rien et coûte plein tarif. Reprise immédiate au calme.
            val sweepOff = SweepPolicy.suspended(fastSinceNs, SystemClock.elapsedRealtimeNanos())
            val candidates = if (tracked == null) {
                if (sweepOff && !wantTap) {
                    // Balayage suspendu : aucun candidat frais, on garde le suivi / le HOLD.
                    sweepSuspendedFrames++
                    lastPath = "susp"
                    approxQuad = null
                    rejArea = 0; rejShape = 0; seenContours = 0
                    sweepMask = 0
                    emptyList()
                } else {
                    // Une trame réduite absente (dimension changée) ⇒ on reste en pleine résolution :
                    // le facteur ×2 ne doit être appliqué QUE si les coordonnées viennent du réduit.
                    val useHalf = halfDetect && grayHalf != null
                    val detSrc = if (useHalf) grayHalf ?: src else src
                    val set = if (useHalf) halfSet(srcW, srcH) else fullSet()
                    val raw = if (set == null) emptyList() else findQuadCandidates(detSrc, set)
                    lastSweepHalf = useHalf
                    // Coordonnées ramenées au repère PLEINE résolution (LK, tap, projection).
                    val cands = if (useHalf && raw.isNotEmpty()) raw.map { c ->
                        QuadCand(c.pts.map { Pt(it.x * 2f, it.y * 2f) }, c.score, c.conf)
                    } else raw
                    if (useHalf) approxQuad = approxQuad?.map { Pt(it.x * 2f, it.y * 2f) }
                    cands.also { cs ->
                        // UN SEUL passage pour les deux repères du même candidat (revue B3-c) :
                        // avant, deux `map` + DEUX `rotateToUpright` par candidat et par frame
                        // (deux listes de 4 Pt jetées à chaque frame). Ici la rotation n'est
                        // calculée qu'une fois et une seule liste est construite.
                        val up = ArrayList<Pair<QuadCand, List<Pt>>>(cs.size)
                        for (c in cs) {
                            up.add(c to DocGeometry.rotateToUpright(c.pts, rotationDeg, srcW, srcH).first)
                        }
                        // Mêmes candidats dans les deux repères : repère CAPTEUR (`.first.pts`, celui
                        // de lastQuad, du verrouillage au tap et de la continuité B2) et repère ÉCRAN
                        // (`.second`, hit-test du tap + accroche magnétique, comme le cadre flottant).
                        lastCandsUpright = up
                    }
                }
            } else emptyList()
            // Re-ancrage périodique du trait sur une détection fraîche (anti-dérive du suivi LK).
            if (lineAnchors.isNotEmpty() && tracked == null) {
                for (anchor in lineAnchors) {
                    anchor.reanchorTick++
                    if (anchor.reanchorTick % LINE_REANCHOR_EVERY == 0L) reanchorLine(anchor)
                }
            }

            // Sélection auto d'objet (double tap) : ancre le plus GRAND candidat sous le doigt (la
            // page) ; à défaut, re-détection ciblée autour du doigt (ROI, seuils abaissés) — sinon toast.
            pendingAutoSelect?.let { req ->
                pendingAutoSelect = null
                val uprightW = if (rotationDeg == 90 || rotationDeg == 270) srcH else srcW
                val uprightH = if (rotationDeg == 90 || rotationDeg == 270) srcW else srcH
                val p = DocGeometry.unmapFromView(Pt(req[0], req[1]), uprightW, uprightH, req[2], req[3])
                var hit: List<Pt>? = null          // repère CAPTEUR (celui de manualPts)
                var source = "none"
                var tapHandled = false
                // a) Tap sur un trait DÉJÀ ancré → on détache CE trait (toggle).
                //    Sinon un long trait droit sous le doigt est ancré (prioritaire sur le quad, choix Ric).
                if (p != null) {
                    val pRaw = DocGeometry.unrotateToRaw(p, rotationDeg, srcW, srcH)
                    val segRadius = kotlin.math.hypot(srcW.toDouble(), srcH.toDouble()).toFloat() * LINE_HIT_RADIUS_RATIO
                    var hitIdx = -1
                    var bestD = segRadius
                    for (i in lineAnchors.indices) {
                        val d = distPointToSegment(pRaw, lineAnchors[i].a, lineAnchors[i].b)
                        if (d < bestD) { bestD = d; hitIdx = i }
                    }
                    if (hitIdx >= 0) {
                        val removed = lineAnchors.removeAt(hitIdx)
                        removed.prev?.release()
                        AppToast.post("Trait détaché (${lineAnchors.size}/$MAX_LINE_ANCHORS)")
                        tapHandled = true
                    } else {
                        val lineFirst = pickLineUnder(p, rotationDeg, srcW, srcH)
                        if (lineFirst != null) {
                            // Option A : seuls les traits proches de l'axe horizontal ou vertical sont
                            // ancrés (±25°) — les diagonales (bords de table, ombres) sont rejetées.
                            val ang = angleInUpright(lineFirst[0], lineFirst[1], rotationDeg, srcW, srcH)
                            val dHoriz = minOf(ang, 180f - ang)
                            val dVert = kotlin.math.abs(ang - 90f)
                            if (minOf(dHoriz, dVert) > 25f) {
                                AppToast.post("Trait ignoré : diagonale (visez un bord horizontal ou vertical)")
                                tapHandled = true
                            } else {
                            if (lineAnchors.size >= MAX_LINE_ANCHORS) {
                                AppToast.post("$MAX_LINE_ANCHORS traits max — double tap sur un trait pour le détacher")
                            } else {
                                manualPts.clear(); manualLost = IntArray(4); manualLostAt = LongArray(4); manualLockedAt = 0L
                                manualPrev?.release(); manualPrev = null
                                val a = lineFirst[0]; val b = lineFirst[1]
                                val anchor = LineAnchor(
                                    Pt(a.x + (b.x - a.x) * 0.25f, a.y + (b.y - a.y) * 0.25f),
                                    Pt(a.x + (b.x - a.x) * 0.75f, a.y + (b.y - a.y) * 0.75f)
                                )
                                anchor.baseAngle = angleInUpright(anchor.a, anchor.b, rotationDeg, srcW, srcH)
                                lineAnchors.add(anchor)
                                bandStep = 0
                                AppToast.post("Trait ancré (${lineAnchors.size}/$MAX_LINE_ANCHORS)")
                            }
                            tapHandled = true
                            }
                        }
                    }
                }
                if (!tapHandled && p != null) {
                    // Parmi les quads DÉJÀ détectés : le plus GRAND qui contient le doigt (la
                    // page) — le plus petit accrochait un rectangle interne (étiquette, texte).
                    hit = DocGeometry.pickBestAt(p, lastCandsUpright) { it.second }?.first?.pts
                    if (hit != null) source = "cands" else {
                        // re-détection locale autour du doigt, sur la trame brute.
                        val pRaw = DocGeometry.unrotateToRaw(p, rotationDeg, srcW, srcH)
                        hit = detectQuadNear(src, pRaw)
                        if (hit != null) {
                            source = "roi"
                        } else {
                            hit = detectBlobNear(src, pRaw)
                            if (hit != null) source = "blob"
                        }
                    }
                }
                // Couverture = part de la trame couverte par le quad ancré (diagnostic terrain :
                // 100 % ≈ page entière, quelques % ≈ rectangle interne), et couvertures de TOUS les
                // candidats contenant le doigt (le plus grand est retenu).
                val frameArea = srcW.toFloat() * srcH
                val cover = if (hit != null) DocGeometry.polygonArea(hit) / frameArea * 100f else 0f
                val containing = if (p != null) {
                    lastCandsUpright.filter { DocGeometry.pointInPolygon(p, it.second) }
                        .map { DocGeometry.polygonArea(it.first.pts) / frameArea * 100f }
                        .sortedDescending()
                        .joinToString(",") { String.format(Locale.US, "%.1f", it) }
                } else ""
                Log.d(
                    TAG,
                    String.format(
                        Locale.US, "double tap upright=%s → %s couverture=%.1f%% contenants=[%s]",
                        p, if (hit != null) "ancré ($source)" else "aucun contour", cover, containing
                    )
                )
                if (hit != null) {
                    // Redressage : un quad ancré au tap est forcé en rectangle (angles 90°) via
                    // minAreaRect dès qu'un coin dévie de plus de 8° (demande Ric : quads déformés).
                    hit = rectifyQuad(hit)
                    manualPts.clear()
                    for (q in hit) manualPts.add(Pt(q.x, q.y))
                    manualLost = IntArray(4); manualLostAt = LongArray(4); manualLockedAt = 0L
                    manualPrev?.release(); manualPrev = null
                    // Ancre quad exclusive avec les traits : on efface les traits.
                    clearLineAnchors()
                    AppToast.post("Contour ancré automatiquement — double tap pour effacer")
                } else if (!tapHandled) {
                    AppToast.post("Aucun contour trouvé ici")
                }
            }

            // Requêtes du tap (thread principal) consommées ici : ce thread est le seul à écrire
            // l'état de suivi.
            val tapAt = pendingLockAt.also { if (it != null) pendingLockAt = null }
            if (tapAt != null) {
                // unrotateToRaw attend les dimensions de l'image REDRESSÉE et la rotation ;
                // src est en repère capteur, donc on lui donne srcW/srcH via upright*.
                tapSrc = src
                lockOrReleaseAt(tapAt, rotationDeg, now)
                tapSrc = null
            }

            val diag = kotlin.math.hypot(srcW.toDouble(), srcH.toDouble()).toFloat()
            // ---------------------------------------------------------------------------------
            // Accroche magnétique (RECHERCHE uniquement) : les candidats DÉJÀ calculés par le
            // balayage sont comparés à la position du cadre flottant publiée par l'overlay. Aucun
            // Canny, aucun seuil, aucun contour supplémentaire — juste une distance point/polygone.
            //
            // DEUX rôles distincts (revue N3 — les deux variables SERVENT, ne pas en supprimer une) :
            //  - [magnetCandUpright] : repère ÉCRAN, alimente le signal visuel/haptique d'entrée de
            //    zone (aucun effet sur le verrou) ;
            //  - [magnetCand] : repère CAPTEUR, devient la cible PRÉFÉRÉE de [stabilize] — mais
            //    SEULEMENT s'il satisfait la continuité inter-frames du circuit normal
            //    ([MagnetCandGate] : même candidat 2 frames de suite, ≤ 3 % diag, dans le rayon
            //    d'acceptation du quad suivi). Hors continuité : NO-OP, la sélection normale reprend
            //    la main (pas de verrouillage 1-frame — revue B2).
            // ---------------------------------------------------------------------------------
            magnetCand = null
            magnetCandUpright = null
            if (lockState == DocLockState.SEARCH && candidates.isNotEmpty() && !floatCenterX.isNaN()) {
                // REPÈRE (revue B3) : `floatCenterX/Y` est poussé par l'overlay en px image
                // REDRESSÉE, donc les candidats comparés doivent l'être aussi : c'est le SECOND
                // élément de [lastCandsUpright] (repère écran), pas `.first` (repère CAPTEUR brut).
                // En production rotationDeg=90/270, comparer au repère brut accrochait un candidat
                // arbitraire (ou rien) et le verrou B2 validait ensuite un quad faux.
                val centerUp = Pt(floatCenterX, floatCenterY)
                // Sélection : MagneticSnap.pickIndex, seul lieu de choix du candidat (revue N1).
                val idx = MagneticSnap.pickIndex(
                    centerUp, lastCandsUpright.size, diag
                ) { lastCandsUpright[it].second }
                if (idx < 0) {
                    magnetGate.reset()
                } else {
                    val entry = lastCandsUpright[idx]
                    magnetCandUpright = entry.second
                    // La continuité ([MagnetCandGate]) et [stabilize] travaillent en repère
                    // CAPTEUR (comme [lastQuad]) : c'est le candidat brut `.first` qui entre.
                    magnetCand =
                        if (magnetGate.offer(entry.first.pts, rotationDeg, now, diag, lastQuad)) entry.first
                        else null
                }
            } else {
                magnetGate.reset()
            }
            // Trait ancré : la recherche se resserre sur une bande autour du trait, élargie
            // progressivement (paliers BAND_RATIOS) jusqu'à couvrir toute l'image si rien n'y est
            // trouvé. Sans trait ancré : comportement d'origine inchangé.
            val searchCands: List<QuadCand> = if (lineAnchors.isEmpty()) candidates else {
                val bandW = if (bandStep < BAND_RATIOS.size) BAND_RATIOS[bandStep] * diag else Float.MAX_VALUE
                val inside = candidates.filter { c ->
                    c.pts.any { pt -> lineAnchors.any { a -> DocGeometry.distanceToLine(pt, a.a, a.b) <= bandW } }
                }
                bandStep = when {
                    inside.isEmpty() && bandStep < BAND_RATIOS.size -> bandStep + 1
                    inside.isNotEmpty() && bandStep > 0 -> bandStep - 1
                    else -> bandStep
                }
                if (bandStep >= BAND_RATIOS.size) candidates else inside   // dernier palier : pleine image
            }
            val ref = lastQuad
            // VERROUILLÉ : un candidat n'est accepté que s'il reste près du quad suivi (< 0.35 diag) ;
            // les autres sont ignorés (la cible ne saute plus sur un autre document).
            val pool = if (lockState == DocLockState.LOCKED && ref != null) {
                searchCands.filter { meanVertexDist(ref, alignCyclic(ref, it.pts)) < diag * LOCK_RADIUS_RATIO }
            } else searchCands
            // Le doigt a la priorité sur le centre de l'image : tant que rien n'est accroché, la
            // recherche se recentre sur ce que l'utilisateur a montré.
            val tapCentre = TapMemory.centre()
            val lineCenter = if (lineAnchors.isEmpty()) tapCentre else Pt(
                (lineAnchors.sumOf { (it.a.x + it.b.x).toDouble() } / (2.0 * lineAnchors.size)).toFloat(),
                (lineAnchors.sumOf { (it.a.y + it.b.y).toDouble() } / (2.0 * lineAnchors.size)).toFloat()
            )
            // L'accroche magnétique ne s'applique pas quand un trait ancré resserre la recherche
            // (le trait est une intention explicite de l'utilisateur, il reste prioritaire).
            val magnetic = if (lineAnchors.isEmpty()) magnetCand else null
            val stabil = if (tracked != null) null else stabilize(pool, rotationDeg, now, srcW, srcH, lineCenter, magnetic)
            val closedRaw = tracked ?: stabil?.pts
            // Confiance par coin de la MESURE courante : null quand le quad vient du suivi LK
            // (aucun contour à interroger) — le tracker la traite alors comme inconnue.
            val closedConf = if (tracked != null) null else stabil?.conf
            // Trait ancré ET quasi horizontal/vertical : il sert d'axe au cadre — arête la plus
            // proche rendue parallèle au trait puis posée dessus (rotation + translation, forme
            // préservée). Trait diagonal : simple repère visuel, aucun redressement.
            val axisAnchor = lineAnchors.firstOrNull { DocGeometry.isAxisLine(it.a, it.b) }
            val axisT0 = axisAnchor?.a
            val axisT1 = axisAnchor?.b
            val snapped = if (closedRaw != null && axisT0 != null && axisT1 != null) {
                DocGeometry.snapQuadToLine(closedRaw, axisT0, axisT1, LINE_SNAP_MAX_ANGLE_DEG, LINE_SNAP_MAX_SHIFT_RATIO * diag)
            } else null
            val closedQuad = snapped ?: closedRaw
            // Accroche progressive : seuls les quads FERMÉS alimentent l'historique de stabilité.
            if (closedQuad != null) {
                lockHist.add(closedQuad)
                while (lockHist.size > LOCK_STABLE_PAIRS + 1) lockHist.removeAt(0)
            }
            val closedStable = closedQuad != null &&
                LockStability.isStable(lockHist, diag, LOCK_STABLE_PAIRS, LOCK_STABLE_MAX_RATIO)
            val closedAreaRatio = if (closedQuad != null) LockStability.areaRatio(closedQuad, srcW, srcH) else 0f
            if (tracked != null) { lastQuad = tracked; lastQuadAt = now }
            if (snapped != null) { lastQuad = snapped; lastQuadAt = now }
            // Quad approximé : uniquement quand aucun quad fermé n'est trouvé ET qu'aucune cible
            // n'est suivie. Il peut faire avancer la machine de verrou (mode unique relâché) mais
            // SEULEMENT s'il est géométriquement cohérent d'une frame à l'autre (voir
            // [isApproxStable] + `approxLockable` ci-dessous) ; ni haptique dédiée, ni capture, ni
            // AF automatique (garde `QuadMapping.fiable`, drapeau `approx` conservé).
            // Trait ancré + axe fiable : l'approximé est lui aussi redressé/posé sur le trait (le
            // cadre « s'accroche » visuellement même quand aucun quad fermé n'existe).
            val approxRaw = approxQuad
            val approx = if (approxRaw != null && axisT0 != null && axisT1 != null) {
                DocGeometry.snapQuadToLine(approxRaw, axisT0, axisT1, LINE_SNAP_MAX_ANGLE_DEG, LINE_SNAP_MAX_SHIFT_RATIO * diag) ?: approxRaw
            } else approxRaw
            // Verroué : si aucun quad fermé n'est trouvé (flou de mouvement…), on suit le quad
            // approximé comme « prothèse » d'affichage — ni capture ni haptique (useApprox), mais le verrou ne décroche pas.
            val trackApprox = closedQuad == null && lockState == DocLockState.LOCKED && approx != null
            // Mode unique relâché : le CONTOUR OUVERT est une voie de détection de PREMIÈRE CLASSE
            // (en plus de Canny et du seuillage adaptatif). Il peut donc faire avancer la machine de
            // verrou — mais seulement s'il est GÉOMÉTRIQUEMENT COHÉRENT avec la frame précédente
            // (≤ 3 % de diagonale de déplacement) : c'est la même exigence de cohérence
            // inter-frames que pour un quad fermé, elle évite les faux verrous sur un contour qui
            // saute. Le drapeau `approx` reste posé ⇒ capture et AF automatique conservent leur
            // garde actuelle (un quad approximé ne se capture pas).
            val approxStable = approx != null && isApproxStable(approx, diag)
            lastApprox = approx
            lastApproxAt = if (approx != null) now else 0L
            val approxLockable = closedQuad == null && approx != null && approxStable
            val useApprox = (closedQuad == null && lockState != DocLockState.LOCKED && approx != null) || trackApprox
            val quad = closedQuad ?: if (useApprox) approx else null
            val stableForLock = if (closedQuad != null) closedStable else approxLockable
            stepLock(
                closedQuad != null || trackApprox || approxLockable,
                stableForLock,
                if (closedQuad != null) closedAreaRatio else 1f,
                now
            )
            frameCount++

            // Signal d'accroche magnétique : uniquement des TRANSITIONS (tick doux à l'entrée dans
            // la zone, tick fort au verrouillage effectif). Ré-armé après ≥ 1 s hors zone.
            val hitUp = magnetCandUpright
            when {
                lockState == DocLockState.LOCKED && magnetInZone && !magnetLockSent && hitUp != null -> {
                    magnetLockSent = true
                    val c = centroid(hitUp)
                    emitMagnet(c.x, c.y, zoneEntry = false, locked = true)
                }
                hitUp != null && !magnetInZone -> {
                    magnetInZone = true
                    magnetLockSent = false
                    // Snap visuel : à CHAQUE entrée de zone. Seul le tick doux est soumis au
                    // ré-armement (≥ 1 s hors zone) : l'anti-spam haptique ne doit pas retenir le
                    // snap (revue N4 — le couplage était accidentel).
                    val c = centroid(hitUp)
                    emitMagnet(
                        c.x, c.y, zoneEntry = true, locked = false,
                        tick = now - magnetArmedAt >= MAGNET_REARM_MS
                    )
                }
                hitUp == null && magnetInZone && lockState != DocLockState.LOCKED -> {
                    magnetInZone = false
                    magnetArmedAt = now
                }
            }

            // Guides magnétiques : affichés UNIQUEMENT quand aucun quad réel n'occupe l'écran —
            // en RECHERCHE tant qu'aucun quad fermé/approximé n'est détecté (l'ancienne « zone
            // suggérée » n'existe plus depuis cdeb503), effacés dès qu'un quad fermé ou approximé
            // apparaît, et hors RECHERCHE. Aucun effet sur le verrou ni sur le scoring : canal
            // séparé de [DocFrame].
            val showGuides = lockState == DocLockState.SEARCH && closedQuad == null && !useApprox
            if (showGuides && guideComputed) {
                val swap = rotationDeg == 90 || rotationDeg == 270
                val upW = if (swap) srcH else srcW
                val upH = if (swap) srcW else srcH
                guideWasEmitted = true
                postGuides(GuideFrame(guideV, guideH, upW, upH))
            } else if (guideWasEmitted) {
                guideWasEmitted = false
                postGuides(null)
            }

            val frame: DocFrame?
            if (quad != null) {
                val (upright, dims) = DocGeometry.rotateToUpright(quad, rotationDeg, srcW, srcH)
                val tilt = DocGeometry.quadTiltDeg(upright)
                // Netteté : inutile sur un quad approximé (pas d'haptique ni d'AF).
                val sharp = if (useApprox) Float.NaN else measureSharpness(src)
                val lockAge = if (lockState == DocLockState.LOCKED) now - lockedAt else 0L
                // Confiance par coin (P3) : les candidats détectés la portent déjà ; un quad
                // APPROXIMÉ (contour ouvert, arêtes en partie inventées) n'en mérite aucune ; le
                // suivi LK n'a pas de contour à interroger ⇒ inconnu (zéros = neutre).
                val conf = when {
                    useApprox -> APPROX_CONF
                    closedConf != null -> closedConf
                    else -> null
                }
                val shown = expandQuad(upright, frameMarginPct)
                frame = DocFrame(
                    shown, dims.first, dims.second, tilt, DocGeometry.isAligned(tilt), sharp,
                    lockState, lockAge, useApprox, rotDeg = rotationDeg,
                    conf = conf ?: FloatArray(4)
                )
                lastValidAt = now
                lastEmitted = frame
                post(frame)
            } else if (now - lastValidAt > holdMs() && lastEmitted != null) {
                lastQuad = null
                // Brève mémoire : évite le clignotement du quad sur une frame ratée.
                lastEmitted = null
                post(null)
            }

            // Overlay du trait ancré (repère écran, découpé au cadre image) : il reste visible tant
            // qu'il est suivi, même sans quad détecté.
            if (lineAnchors.isNotEmpty()) emitLines(rotationDeg, srcW, srcH)
            else if (lineWasEmitted) {
                lineWasEmitted = false
                postLine(emptyList())
            }

            // Trame de référence du suivi LK : clonée seulement quand un verrou est en cours
            // (sinon elle ne servirait jamais et coûterait une copie par frame).
            if (lockState != DocLockState.SEARCH) snapshotLk(src) else { lkPrev?.release(); lkPrev = null }

            val elapsedMs = (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000.0
            perfRing[perfIndex] = elapsedMs.toFloat()
            perfIndex = (perfIndex + 1) % PERF_WINDOW
            if (perfCount < PERF_WINDOW) perfCount++

            if (logBurst > 0 || now - lastLogAt >= LOG_INTERVAL_MS) {
                if (logBurst > 0) logBurst--
                lastLogAt = now
                val f = lastEmitted
                // Guides : `v=`/`h=` = position écran du filet (— = aucun pic), `g=` = coût du calcul.
                val gtxt = String.format(
                    Locale.US, " guides v=%s h=%s g=%.2fms%s",
                    guideV?.let { String.format(Locale.US, "%.0f", it) } ?: "-",
                    guideH?.let { String.format(Locale.US, "%.0f", it) } ?: "-",
                    guideMs, if (guideBudget.everyOther) " g1/2" else ""
                )
                // Temps plein pipeline (copie du plan Y, CLAHE, détection, netteté, projection).
                Log.d(
                    TAG,
                    String.format(
                        Locale.US,
                        "detect[%d] %.1f ms %s (%dx%d rot=%d) path=%s quad=%s tilt=%s lock=%s area=%s rej[aire=%d forme=%d sur %d contours] sweep=%s%s skip=%d susp=%d%s",
                        frameCount, elapsedMs, perfStats(), srcW, srcH, rotationDeg, lastPath,
                        if (f == null) "non" else "oui",
                        if (f == null) "-" else String.format(Locale.US, "%.1f°", f.tiltDeg),
                        lockState.name,
                        String.format(Locale.US, "%.2f", closedAreaRatio),
                        rejArea, rejShape, seenContours,
                        maskStr(sweepMask), if (lastSweepHalf) "H" else "",
                        sweepSkippedPasses, sweepSuspendedFrames, gtxt
                    )
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "analyse document interrompue : ${t.message}", t)
        } finally {
            image.close()
            if (t0 != 0L) {
                DocLatency.add(DocLatency.K.COST, t0, SystemClock.elapsedRealtimeNanos())
                DocLatency.frameAnalyzed()
                DocLatency.maybeLog()
            }
        }
    }

    /**
     * Copie le plan Y (luminance) dans un Mat gris réutilisé — pas de conversion couleur.
     *
     * [wantHalf] : remplit EN PLUS [grayHalf] (÷2 en x et y) dans la même passe de lecture du
     * plan — la détection en VERROUILLÉ travaille alors sur 4× moins de pixels sans payer de
     * `resize` ni relire le buffer. [gray] reste toujours pleine résolution (LK, netteté, Hough).
     */
    private fun toGray(image: ImageProxy, wantHalf: Boolean = false): Mat? {
        val w = image.width
        val h = image.height
        if (w <= 0 || h <= 0) return null
        var dst = gray
        if (dst == null || dst.cols() != w || dst.rows() != h) {
            gray?.release(); blurred?.release(); edges?.release(); enhanced?.release()
            dst = Mat(h, w, CvType.CV_8UC1)
            gray = dst
            blurred = Mat(h, w, CvType.CV_8UC1)
            edges = Mat(h, w, CvType.CV_8UC1)
            enhanced = Mat(h, w, CvType.CV_8UC1)
            // Les jeux de travail pointent sur ces Mats : ils doivent être reconstruits.
            fullSetCache = null
            grayHalf?.release(); grayHalf = null
        }
        val plane = image.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (rowStride < w * pixelStride) return null
        // Chemin natif : plan Y contigu (pixelStride 1, rowStride == width) → vue directe sur le
        // buffer + une seule copie native (copyTo), au lieu de la boucle Kotlin ligne par ligne.
        if (pixelStride == 1 && rowStride == w && buffer.remaining() >= w * h) {
            val view = Mat(h, w, CvType.CV_8UC1, buffer)
            view.copyTo(dst)
            view.release()  // ne libère PAS le ByteBuffer sous-jacent (mémoire externe)
            val hd = if (wantHalf && w / 2 > 0 && h / 2 > 0) {
                var sh = grayHalf
                if (sh == null || sh.cols() != w / 2 || sh.rows() != h / 2) {
                    sh?.release(); sh = Mat(h / 2, w / 2, CvType.CV_8UC1); grayHalf = sh
                }
                sh
            } else null
            if (hd != null) Imgproc.resize(dst, hd, Size((w / 2).toDouble(), (h / 2).toDouble()), 0.0, 0.0, Imgproc.INTER_NEAREST)
            return dst
        }
        val rowBytes = rowBuf?.takeIf { it.size >= rowStride } ?: ByteArray(rowStride).also { rowBuf = it }
        val hw = w / 2
        val hh = h / 2
        val halfDst = if (wantHalf && hw > 0 && hh > 0) {
            var s = grayHalf
            if (s == null || s.cols() != hw || s.rows() != hh) {
                s?.release(); s = Mat(hh, hw, CvType.CV_8UC1); grayHalf = s
            }
            s
        } else null
        val halfRow = if (halfDst != null) {
            rowBufHalf?.takeIf { it.size >= hw } ?: ByteArray(hw).also { rowBufHalf = it }
        } else null
        for (y in 0 until h) {
            buffer.position(y * rowStride)
            val available = minOf(rowStride, buffer.remaining())
            if (available < w * pixelStride) return null
            buffer.get(rowBytes, 0, available)
            if (pixelStride != 1) {
                for (x in 0 until w) rowBytes[x] = rowBytes[x * pixelStride]
            }
            dst.put(y, 0, rowBytes, 0, w)
            // Sous-échantillonnage 2×2 (une ligne sur deux, un pixel sur deux) : coût marginal
            // ~0,1 ms, aucun `resize` à payer.
            if (halfDst != null && halfRow != null && (y and 1) == 0) {
                for (i in 0 until hw) halfRow[i] = rowBytes[i * 2]
                halfDst.put(y / 2, 0, halfRow, 0, hw)
            }
        }
        return dst
    }

    /** Jeu de matrices de travail du balayage, à une résolution donnée (plein cadre ou réduit). */
    private class SweepSet(val enh: Mat, val blur: Mat, val canny: Mat, val bw: Mat)

    /** Jeu PLEIN CADRE : les Mats membres historiques (aucune allocation ajoutée). */
    private fun fullSet(): SweepSet? {
        fullSetCache?.let { return it }
        val e = enhanced ?: return null
        val b = blurred ?: return null
        val c = edges ?: return null
        val a = adaptive ?: return null
        return SweepSet(e, b, c, a).also { fullSetCache = it }
    }

    /** Jeu RÉDUIT (demi-résolution de [w]×[h]), alloué une seule fois par dimension. */
    private fun halfSet(w: Int, h: Int): SweepSet {
        val hw = (w / 2).coerceAtLeast(1)
        val hh = (h / 2).coerceAtLeast(1)
        val c = halfSetCache
        if (c != null && halfSetW == hw && halfSetH == hh) return c
        c?.let { it.enh.release(); it.blur.release(); it.canny.release(); it.bw.release() }
        val s = SweepSet(
            Mat(hh, hw, CvType.CV_8UC1), Mat(hh, hw, CvType.CV_8UC1),
            Mat(hh, hw, CvType.CV_8UC1), Mat(hh, hw, CvType.CV_8UC1)
        )
        halfSetCache = s; halfSetW = hw; halfSetH = hh
        return s
    }

    /**
     * Tous les quads convexes ≥ surface min dans l'image binaire, avec leur **score de forme**
     * = aire × rectangularité.
     *
     * Un contour n'est retenu que si la forme ressemble vraiment à un document :
     * - tous les angles intérieurs restent à ±[angleDevDeg] de 90°,
     * - l'aire du quad couvre au moins [minRect] de celle de son minAreaRect.
     * Le score sert ensuite à départager les candidats (le plus grand ne gagne plus à lui seul).
     *
     * Les seuils sont paramétrés pour la re-détection ciblée (crop ROI, seuils abaissés) ; les
     * valeurs par défaut sont celles de la détection plein cadre.
     */
    private fun quadCandidatesIn(
        bin: Mat, src: Mat, hier: Mat,
        minAreaRatio: Double = MIN_AREA_RATIO,
        angleDevDeg: Float = MAX_ANGLE_DEV_DEG,
        minRect: Float = MIN_RECTANGULARITY
    ): List<QuadCand> {
        val out = ArrayList<QuadCand>()
        val contours = ArrayList<MatOfPoint>()
        Imgproc.findContours(bin, contours, hier, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        val minArea = src.cols().toDouble() * src.rows() * minAreaRatio
        val curve = MatOfPoint2f()
        val approx = MatOfPoint2f()
        try {
        for (contour in contours) {
            try {
                val area = Imgproc.contourArea(contour)
                seenContours++
                if (area < minArea) { rejArea++; continue }
                val contourArr = contour.toArray()
                curve.fromArray(*contourArr)
                try {
                    val rotRect = Imgproc.minAreaRect(curve)
                    val rectArea = rotRect.size.width * rotRect.size.height
                    if (rectArea <= 0.0) continue
                    val perimeter = Imgproc.arcLength(curve, true)
                    var kept: QuadCand? = null
                    val contourPts = contourArr.map { Pt(it.x.toFloat(), it.y.toFloat()) }
                val diag = kotlin.math.hypot(src.cols().toDouble(), src.rows().toDouble()).toFloat()
                val maxSupportDist = SUPPORT_DIST_RATIO * diag
                for (eps in doubleArrayOf(0.02, 0.035, 0.05)) {
                        try {
                            Imgproc.approxPolyDP(curve, approx, eps * perimeter, true)
                            if (approx.total() != 4L) continue
                            val pts = approx.toArray().map { Pt(it.x.toFloat(), it.y.toFloat()) }
                            if (!DocGeometry.isConvexQuad(pts)) continue
                            if (!DocGeometry.isRectangleLike(pts, angleDevDeg)) continue
                            val rectangularity = (DocGeometry.polygonArea(pts) / rectArea.toFloat()).coerceIn(0f, 1f)
                            if (rectangularity < minRect) continue
                            if (DocGeometry.contourSupport(contourPts, pts, maxSupportDist) < SUPPORT_MIN_RATIO) continue
                            kept = QuadCand(pts, area * rectangularity, DocGeometry.cornerSupport(contourPts, pts, maxSupportDist))
                            break
                        } finally {
                            /* approx réutilisée, relâchée en fin de fonction */
                        }
                    }
                    // Tolérance large (écrans, tableaux, objets à coins arrondis) : un contour à
                    // 4-6 sommets est ramené à un quad si la forme reste crédible. Garde-fous
                    // anti faux positifs : convexité, angles, rectangularité, rapport de côtés.
                    // Score légèrement pénalisé : un quad strict de taille voisine gagne toujours.
                    if (kept == null) {
                        for (eps in doubleArrayOf(0.02, 0.03, 0.045, 0.06)) {
                            try {
                                Imgproc.approxPolyDP(curve, approx, eps * perimeter, true)
                                val n = approx.total()
                                if (n < 4L || n > 6L) continue
                                val poly = approx.toArray().map { Pt(it.x.toFloat(), it.y.toFloat()) }
                                val quadPts = if (n == 4L) {
                                    if (!DocGeometry.isConvexQuad(poly)) continue
                                    if (!DocGeometry.isRectangleLike(poly, TOLERANT_ANGLE_DEV_DEG)) continue
                                    if (DocGeometry.maxSideRatio(poly) > TOLERANT_MAX_SIDE_RATIO) continue
                                    poly
                                } else {
                                    DocGeometry.quadFromPolygon(
                                        poly,
                                        TOLERANT_ANGLE_DEV_DEG,
                                        TOLERANT_MIN_RECTANGULARITY,
                                        TOLERANT_MAX_SIDE_RATIO
                                    ) ?: continue
                                }
                                val rect = DocGeometry.minAreaRectArea(quadPts).toDouble()
                                if (rect <= 0.0) continue
                                val rectangularity = (DocGeometry.polygonArea(quadPts) / rect.toFloat()).coerceIn(0f, 1f)
                                if (rectangularity < TOLERANT_MIN_RECTANGULARITY) continue
                                if (DocGeometry.contourSupport(contourPts, quadPts, maxSupportDist) < SUPPORT_MIN_RATIO) continue
                                kept = QuadCand(quadPts, area * rectangularity * TOLERANT_SCORE_PENALTY, DocGeometry.cornerSupport(contourPts, quadPts, maxSupportDist))
                                break
                            } finally {
                                /* approx réutilisée */
                            }
                        }
                    }
                    if (kept != null) {
                        out.add(kept)
                    } else {
                        rejShape++
                    }
                } finally {
                    /* curve réutilisée */
                }
            } finally {
                contour.release()
            }
        }
        } finally {
            curve.release()
            approx.release()
        }
        return out
    }

    /**
     * Sélectionne le quad le plus proche du précédent (anti-saut de cible), puis lissage temporel.
     * En acquisition initiale, la cible est cherchée AUTOUR DE [center] (centre image, ou milieu du
     * trait ancré) puis le rayon s'élargit progressivement si rien n'y est trouvé (voir [pickInitial]).
     */
    private fun stabilize(
        cands: List<QuadCand>, rot: Int, now: Long, w: Int, h: Int, center: Pt? = null,
        preferred: QuadCand? = null
    ): QuadCand? {
        if (cands.isEmpty()) return null
        val diag = kotlin.math.hypot(w.toDouble(), h.toDouble()).toFloat()
        // Accroche magnétique : en RECHERCHE, le candidat sous le cadre flottant est adopté comme
        // cible SANS distance au précédent — mais l'appelant ne le passe ici qu'après le gate de
        // continuité ([MagnetCandGate] : même candidat 2 frames de suite à ≤ 3 % de diagonale et
        // dans le rayon d'acceptation du quad suivi). Le reste du circuit (CADÉ → VERROUILLÉ)
        // s'applique ensuite sans modification : aucun chemin parallèle au circuit LOCKED.
        if (preferred != null && lockState == DocLockState.SEARCH) {
            lastQuad = preferred.pts
            lastQuadRot = rot
            lastQuadAt = now
            lastConf = preferred.conf?.copyOf()
            acquireSteps = 0
            centerStep = 0
            return preferred
        }
        val prev = lastQuad
        if (prev == null || lastQuadRot != rot || now - lastQuadAt > 1500L) {
            val pick = pickInitial(cands, w, h, center, now) ?: return null
            lastQuad = pick.pts; lastQuadRot = rot; lastQuadAt = now
            lastConf = pick.conf?.copyOf()
            return pick
        }

        var best: List<Pt>? = null
        var bestCand: QuadCand? = null
        var bestDist = Float.MAX_VALUE
        for (c in cands) {
            val aligned = alignCyclic(prev, c.pts)
            val d = meanVertexDist(prev, aligned)
            if (d < bestDist) { bestDist = d; best = aligned; bestCand = c }
        }
        if (best == null || bestDist > diag * 0.35f) {
            // plus rien de proche de l'ancienne cible : on accepte le meilleur score de forme, sans lissage.
            // Biaisé centre : sans cela, une bande de bord (table, horizon) gagne le score et le
            // cadre « part en haut/en bas ». On préfère le meilleur candidat dans ½ diagonale du centre.
            val cxy = center ?: Pt(w / 2f, h / 2f)
            val near = cands.filter { DocGeometry.centroidDist(it.pts, cxy) <= diag * 0.5f }
            val pick = (near.ifEmpty { cands }).maxByOrNull { it.score }!!
            lastQuad = pick.pts; lastQuadAt = now
            lastConf = pick.conf?.copyOf()
            return pick
        }
        // Zone morte : le quad détecté doit bouger franchement pour être suivi —
        // absorbe le bruit de contour (±4 px image) → l'overlay ne saute plus.
        if (bestDist < 4f) {
            lastQuadAt = now
            // Géométrie inchangée ⇒ la confiance est celle de la mesure précédente.
            return QuadCand(prev, bestCand?.score ?: 0.0, lastConf ?: bestCand?.conf)
        }
        val smoothed = prev.zip(best) { a, b ->
            Pt(a.x * 0.5f + b.x * 0.5f, a.y * 0.5f + b.y * 0.5f)
        }
        // Confiance du quad lissé = moyenne mesure courante / précédente (le lissage mêlée deux
        // observations, la confiance doit en faire autant).
        val conf = blendConf(lastConf, bestCand?.conf)
        lastQuad = smoothed; lastQuadAt = now
        lastConf = conf
        return QuadCand(smoothed, bestCand?.score ?: 0.0, conf)
    }

    /** Moyenne de deux confiances par coin ; null si les deux sont inconnues. */
    private fun blendConf(a: FloatArray?, b: FloatArray?): FloatArray? {
        if (a == null) return b
        if (b == null) return a
        return FloatArray(4) { i -> 0.5f * (a[i] + b[i]) }
    }

    /**
     * Acquisition initiale : le candidat le mieux noté DANS un rayon croissant autour de [center]
     * (centre de l'image, ou milieu du trait ancré). Tant qu'aucun candidat n'est assez près, le
     * rayon s'élargit d'un palier par frame (recherche centrée → balayage). Au-delà du dernier
     * palier, tous les candidats sont acceptés (comportement d'origine : meilleur score de forme).
     */
    private fun pickInitial(cands: List<QuadCand>, w: Int, h: Int, center: Pt?, now: Long = 0L): QuadCand? {
        if (cands.isEmpty()) return null
        val cx = center?.x ?: (w / 2f)
        val cy = center?.y ?: (h / 2f)
        val diag = kotlin.math.hypot(w.toDouble(), h.toDouble()).toFloat()
        // Priorité absolue à l'objet SOUS LE CENTRE DU CADRE (ce que l'utilisateur vise, sans
        // réticule) : tout candidat qui CONTIENT le centre l'emporte, sinon les paliers habituels.
        run {
            val inside = cands.filter { DocGeometry.pointInPolygon(Pt(cx, cy), it.pts) }
            if (inside.isNotEmpty()) {
                acquireSteps = 1
                centerStep = 0
                // Un objet déjà désigné au doigt passe devant : +50 % de score au maximum.
                return inside.maxByOrNull { c ->
                    c.score * (1f + 0.5f * TapMemory.bonus(c.pts, w, h))
                }
            }
        }
        if (centerStep < CENTER_RATIOS.size) {
            val r = CENTER_RATIOS[centerStep] * diag
            val near = cands.filter { c -> DocGeometry.centroidDist(c.pts, Pt(cx, cy)) <= r }
            if (near.isEmpty()) {
                centerStep++
                return null
            }
            acquireSteps = centerStep + 1
            centerStep = 0
            // Le CENTRE d'abord : parmi les candidats du palier, le plus proche du centre de
            // l'image. Trier au score faisait accrocher un objet excentré mieux noté. Le bonus de
            // mémoire des taps (jusqu'à 35 % de diagonale) fait repasser devant un objet déjà visé.
            val pref = 0.35f * kotlin.math.hypot(w.toDouble(), h.toDouble()).toFloat()
            return near.minByOrNull { c ->
                DocGeometry.centroidDist(c.pts, Pt(cx, cy)) - pref * TapMemory.bonus(c.pts, w, h)
            }
        }
        acquireSteps = CENTER_RATIOS.size + 1
        // Tous les paliers de balayage ont échoué : on garde la préférence pour le centre
        // (½ diagonale) plutôt que le meilleur score absolu — sinon le cadre accroche un bord.
        val nearC = cands.filter { DocGeometry.centroidDist(it.pts, Pt(cx, cy)) <= 0.5f * diag }
        val pref = 0.35f * diag
        return (nearC.ifEmpty { cands }).minByOrNull { c ->
            DocGeometry.centroidDist(c.pts, Pt(cx, cy)) - pref * TapMemory.bonus(c.pts, w, h)
        }
    }

    // -------------------------------------------------------------------------------------
    // Ancrage sur trait rectiligne (double tap quand aucun quad n'est détectable)
    // -------------------------------------------------------------------------------------

    /** Extrémités PLEINES d'un trait, reconstruites depuis ses 2 points intérieurs suivis (25 %/75 %). */
    private fun lineEnds(a: Pt, b: Pt): Pair<Pt, Pt> {
        val dx = b.x - a.x
        val dy = b.y - a.y
        return Pt(a.x - dx * 0.5f, a.y - dy * 0.5f) to Pt(b.x + dx * 0.5f, b.y + dy * 0.5f)
    }

    /** Distance point→segment (repère capteur brut). */
    private fun distPointToSegment(p: Pt, a: Pt, b: Pt): Float {
        val abx = b.x - a.x; val aby = b.y - a.y
        val len2 = abx * abx + aby * aby
        val t = if (len2 > 1e-6f) ((p.x - a.x) * abx + (p.y - a.y) * aby) / len2 else 0f
        val tc = t.coerceIn(0f, 1f)
        val dx = p.x - (a.x + tc * abx); val dy = p.y - (a.y + tc * aby)
        return kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
    }

    /**
     * Cherche, sur la trame Canny de la frame courante, le plus LONG trait rectiligne passant près
     * du point touché (repère écran). HoughLinesP ; longueur minimale [MIN_LINE_LEN_RATIO] ×
     * diagonale (un « long trait », pas un détail de texture). Retourne le segment en repère CAPTEUR.
     */
    private fun pickLineUnder(pUpright: Pt, rotationDeg: Int, srcW: Int, srcH: Int): List<Pt>? {
        val e = edges ?: return null
        val diag = kotlin.math.hypot(srcW.toDouble(), srcH.toDouble()).toFloat()
        val lines = Mat()
        try {
            Imgproc.HoughLinesP(
                e, lines, 1.0, Math.PI / 180.0,
                HOUGH_THRESHOLD,
                (MIN_LINE_LEN_RATIO * diag).toDouble(),
                (MAX_LINE_GAP_RATIO * minOf(srcW, srcH)).toDouble().coerceAtLeast(4.0)
            )
            if (lines.cols() == 0) return null
            val upright = ArrayList<List<Pt>>(lines.rows())
            val raw = ArrayList<List<Pt>>(lines.rows())
            for (i in 0 until lines.rows()) {
                val v = lines.get(i, 0) ?: continue
                if (v.size < 4) continue
                val a = Pt(v[0].toFloat(), v[1].toFloat())
                val b = Pt(v[2].toFloat(), v[3].toFloat())
                if (DocGeometry.segmentLength(a, b) < MIN_LINE_LEN_RATIO * diag) continue
                val up = DocGeometry.rotateToUpright(listOf(a, b), rotationDeg, srcW, srcH).first
                upright.add(up)
                raw.add(listOf(a, b))
            }
            val idx = indexOfLineUnder(pUpright, upright, LINE_HIT_RADIUS_RATIO * diag)
            return if (idx >= 0) raw[idx] else null
        } catch (t: Throwable) {
            Log.w(TAG, "HoughLinesP : ${t.message}")
            return null
        } finally {
            lines.release()
        }
    }

    /** Index du plus long trait à ≤ [maxDist] du point (repère écran), -1 si aucun. */
    private fun indexOfLineUnder(p: Pt, lines: List<List<Pt>>, maxDist: Float): Int {
        var best = -1
        var bestLen = 0f
        for (i in lines.indices) {
            val l = lines[i]
            if (l.size < 2) continue
            if (DocGeometry.distanceToSegment(p, l[0], l[1]) > maxDist) continue
            val len = DocGeometry.segmentLength(l[0], l[1])
            if (len > bestLen) { bestLen = len; best = i }
        }
        return best
    }

    /** Coût du dernier suivi LK forward-backward (ms) et son maximum sur la fenêtre de log. */
    private var lkCostMs = 0f
    private var lkCostMax = 0f
    private var lkCostN = 0

    /** Résultat d'un suivi LK forward-backward : points suivis + drapeau de validité par point. */
    private class LkTrack(val pts: Array<org.opencv.core.Point>, val ok: BooleanArray)

    /**
     * Suivi LK **forward-backward** (reprojection) d'un petit jeu de points : chaque point est suivi
     * de [prev] vers [cur], puis reprojeté de [cur] vers [prev]. L'erreur de reprojection mesure la
     * qualité du suivi sans vérité terrain : un coin occulté, flou ou sorti du cadre dérive en
     * aller simple (statut = 1 mais faux) alors qu'il ne revient PAS à sa place au retour. Les
     * points dont l'erreur dépasse [LK_FB_MAX_ERR_PX] sont marqués perdus ([LkTrack.ok] = false)
     * au lieu d'être acceptés en silence.
     *
     * Coût : deux appels LK au lieu d'un (≈ ×1,7) avec une fenêtre de [LK_WIN] px sur
     * [LK_MAX_LEVEL] niveaux. Le coût par frame est journalisé (`lk fb … cost=`) pour vérifier la
     * contrainte des 30 fps sur device.
     */
    private fun lkForwardBackward(prev: Mat, cur: Mat, from: MatOfPoint2f): LkTrack? {
        val n = from.toArray().size
        val fwd = MatOfPoint2f()
        val bwd = MatOfPoint2f()
        val stF = org.opencv.core.MatOfByte()
        val stB = org.opencv.core.MatOfByte()
        val errF = org.opencv.core.MatOfFloat()
        val errB = org.opencv.core.MatOfFloat()
        val win = Size(LK_WIN.toDouble(), LK_WIN.toDouble())
        val t0 = SystemClock.elapsedRealtimeNanos()
        try {
            Video.calcOpticalFlowPyrLK(prev, cur, from, fwd, stF, errF, win, LK_MAX_LEVEL)
            if (fwd.toArray().size < n) return null
            Video.calcOpticalFlowPyrLK(cur, prev, fwd, bwd, stB, errB, win, LK_MAX_LEVEL)
            val p = fwd.toArray()
            val b = bwd.toArray()
            val sf = stF.toArray()
            val sb = stB.toArray()
            val ok = BooleanArray(n)
            for (i in 0 until n) {
                if (i < p.size && i < b.size && i < sf.size && i < sb.size &&
                    sf[i].toInt() == 1 && sb[i].toInt() == 1
                ) {
                    val e = kotlin.math.hypot(p[i].x - b[i].x, p[i].y - b[i].y)
                    ok[i] = e <= LK_FB_MAX_ERR_PX
                }
            }
            return LkTrack(p, ok)
        } catch (t: Throwable) {
            Log.w(TAG, "LK fb : ${t.message}")
            return null
        } finally {
            lkCostMs = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6f
            lkCostMax = maxOf(lkCostMax, lkCostMs)
            if (++lkCostN >= LK_LOG_EVERY) {
                Log.d(TAG, String.format(Locale.US, "lk fb n=%d cost=%.2f max=%.2f", n, lkCostMs, lkCostMax))
                lkCostN = 0; lkCostMax = 0f
            }
            fwd.release(); bwd.release(); stF.release(); stB.release(); errF.release(); errB.release()
        }
    }

    /**
     * Ancre UN SEUL trait (repère capteur) : points intérieurs 25 % / 75 %, suivis au flux optique ;
     * perte prolongée → marqué perdu, balayé par l'appelant.
     */
    private fun trackAnchorLine(src: Mat, anchor: LineAnchor) {
        val prev = anchor.prev
        if (prev != null && prev.cols() == src.cols() && prev.rows() == src.rows()) {
            var lost = false
            try {
                val from = org.opencv.core.MatOfPoint2f(
                    org.opencv.core.Point(anchor.a.x.toDouble(), anchor.a.y.toDouble()),
                    org.opencv.core.Point(anchor.b.x.toDouble(), anchor.b.y.toDouble())
                )
                val track = lkForwardBackward(prev, src, from)
                if (track != null && track.ok.size >= 2 && track.ok[0] && track.ok[1]) {
                    anchor.a = Pt(track.pts[0].x.toFloat(), track.pts[0].y.toFloat())
                    anchor.b = Pt(track.pts[1].x.toFloat(), track.pts[1].y.toFloat())
                } else lost = true
                from.release()
            } catch (t: Throwable) {
                Log.w(TAG, "LK trait : ${t.message}")
                lost = true
            }
            anchor.lost = if (lost) anchor.lost + 1 else 0
        }
        anchor.prev = refreshSnapshot(anchor.prev, src)
    }

    /**
     * Re-ancrage périodique sur une détection FRAÎCHE : recale le trait sur un segment HoughLinesP
     * quasi parallèle et proche (anti-dérive LK), mélange 50/50 pour éviter tout saut.
     */
    private fun reanchorLine(anchor: LineAnchor) {
        val e = edges ?: return
        // Balayage réduit (VERROUILLÉ) : [edges] date d'une frame pleine résolution antérieure —
        // on ne recale pas un trait sur une trame Canny périmée, on attend la prochaine détection
        // pleine résolution (retour en RECHERCHE ou frame de recalage).
        if (lastSweepHalf) return
        val (cur0, cur1) = lineEnds(anchor.a, anchor.b)
        val curDx = cur1.x - cur0.x
        val curDy = cur1.y - cur0.y
        val curLen = kotlin.math.hypot(curDx, curDy)
        if (curLen < 1e-3f) return
        val diag = kotlin.math.hypot(e.cols().toDouble(), e.rows().toDouble()).toFloat()
        val midCur = Pt((cur0.x + cur1.x) / 2f, (cur0.y + cur1.y) / 2f)
        val lines = Mat()
        try {
            Imgproc.HoughLinesP(
                e, lines, 1.0, Math.PI / 180.0, HOUGH_THRESHOLD,
                (MIN_LINE_LEN_RATIO * diag * 0.7).toDouble(),
                (MAX_LINE_GAP_RATIO * minOf(e.cols(), e.rows())).toDouble().coerceAtLeast(4.0)
            )
            if (lines.cols() == 0) return
            var best: List<Pt>? = null
            var bestScore = Float.MAX_VALUE
            for (i in 0 until lines.rows()) {
                val v = lines.get(i, 0) ?: continue
                if (v.size < 4) continue
                val a = Pt(v[0].toFloat(), v[1].toFloat())
                val b = Pt(v[2].toFloat(), v[3].toFloat())
                val dx = b.x - a.x
                val dy = b.y - a.y
                val len = kotlin.math.hypot(dx, dy)
                if (len < 1e-3f) continue
                val cos = ((curDx * dx + curDy * dy) / (curLen * len)).coerceIn(-1f, 1f)
                val ang = Math.toDegrees(kotlin.math.acos(kotlin.math.abs(cos)).toDouble()).toFloat()
                if (ang > LINE_REANCHOR_MAX_ANGLE_DEG) continue
                val mid = Pt((a.x + b.x) / 2f, (a.y + b.y) / 2f)
                val md = kotlin.math.hypot(mid.x - midCur.x, mid.y - midCur.y)
                if (md > diag * LINE_REANCHOR_MAX_DIST_RATIO) continue
                val score = md + ang
                if (score < bestScore) { bestScore = score; best = listOf(a, b) }
            }
            if (best != null) {
                val a = best[0]
                val b = best[1]
                anchor.a = Pt(
                    anchor.a.x * 0.5f + (a.x + (b.x - a.x) * 0.25f) * 0.5f,
                    anchor.a.y * 0.5f + (a.y + (b.y - a.y) * 0.25f) * 0.5f
                )
                anchor.b = Pt(
                    anchor.b.x * 0.5f + (a.x + (b.x - a.x) * 0.75f) * 0.5f,
                    anchor.b.y * 0.5f + (a.y + (b.y - a.y) * 0.75f) * 0.5f
                )
                anchor.lost = 0
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Re-ancrage trait : ${t.message}")
        } finally {
            lines.release()
        }
    }

    /** Détache TOUS les traits et repasse en détection auto (idempotent). */
    private fun clearLineAnchors() {
        if (lineAnchors.isEmpty()) return
        for (a in lineAnchors) a.prev?.release()
        lineAnchors.clear()
        bandStep = 0
        centerStep = 0
        if (lineWasEmitted) {
            lineWasEmitted = false
            postLine(emptyList())
        }
    }

    /** Publie les traits ancrés en repère ÉCRAN (découpés au cadre image) pour l'overlay. */
    private fun emitLines(rotationDeg: Int, srcW: Int, srcH: Int) {
        val frames = ArrayList<LineAnchorFrame>(lineAnchors.size)
        for (anchor in lineAnchors) {
            val (full0, full1) = lineEnds(anchor.a, anchor.b)
            val clipped = DocGeometry.clipSegmentToRect(full0, full1, srcW, srcH) ?: continue
            val (ends, dims) = DocGeometry.rotateToUpright(listOf(clipped.first, clipped.second), rotationDeg, srcW, srcH)
            frames.add(LineAnchorFrame(ends[0], ends[1], dims.first, dims.second, DocGeometry.isAxisLine(ends[0], ends[1])))
        }
        if (frames.isEmpty()) {
            if (lineWasEmitted) {
                lineWasEmitted = false
                postLine(emptyList())
            }
            return
        }
        lineWasEmitted = true
        postLine(frames)
    }

    private fun postLine(frames: List<LineAnchorFrame>) {
        main.post { if (!closed) onLine(frames) }
    }

    /**
     * Publication des guides : coalescée comme [post] (le thread principal garde la dernière
     * valeur, jamais une file de runnables si une frame est lente).
     */
    private val pendingGuides = java.util.concurrent.atomic.AtomicReference<GuideFrame?>(null)
    private val guidesQueued = java.util.concurrent.atomic.AtomicBoolean(false)
    private val guidesRunnable = Runnable {
        guidesQueued.set(false)
        val g = pendingGuides.getAndSet(null)
        if (!closed) onGuides(g)
    }

    private fun postGuides(g: GuideFrame?) {
        pendingGuides.set(g)
        if (guidesQueued.compareAndSet(false, true)) main.post(guidesRunnable)
    }

    /** Efface les filets (entrée en mode manuel, ou sortie de recherche) sans laisser de reste. */
    private fun clearGuides() {
        if (guideWasEmitted) {
            guideWasEmitted = false
            postGuides(null)
        }
    }

    private fun alignCyclic(prev: List<Pt>, cand: List<Pt>): List<Pt> {
        var best = cand
        var bestD = Float.MAX_VALUE
        for (shift in 0..3) {
            var d = 0f
            for (i in 0 until 4) d += dist(prev[i], cand[(i + shift) % 4])
            if (d < bestD) { bestD = d; best = List(4) { i -> cand[(i + shift) % 4] } }
        }
        return best
    }

    private fun dist(a: Pt, b: Pt): Float {
        val dx = a.x - b.x; val dy = a.y - b.y
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    private fun meanVertexDist(a: List<Pt>, b: List<Pt>): Float {
        var d = 0f
        for (i in 0 until minOf(a.size, b.size)) d += dist(a[i], b[i])
        return d / minOf(a.size, b.size)
    }

    /** Centroïde d'un polygone (repère de ses points). */
    private fun centroid(pts: List<Pt>): Pt {
        if (pts.isEmpty()) return Pt(0f, 0f)
        var x = 0f
        var y = 0f
        for (p in pts) { x += p.x; y += p.y }
        return Pt(x / pts.size, y / pts.size)
    }

    /**
     * Cohérence inter-frames d'un quad APPROXIMÉ : il doit être resté à ≤ 3 % de la diagonale de sa
     * position précédente (alignement cyclique des sommets) et vu il y a moins de 400 ms. Sans cette
     * exigence, un contour ouvert qui « saute » d'un objet à l'autre déclencherait un verrou.
     */
    private fun isApproxStable(approx: List<Pt>, diag: Float): Boolean {
        val prev = lastApprox ?: return false
        if (SystemClock.elapsedRealtime() - lastApproxAt > 400L) return false
        if (prev.size != 4 || approx.size != 4) return false
        return meanVertexDist(prev, alignCyclic(prev, approx)) <= diag * APPROX_STABLE_RATIO
    }

    /** HOLD effectif : court en recherche, long quand la cible est verrouillée. */
    private fun holdMs(): Long = if (lockState == DocLockState.LOCKED) LOCK_HOLD_MS else HOLD_MS

    /**
     * Machine d'état du verrou, avancée d'un cran par frame :
     * RECHERCHE → CADÉ ([LOCK_FRAMES] frames valides consécutives **et** quad stable sur les
     * [LOCK_STABLE_PAIRS] dernières mesures) → VERROUILLÉ (CADÉ tenu ≥ [LOCK_MS] **et** surface
     * ≥ [LOCK_MIN_AREA_RATIO] de la trame). Un quad instable remet le chrono du CADÉ à zéro.
     * [LOCK_LOST_MS] sans aucune cible font repasser en RECHERCHE.
     */
    private fun stepLock(valid: Boolean, stable: Boolean, areaRatio: Float, now: Long) {
        if (valid) {
            // Début d'une acquisition : 1re frame valide depuis RECHERCHE (les trous de détection
            // en cours de séquence ne remettent pas le chrono à zéro).
            if (lockState == DocLockState.SEARCH && seenStreak == 0) seenSinceAt = now
            seenStreak++
            lastValidStepAt = now
            when (lockState) {
                DocLockState.SEARCH -> if (seenStreak >= LOCK_FRAMES && stable) {
                    lockState = DocLockState.FRAMED
                    framedAt = now
                }
                DocLockState.FRAMED -> {
                    if (!stable || areaRatio < LOCK_MIN_AREA_RATIO) {
                        framedAt = now
                    } else if (now - framedAt >= LOCK_MS) {
                        lockState = DocLockState.LOCKED
                        TapMemory.clear()   // accroche obtenue : plus rien à retenir du doigt
                        lockedAt = now
                        // Mesure R4/R5 : délai réel d'acquisition, du 1er quad vu au verrou.
                        Log.d(
                            TAG,
                            String.format(
                                Locale.US,
                                "lock acquisition=%d ms (frame=%d, framed=%d) paliers=%d",
                                now - seenSinceAt, seenStreak, now - framedAt, acquireSteps
                            )
                        )
                    }
                }
                DocLockState.LOCKED -> Unit
            }
        } else {
            seenStreak = 0
            if (lockState != DocLockState.SEARCH) {
                // Hors champ : le seul décrochage immédiat. Sinon on tient le temps long du verrou.
                val q: List<Pt>? = lastQuad
                var sortie = false
                if (q != null && q.size >= 4 && uprightW > 0 && uprightH > 0) {
                    sortie = true
                    for (k in 0 until 4) {
                        val x = q[k].x
                        val y = q[k].y
                        val dehors = x < 0f || y < 0f || x > uprightW.toFloat() || y > uprightH.toFloat()
                        if (!dehors) {
                            sortie = false
                            break
                        }
                    }
                }
                val delai = if (lockState == DocLockState.LOCKED) LOCK_LOST_MS else LOCK_LOST_FRAMED_MS
                if (sortie || now - lastValidStepAt > delai) resetLock()
            }
        }
    }

    /**
     * Décrochage unifié et silencieux (S2) : libère TOUT — verrou, coins manuels, traits —
     * sans toast. Utilisé par la secousse et par un tap qui ne tombe sur aucune cible.
     */
    private fun releaseAll() {
        resetLock()
        if (manualPts.isNotEmpty()) {
            manualPts.clear()
            manualLost = IntArray(4); manualLostAt = LongArray(4)
            manualLockedAt = 0L
            manualPrev?.release()
            manualPrev = null
        }
        clearLineAnchors()
        if (lastEmitted != null) {
            lastEmitted = null
            post(null)
        }
    }

    /** Retour en RECHERCHE : la cible suivie est abandonnée. */
    private fun resetLock() {
        lockState = DocLockState.SEARCH
        seenStreak = 0
        framedAt = 0L
        lockedAt = 0L
        seenSinceAt = 0L
        lastValidStepAt = 0L
        lastQuad = null
        lastQuadAt = 0L
        lockHist.clear()
        centerStep = 0
    }

    /** Tap : verrouille le candidat sous le doigt, ou libère la cible si le tap tombe à côté. */
    /** Dilate (ou érode) un quadrilatère autour de son centre. */
    private fun expandQuad(q: List<Pt>, pct: Float): List<Pt> {
        if (pct == 0f || q.size != 4) return q
        val k = 1f + pct / 100f
        if (k <= 0.1f) return q
        var cx = 0f
        var cy = 0f
        for (p in q) { cx += p.x; cy += p.y }
        cx /= 4f
        cy /= 4f
        return q.map { Pt(cx + (it.x - cx) * k, cy + (it.y - cy) * k) }
    }

    private fun lockOrReleaseAt(p: Pt, rot: Int, now: Long) {
        // Le tap retient la cible : ses références servent tant que rien n'est accroché.
        TapMemory.addPoint(p)
        val hit = lastCandsUpright.firstOrNull { DocGeometry.pointInPolygon(p, it.second) }
        if (hit == null) {
            // Un tap qui ne trouve rien LIBÈRE la cible courante : sinon le cadre restait collé à
            // l'objet précédent et refusait d'en cibler un autre.
            resetLock()
            // Rien sous le doigt : on ne jette pas le tap. Le point est retenu (la recherche se
            // recentre dessus) et, si un contour existe à proximité, sa forme est mémorisée pour
            // que la détection l'accroche d'elle-même à la frame suivante.
            val src = tapSrc
            if (src != null && !src.empty()) {
                val pRaw = DocGeometry.unrotateToRaw(p, rot, uprightW, uprightH)
                val local = detectQuadNear(src, pRaw)
                if (local != null && local.size == 4) {
                    run {
                        val swap = rot == 90 || rot == 270
                        val cw = if (swap) uprightH else uprightW
                        val ch = if (swap) uprightW else uprightH
                        if (cw > 0 && ch > 0) TapMemory.record(local, cw, ch)
                    }
                }
            }
            return
        }
        lastQuad = hit.first.pts
        lastQuadRot = rot
        lastQuadAt = now
        lastValidAt = now
        lockState = DocLockState.LOCKED
        seenStreak = LOCK_FRAMES
        lastValidStepAt = now
        lockedAt = now
        lockHist.clear()
        lockHist.add(hit.first.pts)
        // Accroché : les références de tap ont fait leur travail, on les efface. Le tap suivant
        // repart de zéro.
        TapMemory.clear()
    }

    /**
     * Re-détection CIBLÉE autour d'un point (repère capteur, celui de la trame brute) : crop carré
     * de [ROI_SIDE_RATIO] × min(largeur, hauteur) centré sur le point, seuils abaissés (Canny
     * [CANNY_LOW_ROI]/[CANNY_HIGH_ROI], aire 3 %, angles ±45°, rectangularité 0.5) pour retrouver
     * un document que la détection plein cadre rate (fond faiblement contrasté, objet partiel).
     *
     * Sélection (voir [DocGeometry.pickBestAt]) : le plus GRAND quad contenant le point — c'est la
     * page ; à défaut son centroïde le plus proche (≤ [ROI_CENTROID_RADIUS_RATIO] × côté du crop).
     * Retourne les 4 coins en repère CAPTEUR.
     */
    /** Recopie [src] dans [prev] en réutilisant le Mat (pas de réallocation) ; crée au 1er appel. */
    private fun refreshSnapshot(prev: Mat?, src: Mat): Mat {
        val dst = prev ?: return try { src.clone() } catch (t: Throwable) { Log.w(TAG, "snapshot : ${t.message}"); Mat() }
        return try {
            src.copyTo(dst); dst
        } catch (t: Throwable) {
            Log.w(TAG, "snapshot : ${t.message}")
            dst.release()
            try { src.clone() } catch (t2: Throwable) { Mat() }
        }
    }

    /** Tampons réutilisés par les détections au tap (ROI / blob) : fini les allocs JNI par tap. */
    private class TapScratch {
        val enh = Mat(); val blur = Mat(); val bin = Mat(); val hier = Mat(); val bw = Mat()
        fun release() { listOf(enh, blur, bin, hier, bw).forEach { it.release() } }
    }
    private var tapScratch: TapScratch? = null
    private fun tapScratch(): TapScratch = tapScratch ?: TapScratch().also { tapScratch = it }

    private fun detectQuadNear(src: Mat, p: Pt): List<Pt>? {
        if (src.empty()) return null
        val w = src.cols()
        val h = src.rows()
        val side = (ROI_SIDE_RATIO * minOf(w, h)).toInt()
        if (side < ROI_MIN_SIDE_PX || side > minOf(w, h)) return null
        val x0 = (p.x - side / 2f).toInt().coerceIn(0, w - side)
        val y0 = (p.y - side / 2f).toInt().coerceIn(0, h - side)
        val roi = Mat(src, Rect(x0, y0, side, side))
        val sp = tapScratch()
        val enhR = sp.enh; val blurR = sp.blur; val binR = sp.bin; val hierR = sp.hier
        try {
            val c = clahe
            if (c != null) c.apply(roi, enhR) else roi.copyTo(enhR)
            Imgproc.bilateralFilter(enhR, blurR, BILATERAL_D, BILATERAL_SIGMA, BILATERAL_SIGMA)
            Imgproc.Canny(blurR, binR, CANNY_LOW_ROI, CANNY_HIGH_ROI)
            val core = kernel ?: return null
            Imgproc.morphologyEx(binR, binR, Imgproc.MORPH_CLOSE, core)
            var local = quadCandidatesIn(
                binR, roi, hierR,
                ROI_MIN_AREA_RATIO.toDouble(), ROI_MAX_ANGLE_DEV_DEG, ROI_MIN_RECTANGULARITY
            )
            // Voie seuillage adaptatif : même repli que la détection plein cadre (papier sombre/ombre).
            if (local.isEmpty()) {
                val bwR = sp.bw
                try {
                    for (type in intArrayOf(Imgproc.THRESH_BINARY, Imgproc.THRESH_BINARY_INV)) {
                        Imgproc.adaptiveThreshold(
                            blurR, bwR, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, type,
                            ROI_ADAPTIVE_BLOCK, ADAPTIVE_C
                        )
                        Imgproc.morphologyEx(bwR, bwR, Imgproc.MORPH_CLOSE, core)
                        local = quadCandidatesIn(
                            bwR, roi, hierR,
                            ROI_MIN_AREA_RATIO.toDouble(), ROI_MAX_ANGLE_DEV_DEG, ROI_MIN_RECTANGULARITY
                        )
                        if (local.isNotEmpty()) break
                    }
                } finally {
                    /* bwR réutilisé (pool) */
                }
            }
            if (local.isEmpty()) return null
            val here = Pt(p.x - x0, p.y - y0)   // repère du crop
            // Le plus GRAND quad du crop qui contient le doigt (la page), jamais le plus petit :
            // ce dernier ancrait une étiquette / un bloc de texte au lieu du document.
            val chosen = DocGeometry.pickBestAt(
                here, local, ROI_CENTROID_RADIUS_RATIO * side
            ) { it.pts } ?: return null
            return chosen.pts.map { Pt(it.x + x0, it.y + y0) }
        } finally {
            roi.release()  // tampons du pool conservés pour le prochain tap
        }
    }

    /**
     * Redresse un quad en rectangle : si un coin dévie de plus de 8° de l'angle droit, l'ensemble
     * est remplacé par son minAreaRect (rectangle englobant optimal, coins 90°). Un quad déjà
     * rectangulaire est renvoyé tel quel. Utilisé UNIQUEMENT à l'ancrage au tap (les coins
     * manipulés à la main et le suivi LK ne sont pas touchés).
     */
    private fun rectifyQuad(q: List<Pt>): List<Pt> {
        if (q.size != 4) return q
        fun angleAt(a: Pt, b: Pt, c: Pt): Double {
            val ax = (a.x - b.x).toDouble(); val ay = (a.y - b.y).toDouble()
            val cx = (c.x - b.x).toDouble(); val cy = (c.y - b.y).toDouble()
            val n = kotlin.math.hypot(ax, ay) * kotlin.math.hypot(cx, cy)
            if (n < 1e-6) return 90.0
            val cos = ((ax * cx + ay * cy) / n).coerceIn(-1.0, 1.0)
            return Math.toDegrees(kotlin.math.acos(cos))
        }
        var maxDev = 0.0
        for (i in 0 until 4) {
            val dev = kotlin.math.abs(angleAt(q[i], q[(i + 1) % 4], q[(i + 2) % 4]) - 90.0)
            if (dev > maxDev) maxDev = dev
        }
        if (maxDev <= 8.0) return q
        val m = MatOfPoint2f(*q.map { Point(it.x.toDouble(), it.y.toDouble()) }.toTypedArray())
        val rect = Imgproc.minAreaRect(m)
        m.release()
        val box = MatOfPoint2f()
        Imgproc.boxPoints(rect, box)
        val out = box.toArray().map { Pt(it.x.toFloat(), it.y.toFloat()) }
        box.release()
        return out
    }

    /**
     * Dernier repli de l'auto-sélection (tap / visée) : objet PLEIN et approximativement CONVEXE
     * sous le doigt (rond, goutte, TV allongée…), indépendamment des 4-6 sommets. Segmente en
     * Otsu (deux polarités), retient le plus grand blob contient-le-doigt (solidité ≥ 0,75),
     * englobé dans son minAreaRect. Réservé au tap : le scan auto n'utilise jamais ce chemin.
     */
    private fun detectBlobNear(src: Mat, p: Pt): List<Pt>? {
        if (src.empty()) return null
        val w = src.cols()
        val h = src.rows()
        val side = (ROI_SIDE_RATIO * minOf(w, h)).toInt()
        if (side < ROI_MIN_SIDE_PX || side > minOf(w, h)) return null
        val x0 = (p.x - side / 2f).toInt().coerceIn(0, w - side)
        val y0 = (p.y - side / 2f).toInt().coerceIn(0, h - side)
        val roi = Mat(src, Rect(x0, y0, side, side))
        val sp2 = tapScratch()
        val enhR = sp2.enh; val blurR = sp2.blur; val bin = sp2.bin; val hierR = sp2.hier
        try {
            val c = clahe
            if (c != null) c.apply(roi, enhR) else roi.copyTo(enhR)
            Imgproc.bilateralFilter(enhR, blurR, BILATERAL_D, BILATERAL_SIGMA, BILATERAL_SIGMA)
            var bestQuad: List<Pt>? = null
            var bestArea = 0.0
            val core = kernel ?: return null
            val px = Point((p.x - x0).toDouble(), (p.y - y0).toDouble())
            for (inv in booleanArrayOf(false, true)) {
                val type = (if (inv) Imgproc.THRESH_BINARY_INV else Imgproc.THRESH_BINARY) + Imgproc.THRESH_OTSU
                Imgproc.threshold(blurR, bin, 0.0, 255.0, type)
                Imgproc.morphologyEx(bin, bin, Imgproc.MORPH_CLOSE, core)
                Imgproc.erode(bin, bin, core)  // affine la cible : colle au cœur plein, pas au halo de flou
                val contours = ArrayList<MatOfPoint>()
                Imgproc.findContours(bin, contours, hierR, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
                for (c0 in contours) {
                    val area = Imgproc.contourArea(c0)
                    if (area < 0.05 * side * side.toDouble()) { c0.release(); continue }
                    val c2fArr = c0.toArray()
                    val cInt = MatOfPoint(*c2fArr)
                    val c2f = MatOfPoint2f(*c2fArr)
                    val hull = MatOfInt()
                    Imgproc.convexHull(cInt, hull)
                    val hullArr = hull.toArray().map { c2fArr[it] }.toTypedArray()
                    var hullArea = 0.0
                    if (hullArr.size >= 3) {
                        val hullMat = MatOfPoint(*hullArr)
                        hullArea = Imgproc.contourArea(hullMat)
                        hullMat.release()
                    }
                    val solidity = if (hullArea > 0.0) area / hullArea else 0.0
                    val contains = Imgproc.pointPolygonTest(c2f, px, false) >= 0
                    if (contains && solidity >= 0.75f && area > bestArea) {
                        val rect = Imgproc.minAreaRect(c2f)
                        val rw = rect.size.width; val rh = rect.size.height
                        val maxR = maxOf(rw, rh); val minR = minOf(rw, rh)
                        if (minR > 1f && maxR / minR <= 10f) {
                            val box = MatOfPoint2f()
                            Imgproc.boxPoints(rect, box)
                            bestQuad = box.toArray().map { Pt((it.x + x0).toFloat(), (it.y + y0).toFloat()) }
                            bestArea = area
                            box.release()
                        }
                    }
                    c2f.release(); c0.release(); hull.release(); cInt.release()
                }
            }
            return bestQuad
        } finally {
            roi.release()  // tampons du pool conservés pour le prochain tap
        }
    }

    /**
     * Canny sur gris rehaussé (CLAHE + bilateral) puis repli sur seuillage adaptatif à grande
     * fenêtre (fond clair ou foncé) : indispensable sur papier sombre / sous ombre, où Canny 40/130
     * ne rend aucun contour.
     */
    private fun findQuadCandidates(src: Mat, set: SweepSet): List<QuadCand> {
        approxQuad = null
        lastPath = "none"
        rejArea = 0; rejShape = 0; seenContours = 0
        sweepMask = 0
        val enh = set.enh
        val blur = set.blur
        val canny = set.canny
        val hier = hierarchy ?: return emptyList()
        val core = kernel ?: return emptyList()
        // Balayage : 3 couples Canny (du strict au très tolérant), le premier palier qui produit un
        // quad crédible gagne (path = canny1/2/3). Cadencé : passe 1 chaque frame, passe 2 une
        // frame sur deux, passe 3 une frame sur quatre (voir [SweepPolicy]) — sur une scène à
        // faible contraste c'est la voie « adaptive » qui gagne de toute façon, et sur 3 passes
        // les deux dernières ne payaient que pour être jetées.
        val sweepArea = 0.008      // mode unique relâché : aire min 0,8 % du frame
        val sweepAngleDev = 50f    // … et 50° de tolérance angulaire
        val sweepRect = 0.52f
        val sweepCanny = arrayOf(
            doubleArrayOf(40.0, 120.0),
            doubleArrayOf(25.0, 80.0),
            doubleArrayOf(12.0, 45.0)
        )
        val sensAdaptiveC = 4.0
        // Égalisation de contraste locale AVANT tout : les bords du papier ressortent même en faible
        // lumière. Même image rehaussée pour les deux voies (Canny et seuillage adaptatif).
        val c = clahe
        if (c != null) c.apply(src, enh) else src.copyTo(enh)
        // Bilateral : lisse le bruit en préservant les bords (le flou gaussien effaçait les bords fins).
        Imgproc.bilateralFilter(enh, blur, BILATERAL_D, BILATERAL_SIGMA, BILATERAL_SIGMA)
        val f = frameCount
        for ((i, th) in sweepCanny.withIndex()) {
            if (!SweepPolicy.passEnabled(i, f)) { sweepSkippedPasses++; continue }
            sweepMask = sweepMask or (1 shl i)
            Imgproc.Canny(blur, canny, th[0], th[1])
            Imgproc.morphologyEx(canny, canny, Imgproc.MORPH_CLOSE, core)
            Imgproc.dilate(canny, canny, core)
            quadCandidatesIn(canny, src, hier, sweepArea, sweepAngleDev, sweepRect).let { if (it.isNotEmpty()) { lastPath = "canny" + (i + 1); return it } }
        }
        val bw = set.bw
        for (type in intArrayOf(Imgproc.THRESH_BINARY, Imgproc.THRESH_BINARY_INV)) {
            Imgproc.adaptiveThreshold(blur, bw, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, type, ADAPTIVE_BLOCK, sensAdaptiveC)
            Imgproc.morphologyEx(bw, bw, Imgproc.MORPH_CLOSE, core)
            quadCandidatesIn(bw, src, hier, sweepArea, sweepAngleDev, sweepRect).let {
                if (it.isNotEmpty()) {
                    lastPath = if (type == Imgproc.THRESH_BINARY) "adaptive" else "adaptive-inv"
                    return it
                }
            }
        }
        // Aucun quad fermé : repli « contour ouvert » (page partiellement visible / bord coupé).
        approxQuad = approxQuadIn(canny, src, hier) ?: approxQuadIn(bw, src, hier)
        if (approxQuad != null) lastPath = "approx"
        // Guides magnétiques : profils d'énergie calculés sur la trame Canny DÉJÀ produite par le
        // balayage (aucun Canny, aucun clone en plus) — seulement en recherche, où ils servent.
        if (lockState == DocLockState.SEARCH) computeGuides(canny)
        return emptyList()
    }

    /**
     * Guides magnétiques : moyenne des contours par colonne (`dim = 0`) et par ligne (`dim = 1`)
     * sur la trame binaire du balayage, puis meilleur pic crédible autour du centre de l'écran.
     * Les deux profils tiennent en deux [Core.reduce] natifs (pas de boucle Kotlin sur les pixels).
     * Coût mesuré ([guideMs]) ; au-delà de [GuideBudget.BUDGET_MS], le calcul saute une frame sur
     * deux et réaffiche les positions précédentes.
     */
    private fun computeGuides(canny: Mat) {
        val w = canny.cols(); val h = canny.rows()
        guideComputed = true            // par défaut : on réutilise les positions précédentes
        if (w < 32 || h < 32) return
        if (!guideBudget.due(frameCount)) return
        val t = SystemClock.elapsedRealtimeNanos()
        val colMat = colProfileMat(w)
        val rowMat = rowProfileMat(h)
        if (colMat == null || rowMat == null) return
        val cols = if (guideCols.size == w) guideCols else FloatArray(w).also { guideCols = it }
        val rows = if (guideRows.size == h) guideRows else FloatArray(h).also { guideRows = it }
        try {
            Core.reduce(canny, colMat, 0, Core.REDUCE_AVG, CvType.CV_32F)
            Core.reduce(canny, rowMat, 1, Core.REDUCE_AVG, CvType.CV_32F)
            colMat.get(0, 0, cols)
            rowMat.get(0, 0, rows)
        } catch (t2: Throwable) {
            Log.w(TAG, "guides (profils) : ${t2.message}")
            return
        }
        // Colonne/ligne de la trame CAPTEUR → filet en repère ÉCRAN (rotation 90/270 échange les axes).
        // La fenêtre ±12 % du centre ne voit que les arêtes qui passent près du milieu de l'axe :
        // les BORDS de la feuille (le cas le plus utile en cadrage document) en sont exclus. Repli
        // [GuideFinder.pickAny] (seuil global plus strict) pour ces arêtes franches hors fenêtre —
        // c'est ce qui rend le filet VERTICAL détectable en portrait, où il tombe aux extrémités de
        // l'axe capteur (mesuré : h ≈ 493/522 systématique, v toujours nul avant ce repli).
        val swap = imageRotDeg == 90 || imageRotDeg == 270
        // Trame RÉDUITE (demi-résolution) : coordonnées ramenées au repère plein cadre avant de
        // projeter, sinon le filet est publié à la moitié de sa position réelle.
        val scale = if (lastSweepHalf) 2 else 1
        val fw = w * scale
        val fh = h * scale
        val cx = (GuideFinder.pick(cols, w, w / 2f, GuideFinder.WINDOW_FRAC * w)
            ?: GuideFinder.pickAny(cols, w))?.times(scale)
        val cy = (GuideFinder.pick(rows, h, h / 2f, GuideFinder.WINDOW_FRAC * h)
            ?: GuideFinder.pickAny(rows, h))?.times(scale)
        guideV = null; guideH = null
        if (cx != null) {
            val (up, _) = DocGeometry.rotateToUpright(listOf(Pt(cx, fh / 2f)), imageRotDeg, fw, fh)
            val p = up.first()
            if (swap) guideH = p.y else guideV = p.x
        }
        if (cy != null) {
            val (up, _) = DocGeometry.rotateToUpright(listOf(Pt(fw / 2f, cy)), imageRotDeg, fw, fh)
            val p = up.first()
            if (swap) guideV = p.x else guideH = p.y
        }
        guideMs = (SystemClock.elapsedRealtimeNanos() - t) / 1_000_000.0
        guideBudget.observe(guideMs.toFloat())
    }

    private fun colProfileMat(w: Int): Mat? {
        var m = guideColMat
        if (m == null || m.cols() != w) { m?.release(); m = Mat(1, w, CvType.CV_32F); guideColMat = m }
        return m
    }

    private fun rowProfileMat(h: Int): Mat? {
        var m = guideRowMat
        if (m == null || m.rows() != h) { m?.release(); m = Mat(h, 1, CvType.CV_32F); guideRowMat = m }
        return m
    }

    /**
     * Repli « contour ouvert » : plus grand contour externe ≥ [MIN_AREA_RATIO] de l'image dont la
     * forme approxime un rectangle (voir [approximatesRectangle]). Les sommets manquants viennent du
     * [Imgproc.minAreaRect] du contour — d'où un quad APPROXIMÉ, heuristique de visée uniquement.
     */
    private fun approxQuadIn(bin: Mat, src: Mat, hier: Mat): List<Pt>? {
        val contours = ArrayList<MatOfPoint>()
        Imgproc.findContours(bin, contours, hier, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        val sensRatio = 0.03
        val minArea = src.cols().toDouble() * src.rows() * sensRatio
        var best: List<Pt>? = null
        var bestArea = 0.0
        for (contour in contours) {
            try {
                val area = Imgproc.contourArea(contour)
                if (area < minArea || area <= bestArea) continue
                val curve = MatOfPoint2f(*contour.toArray())
                try {
                    val approx = MatOfPoint2f()
                    try {
                        Imgproc.approxPolyDP(curve, approx, APPROX_EPS * Imgproc.arcLength(curve, true), true)
                        if (approx.total() != 3L && approx.total() != 4L) continue
                        val pts = approx.toArray().map { Pt(it.x.toFloat(), it.y.toFloat()) }
                        if (!approximatesRectangle(pts, curve)) continue
                        val box = MatOfPoint2f()
                        try {
                            Imgproc.boxPoints(Imgproc.minAreaRect(curve), box)
                            best = box.toArray().map { Pt(it.x.toFloat(), it.y.toFloat()) }
                            bestArea = area
                        } finally {
                            box.release()
                        }
                    } finally {
                        approx.release()
                    }
                } finally {
                    curve.release()
                }
            } finally {
                contour.release()
            }
        }
        return best
    }

    /**
     * Forme « qui approche un rectangle » : 4 points → tous les angles à ±[APPROX_MAX_ANGLE_DEV] de
     * 90° ; 3 points (contour ouvert en L, un coin coupé) → un angle droit à ±30° et un triangle qui
     * remplit au moins [APPROX_TRI_FILL] de son minAreaRect.
     */
    private fun approximatesRectangle(pts: List<Pt>, curve: MatOfPoint2f): Boolean {
        if (pts.size == 4) return DocGeometry.isRectangleLike(pts, APPROX_MAX_ANGLE_DEV)
        var maxAngle = 0f
        for (i in pts.indices) maxAngle = maxOf(maxAngle, DocGeometry.interiorAngleDeg(pts, i))
        if (maxAngle.isNaN() || kotlin.math.abs(maxAngle - 90f) > APPROX_MAX_ANGLE_DEV) return false
        val rect = Imgproc.minAreaRect(curve)
        val rectArea = rect.size.width * rect.size.height
        if (rectArea <= 0.0) return false
        return DocGeometry.polygonArea(pts) / rectArea.toFloat() >= APPROX_TRI_FILL
    }

    /**
     * Sélection manuelle d'objet : double tap sur le document → quad ancré (LK). 4 coins ou rien.
     * optical flow pyramidal (Lucas-Kanade) d'une frame à l'autre — ancré sur le document,
     * indépendant du contraste. Retourne true si le mode manuel est actif (détection auto coupée).
     */
    private fun handleManual(now: Long, rot: Int, srcW: Int, srcH: Int, src: Mat): Boolean {
        if (pendingManualClear) {
            pendingManualClear = false
            manualPts.clear(); manualLost = IntArray(4); manualLostAt = LongArray(4); manualLockedAt = 0L
            manualPrev?.release(); manualPrev = null
            lastEmitted = null
            post(null)
        }
        // Quad posé au doigt (glisser / poignées de coin) : vue → redressé → capteur brut.
        pendingSetManualQuad?.let { req ->
            pendingSetManualQuad = null
            var applied = false
            val uprightW = if (rot == 90 || rot == 270) srcH else srcW
            val uprightH = if (rot == 90 || rot == 270) srcW else srcH
            val vw = req[8]; val vh = req[9]
            val raw = ArrayList<Pt>(4)
            var ok = true
            for (i in 0 until 4) {
                val up = DocGeometry.unmapFromView(Pt(req[i * 2], req[i * 2 + 1]), uprightW, uprightH, vw, vh)
                if (up == null) { ok = false; break }
                raw.add(DocGeometry.unrotateToRaw(up, rot, srcW, srcH))
            }
            if (ok) {
                manualPts.clear()
                manualPts.addAll(raw)
                manualLost = IntArray(4); manualLostAt = LongArray(4); manualLockedAt = SystemClock.elapsedRealtime()
                manualPrev?.release(); manualPrev = null
                clearLineAnchors()
                lastEmitted = null
                applied = true
            }
            if (applied) main.post { onManualQuadApplied() }
        }
        if (manualPts.isEmpty()) return false

        // Abandon automatique : un coin perdu trop longtemps → on lâche tout et on repasse en auto.
        if (manualPts.size == 4 && manualLostAt.any { it != 0L && now - it > MANUAL_LOST_MS }) {
            manualPts.clear(); manualLost = IntArray(4); manualLostAt = LongArray(4); manualLockedAt = 0L
            manualPrev?.release(); manualPrev = null
            lastEmitted = null
            AppToast.post("Contour perdu — retour à la détection auto")
            post(null)
            return true
        }
        // Moins de 4 coins : on n'émet rien (le HUD affiche les pastilles), on coupe l'auto-détection.
        // Re-ancrage périodique : recale les coins sur une détection fraîche qui recouvre la cible
        // (empêche la dérive/vrillage du suivi LK ; sans candidat, on garde LK tel quel).
        manualReanchorTick++
        if (manualPts.size == 4 && manualReanchorTick % MANUAL_REANCHOR_EVERY == 0L) {
            try {
                val cands = fullSet()?.let { findQuadCandidates(src, it) } ?: emptyList()
                val diag = kotlin.math.hypot(src.cols().toDouble(), src.rows().toDouble()).toFloat()
                // Dé-rive seulement : si l'utilisateur a déplacé le cadre volontairement (au-delà de
                // 8 % de la diagonale du candidat le plus proche), on n'y touche PAS — sinon le cadre
                // « revient » vers le document détecté au lieu de rester là où on l'a posé.
                val best = cands.map { it.pts }
                    .filter { c -> meanVertexDist(manualPts, alignCyclic(manualPts, c)) < diag * 0.08f }
                    .maxByOrNull { DocGeometry.polygonArea(it) }
                if (best != null) {
                    for (i in 0 until 4) {
                        manualPts[i] = Pt(
                            manualPts[i].x + (best[i].x - manualPts[i].x) * MANUAL_REANCHOR_BLEND,
                            manualPts[i].y + (best[i].y - manualPts[i].y) * MANUAL_REANCHOR_BLEND
                        )
                    }
                    manualLost = IntArray(4); manualLostAt = LongArray(4)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Re-ancrage manuel : ${t.message}")
            }
        }
        if (manualPts.size < 4) {
            lastEmitted = null
            post(null)
            return true
        }
        // Suivi Lucas-Kanade sur la trame grise brute (repère constant quelle que soit l'orientation).
        val prev = manualPrev
        if (prev != null && prev.cols() == src.cols() && prev.rows() == src.rows()) {
            try {
                val from = org.opencv.core.MatOfPoint2f(
                    *manualPts.map { org.opencv.core.Point(it.x.toDouble(), it.y.toDouble()) }.toTypedArray()
                )
                val track = lkForwardBackward(prev, src, from)
                if (track != null) {
                    // P6 : un coin dont la reprojection échoue (> LK_FB_MAX_ERR_PX) est traité comme
                    // perdu — même voie que le statut LK (confiance par coin + cadre orange).
                    for (i in 0 until 4) {
                        if (track.ok.size > i && track.ok[i]) {
                            manualPts[i] = Pt(track.pts[i].x.toFloat(), track.pts[i].y.toFloat())
                            manualLost[i] = 0
                            manualLostAt[i] = 0L
                        } else {
                            if (manualLost[i] == 0) manualLostAt[i] = now
                            manualLost[i]++
                        }
                    }
                }
                from.release()
            } catch (t: Throwable) {
                Log.w(TAG, "LK coins manuels : ${t.message}")
            }
        }
        manualPrev = refreshSnapshot(manualPrev, src)
        if (manualLockedAt == 0L) manualLockedAt = now
        val anyLost = manualLost.any { it > 5 }
        val (upright, dims) = DocGeometry.rotateToUpright(ArrayList(manualPts), rot, srcW, srcH)
        val tilt = DocGeometry.quadTiltDeg(upright)
        val frame = DocFrame(
            upright, dims.first, dims.second, tilt,
            DocGeometry.isAligned(tilt),
            Float.NaN,               // netteté non mesurée (inutile : quad imposé par l'utilisateur)
            DocLockState.LOCKED, now - manualLockedAt,
            approx = anyLost,        // un coin perdu ⇒ quad orange (ni capture forcée aveugle)
            manual = true,
            // Confiance par coin : le suivi LK COMPTE déjà les pertes par coin — c'est la mesure
            // la plus directe d'un coin « décroché » (occulté, sorti du cadre, flou).
            conf = FloatArray(4) { i -> (1f / (1f + manualLost[i])).coerceIn(0f, 1f) }
        )
        lastValidAt = now
        lastEmitted = frame
        post(frame)
        return true
    }

    /** Clone la trame grise courante comme référence du suivi LK de la frame suivante. */
    private fun snapshotLk(src: Mat) {
        lkPrev = refreshSnapshot(lkPrev, src)
    }

    /**
     * Suit les 4 coins du quad verrouillé au flux optique pyramidal (Lucas-Kanade, même méthode que
     * l'ancrage manuel) sur la trame grise brute. Retourne les coins en repère CAPTEUR, ou null si
     * un coin est perdu / sort de la trame / saute anormalement (la détection complète reprend).
     */
    private fun trackLockedQuad(src: Mat): List<Pt>? {
        val prev = lkPrev ?: return null
        val ref = lastQuad ?: return null
        if (ref.size != 4 || prev.size() != src.size()) return null
        val from = org.opencv.core.MatOfPoint2f(
            *ref.map { org.opencv.core.Point(it.x.toDouble(), it.y.toDouble()) }.toTypedArray()
        )
        return try {
            // P6 : forward-backward — un coin dont l'erreur de reprojection dépasse
            // LK_FB_MAX_ERR_PX est rejeté (le verrou repasse par une détection complète).
            val track = lkForwardBackward(prev, src, from) ?: return null
            val pts = track.pts
            if (pts.size < 4) return null
            val w = src.cols()
            val h = src.rows()
            val out = ArrayList<Pt>(4)
            for (i in 0 until 4) {
                if (!track.ok[i]) return null
                val x = pts[i].x.toFloat()
                val y = pts[i].y.toFloat()
                if (x < -2f || y < -2f || x > w + 2f || y > h + 2f) return null
                out.add(Pt(x, y))
            }
            // Saut brutal = LK décroché : on préfère une re-détection complète à un cadre faux.
            val jump = meanVertexDist(ref, out)
            if (jump > LK_MAX_JUMP_RATIO * kotlin.math.hypot(w.toDouble(), h.toDouble()).toFloat()) null else out
        } catch (t: Throwable) {
            Log.w(TAG, "LK verrou : ${t.message}")
            null
        } finally {
            from.release()
        }
    }

    /**
     * Netteté (variance du Laplacien) — calculée 1 frame sur [SHARPNESS_EVERY] seulement : elle ne
     * sert qu'au log de calibration, jamais de gate (l'AF se déclenche sur l'état du verrou).
     */
    private fun measureSharpness(src: Mat): Float {
        sharpTick++
        if (sharpTick % SHARPNESS_EVERY != 0L && !lastSharpness.isNaN()) return lastSharpness
        val lapMat = lap ?: return Float.NaN
        Imgproc.Laplacian(src, lapMat, CvType.CV_64F)
        val m = MatOfDouble()
        val sd = MatOfDouble()
        Core.meanStdDev(lapMat, m, sd)
        val sdArr = sd.toArray()
        if (sdArr.isNotEmpty()) lastSharpness = (sdArr[0] * sdArr[0]).toFloat()
        m.release(); sd.release()
        return lastSharpness
    }

    /** Moyenne + p95 des durées de pipeline de la fenêtre glissante, pour les logs de perf. */
    private fun perfStats(): String {
        if (perfCount == 0) return "mean=- p95=- n=0"
        val a = perfRing.copyOf(perfCount)
        a.sort()
        val mean = a.sum() / a.size
        val p95 = a[(((a.size - 1) * 0.95f).toInt()).coerceIn(0, a.size - 1)]
        return String.format(Locale.US, "mean=%.1f p95=%.1f n=%d", mean, p95, a.size)
    }

    private fun ensureOpenCv(): Boolean {
        if (openCvState == 1) return true
        if (openCvState == -1) return false
        openCvState = try {
            if (OpenCVLoader.initLocal()) 1 else -1
        } catch (t: Throwable) {
            Log.e(TAG, "OpenCV indisponible : ${t.message}", t)
            -1
        }
        if (openCvState == 1) {
            hierarchy = Mat()
            kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
            adaptive = Mat()
            lap = Mat()
            clahe = Imgproc.createCLAHE(CLAHE_CLIP, Size(CLAHE_TILE, CLAHE_TILE))
        } else {
            Log.e(TAG, "détection document désactivée (OpenCV non chargé)")
            enabled = false
            post(null)
        }
        return openCvState == 1
    }

    private val pendingFrame = java.util.concurrent.atomic.AtomicReference<DocFrame?>(null)
    private val publishQueued = java.util.concurrent.atomic.AtomicBoolean(false)
    private val publishRunnable = Runnable {
        publishQueued.set(false)
        val f = pendingFrame.getAndSet(null)
        val at = SystemClock.elapsedRealtimeNanos()
        if (!closed) {
            if (f != null && f.postNs != 0L) DocLatency.add(DocLatency.K.MAIN, f.postNs, at)
            onFrame(f)
        }
    }

    /**
     * Publication coalescée : si le thread principal n'a pas encore drainé la frame précédente,
     * on remplace la valeur en attente au lieu d'empiler un Runnable (le dernier arrivé gagne,
     * aucune frame périmée n'est dessinée).
     */
    private fun post(frame: DocFrame?) {
        val at = SystemClock.elapsedRealtimeNanos()
        // imageNs : heure de PRISE DE VUE de l'image qui a produit cette mesure (base
        // elapsedRealtimeNanos). Transportée ici, au seul point de publication, pour que toutes
        // les voies (détection auto, LK verrouillé, coins manuels, trait) la reçoivent.
        pendingFrame.set(frame?.copy(postNs = at, imageNs = imageTsNs))
        if (publishQueued.compareAndSet(false, true)) main.post(publishRunnable)
    }

    override fun close() {
        closed = true
        enabled = false
        gray?.release(); blurred?.release(); edges?.release(); enhanced?.release(); hierarchy?.release(); kernel?.release(); adaptive?.release(); lap?.release()
        gray = null; blurred = null; edges = null; enhanced = null; hierarchy = null; kernel?.release(); kernel = null; adaptive = null; lap = null
        guideColMat?.release(); guideColMat = null
        guideRowMat?.release(); guideRowMat = null
        manualPrev?.release(); manualPrev = null
        tapScratch?.release(); tapScratch = null
        for (a in lineAnchors) a.prev?.release()
        lineAnchors.clear()
        lkPrev?.release(); lkPrev = null
        grayHalf?.release(); grayHalf = null
        halfSetCache?.let { it.enh.release(); it.blur.release(); it.canny.release(); it.bw.release() }
        halfSetCache = null
        fullSetCache = null
        rowBuf = null
        rowBufHalf = null
        clahe?.collectGarbage()
        clahe = null
    }

    companion object {
        private const val TAG = "ScantoutDoc"
        /**
         * Intervalle minimal entre deux analyses. 30 ms laisse passer ~30 fps (flux CameraX) tout
         * en gardant une marge si le thread d'analyse est occupé : le backpressure
         * STRATEGY_KEEP_ONLY_LATEST de l'ImageAnalysis jette les images en retard (jamais de file).
         * Historique : 50 ms sur un flux 30 fps = une image sur deux jetée = 15 fps mesurés.
         */
        private const val MIN_INTERVAL_MS = 0L
        /** Mémoire courte du dernier quad valide (anti-clignotement sur frame ratée). */
        private const val HOLD_MS = 800L
        private const val LOG_INTERVAL_MS = 1_000L
        /** Nombre de frames journalisées à chaque analyse au démarrage (médiane mesurable sur 20 frames). */
        private const val BURST_FRAMES = 20
        /**
         * Mode unique relâché (option B, déc. 2026) : plus de paliers « strict / tolérant » — une
         * seule politique, plus permissive. Aire minimale 0,8 % du frame (au lieu de 5 %) : un
         * ticket tenu à distance ou un demi-cadre reste un candidat ; le score de forme et la
         * cohérence inter-frames font le tri (faux quads écartés par les angles, la
         * rectangularité et le support de contour, pas par la taille).
         */
        private const val MIN_AREA_RATIO = 0.008
        // Accroche progressive (lot P0.1) : CADÉ après LOCK_FRAMES frames valides ET quad stable,
        // VERROUILLÉ après LOCK_MS de CADÉ tenu avec surface ≥ LOCK_MIN_AREA_RATIO. Un faux verrou
        // est rattrapé par LOCK_LOST_MS ; HOLD court en RECHERCHE.
        private const val LOCK_FRAMES = 6
        private const val LOCK_MS = 300L
        private const val LOCK_STABLE_PAIRS = 3
        private const val LOCK_STABLE_MAX_RATIO = 0.012f
        // Surface minimale pour VERROUILLER. 15 % de la trame exigeait un document cadré serré :
        // un objet courant visé de près (tabouret, carton) restait bloqué en CADRÉ, jamais verrouillé.
        private const val LOCK_MIN_AREA_RATIO = 0.06f
        // Sortie de verrou : il faut un trou franc et prolongé, pas une frame ratée. Un délai court
        // faisait clignoter le verrou (LOCKED → RECHERCHE → LOCKED) à chaque détection manquée.
        // Cible TENUE : on ne relâche pas sur un trou de détection, seulement si elle sort du champ
        // ou après un long silence. Un délai court cassait le verrou dès qu'une frame manquait.
        private const val LOCK_LOST_MS = 3_500L
        private const val LOCK_LOST_FRAMED_MS = 1_500L
        private const val MANUAL_LOST_MS = 3_000L
        private const val LOCK_HOLD_MS = 1500L
        // Petit mouvement toléré, gros déplacement non : 0,5 de diagonale acceptait un candidat
        // situé à l'autre bout du champ et le verrou changeait d'objet.
        private const val LOCK_RADIUS_RATIO = 0.20f
        private const val CANNY_LOW = 40.0
        private const val CANNY_HIGH = 130.0
        // Bas contraste : CLAHE (2.0, 8x8), bilateral 7/50/50 et seuillage adaptatif à grande fenêtre.
        private const val CLAHE_CLIP = 2.0
        private const val CLAHE_TILE = 8.0
        private const val BILATERAL_D = 7
        private const val BILATERAL_SIGMA = 50.0
        private const val ADAPTIVE_BLOCK = 51
        private const val ADAPTIVE_C = 9.0
        // Score de forme des quads candidats (angles droits + remplissage du minAreaRect).
        // 50° de tolérance angulaire (mode unique relâché) : photos prises de biais, perspective
        // forte et coins légèrement arrondis passent ; la rectangularité et le support de contour
        // restent les garde-fous anti faux positifs.
        private const val MAX_ANGLE_DEV_DEG = 50f
        private const val MIN_RECTANGULARITY = 0.62f
        // Quad approximé (contour ouvert) : tolérance angulaire et remplissage minimal du triangle.
        private const val SUPPORT_MIN_RATIO = 0.75f
        private const val SUPPORT_DIST_RATIO = 0.015f
        /**
         * Confiance par coin d'un quad APPROXIMÉ (contour ouvert) : une partie des arêtes est
         * inventée par la fermeture du contour. Assez basse pour qu'un cadre approximé ne dicte
         * pas la forme apprise par le prior rigide, non nulle pour rester une mesure (zéro =
         * « confiance inconnue », sémantique de [DocFrame.conf]).
         */
        private val APPROX_CONF = FloatArray(4) { 0.2f }
        private const val APPROX_EPS = 0.03
        private const val APPROX_MAX_ANGLE_DEV = 42f
        private const val APPROX_TRI_FILL = 0.45f
        /**
         * Cohérence inter-frames exigée d'un quad approximé pour qu'il compte comme cible valable
         * (voir [isApproxStable]) : 3 % de la diagonale entre deux frames consécutives.
         */
        private const val APPROX_STABLE_RATIO = 0.03f
        /** Ré-armement du tick d'entrée en zone magnétique : ≥ 1 s hors zone (ms). */
        private const val MAGNET_REARM_MS = 1_000L
        // Re-détection ciblée du double tap : crop carré 60 % du petit côté de la trame, seuils
        // abaissés (piste du doigt, document que la détection plein cadre rate).
        private const val ROI_SIDE_RATIO = 0.6f
        private const val ROI_CENTROID_RADIUS_RATIO = 0.6f
        private const val ROI_MIN_SIDE_PX = 64
        private const val CANNY_LOW_ROI = 25.0
        private const val CANNY_HIGH_ROI = 85.0
        private const val ROI_MIN_AREA_RATIO = 0.03f
        private const val ROI_MAX_ANGLE_DEV_DEG = 45f
        private const val ROI_MIN_RECTANGULARITY = 0.5f
        private const val ROI_ADAPTIVE_BLOCK = 31
        // Tolérance large (écrans/tableaux/objets) : quads issus de contours 4-6 sommets.
        // Garde-fous stricts (convexité, angles, rectangularité, rapport de côtés) — Ric a demandé
        // la tolérance large partout (recherche ET verrouillé) mais jamais au prix d'un faux positif.
        private const val TOLERANT_ANGLE_DEV_DEG = 45f
        private const val TOLERANT_MIN_RECTANGULARITY = 0.55f
        private const val TOLERANT_MAX_SIDE_RATIO = 10f
        private const val TOLERANT_SCORE_PENALTY = 0.92
        // Suivi LK en VERROUILLÉ : détection complète 1 frame sur 3, LK les autres.
        private const val LK_REDETECT_EVERY = 3L
        /**
         * Fenêtre LK (px) : 21 → **31**. Le cadre suit des documents/tickets aux bords fins et peu
         * texturés ; une fenêtre plus large garde l'appariement accroché quand le cadrage bouge vite
         * (l'erreur de flux est moyennée sur une zone plus grande, moins sensible au flou de
         * mouvement). Coût mesuré à surveiller : log `lk fb … cost=` (contrainte 30 fps).
         */
        private const val LK_WIN = 31
        /** Niveaux de pyramide LK : 3 conservé (le forward-backward a déjà doublé le coût). */
        private const val LK_MAX_LEVEL = 3
        /** Erreur de reprojection forward-backward tolérée (px) : au-delà, le coin est rejeté. */
        private const val LK_FB_MAX_ERR_PX = 1.0
        /** Période de journalisation du coût LK (appels de suivi, pas frames). */
        private const val LK_LOG_EVERY = 30
        /** Saut LK max toléré entre deux frames, en fraction de la diagonale. */
        private const val LK_MAX_JUMP_RATIO = 0.12f
        /** Netteté recalculée 1 frame sur N (log de calibration uniquement, jamais en gate). */
        private const val SHARPNESS_EVERY = 5L
        /** Fenêtre glissante des stats de perf (moyenne + p95). */
        private const val PERF_WINDOW = 240
        // Trait ancré : HoughLinesP sur la trame Canny, longueur min 22 % de la diagonale (un long
        // bord, pas un détail), hit-test du double tap à 10 % de la diagonale du trait.
        private const val MIN_LINE_LEN_RATIO = 0.22f
        private const val MAX_LINE_GAP_RATIO = 0.03f
        private const val HOUGH_THRESHOLD = 50
        private const val LINE_HIT_RADIUS_RATIO = 0.10f
        /** ~2,25 s à 20 fps sans suivi avant d'abandonner le trait. */
        private const val LINE_LOST_FRAMES = 45
        private const val LINE_REANCHOR_EVERY = 12L
        private const val LINE_REANCHOR_MAX_ANGLE_DEG = 12f
        /** Déviation angulaire (degrés) au-delà de laquelle un trait ancré est considéré perdu et retiré (si option Niveau). */
        private const val LINE_ANGLE_KILL_DEG = 15f
        private const val LINE_REANCHOR_MAX_DIST_RATIO = 0.35f
        /** Redressement : écart d'angle max arête/trait, décalage max de l'arête (fraction diagonale). */
        private const val LINE_SNAP_MAX_ANGLE_DEG = 12f
        private const val LINE_SNAP_MAX_SHIFT_RATIO = 0.25f
        /** Bande de recherche autour du trait (fraction de la diagonale), paliers d'élargissement. */
        private val BAND_RATIOS = floatArrayOf(0.05f, 0.10f, 0.20f, 0.40f)
        /** Rayons de la recherche centrée initiale (fraction de la diagonale), paliers successifs. */
        // Paliers de balayage autour du centre. Le dernier reste DANS le cadre utile (0,45 diag) :
        // à 0,60 on atteignait les bords de l'écran et le cadre partait chercher en bas.
        private val CENTER_RATIOS = floatArrayOf(0.18f, 0.30f, 0.45f)
    }
}

/**
 * Politique de balayage, **pure** (aucune dépendance OpenCV/Android) pour rester testable en JVM :
 * cadence des passes Canny et suspension du balayage sur rotation rapide.
 *
 * Le balayage coûtait plein tarif à chaque frame : 3 passes Canny + 1 à 2 seuillages adaptatifs
 * ≈ 45 ms mesurés sur S25 (1280×720). Or 1) la passe 1 (40/120) est la seule à couvrir le cas
 * « document bien contrasté », 2) sur une scène à faible contraste c'est la voie « adaptive » qui
 * gagne, après que les 3 passes aient été payées puis jetées, 3) en rotation rapide l'image est
 * floue : aucun palier ne rend de quad crédible. D'où la cadence 1/1, 1/2, 1/4 et la suspension.
 */
internal object SweepPolicy {

    /** Intervalle de frames par passe Canny (index 0..2) : passe 1 chaque frame. */
    private val PASS_EVERY = longArrayOf(1L, 2L, 4L)

    /** |ω| au-delà duquel la rotation est jugée rapide (rad/s) — 1,5 rad/s ≈ 86 °/s. */
    const val FAST_RAD_S = 1.5f

    /** Durée minimale de rotation rapide continue avant suspension du balayage (ms). */
    const val HOLD_MS = 300L

    /** Cette passe doit-elle tourner à la frame [frame] ? */
    fun passEnabled(pass: Int, frame: Long): Boolean {
        val every = if (pass in PASS_EVERY.indices) PASS_EVERY[pass] else 1L
        return every <= 1L || frame % every == 0L
    }

    /** Balayage suspendu : rotation rapide ininterrompue depuis au moins [holdNs] nanosecondes. */
    fun suspended(fastSinceNs: Long, nowNs: Long, holdNs: Long = HOLD_MS * 1_000_000L): Boolean =
        fastSinceNs > 0L && nowNs - fastSinceNs >= holdNs

    /**
     * Nouvel état « début de rotation rapide » : posé au 1er échantillon au-dessus de [FAST_RAD_S],
     * remis à zéro dès qu'un échantillon repasse en dessous (reprise immédiate au calme).
     */
    fun trackFast(fastSinceNs: Long, mag: Float, nowNs: Long): Long = when {
        mag > FAST_RAD_S && fastSinceNs <= 0L -> nowNs
        mag <= FAST_RAD_S -> 0L
        else -> fastSinceNs
    }
}

/**
 * Détection du filet magnétique sur un profil d'énergie d'arêtes, **pure** (aucune dépendance
 * OpenCV/Android) pour rester testable en JVM.
 *
 * Le profil est la moyenne des contours par colonne (ou par ligne) sur la trame Canny du balayage,
 * en unités 0..255. On ne regarde qu'une fenêtre autour du centre de l'écran : l'utilisateur vise
 * le centre, un pic lointain n'aide pas à cadrer. Un pic n'est retenu que s'il dépasse à la fois un
 * seuil absolu et un multiple de la moyenne de la fenêtre (une zone de texte dense relève la
 * moyenne et donc le seuil : elle ne snappe pas toute seule). Parmi des colonnes à égalité
 * (plateau d'un bord épaissi par la dilatation du balayage), la plus proche du centre gagne, puis
 * le centroïde du plateau donne la position sous-pixel.
 */
internal object GuideFinder {

    /** Demi-fenêtre de recherche autour du centre, en fraction de la longueur du profil (≈ ±12 %). */
    const val WINDOW_FRAC = 0.12f

    /**
     * Seuil relatif : le pic doit valoir k × la moyenne de la fenêtre. Calé à 2,2 sur banc hôte :
     * un bord franc (3-6 % de la fenêtre) passe largement, alors qu'un plateau large — intérieur
     * d'un bloc de texte, où toutes les colonnes se valent — ne peut plus passer (un plateau qui
     * couvre plus de ~45 % de la fenêtre plafonne à 2,2 × la moyenne).
     */
    const val K_LOCAL = 2.2f

    /** Seuil absolu (unités 0..255) : ≈ 8 % de l'axe couvert par des arêtes. */
    const val ABS_MIN = 20f

    /** Colonnes à ≥ ce facteur du maximum : départagées par la proximité du centre. */
    private const val TIE_FRAC = 0.9f

    /**
     * Seuil GLOBAL du repli [pickAny] : pic ≥ k × moyenne de tout le profil. 3,0 = une arête qui
     * couvre ≥ ~33 % de l'axe ; un fond de texte dense reste en dessous.
     */
    const val K_GLOBAL = 3.0f

    /** Bande morte (px) aux extrémités du profil dans [pickAny] : les bords de l'image. */
    private const val EDGE_SKIP = 3

    /** Demi-largeur (px) du plateau dont on prend le centroïde pour affiner la position. */
    private const val RUN_MAX = 4

    /**
     * Meilleur pic de [profile] (les [n] premières valeurs) dans `[center ± halfWindow]`.
     * @return position en pixels (sous-pixel) ou null si aucun pic crédible.
     */
    fun pick(profile: FloatArray, n: Int, center: Float, halfWindow: Float): Float? {
        if (n < 8 || profile.size < n) return null
        val hw = halfWindow.coerceAtLeast(2f)
        val lo = (center - hw).toInt().coerceIn(0, n - 1)
        val hi = (center + hw).toInt().coerceIn(0, n - 1)
        if (hi - lo < 4) return null
        var sum = 0.0
        var maxV = 0f
        for (i in lo..hi) {
            val v = profile[i]
            sum += v
            if (v > maxV) maxV = v
        }
        val mean = (sum / (hi - lo + 1)).toFloat()
        val thr = maxOf(ABS_MIN, K_LOCAL * mean)
        if (maxV < thr) return null
        val tie = maxV * TIE_FRAC
        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in lo..hi) {
            if (profile[i] < tie) continue
            val d = kotlin.math.abs(i - center)
            if (d < bestD) { bestD = d; best = i }
        }
        if (best < 0) return null
        var acc = 0f
        var wsum = 0f
        val r0 = (best - RUN_MAX).coerceAtLeast(lo)
        val r1 = (best + RUN_MAX).coerceAtMost(hi)
        for (i in r0..r1) {
            val v = profile[i]
            if (v < tie) continue
            acc += i * v
            wsum += v
        }
        return if (wsum > 0f) acc / wsum else best.toFloat()
    }

    /**
     * Repli « filet hors fenêtre » : meilleur pic sur TOUT le profil, pour les arêtes franches qui
     * ne passent pas près du centre — typiquement les BORDS de la feuille, qui sont à ~0 % et
     * ~100 % de l'axe quand le document remplit le cadre (cas portrait : le filet vertical est aux
     * extrémités de l'axe, donc invisible pour [pick] dont la fenêtre fait ±12 %).
     *
     * Garde-fous volontairement plus stricts que [pick] :
     *  - seuil GLOBAL (k × moyenne du profil entier) : un plateau large — intérieur d'un bloc de
     *    texte où toutes les colonnes se valent — ne peut pas passer ;
     *  - bande morte de [EDGE_SKIP] px aux deux bouts : l'image elle-même a ses propres bords.
     *
     * @return position en pixels (sous-pixel) ou null si aucun pic crédible.
     */
    fun pickAny(profile: FloatArray, n: Int): Float? {
        if (n < 8 || profile.size < n) return null
        val lo = EDGE_SKIP.coerceAtMost(n / 4)
        val hi = (n - 1 - EDGE_SKIP).coerceAtLeast(n / 2)
        if (hi - lo < 4) return null
        var sum = 0.0
        for (i in lo..hi) sum += profile[i]
        val mean = (sum / (hi - lo + 1)).toFloat()
        val thr = maxOf(ABS_MIN, K_GLOBAL * mean)
        var best = -1
        var maxV = 0f
        for (i in lo..hi) if (profile[i] > maxV) { maxV = profile[i]; best = i }
        if (best < 0 || maxV < thr) return null
        // Centroïde du plateau (même logique que [pick]) autour du pic.
        val tie = maxV * TIE_FRAC
        var acc = 0f
        var wsum = 0f
        val r0 = (best - RUN_MAX).coerceAtLeast(lo)
        val r1 = (best + RUN_MAX).coerceAtMost(hi)
        for (i in r0..r1) {
            val v = profile[i]
            if (v < tie) continue
            acc += i * v
            wsum += v
        }
        return if (wsum > 0f) acc / wsum else best.toFloat()
    }
}

/**
 * Budget du calcul des guides, **pur** et testable en JVM : si le coût mesuré dépasse [budgetMs],
 * le profil n'est recalculé qu'une frame sur deux (les positions précédentes restent affichées, un
 * filet d'alignement peut vieillir de 50 ms sans gêner) ; retour au plein régime sous [resumeMs],
 * l'écart entre les deux seuils évitant l'oscillation.
 */
internal class GuideBudget(
    private val budgetMs: Float = 2.5f,
    private val resumeMs: Float = 1.2f
) {
    /** Vrai quand le calcul est passé à une frame sur deux. */
    var everyOther = false
        private set

    /** Frames où le calcul a été sauté par le budget (diagnostic). */
    var skipped = 0L
        private set

    /** Le calcul doit-il tourner à la frame [frame] ? */
    fun due(frame: Long): Boolean {
        if (!everyOther) return true
        if (frame % 2L == 0L) return true
        skipped++
        return false
    }

    /** Intègre le coût mesuré de la dernière frame calculée. */
    fun observe(costMs: Float) {
        if (!everyOther && costMs > budgetMs) everyOther = true
        else if (everyOther && costMs < resumeMs) everyOther = false
    }
}
