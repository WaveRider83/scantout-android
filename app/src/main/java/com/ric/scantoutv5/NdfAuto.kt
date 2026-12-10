package com.ric.scantoutv5

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ric.scantoutv5.receipt.DetectionNdf
import com.ric.scantoutv5.receipt.ReceiptClassifier
import com.ric.scantoutv5.receipt.ReceiptParser
import com.ric.scantoutv5.receipt.TicketFiche
import com.ric.scantoutv5.receipt.ticketFromRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File

/** Badge affiché pour une capture : rien, fiche proposée, ou fiche confirmée. */
enum class BadgeNdf { AUCUN, PROPOSITION, FICHE }

/**
 * Chemin NDF **post-capture** (aucune détection live) :
 *
 * 1. OCR forcé — le chemin NDF déclenche son propre OCR quand le texte manque ; il ne dépend
 *    jamais de `Settings.autoAnalyze` (analyseur ML Kit exclusif, rien d'autre).
 * 2. Classification par règles ([ReceiptClassifier], scoring + seuil).
 * 3. Ticket détecté ⇒ fiche pré-remplie générée **en arrière-plan** et stockée comme
 *    [StatutNdf.PROPOSITION] dans [NdfDetectStore] — badge visible, sans intervention.
 * 4. `tickets.json` n'est écrit qu'à **confirmation humaine** ([confirmer], déclenchée à
 *    l'ouverture de la fiche) ; [refuser] n'écrit jamais et supprime une fiche existante.
 *
 * [revision] est une horloge Compose : elle change à chaque mutation pour que les badges de la
 * grille se recalculent sans rechargement manuel.
 */
object NdfAuto {

