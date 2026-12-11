package com.ric.scantoutv5

import android.content.Context
import com.ric.scantoutv5.receipt.TypeCapture
import org.json.JSONObject
import java.io.File

/**
 * Type détecté par capture ([CaptureTypeClassifier]), persisté dans `filesDir/capture_types.json`.
 * Fichier séparé (même contrat que [NdfDetectStore]) : ni les fiches NDF ni les notes n'y touchent.
 */
object CaptureTypeStore {
    const val FILE_NAME = "capture_types.json"
    private const val VERSION = 1
    private const val ROOT = "types"

    private fun file(context: Context) = File(context.filesDir, FILE_NAME)

    @Synchronized
    fun load(context: Context): Map<String, TypeCapture> = readFile(file(context))

    @Synchronized
    fun typeOf(context: Context, captureName: String): TypeCapture? = readFile(file(context))[captureName]

    @Synchronized
    fun put(context: Context, captureName: String, type: TypeCapture) {
        val all = readFile(file(context)).toMutableMap()
        all[captureName] = type
        writeFile(file(context), all)
    }

    @Synchronized
    fun putAll(context: Context, types: Map<String, TypeCapture>) {
        if (types.isEmpty()) return
        val all = readFile(file(context)).toMutableMap()
        all.putAll(types)
        writeFile(file(context), all)
    }

    @Synchronized
    fun remove(context: Context, captureName: String): Boolean {
        val all = readFile(file(context))
        if (!all.containsKey(captureName)) return false
        writeFile(file(context), all - captureName)
        return true
    }

    @Synchronized
    fun renameKey(context: Context, oldName: String, newName: String) {
        val all = readFile(file(context))
        if (!all.containsKey(oldName)) return
        val next = all.toMutableMap()
        next[newName] = next.remove(oldName)!!
        writeFile(file(context), next)
    }

    internal fun readFile(f: File): Map<String, TypeCapture> {
        if (!f.isFile) return emptyMap()
        return try {
            val obj = JSONObject(f.readText()).optJSONObject(ROOT) ?: return emptyMap()
            val out = LinkedHashMap<String, TypeCapture>()
            obj.keys().forEach { key ->
                val v = obj.optString(key)
                runCatching { TypeCapture.valueOf(v) }.getOrNull()?.let { out[key] = it }
            }
            out
        } catch (e: Exception) {
            runCatching { f.copyTo(File(f.parentFile, "$FILE_NAME.corrupt-${System.currentTimeMillis()}"), overwrite = false) }
            emptyMap()
        }
    }

    internal fun writeFile(f: File, types: Map<String, TypeCapture>) {
        val obj = JSONObject()
        types.forEach { (k, v) -> obj.put(k, v.name) }
        val root = JSONObject().put("version", VERSION).put(ROOT, obj)
        f.parentFile?.mkdirs()
        try {
            if (f.isFile) runCatching { f.copyTo(File(f.parentFile, "$FILE_NAME.bak"), overwrite = true) }
            val tmp = File(f.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(f)) runCatching { tmp.copyTo(f, overwrite = true); tmp.delete() }
        } catch (e: Exception) {
            // disque plein / permission : .bak conservé
        }
    }
}
