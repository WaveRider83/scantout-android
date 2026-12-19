package com.ric.scantoutv5

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Format texte de la capture de calibration (P4.2) — **pur, sans Android**, donc testable en JVM
 * et verrouillé sur le parseur `tools/gyro_calib/fit_gyro_calib.py`.
 *
 * Un fichier = un en-tête + des lignes `Q` (quad mesuré) et `G` (échantillon gyro), **triées par
 * ordre d'arrivée, pas par timestamp** : gyro et analyse vivent sur deux threads, le fit trie.
 * Deux horloges seulement, toutes deux en `elapsedRealtimeNanos` (base P0, la même que
 * `ImageProxy.imageInfo.timestamp` et que `SensorEvent.timestamp`) : elles sont donc directement
 * soustractibles — c'est toute la valeur de la capture.
 *
 *   `# scantout-gyrocalib v1 model=<MODEL> start=<ns>`
 *   `Q,<imageNs>,<rotDeg>,<w>,<h>,<focalRatio>,<sensorOrientation>,<x0>,<y0>,…,<x3>,<y3>,<c0>,…,<c3>`
 *   `G,<tsNs>,<wx>,<wy>,<wz>`
 *
 * Les coordonnées `Q` sont en **px de l'image redressée** (`DocFrame.quad`, même repère que
 * `DocFrame.width/height`), pas en px écran : le fit doit pouvoir reprojeter sans connaître la vue.
 * `c0…c3` = [DocFrame.conf] ; zéros ⇒ confiance inconnue (le script écarte ces quads par défaut).
 */
object GyroCalibCsv {

    const val VERSION = "scantout-gyrocalib v1"

    fun header(model: String, startNs: Long): String =
        "# $VERSION model=$model start=$startNs"

    fun gyro(tsNs: Long, wx: Float, wy: Float, wz: Float): String =
        String.format(Locale.US, "G,%d,%.6f,%.6f,%.6f", tsNs, wx, wy, wz)

    fun quad(
        imageNs: Long,
        rotDeg: Int,
        w: Int,
        h: Int,
        focalRatio: Float,
        sensorOrientation: Int,
        quad: FloatArray,
        conf: FloatArray?,
    ): String {
        val sb = StringBuilder(160)
        sb.append("Q,").append(imageNs).append(',').append(rotDeg).append(',').append(w).append(',')
            .append(h).append(',')
        sb.append(String.format(Locale.US, "%.4f", focalRatio)).append(',').append(sensorOrientation)
        for (i in 0 until 8) {
            sb.append(',')
            sb.append(String.format(Locale.US, "%.2f", quad[i]))
        }
        for (i in 0 until 4) {
            sb.append(',')
            sb.append(String.format(Locale.US, "%.3f", conf?.getOrNull(i) ?: 0f))
        }
        return sb.toString()
    }
}

/**
 * Outillage de capture « shake » de la calibration rotation-seule (P4.2).
 *
 * Armé depuis le menu de l'écran caméra (préférence retirée le 19/12 : plus aucun appelant), il écrivait en continu dans
 * `filesDir/gyro_calib/calib_<MODEL>_<ms>.csv` :
 *  - chaque échantillon gyro brut (`ImuSource`, repère CAPTEUR `SensorManager`, rad/s) ;
 *  - chaque quad publié, AVEC sa confiance par coin et la géométrie de la frame.
 *
 * Le filtrage (confiance, fenêtre entre deux quads, tri des timestamps) est fait **hors app** par
 * le fit : la capture ne jette rien, elle ne décide de rien. C'est ce qui permet de rejouer un fit
 * avec un autre seuil sans refaire la session sur un appareil qui n'est plus là.
 *
 * Coût négligeable (≈70 lignes/s sur un thread d'I/O dédié, aucun travail sur le thread UI) mais
 * **le fichier n'est pas borné** : ne pas le laisser armé en usage normal.
 */
object GyroCalibCapture {

    private const val TAG = "ScantoutDoc"
    private const val FLUSH_EVERY = 64

