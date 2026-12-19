package com.ric.scantoutv5

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Moteur d'export local : UN seul export à la fois, porté par un scope process-wide
 * (`SupervisorJob() + Dispatchers.IO`) et non plus par la composition d'un écran.
 *
 * Conséquence voulue : quitter l'écran Réglages, la fiche d'un groupe ou l'écran captures
 * n'interrompt plus la synchro ; en revenant, l'écran observe [ExportManager.state] et
 * retrouve la progression réelle. L'état est un [StateFlow] unique : plus de
 * `ExportState` volatile ni de `rememberCoroutineScope()` pour lancer un export.
 *
 * Limite assumée (hors périmètre de ce lot) : la mort du process tue l'export — pas de
 * foreground service, pas de journal persistant. La reprise est assurée par l'idempotence :
 * un fichier de même nom et de même taille n'est pas réécrit (voir [shouldSkipWrite]).
 */

/** Cible d'un export : tous les groupes, ou un seul. */
sealed interface ExportTarget {
    data object All : ExportTarget
    data class Group(val id: String) : ExportTarget
}

/**
 * Jeton d'annulation partagé entre le Manager et [ExportOneDrive] : c'est l'UNIQUE mécanisme
 * d'arrêt (le bouton « Arrêter » le pose, l'écriture le consulte entre deux fichiers).
 */
class ExportCancelToken {
    private val cancelled = AtomicBoolean(false)
    val isCancelled: Boolean get() = cancelled.get()
    fun cancel() { cancelled.set(true) }
}

/** État unique de l'export, observé par tous les écrans. */
sealed interface ExportUiState {
    data object Idle : ExportUiState

    data class Running(
        val target: ExportTarget,
        val done: Int,
        val total: Int,
        val label: String,
    ) : ExportUiState {
        /** Progression 0..1 ; 0 quand le total n'est pas encore connu (barre indéterminée). */
        val fraction: Float
            get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
        val known: Boolean get() = total > 0
    }

    data class Done(
        val target: ExportTarget,
        val message: String,
        val written: Int,
        val unchanged: Int,
        val groups: Int,
    ) : ExportUiState

    data class Error(val target: ExportTarget, val message: String) : ExportUiState
}

/** Message à afficher pour un état terminal (null tant que l'export vit ou n'a pas tourné). */
internal fun ExportUiState.terminalMessage(): String? = when (this) {
    is ExportUiState.Done -> message
    is ExportUiState.Error -> message
    else -> null
}

/**
 * Cœur testable en JVM : aucune dépendance Android. Le Manager lui passe le contexte via le
 * bloc d'exécution ; les tests lui passent un bloc factice.
 */
internal class ExportEngine(private val scope: CoroutineScope) {

    private val _state = MutableStateFlow<ExportUiState>(ExportUiState.Idle)
    val state: StateFlow<ExportUiState> = _state.asStateFlow()

    private val lock = Any()
    private var job: Job? = null
    private var token: ExportCancelToken? = null

    /**
     * Lance un export, ou refuse si un autre est déjà en cours (un seul export à la fois).
     *
     * @return true si l'export a démarré, false si un export tourne déjà.
     */
    fun start(
        target: ExportTarget,
        block: suspend (ExportCancelToken, (Int, Int, String) -> Unit) -> ExportOneDrive.Result,
        onFinished: (ExportOneDrive.Result, ExportUiState) -> Unit = { _, _ -> },
    ): Boolean = synchronized(lock) {
        if (job?.isActive == true) return false
        val runToken = ExportCancelToken()
        token = runToken
        _state.value = ExportUiState.Running(target, done = 0, total = 0, label = "Préparation…")
        val started = scope.launch {
            val result = runCatching {
                block(runToken) { done, total, label ->
                    _state.value = ExportUiState.Running(target, done, total, label)
                }
            }.getOrElse { t ->
                ExportOneDrive.Result.Error(t.message ?: "Export interrompu")
            }
            val final: ExportUiState = when (result) {
                is ExportOneDrive.Result.Ok ->
                    ExportUiState.Done(target, exportResultMessage(result), result.filesCopied, result.unchanged, result.groups)
                is ExportOneDrive.Result.Cancelled ->
                    ExportUiState.Done(target, exportResultMessage(result), result.filesCopied, result.unchanged, result.groups)
                else -> ExportUiState.Error(target, exportResultMessage(result))
            }
            _state.value = final
            synchronized(lock) {
                if (token === runToken) token = null
                job = null
            }
            runCatching { onFinished(result, final) }
        }
        job = started
        true
    }

