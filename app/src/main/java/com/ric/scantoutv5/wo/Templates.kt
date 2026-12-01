package com.ric.scantoutv5.wo

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Source d'un champ de modèle : lié à une valeur du WO (écran), du profil, ou système. */
data class FieldSource(val id: String, val label: String, val group: String)

private fun normToken(s: String): String =
    java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9]+"), "")

object TemplateSources {
    val ALL: List<FieldSource> = listOf(
        FieldSource("sn", "SN / N° de série", "Appareil"),
        FieldSource("modele", "Modèle", "Appareil"),
        FieldSource("matricule", "Matricule", "Appareil"),
        FieldSource("client_nom", "Nom du client", "Client"),
        FieldSource("adresse", "Adresse", "Client"),
        FieldSource("telephone", "Téléphone", "Client"),
        FieldSource("attention", "À l'attention de", "Client"),
        FieldSource("siren", "SIREN", "Client"),
        FieldSource("siret", "SIRET", "Client"),
        FieldSource("tva", "N° TVA", "Client"),
        FieldSource("contrat", "Type de contrat", "Client"),
        FieldSource("wty_start", "Warranty start", "Garantie"),
        FieldSource("wty_end", "Warranty End", "Garantie"),
        FieldSource("garantie_ligne", "En-tête garantie (ligne libre)", "Garantie"),
        FieldSource("appel_date", "Date appel", "Intervention"),
        FieldSource("appel_heure", "Heure appel", "Intervention"),
        FieldSource("down", "0% / 100% down", "Intervention"),
        FieldSource("panne", "Descriptif de la panne", "Intervention"),
        FieldSource("objet", "Objet (objet de l'intervention)", "Intervention"),
        FieldSource("technicien", "Technicien(s) (champ WO)", "Technicien"),
        FieldSource("prof_nom", "Profil : nom", "Technicien"),
        FieldSource("prof_role", "Profil : rôle", "Technicien"),
        FieldSource("prof_email", "Profil : email", "Technicien"),
        FieldSource("prof_matricule", "Profil : matricule", "Technicien"),
        FieldSource("date", "Date du jour (jj/MM/aaaa)", "Système"),
        FieldSource("date_iso", "Date du jour (AAAA-MM-JJ)", "Système"),
        FieldSource("wo_numero", "Référence WO (générée)", "Système"),
    )
    private val byId = ALL.associateBy { it.id }
    fun label(ctx: Context, id: String): String =
        if (MappingKeys.isCustom(id)) "✚ " + MappingKeys.labelOf(ctx, id) else byId[id]?.label ?: "(non lié) $id"

    fun isKnown(id: String): Boolean = byId.containsKey(id) || MappingKeys.isCustom(id)

    /** Auto-mapping : id connu, sinon champ personnalisé dont le libellé correspond au jeton. */
    fun autoMap(ctx: Context, token: String): String {
        if (byId.containsKey(token)) return token
        val n = normToken(token)
        return CustomFields.list(ctx).firstOrNull { normToken(it.label) == n }
            ?.let { MappingKeys.customKey(it.id) } ?: ""
    }
    val groups: List<String> = ALL.map { it.group }.distinct()
}

data class TemplateInfo(
    val id: String,
    val name: String,
    val sourceFile: String,
    val tokens: List<String>,
    val mapping: Map<String, String>,
)

data class TemplateResult(val file: File, val missing: List<String>)

/** Modèles .docx importés par l'utilisateur dans le stockage privé de l'app. */
object TemplateStore {
    private fun dir(ctx: Context) = File(ctx.filesDir, "templates").apply { mkdirs() }
    private fun docx(ctx: Context, id: String) = File(dir(ctx), "$id.docx")
    private fun meta(ctx: Context, id: String) = File(dir(ctx), "$id.json")

    private val tokenRegex = Regex("\\{\\{\\s*([A-Za-z0-9_\\-]+)\\s*\\}\\}")

