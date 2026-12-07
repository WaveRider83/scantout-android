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
import org.opencv.core.MatOfPoint2f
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
    /** Quad APPROXIMÉ (contour ouvert) : affichage seul, jamais de verrou, d'haptique ni de capture. */
    val approx: Boolean = false,
    /** true si ce quad est issu d'un ancrage manuel (double tap), pas de la détection auto. */
    val manual: Boolean = false
)

/** Machine d'état du verrou de cible : recherche libre, puis cadre, puis cible tenue. */
enum class DocLockState { SEARCH, FRAMED, LOCKED }

/**
 * Analyseur CameraX OpenCV : Canny + contours → plus grand quad convexe ≥ 4 coins.
 *
 * Chemin OFF : [enabled] = false ⇒ la frame est fermée immédiatement, aucun Mat alloué, aucun
 * appel OpenCV (coût = un booléen par frame). Les Mats sont réutilisés d'une frame à l'autre.
 * Le résultat est publié sur le thread principal (5 fps max).
 */
class DocAnalyzer(private val onFrame: (DocFrame?) -> Unit) : ImageAnalysis.Analyzer, AutoCloseable {

    @Volatile
    var enabled: Boolean = false

    private val main = Handler(Looper.getMainLooper())
    private var lastAttemptAt = 0L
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
    private var lockFailures = 0
    /** Candidats de la dernière frame, en repère capteur ET en repère écran (hit-test du tap). */
    private var lastCands: List<Pair<List<Pt>, List<Pt>>> = emptyList()
    /** Quad approximé de la dernière frame (contour ouvert), null quand un quad fermé est trouvé. */
    private var approxQuad: List<Pt>? = null
    /** Tap en attente (repère image redressée), consommé par [analyze]. */
    @Volatile
    private var pendingLockAt: Pt? = null
    @Volatile
    private var pendingUnlock = false

    // --- Coins manuels (double tap) : l'utilisateur pose 4 coins, suivi Lucas-Kanade ---
    @Volatile private var pendingAutoSelect: FloatArray? = null  // viewX, viewY, viewW, viewH
    @Volatile private var pendingManualClear = false
    private val manualPts = ArrayList<Pt>(4)                     // repère capteur (brut)
    private var manualPrev: Mat? = null
    private var manualLost = IntArray(4)
    private var manualLockedAt = 0L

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