    /** Pose le jeton d'annulation de l'export en cours (sans effet s'il n'y en a pas). */
    fun cancel() {
        synchronized(lock) { token?.cancel() }
        if (_state.value is ExportUiState.Running) {
            _state.value = (_state.value as ExportUiState.Running).copy(label = "Arrêt demandé…")
        }
    }
}

/**
 * Point d'entrée UNIQUE de l'export local. Tous les déclencheurs passent par ici :
 * « Synchroniser tous les groupes » (Réglages › Export local), « Synchroniser ce groupe »
 * (fiche de groupe), le bouton de l'écran captures, et « Synchroniser à l'ouverture ».
 */
object ExportManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine = ExportEngine(scope)

    /** État partagé : les écrans l'observent, ils ne possèdent plus l'export. */
    val state: StateFlow<ExportUiState> = engine.state

    /**
     * Démarre un export. @return false si un export est déjà en cours.
     * [onFinished] est appelé avec le message final (thread de fond) — utile au déclencheur
     * automatique, qui n'a pas d'écran pour l'afficher.
     */
    fun start(
        context: Context,
        target: ExportTarget = ExportTarget.All,
        onFinished: ((String) -> Unit)? = null,
    ): Boolean {
        val ctx = context.applicationContext
        return engine.start(
            target = target,
            block = { cancel, onProgress ->
                when (target) {
                    ExportTarget.All -> ExportOneDrive.exportAllTree(ctx, cancel, onProgress)
                    is ExportTarget.Group -> ExportOneDrive.exportGroupTree(ctx, target.id, cancel, onProgress)
                }
            },
        ) { result, finalState ->
            // Le statut daté n'est mémorisé que si un export a réellement été tenté.
            if (result !is ExportOneDrive.Result.NeedFolder) {
                Settings.setExportLastSync(ctx, finalState.terminalMessage() ?: "")
            }
            // Trace par groupe : l'icône de la fiche ne peut dire « à jour » que sur un export
            // réellement abouti, et sur l'empreinte du contenu écrit.
            if (result is ExportOneDrive.Result.Ok) {
                val groups = runCatching { GroupsStore.list(ctx) }.getOrDefault(emptyList())
                val done = when (target) {
                    is ExportTarget.Group -> groups.filter { it.id == target.id }
                    ExportTarget.All -> groups
                }
                for (g in done) {
                    ExportSyncStore.record(ctx, g.id, ExportSync.fingerprintOf(ctx, g))
                }
            }
            onFinished?.invoke(finalState.terminalMessage().orEmpty())
        }
    }

    /**
     * Publie plusieurs groupes **l'un après l'autre** — le moteur n'accepte qu'un export à la
     * fois, donc une simple boucle d'appels serait refusée. Chaque groupe est publié par le
     * même chemin que l'icône de synchronisation d'une fiche ([ExportTarget.Group]), avec sa
     * trace d'empreinte : rien n'est supprimé, ni en local ni sur le Drive.
     *
     * @return false si un export tourne déjà (aucun groupe n'est alors programmé).
     */
    fun publishGroups(context: Context, groupIds: List<String>, onFinished: ((String) -> Unit)? = null): Boolean {
        if (groupIds.isEmpty()) return false
        if (engine.state.value is ExportUiState.Running) return false
        val ctx = context.applicationContext
        scope.launch {
            val ids = groupIds.distinct()
            var done = 0
            for (id in ids) {
                if (!start(ctx, ExportTarget.Group(id))) break
                val terminal = engine.state.first { it !is ExportUiState.Running }
                if (terminal is ExportUiState.Done) done++ else break
            }
            onFinished?.invoke(
                if (done == ids.size) "Publication terminée : $done groupe(s)"
                else "Publication interrompue : $done/${ids.size} groupe(s)"
            )
        }
        return true
    }

    /** Bouton « Arrêter » : un seul mécanisme, le jeton du moteur. */
    fun stop() = engine.cancel()
}
