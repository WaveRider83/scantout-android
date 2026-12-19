package com.ric.scantoutv5

import android.util.Log
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Instrumentation de l'export local — **mesure d'abord**.
 *
 * Aucune décision produit ici : uniquement des compteurs et des durées, publiés sous le tag
 * `ScantoutExport` pour être lus depuis `adb logcat` sur un vrai appareil. Chaque groupe écrit
 * UNE ligne compacte (durées par phase, fichiers/s) ; l'export complet écrit une ligne TOTAL.
 *
 * Le but est de trancher par la mesure, pas par l'intuition : quelle part part dans la double
 * écriture du staging, dans les `listFiles()` du SAF, dans l'écriture des images, dans la
 * génération HTML/PDF.
 *
 * Thread-safe (les copies peuvent être parallèles) : tous les compteurs sont atomiques.
 */
internal object ExportPerf {
    const val TAG: String = "ScantoutExport"

    fun log(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    /** Durée en millisecondes entre deux `System.nanoTime()`. */
    fun elapsedMs(startNs: Long): Long = (System.nanoTime() - startNs) / 1_000_000

    fun fmtBytes(bytes: Long): String = when {
        bytes >= 1_000_000_000L -> String.format(Locale.FRANCE, "%.1fGo", bytes / 1_000_000_000.0)
        bytes >= 1_000_000L -> String.format(Locale.FRANCE, "%.1fMo", bytes / 1_000_000.0)
        bytes >= 1_000L -> String.format(Locale.FRANCE, "%.0fko", bytes / 1_000.0)
        else -> "${bytes}o"
    }

    fun fmtRate(files: Int, ms: Long): String {
        if (ms <= 0L) return "?"
        return String.format(Locale.FRANCE, "%.2f f/s", files * 1000.0 / ms)
    }
}

/**
 * Compteurs d'un export : phases cumulées + instantané pour publier un delta par groupe.
 * Un seul exemplaire par export `tous les groupes`, passé à chaque groupe.
 */
internal class ExportStats {

    val listCalls = AtomicLong()
    val listMs = AtomicLong()

    /** Création de l'arborescence (ensureDir) : listFiles + createDirectory. */
    val dirMs = AtomicLong()

    /** Lecture du texte OCR de toutes les captures (ocr_selection.json). */
    val textsMs = AtomicLong()

    /** Dates de prise de vue (EXIF/mtime) des captures du groupe. */
    val datesMs = AtomicLong()

    /** Staging (copie locale cacheDir) — supprimé par l'optimisation si non requis. */
    val stageMs = AtomicLong()
    val stageFiles = AtomicLong()
    val stageBytes = AtomicLong()

    /** Écriture réelle sous SAF (openOutputStream + copie du flux). */
    val safMs = AtomicLong()
    val safFiles = AtomicLong()
    val safBytes = AtomicLong()

    /** Fichiers `.txt` OCR (génération + écriture). */
    val txtMs = AtomicLong()
    val txtFiles = AtomicLong()

    /** Génération + écriture du HTML de synthèse et de la fiche PDF. */
    val htmlMs = AtomicLong()
    val pdfMs = AtomicLong()

    /** Écriture la plus lente du groupe (aide à repérer un fichier anormal). */
    val slowestMs = AtomicLong()
    @Volatile
    var slowestName: String = ""

    fun recordWrite(name: String, ms: Long, bytes: Long) {
        safMs.addAndGet(ms)
        safFiles.incrementAndGet()
        safBytes.addAndGet(bytes)
        if (ms > slowestMs.get()) {
            slowestMs.set(ms)
            slowestName = name
        }
    }

    fun listCount(ms: Long) {
        listCalls.incrementAndGet()
        listMs.addAndGet(ms)
    }

    /** Instantané des compteurs, pour ne publier que le delta d'un groupe. */
    class Snap(
        val listCalls: Long, val listMs: Long, val dirMs: Long, val textsMs: Long, val datesMs: Long,
        val stageMs: Long, val stageFiles: Long, val stageBytes: Long,
        val safMs: Long, val safFiles: Long, val safBytes: Long,
        val txtMs: Long, val txtFiles: Long, val htmlMs: Long, val pdfMs: Long,
    )

    fun snapshot(): Snap = Snap(
        listCalls.get(), listMs.get(), dirMs.get(), textsMs.get(), datesMs.get(),
        stageMs.get(), stageFiles.get(), stageBytes.get(),
        safMs.get(), safFiles.get(), safBytes.get(),
        txtMs.get(), txtFiles.get(), htmlMs.get(), pdfMs.get(),
    )

    /**
     * Ligne de mesure d'UN groupe : « [export] groupe="X" fichiers=43 26,6Mo total=12345ms
     * (3.48 f/s) | stage=2100ms/43 26,0Mo | saf=6400ms/43 26,6Mo (max 900ms img.jpg) |
     * list=96 appels 812ms | dir=210ms | texts=1,4ms | dates=30ms | txt=120ms/12 | html=1900ms |
     * pdf=640ms ».
     */
    fun line(label: String, since: Snap?, files: Int, bytes: Long, totalMs: Long): String {
        val s = since
        fun d(v: Long, from: Long) = v - from
        val listCalls = d(listCalls.get(), s?.listCalls ?: 0)
        val listMs = d(listMs.get(), s?.listMs ?: 0)
        val stageMs = d(this.stageMs.get(), s?.stageMs ?: 0)
        val stageFiles = d(this.stageFiles.get(), s?.stageFiles ?: 0)
        val stageBytes = d(this.stageBytes.get(), s?.stageBytes ?: 0)
        val safMs = d(this.safMs.get(), s?.safMs ?: 0)
        val safFiles = d(this.safFiles.get(), s?.safFiles ?: 0)
        val safBytes = d(this.safBytes.get(), s?.safBytes ?: 0)
        val txtMs = d(this.txtMs.get(), s?.txtMs ?: 0)
        val txtFiles = d(this.txtFiles.get(), s?.txtFiles ?: 0)
        val htmlMs = d(this.htmlMs.get(), s?.htmlMs ?: 0)
        val pdfMs = d(this.pdfMs.get(), s?.pdfMs ?: 0)
        val dirMs = d(this.dirMs.get(), s?.dirMs ?: 0)
        val textsMs = d(this.textsMs.get(), s?.textsMs ?: 0)
        val datesMs = d(this.datesMs.get(), s?.datesMs ?: 0)
        val slow = slowestMs.get()
        return buildString {
            append("[export] ").append(label)
            append(" fichiers=").append(files)
            append(' ').append(ExportPerf.fmtBytes(bytes))
            append(" total=").append(totalMs).append("ms")
            append(" (").append(ExportPerf.fmtRate(files, totalMs)).append(')')
            append(" | stage=").append(stageMs).append("ms/").append(stageFiles)
            append(' ').append(ExportPerf.fmtBytes(stageBytes))
            append(" | saf=").append(safMs).append("ms/").append(safFiles)
            append(' ').append(ExportPerf.fmtBytes(safBytes))
            if (slow > 0) append(" (max ").append(slow).append("ms ").append(slowestName).append(')')
            append(" | list=").append(listCalls).append(" appels ").append(listMs).append("ms")
            append(" | dir=").append(dirMs).append("ms")
            append(" | texts=").append(textsMs).append("ms")
            append(" | dates=").append(datesMs).append("ms")
            append(" | txt=").append(txtMs).append("ms/").append(txtFiles)
            append(" | html=").append(htmlMs).append("ms")
            append(" | pdf=").append(pdfMs).append("ms")
        }
    }
}
