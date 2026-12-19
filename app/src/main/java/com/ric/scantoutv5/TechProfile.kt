package com.ric.scantoutv5

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import org.json.JSONArray

/**
 * Identité du technicien : ce qui s'inscrit dans les documents produits, signature comprise.
 *
 * La signature n'est pas une image importée : c'est un tracé de traits, enregistré normalisé
 * (0..1). Il se redessine à n'importe quelle taille sans perte — à l'écran comme dans un document
 * rendu plus tard — et il n'y a jamais de fichier bitmap à retrouver sur le disque.
 */
object TechProfile {

    const val PREF = com.ric.scantoutv5.wo.Prefs.FILE

    /** Clé historique du nom : c'est elle que lisent la fiche groupe et le remplissage des sondes. */
    const val NAME = "technician"

    data class Info(
        val name: String = "",
        val company: String = "",
        val sector: String = "",
        val role: String = "Technicien",
        val phone: String = "",
        val email: String = "",
        /** Traits du tracé : chaque trait est une suite de points normalisés (x dans 0..1, y idem). */
        val strokes: List<List<Pair<Float, Float>>> = emptyList(),
    ) {
        val hasSignature: Boolean get() = strokes.any { it.size > 1 }

        /** « Prénom Nom — Technicien, société » : la ligne d'en-tête d'un document. */
        fun headline(): String = listOf(name, role).filter { it.isNotBlank() }.joinToString(" — ")
            .let { h -> if (company.isBlank()) h else "$h, $company" }
    }

    fun get(ctx: Context): Info {
        val p = com.ric.scantoutv5.wo.Prefs.get(ctx)
        return Info(
            name = p.getString(NAME, null).orEmpty(),
            company = p.getString("tech_company", null).orEmpty(),
            sector = p.getString("tech_sector", null).orEmpty(),
            role = p.getString("tech_role", null) ?: "Technicien",
            phone = p.getString("tech_phone", null).orEmpty(),
            email = p.getString("tech_email", null).orEmpty(),
            strokes = parseStrokes(p.getString("tech_signature", null)),
        )
    }

    fun save(ctx: Context, info: Info) {
        com.ric.scantoutv5.wo.Prefs.get(ctx).edit()
            .putString(NAME, info.name.trim())
            .putString("tech_company", info.company.trim())
            .putString("tech_sector", info.sector.trim())
            .putString("tech_role", info.role.trim())
            .putString("tech_phone", info.phone.trim())
            .putString("tech_email", info.email.trim())
            .putString("tech_signature", strokesToJson(info.strokes))
            .apply()
    }

    // ── Sérialisation : JSON compact, lisible en clair dans les préférences ──────────────
    fun strokesToJson(strokes: List<List<Pair<Float, Float>>>): String {
        val arr = JSONArray()
        strokes.filter { it.size > 1 }.forEach { trait ->
            val t = JSONArray()
            trait.forEach { (x, y) ->
                t.put(Math.round(x * 1000f) / 1000.0)
                t.put(Math.round(y * 1000f) / 1000.0)
            }
            arr.put(t)
        }
        return arr.toString()
    }

    fun parseStrokes(json: String?): List<List<Pair<Float, Float>>> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val t = arr.getJSONArray(i)
                val pts = ArrayList<Pair<Float, Float>>()
                var k = 0
                while (k + 1 < t.length()) {
                    pts += (t.getDouble(k).toFloat().coerceIn(0f, 1f) to
                        t.getDouble(k + 1).toFloat().coerceIn(0f, 1f))
                    k += 2
                }
                pts
            }.filter { it.size > 1 }
        }.getOrDefault(emptyList())
    }

    /** Rendu du tracé pour un document : fond transparent, trait noir, marge proportionnelle. */
    fun render(strokes: List<List<Pair<Float, Float>>>, width: Int, height: Int): Bitmap? {
        if (strokes.none { it.size > 1 } || width <= 0 || height <= 0) return null
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = (height / 40f).coerceAtLeast(2f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        strokes.forEach { trait ->
            val path = Path()
            trait.forEachIndexed { i, (x, y) ->
                val px = x * width
                val py = y * height
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            c.drawPath(path, paint)
        }
        return bmp
    }
}
