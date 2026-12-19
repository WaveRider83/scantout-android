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

/** Normalisation pour la recherche (minuscule, sans accents ni ponctuation). */
internal fun normLoose(s: String): String =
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
        FieldSource("prof_signature", "Profil : signature (image)", "Technicien"),
        FieldSource("date", "Date du jour (jj/MM/aaaa)", "Système"),
        FieldSource("date_iso", "Date du jour (AAAA-MM-JJ)", "Système"),
        FieldSource("wo_numero", "Référence WO (générée)", "Système"),
    )
    private val byId = ALL.associateBy { it.id }
    fun label(ctx: Context, id: String): String =
        when {
            id.startsWith("base:") -> if (isAlive(ctx, id)) baseLabel(ctx, id) else "⚠ table/champ supprimé" 
            MappingKeys.isCustom(id) -> "✚ " + MappingKeys.labelOf(ctx, id)
            else -> byId[id]?.label ?: "(non lié) $id"
        }

    /** Vrai si la source existe encore (table/champ/champ perso). */
    fun isAlive(ctx: Context, id: String): Boolean = when {
        id.startsWith("base:") -> {
            val p = id.removePrefix("base:").split(":")
            p.size == 2 && BaseSchema.table(ctx, p[0])?.fields?.any { it.id == p[1] } == true
        }
        MappingKeys.isCustom(id) -> CustomFields.list(ctx).any { MappingKeys.customKey(it.id) == id }
        else -> true
    }

    /** Résolution d'une source base:<tableId>:<fieldId> en libellé. */
    private fun baseLabel(ctx: Context, id: String): String {
        val parts = id.removePrefix("base:").split(":")
        if (parts.size != 2) return id
        val t = BaseSchema.table(ctx, parts[0]) ?: return id
        val f = t.fields.find { it.id == parts[1] } ?: return id
        return "${t.label} · ${f.label}"
    }

    /**
     * Synonymes EN/FR (normalisés, sans espaces) pour les jetons des .docx :
     * « Customer », « CustomerName », « Nom du client » → client_nom, etc.
     * Correspondance sur le jeton normalisé entier (aucune correspondance partielle).
     */
    private val ALIASES: Map<String, String> = buildMap {
        fun putAll(src: String, vararg keys: String) = keys.forEach { put(it, src) }
        putAll("client_nom", "customer", "customername", "client", "clientname", "customerfullname", "nomclient", "nomduclient", "customernom", "buyer", "customercompany")
        putAll("adresse", "address", "clientaddress", "customeraddress", "addr", "adresseclient", "streetaddress", "rue", "addressline")
        putAll("telephone", "phone", "phonenumber", "telephone1", "tel", "mobile", "mobilephone", "telephoneclient", "customerphone", "phonenum", "telnumber")
        putAll("attention", "attention", "attn", "att", "attnof", "contact", "contactperson", "contactname", "attentionto", "attnname", "attentionde", "careof", "careofname")
        putAll("siren", "sirennumber", "sirennumberfr", "sirenno")
        putAll("siret", "siretnumber", "siretnumberfr", "siretno")
        putAll("tva", "vat", "vatnumber", "vatno", "vatnumberfr", "vatno_fr", "tvanumber", "tvaintracom", "intracommunityvat", "vatid", "taxid", "taxnumber", "tvaintra", "intracommunityvatnumber", "vatidentification")
        putAll("contrat", "contract", "contracttype", "contracttypefr", "typecontract", "typedecontrat", "contractname")
        putAll("sn", "sn", "serial", "serialnumber", "serialno", "serialnum", "serialn", "serialno_", "serialnbr", "serialnr", "serienr", "snnumber", "serialno1", "serialcode")
        putAll("modele", "model", "modelname", "modelenumber", "modelno", "modeltype", "modelref", "modele", "machine", "machinemodel", "machinetype", "devicetype", "device", "equipment", "equipmenttype", "productmodel")
        putAll("matricule", "matricule", "matriculemachine", "assetnumber", "assetno", "assetid", "assettag", "asset", "unitnumber", "unitno", "assettagnumber")
        putAll("wty_start", "warrantystart", "warrantystartdate", "warrantystartdatefr", "warrantybegin", "warrantyfrom", "warrantystartdate1", "warrantydatefrom", "startwarranty")
        putAll("wty_end", "warrantyend", "warrantyenddate", "warrantyenddatefr", "warrantyuntil", "warrantyto", "warrantyenddate1", "warrantydateto", "endwarranty")
        putAll("technicien", "technicien", "technician", "technicianname", "techniciannamefr", "servicedby", "repairedby", "installer", "installername", "servicingtech", "servicedbyname", "techname")
        putAll("prof_nom", "technameprofile", "technicianprofilename", "profilnom", "profilname", "profiletech")
        putAll("prof_email", "profileemail", "profitemail", "techprofileemail", "techniciemail")
        putAll("prof_matricule", "profilematricule", "profilematricule", "technicianmatricule", "techmatricule", "profilebadge", "badge")
        putAll("date", "date", "today", "docdate", "documentdate", "currentdate", "datetoday", "datejour")
        putAll("num_intervention", "wo", "wonumber", "workorder", "workordernumber", "workorderno", "wonum", "wondumber", "workordernumberfr", "refwo", "workorderref", "woref")
        putAll("appel_date", "calldate", "appel", "requestdate", "dateofcall", "reportdate")
        putAll("appel_heure", "calltime", "heureappel", "timeofcall", "callhour")
        putAll("panne", "fault", "faultdescription", "faultdesc", "problem", "problemdescription", "issue", "issuedescription", "defect", "symptom", "description", "defectdescription", "reportedproblem")
        putAll("objet", "subject", "object", "subjectofintervention", "jobtitle", "worktitle", "intervention", "jobsubject")
    }

    /** Auto-mapping : id connu, sinon alias FR/EN, sinon champ perso ou base par libellé normalisé. */
    fun autoMap(ctx: Context, token: String): String {
        if (byId.containsKey(token)) return token
        val n = normToken(token)
        // Correspondance exacte avec un id source (insensible casse/accents)
        ALL.firstOrNull { normToken(it.id) == n }?.let { return it.id }
        // Synonymes FR/EN (Customer → client_nom, VATNumber → tva…)
        ALIASES[n]?.let { return it }
        CustomFields.list(ctx).firstOrNull { normToken(it.label) == n }
            ?.let { return MappingKeys.customKey(it.id) }
        // Lien exact avec un champ du modèle de base (libellé normalisé identique)
        BaseSchema.all(ctx).forEach { t ->
            t.fields.firstOrNull { normToken(it.label) == n }?.let { return "base:${t.id}:${it.id}" }
        }
        // Dernier recours : un champ de base dont le libellé CONTIENT le jeton (min. 4 caractères)
        if (n.length >= 4) {
            BaseSchema.all(ctx).forEach { t ->
                t.fields.firstOrNull { normToken(it.label).let { l -> l.length >= 4 && (l.contains(n) || n.contains(l)) } }
                    ?.let { return "base:${t.id}:${it.id}" }
            }
        }
        return ""
    }
    val groups: List<String> = ALL.map { it.group }.distinct()
}

