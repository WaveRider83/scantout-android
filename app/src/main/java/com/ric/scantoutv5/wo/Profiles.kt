package com.ric.scantoutv5.wo

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Profile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val role: String = "Technicien",
    val email: String = "",
    val matricule: String = "",
    val signatureFile: String = "",   // nom du PNG dans files/signatures/
    val updatedAt: Long = 0L,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("role", role); put("email", email)
        put("matricule", matricule); put("signatureFile", signatureFile); put("updatedAt", updatedAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = Profile(
            id = o.optString("id"), name = o.optString("name"), role = o.optString("role"),
            email = o.optString("email"), matricule = o.optString("matricule"),
            signatureFile = o.optString("signatureFile"), updatedAt = o.optLong("updatedAt"),
        )
    }
}

object Profiles {
    private const val FILE = "wo_profiles.json"
    private const val DIR = "signatures"

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)
    fun sigDir(ctx: Context): File = File(ctx.filesDir, DIR).apply { mkdirs() }
    fun signatureFile(ctx: Context, p: Profile): File? =
        if (p.signatureFile.isBlank()) null else File(sigDir(ctx), p.signatureFile).takeIf { it.exists() }

    @Synchronized
    fun all(ctx: Context): List<Profile> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(f.readText())
            (0 until arr.length()).map { Profile.fromJson(arr.getJSONObject(it)) }
                .sortedByDescending { it.updatedAt }
        }.getOrDefault(emptyList())
    }

    /**
     * Nom du technicien à écrire dans une ligne de table : la préférence libre `technician` si
     * elle est remplie (l'utilisateur a saisi un nom qui n'est pas un profil), sinon le profil
     * ACTIF désigné par `wo_profile`, sinon le profil le plus récent. Jamais un nom inventé.
     */
    fun technicianName(ctx: Context): String {
        val prefs = Prefs.get(ctx)
        prefs.getString("technician", null)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val list = all(ctx)
        val actif = prefs.getString("wo_profile", null)?.let { id -> list.firstOrNull { it.id == id } }
        return (actif ?: list.firstOrNull())?.name?.trim().orEmpty()
    }

    @Synchronized
    private fun saveAll(ctx: Context, list: List<Profile>) {
        val arr = org.json.JSONArray()
        list.forEach { arr.put(it.toJson()) }
        file(ctx).writeText(arr.toString())
    }

    @Synchronized
    fun upsert(ctx: Context, p: Profile): Profile {
        val cur = all(ctx).toMutableList()
        val withTs = p.copy(updatedAt = System.currentTimeMillis())
        val i = cur.indexOfFirst { it.id == p.id }
        if (i >= 0) cur[i] = withTs else cur.add(withTs)
        saveAll(ctx, cur)
        return withTs
    }

    @Synchronized
    fun delete(ctx: Context, id: String) {
        val cur = all(ctx)
        cur.firstOrNull { it.id == id }?.let { p -> signatureFile(ctx, p)?.delete() }
        saveAll(ctx, cur.filterNot { it.id == id })
    }

    /** Enregistre l'image de signature (remplace l'ancienne). Retourne le nom de fichier. */
    fun saveSignature(ctx: Context, profileId: String, pngBytes: ByteArray): String {
        val name = "sig_${profileId}.png"
        File(sigDir(ctx), name).writeBytes(pngBytes)
        return name
    }

    fun deleteSignature(ctx: Context, profileId: String) {
        File(sigDir(ctx), "sig_$profileId.png").delete()
    }
}