    override fun analyze(image: ImageProxy) {
        try {
            if (!enabled || closed) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastAttemptAt < MIN_INTERVAL_MS) return
            lastAttemptAt = now
            if (!ensureOpenCv()) return

            val t0 = SystemClock.elapsedRealtimeNanos()
            val src = toGray(image) ?: return
            val rotationDeg = image.imageInfo.rotationDegrees
            val srcW = src.cols()
            val srcH = src.rows()
            // Mode coins manuels prioritaire : suivi LK, court-circuite la détection auto.
            if (handleManual(now, rotationDeg, srcW, srcH, src)) return
            val candidates = findQuadCandidates(src)
            // Mêmes candidats dans le repère écran, pour le hit-test du tap.
            lastCands = candidates.map { it.first to DocGeometry.rotateToUpright(it.first, rotationDeg, srcW, srcH).first }

            // Sélection auto d'objet (double tap) : ancre le plus GRAND candidat sous le doigt (la
            // page) ; à défaut, re-détection ciblée autour du doigt (ROI, seuils abaissés) — sinon toast.
            pendingAutoSelect?.let { req ->
                pendingAutoSelect = null
                val uprightW = if (rotationDeg == 90 || rotationDeg == 270) srcH else srcW
                val uprightH = if (rotationDeg == 90 || rotationDeg == 270) srcW else srcH
                val p = DocGeometry.unmapFromView(Pt(req[0], req[1]), uprightW, uprightH, req[2], req[3])
                var hit: List<Pt>? = null          // repère CAPTEUR (celui de manualPts)
                var source = "none"
                if (p != null) {
                    // a) parmi les quads DÉJÀ détectés : le plus GRAND qui contient le doigt (la
                    // page) — le plus petit accrochait un rectangle interne (étiquette, texte).
                    hit = DocGeometry.pickBestAt(p, lastCands) { it.second }?.first
                    if (hit != null) source = "cands" else {
                        // b) sinon re-détection locale autour du doigt, sur la trame brute.
                        val pRaw = DocGeometry.unrotateToRaw(p, rotationDeg, srcW, srcH)
                        hit = detectQuadNear(src, pRaw)
                        if (hit != null) source = "roi"
                    }
                }
                // Couverture = part de la trame couverte par le quad ancré (diagnostic terrain :
                // 100 % ≈ page entière, quelques % ≈ rectangle interne), et couvertures de TOUS les
                // candidats contenant le doigt (le plus grand est retenu).
                val frameArea = srcW.toFloat() * srcH
                val cover = if (hit != null) DocGeometry.polygonArea(hit) / frameArea * 100f else 0f
                val containing = if (p != null) {
                    lastCands.filter { DocGeometry.pointInPolygon(p, it.second) }
                        .map { DocGeometry.polygonArea(it.first) / frameArea * 100f }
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
                    manualPts.clear()
                    for (q in hit) manualPts.add(Pt(q.x, q.y))
                    manualLost = IntArray(4); manualLockedAt = 0L
                    manualPrev?.release(); manualPrev = null
                    AppToast.post("Contour ancré automatiquement — double tap pour effacer")
                } else {
                    AppToast.post("Aucun contour trouvé ici")
                }
            }

            // Requêtes du tap (thread principal) consommées ici : ce thread est le seul à écrire
            // l'état de suivi.
            val tapAt = pendingLockAt.also { if (it != null) pendingLockAt = null }
            val unlock = pendingUnlock.also { if (it) pendingUnlock = false }
            when {
                tapAt != null -> lockOrReleaseAt(tapAt, rotationDeg, now)
                unlock -> resetLock()
            }

            val diag = kotlin.math.hypot(srcW.toDouble(), srcH.toDouble()).toFloat()
            val ref = lastQuad
            // VERROUILLÉ : un candidat n'est accepté que s'il reste près du quad suivi (< 0.35 diag) ;
            // les autres sont ignorés (la cible ne saute plus sur un autre document).
            val pool = if (lockState == DocLockState.LOCKED && ref != null) {
                candidates.filter { meanVertexDist(ref, alignCyclic(ref, it.first)) < diag * LOCK_RADIUS_RATIO }
            } else candidates
            val closedQuad = stabilize(pool, rotationDeg, now, srcW, srcH)
            // Quad approximé : uniquement quand aucun quad fermé n'est trouvé ET qu'aucune cible
            // n'est suivie. Affichage seul (heuristique de visée) : ni verrou, ni haptique, ni capture.
            val approx = approxQuad
            // Verroué : si aucun quad fermé n'est trouvé (flou de mouvement…), on suit le quad
            // approximé comme « prothèse » d'affichage — ni capture ni haptique (useApprox), mais le verrou ne décroche pas.
            val trackApprox = closedQuad == null && lockState == DocLockState.LOCKED && approx != null
            val useApprox = (closedQuad == null && lockState == DocLockState.SEARCH && approx != null) || trackApprox
            val quad = closedQuad ?: if (useApprox) approx else null
            stepLock(closedQuad != null || trackApprox, now)
            frameCount++

            val frame: DocFrame?
            if (quad != null) {
                val rotation = rotationDeg
                val (upright, dims) = DocGeometry.rotateToUpright(quad, rotation, srcW, srcH)
                val tilt = DocGeometry.quadTiltDeg(upright)
                var sharp = Float.NaN
                val lapMat = lap
                // Netteté : inutile sur un quad approximé (pas d'haptique ni d'AF associés).
                if (lapMat != null && !useApprox) {
                    Imgproc.Laplacian(src, lapMat, CvType.CV_64F)
                    val m = MatOfDouble(); val sd = MatOfDouble()
                    Core.meanStdDev(lapMat, m, sd)
                    val sdArr = sd.toArray()
                    if (sdArr.isNotEmpty()) sharp = (sdArr[0] * sdArr[0]).toFloat()
                    m.release(); sd.release()
                }
                val lockAge = if (lockState == DocLockState.LOCKED) now - lockedAt else 0L
                frame = DocFrame(
                    upright, dims.first, dims.second, tilt, DocGeometry.isAligned(tilt), sharp,
                    lockState, lockAge, useApprox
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

            if (logBurst > 0 || now - lastLogAt >= LOG_INTERVAL_MS) {
                if (logBurst > 0) logBurst--
                lastLogAt = now
                val f = lastEmitted
                // Temps plein pipeline (copie du plan Y, CLAHE, détection, netteté, projection).
                val elapsedMs = (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000.0
                Log.d(
                    TAG,
                    String.format(
                        Locale.US,
                        "detect[%d] %.1f ms (%dx%d rot=%d) path=%s quad=%s tilt=%s lock=%s",
                        frameCount, elapsedMs, srcW, srcH, rotationDeg, lastPath,
                        if (f == null) "non" else "oui",
                        if (f == null) "-" else String.format(Locale.US, "%.1f°", f.tiltDeg),
                        lockState.name
                    )
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "analyse document interrompue : ${t.message}", t)
        } finally {
            image.close()
        }
    }

    /** Copie le plan Y (luminance) dans un Mat gris réutilisé — pas de conversion couleur. */
    private fun toGray(image: ImageProxy): Mat? {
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
        }
        val plane = image.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (rowStride < w * pixelStride) return null
        val rowBytes = ByteArray(rowStride)
        for (y in 0 until h) {
            buffer.position(y * rowStride)
            val available = minOf(rowStride, buffer.remaining())
            if (available < w * pixelStride) return null
            buffer.get(rowBytes, 0, available)
            if (pixelStride != 1) {
                for (x in 0 until w) rowBytes[x] = rowBytes[x * pixelStride]
            }
            dst.put(y, 0, rowBytes, 0, w)
        }
        return dst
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
    ): List<Pair<List<Pt>, Double>> {
        val out = ArrayList<Pair<List<Pt>, Double>>()
        val contours = ArrayList<MatOfPoint>()
        Imgproc.findContours(bin, contours, hier, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        val minArea = src.cols().toDouble() * src.rows() * minAreaRatio
        for (contour in contours) {
            try {
                val area = Imgproc.contourArea(contour)
                if (area < minArea) continue
                val curve = MatOfPoint2f(*contour.toArray())
                try {
                    val rotRect = Imgproc.minAreaRect(curve)
                    val rectArea = rotRect.size.width * rotRect.size.height
                    if (rectArea <= 0.0) continue
                    val perimeter = Imgproc.arcLength(curve, true)
                    var kept: Pair<List<Pt>, Double>? = null
                    for (eps in doubleArrayOf(0.02, 0.035, 0.05)) {
                        val approx = MatOfPoint2f()
                        try {
                            Imgproc.approxPolyDP(curve, approx, eps * perimeter, true)
                            if (approx.total() != 4L) continue
                            val pts = approx.toArray().map { Pt(it.x.toFloat(), it.y.toFloat()) }
                            if (!DocGeometry.isConvexQuad(pts)) continue
                            if (!DocGeometry.isRectangleLike(pts, angleDevDeg)) continue
                            val rectangularity = (DocGeometry.polygonArea(pts) / rectArea.toFloat()).coerceIn(0f, 1f)
                            if (rectangularity < minRect) continue
                            kept = pts to (area * rectangularity)
                            break
                        } finally {
                            approx.release()
                        }
                    }
                    if (kept != null) out.add(kept)
                } finally {
                    curve.release()
                }
            } finally {
                contour.release()
            }
        }
        return out
    }

    /** Sélectionne le quad le plus proche du précédent (anti-saut de cible), puis lissage temporel. */
    private fun stabilize(cands: List<Pair<List<Pt>, Double>>, rot: Int, now: Long, w: Int, h: Int): List<Pt>? {
        if (cands.isEmpty()) return null
        val diag = kotlin.math.hypot(w.toDouble(), h.toDouble()).toFloat()
        val prev = lastQuad
        if (prev == null || lastQuadRot != rot || now - lastQuadAt > 1500L) {
            val pick = cands.maxByOrNull { it.second }!!.first
            lastQuad = pick; lastQuadRot = rot; lastQuadAt = now
            return pick
        }
        var best: List<Pt>? = null
        var bestDist = Float.MAX_VALUE
        for ((pts, _) in cands) {
            val aligned = alignCyclic(prev, pts)
            val d = meanVertexDist(prev, aligned)
            if (d < bestDist) { bestDist = d; best = aligned }
        }
        if (best == null || bestDist > diag * 0.35f) {
            // plus rien de proche de l'ancienne cible : on accepte le meilleur score de forme, sans lissage
            val pick = cands.maxByOrNull { it.second }!!.first
            lastQuad = pick; lastQuadAt = now
            return pick
        }
        // Zone morte : le quad détecté doit bouger franchement pour être suivi —
        // absorbe le bruit de contour (±4 px image) → l'overlay ne saute plus.
        if (bestDist < 4f) {
            lastQuadAt = now
            return prev
        }
        val smoothed = prev.zip(best) { a, b ->
            Pt(a.x * 0.5f + b.x * 0.5f, a.y * 0.5f + b.y * 0.5f)
        }
        lastQuad = smoothed; lastQuadAt = now
        return smoothed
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

    /** HOLD effectif : court en recherche, long quand la cible est verrouillée. */
    private fun holdMs(): Long = if (lockState == DocLockState.LOCKED) LOCK_HOLD_MS else HOLD_MS

    /**
     * Machine d'état du verrou, avancée d'un cran par frame :
     * RECHERCHE → CADÉ (quad vu ≥ [LOCK_FRAMES] frames consécutives) → VERROUILLÉ (CADÉ tenu
     * ≥ [LOCK_MS]) ; [LOCK_LOST_FRAMES] frames sans cible font repasser en RECHERCHE.
     */
    private fun stepLock(valid: Boolean, now: Long) {
        if (valid) {
            seenStreak++
            lockFailures = 0
            when (lockState) {
                DocLockState.SEARCH -> if (seenStreak >= LOCK_FRAMES) {
                    lockState = DocLockState.FRAMED
                    framedAt = now
                }
                DocLockState.FRAMED -> if (now - framedAt >= LOCK_MS) {
                    lockState = DocLockState.LOCKED
                    lockedAt = now
                }
                DocLockState.LOCKED -> Unit
            }
        } else {
            seenStreak = 0
            if (lockState != DocLockState.SEARCH) {
                lockFailures++
                if (lockFailures >= LOCK_LOST_FRAMES) resetLock()
            }
        }
    }

    /** Retour en RECHERCHE : la cible suivie est abandonnée. */
    private fun resetLock() {
        lockState = DocLockState.SEARCH
        seenStreak = 0
        lockFailures = 0
        framedAt = 0L
        lockedAt = 0L
        lastQuad = null
        lastQuadAt = 0L
    }

    /** Tap : verrouille le candidat sous le doigt, ou libère la cible si le tap tombe à côté. */
    private fun lockOrReleaseAt(p: Pt, rot: Int, now: Long) {
        val hit = lastCands.firstOrNull { DocGeometry.pointInPolygon(p, it.second) }
        if (hit == null) {
            resetLock()
            return
        }
        lastQuad = hit.first
        lastQuadRot = rot
        lastQuadAt = now
        lastValidAt = now
        lockState = DocLockState.LOCKED
        seenStreak = LOCK_FRAMES
        lockFailures = 0
        lockedAt = now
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
    private fun detectQuadNear(src: Mat, p: Pt): List<Pt>? {
        if (src.empty()) return null
        val w = src.cols()
        val h = src.rows()
        val side = (ROI_SIDE_RATIO * minOf(w, h)).toInt()
        if (side < ROI_MIN_SIDE_PX || side > minOf(w, h)) return null
        val x0 = (p.x - side / 2f).toInt().coerceIn(0, w - side)
        val y0 = (p.y - side / 2f).toInt().coerceIn(0, h - side)
        val roi = Mat(src, Rect(x0, y0, side, side))
        val enhR = Mat()
        val blurR = Mat()
        val binR = Mat()
        val hierR = Mat()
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
                val bwR = Mat()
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
                    bwR.release()
                }
            }
            if (local.isEmpty()) return null
            val here = Pt(p.x - x0, p.y - y0)   // repère du crop
            // Le plus GRAND quad du crop qui contient le doigt (la page), jamais le plus petit :
            // ce dernier ancrait une étiquette / un bloc de texte au lieu du document.
            val chosen = DocGeometry.pickBestAt(
                here, local, ROI_CENTROID_RADIUS_RATIO * side
            ) { it.first } ?: return null
            return chosen.first.map { Pt(it.x + x0, it.y + y0) }
        } finally {
            roi.release(); enhR.release(); blurR.release(); binR.release(); hierR.release()
        }
    }

    /**
     * Canny sur gris rehaussé (CLAHE + bilateral) puis repli sur seuillage adaptatif à grande
     * fenêtre (fond clair ou foncé) : indispensable sur papier sombre / sous ombre, où Canny 40/130
     * ne rend aucun contour.
     */
    private fun findQuadCandidates(src: Mat): List<Pair<List<Pt>, Double>> {
        approxQuad = null
        lastPath = "none"
        val enh = enhanced ?: return emptyList()
        val blur = blurred ?: return emptyList()
        val canny = edges ?: return emptyList()
        val hier = hierarchy ?: return emptyList()
        val core = kernel ?: return emptyList()
        // Égalisation de contraste locale AVANT tout : les bords du papier ressortent même en faible
        // lumière. Même image rehaussée pour les deux voies (Canny et seuillage adaptatif).
        val c = clahe
        if (c != null) c.apply(src, enh) else src.copyTo(enh)
        // Bilateral : lisse le bruit en préservant les bords (le flou gaussien effaçait les bords fins).
        Imgproc.bilateralFilter(enh, blur, BILATERAL_D, BILATERAL_SIGMA, BILATERAL_SIGMA)
        Imgproc.Canny(blur, canny, CANNY_LOW, CANNY_HIGH)
        Imgproc.morphologyEx(canny, canny, Imgproc.MORPH_CLOSE, core)
        quadCandidatesIn(canny, src, hier).let { if (it.isNotEmpty()) { lastPath = "canny"; return it } }
        val bw = adaptive ?: return emptyList()
        for (type in intArrayOf(Imgproc.THRESH_BINARY, Imgproc.THRESH_BINARY_INV)) {
            Imgproc.adaptiveThreshold(blur, bw, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, type, ADAPTIVE_BLOCK, ADAPTIVE_C)
            Imgproc.morphologyEx(bw, bw, Imgproc.MORPH_CLOSE, core)
            quadCandidatesIn(bw, src, hier).let {
                if (it.isNotEmpty()) {
                    lastPath = if (type == Imgproc.THRESH_BINARY) "adaptive" else "adaptive-inv"
                    return it
                }
            }
        }
        // Aucun quad fermé : repli « contour ouvert » (page partiellement visible / bord coupé).
        approxQuad = approxQuadIn(canny, src, hier) ?: approxQuadIn(bw, src, hier)
        if (approxQuad != null) lastPath = "approx"
        return emptyList()
    }

    /**
     * Repli « contour ouvert » : plus grand contour externe ≥ [MIN_AREA_RATIO] de l'image dont la
     * forme approxime un rectangle (voir [approximatesRectangle]). Les sommets manquants viennent du
     * [Imgproc.minAreaRect] du contour — d'où un quad APPROXIMÉ, heuristique de visée uniquement.
     */
    private fun approxQuadIn(bin: Mat, src: Mat, hier: Mat): List<Pt>? {
        val contours = ArrayList<MatOfPoint>()
        Imgproc.findContours(bin, contours, hier, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        val minArea = src.cols().toDouble() * src.rows() * MIN_AREA_RATIO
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
            manualPts.clear(); manualLost = IntArray(4); manualLockedAt = 0L
            manualPrev?.release(); manualPrev = null
            lastEmitted = null
            post(null)
        }
        if (manualPts.isEmpty()) return false

        // Abandon automatique : un coin perdu trop longtemps → on lâche tout et on repasse en auto.
        if (manualPts.size == 4 && manualLost.max() > 45) {
            manualPts.clear(); manualLost = IntArray(4); manualLockedAt = 0L
            manualPrev?.release(); manualPrev = null
            lastEmitted = null
            AppToast.post("Contour perdu — retour à la détection auto")
            post(null)
            return true
        }
        // Moins de 4 coins : on n'émet rien (le HUD affiche les pastilles), on coupe l'auto-détection.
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
                val to = org.opencv.core.MatOfPoint2f()
                val status = org.opencv.core.MatOfByte()
                val err = org.opencv.core.MatOfFloat()
                Video.calcOpticalFlowPyrLK(prev, src, from, to, status, err, Size(21.0, 21.0), 3)
                val toArr = to.toArray(); val st = status.toArray()
                for (i in 0 until 4) {
                    if (i < st.size && st[i].toInt() == 1 && i < toArr.size) {
                        manualPts[i] = Pt(toArr[i].x.toFloat(), toArr[i].y.toFloat())
                        manualLost[i] = 0
                    } else {
                        manualLost[i]++
                    }
                }
                from.release(); to.release(); status.release(); err.release()
            } catch (t: Throwable) {
                Log.w(TAG, "LK coins manuels : ${t.message}")
            }
        }
        manualPrev?.release()
        manualPrev = src.clone()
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
            manual = true
        )
        lastValidAt = now
        lastEmitted = frame
        post(frame)
        return true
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
            kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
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

