package com.ric.scantoutv5

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Mémorise, par nom de fichier, les textes des zones OCR sélectionnées,
 * pour restaurer la sélection à la réouverture d'une capture.
 */
object OcrSelectionStore {
    private fun store(context: Context) = File(context.filesDir, "ocr_selection.json")

    /**
     * Trace explicite « capture déjà analysée / sélection validée par l'utilisateur » : présente
     * dès qu'un OCR a écrit son résultat ou que l'utilisateur a modifié la sélection (même
     * désélection totale, texte `""`). Sans elle, une capture dont toutes les zones ont été
     * désélectionnées serait indiscernable d'une capture jamais analysée et l'analyse
     * automatique relancerait l'OCR en ré-sélectionnant tout.
     */
    internal const val SUFFIX_ANALYZED = "#ocr"

    /**
     * Suffixes des clés « par capture » de `ocr_selection.json` — liste **unique**, utilisée par
     * [remove], [renameKeys] et [textsOf]. `""` = zones sélectionnées ; `#text` = texte validé ;
     * `#rot` = rotation ; `#crop` = recadrage ; `#quad` = quad de recadrage normalisé
     * ([QuadMapping], 8 proportions) ; `#quadraw` = coins relevés quand le cadre n'était PAS
     * fiable (jamais appliqués au rendu) ; `#note` = notes dynamiques ([CaptureNotes]) ;
     * `#ocr` = trace d'analyse/sélection validée ([SUFFIX_ANALYZED]).
     */
    internal val SUFFIXES = listOf("", "#text", "#rot", "#crop", "#quad", "#quadraw", CaptureNotes.SUFFIX, SUFFIX_ANALYZED)

