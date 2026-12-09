package com.ric.scantoutv5

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Analyseur CameraX « comparaison » basé sur ML Kit Text Recognition (modèle **bundled**, embarqué
 * dans l'APK via `com.google.mlkit:text-recognition` — aucun Play Services requis).
 *
 * Différence de nature avec [DocAnalyzer] (OpenCV) — c'est justement l'objet du comparatif :
 * - OpenCV trouve le **contour du papier** ⇒ quad libre, qui suit un document incliné.
 * - ML Kit trouve le **texte** ⇒ `DocTextQuad` renvoie le rectangle axis-aligned englobant l'union
 *   des boîtes de texte. Le quad est donc toujours droit à l'écran : `tiltDeg = 0`, d'où
 *   `aligned = true` dès qu'un document est détecté. Conséquence assumée : en mode ML Kit la
 *   haptique « aligné » sonne à l'apparition du rectangle, elle ne mesure pas l'inclinaison réelle
 *   du papier (ML Kit ne fournit aucun angle). Choix documenté dans la CR du lot.
 *
 * Budget : ~5 fps comme l'analyse OpenCV (même executor `doc-detect`, un seul analyseur attaché).
 * L'[ImageProxy] n'est **jamais** fermé dans `analyze()` : ML Kit lit les plans du MediaImage de
 * façon asynchrone, l'image est donc fermée dans le listener de fin de Task (toujours, succès,
 * échec ou annulation). Le recognizer n'est fermé qu'une fois la dernière Task retombée, pour ne
 * pas libérer un buffer natif pendant une inférence (même règle que le teardown OpenCV du lot B).
 */