    private fun post(frame: DocFrame?) {
        main.post { if (!closed) onFrame(frame) }
    }

    override fun close() {
        closed = true
        enabled = false
        gray?.release(); blurred?.release(); edges?.release(); enhanced?.release(); hierarchy?.release(); kernel?.release(); adaptive?.release(); lap?.release()
        gray = null; blurred = null; edges = null; enhanced = null; hierarchy = null; kernel = null; adaptive = null; lap = null
        manualPrev?.release(); manualPrev = null
        clahe?.collectGarbage()
        clahe = null
    }

    companion object {
        private const val TAG = "ScantoutDoc"
        /** ~20 fps : retour quasi immédiat ; fallback seuillage adaptatif pour documents peu contrastés. */
        private const val MIN_INTERVAL_MS = 50L
        /** Mémoire courte du dernier quad valide (anti-clignotement sur frame ratée). */
        private const val HOLD_MS = 800L
        private const val LOG_INTERVAL_MS = 1_000L
        /** Nombre de frames journalisées à chaque analyse au démarrage (médiane mesurable sur 20 frames). */
        private const val BURST_FRAMES = 20
        private const val MIN_AREA_RATIO = 0.05
        // Verrou de cible : CADÉ après 4 frames, VERROUILLÉ après 500 ms de CADÉ, HOLD 1500 ms
        // verrouillé, rayon d'acceptation 0.35 × diagonale, perte après 3 frames sans cible.
        private const val LOCK_FRAMES = 2
        private const val LOCK_MS = 150L
        private const val LOCK_HOLD_MS = 1500L
        private const val LOCK_RADIUS_RATIO = 0.5f
        private const val LOCK_LOST_FRAMES = 30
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
        private const val MAX_ANGLE_DEV_DEG = 38f
        private const val MIN_RECTANGULARITY = 0.62f
        // Quad approximé (contour ouvert) : tolérance angulaire et remplissage minimal du triangle.
        private const val APPROX_EPS = 0.03
        private const val APPROX_MAX_ANGLE_DEV = 42f
        private const val APPROX_TRI_FILL = 0.45f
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
    }
}
