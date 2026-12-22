package com.ric.scantoutv5

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * État de synchronisation d'un groupe, tel que l'icône de sa fiche le montre.
 *
 * Aucune décision ici ne dépend d'Android : [ExportSync] est testable en JVM, [ExportSyncStore]
 * ne fait que lire/écrire la trace persistée.
 */
enum class SyncState {
    /** Aucune trace : le groupe n'a jamais été exporté, ou a été re-créé depuis. */
    JAMAIS,

    /** Dernière export réussi, et le contenu n'a pas bougé depuis. */
    A_JOUR,

    /** Exporté un jour, mais une capture, une note ou le nom a changé depuis. */
    MODIFIE,

    /** Un export est en cours (ce groupe, ou tous les groupes). */
    EN_COURS,

    /** La dernière tentative d'export a échoué. */
    ECHEC,
}

/** Métadonnées d'une capture nécessaires à l'empreinte : nom, taille, date de modification. */
data class CaptureMeta(val name: String, val size: Long, val modifiedMs: Long)

/** Trace persistée d'une synchronisation réussie : quand, et sur quel contenu. */
data class SyncTrace(val timestampMs: Long, val fingerprint: String)

object ExportSync {

    /**
     * Empreinte du contenu exportable d'un groupe : son nom, ses notes, chaque capture triée
     * par nom avec sa taille et sa date de modification, et — s'il existe — le rapport WOFR
     * rattaché ([wo], n° WO).
     *
     * Pourquoi ces champs : ce sont exactement ceux qui changent ce qui est écrit dans le dossier
     * de destination. Un fichier remplacé (même nom) change de mtime, donc l'empreinte change ;
     * renommer le groupe change son dossier, donc l'empreinte change aussi. Le rapport WOFR est
     * un PDF déposé dans ce dossier : le rattacher, en changer ou le retirer change ce qui sera
     * écrit même quand ni capture ni note ne bougent. Aucune date n'est inventée : l'empreinte
     * ne dit pas « quand », elle dit « quoi ».
     *
     * La ligne WOFR n'est ajoutée que lorsqu'un rapport existe : un groupe sans rapport garde
     * exactement l'empreinte d'avant (pas de « Modifié » en masse au déploiement).
     */
    fun fingerprint(
        groupName: String,
        notes: String,
        captures: List<CaptureMeta>,
        wo: String? = null,
    ): String {
        val sb = StringBuilder()
        sb.append(groupName.trim()).append('\n')
        sb.append(notes.trim()).append('\n')
        for (c in captures.sortedBy { it.name }) {
            sb.append(c.name).append('|').append(c.size).append('|').append(c.modifiedMs).append('\n')
        }
        val rapport = wo?.trim()?.uppercase().orEmpty()
        if (rapport.isNotEmpty()) sb.append("wo|").append(rapport).append('\n')
        return sha256(sb.toString())
    }

    /**
     * État affiché. Priorité : en cours › échec › trace absente › contenu identique › modifié.
     * Un échec récent primant sur l'empreinte évite d'afficher « à jour » après une tentative ratée.
     */
    fun stateFor(running: Boolean, lastFailed: Boolean, trace: SyncTrace?, currentFingerprint: String?): SyncState = when {
        running -> SyncState.EN_COURS
        lastFailed -> SyncState.ECHEC
        trace == null -> SyncState.JAMAIS
        currentFingerprint != null && trace.fingerprint == currentFingerprint -> SyncState.A_JOUR
        else -> SyncState.MODIFIE
    }

    /** Libellé lisible par l'accessibilité : l'icône seule doit pouvoir être comprise. */
    fun label(state: SyncState, timestampMs: Long? = null, stamp: String? = null): String = when (state) {
        SyncState.JAMAIS -> "Ce groupe n'a jamais été synchronisé"
        SyncState.A_JOUR -> "Synchronisé" + (stamp?.let { " le $it" } ?: "")
        SyncState.MODIFIE -> "Modifié depuis la dernière synchronisation" + (stamp?.let { " du $it" } ?: "")
        SyncState.EN_COURS -> "Synchronisation en cours"
        SyncState.ECHEC -> "La dernière synchronisation a échoué"
    }