    fun detectTokens(bytes: ByteArray): List<String> {
        val found = linkedSetOf<String>()
        try {
            ZipInputStream(bytes.inputStream()).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (e.name == "word/document.xml" ||
                        Regex("word/(header|footer)\\d*\\.xml").matches(e.name)
                    ) {
                        val xml = zis.readBytes().toString(Charsets.UTF_8)
                        tokenRegex.findAll(xml).forEach { found.add(it.groupValues[1]) }
                    }
                    e = zis.nextEntry
                }
            }
        } catch (_: Exception) {
        }
        return found.toList()
    }

    @Synchronized
    fun list(ctx: Context): List<TemplateInfo> {
        return dir(ctx).listFiles { f -> f.extension == "json" }
            ?.mapNotNull { f -> runCatching { readMeta(ctx, f.nameWithoutExtension) }.getOrNull() }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    internal fun readMeta(ctx: Context, id: String): TemplateInfo {
        val o = JSONObject(meta(ctx, id).readText())
        val tokens = o.getJSONArray("tokens").let { a -> (0 until a.length()).map { a.getString(it) } }
        val map = o.optJSONObject("mapping")?.let { m -> m.keys().asSequence().associateWith { m.getString(it) } } ?: emptyMap()
        return TemplateInfo(id, o.optString("name", id), o.optString("sourceFile", ""), tokens, map)
    }

    internal fun writeMeta(ctx: Context, t: TemplateInfo) {
        val o = JSONObject()
        o.put("name", t.name)
        o.put("sourceFile", t.sourceFile)
        o.put("tokens", org.json.JSONArray(t.tokens))
        o.put("mapping", JSONObject(t.mapping))
        meta(ctx, t.id).writeText(o.toString())
    }

    @Synchronized
    fun importTemplate(ctx: Context, uri: Uri, displayName: String): TemplateInfo? {
        val bytes = try {
            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        } catch (_: Exception) { return null }
        if (!isZip(bytes)) return null
        val id = "tpl_" + MessageDigest.getInstance("SHA-1").digest(bytes).copyOf(6).joinToString("") { "%02x".format(it) }
        val tokens = detectTokens(bytes)
        val mapping = tokens.associateWith { t -> TemplateSources.autoMap(ctx, t) }
        File(dir(ctx), "$id.docx").writeBytes(bytes)
        val info = TemplateInfo(
            id = id,
            name = displayName.removeSuffix(".docx").removeSuffix(".DOCX"),
            sourceFile = displayName,
            tokens = tokens,
            mapping = mapping,
        )
        writeMeta(ctx, info)
        return info
    }

    private fun isZip(bytes: ByteArray) = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    fun saveMapping(ctx: Context, id: String, mapping: Map<String, String>) {
        val cur = readMeta(ctx, id)
        writeMeta(ctx, cur.copy(mapping = mapping))
    }

    @Synchronized
    fun delete(ctx: Context, id: String) {
        docx(ctx, id).delete(); meta(ctx, id).delete()
    }

    /** Génère le document. Les tokens non liés ou sans valeur sont laissés tels quels et retournés dans missing. */
    fun generate(ctx: Context, id: String, values: Map<String, String>, outName: String): TemplateResult? {
        val info = runCatching { readMeta(ctx, id) }.getOrNull() ?: return null
        val bytes = docx(ctx, id).takeIf { it.exists() }?.readBytes() ?: return null

        // Résout les tokens via le mapping : token -> sourceId -> valeur
        val resolved = HashMap<String, String>()
        val missing = mutableListOf<String>()
        for (token in info.tokens) {
            val src = info.mapping[token] ?: ""
            val v = if (src.isNotEmpty()) values[src] else null
            if (v.isNullOrEmpty()) missing.add(token) else resolved[token] = v
        }
        val xmlEscape = { s: String ->
            s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        }

        val entries = LinkedHashMap<String, ByteArray>()
        try {
            ZipInputStream(bytes.inputStream()).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    entries[e.name] = zis.readBytes()
                    e = zis.nextEntry
                }
            }
        } catch (e: IOException) { return null }

        val targetRegex = Regex("word/(document|header\\d+|footer\\d+)\\.xml")
        for (key in entries.keys) {
            if (!targetRegex.matches(key)) continue
            var text = entries.getValue(key).toString(Charsets.UTF_8)
            for ((token, value) in resolved) {
                text = text.replace("{{$token}}", xmlEscape(value))
                    .replace("{{ $token }}", xmlEscape(value))
            }
            entries[key] = text.toByteArray(Charsets.UTF_8)
        }

        val outDir = File(ctx.cacheDir, "wo").apply { mkdirs() }
        val out = File(outDir, outName)
        ZipOutputStream(FileOutputStream(out)).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return TemplateResult(out, missing)
    }
}