data class TemplateInfo(
    val id: String,
    val name: String,
    val sourceFile: String,
    val tokens: List<String>,
    val mapping: Map<String, String>,
    /** Jetons qui doivent être complétés avant génération (saisie manuelle obligatoire). */
    val required: List<String> = emptyList(),
    /** Jeton qui identifie la fiche (clé du brouillon de WO). null = SN par défaut. */
    val draftKey: String? = null,
    /** Modèle de nom de fichier propre à ce modèle (vide = défaut global). */
    val outPattern: String = "",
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
        val req = o.optJSONArray("required")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        val dk = o.optString("draftKey", "").ifBlank { null }
        val op = o.optString("outPattern", "")
        return TemplateInfo(id, o.optString("name", id), o.optString("sourceFile", ""), tokens, map, req, dk, op)
    }

    internal fun writeMeta(ctx: Context, t: TemplateInfo) {
        val o = JSONObject()
        o.put("name", t.name)
        o.put("sourceFile", t.sourceFile)
        o.put("tokens", org.json.JSONArray(t.tokens))
        o.put("mapping", JSONObject(t.mapping))
        o.put("required", org.json.JSONArray(t.required))
        t.draftKey?.let { o.put("draftKey", it) }
        if (t.outPattern.isNotBlank()) o.put("outPattern", t.outPattern)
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

    fun setOutPattern(ctx: Context, id: String, pattern: String) {
        val cur = readMeta(ctx, id)
        writeMeta(ctx, cur.copy(outPattern = pattern))
    }

    @Synchronized
    fun saveDraftKey(ctx: Context, id: String, draftKey: String?) {
        val cur = readMeta(ctx, id)
        writeMeta(ctx, cur.copy(draftKey = draftKey))
    }

    fun saveRequired(ctx: Context, id: String, required: List<String>) {
        val cur = readMeta(ctx, id)
        writeMeta(ctx, cur.copy(required = required))
    }

    @Synchronized
    fun delete(ctx: Context, id: String) {
        docx(ctx, id).delete(); meta(ctx, id).delete()
    }

    /** Génère le document. Les tokens non liés ou sans valeur sont laissés tels quels et retournés dans missing.
     *  Si [signatureImage] (PNG) est fournie et qu'un jeton mappé sur « prof_signature » est présent,
     *  le jeton est remplacé par l'image de la signature ; sinon repli texte (nom du profil). */
    fun generate(ctx: Context, id: String, values: Map<String, String>, outName: String, signatureImage: ByteArray? = null): TemplateResult? {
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
        // Jetons « prof_signature » : image du profil si fournie (remplacement par run <w:drawing>),
        // sinon repli texte via resolved (nom du profil).
        val sigTokens: Set<String> = if (signatureImage != null)
            info.tokens.filter { info.mapping[it] == "prof_signature" }.toSet() else emptySet()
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

        // Signature : injection image dans document.xml (avant le remplacement texte)
        var sigInjected: Set<String> = emptySet()
        if (sigTokens.isNotEmpty()) {
            val docXml = entries["word/document.xml"]?.toString(Charsets.UTF_8)
            if (docXml != null && sigTokens.any { t -> Regex("\\{\\{\\s*" + Regex.escape(t) + "\\s*\\}\\}").containsMatchIn(docXml) }) {
                val (wPx, hPx) = pngSize(signatureImage!!)
                var cx = wPx.toLong() * 9525
                var cy = hPx.toLong() * 9525
                val maxW = 1620000L // 4.5 cm
                if (cx > maxW) { cy = (cy * (maxW.toDouble() / cx)).toLong(); cx = maxW }
                val mediaName = uniqueMediaName(entries)
                val relsKey = "word/_rels/document.xml.rels"
                val (newRels, rid) = addImageRel(entries[relsKey]?.toString(Charsets.UTF_8), mediaName)
                entries[relsKey] = newRels.toByteArray(Charsets.UTF_8)
                entries["[Content_Types].xml"] = patchContentTypes(entries.getValue("[Content_Types].xml").toString(Charsets.UTF_8)).toByteArray(Charsets.UTF_8)
                entries["word/$mediaName"] = signatureImage
                val r = injectSignatureXml(entries.getValue("word/document.xml").toString(Charsets.UTF_8), sigTokens.toList(), cx, cy, rid)
                entries["word/document.xml"] = r.first.toByteArray(Charsets.UTF_8)
                sigInjected = r.second
                missing.removeAll(sigInjected)
            }
        }

        val targetRegex = Regex("word/(document|header\\d+|footer\\d+)\\.xml")
        for (key in entries.keys) {
            if (!targetRegex.matches(key)) continue
            var text = entries.getValue(key).toString(Charsets.UTF_8)
            for ((token, value) in resolved) {
                if (key == "word/document.xml" && token in sigInjected) continue
                text = Regex("\\{\\{\\s*" + Regex.escape(token) + "\\s*\\}\\}").replace(text) { xmlEscape(value) }
            }
            entries[key] = text.toByteArray(Charsets.UTF_8)
        }

        val outDir = File(ctx.cacheDir, "docs").apply { mkdirs() }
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

    private fun pngSize(png: ByteArray): Pair<Int, Int> {
        if (png.size > 24 && png[1] == 'P'.code.toByte() && png[2] == 'N'.code.toByte() && png[3] == 'G'.code.toByte()) {
            fun u32(o: Int) = ((png[o].toInt() and 0xFF) shl 24) or ((png[o + 1].toInt() and 0xFF) shl 16) or ((png[o + 2].toInt() and 0xFF) shl 8) or (png[o + 3].toInt() and 0xFF)
            return u32(16) to u32(20)
        }
        return 600 to 200
    }

    private fun drawingRun(cx: Long, cy: Long, rid: String, docPrId: Int): String {
        return "<w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\" xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\">" +
            "<wp:extent cx=\"" + cx + "\" cy=\"" + cy + "\"/><wp:effectExtent l=\"0\" t=\"0\" r=\"0\" b=\"0\"/>" +
            "<wp:docPr id=\"" + docPrId + "\" name=\"Signature\" descr=\"Signature\"/><wp:cNvGraphicFramePr/>" +
            "<a:graphic xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\">" +
            "<a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
            "<pic:pic xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
            "<pic:nvPicPr><pic:cNvPr id=\"0\" name=\"signature.png\" descr=\"Signature\"/><pic:cNvPicPr/></pic:nvPicPr>" +
            "<pic:blipFill><a:blip r:embed=\"" + rid + "\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
            "<pic:spPr bwMode=\"auto\"><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"" + cx + "\" cy=\"" + cy + "\"/></a:xfrm>" +
            "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>" +
            "</a:graphicData></a:graphic></wp:inline></w:drawing></w:r>"
    }

    /** Remplace chaque run contenant {{token}} par l'image de signature. */
    private fun injectSignatureXml(xml: String, tokens: List<String>, cx: Long, cy: Long, rid: String): Pair<String, Set<String>> {
        var cur = xml
        val injected = mutableSetOf<String>()
        var docPrId = 1001
        for (t in tokens) {
            val tokenRe = "\\{\\{\\s*" + Regex.escape(t) + "\\s*\\}\\}"
            val runRe = Regex("<w:r\\b[^>]*>(?:(?!</w:r>).)*?$tokenRe(?:(?!</w:r>).)*?</w:r>", RegexOption.DOT_MATCHES_ALL)
            if (!runRe.containsMatchIn(cur)) continue
            docPrId += 1
            cur = runRe.replace(cur, drawingRun(cx, cy, rid, docPrId))
            injected += t
        }
        return cur to injected
    }

    private fun uniqueMediaName(entries: Map<String, ByteArray>): String {
        var i = 1
        while (true) {
            val n = "media/signature_profile" + (if (i == 1) "" else "_$i") + ".png"
            if (!entries.containsKey("word/$n")) return n
            i++
        }
    }

    private fun patchContentTypes(xml: String): String =
        if (xml.contains("Extension=\"png\"")) xml
        else xml.replace("</Types>", "<Default Extension=\"png\" ContentType=\"image/png\"/></Types>")

    private fun addImageRel(rels: String?, target: String): Pair<String, String> {
        val base = rels ?: "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"></Relationships>"
        val ids = Regex("Id=\"rId(\\d+)\"").findAll(base).map { it.groupValues[1].toInt() }.toList()
        val rid = "rId" + ((ids.maxOrNull() ?: 0) + 1)
        val rel = "<Relationship Id=\"" + rid + "\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"" + target + "\"/>"
        return base.replace("</Relationships>", rel + "</Relationships>") to rid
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