    /**
     * Plafond dur du fichier (≈ 2 h de capture à ~70 lignes/s). Le drapeau est persistant : un
     * flag resté armé (oubli, redémarrage) ne doit pas remplir le stockage de l'appareil. Atteint
     * ⇒ la capture s'arrête d'elle-même et le log le dit.
     */
    private const val MAX_BYTES = 32L * 1024 * 1024

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "gyro-calib-io").apply { isDaemon = true } }

    private var writer: BufferedWriter? = null
    private var file: File? = null
    private var imu: ImuSource? = null
    // Compteur lu sur le thread d'I/O : atomique (pas de verrou partagé avec le thread UI).
    private val sinceFlush = java.util.concurrent.atomic.AtomicInteger(0)
    // Octets écrits depuis le début de la capture : touché uniquement par le thread d'I/O.
    private var written = 0L

    /** Vrai quand la capture écrit. Lecture sans verrou : simple drapeau d'UI. */
    @Volatile
    var active: Boolean = false
        private set

    private val gyroListener: (Long, Float, Float, Float) -> Unit = { ts, wx, wy, wz ->
        append(GyroCalibCsv.gyro(ts, wx, wy, wz))
    }

    /**
     * Démarre une capture. Retourne le chemin du fichier, ou null si une capture tourne déjà.
     * Le gyroscope manquant n'empêche pas la capture (on garde les quads), mais le log le dit.
     */
    fun start(context: Context): String? {
        synchronized(this) {
            if (writer != null) return null
            val dir = File(context.filesDir, "gyro_calib").apply { mkdirs() }
            val safeModel = android.os.Build.MODEL.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val f = File(dir, "calib_${safeModel}_${System.currentTimeMillis()}.csv")
            val w = BufferedWriter(OutputStreamWriter(FileOutputStream(f), Charsets.UTF_8))
            val startNs = SystemClock.elapsedRealtimeNanos()
            w.write(GyroCalibCsv.header(android.os.Build.MODEL, startNs)); w.newLine()
            file = f
            writer = w
            sinceFlush.set(0)
            written = 0L
            active = true
            val s = ImuSource.get(context)
            imu = s
            if (s.available) s.addListener(gyroListener)
            Log.i(TAG, "gyro-calib: capture démarrée → ${f.absolutePath} (gyro=${s.available})")
            return f.absolutePath
        }
    }

    /** Arrête la capture, vide le fichier et retourne son chemin (null si rien ne tournait). */
    fun stop(): String? {
        synchronized(this) {
            val w = writer ?: return null
            writer = null
            active = false
            imu?.let { it.removeListener(gyroListener) }
            imu = null
            val f = file
            file = null
            io.execute {
                try {
                    w.flush(); w.close()
                } catch (t: Throwable) {
                    Log.w(TAG, "gyro-calib: clôture impossible : ${t.message}")
                }
            }
            Log.i(TAG, "gyro-calib: capture arrêtée → ${f?.absolutePath}")
            return f?.absolutePath
        }
    }

    /**
     * Enregistre un quad publié. Appelé une fois par NOUVELLE publication, depuis la boucle de
     * dessin (thread UI). Ignoré si la capture est éteinte ou si l'image n'est pas horodatée :
     * un quad sans `imageNs` ne peut pas être mis en face d'une rotation.
     */
    fun onQuad(
        frame: DocFrame,
        focalRatio: Float,
        sensorOrientation: Int,
        quadImagePx: FloatArray,
    ) {
        if (!active) return
        if (frame.imageNs == 0L || quadImagePx.size != 8) return
        append(
            GyroCalibCsv.quad(
                frame.imageNs, frame.rotDeg, frame.width, frame.height,
                focalRatio, sensorOrientation, quadImagePx, frame.conf
            )
        )
    }

    private fun append(line: String) {
        val w: BufferedWriter
        synchronized(this) {
            w = writer ?: return
        }
        io.execute {
            try {
                w.write(line); w.newLine()
                written += line.length + 1
                if (sinceFlush.incrementAndGet() >= FLUSH_EVERY) {
                    w.flush(); sinceFlush.set(0)
                }
                if (written > MAX_BYTES) {
                    Log.w(TAG, "gyro-calib: plafond de $MAX_BYTES octets atteint → capture arrêtée")
                    stop()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "gyro-calib: écriture impossible : ${t.message}")
            }
        }
    }
}
