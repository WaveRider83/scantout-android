package com.ric.scantoutv5

/**
 * Résolution de décodage des rendus ré-encodés (partage image, PDF, enregistrement) — NDF 7b.
 *
 * `CapturesStore.decodeBitmap` sous-échantillonne par puissances de 2 (`inSampleSize`) : décoder à
 * 2048 px une capture de 2736 px donne 1368 px, puis un recadrage à 50 % ne garde que 684 px — la
 * moitié seulement de la résolution native de la zone rognée. Dès qu'on ré-encode (recadrage ou
 * rotation), on décode donc à la résolution native du dérivé d'affichage, plafonnée à
 * [RENDER_FULL_MAX_DIM] (le plafond utilisé pour générer `scans_opt/`, cf. CapturesStore.ensureCompressed).
 *
 * Sans ré-encodage (ni crop ni rotation), le plafond d'affichage historique reste inchangé.
 */
internal const val RENDER_FULL_MAX_DIM = 4096

internal fun renderDecodeMaxDim(crop: FloatArray?, rotation: Int, normalMaxDim: Int = 2048): Int {
    val rot = ((rotation % 360) + 360) % 360
    return if ((crop != null && crop.size == 4) || rot != 0) RENDER_FULL_MAX_DIM else normalMaxDim
}
