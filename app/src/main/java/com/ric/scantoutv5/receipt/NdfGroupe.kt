package com.ric.scantoutv5.receipt

import java.time.LocalDate

/**
 * Logique **pure** de la fiche NDF d'un groupe de captures (carte [NDF 10]).
 *
 * Deux responsabilités, aucune I/O, aucun Android :
 * 1. [perimetre] — quelles captures du groupe relèvent de la NDF (fiche déjà écrite, ou OCR
 *    classé « ticket », moins les refus explicites). Même règle que les badges de
 *    `NdfAuto.badgeDe`, sans relire le disque.
 * 2. [propositions] — le **nommage en lot** `AAAA-MM-JJ_LIEU` : une proposition par capture,
 *    calculée à partir du texte OCR et de la date de la capture, désambiguïsée contre les noms
 *    déjà pris. Une proposition n'est **jamais** un ordre : c'est l'écran qui la fait valider
 *    capture par capture, puis appelle `CaptureRename.rename` sur la sélection.
 *
 * Règles de nommage héritées de [NdfName] (aucune règle dupliquée ici) :
 * - une capture déjà au format n'est **pas** proposée (on ne « re-normalise » jamais un nom) ;
 * - pas de date ou pas de lieu lisible ⇒ pas de proposition ([NomPropose.nomPropose] = `null`) —
 *   un nom tronqué serait pire que le nom courant ;
 * - collision (même base proposée deux fois, ou déjà présente sur disque/groupe) ⇒ suffixe
 *   `_2`, `_3`… dans l'ordre des captures.
 */
data class CaptureNdfGroupe(
    val nom: String,
    val texteOcr: String? = null,
    val dateDefaut: LocalDate? = null,
    /** Ville de la fiche NDF ; prioritaire sur le lieu d'en-tête quand elle est lisible. */
    val ville: String? = null,
)

/** Proposition de renommage pour une capture ; `nomPropose == null` = non proposable. */
data class NomPropose(
    val nomActuel: String,
    val nomPropose: String?,
    /** Raison de l'absence de proposition (affichée à côté de la capture). */
    val raison: String? = null,
) {
    /** Vrai seulement si la proposition change réellement le nom de la capture. */
    val aAppliquer: Boolean get() = nomPropose != null
}

object NdfGroupe {

    /**
     * Captures du groupe relevant de la NDF, dans l'ordre reçu (ordre chronologique de l'écran) :
     * une fiche persistée fait foi ; sinon un refus explicite exclut la capture ; sinon l'OCR
     * classé « ticket » suffit (fenêtre avant l'écriture de la fiche).
     */
    fun perimetre(
        pages: Collection<String>,
        fiches: Map<String, TicketFiche>,
        textes: Map<String, String?>,
        refuses: Set<String> = emptySet(),
        groupeNdf: Boolean = false,
    ): List<String> = pages.filter { nom ->
        fiches.containsKey(nom) ||
            (!refuses.contains(nom) && (groupeNdf || texteEstNdf(textes[nom])))
    }

    /**
     * Captures du groupe **à rattraper** quand il est déclaré NDF : celles qui n'ont encore
     * aucune fiche ([fiches] ne les contient pas) et qui n'ont pas été refusées explicitement
     * ([refuses]). Ordre reçu conservé, doublons éliminés (une page peut apparaître dans
     * plusieurs groupes du sous-arbre).
     *
     * Une capture avec fiche ou refusée n'est **jamais** reprise : le rattrapage est idempotent,
     * il ne peut pas boucler ni écraser un refus ou un travail utilisateur.
     */
    fun aRattraper(
        pages: Collection<String>,
        fiches: Map<String, TicketFiche>,
        refuses: Set<String>,
    ): List<String> = pages.filter { !fiches.containsKey(it) && !refuses.contains(it) }.distinct()

    /**
     * Une proposition par capture, dans l'ordre reçu.
     *
     * @param nomsPris bases de noms déjà occupées (fichiers du dossier `scans/`, captures du
     *   groupe) : une proposition ne doit jamais écraser un fichier existant — `CaptureRename`
     *   suffixerait silencieusement, l'écran doit montrer le nom **réellement** appliqué.
     */
    fun propositions(
        captures: List<CaptureNdfGroupe>,
        nomsPris: Collection<String> = emptyList(),
    ): List<NomPropose> {
        val pris = nomsPris.map { baseDe(it) }.toMutableSet()
        return captures.map { c ->
            val courant = baseDe(c.nom)
            if (NdfName.estNomNdf(c.nom)) {
                return@map NomPropose(c.nom, null, "déjà au format")
            }
            val base = NdfName.proposer(c.texteOcr, c.dateDefaut, c.ville)
                ?: return@map NomPropose(c.nom, null, "date ou lieu illisible")
            // La base courante est « prise » par elle-même : on la réserve pour que deux captures
            // ne reçoivent jamais le même nom dans le lot.
            val libre = nomLibre(base, pris + courant)
            pris += libre
            NomPropose(c.nom, libre.takeIf { it != courant })
        }
    }

    /** `base`, puis `base_2`, `base_3`… jusqu'à un nom absent de [pris]. */
    fun nomLibre(base: String, pris: Set<String>): String {
        val b = baseDe(base)
        if (b !in pris) return b
        var i = 2
        while ("${b}_$i" in pris) i++
        return "${b}_$i"
    }

    /** Base d'un nom de fichier (extension retirée). */
    fun baseDe(nom: String): String = nom.substringBeforeLast('.', nom).trim()
}