/** Lecture/édition des paragraphes d'un .docx (pour l'éditeur de jetons in-app). Sans regex : scan indexOf (Android-safe). */
object DocParagraphs {
    data class Paragraph(val index: Int, val part: String, val text: String)

    private fun isTextPart(name: String): Boolean {
        if (!name.startsWith("word/") || !name.endsWith(".xml")) return false
        val core = name.removePrefix("word/").removeSuffix(".xml")
        if (core == "document") return true
        if (core.startsWith("header") || core.startsWith("footer")) {
            val digits = core.substring(6)
            return digits.isNotEmpty() && digits.all { it.isDigit() }
        }
        return false
    }

    private fun xmlUnescape(s: String) = s
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&amp;", "&")

    private fun xmlEscape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun hasToken(text: String): Boolean {
        val i = text.indexOf("{{")
        if (i < 0) return false
        val j = text.indexOf("}}", i + 2)
        return j > i + 2
    }

    private fun paraText(pXml: String): String {
        val sb = StringBuilder()
        var i = 0
        while (true) {
            val s = pXml.indexOf("<w:t", i)
            if (s < 0) break
            val gt = pXml.indexOf('>', s)
            if (gt < 0) break
            val next = pXml.getOrNull(s + 4)
            if (next != '>' && next != ' ' && next != '/') { i = s + 4; continue }
            if (pXml[gt - 1] == '/') { i = gt + 1; continue } // <w:t/> vide
            val end = pXml.indexOf("</w:t>", gt)
            if (end < 0) break
            sb.append(xmlUnescape(pXml.substring(gt + 1, end)))
            i = end + 6
        }
        return sb.toString()
    }

    /** Appelle cb(startInclusive, endExclusive) pour chaque <w:p…>…</w:p>. */
    private inline fun forEachParagraph(xml: String, cb: (Int, Int) -> Unit) {
        var i = 0
        while (true) {
            val s = xml.indexOf("<w:p", i)
            if (s < 0) return
            val c = xml.getOrNull(s + 4)
            if (c != ' ' && c != '>' && c != '/') { i = s + 4; continue }
            val gt = xml.indexOf('>', s)
            if (gt < 0) return
            if (xml[gt - 1] == '/') { cb(s, gt + 1); i = gt + 1; continue }
            val end = xml.indexOf("</w:p>", gt)
            if (end < 0) return
            cb(s, end + 6)
            i = end + 6
        }
    }

    private fun docxBytes(ctx: Context, id: String): ByteArray? =
        File(File(ctx.filesDir, "templates"), "$id.docx").takeIf { it.isFile }?.readBytes()

