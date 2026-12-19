package com.ric.scantoutv5.wo

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns

/**
 * C4 — sonde de modification d'une table liée à un classeur.
 *
 * Son unique travail : dire **si** le fichier a changé depuis le dernier relevé, sans le lire.
 * Toute la suite (rechargement automatique, badge « à actualiser ») se décide sur ce verdict ;
 * aucune ligne de la base n'est touchée ici.
 *
 * Pourquoi une sonde et pas un rechargement systématique : le fichier vit sur OneDrive ou
 * SharePoint, où il est modifié ailleurs. Télécharger le classeur à chaque ouverture pour
 * constater qu'il n'a pas bougé coûte du réseau, de la batterie et du temps d'affichage.
 *
 * Le relevé SAF est une requête de métadonnées sur l'URI : ni ouverture du document, ni
 * lecture de son contenu. Certains fournisseurs n'exposent ni date ni taille — c'est
 * [UNKNOWN], et l'appelant ne doit alors rien décider d'automatique.
 *
 * Confidentialité : [Reading] ne porte que des nombres et un statut. Ni l'URI, ni le nom du
 * classeur, ni une valeur de cellule n'en sortent — le relevé va dans `base_schema.json`
 * sous `TableDef.sync`, à côté de l'URI qui y vit déjà.
 */
object SyncProbe {

    /** Fichier inchangé (ou premier relevé mémorisé). */
    const val OK = "ok"

    /** Date ou taille différente du dernier relevé : le fichier a été modifié ailleurs. */
    const val CHANGED = "changed"

    /** Le fournisseur n'expose ni date ni taille : impossible de conclure. */
    const val UNKNOWN = "unknown"

    /** L'URI n'est plus lisible (permission perdue, fichier déplacé). */
    const val FAILED = "failed"

    /** Relevé de métadonnées, sans contenu. */
    data class Reading(
        val status: String,
        val lastModified: Long = 0L,
        val size: Long = 0L,
    ) {
        val changed: Boolean get() = status == CHANGED
    }

    /** Verdict pur : testable sans Android. */
    fun decide(
        prevModified: Long,
        prevSize: Long,
        nowModified: Long,
        nowSize: Long,
    ): String {
        val knowsNothing = nowModified == 0L && nowSize == 0L
        if (knowsNothing) return UNKNOWN
        val neverSeen = prevModified == 0L && prevSize == 0L
        // Premier relevé : on mémorise, on ne recharge pas — le fichier vient d'être importé.
        if (neverSeen) return OK
        val modifiedDiffers = nowModified != 0L && prevModified != 0L && nowModified != prevModified
        val sizeDiffers = nowSize != 0L && prevSize != 0L && nowSize != prevSize
        return if (modifiedDiffers || sizeDiffers) CHANGED else OK
    }

    /**
     * Relève les métadonnées de la provenance. Ne lit jamais le document.
     * `LINK` (lien de partage) n'est pas sondable sans téléchargement : [UNKNOWN].
     */
    fun read(ctx: Context, source: TableSource): Reading {
        if (source.type == TableSource.TYPE_LINK) return Reading(UNKNOWN)
        val raw = source.uri ?: return Reading(FAILED)
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return Reading(FAILED)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            OpenableColumns.SIZE,
        )
        return runCatching {
            ctx.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return@use Reading(FAILED)
                val mIdx = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                val modified = if (mIdx >= 0 && !c.isNull(mIdx)) c.getLong(mIdx) else 0L
                val size = if (sIdx >= 0 && !c.isNull(sIdx)) c.getLong(sIdx) else 0L
                // Statut provisoire : le verdict « changé » n'a de sens qu'en regard des
                // marqueurs précédents, il est calculé par [checkAndMark] (ou [decide]).
                val provisional = if (modified == 0L && size == 0L) UNKNOWN else OK
                Reading(provisional, modified, size)
            } ?: Reading(FAILED)
        }.getOrElse { Reading(FAILED) }
    }

    /**
     * Relève puis mémorise les quatre marqueurs dans `TableDef.sync`.
     * Rend le relevé, avec un statut recalculé contre les marqueurs précédents.
     */
    fun checkAndMark(ctx: Context, table: TableDef): Reading {
        val source = table.source ?: return Reading(UNKNOWN)
        val sync = table.sync ?: return Reading(UNKNOWN)
        val raw = read(ctx, source)
        val status = when (raw.status) {
            UNKNOWN, FAILED -> raw.status
            else -> decide(sync.lastModified, sync.lastSize, raw.lastModified, raw.size)
        }
        val reading = Reading(status, raw.lastModified, raw.size)
        BaseSchema.setSync(
            ctx, table.id,
            sync.copy(
                lastModified = reading.lastModified,
                lastSize = reading.size,
                lastCheckStatus = reading.status,
                lastCheckAt = System.currentTimeMillis(),
            ),
        )
        return reading
    }
}