    fun load(context: Context, fileName: String): List<String> {
        val f = store(context)
        if (!f.exists()) return emptyList()
        return runCatching {
            val obj = JSONObject(f.readText())
            obj.optJSONArray(fileName)?.let { arr -> List(arr.length()) { arr.getString(it) } } ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun loadText(context: Context, fileName: String): String? {
        val f = store(context)
        if (!f.exists()) return null
        return runCatching { JSONObject(f.readText()).optString(fileName + "#text", null) }.getOrNull()
    }

    // ---- Notes dynamiques de la capture (clé "<nom>#note") -------------------------------
    // Source de vérité unique : éditées depuis la fiche capture ET la fiche NDF, écrites avec
    // l'OCR. Les primitives fichier (atomiques) sont dans [com.ric.scantoutv5.CaptureNotes].

    @Synchronized
    fun loadNote(context: Context, fileName: String): List<com.ric.scantoutv5.receipt.TicketChamp> =
        com.ric.scantoutv5.CaptureNotes.read(store(context), fileName)

    /** Notes de toutes les captures, en une seule lecture du fichier. */
    @Synchronized
    fun loadAllNotes(context: Context): Map<String, List<com.ric.scantoutv5.receipt.TicketChamp>> =
        com.ric.scantoutv5.CaptureNotes.readAll(store(context))

    @Synchronized
    fun saveNote(context: Context, fileName: String, champs: List<com.ric.scantoutv5.receipt.TicketChamp>): Boolean =
        com.ric.scantoutv5.CaptureNotes.write(store(context), fileName, champs)

    /** Efface `ocr_selection.json` (texte OCR, notes, #rot/#crop/#quad…) — utilisé par « Effacer l'historique ». */
    fun clear(context: Context) = clear(store(context))

    internal fun clear(f: File) = com.ric.scantoutv5.CaptureNotes.writeAtomic(f, org.json.JSONObject())

    @Synchronized
    fun saveText(context: Context, fileName: String, text: String?) {
        val f = store(context)
        val obj = runCatching { if (f.exists()) JSONObject(f.readText()) else JSONObject() }.getOrDefault(JSONObject())
        if (text == null) {
            // Effacer le texte validé = repartir de zéro (re-analyse explicite) : la trace
            // d'analyse tombe aussi, sinon l'OCR automatique croirait la capture déjà traitée.
            obj.remove(fileName + "#text")
            obj.remove(fileName + SUFFIX_ANALYZED)
        } else {
            obj.put(fileName + "#text", text)
        }
        CaptureNotes.writeAtomic(f, obj)
        SuggestIndex.setCaptureText(context, fileName, allTexts(context)[fileName])
    }

    private fun readObj(f: File): JSONObject =
        runCatching { if (f.exists()) JSONObject(f.readText()) else JSONObject() }.getOrDefault(JSONObject())

    private fun applySelection(obj: JSONObject, fileName: String, texts: List<String>, text: String?) {
        if (texts.isEmpty()) obj.remove(fileName) else obj.put(fileName, org.json.JSONArray(texts))
        if (text == null) obj.remove(fileName + "#text") else obj.put(fileName + "#text", text)
    }

    /**
     * Enregistre le résultat d'un OCR **seulement si** la capture n'a encore aucune analyse ni
     * sélection validée (trace `#ocr` ou texte existant) et pose la trace `#ocr`.
     *
     * Atomique (synchronisé) : un OCR lancé en arrière-plan qui se termine après une
     * désélection de l'utilisateur ne réécrit jamais sa sélection — c'est la règle « la
     * sélection validée par l'utilisateur prime sur l'analyse automatique ».
     *
     * @return true si le résultat a réellement été écrit.
     */
    @Synchronized
    fun saveOcrResult(context: Context, fileName: String, texts: List<String>, text: String): Boolean {
        val f = store(context)
        val obj = readObj(f)
        if (!peutEcrireOcr(obj, fileName)) return false
        applySelection(obj, fileName, texts, text)
        obj.put(fileName + SUFFIX_ANALYZED, true)
        CaptureNotes.writeAtomic(f, obj)
        SuggestIndex.setCaptureText(context, fileName, allTexts(context)[fileName])
        return true
    }

    /**
     * Sélection modifiée explicitement par l'utilisateur (tap sur une zone, « Tout
     * sélectionner », « Aucune zone ») : zones + texte validé + trace `#ocr` en une seule
     * écriture atomique. Une sélection vide reste une **validation** (trace `#ocr`), pas un
     * « jamais analysé ».
     */
    @Synchronized
    fun saveSelection(context: Context, fileName: String, texts: List<String>, text: String) {
        val f = store(context)
        val obj = readObj(f)
        applySelection(obj, fileName, texts, text)
        obj.put(fileName + SUFFIX_ANALYZED, true)
        CaptureNotes.writeAtomic(f, obj)
        SuggestIndex.setCaptureText(context, fileName, allTexts(context)[fileName])
    }

    /** Pose la trace `#ocr` (capture analysée / sélection validée, même avec un texte vide). */
    @Synchronized
    fun markAnalyzed(context: Context, fileName: String) {
        val f = store(context)
        val obj = readObj(f)
        if (obj.optBoolean(fileName + SUFFIX_ANALYZED, false)) return
        obj.put(fileName + SUFFIX_ANALYZED, true)
        CaptureNotes.writeAtomic(f, obj)
    }


    /** Recadrage mémorisé (proportions l,t,r,b de l'image APRÈS rotation), null = aucun. */
    @Synchronized
    fun saveCrop(context: Context, fileName: String, rect: FloatArray?) {
        val f = store(context)
        val obj = runCatching { if (f.exists()) JSONObject(f.readText()) else JSONObject() }.getOrDefault(JSONObject())
        if (rect == null) obj.remove(fileName + "#crop")
        else obj.put(fileName + "#crop", rect.joinToString(",") { it.toString() })
        CaptureNotes.writeAtomic(f, obj)
    }

    fun loadCrop(context: Context, fileName: String): FloatArray? {
        val f = store(context)
        if (!f.exists()) return null
        val raw = runCatching { JSONObject(f.readText()).optString(fileName + "#crop", "") }.getOrDefault("")
        return rectOf(raw, 4)
    }

    /** Carte des recadrages `#crop` d'un `ocr_selection.json` **déjà parsé** (pur). */
    internal fun cropsOf(obj: JSONObject): Map<String, FloatArray> =
        obj.keys().asSequence().filter { it.endsWith("#crop") }
            .mapNotNull { k -> k.removeSuffix("#crop") to rectOf(obj.optString(k), 4) }
            .filter { it.second != null }
            .associate { it.first to it.second!! }

    /** `"1,2,3"` → [FloatArray] de [size] valeurs, null si absent ou de taille différente. */
    private fun rectOf(raw: String?, size: Int): FloatArray? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split(",").mapNotNull { it.toFloatOrNull() }
        return if (parts.size == size) parts.toFloatArray() else null
    }

    /**
     * Quad de recadrage mémorisé : 8 proportions `u0,v0,…,u3,v3` dans la photo enregistrée
     * (repère de `#crop`, donc APRÈS rotation appliquée), null = aucun quad.
     * Paramètre réversible : le JPEG n'est jamais recalé, le recadrage reste à la demande.
     */
    @Synchronized
    fun saveQuad(context: Context, fileName: String, quad: FloatArray?) {
        val f = store(context)
        val obj = runCatching { if (f.exists()) JSONObject(f.readText()) else JSONObject() }.getOrDefault(JSONObject())
        if (quad == null || quad.size != 8) obj.remove(fileName + "#quad")
        else obj.put(fileName + "#quad", quad.joinToString(",") { it.toString() })
        CaptureNotes.writeAtomic(f, obj)
    }

    fun loadQuad(context: Context, fileName: String): FloatArray? {
        val f = store(context)
        if (!f.exists()) return null
        val raw = runCatching { JSONObject(f.readText()).optString(fileName + "#quad", "") }.getOrDefault("")
        return rectOf(raw, 8)
    }

    /** Carte des quads `#quad` d'un `ocr_selection.json` **déjà parsé** (pur). */
    internal fun quadsOf(obj: JSONObject): Map<String, FloatArray> =
        obj.keys().asSequence().filter { it.endsWith("#quad") }
            .mapNotNull { k -> k.removeSuffix("#quad") to rectOf(obj.optString(k), 8) }
            .filter { it.second != null }
            .associate { it.first to it.second!! }

    // ---- Recadrage EFFECTIF (NDF 7b) : `#crop` explicite, sinon quad `#quad` mémorisé ---------

    private const val EPS_CROP = 0.001f

    /**
     * Recadrage **effectif** d'une capture, appliqué à tous les rendus (affichage, partage image,
     * PDF, futur export HTML) : le recadrage manuel `#crop` fait foi ; à défaut, le rectangle
     * englobant du quad `#quad` mémorisé par la détection (NDF 7a) est appliqué.
     *
     * null = rendu inchangé (plein cadre) : aucun crop, aucun quad exploitable, quad dégénéré ou
     * quad couvrant déjà toute la photo.
     *
     * Non destructif : ce rectangle est un paramètre de rendu, jamais cuit dans le JPEG source ;
     * supprimer `#crop` (le manuel) restitue le cadrage automatique du quad, et supprimer les
     * deux restitue la photo entière.
     */
    internal fun effectiveCrop(crop: FloatArray?, quad: FloatArray?): FloatArray? {
        if (crop != null && crop.size == 4) return crop
        val b = QuadMapping.boundsOf(quad) ?: return null
        if (b[2] - b[0] < EPS_CROP || b[3] - b[1] < EPS_CROP) return null
        if (b[0] <= EPS_CROP && b[1] <= EPS_CROP && b[2] >= 1f - EPS_CROP && b[3] >= 1f - EPS_CROP) return null
        return b
    }

    /** Pur : cartes `#crop` + `#quad` → carte de recadrage effectif (le manuel gagne toujours). */
    internal fun effectiveCrops(crops: Map<String, FloatArray>, quads: Map<String, FloatArray>): Map<String, FloatArray> {
        if (quads.isEmpty()) return crops
        val out = LinkedHashMap<String, FloatArray>(crops)
        for ((name, quad) in quads) {
            if (out.containsKey(name)) continue
            effectiveCrop(null, quad)?.let { out[name] = it }
        }
        return out
    }

    /** Recadrage effectif d'une capture — une seule lecture du store. */
    fun loadEffectiveCrop(context: Context, fileName: String): FloatArray? {
        val f = store(context)
        if (!f.exists()) return null
        return runCatching {
            val obj = JSONObject(f.readText())
            effectiveCrop(rectOf(obj.optString(fileName + "#crop", ""), 4),
                if (Settings.autoCrop(context)) rectOf(obj.optString(fileName + "#quad", ""), 8) else null)
        }.getOrNull()
    }

    /** Recadrages effectifs de toutes les captures — une seule lecture du store. */
    fun loadAllEffectiveCrops(context: Context): Map<String, FloatArray> {
        val f = store(context)
        if (!f.exists()) return emptyMap()
        return runCatching {
            val obj = JSONObject(f.readText())
            effectiveCrops(cropsOf(obj), if (Settings.autoCrop(context)) quadsOf(obj) else emptyMap())
        }.getOrDefault(emptyMap())
    }

    /**
     * Coins relevés à la prise alors que le cadre n'était **pas fiable** (`QuadMapping.fiable`).
     * Même format que `#quad`, mais **jamais** lu par le recadrage automatique ([quadsOf] les
     * ignore) : la photo reste entière, les quatre coins sont seulement mémorisés pour un
     * recadrage manuel ultérieur. null = aucun relevé.
     */
    @Synchronized
    fun saveQuadRaw(context: Context, fileName: String, quad: FloatArray?) {
        val f = store(context)
        val obj = runCatching { if (f.exists()) JSONObject(f.readText()) else JSONObject() }.getOrDefault(JSONObject())
        if (quad == null || quad.size != 8) obj.remove(fileName + "#quadraw")
        else obj.put(fileName + "#quadraw", quad.joinToString(",") { it.toString() })
        CaptureNotes.writeAtomic(f, obj)
    }

    /** Coins bruts `#quadraw` d'une capture (cadre non fiable), null si aucun. */
    fun loadQuadRaw(context: Context, fileName: String): FloatArray? {
        val f = store(context)
        if (!f.exists()) return null
        val raw = runCatching { JSONObject(f.readText()).optString(fileName + "#quadraw", "") }.getOrDefault("")
        return rectOf(raw, 8)
    }

    /** Fait pivoter le quad mémorisé après une rotation de l'image (même sens que [rotateCrop]). */
    @Synchronized
    fun rotateQuad(context: Context, fileName: String, degrees: Int) {
        loadQuad(context, fileName)?.let { q -> QuadMapping.rotate(q, degrees)?.let { saveQuad(context, fileName, it) } }
        // Les coins bruts (#quadraw) suivent la même rotation, sinon un recadrage ultérieur
        // utiliserait un cadre dans l'ancienne orientation.
        loadQuadRaw(context, fileName)?.let { q -> QuadMapping.rotate(q, degrees)?.let { saveQuadRaw(context, fileName, it) } }
    }

    /**
     * Recadrage (proportions) après une rotation HORAIRE de l'image de `degrees` degrés.
     * Pur (sans Android) pour être testable en JVM. null si `degrees` n'est pas un multiple de 90.
     */
    fun rotateRect(rect: FloatArray, degrees: Int): FloatArray? {
        if (rect.size != 4) return null
        val (l, t, r, b) = rect
        return when (((degrees % 360) + 360) % 360) {
            0 -> floatArrayOf(l, t, r, b)
            // Rotation horaire : (u,v) -> (u', v') = (1-v, u). Le rectangle [l,r]x[t,b]
            // devient [1-b, 1-t] x [l, r].
            90 -> floatArrayOf(1f - b, l, 1f - t, r)
            180 -> floatArrayOf(1f - r, 1f - b, 1f - l, 1f - t)
            // Rotation horaire de 270° = anti-horaire de 90° : (u,v) -> (v, 1-u).
            270 -> floatArrayOf(t, 1f - r, b, 1f - l)
            else -> return null
        }
    }

    /** Fait pivoter le recadrage mémorisé après une rotation de l'image. */
    @Synchronized
    fun rotateCrop(context: Context, fileName: String, degrees: Int) {
        val c = loadCrop(context, fileName) ?: return
        val rotated = rotateRect(c, degrees) ?: return
        saveCrop(context, fileName, rotated)
    }

    /** En une seule lecture : toutes les rotations mémorisées (clé = nom de fichier). */
    fun loadAllRotations(context: Context): Map<String, Int> {
        val f = store(context)
        if (!f.exists()) return emptyMap()
        return runCatching {
            val obj = JSONObject(f.readText())
            obj.keys().asSequence().filter { it.endsWith("#rot") }
                .associate { it.removeSuffix("#rot") to obj.optInt(it, 0) }
        }.getOrDefault(emptyMap())
    }

    fun loadRotation(context: Context, fileName: String): Int {
        val f = store(context)
        if (!f.exists()) return 0
        return runCatching { JSONObject(f.readText()).optInt(fileName + "#rot", 0) }.getOrDefault(0)
    }

    @Synchronized
    fun saveRotation(context: Context, fileName: String, degrees: Int) {
        val f = store(context)
        val obj = runCatching { if (f.exists()) JSONObject(f.readText()) else JSONObject() }.getOrDefault(JSONObject())
        obj.put(fileName + "#rot", ((degrees % 360) + 360) % 360)
        CaptureNotes.writeAtomic(f, obj)
    }

    @Synchronized
    fun save(context: Context, fileName: String, texts: List<String>) {
        val f = store(context)
        val obj = runCatching { if (f.exists()) JSONObject(f.readText()) else JSONObject() }.getOrDefault(JSONObject())
        if (texts.isEmpty()) obj.remove(fileName) else obj.put(fileName, org.json.JSONArray(texts))
        CaptureNotes.writeAtomic(f, obj)
        SuggestIndex.setCaptureText(context, fileName, allTexts(context)[fileName])
    }

    /**
     * Supprime toutes les entrées associées à un fichier (sélection, texte, rotation, recadrage,
     * note) + l'index. [SUFFIXES] est la liste **unique** des clés par capture : toute nouvelle
     * clé doit y être ajoutée (et dans [renameKeys]), sinon elle survivrait à la suppression.
     */
    @Synchronized
    fun remove(context: Context, fileName: String) {
        val f = store(context)
        if (f.exists()) {
            runCatching {
                val obj = JSONObject(f.readText())
                for (suffix in SUFFIXES) obj.remove(fileName + suffix)
                CaptureNotes.writeAtomic(f, obj)
            }
        }
        SuggestIndex.removeCapture(context, fileName)
    }

    /** Texte OCR d'une capture tiré d'un store **déjà parsé** : validé (`#text`) sinon zones. */
    internal fun texteDe(obj: JSONObject, fileName: String): String? {
        val texte = obj.optString(fileName + "#text", null)?.takeIf { it.isNotBlank() }
        val zones = obj.optJSONArray(fileName)?.let { arr -> List(arr.length()) { arr.optString(it) } }
        return texte ?: zones?.joinToString("\n")?.takeIf { it.isNotBlank() }
    }

    /**
     * Vrai si la capture a déjà été analysée : trace explicite `#ocr` (**même pour une sélection
     * vide validée**) ou texte OCR encore présent (captures héritées d'avant la trace).
     * Pur (JSONObject déjà parsé), testable en JVM.
     */
    internal fun analysee(obj: JSONObject, fileName: String): Boolean =
        obj.optBoolean(fileName + SUFFIX_ANALYZED, false) || texteDe(obj, fileName) != null

    /**
     * Règle pure : un OCR automatique peut-il écrire son résultat ? Non dès que la capture a
     * déjà une analyse/sélection validée. Testable en JVM.
     */
    internal fun peutEcrireOcr(obj: JSONObject, fileName: String): Boolean = !analysee(obj, fileName)

    /** Vrai si la capture a déjà une analyse ou une sélection validée (y compris vide). */
    fun estAnalysee(context: Context, fileName: String): Boolean {
        val f = store(context)
        if (!f.exists()) return false
        return runCatching { analysee(JSONObject(f.readText()), fileName) }.getOrDefault(false)
    }

    /** Renomme les clés associées à un fichier (sélection, texte, rotation). */
    /** Texte OCR d'une capture : texte validé (#text) sinon zones sélectionnées. */
    fun textOf(context: Context, fileName: String): String? {
        val f = store(context)
        if (!f.exists()) return null
        return runCatching { texteDe(JSONObject(f.readText()), fileName) }.getOrNull()
    }

    fun allTexts(context: Context): Map<String, String> {
        val f = store(context)
        if (!f.exists()) return emptyMap()
        return runCatching { textsOf(JSONObject(f.readText())) }.getOrDefault(emptyMap())
    }

    /**
     * Textes de toutes les captures à partir d'un `ocr_selection.json` **déjà parsé** — même
     * sémantique que [textOf] (texte validé sinon zones sélectionnées jointes), en une seule passe.
     *
     * Avant, [allTexts] appelait `textOf` par capture, soit 1 à 2 `readText()` + `JSONObject`
     * du fichier entier PAR capture : sur le S22, avec `ocr_selection.json` à ~70 Ko et ~200
     * captures, les badges NDF relus en composition bloquaient le main thread des centaines de ms.
     * Pur (pas de Context) pour être testable en JVM.
     */
    internal fun textsOf(obj: JSONObject): Map<String, String> {
        val names = LinkedHashSet<String>()
        // On retire TOUS les suffixes connus : une note (#note) ou la trace d'analyse (#ocr) ne
        // doit jamais fabriquer une entrée OCR, et une capture sans texte reste absente de la carte.
        for (k in obj.keys()) {
            var n = k
            for (suffix in SUFFIXES) if (suffix.isNotEmpty() && n.endsWith(suffix)) { n = n.removeSuffix(suffix); break }
            names.add(n)
        }
        val out = LinkedHashMap<String, String>(names.size)
        for (n in names) {
            texteDe(obj, n)?.let { out[n] = it }
        }
        return out
    }

    @Synchronized
    fun renameKeys(context: Context, oldName: String, newName: String) {
        val f = store(context)
        if (!f.exists()) return
        runCatching {
            val obj = JSONObject(f.readText())
            for (suffix in SUFFIXES) {
                val oldKey = oldName + suffix
                if (obj.has(oldKey)) {
                    obj.put(newName + suffix, obj.get(oldKey))
                    obj.remove(oldKey)
                }
            }
            CaptureNotes.writeAtomic(f, obj)
            SuggestIndex.renameCapture(context, oldName, newName)
        }
    }
}
