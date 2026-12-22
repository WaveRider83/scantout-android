package com.ric.scantoutv5

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ric.scantoutv5.receipt.Categorie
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
import java.time.LocalDate
import java.time.LocalTime

/**
 * Badge affiché pour une capture : rien, fiche « en cours » (créée automatiquement, pas encore
 * relue) ou fiche « dispo » (relue/validée).
 */
enum class BadgeNdf { AUCUN, EN_COURS, DISPO }

/** Résultat d'une actualisation intelligente NDF : captures analysées et renommages effectués. */
data class ResultatActualisationNdf(
    /** Nombre de captures retenues par la sélection (analyse + renommage). */
    val analysees: Int,
    /** Ancien nom → nouveau nom pour les captures réellement renommées. */
    val renommes: Map<String, String>,
)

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

    /** Fiche créée et nom final (renommé ou non) d'un passage de détection. */
    private data class ResultatNdf(val fiche: TicketFiche, val nom: String)

    /**
     * Classification seule, sur le texte OCR déjà disponible (utilisée quand l'analyse auto vient
     * de produire ce texte : pas de second OCR).
     */
    suspend fun detecter(context: Context, file: File): TicketFiche? = withContext(ndfDispatcher) {
        ForegroundGate.awaitResume("ndf")
        val texte = OcrSelectionStore.textOf(context, file.name) ?: return@withContext null
        detecterTexte(context, file.name, texte)?.fiche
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
    suspend fun analyserCapture(context: Context, file: File, backfill: Boolean = false): TicketFiche? =
        withContext(ndfDispatcher) { analyserCapture0(context, file, backfill)?.fiche }

    private suspend fun analyserCapture0(context: Context, file: File, backfill: Boolean): ResultatNdf? {
        ForegroundGate.awaitResume("ndf")
        val groupeNdf = GroupsStore.captureEstNdf(context, file.name)
        val texte = OcrSelectionStore.textOf(context, file.name)
            ?: run {
                // Ne relancer l'OCR que si la capture n'a jamais été analysée : une capture dont
                // l'utilisateur a tout désélectionné (texte vide validé, trace `#ocr`) reste
                // telle quelle — l'analyse automatique ne re-sélectionne jamais ses zones.
                val ocrOk = if (OcrSelectionStore.estAnalysee(context, file.name)) false
                            else ocrCaptureFile(context, file)
                if (!ocrOk && !groupeNdf) return null
                OcrSelectionStore.textOf(context, file.name)
            }
            ?: if (groupeNdf) "" else return null
        return detecterTexte(context, file.name, texte, forceNdf = groupeNdf, backfill = backfill)
    }

    /**
     * Captures d'un groupe NDF à mettre à jour par l'actualisation intelligente : sans fiche et
     * non refusée, ou avec fiche dont le nom est encore **automatique** et hors format
     * `AAAA-MM-JJ_VILLE`. Un nom choisi à la main n'est jamais repris. Pure (testable en JVM).
     */
    internal fun aActualiser(
        pages: Collection<String>,
        fiches: Map<String, TicketFiche>,
        refuses: Set<String>,
    ): List<String> = pages.filter { nom ->
        !refuses.contains(nom) && when {
            !fiches.containsKey(nom) -> true
            NdfName.estNomNdf(nom) -> false
            else -> AutoRename.estNomAuto(nom)
        }
    }.distinct()

    /**
     * Vérification NDF d'UNE capture (partage HTML + actualisation intelligente) :
     * - refusée ⇒ rien ;
     * - sans fiche ⇒ fiche `EN_COURS` (OCR forcé, date du ticket sinon date photo, refAuto) et
     *   renommage auto si le nom est automatique ;
     * - avec fiche, nom hors format et automatique ⇒ renommage `AAAA-MM-JJ_VILLE` depuis
     *   [NdfName.proposer] (OCR relu seulement s'il manque) ;
     * - nom manuel ⇒ jamais renommé.
     * Action **explicite** (partage HTML, bouton d'analyse, actualisation) : elle n'est jamais
     * gatée par `docDetectMode` — seul le chemin automatique post-capture ([surNouvelleCapture])
     * respecte OFF, et encore pas dans un groupe NDF (la coche NDF vaut analyse demandée).
     * Retourne le nom final de la capture. Suspend, sur le thread unique de détection.
     */
    suspend fun verifierCaptureNdf(context: Context, captureName: String): String = withContext(ndfDispatcher) {
        ForegroundGate.awaitResume("ndf")
        if (NdfDetectStore.etat(context, captureName)?.statut == StatutNdf.REFUS) return@withContext captureName
        val fiche = TicketsStore.get(context, captureName)
        if (fiche == null) {
            val f = File(CapturesStore.scansDir(context), captureName)
            if (!f.isFile) return@withContext captureName
            val r = analyserCapture0(context, f, backfill = true) ?: return@withContext captureName
            // Nom déjà au format NDF mais daté d'une mauvaise lecture : réalignement explicite.
            return@withContext if (NdfName.estNomNdf(r.nom)) realignerNomNdf(context, r.nom, r.fiche) else r.nom
        }
        // Nom déjà au format NDF : seulement réaligné s'il porte une date/lieu mal lus (idempotent).
        if (NdfName.estNomNdf(captureName)) return@withContext realignerNomNdf(context, captureName, fiche)
        if (!AutoRename.estNomAuto(captureName)) return@withContext captureName
        val texte = OcrSelectionStore.textOf(context, captureName) ?: run {
            val f = File(CapturesStore.scansDir(context), captureName)
            if (!f.isFile) return@withContext captureName
            // Capture déjà analysée (sélection vide validée) : aucun OCR forcé, choix conservé.
            if (!OcrSelectionStore.estAnalysee(context, captureName)) ocrCaptureFile(context, f)
            OcrSelectionStore.textOf(context, captureName)
        }
        renommerAuto(context, captureName, texte.orEmpty(), fiche, nomsAutoSeuls = true) ?: captureName
    }

    /**
     * **Actualisation intelligente d'un groupe NDF** (sous-arbre : groupe + descendants), même
     * chemin que le rattrapage sur le thread unique de détection, mais complet :
     * - capture sans fiche non refusée ⇒ OCR si besoin, fiche `EN_COURS` (forceNdf), date du
     *   ticket sinon date photo, refAuto, renommage des seuls noms auto ;
     * - capture avec fiche, nom auto hors format ⇒ renommage `AAAA-MM-JJ_VILLE` (pas de nouvel
     *   OCR si le texte existe) ;
     * - nom manuel jamais renommé, capture refusée jamais reprise.
     * Idempotent. Action explicite (bouton, partage HTML, dialogue d'actualisation) : jamais
     * gatée par `docDetectMode` — OFF ne coupe que l'analyse automatique post-capture.
     *
     * @param realigner vrai **uniquement sur action explicite** (bouton Analyser, partage HTML) :
     *   un nom déjà au format NDF mais daté d'une mauvaise lecture OCR est réaligné et sa fiche
     *   mise à jour depuis l'OCR ([realignerNomNdf]). L'ouverture de l'écran ne réaligne pas.
     * Retourne le nombre de captures analysées et les renommages effectués.
     */
    suspend fun actualiserGroupe(
        context: Context,
        groupId: String,
        realigner: Boolean = false,
        onProgress: ((Int, Int, String) -> Unit)? = null,
    ): ResultatActualisationNdf = withContext(ndfDispatcher) {
        val appCtx = context.applicationContext
        val groupe = GroupsStore.byId(appCtx, groupId)
            ?: return@withContext ResultatActualisationNdf(0, emptyMap())
        val pages = (groupe.pages + GroupsStore.subtree(appCtx, groupId).flatMap { it.second.pages })
            .distinct()
        val dir = CapturesStore.scansDir(appCtx)
        val presentes = pages.filter { File(dir, it).isFile }
        val fiches = TicketsStore.load(appCtx)
        val refuses = NdfDetectStore.load(appCtx)
            .filterValues { it.statut == StatutNdf.REFUS }
            .keys
        val aFaireBase = aActualiser(presentes, fiches, refuses)
        val aRealigner = if (realigner) {
            val textes = OcrSelectionStore.allTexts(appCtx)
            val dates = presentes.associateWith { datePhotoFichier(File(dir, it)) }
            aRealigner(presentes, fiches, textes, dates) - aFaireBase.toSet()
        } else emptyList()
        val aFaire = aFaireBase + aRealigner
        if (aFaire.isEmpty()) {
            android.util.Log.d("ScantoutNdf", "actualisation NDF groupe $groupId: 0 capture(s), 0 renommée(s)")
            return@withContext ResultatActualisationNdf(0, emptyMap())
        }
        ForegroundGate.awaitResume("ndf")
        val t0 = System.currentTimeMillis()
        BackgroundWork.begin("ndf")
        val renommes = LinkedHashMap<String, String>()
        try {
            for ((i, nom) in aFaire.withIndex()) {
                onProgress?.invoke(i, aFaire.size, nom)
                if (!File(dir, nom).isFile) continue
                try {
                    val nouveau = verifierCaptureNdf(appCtx, nom)
                    if (nouveau != nom) renommes[nom] = nouveau
                } catch (e: Exception) {
                    android.util.Log.w("ScantoutNdf", "actualisation NDF échouée pour $nom", e)
                }
            }
            onProgress?.invoke(aFaire.size, aFaire.size, "")
        } finally {
            BackgroundWork.end("ndf", System.currentTimeMillis() - t0)
        }
        android.util.Log.d(
            "ScantoutNdf",
            "actualisation NDF groupe $groupId: ${aFaire.size} capture(s), ${renommes.size} renommée(s)",
        )
        ResultatActualisationNdf(aFaire.size, renommes)
    }

    /**
     * Lance l'actualisation intelligente d'un groupe en arrière-plan (thread unique de
     * détection). Action explicite : fonctionne quel que soit `docDetectMode`, y compris OFF.
     */
    fun actualiserGroupeNdf(context: Context, groupId: String) {
        val appCtx = context.applicationContext
        detectionScope.launch {
            try {
                actualiserGroupe(appCtx, groupId)
            } catch (e: Exception) {
                android.util.Log.w("ScantoutNdf", "actualisation NDF échouée pour le groupe $groupId", e)
            }
        }
    }

    /**
     * Variante UI de [actualiserGroupeNdf] : progression ([ShareProgress]), toast final
     * « N capture(s) analysée(s), M renommée(s) » et rappel [onTermine] sur le thread principal
     * (l'écran se recharge alors via `reload`/`revision`). Action explicite, jamais gatée OFF.
     */
    fun lancerActualisationGroupe(
        context: Context,
        groupId: String,
        onTermine: ((ResultatActualisationNdf?) -> Unit)? = null,
    ) {
        val appCtx = context.applicationContext
        detectionScope.launch {
            ShareProgress.start("Actualisation NDF…", 0)
            var res: ResultatActualisationNdf? = null
            try {
                res = actualiserGroupe(appCtx, groupId, realigner = true) { d, total, nom ->
                    ShareProgress.update(
                        d,
                        if (nom.isNotBlank()) "Analyse NDF : $nom" else "Actualisation NDF",
                        total,
                    )
                }
                AppToast.post("${res.analysees} capture(s) analysée(s), ${res.renommes.size} renommée(s)")
            } catch (e: Exception) {
                android.util.Log.w("ScantoutNdf", "actualisation NDF échouée pour le groupe $groupId", e)
                AppToast.post("Actualisation NDF impossible")
            } finally {
                ShareProgress.stop()
                if (onTermine != null) {
                    android.os.Handler(android.os.Looper.getMainLooper()).post { onTermine(res) }
                }
            }
        }
    }

    /**
     * Règle du gate `docDetectMode` : OFF coupe uniquement l'analyse **automatique** post-capture
     * ([surNouvelleCapture]) — sauf pour une capture d'un **groupe NDF** (déclaré ou hérité) :
     * la coche NDF vaut demande explicite d'analyse, y compris à OFF (décision Ric 21/12/2026).
     * Les actions explicites de l'utilisateur (bouton d'analyse, partage HTML, actualisation) ne
     * passent jamais par ce gate. Pure, testable en JVM.
     */
    internal fun analyseAutoAutorisee(estNdf: Boolean, docDetectMode: Int): Boolean =
        estNdf || docDetectMode != Settings.DOC_DETECT_OFF

    /** Variante hors groupe NDF (compatibilité) : OFF coupe l'analyse automatique. */
    internal fun analyseAutoAutorisee(docDetectMode: Int): Boolean =
        analyseAutoAutorisee(false, docDetectMode)

    /**
     * Captures de [noms] qui appartiennent à un groupe NDF (déclaré ou hérité) : sélection de la
     * vérification NDF au partage HTML. Pure (aucun Context), jamais gatée par `docDetectMode`.
     */
    internal fun nomsNdf(groupes: List<CaptureGroup>, noms: Collection<String>): List<String> =
        noms.distinct().filter { nom -> groupes.any { nom in it.pages && GroupsStore.estNdf(groupes, it.id) } }

    /**
     * Ancien nom du rattrapage (ouverture de la fiche NDF du groupe, compatibilité) : délègue à
     * l'actualisation intelligente, même travail idempotent.
     */
    fun surGroupeNdf(context: Context, groupId: String) = actualiserGroupeNdf(context, groupId)

    /** Groupes NDF (déclaré ou hérité) parmi [groupIds]. Lecture pure de `groups.json`. */
    fun groupesNdf(context: Context, groupIds: Collection<String>): List<String> {
        val groups = GroupsStore.list(context)
        return groupIds.filter { GroupsStore.estNdf(groups, it) }.distinct()
    }

    /**
     * Captures qui seraient mises à jour par l'actualisation intelligente de la sélection :
     * [files] = captures sélectionnées (ou vide pour raisonner sur le sous-arbre des groupes
     * [groupIds]), limitées aux groupes NDF. Lecture disque : hors thread principal.
     */
    fun capturesAActualiser(
        context: Context,
        files: Collection<String>,
        groupIds: Collection<String>,
    ): List<String> {
        // Action explicite (dialogue de partage) : pas de gate OFF — OFF ne coupe que
        // l'analyse automatique post-capture (surNouvelleCapture).
        val groups = GroupsStore.list(context)
        if (groups.isEmpty()) return emptyList()
        val ndfGroupIds = groups.filter { GroupsStore.estNdf(groups, it.id) }.map { it.id }.toSet()
        val noms = LinkedHashSet<String>()
        if (files.isNotEmpty()) {
            val dansNdf = groups.filter { it.id in ndfGroupIds }.flatMap { it.pages }.toSet()
            files.filter { it in dansNdf }.forEach { noms.add(it) }
        } else {
            val byId = groups.associateBy { it.id }
            fun addSubtree(id: String, seen: MutableSet<String>) {
                if (!seen.add(id)) return
                val g = byId[id] ?: return
                if (GroupsStore.estNdf(groups, g.id)) noms.addAll(g.pages)
                groups.filter { it.parentId == id }.forEach { addSubtree(it.id, seen) }
            }
            groupIds.filter { it in ndfGroupIds }.forEach { addSubtree(it, HashSet()) }
        }
        if (noms.isEmpty()) return emptyList()
        val dir = CapturesStore.scansDir(context)
        val presentes = noms.filter { File(dir, it).isFile }
        if (presentes.isEmpty()) return emptyList()
        val fiches = TicketsStore.load(context)
        val refuses = NdfDetectStore.load(context)
            .filterValues { it.statut == StatutNdf.REFUS }
            .keys
        return aActualiser(presentes, fiches, refuses)
    }

    /**
     * Captures d'un groupe NDF dont le nom est **déjà au format NDF** mais porte une date ou un
     * lieu mal lus par l'OCR : réalignement proposé sur action explicite seulement. Pure, aucun
     * accès disque (les textes et dates photo sont fournis par l'appelant).
     */
    internal fun aRealigner(
        pages: Collection<String>,
        fiches: Map<String, TicketFiche>,
        textes: Map<String, String?>,
        datesPhoto: Map<String, java.time.LocalDate?>,
    ): List<String> = pages.distinct().filter { nom ->
        val fiche = fiches[nom] ?: return@filter false
        NdfName.estNomNdf(nom) &&
            NdfName.propositionCorrigee(nom, textes[nom], datesPhoto[nom], fiche.ville) != null
    }

    /**
     * Capture qui vient d'être ajoutée à un groupe (photo caméra, import, dépôt/glisser,
     * déplacement, dérivé « Nouvelle capture ») : **toute** capture d'un groupe NDF (déclaré ou
     * hérité) est analysée (OCR si besoin, fiche `EN_COURS`, renommage auto `AAAA-MM-JJ_VILLE`)
     * quel que soit `docDetectMode`, y compris OFF (décision Ric 21/12/2026 : la coche NDF vaut
     * demande explicite d'analyse). Hors groupe NDF, sans effet.
     *
     * Déclencheur **unique** des ajouts : [GroupsStore.addPage] l'appelle après avoir persisté
     * la page (donc [GroupsStore.addPages] et tous les chemins d'ajout UI). Asynchrone (file
     * `detectionScope`, thread unique basse priorité) : l'appelant n'est jamais bloqué.
     * Idempotent : une fiche existante ou un refus (`REFUS`) court-circuite l'analyse.
     */
    fun surAjoutDansGroupe(context: Context, groupId: String, fileName: String) {
        val appCtx = context.applicationContext
        if (!GroupsStore.estNdf(appCtx, groupId)) return
        if (!analyseAutoAutorisee(true, Settings.docDetectMode(appCtx))) return
        lancerAjoutNdf(appCtx, groupId, File(CapturesStore.scansDir(appCtx), fileName))
    }

    /**
     * Ancien point d'entrée (capture déjà liée à un groupe NDF) : résout le groupe NDF de la
     * capture puis délègue à [surAjoutDansGroupe]. Hors groupe NDF, sans effet.
     */
    fun surNouvelleCapture(context: Context, file: File) {
        val appCtx = context.applicationContext
        val groups = GroupsStore.list(appCtx)
        val groupe = groups.firstOrNull { file.name in it.pages && GroupsStore.estNdf(groups, it.id) } ?: return
        surAjoutDansGroupe(appCtx, groupe.id, file.name)
    }

    /** File de détection d'un ajout NDF : analyse + renommage, log `capture ajoutée au groupe NDF`. */
    private fun lancerAjoutNdf(appCtx: Context, groupId: String, file: File) {
        detectionScope.launch {
            ForegroundGate.awaitResume("ndf")
            val t0 = System.currentTimeMillis()
            BackgroundWork.begin("ndf")
            try {
                // Re-vérification dans le job : si la capture a quitté le groupe NDF (ou été
                // renommée par AutoRename) entre l'ajout et la reprise, on ne crée rien.
                if (!file.isFile) return@launch
                if (!GroupsStore.captureEstNdf(appCtx, file.name)) return@launch
                val r = analyserCapture0(appCtx, file, backfill = false)
                android.util.Log.d(
                    "ScantoutNdf",
                    "capture ajoutée au groupe NDF $groupId: ${file.name} -> ${r?.nom ?: file.name}",
                )
            } catch (e: Exception) {
                android.util.Log.w("ScantoutNdf", "détection NDF échouée pour ${file.name}", e)
            } finally {
                BackgroundWork.end("ndf", System.currentTimeMillis() - t0)
            }
        }
    }

    /**
     * Décision pure du chemin NDF pour une capture (testable en JVM, aucune I/O) :
     * - `null` si la capture a déjà une fiche, est refusée (`REFUS`), ou (hors groupe NDF) n'est
     *   pas classée « ticket » par [ReceiptClassifier] ;
     * - sinon la fiche à écrire, statut [StatutFiche.EN_COURS], date du ticket sinon [datePhoto],
     *   `refAuto` si la fiche n'a pas déjà une référence externe ;
     * - dans un groupe NDF : nom automatique `AAAA-MM-JJ_VILLE` ([nomAutoNdf]) calculé sur la
     *   ville de la fiche (repli lieu), désambiguïsé contre [nomsPris]. Le nom manuel n'est
     *   préservé que pour un rattrapage ([nomsAutoSeuls] = true).
     */
    internal data class PlanNdf(val fiche: TicketFiche, val nomBase: String?)

    internal fun planNdf(
        captureName: String,
        texte: String,
        datePhoto: LocalDate?,
        estNdf: Boolean,
        ficheExistante: Boolean,
        refuse: Boolean,
        refAuto: (LocalDate?, LocalTime?) -> String?,
        nomsPris: Set<String> = emptySet(),
        nomsAutoSeuls: Boolean = false,
    ): PlanNdf? {
        if (ficheExistante || refuse) return null
        val detection: DetectionNdf = ReceiptClassifier.classer(texte)
        if (!detection.estTicket && !estNdf) return null
        // Une seule classification + un seul parse pour créer la fiche : l'OCR n'est pas relancé.
        // Date du ticket lue par ReceiptParser.parse même quand le classifieur dit non (groupe
        // NDF) ; repli date de la photo si le ticket n'en porte pas.
        // Réf. externe : n° de WO du rapport d'intervention déposé pour la date de la fiche.
        val base = ticketFromRecord(ReceiptParser.parse(texte))
        val date = base.date ?: datePhoto
        val fiche = base.copy(
            statut = StatutFiche.EN_COURS,
            refExterne = base.refExterne ?: refAuto(date, base.heure),
            date = date,
        )
        val nomBase = if (estNdf) {
            nomAutoNdf(captureName, texte, datePhoto, fiche.ville, nomsPris, nomsAutoSeuls)
        } else null
        return PlanNdf(fiche, nomBase)
    }

    /**
     * Base du nom automatique `AAAA-MM-JJ_VILLE` d'une capture NDF, ou `null` si aucun renommage
     * ne doit avoir lieu : nom déjà au format, nom manuel protégé par [nomsAutoSeuls] (rattrapage
     * seulement — une nouvelle capture est toujours renommée), ou date/lieu illisibles.
     * Pure (aucun Context), testable en JVM.
     */
    internal fun nomAutoNdf(
        captureName: String,
        texte: String,
        datePhoto: LocalDate?,
        ville: String?,
        nomsPris: Set<String>,
        nomsAutoSeuls: Boolean,
    ): String? {
        if (NdfName.estNomNdf(captureName)) return null
        if (nomsAutoSeuls && !AutoRename.estNomAuto(captureName)) return null
        val base = NdfName.proposer(texte, datePhoto, ville) ?: return null
        return NdfGroupe.nomLibre(base, nomsPris)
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
    ): ResultatNdf? {
        val dir = CapturesStore.scansDir(context)
        val plan = planNdf(
            captureName = captureName,
            texte = texte,
            datePhoto = datePhoto(context, captureName),
            estNdf = forceNdf,
            ficheExistante = TicketsStore.has(context, captureName),
            refuse = NdfDetectStore.etat(context, captureName)?.statut == StatutNdf.REFUS,
            refAuto = { date, heure -> refAuto(context, date, heure) },
            nomsPris = if (forceNdf) nomsPris(context, dir) else emptySet(),
            nomsAutoSeuls = backfill,
        ) ?: return null
        ForegroundGate.awaitResume("ndf")
        ecrireFiche(context, captureName, plan.fiche)
        var nom = captureName
        val base = plan.nomBase
        if (base != null) {
            val file = File(dir, captureName)
            if (file.isFile) {
                CaptureRename.rename(context, file, base)?.let { target ->
                    bump()
                    android.util.Log.d("ScantoutNdf", "renommage auto NDF $captureName -> ${target.name}")
                    nom = target.name
                }
            }
        }
        return ResultatNdf(plan.fiche, nom)
    }

    /**
     * Réalignement d'un couple nom NDF `AAAA-MM-JJ_LIEU` + fiche dont la date (ou le lieu) vient
     * d'une mauvaise lecture OCR : la proposition corrigée ([NdfName.propositionCorrigee]) gagne,
     * le fichier est renommé via [CaptureRename.rename] (propagation des stores), puis la fiche
     * est réécrite depuis l'OCR (date, heure, lieu, ville, type, ttc). Idempotent : un nom déjà
     * juste n'est jamais touché ; un nom hors format manuel n'arrive jamais ici.
     */
    private fun realignerNomNdf(context: Context, captureName: String, fiche: TicketFiche): String {
        val texte = OcrSelectionStore.textOf(context, captureName)?.takeIf { it.isNotBlank() }
            ?: return captureName
        val dir = CapturesStore.scansDir(context)
        val file = File(dir, captureName)
        if (!file.isFile) return captureName
        val base = NdfName.propositionCorrigee(captureName, texte, datePhotoFichier(file), fiche.ville)
            ?: return captureName
        val nom = NdfGroupe.nomLibre(base, nomsPris(context, dir))
        val target = CaptureRename.rename(context, file, nom) ?: return captureName
        val r = ReceiptParser.parse(texte)
        val corrigee = fiche.copy(
            date = r.date ?: fiche.date,
            heure = r.heure ?: fiche.heure,
            lieu = r.lieu ?: fiche.lieu,
            ville = r.ville ?: fiche.ville,
            type = r.type.takeIf { it.isNotBlank() && r.categorie != Categorie.A_CLASSER } ?: fiche.type,
            ttc = r.montantTtc ?: fiche.ttc,
        )
        TicketsStore.put(context, target.name, corrigee)
        bump()
        android.util.Log.d("ScantoutNdf", "réalignement NDF $captureName -> ${target.name}")
        return target.name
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
        val dir = CapturesStore.scansDir(context)
        val file = File(dir, captureName)
        if (!file.isFile) return null
        // Rattrapage : jamais de renommage automatique d'un nom choisi à la main.
        val base = nomAutoNdf(
            captureName,
            texte,
            datePhoto(context, captureName),
            fiche.ville,
            nomsPris(context, dir),
            nomsAutoSeuls,
        ) ?: return null
        val target = CaptureRename.rename(context, file, base) ?: return null
        bump()
        return target.name
    }

    /** Bases de noms déjà occupées dans `scans/` et les groupes : désambiguïsation `_2`, `_3`… */
    private fun nomsPris(context: Context, dir: File): Set<String> {
        val groups = GroupsStore.list(context)
        return (dir.list()?.toSet().orEmpty() + groups.flatMap { it.pages })
            .map { NdfGroupe.baseDe(it) }.toSet()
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

    /** N° WO du rapport d'intervention le plus proche de la date (et de l'heure) du ticket. */
    fun refAuto(context: Context, date: java.time.LocalDate?, heure: java.time.LocalTime? = null): String? =
        WoStore.choisirPourFiche(WoStore.load(context), date, heure)?.wo

    /** Date de la photo d'une capture (repli quand le ticket n'a pas de date lisible). */
    fun datePhoto(context: Context, captureName: String): java.time.LocalDate? =
        datePhotoFichier(File(CapturesStore.scansDir(context), captureName))

    private fun datePhotoFichier(f: File): java.time.LocalDate? = runCatching {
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
            refExterne = base.refExterne ?: refAuto(context, date, base.heure),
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