class MlKitDocAnalyzer(
    private val onFrame: (DocFrame?) -> Unit,
    private val onUnavailable: (String) -> Unit = {}
) : ImageAnalysis.Analyzer, AutoCloseable {

    @Volatile
    var enabled: Boolean = false

    private val main = Handler(Looper.getMainLooper())
    private var lastAttemptAt = 0L
    private var lastValidAt = 0L
    private var lastEmitted: DocFrame? = null
    private var lastLogAt = 0L

    @Volatile
    private var closed = false
    private var recognizer: TextRecognizer? = null
    private var initFailed = false
    private var failStreak = 0
    private var unavailableReported = false

    /** Tasks ML Kit encore en vol (l'ImageProxy correspondant n'est pas encore fermé). */
    private val pending = AtomicInteger(0)

    override fun analyze(image: ImageProxy) {
        if (!enabled || closed) {
            image.close()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastAttemptAt < MIN_INTERVAL_MS) {
            image.close()
            return
        }
        lastAttemptAt = now

        val media = image.image
        if (media == null) {
            image.close()
            return
        }
        // Repère de sortie ML Kit = image redressée (rotation caméra déjà appliquée par InputImage).
        val rotation = image.imageInfo.rotationDegrees
        val uprightW = if (rotation % 180 == 0) image.width else image.height
        val uprightH = if (rotation % 180 == 0) image.height else image.width

        val rec = ensureRecognizer()
        if (rec == null) {
            image.close()
            return
        }
        val input: InputImage = try {
            InputImage.fromMediaImage(media, rotation)
        } catch (t: Throwable) {
            Log.w(TAG, "InputImage indisponible : ${t.message}", t)
            image.close()
            return
        }

        val t0 = SystemClock.elapsedRealtimeNanos()
        pending.incrementAndGet()
        try {
            rec.process(input).addOnCompleteListener { task ->
                try {
                    if (task.isSuccessful) {
                        failStreak = 0
                        val result = task.result
                        if (result != null) handle(result, uprightW, uprightH, rotation, t0)
                    } else {
                        onTaskFailure(task.exception)
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "analyse ML Kit interrompue : ${t.message}", t)
                } finally {
                    image.close()
                    if (pending.decrementAndGet() == 0 && closed) disposeRecognizer()
                }
            }
        } catch (t: Throwable) {
            // Échec synchrone de process() : aucune Task, on ferme ici et on repart.
            image.close()
            pending.decrementAndGet()
            onTaskFailure(t)
        }
    }

    private fun handle(result: Text, uprightW: Int, uprightH: Int, rotation: Int, t0Nanos: Long) {
        if (closed) return
        val boxes = ArrayList<TextBox>(result.textBlocks.size)
        for (block in result.textBlocks) {
            val r = block.boundingBox ?: continue
            boxes.add(TextBox(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()))
        }
        // Longueur « utile » du texte reconnu : espaces exclus (un tampon vide de blancs ne compte pas).
        val textLength = result.text.count { !it.isWhitespace() }
        val quad = DocTextQuad.quad(boxes, textLength, uprightW, uprightH)
        val elapsedMs = (SystemClock.elapsedRealtimeNanos() - t0Nanos) / 1_000_000.0
        val now = SystemClock.elapsedRealtime()

        if (quad != null) {
            // Rectangle axis-aligned ⇒ tilt = 0° ⇒ aligned = true (choix documenté en tête de classe).
            val tilt = DocGeometry.quadTiltDeg(quad)
            val frame = DocFrame(quad, uprightW, uprightH, tilt, DocGeometry.isAligned(tilt), rotDeg = rotation)
            lastValidAt = now
            lastEmitted = frame
            post(frame)
        } else if (now - lastValidAt > HOLD_MS && lastEmitted != null) {
            // Même mémoire courte que l'analyseur OpenCV : évite le clignotement à 5 fps.
            lastEmitted = null
            post(null)
        }

        if (now - lastLogAt >= LOG_INTERVAL_MS) {
            lastLogAt = now
            Log.d(
                TAG,
                String.format(
                    Locale.US,
                    "mlkit %.1f ms (%dx%d rot=%d) blocs=%d chars=%d quad=%s",
                    elapsedMs, uprightW, uprightH, rotation, boxes.size, textLength,
                    if (lastEmitted == null) "non" else "oui"
                )
            )
        }
    }

    private fun onTaskFailure(t: Throwable?) {
        failStreak++
        Log.w(TAG, "ML Kit process échoué (${failStreak}x) : ${t?.message}", t)
        // Un échec isolé peut être transitoire ; 3 d'affilée = ML Kit réellement inutilisable.
        if (failStreak >= MAX_FAIL_STREAK && !unavailableReported) {
            unavailableReported = true
            enabled = false
            val reason = t?.message ?: t?.javaClass?.simpleName ?: "erreur inconnue"
            main.post { if (!closed) onUnavailable(reason) }
        }
    }

    private fun ensureRecognizer(): TextRecognizer? {
        recognizer?.let { return it }
        if (initFailed) return null
        return try {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also { recognizer = it }
        } catch (t: Throwable) {
            initFailed = true
            enabled = false
            Log.e(TAG, "ML Kit Text Recognition indisponible : ${t.message}", t)
            val reason = t.message ?: t.javaClass.simpleName
            main.post { if (!closed) onUnavailable(reason) }
            null
        }
    }

    private fun disposeRecognizer() {
        val r = recognizer ?: return
        recognizer = null
        try {
            r.close()
        } catch (t: Throwable) {
            Log.w(TAG, "close() du TextRecognizer : ${t.message}", t)
        }
    }

    /** Null = plus de document (le quad disparaît). Publié sur le thread principal. */
    private fun post(frame: DocFrame?) {
        main.post { if (!closed) onFrame(frame) }
    }

    override fun close() {
        closed = true
        enabled = false
        // Le recognizer n'est libéré qu'une fois la dernière inférence retombée (cf. analyze).
        if (pending.get() == 0) disposeRecognizer()
    }

    companion object {
        private const val TAG = "ScantoutDocMlKit"
        /** ~5 fps : même budget que l'analyse OpenCV. */
        private const val MIN_INTERVAL_MS = 200L
        /** Mémoire courte du dernier quad valide (anti-clignotement). */
        private const val HOLD_MS = 450L
        private const val LOG_INTERVAL_MS = 1_000L
        private const val MAX_FAIL_STREAK = 3
    }
}
