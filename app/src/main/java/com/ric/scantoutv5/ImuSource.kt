package com.ric.scantoutv5

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Intégrateur gyroscopique PUR (aucune dépendance Android) : c'est la partie testable en JVM de
 * [ImuSource].
 *
 * - Intègre ω (rad/s, repère CAPTEUR) sur `event.timestamp` (ns, base `elapsedRealtimeNanos`,
 *   la même que `ImageProxy.imageInfo.timestamp` et que la boucle de dessin depuis P0).
 * - **Biais EWMA** : quand le module de ω reste sous [STATIC_RAD_S] pendant [STATIC_MS] — appareil
 *   quasi immobile — on met à jour un biais lent qui est soustrait avant intégration. Sans lui,
 *   l'erreur de rotation croît en t² et l'overlay « respire ».
 * - **Aucune extrapolation** : trou de données > [MAX_GAP_S] ⇒ pas d'intégration (on ne devine
 *   pas la rotation manquante) ; une requête au-delà du dernier échantillon est ramenée au dernier
 *   échantillon connu. Le vecteur rotation retourné est donc toujours *mesuré*.
 * - Buffer circulaire de [cap] échantillons (~10 s à 50 Hz) : (timestamp, vecteur rotation cumulé
 *   depuis la création). [rotationBetween] interpole linéairement entre deux échantillons.
 *
 * Le cumul est un **vecteur rotation** (axe × angle) : sa différence sur une fenêtre courte
 * (≤ 150 ms, quelques degrés) est exacte au second ordre près, ce qui est le régime d'usage de
 * l'overlay. La différence (et non une composition de matrices) permet en plus de mettre
 * l'amplitude à l'échelle (fondu de sortie) sans dériver la matrice.
 */
class GyroIntegrator(private val cap: Int = 512) {

    private val ts = LongArray(cap)
    private val rr = FloatArray(cap * 3)       // vecteur rotation cumulé depuis l'origine
    private var head = 0                       // prochain emplacement libre
    private var count = 0
    private val cum = FloatArray(3)
    private val bias = FloatArray(3)
    private var staticSinceNs = -1L
    private var lastTsNs = 0L

    /** Module de la dernière vitesse angulaire brute (rad/s) — lecture de debug. */
    @Volatile
    var lastMag = 0f
        private set

    /** Module du biais estimé (rad/s) — lecture de debug. */
    @Volatile
    var biasMag = 0f
        private set

    /** Nombre d'échantillons intégrés depuis la création — lecture de debug. */
    @Volatile
    var sampleCount = 0L
        private set

    fun addSample(tsNs: Long, wx: Float, wy: Float, wz: Float) {
        synchronized(this) {
            val mag = sqrt(wx * wx + wy * wy + wz * wz)
            lastMag = mag
            // Biais : moyenne EWMA des périodes quasi statiques (≥ STATIC_MS sous STATIC_RAD_S).
            if (mag < STATIC_RAD_S) {
                if (staticSinceNs < 0L) staticSinceNs = tsNs
                if (tsNs - staticSinceNs >= STATIC_MS * 1_000_000L) {
                    bias[0] += (wx - bias[0]) * BIAS_EWMA
                    bias[1] += (wy - bias[1]) * BIAS_EWMA
                    bias[2] += (wz - bias[2]) * BIAS_EWMA
                    biasMag = sqrt(bias[0] * bias[0] + bias[1] * bias[1] + bias[2] * bias[2])
                }
            } else {
                staticSinceNs = -1L
            }
            val dt = if (lastTsNs == 0L) 0f else (tsNs - lastTsNs) / 1e9f
            // Trou de données : on n'invente pas la rotation manquante (pas d'extrapolation).
            if (dt > 0f && dt <= MAX_GAP_S) {
                cum[0] += (wx - bias[0]) * dt
                cum[1] += (wy - bias[1]) * dt
                cum[2] += (wz - bias[2]) * dt
                sampleCount++
            }
            lastTsNs = tsNs
            ts[head] = tsNs
            rr[head * 3] = cum[0]
            rr[head * 3 + 1] = cum[1]
            rr[head * 3 + 2] = cum[2]
            head = (head + 1) % cap
            if (count < cap) count++
        }
    }

    /**
     * Vecteur rotation (rad, repère capteur) accumulé entre [fromNs] et [toNs], ou null si la
     * fenêtre n'est pas couverte par les données (démarrage, capteur muet).
     */
    fun rotationBetween(fromNs: Long, toNs: Long): FloatArray? {
        if (toNs <= fromNs) return null
        synchronized(this) {
            if (count < 2) return null
            val a = cumAt(fromNs) ?: return null
            val b = cumAt(toNs) ?: return null
            return floatArrayOf(b[0] - a[0], b[1] - a[1], b[2] - a[2])
        }
    }

    /** Timestamp du plus ancien / plus récent échantillon (0 = vide). */
    fun oldestNs(): Long = synchronized(this) { if (count == 0) 0L else ts[(head - count + cap) % cap] }

    fun newestNs(): Long = synchronized(this) {
        if (count == 0) 0L else ts[(head - 1 + cap) % cap]
    }

    fun clear() {
        synchronized(this) {
            head = 0; count = 0; lastTsNs = 0L; staticSinceNs = -1L
            cum.fill(0f); bias.fill(0f); biasMag = 0f
        }
    }

