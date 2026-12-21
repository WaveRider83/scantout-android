package com.ric.scantoutv5.receipt

import java.text.Normalizer
import java.util.Locale

/**
 * Raison pour laquelle des fiches NDF sont signalées comme doublons.
 *
 * - [DATE_MONTANT_LIEU] : même date de ticket, même montant TTC (au centime) et même lieu/ville
 *   normalisé (deux captures du même ticket, ou un ticket photographié deux fois).
 * - [REFERENCE] : même référence externe non vide (ex. même n° de rapport WO).
 */
enum class RaisonDoublon { DATE_MONTANT_LIEU, REFERENCE }

/**
 * Un groupe de fiches NDF en double : au moins deux captures, triées par nom. Une capture
 * n'apparaît que dans un seul groupe (les groupes qui se recoupent sont fusionnés).
 */
data class GroupeDoublon(
    val cle: String,
    val captures: List<Pair<String, TicketFiche>>,
    val raison: RaisonDoublon,
)

/**
 * Détection et fusion **pures** des fiches NDF en double (carte NDF lot 4). Aucun import Android,
 * aucune I/O : testable en JVM.
 */
object NdfDoublons {

    /**
     * Groupes de fiches en double ([fiches] = clé capture → fiche). Déterminisme : clés et captures
     * triées par nom ; un groupe par composante connexe (union-find), donc chaque capture n'est
     * listée qu'une fois. Un groupe de moins de deux captures n'est jamais retourné.
     */
    fun doublons(fiches: Map<String, TicketFiche>): List<GroupeDoublon> {
        val noms = fiches.keys.sorted()
        if (noms.size < 2) return emptyList()

        // Clé → captures concernées. Deux familles de clés : date+montant+lieu, et référence.
        val cles = LinkedHashMap<String, MutableList<String>>()
        noms.forEach { nom ->
            val f = fiches.getValue(nom)
            cleDate(f)?.let { cles.getOrPut("date:$it") { mutableListOf() }.add(nom) }
            cleRef(f)?.let { cles.getOrPut("ref:$it") { mutableListOf() }.add(nom) }
        }
        val retenues = cles.filterValues { it.size >= 2 }
        if (retenues.isEmpty()) return emptyList()

        // Union-find simple : les groupes qui se recoupent (une capture à la fois même date/montant
        // et même référence) sont fusionnés en une seule composante.
        val parent = noms.associateWithTo(mutableMapOf()) { it }
        fun find(x: String): String {
            var r = x
            while (parent.getValue(r) != r) r = parent.getValue(r)
            var c = x
            while (parent.getValue(c) != r) {
                val suivant = parent.getValue(c)
                parent[c] = r
                c = suivant
            }
            return r
        }
        fun union(a: String, b: String) {
            val ra = find(a)
            val rb = find(b)
            if (ra == rb) return
            // Le plus petit nom devient racine : racine déterministe.
            if (ra < rb) parent[rb] = ra else parent[ra] = rb
        }
        retenues.values.forEach { liste -> liste.drop(1).forEach { union(liste.first(), it) } }

        val concernes = noms.filter { n -> retenues.values.any { n in it } }
        val composantes = concernes.groupBy { find(it) }
        return composantes.values.map { liste ->
            val tries = liste.sorted()
            val refs = tries.map { cleRef(fiches.getValue(it)) }
            val refCommune = refs.firstOrNull { it != null }?.takeIf { r -> refs.all { it == r } }
            val raison = if (refCommune != null) RaisonDoublon.REFERENCE else RaisonDoublon.DATE_MONTANT_LIEU
            val cle = if (refCommune != null) {
                "ref:$refCommune"
            } else {
                retenues.keys.filter { k -> k.startsWith("date:") && retenues.getValue(k).any { it in tries } }.minOrNull()
                    ?: "doublon:${tries.joinToString("+")}"
            }
            GroupeDoublon(cle, tries.map { it to fiches.getValue(it) }, raison)
        }.sortedBy { it.cle }
    }

    /**
     * Fusion **pure** : la fiche [gardee] est conservée telle quelle (mêmes statut, notes
     * dynamiques [TicketFiche.champs], [TicketFiche.link]) et ses champs vides sont remplis par la
     * première valeur non vide trouvée dans [autres]. Une valeur déjà renseignée sur la gardée
     * n'est **jamais** écrasée.
     */
    fun fusionner(gardee: TicketFiche, autres: List<TicketFiche>): TicketFiche {
        if (autres.isEmpty()) return gardee
        val sources = listOf(gardee) + autres
        fun texte(choix: (TicketFiche) -> String?): String? =
            choix(gardee)?.takeIf { it.isNotBlank() }
                ?: sources.firstNotNullOfOrNull { choix(it)?.takeIf { s -> s.isNotBlank() } }
        fun <T : Any> valeur(choix: (TicketFiche) -> T?): T? =
            choix(gardee) ?: sources.firstNotNullOfOrNull { choix(it) }
        return gardee.copy(
            date = valeur { it.date },
            heure = valeur { it.heure },
            lieu = texte { it.lieu },
            ville = texte { it.ville },
            type = texte { it.type },
            ttc = valeur { it.ttc?.takeIf { v -> v.isFinite() } },
            carte = valeur { it.carte },
            tvaParTaux = gardee.tvaParTaux.ifEmpty {
                sources.firstNotNullOfOrNull { it.tvaParTaux.takeIf { l -> l.isNotEmpty() } } ?: emptyList()
            },
            refExterne = texte { it.refExterne },
            noteAnomalie = texte { it.noteAnomalie },
        )
    }

    // ---------------------------------------------------------------- clés & normalisation

    /** Clé « date | centimes | lieu normalisé » ; `null` si date, montant ou lieu manque. */
    private fun cleDate(f: TicketFiche): String? {
        val date = f.date ?: return null
        val ttc = f.ttc?.takeIf { it.isFinite() } ?: return null
        val lieu = normaliser(f.lieu).ifBlank { normaliser(f.ville) }
        if (lieu.isBlank()) return null
        val centimes = Math.round(ttc * 100.0)
        return "$date|$centimes|$lieu"
    }

    /** Clé « référence normalisée » ; `null` si vide. */
    private fun cleRef(f: TicketFiche): String? = normaliser(f.refExterne).ifBlank { null }

    /** Trim, majuscules, sans accents, espaces multiples réduits à un seul. */
    private fun normaliser(s: String?): String {
        val n = Normalizer.normalize(s.orEmpty().trim(), Normalizer.Form.NFD)
        return n.replace(Regex("\\p{M}+"), "")
            .uppercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
    }
}
