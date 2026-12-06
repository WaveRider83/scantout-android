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
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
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
    val aligned: Boolean
)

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
    // Alloués après chargement de la lib native (Mat/Imgproc lèvent UnsatisfiedLinkError avant).
    private var hierarchy: Mat? = null
    private var kernel: Mat? = null
    private var adaptive: Mat? = null

    override fun analyze(image: ImageProxy) {
        try {
            if (!enabled || closed) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastAttemptAt < MIN_INTERVAL_MS) return
            lastAttemptAt = now
            if (!ensureOpenCv()) return

            val t0 = SystemClock.elapsedRealtimeNanos()
            val src = toGray(image) ?: return
            val quad = findLargestQuad(src)
            val elapsedMs = (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000.0

            val frame: DocFrame?
            if (quad != null) {
                val rotation = image.imageInfo.rotationDegrees
                val (upright, dims) = DocGeometry.rotateToUpright(quad, rotation, src.cols(), src.rows())
                val tilt = DocGeometry.quadTiltDeg(upright)
                frame = DocFrame(upright, dims.first, dims.second, tilt, DocGeometry.isAligned(tilt))
                lastValidAt = now
                lastEmitted = frame
                post(frame)
            } else if (now - lastValidAt > HOLD_MS && lastEmitted != null) {
                // Brève mémoire : évite le clignotement du quad sur une frame ratée.
                lastEmitted = null
                post(null)
            }

            if (now - lastLogAt >= LOG_INTERVAL_MS) {
                lastLogAt = now
                val f = lastEmitted
                Log.d(
                    TAG,
                    String.format(
                        Locale.US,
                        "detect %.1f ms (%dx%d rot=%d) quad=%s tilt=%s",
                        elapsedMs, src.cols(), src.rows(), image.imageInfo.rotationDegrees,
                        if (f == null) "non" else "oui",
                        if (f == null) "-" else String.format(Locale.US, "%.1f°", f.tiltDeg)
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
            gray?.release(); blurred?.release(); edges?.release()
            dst = Mat(h, w, CvType.CV_8UC1)
            gray = dst
            blurred = Mat(h, w, CvType.CV_8UC1)
            edges = Mat(h, w, CvType.CV_8UC1)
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

    /** Plus grand quad convexe dans l'image binaire, ou null. */
    private fun bestQuadIn(bin: Mat, src: Mat, hier: Mat): List<Pt>? {
        val contours = ArrayList<MatOfPoint>()
        Imgproc.findContours(bin, contours, hier, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        val minArea = src.cols().toDouble() * src.rows() * MIN_AREA_RATIO
        var best: List<Pt>? = null
        var bestArea = minArea
        for (contour in contours) {
            try {
                val area = Imgproc.contourArea(contour)
                if (area <= bestArea) continue
                val curve = MatOfPoint2f(*contour.toArray())
                try {
                    var found: List<Pt>? = null
                    for (eps in doubleArrayOf(0.02, 0.035, 0.05)) {
                        val approx = MatOfPoint2f()
                        Imgproc.approxPolyDP(curve, approx, eps * Imgproc.arcLength(curve, true), true)
                        if (approx.total() == 4L) {
                            val pts = approx.toArray().map { Pt(it.x.toFloat(), it.y.toFloat()) }
                            if (DocGeometry.isConvexQuad(pts)) { found = pts; approx.release(); break }
                        }
                        approx.release()
                    }
                    if (found == null) continue
                    best = found
                    bestArea = area
                } finally {
                    curve.release()
                }
            } finally {
                contour.release()
            }
        }
        return best
    }

    /** Canny puis repli sur seuillage adaptatif (fond clair ou foncé) pour les documents peu contrastés. */
    private fun findLargestQuad(src: Mat): List<Pt>? {
        val blur = blurred ?: return null
        val canny = edges ?: return null
        val hier = hierarchy ?: return null
        val core = kernel ?: return null
        Imgproc.GaussianBlur(src, blur, Size(5.0, 5.0), 0.0)
        Imgproc.Canny(blur, canny, CANNY_LOW, CANNY_HIGH)
        Imgproc.morphologyEx(canny, canny, Imgproc.MORPH_CLOSE, core)
        bestQuadIn(canny, src, hier)?.let { return it }
        val bw = adaptive ?: return null
        Imgproc.adaptiveThreshold(blur, bw, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY, 31, 7.0)
        Imgproc.morphologyEx(bw, bw, Imgproc.MORPH_CLOSE, core)
        bestQuadIn(bw, src, hier)?.let { return it }
        Imgproc.adaptiveThreshold(blur, bw, 255.0, Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C, Imgproc.THRESH_BINARY_INV, 31, 7.0)
        Imgproc.morphologyEx(bw, bw, Imgproc.MORPH_CLOSE, core)
        return bestQuadIn(bw, src, hier)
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
        gray?.release(); blurred?.release(); edges?.release(); hierarchy?.release(); kernel?.release(); adaptive?.release()
        gray = null; blurred = null; edges = null; hierarchy = null; kernel = null; adaptive = null
    }

    companion object {
        private const val TAG = "ScantoutDoc"
        /** ~20 fps : retour quasi immédiat ; fallback seuillage adaptatif pour documents peu contrastés. */
        private const val MIN_INTERVAL_MS = 50L
        /** Mémoire courte du dernier quad valide (anti-clignotement sur frame ratée). */
        private const val HOLD_MS = 450L
        private const val LOG_INTERVAL_MS = 1_000L
        private const val MIN_AREA_RATIO = 0.05
        private const val CANNY_LOW = 40.0
        private const val CANNY_HIGH = 130.0
    }
}