    /** Cumul interpolé au timestamp demandé ; ramené au dernier échantillon si [tNs] est au-delà. */
    private fun cumAt(tNs: Long): FloatArray? {
        if (count == 0) return null
        val newest = ts[(head - 1 + cap) % cap]
        val oldest = ts[(head - count + cap) % cap]
        if (tNs < oldest) return null
        val t = if (tNs > newest) newest else tNs
        // Parcours du plus récent vers le plus ancien (count ≤ 512 → négligeable à 120 Hz).
        var i = (head - 1 + cap) % cap
        var prev = -1
        for (k in 0 until count) {
            if (ts[i] <= t) { prev = i; break }
            i = (i - 1 + cap) % cap
        }
        if (prev < 0) return null
        if (ts[prev] == t) return floatArrayOf(rr[prev * 3], rr[prev * 3 + 1], rr[prev * 3 + 2])
        // Interpolation entre prev (≤ t) et next (> t)
        val next = (prev + 1) % cap
        if (ts[next] <= ts[prev]) return floatArrayOf(rr[prev * 3], rr[prev * 3 + 1], rr[prev * 3 + 2])
        val u = (t - ts[prev]).toFloat() / (ts[next] - ts[prev]).toFloat()
        return floatArrayOf(
            rr[prev * 3] + (rr[next * 3] - rr[prev * 3]) * u,
            rr[prev * 3 + 1] + (rr[next * 3 + 1] - rr[prev * 3 + 1]) * u,
            rr[prev * 3 + 2] + (rr[next * 3 + 2] - rr[prev * 3 + 2]) * u
        )
    }

    companion object {
        /** Sous ce module (rad/s ≈ 8,6 °/s) et pendant [STATIC_MS], l'appareil est « immobile ». */
        const val STATIC_RAD_S = 0.15f
        const val STATIC_MS = 300L
        /** Gain de l'EWMA de biais (~1 s à 50 Hz). */
        const val BIAS_EWMA = 0.02f
        /** Au-delà, l'écart entre échantillons est un trou : on n'intègre pas. */
        const val MAX_GAP_S = 0.06f
    }
}

/**
 * Source gyroscope UNIQUE de l'application (P1.1) : un seul `SensorEventListener` sur un
 * `HandlerThread` dédié, à `SENSOR_DELAY_GAME` (~50 Hz — `SENSOR_DELAY_FASTEST` est refusé : coût
 * batterie pour un gain invisible sur une fenêtre de 150 ms).
 *
 * Les abonnements gyro historiques de `CameraScreen` (fenêtre de stabilité AF, décrochage sur
 * à-coup > 4,5 rad/s) deviennent des consommateurs via [addListener] ; l'overlay lit
 * [rotationBetween]. Le capteur de gravité (ligne d'horizon) n'est PAS un flux gyro et reste
 * abonné séparément.
 *
 * Cycle de vie : [retain]/[release] (compteur de références) — le capteur tourne tant qu'un
 * consommateur est vivant.
 */
class ImuSource private constructor(context: Context) : SensorEventListener {

    private val appCtx = context.applicationContext
    private val sm = appCtx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gyro: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    /** Vrai si l'appareil expose un gyroscope : sans lui, tout le chemin gyro est inerte. */
    val available: Boolean get() = gyro != null

    val integrator = GyroIntegrator()

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var refs = 0
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(Long, Float, Float, Float) -> Unit>()

    /** Consommateur par événement (repère CAPTEUR, rad/s). */
    fun addListener(l: (Long, Float, Float, Float) -> Unit) {
        listeners.add(l)
        retain()
    }

    fun removeListener(l: (Long, Float, Float, Float) -> Unit) {
        if (listeners.remove(l)) release()
    }

    fun rotationBetween(fromNs: Long, toNs: Long): FloatArray? = integrator.rotationBetween(fromNs, toNs)

    fun retain() {
        synchronized(this) {
            refs++
            if (refs == 1) start()
        }
    }

    fun release() {
        synchronized(this) {
            if (refs == 0) return
            refs--
            if (refs == 0) stop()
        }
    }

    private fun start() {
        val g = gyro ?: return
        val t = HandlerThread("scantout-imu").also { it.start() }
        val h = Handler(t.looper)
        thread = t
        handler = h
        sm?.registerListener(this, g, SensorManager.SENSOR_DELAY_GAME, h)
        android.util.Log.i("ScantoutDoc", "imu: gyro @SENSOR_DELAY_GAME (50 Hz), thread dédié")
    }

    private fun stop() {
        sm?.unregisterListener(this)
        thread?.quitSafely()
        thread = null
        handler = null
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type != Sensor.TYPE_GYROSCOPE) return
        val wx = e.values[0]
        val wy = e.values[1]
        val wz = e.values[2]
        integrator.addSample(e.timestamp, wx, wy, wz)
        // Fan-out des consommateurs historiques (stabilité AF, décrochage sur à-coup).
        if (listeners.isNotEmpty()) {
            for (l in listeners) {
                try {
                    l(e.timestamp, wx, wy, wz)
                } catch (t: Throwable) {
                    android.util.Log.w("ScantoutDoc", "imu listener: ${t.message}")
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    companion object {
        @Volatile
        private var inst: ImuSource? = null

        fun get(context: Context): ImuSource {
            inst?.let { return it }
            return synchronized(this) {
                inst ?: ImuSource(context.applicationContext).also { inst = it }
            }
        }
    }
}
