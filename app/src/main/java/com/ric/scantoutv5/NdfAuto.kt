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
import com.ric.scantoutv5.receipt.NdfGroupe
import com.ric.scantoutv5.receipt.NdfName
import com.ric.scantoutv5.receipt.ReceiptClassifier
import com.ric.scantoutv5.receipt.ReceiptParser
import com.ric.scantoutv5.receipt.StatutFiche
import com.ric.scantoutv5.receipt.TicketFiche
import com.ric.scantoutv5.receipt.ticketFromRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Badge affiché pour une capture : rien, fiche « en cours » (créée automatiquement, pas encore
 * relue) ou fiche « dispo » (relue/validée).
 */
enum class BadgeNdf { AUCUN, EN_COURS, DISPO }

/**
 * Chemin NDF **post-capture** (aucune détection live) :
 *
 * 1. OCR forcé — le chemin NDF déclenche son propre OCR quand le texte manque ; il ne dépend
 *    jamais de `Settings.autoAnalyze` (analyseur ML Kit exclusif, rien d'autre).
 * 2. Classification par règles ([ReceiptClassifier], scoring + seuil).
 * 3. Ticket détecté ⇒ fiche pré-remplie **écrite immédiatement** dans `tickets.json` avec le
 *    statut [StatutFiche.EN_COURS] (décision Ric 10/12 : plus aucune confirmation préalable).
 * 4. La fiche devient [StatutFiche.DISPO] quand l'utilisateur ferme l'écran fiche
 *    ([marquerDispo]) ; [refuser] la supprime et mémorise le refus pour ne plus la recréer.
 *
 * Le texte OCR n'est **jamais** calculé deux fois : la détection réutilise l'OCR déjà en mémoire
 * (`ocr_selection.json`) ou celui qu'elle vient de produire.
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

    /**
     * Décision de badge, **pure** : aucun disque, aucun Android — testée en JVM.
     *
     * Priorité : la fiche persistée fait foi ; sinon un refus explicite éteint tout badge ; sinon
     * une capture classée « ticket » sans fiche encore écrite s'affiche « en cours » (c'est la
     * fenêtre de ~4 s de l'OCR/détection, puis la fiche prend le relais).
     */
    internal fun badgeDe(ficheStatut: StatutFiche?, refus: Boolean, detecte: Boolean): BadgeNdf = when {
        ficheStatut == StatutFiche.EN_COURS -> BadgeNdf.EN_COURS
        ficheStatut == StatutFiche.DISPO -> BadgeNdf.DISPO
        refus -> BadgeNdf.AUCUN
        detecte -> BadgeNdf.EN_COURS
        else -> BadgeNdf.AUCUN
    }

    /** Badge d'une capture. [texte] = OCR déjà en mémoire ; sinon il est relu du store. */
    fun badge(context: Context, captureName: String, texte: String? = null): BadgeNdf {
        TicketsStore.get(context, captureName)?.let { return badgeDe(it.statut, false, false) }
        val etat = NdfDetectStore.etat(context, captureName)
        val refus = etat?.statut == StatutNdf.REFUS
        // Une PROPOSITION héritée de NDF 4 (avant la création auto) vaut « détecté ».
        val detecte = etat?.statut == StatutNdf.PROPOSITION ||
            (!refus && estTicket(captureName, texte ?: OcrSelectionStore.textOf(context, captureName)))
        return badgeDe(null, refus, detecte)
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
            val fiche = fiches[name]
            val etat = etats[name]
            out[name] = when {
                fiche != null -> badgeDe(fiche.statut, false, false)
                etat?.statut == StatutNdf.REFUS -> BadgeNdf.AUCUN
                etat?.statut == StatutNdf.PROPOSITION -> BadgeNdf.EN_COURS
                else -> {
                    val t = (ocr ?: OcrSelectionStore.allTexts(context).also { ocr = it })[name]
                    if (estTicket(name, t)) BadgeNdf.EN_COURS else BadgeNdf.AUCUN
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
    suspend fun detecter(context: Context, file: File): TicketFiche? = withContext(ndfDispatcher) {
        ForegroundGate.awaitResume("ndf")
        val texte = OcrSelectionStore.textOf(context, file.name) ?: return@withContext null
        detecterTexte(context, file.name, texte)
    }

    /**
     * Chemin NDF complet : **OCR forcé** si le texte manque (indépendant de `auto_analyze`), puis
     * classification et **création automatique** de la fiche (statut « en cours »).
     *
     * Dans un **groupe déclaré NDF** (ou descendant, cf. [GroupsStore.captureEstNdf]) : la fiche
     * est écrite d'office même si le classifieur ne reconnaît pas un ticket (décision Ric
     * 21/12/2026) et la capture est renommée `AAAA-MM-JJ_VILLE` (date du ticket, ville de la
     * fiche, repli lieu). Hors groupe NDF, rien ne change : le classifieur décide.
     *
     * Pause/reprise : on attend que la priorité utilisateur retombe avant l'OCR, puis **une seconde
     * fois** avant d'écrire la fiche — une capture prise ou ouverte entre-temps reste prioritaire.
     */
    suspend fun analyserCapture(context: Context, file: File, backfill: Boolean = false): TicketFiche? = withContext(ndfDispatcher) {
        ForegroundGate.awaitResume("ndf")
        val groupeNdf = GroupsStore.captureEstNdf(context, file.name)
        val texte = OcrSelectionStore.textOf(context, file.name)
            ?: run {
                val ocrOk = ocrCaptureFile(context, file)
                if (!ocrOk && !groupeNdf) return@withContext null
                OcrSelectionStore.textOf(context, file.name)
            }
            ?: if (groupeNdf) "" else return@withContext null
        detecterTexte(context, file.name, texte, forceNdf = groupeNdf, backfill = backfill)
    }

    /**
     * **Rattrapage NDF d'un groupe** : quand un groupe est déclaré NDF (ou qu'on ouvre sa fiche
     * NDF — groupes déjà déclarés avant ce build), ses captures déjà présentes n'avaient
     * jamais suivi le chemin forcé et restaient sans fiche ni nom NDF à vie.
     *
     * Pour chaque capture du **sous-arbre** (groupe + descendants), présente sur disque, sans
     * fiche et non refusée ([NdfGroupe.aRattraper]) : relance [analyserCapture] sur le thread
     * unique de détection (`backfill = true`) ⇒ OCR forcé, fiche `EN_COURS` même si le
     * classifieur ne reconnaît pas un ticket, date du ticket (repli date photo), renommage
     * `AAAA-MM-JJ_VILLE` **des seuls noms automatiques** (un nom choisi à la main reste en
     * proposition dans « Renommage en lot »).
     *
     * Idempotent : une capture avec fiche ou refusée n'est jamais reprise (aucune boucle).
     * Le gate unique `docDetectMode != OFF` reste souverain : OFF = silence total.
     */
    fun surGroupeNdf(context: Context, groupId: String) {
        val appCtx = context.applicationContext
        if (Settings.docDetectMode(appCtx) == Settings.DOC_DETECT_OFF) return
        detectionScope.launch {
            try {
                val groupe = GroupsStore.byId(appCtx, groupId) ?: return@launch
                val pages = (groupe.pages + GroupsStore.subtree(appCtx, groupId).flatMap { it.second.pages })
                    .distinct()
                val dir = CapturesStore.scansDir(appCtx)
                val presentes = pages.filter { File(dir, it).isFile }
                val fiches = TicketsStore.load(appCtx)
                val refuses = NdfDetectStore.load(appCtx)
                    .filterValues { it.statut == StatutNdf.REFUS }
                    .keys
                val aFaire = NdfGroupe.aRattraper(presentes, fiches, refuses)
                android.util.Log.d("ScantoutNdf", "backfill NDF groupe $groupId: ${aFaire.size} capture(s)")
                if (aFaire.isEmpty()) return@launch
                ForegroundGate.awaitResume("ndf")
                val t0 = System.currentTimeMillis()
                BackgroundWork.begin("ndf")
                try {
                    for (nom in aFaire) {
                        val f = File(dir, nom)
                        if (!f.isFile) continue
                        try {
                            analyserCapture(appCtx, f, backfill = true)
                        } catch (e: Exception) {
                            android.util.Log.w("ScantoutNdf", "backfill NDF échoué pour $nom", e)
                        }
                    }
                } finally {
                    BackgroundWork.end("ndf", System.currentTimeMillis() - t0)
                }
            } catch (e: Exception) {
                android.util.Log.w("ScantoutNdf", "backfill NDF échoué pour le groupe $groupId", e)
            }
        }
    }

    /**
     * Créations de captures **hors caméra** (import, dérivé « Nouvelle capture ») : dans un
     * groupe NDF, déclenche le même chemin que la caméra (fiche auto + renommage). Hors groupe
     * NDF, sans effet. Le gate unique `docDetectMode != OFF` reste souverain : OFF = silence total.
     */
    fun surNouvelleCapture(context: Context, file: File) {
        if (Settings.docDetectMode(context) == Settings.DOC_DETECT_OFF) return
        val appCtx = context.applicationContext
        if (!GroupsStore.captureEstNdf(appCtx, file.name)) return
        detectionScope.launch {
            ForegroundGate.awaitResume("ndf")
            val t0 = System.currentTimeMillis()
            BackgroundWork.begin("ndf")
            try {
                analyserCapture(appCtx, file)
            } catch (e: Exception) {
                android.util.Log.w("ScantoutNdf", "détection NDF échouée pour ${file.name}", e)
            } finally {
                BackgroundWork.end("ndf", System.currentTimeMillis() - t0)
            }
        }
    }

    /**
     * Cœur commun : classifie et **écrit la fiche** (statut « en cours ») sans confirmation.
     *
     * La pause utilisateur est vérifiée ici, juste avant l'écriture : c'est le moment où la fiche
     * devient visible (badge + écran Notes de frais), donc celui qui ne doit jamais voler le
     * contrôle à une capture en cours ou à une capture ouverte (exigence Ric 10/12).
     *
     * @param forceNdf capture d'un groupe NDF : fiche écrite même sans ticket reconnu, puis
     *   renommage auto `AAAA-MM-JJ_VILLE` (jamais rétroactif : la fiche existante court-circuite).
     */
    private suspend fun detecterTexte(
        context: Context,
        captureName: String,
        texte: String,
        forceNdf: Boolean = false,
        backfill: Boolean = false,
    ): TicketFiche? {
        // Fiche déjà créée (ou refusée) : on ne réécrit jamais par-dessus le travail de l'utilisateur.
        if (TicketsStore.has(context, captureName)) return null
        if (NdfDetectStore.etat(context, captureName)?.statut == StatutNdf.REFUS) return null
        val detection: DetectionNdf = ReceiptClassifier.classer(texte)
        if (!detection.estTicket && !forceNdf) return null
        ForegroundGate.awaitResume("ndf")
        // Une seule classification + un seul parse pour créer la fiche : l'OCR n'est pas relancé.
        // Date du ticket lue par ReceiptParser.parse même quand le classifieur dit non (groupe
        // NDF) ; repli date de la photo si le ticket n'en porte pas.
        // Réf. externe : n° de WO du rapport d'intervention déposé pour la date de la fiche.
        val base = ticketFromRecord(ReceiptParser.parse(texte))
        val date = base.date ?: datePhoto(context, captureName)
        val fiche = base.copy(
            statut = StatutFiche.EN_COURS,
            refExterne = base.refExterne ?: refAuto(context, date),
            date = date,
        )
        ecrireFiche(context, captureName, fiche)
        if (forceNdf) {
            renommerAuto(context, captureName, texte, fiche, nomsAutoSeuls = backfill)?.let { nouveau ->
                android.util.Log.d("ScantoutNdf", "renommage auto NDF $captureName -> $nouveau")
            }
        }
        return fiche
    }

    /**
     * Renommage auto `AAAA-MM-JJ_VILLE` d'une capture NDF : date du ticket (OCR, repli date photo),
     * ville de la fiche (repli lieu d'en-tête), désambiguïsation `NdfGroupe.nomLibre` contre les
     * noms déjà pris, puis [CaptureRename.rename] (fichier, `scans_opt`, `groups.json`,
     * `tickets.json`, `ocr_selection.json`). Nom déjà au format ou date+lieu introuvables ⇒
     * aucun renommage.
     */
    private fun renommerAuto(
        context: Context,
        captureName: String,
        texte: String,
        fiche: TicketFiche,
        nomsAutoSeuls: Boolean = false,
    ): String? {
        if (NdfName.estNomNdf(captureName)) return null
        // Rattrapage : jamais de renommage automatique d'un nom choisi à la main.
        if (nomsAutoSeuls && !AutoRename.estNomAuto(captureName)) return null
        val dir = CapturesStore.scansDir(context)
        val file = File(dir, captureName)
        if (!file.isFile) return null
        val base = NdfName.proposer(texte, datePhoto(context, captureName), fiche.ville) ?: return null
        val groups = GroupsStore.list(context)
        val pris = (dir.list()?.toSet().orEmpty() + groups.flatMap { it.pages })
            .map { NdfGroupe.baseDe(it) }.toSet()
        val nom = NdfGroupe.nomLibre(base, pris)
        val target = CaptureRename.rename(context, file, nom) ?: return null
        bump()
        return target.name
    }

    /**
     * Création de la fiche + nettoyage : la fiche remplace l'éventuelle détection en attente
     * (`ndf_detect.json`), qui n'a plus de raison d'être.
     */
    private fun ecrireFiche(context: Context, captureName: String, fiche: TicketFiche) {
        TicketsStore.put(context, captureName, fiche)
        if (NdfDetectStore.etat(context, captureName)?.statut == StatutNdf.PROPOSITION) {
            NdfDetectStore.remove(context, captureName)
        }
        bump()
    }

    /**
     * Fermeture de l'écran fiche = contrôle humain : « en cours » → « dispo ». Ne crée jamais de
     * fiche (aucune écriture si la capture n'en a pas) et lève une détection héritée de NDF 4.
     */
    fun marquerDispo(context: Context, captureName: String): Boolean {
        val ok = TicketsStore.marquerDispo(context, captureName)
        if (NdfDetectStore.etat(context, captureName)?.statut == StatutNdf.PROPOSITION) {
            NdfDetectStore.remove(context, captureName)
        }
        if (ok) bump()
        return ok
    }

    /**
     * Refus / suppression manuelle : la fiche sort de `tickets.json` (elle ne compte plus dans les
     * totaux ni dans les exports) et la détection ne la recréera plus pour cette capture.
     */
    fun refuser(context: Context, captureName: String) {
        TicketsStore.remove(context, captureName)
        NdfDetectStore.put(context, captureName, EtatNdf(StatutNdf.REFUS))
        bump()
    }

    /** Fiche d'une capture (quel que soit son statut), si elle existe. */
    fun fiche(context: Context, captureName: String): TicketFiche? = TicketsStore.get(context, captureName)

    /** N° de WO du rapport d'intervention déposé pour cette date (unique), sinon null. */
    fun refAuto(context: Context, date: java.time.LocalDate?): String? =
        WoStore.refUnique(WoStore.load(context), date)

    /** Date de la photo d'une capture (repli quand le ticket n'a pas de date lisible). */
    fun datePhoto(context: Context, captureName: String): java.time.LocalDate? = runCatching {
        val f = File(CapturesStore.scansDir(context), captureName)
        java.time.Instant.ofEpochMilli(CapturesStore.photoTime(f))
            .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    }.getOrNull()

    /**
     * Déclaration manuelle (« Justificatif NDF » coché dans la fiche capture) quand la détection
     * auto n'a rien vu : crée la fiche préremplie depuis l'OCR (date de la photo en repli), statut
     * « dispo » — une fiche créée à la main est validée. Lève un éventuel refus. Ne réécrit jamais
     * une fiche existante. À appeler hors thread principal.
     */
    fun declarer(context: Context, captureName: String, texte: String? = null): TicketFiche? {
        TicketsStore.get(context, captureName)?.let { return it }
        val t = texte?.takeIf { it.isNotBlank() } ?: OcrSelectionStore.textOf(context, captureName)
        val base = ticketFromRecord(t?.let { ReceiptParser.parse(it) })
        val date = base.date ?: datePhoto(context, captureName)
        val fiche = base.copy(
            statut = StatutFiche.DISPO,
            refExterne = base.refExterne ?: refAuto(context, date),
            date = date,
        )
        TicketsStore.put(context, captureName, fiche)
        NdfDetectStore.remove(context, captureName)
        bump()
        return fiche
    }

    /**
     * Migration unique NDF 4 → création automatique : les détections `PROPOSITION` encore en
     * attente de confirmation deviennent des fiches « en cours ». Idempotent (une détection
     * migrée est supprimée de `ndf_detect.json`). La détection NDF est toujours automatique.
     */
    fun migrerPropositions(context: Context) {
        val legacy = NdfDetectStore.load(context).filterValues { it.statut == StatutNdf.PROPOSITION }
        if (legacy.isEmpty()) return
        val existantes = TicketsStore.load(context)
        val aEcrire = LinkedHashMap<String, TicketFiche>()
        legacy.forEach { (name, etat) ->
            val f = etat.fiche ?: return@forEach
            if (!existantes.containsKey(name)) aEcrire[name] = f.copy(statut = StatutFiche.EN_COURS)
        }
        if (aEcrire.isNotEmpty()) {
            TicketsStore.putAll(context, aEcrire)
            bump()
            android.util.Log.i("ScantoutNdf", "migration NDF 4 → fiches « en cours » : ${aEcrire.size}")
        }
        legacy.keys.forEach { NdfDetectStore.remove(context, it) }
    }
}
