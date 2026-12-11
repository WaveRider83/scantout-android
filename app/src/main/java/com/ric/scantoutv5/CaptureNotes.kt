package com.ric.scantoutv5

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ric.scantoutv5.receipt.NotesCapture
import com.ric.scantoutv5.receipt.TicketChamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Notes dynamiques **par capture**, stockées **avec l'OCR** de la capture
 * (`filesDir/ocr_selection.json`, clé `"<nom de fichier>#note"`).
 *
 * Pourquoi ce fichier plutôt que `tickets.json` : décision Ric (10/12) — une seule source de
 * vérité, écrite avec l'OCR de la capture. La fiche NDF (`TicketsStore`, Kotlin pur) ne possède
 * plus les notes : elle les lit et les écrit **ici** ([com.ric.scantoutv5.receipt.TicketFicheScreen]),
 * et la fiche capture fait de même ([com.ric.scantoutv5.CaptureDetail]). Ce sont deux points
 * d'édition de la **même** donnée, jamais deux copies.
 *
 * Persistance : même contrat que [GroupsStore] / [TicketsStore] — écriture atomique
 * (`ocr_selection.json.bak` puis `.tmp` + rename, repli copie+suppression si le rename échoue).
 * Le `#note` est déclaré dans les **deux listes de suffixes** de [OcrSelectionStore]
 * ([OcrSelectionStore.remove] et [OcrSelectionStore.renameKeys]) : supprimer ou renommer une
 * capture nettoie/déplace sa note, sans code parallèle.
 *
 * Concurrence : toutes les écritures de `ocr_selection.json` passent par le moniteur de
 * [OcrSelectionStore] (`@Synchronized`), pour qu'une sauvegarde de note ne puisse pas écraser une
 * sauvegarde de texte OCR (lecture-modification-écriture du même fichier).
 *
 * Le modèle et la mise en forme texte sont purs ([NotesCapture], package `receipt`) ; les
 * primitives fichier de ce store le sont aussi ([read]/[write] prennent un [File]) et sont donc
 * exercées par les tests JVM, sans `Context`.
 */
object CaptureNotes {
    /** Suffixe de clé dans `ocr_selection.json` : `<nom>#note`. */
    const val SUFFIX = "#note"

    // ---- API applicative (Context) ------------------------------------------------------

    fun load(context: Context, captureName: String): List<TicketChamp> =
        OcrSelectionStore.loadNote(context, captureName)

    /** Notes de **toutes** les captures, en une seule lecture du fichier. */
    fun loadAll(context: Context): Map<String, List<TicketChamp>> = OcrSelectionStore.loadAllNotes(context)

    /** `true` si la capture porte une note exploitable (badge de vignette). */
    fun has(context: Context, captureName: String): Boolean =
        NotesCapture.aDuContenu(load(context, captureName))

    /** Écrit (ou efface si [champs] est vide) la note d'une capture. */
    fun save(context: Context, captureName: String, champs: List<TicketChamp>) =
        OcrSelectionStore.saveNote(context, captureName, champs)

    /** Supprime la note d'une capture (suppression de capture). */
    fun remove(context: Context, captureName: String) = OcrSelectionStore.saveNote(context, captureName, emptyList())

    /**
     * Noms des captures qui portent une note, calculés **hors du thread principal** (lecture +
     * parse de `ocr_selection.json`, ~70 Ko sur le S22) — ne jamais lire le store depuis la
     * composition. [version] = horloge de l'appelant pour forcer un recalcul (édition de note).
     */
    @Composable
    fun rememberNamesWithNote(context: Context, captureNames: List<String>, version: Int = 0): Set<String> {
        val appCtx = context.applicationContext
        var etat by remember { mutableStateOf<Set<String>>(emptySet()) }
        LaunchedEffect(captureNames, version) {
            val wanted = captureNames.toHashSet()
            etat = withContext(Dispatchers.Default) {
                if (wanted.isEmpty()) emptySet()
                else loadAll(appCtx).filterKeys { it in wanted }.keys
            }
        }
        return etat
    }

    // ---- Cœur testable (aucune dépendance à Context) ------------------------------------

    /** Lit la note d'une capture ; fichier absent ou entrée illisible = note vide. */
    internal fun read(f: File, captureName: String): List<TicketChamp> {
        if (!f.isFile) return emptyList()
        return runCatching {
            NotesCapture.parse(JSONObject(f.readText()).optJSONArray(captureName + SUFFIX))
        }.getOrDefault(emptyList())
    }

    /** Toutes les notes en une seule passe (clé = nom de capture). */
    internal fun readAll(f: File): Map<String, List<TicketChamp>> {
        if (!f.isFile) return emptyMap()
        return runCatching {
            val obj = JSONObject(f.readText())
            val out = LinkedHashMap<String, List<TicketChamp>>()
            for (k in obj.keys()) {
                if (!k.endsWith(SUFFIX)) continue
                val champs = NotesCapture.parse(obj.optJSONArray(k))
                if (champs.isNotEmpty()) out[k.removeSuffix(SUFFIX)] = champs
            }
            out
        }.getOrDefault(emptyMap())
    }

    /**
     * Écrit la note d'une capture sans toucher au reste du fichier (OCR `#text`, `#rot`, `#crop`,
     * zones sélectionnées). Une note vide **retire** la clé : `ocr_selection.json` ne contient
     * jamais de note fantôme.
     */
    internal fun write(f: File, captureName: String, champs: List<TicketChamp>): Boolean {
        if (captureName.isBlank()) return true
        val obj = runCatching { if (f.isFile) JSONObject(f.readText()) else JSONObject() }.getOrDefault(JSONObject())
        if (NotesCapture.aDuContenu(champs)) obj.put(captureName + SUFFIX, NotesCapture.toJson(champs))
        else obj.remove(captureName + SUFFIX)
        return writeAtomic(f, obj)
    }

    /**
     * Écrit le JSON de façon atomique : l'état courant est copié en `.bak`, la nouvelle valeur est
     * écrite dans `.tmp` puis renommée sur le fichier final. Un crash ne peut donc pas laisser un
     * `ocr_selection.json` tronqué (qui perdrait aussi l'OCR : les notes vivent dans le même
     * fichier).
     */
    internal fun writeAtomic(f: File, obj: JSONObject): Boolean {
        f.parentFile?.mkdirs()
        return try {
            if (f.isFile) runCatching {
                f.copyTo(File(f.parentFile, f.name + ".bak"), overwrite = true)
            }
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(obj.toString())
            if (!tmp.renameTo(f)) {
                // rename impossible (fichier verrouillé) : copier puis supprimer plutôt que perdre l'écriture
                runCatching { tmp.copyTo(f, overwrite = true); tmp.delete() }.isSuccess
            } else true
        } catch (e: Exception) {
            // disque plein / permission : les .bak et .tmp permettent de remonter l'état.
            // Pas de Log ici : code testé en JVM pure.
            false
        }
    }
}