    /** Liste globale (tous les XML concernés), avec index stable utilisé par replaceText. */
    fun list(ctx: Context, id: String): List<Paragraph> {
        val bytes = docxBytes(ctx, id) ?: return emptyList()
        val out = mutableListOf<Paragraph>()
        var idx = 0
        try {
            ZipInputStream(bytes.inputStream()).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (isTextPart(e.name)) {
                        val xml = zis.readBytes().toString(Charsets.UTF_8)
                        forEachParagraph(xml) { s, e2 ->
                            out.add(Paragraph(idx, e.name, paraText(xml.substring(s, e2))))
                            idx++
                        }
                    }
                    e = zis.nextEntry
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    /** Remplace tout le texte d'un paragraphe (index global) par newText. */
    @Synchronized
    fun replaceText(ctx: Context, id: String, targetIndex: Int, newText: String): Boolean {
        val dir = File(ctx.filesDir, "templates")
        val f = File(dir, "$id.docx")
        if (!f.isFile) return false
        val entries = LinkedHashMap<String, ByteArray>()
        try {
            ZipInputStream(f.inputStream()).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    entries[e.name] = zis.readBytes()
                    e = zis.nextEntry
                }
            }
            var idx = 0
            var replaced = false
            for ((name, data) in entries.toMap()) {
                if (!isTextPart(name)) continue
                val xml = data.toString(Charsets.UTF_8)
                val sb = StringBuilder()
                var last = 0
                forEachParagraph(xml) { s, e2 ->
                    if (idx == targetIndex) {
                        sb.append(xml, last, s).append(rebuildParagraph(xml.substring(s, e2), newText))
                        last = e2
                        replaced = true
                    }
                    idx++
                }
                if (replaced) {
                    sb.append(xml, last, xml.length)
                    entries[name] = sb.toString().toByteArray(Charsets.UTF_8)
                    break
                }
            }
            if (!replaced) return false
            val tmp = File(dir, "$id.tmp")
            ZipOutputStream(tmp.outputStream().buffered()).use { zos ->
                for ((name, data) in entries) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(data)
                    zos.closeEntry()
                }
            }
            tmp.renameTo(f)
            return true
        } catch (e: Exception) {
            return false
        }
    }

    /** Reconstruit un paragraphe : conserve pPr et le style de run du premier run, remplace le contenu. */
    private fun rebuildParagraph(pXml: String, newText: String): String {
        val escaped = xmlEscape(newText)
        if (pXml.trimEnd().endsWith("/>")) {
            val open = pXml.trim().removeSuffix("/>").trimEnd() + ">"
            return "$open<w:r><w:t xml:space=\"preserve\">$escaped</w:t></w:r></w:p>"
        }
        val openEnd = pXml.indexOf('>')
        if (openEnd < 0) return pXml
        val open = pXml.substring(0, openEnd + 1)
        var cursor = openEnd + 1
        var prefix = open
        if (pXml.startsWith("<w:pPr>", cursor)) {
            val pEnd = pXml.indexOf("</w:pPr>", cursor)
            if (pEnd >= 0) {
                prefix += pXml.substring(cursor, pEnd + "</w:pPr>".length)
                cursor = pEnd + "</w:pPr>".length
            }
        }
        var rPr = ""
        val rPrStart = pXml.indexOf("<w:rPr>", cursor)
        if (rPrStart >= 0) {
            val rPrEnd = pXml.indexOf("</w:rPr>", rPrStart)
            if (rPrEnd >= 0) rPr = pXml.substring(rPrStart, rPrEnd + "</w:rPr>".length)
        }
        return "$prefix<w:r>$rPr<w:t xml:space=\"preserve\">$escaped</w:t></w:r></w:p>"
    }
}

/** Re-détecte les jetons du .docx après édition et recale le mapping (nouveaux → autoMap, disparus → retirés). */
fun TemplateStore.refreshTokens(ctx: Context, id: String) {
    val bytes = File(File(ctx.filesDir, "templates"), "$id.docx").readBytes()
    val tokens = detectTokens(bytes)
    val cur = runCatching { readMeta(ctx, id) }.getOrNull() ?: return
    val mapping = LinkedHashMap<String, String>()
    for (t in tokens) {
        mapping[t] = cur.mapping[t] ?: TemplateSources.autoMap(ctx, t)
    }
    writeMeta(ctx, cur.copy(tokens = tokens, mapping = mapping))
}
