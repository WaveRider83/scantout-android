package com.ric.scantoutv5

/**
 * Lecture d'un numéro de série dans un texte OCR, guidée par les formats RÉELLEMENT présents
 * dans la base.
 *
 * Le problème : « X11AB2CD34E » est un SN valide, mais l'OCR colle parfois le mot d'avant au
 * numéro (« ABCDEFGHTEST123456789 »), et prendre le token le plus long donne alors un faux.
 *
 * La règle : on ne reconnaît pas « un token qui ressemble à un SN » dans l'abstrait, on reconnaît
 * **une forme** observée dans la base. Une forme est la silhouette du numéro : chaque lettre
 * devient A, chaque chiffre devient 9. « X11AB2CD34E » et « Z22QW3ER45T » partagent donc
 * la même forme, et un mot comme « ABCDEFGH » n'en a aucune.
 *
 * Objet pur, testable en JVM.
 */
object SnFormat {

    /** Longueurs retenues pour un candidat : un SN plus court qu'une plaque, plus long qu'une référence. */
    const val MIN_LEN = 8
    const val MAX_LEN = 24

    /**
     * Silhouette d'un numéro : A pour une lettre, 9 pour un chiffre, la casse est ignorée. Renvoie
     * null si la chaîne n'est pas candidate (trop courte, trop longue, autre chose qu'alphanumérique).
     */
    fun shapeOf(token: String): String? {
        val t = token.trim()
        if (t.length !in MIN_LEN..MAX_LEN) return null
        val sb = StringBuilder(t.length)
        for (c in t) {
            when {
                c.isDigit() -> sb.append('9')
                c.isLetter() -> sb.append('A')
                else -> return null
            }
        }
        // Un SN est mixte : tout chiffres (un numéro de facture) ou tout lettres (un mot) ne l'est pas.
        if (!sb.contains('9') || !sb.contains('A')) return null
        return sb.toString()
    }

    /** Formes présentes parmi les SN de la base — c'est le « format par défaut » de Ric. */
    fun shapesOf(knownSns: Collection<String?>): Set<String> =
        knownSns.mapNotNull { it?.let { s -> shapeOf(s) } }.toSet()

    /**
     * Découpe un texte en tokens alphanumériques et renvoie ceux dont la forme figure parmi les
     * formes connues. Les séparateurs (/ . - _ espace) coupent : c'est ce qui évite de coller un
     * mot au numéro.
     */
    fun candidates(text: String?, knownShapes: Set<String>): List<String> {
        if (text.isNullOrBlank() || knownShapes.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        val lengths = knownShapes.map { it.length }.distinct().filter { it in MIN_LEN..MAX_LEN }
        val re = Regex("[A-Za-z0-9]{$MIN_LEN,$MAX_LEN}")
        for (m in re.findAll(text)) {
            val tok = m.value
            // Le token entier, s'il a la bonne silhouette.
            val shape = shapeOf(tok)
            if (shape != null && shape in knownShapes) out.add(tok.uppercase())
            // …et les fenêtres de la longueur attendue : l'OCR ou la saisie collent souvent le mot
            // d'avant au numero (« machineX1Y2Z3ABC45678D »). Le numero reste intact a l'interieur.
            for (len in lengths) {
                if (tok.length <= len) continue
                for (i in 0..tok.length - len) {
                    val sub = tok.substring(i, i + len)
                    val sh = shapeOf(sub) ?: continue
                    if (sh in knownShapes) out.add(sub.uppercase())
                }
            }
        }
        return out.toList()
    }

    /**
     * Choisit le SN d'une page.
     *
     * 1. parmi les tokens dont la forme existe dans la base, on garde ceux que [exists] retrouve
     *    réellement dans la table — c'est la vérification qui fait foi, pas la ressemblance ;
     * 2. si plusieurs candidats différents existent, on ne tranche pas : deux numéros réels, c'est
     *    deux pages ou une erreur, et c'est à l'utilisateur de le dire ;
     * 3. si aucun n'existe mais qu'un seul candidat a la bonne forme, on le propose quand même :
     *    il sera signalé « introuvable en base ».
     */
    fun pick(
        text: String?,
        knownShapes: Set<String>,
        exists: (String) -> Boolean,
    ): String? {
        val cands = candidates(text, knownShapes)
        if (cands.isEmpty()) return null
        val found = cands.filter(exists)
        if (found.size == 1) return found.first()
        if (found.size > 1) return null
        return cands.singleOrNull()
    }
}