    /**
     * Empreinte d'un groupe réel, lue sur disque : mêmes champs que [fingerprint], avec la taille
     * et la date de modification réelles de chaque capture. Une capture absente compte comme
     * (-1, -1) : elle a disparu, donc le contenu exportable a changé.
     */
    fun fingerprintOf(context: Context, group: CaptureGroup): String {
        val dir = CapturesStore.scansDir(context)
        val metas = group.pages.map { name ->
            val f = File(dir, name)
            val present = f.isFile
            CaptureMeta(name, if (present) f.length() else -1L, if (present) f.lastModified() else -1L)
        }
        // Même résolution que l'export (WoStore.rapportDuGroupe : lien persisté, sinon SN + date) :
        // l'icône et la trace enregistrée après export désignent le même rapport. Un rapport
        // changé ou retiré change donc l'empreinte au lieu de laisser l'icône « à jour ».
        val wo = runCatching { WoStore.rapportDuGroupe(context, group.id)?.wo }.getOrNull()
        return fingerprint(group.name, group.notes, metas, wo)
    }

    /** SHA-256 hexadécimal minuscule d'une chaîne UTF-8. */
    fun sha256(s: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(s.toByteArray(Charsets.UTF_8)).joinToString("") {
            "%02x".format(it.toInt() and 0xff)
        }
    }

    /** Lit le fichier de traces. Format invalide ou entrée illisible ⇒ ignorée, jamais d'exception. */
    fun parse(json: String): Map<String, SyncTrace> = runCatching {
        val root = JSONObject(json)
        val out = LinkedHashMap<String, SyncTrace>()
        for (id in root.keys()) {
            val o = root.optJSONObject(id) ?: continue
            val ts = o.optLong("ts", -1L)
            val fp = o.optString("fp", "")
            if (ts > 0 && fp.isNotBlank()) out[id] = SyncTrace(ts, fp)
        }
        out
    }.getOrDefault(emptyMap())

    /** Rendu stable (clés triées) : deux écritures du même état donnent le même octet. */
    fun render(map: Map<String, SyncTrace>): String {
        val root = JSONObject()
        for ((id, trace) in map.entries.sortedBy { it.key }) {
            root.put(id, JSONObject().put("ts", trace.timestampMs).put("fp", trace.fingerprint))
        }
        return root.toString()
    }
}

/**
 * Persistance des traces de synchronisation, une par groupe, dans `files/export_sync.json`.
 *
 * Un fichier absent = aucun groupe synchronisé (premier lancement). Le fichier n'est jamais
 * supprimé : une trace orpheline (groupe effacé) est simplement ignorée à la lecture.
 */
object ExportSyncStore {

    const val FILE: String = "export_sync.json"

    private fun file(context: Context): File = File(context.filesDir, FILE)

    fun load(context: Context): Map<String, SyncTrace> = runCatching {
        val f = file(context)
        if (!f.isFile) emptyMap() else ExportSync.parse(f.readText(Charsets.UTF_8))
    }.getOrDefault(emptyMap())

    /** Enregistre une synchronisation RÉUSSIE du groupe (timestamp = maintenant). */
    fun record(context: Context, groupId: String, fingerprint: String): Boolean = runCatching {
        val map = LinkedHashMap(load(context))
        map[groupId] = SyncTrace(System.currentTimeMillis(), fingerprint)
        write(context, map)
    }.getOrDefault(false)

    private fun write(context: Context, map: Map<String, SyncTrace>): Boolean {
        val target = file(context)
        val tmp = File(target.parentFile, "$FILE.tmp")
        // Écriture en deux temps : un arrêt pendant l'écriture ne laisse jamais un JSON tronqué
        // à la place des traces existantes.
        runCatching { tmp.writeText(ExportSync.render(map), Charsets.UTF_8) }.getOrElse { return false }
        return runCatching { tmp.renameTo(target) }.getOrDefault(false)
    }
}