    /**
     * File des détections post-capture : **thread unique basse priorité**, scope applicatif.
     *
     * Deux garanties mesurées sur le S22 (10/12) :
     * 1. quitter l'écran caméra n'annule plus la détection — avant, elle tournait dans le
     *    `rememberCoroutineScope()` de `CameraScreen` et mourait en
     *    `LeftCompositionCancellationException` après 3–5 s d'OCR : badge/fiche jamais affichés ;
     * 2. un seul OCR NDF à la fois, en priorité basse, pour ne pas affamer l'UI d'un appareil faible
     *    (l'OCR ML Kit forcé coûte 3,4–4,7 s sur S22).
     */
    private val detectExec = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "ndf-detect").apply { priority = Thread.MIN_PRIORITY }
    }
    private val ndfDispatcher = detectExec.asCoroutineDispatcher()
    val detectionScope: CoroutineScope = CoroutineScope(SupervisorJob() + ndfDispatcher)

    /** Horloge UI (badges) — incrémentée à chaque changement d'état NDF. */
    var revision by mutableIntStateOf(0)
        private set

    private fun bump() {
        revision += 1
    }

    // ------------------------------------------------------------------ badges

    /** Badge d'une capture. [texte] = OCR déjà en mémoire ; sinon il est relu du store. */
    fun badge(context: Context, captureName: String, texte: String? = null): BadgeNdf {
        if (TicketsStore.has(context, captureName)) return BadgeNdf.FICHE
        return when (NdfDetectStore.etat(context, captureName)?.statut) {
            StatutNdf.REFUS -> BadgeNdf.AUCUN
            StatutNdf.PROPOSITION -> BadgeNdf.PROPOSITION
            null -> {
                val t = texte ?: OcrSelectionStore.textOf(context, captureName)
                if (estTicket(captureName, t)) BadgeNdf.PROPOSITION else BadgeNdf.AUCUN
            }
        }
    }

    /**
     * Badges d'un lot de captures, en **trois lectures disque** (`tickets.json`,
     * `ndf_detect.json`, OCR) quel que soit le nombre de captures — jamais une lecture par item —
     * et avec le verdict du classifieur **mémorisé** par capture.
     *
     * Coût mesuré sur le S22 (433 captures, `ocr_selection.json` de 65 Ko) : la fonction coûtait
     * ~640–700 ms, dont ~1,4 ms de parse JSON et le reste en `ReceiptClassifier.classer` (qui
     * appelle `ReceiptParser.parse`) — soit ~1,9 ms par capture classée. Le memo ramène ce coût à
     * quasi rien après la première passe.
     *
     * **Ne jamais appeler depuis la composition** : passer par [rememberBadges], qui exécute le
     * calcul sur `Dispatchers.Default`. La fonction reste bloquante (lecture disque).
     */
    fun badges(context: Context, captureNames: Collection<String>, textes: Map<String, String?>? = null): Map<String, BadgeNdf> {
        if (captureNames.isEmpty()) return emptyMap()
        val t0 = android.os.SystemClock.elapsedRealtime()
        val fiches = TicketsStore.load(context)
        val etats = NdfDetectStore.load(context)
        var ocr: Map<String, String?>? = textes
        val out = LinkedHashMap<String, BadgeNdf>()
        for (name in captureNames) {
            out[name] = when {
                fiches.containsKey(name) -> BadgeNdf.FICHE
                etats[name]?.statut == StatutNdf.REFUS -> BadgeNdf.AUCUN
                etats[name]?.statut == StatutNdf.PROPOSITION -> BadgeNdf.PROPOSITION
                else -> {
                    val t = (ocr ?: OcrSelectionStore.allTexts(context).also { ocr = it })[name]
                    if (estTicket(name, t)) BadgeNdf.PROPOSITION else BadgeNdf.AUCUN
                }
            }
        }
        val dt = android.os.SystemClock.elapsedRealtime() - t0
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            // Appel direct depuis la composition : c'est un blocage de frame, jamais acceptable.
            if (dt > 50) android.util.Log.w("ScantoutNdf", "badges ${captureNames.size} captures sur le MAIN thread: ${dt}ms")
        } else if (dt > 50) {
            android.util.Log.d("ScantoutNdf", "badges ${captureNames.size} captures: ${dt}ms (${Thread.currentThread().name})")
        }
        return out
    }

    /**
     * Verdict du classifieur, mémorisé par capture. La clé est le **nom**, mais la valeur garde le
     * texte exact qui a produit le verdict : si l'OCR d'une capture change (re-analyse, rotation,
     * recadrage), l'entrée ne correspond plus et le classifieur est relancé — le memo ne peut donc
     * pas servir un verdict périmé.
     */
    private val classerMemo = object : LinkedHashMap<String, Pair<String, Boolean>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, Boolean>>?) = size > 512
    }

    /** `ReceiptClassifier.classer(texte).estTicket` avec memo (name + texte identique = même verdict). */
    internal fun estTicket(captureName: String, texte: String?): Boolean {
        if (texte.isNullOrBlank()) return false
        synchronized(classerMemo) {
            classerMemo[captureName]?.let { (t, verdict) -> if (t == texte) return verdict }
            val verdict = ReceiptClassifier.classer(texte).estTicket
            classerMemo[captureName] = texte to verdict
            return verdict
        }
    }

    /** Nombre d'entrées en cache (diagnostic/tests). */
    internal fun memoSize(): Int = synchronized(classerMemo) { classerMemo.size }

    /**
     * Badges NDF pour un écran : le calcul (lecture disque + classifieur) tourne sur
     * `Dispatchers.Default`, **jamais** sur le thread principal. La valeur précédente est conservée
     * pendant le recalcul pour éviter que les badges clignotent.
     */
    @Composable
    fun rememberBadges(
        context: Context,
        captureNames: List<String>,
        textes: Map<String, String?>? = null,
        version: Int = 0,
    ): Map<String, BadgeNdf> {
        val appCtx = context.applicationContext
        var etat by remember { mutableStateOf<Map<String, BadgeNdf>>(emptyMap()) }
        // La valeur précédente est conservée pendant le calcul : les badges ne clignotent pas.
        // [revision] fait partie des clés : une détection qui arrive en fond rafraîchit les badges.
        // [version] = horloge de l'appelant (ex. re-analyse OCR) pour forcer un recalcul.
        LaunchedEffect(captureNames, textes, revision, version) {
            etat = withContext(Dispatchers.Default) { NdfAuto.badges(appCtx, captureNames, textes) }
        }
        return etat
    }

    // ------------------------------------------------------------------ détection

    /**
     * Classification seule, sur le texte OCR déjà disponible (utilisée quand l'analyse auto vient
     * de produire ce texte : pas de second OCR).
     */
    suspend fun detecter(context: Context, file: File): EtatNdf? = withContext(ndfDispatcher) {
        ForegroundGate.awaitResume("ndf")
        val texte = OcrSelectionStore.textOf(context, file.name) ?: return@withContext null
        detecterTexte(context, file.name, texte)
    }

    /**
     * Chemin NDF complet : **OCR forcé** si le texte manque (indépendant de `auto_analyze`), puis
     * classification et génération de la fiche proposée en arrière-plan.
     *
     * Pause/reprise : on attend que la priorité utilisateur retombe avant l'OCR, puis **une seconde
     * fois** avant d'écrire la fiche — une capture prise ou ouverte entre-temps reste prioritaire.
     */
    suspend fun analyserCapture(context: Context, file: File): EtatNdf? = withContext(ndfDispatcher) {
        ForegroundGate.awaitResume("ndf")
        val texte = OcrSelectionStore.textOf(context, file.name)
            ?: run {
                if (!ocrCaptureFile(context, file)) return@withContext null
                OcrSelectionStore.textOf(context, file.name)
            }
            ?: return@withContext null
        ForegroundGate.awaitResume("ndf")
        detecterTexte(context, file.name, texte)
    }

    private fun detecterTexte(context: Context, captureName: String, texte: String): EtatNdf? {
        // Fiche déjà confirmée ou détection refusée : rien à faire, aucune proposition ne revient.
        if (TicketsStore.has(context, captureName)) return null
        if (NdfDetectStore.etat(context, captureName)?.statut == StatutNdf.REFUS) return null
        val detection: DetectionNdf = ReceiptClassifier.classer(texte)
        if (!detection.estTicket) return null
        val etat = EtatNdf(
            statut = StatutNdf.PROPOSITION,
            score = detection.score,
            fiche = ticketFromRecord(ReceiptParser.parse(texte)),
        )
        NdfDetectStore.put(context, captureName, etat)
        bump()
        return etat
    }

    /**
     * Bouton manuel « Forcer » : OCR forcé puis fiche proposée, même quand le classifieur n'est pas
     * convaincu (l'utilisateur sait mieux que les règles). Le refus précédent est levé.
     */
    suspend fun forcer(context: Context, file: File): EtatNdf? = withContext(ndfDispatcher) {
        ForegroundGate.awaitResume("ndf")
        if (TicketsStore.has(context, file.name)) return@withContext null
        val texte = OcrSelectionStore.textOf(context, file.name)
            ?: run {
                if (!ocrCaptureFile(context, file)) return@withContext null
                OcrSelectionStore.textOf(context, file.name)
            }
        val detection = ReceiptClassifier.classer(texte)
        val record = texte?.takeIf { it.isNotBlank() }?.let { ReceiptParser.parse(it) }
        val etat = EtatNdf(
            statut = StatutNdf.PROPOSITION,
            score = detection.score,
            fiche = ticketFromRecord(record),
        )
        NdfDetectStore.put(context, file.name, etat)
        bump()
        etat
    }

    /**
     * Confirmation humaine (ouverture de la fiche) : la proposition devient la fiche persistée et
     * l'état de détection disparaît (le badge passe à [BadgeNdf.FICHE] via `tickets.json`).
     */
    fun confirmer(context: Context, captureName: String) {
        val etat = NdfDetectStore.etat(context, captureName) ?: return
        if (etat.statut == StatutNdf.PROPOSITION) {
            etat.fiche?.let { TicketsStore.put(context, captureName, it) }
        }
        NdfDetectStore.remove(context, captureName)
        bump()
    }

    /**
     * Bouton manuel « Annuler / Refuser » : aucune écriture dans `tickets.json` — et suppression
     * de la fiche si elle y était déjà (refuser une détection erronée ne doit rien laisser
     * derrière). La détection ne reproposera plus rien pour cette capture.
     */
    fun refuser(context: Context, captureName: String) {
        TicketsStore.remove(context, captureName)
        NdfDetectStore.put(context, captureName, EtatNdf(StatutNdf.REFUS))
        bump()
    }

    /** Fiche proposée d'une capture, si elle attend une confirmation. */
    fun proposition(context: Context, captureName: String): TicketFiche? =
        NdfDetectStore.etat(context, captureName)
            ?.takeIf { it.statut == StatutNdf.PROPOSITION }
            ?.fiche
}
