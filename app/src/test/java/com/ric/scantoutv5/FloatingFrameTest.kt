package com.ric.scantoutv5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Cadre flottant piloté au gyro — logique PURE (aucune dépendance Android) : seuil de « geste
 * franc », intégration du flux, friction, inertie, clamp avec marge et recentrage au double tap.
 *
 * Ces tests portent sur les grandeurs qui décident du ressenti : « pas de dérive au repos » et
 * « le cadre suit le contenu sur un geste franc » sont des propriétés de l'intégrateur, pas de
 * l'écran.
 */
class FloatingFrameTest {

    private val viewW = 1080f
    private val viewH = 2340f
    private val frameMs = 16.6667f

    /** Un pas complet (16,7 ms) avec un flux donné. */
    private fun FloatingFrame.step(
        flowDx: Float = 0f,
        flowDy: Float = 0f,
        decisive: Boolean = false,
        attractX: Float? = null,
        attractY: Float? = null
    ) = step(frameMs, viewW, viewH, flowDx, flowDy, decisive, attractX, attractY)

    // --- (c) seuil « geste franc » -------------------------------------------------------------

    @Test
    fun seuil_de_geste_franc_accepte_une_rotation_naturelle_du_poignet() {
        // Rotation lente normale de la main (0,8–1,0 rad/s) : le cadre doit suivre.
        assertTrue(FloatingFramePolicy.isDecisive(0.80f))
        assertTrue(FloatingFramePolicy.isDecisive(1.00f))
        // Visée fine / main qui tremble / marche : rien ne bouge.
        assertFalse(FloatingFramePolicy.isDecisive(0.60f))
        assertFalse(FloatingFramePolicy.isDecisive(0.74f))
        assertEquals(0.75f, FloatingFramePolicy.DECISIVE_RAD_S, 1e-4f)
        assertEquals(0.50f, FloatingFramePolicy.DECISIVE_EXIT_RAD_S, 1e-4f)
    }

    @Test
    fun hysteresis_garde_le_suivi_engage_jusqu_au_seuil_de_sortie() {
        val g = DecisiveGate()
        // Sous le seuil d'ENTRÉE : jamais de suivi, même à 0,70 rad/s soutenu.
        repeat(20) { assertFalse(g.update(0.70f)) }
        // Geste franc : engagement.
        assertTrue(g.update(0.80f))
        // Décélération : le suivi reste actif au-dessus du seuil de sortie (pas de saccade).
        assertTrue(g.update(0.60f))
        assertTrue(g.update(0.55f))
        assertTrue(g.update(0.51f))
        // Sous 0,50 rad/s : extinction.
        assertFalse(g.update(0.49f))
        // Réengagement impossible sans repasser 0,75.
        assertFalse(g.update(0.70f))
        assertTrue(g.update(0.76f))
        // reset() (verrou acquis, sortie de RECHERCHE) : la porte repart à l'arrêt.
        g.reset()
        assertFalse(g.update(0.70f))
    }

    @Test
    fun sous_le_seuil_aucun_mouvement_meme_avec_un_flux_parasite() {
        val f = FloatingFrame()
        // Visée fine : le flux gyro « bouge » un peu mais l'appareil n'a pas fait de geste franc.
        repeat(60) { f.step(flowDx = 3f, flowDy = -2f, decisive = false) }
        assertEquals(0f, f.dx, 0.001f)
        assertEquals(0f, f.dy, 0.001f)
        assertFalse(f.isDisplaced())
    }

    // --- (a) intégration offset / friction ----------------------------------------------------

    @Test
    fun geste_franc_deplace_le_cadre_du_flux_du_contenu() {
        val f = FloatingFrame()
        f.step(flowDx = 100f, flowDy = 40f, decisive = true)
        // Friction 8 % appliquée à la vitesse injectée : ~92 px pour un flux de 100 px.
        assertEquals(92f, f.dx, 0.5f)
        assertEquals(36.8f, f.dy, 0.5f)
        assertTrue(f.isDisplaced())
    }

    @Test
    fun friction_ecrete_la_vitesse_de_8_pour_cent_par_frame() {
        val f = FloatingFrame()
        f.step(flowDx = 100f, decisive = true)
        val v0 = f.vx
        f.step() // plus de geste : seule l'inertie porte
        assertEquals(v0 * 0.92f, f.vx, v0 * 0.001f)
    }

    @Test
    fun inertie_s_eteint_par_friction_de_8_pour_cent_par_frame() {
        val f = FloatingFrame()
        f.step(flowDx = 20f, decisive = true)
        val v0 = f.vx
        val atGesture = f.dx
        repeat(18) { f.step() }
        // 8 % de vitesse perdue par frame de référence (60 Hz) : v(18) = v0 × 0,92^18 ≈ 0,22 × v0.
        assertEquals(v0 * Math.pow(0.92, 18.0).toFloat(), f.vx, v0 * 0.02f)
        // L'inertie ajoute du déplacement mais elle s'éteint : elle ne « continue » pas la scène.
        assertTrue(f.dx > atGesture)
        assertTrue("dx=${f.dx}", f.dx < atGesture + 400f)
    }

    @Test
    fun une_rotation_continue_ne_fait_pas_diverger_l_offset() {
        val f = FloatingFrame()
        // 100 frames à flux constant : la position suit le contenu frame par frame, sans emballement.
        repeat(100) { f.step(flowDx = 1f, decisive = true) }
        assertEquals(92f, f.dx, 8f)
    }

    @Test
    fun clamp_avec_marge_le_reticule_reste_visible() {
        val f = FloatingFrame()
        repeat(600) { f.step(flowDx = 200f, flowDy = 200f, decisive = true) }
        val margin = maxOf(
            FloatingFramePolicy.MIN_MARGIN_PX,
            FloatingFramePolicy.MARGIN_RATIO * minOf(viewW, viewH)
        )
        assertTrue(f.dx <= viewW / 2f - margin + 0.5f)
        assertTrue(f.dy <= viewH / 2f - margin + 0.5f)
        // Une fois collé au bord, la vitesse ne pousse plus (pas de re-départ brutal).
        assertEquals(0f, f.vx, 0.001f)
    }

    /**
     * « Rester sur l'image » inclut ce qui est DESSINÉ : le réticule occupe 48 dp autour de son
     * centre (rayon 34 dp + chevron 14 dp). Sur un écran 3× l'écran passe donc 144 px comme marge
     * minimale — avec un plancher de 48 px, les chevrons sortaient de l'image près des bords.
     */
    @Test
    fun la_marge_de_clamp_couvre_le_reticule_dessine() {
        val f = FloatingFrame(minMarginPx = 144f)
        repeat(600) { f.step(flowDx = 200f, flowDy = 200f, decisive = true) }
        assertEquals(viewH / 2f - 144f, f.dy, 1f)
        assertEquals(viewW / 2f - 144f, f.dx, 1f)
        assertTrue("chevrons hors image : dy=${f.dy}", f.dy <= viewH / 2f - 144f + 0.5f)
    }

    /**
     * Changement de format après reset d'orientation (portrait 1080×2340 → paysage 1280×720) : les
     * bornes sont recalculées et l'offset est ramené DANS LA MÊME FRAME, sans attendre qu'un geste
     * le repousse.
     */
    @Test
    fun une_vue_plus_petite_ramene_immediatement_le_cadre_dans_l_image() {
        val f = FloatingFrame()
        repeat(600) { f.step(frameMs, 1080f, 2340f, 200f, 200f, decisive = true) }
        assertEquals(2340f / 2f - 108f, f.dy, 1f) // collé en bas de la vue portrait
        // Vue paysage, aucun geste : le clamp doit agir seul.
        f.step(frameMs, 1280f, 720f, 0f, 0f, decisive = false)
        val margin = maxOf(FloatingFramePolicy.MIN_MARGIN_PX, 0.10f * 720f)
        assertTrue("dy=${f.dy}", abs(f.dy) <= 720f / 2f - margin + 0.5f)
        assertTrue("dx=${f.dx}", abs(f.dx) <= 1280f / 2f - margin + 0.5f)
    }

    /**
     * Au bord, la vitesse qui POUSSE contre le bord est annulée ; celle qui RAMÈNE est conservée.
     * L'ancienne règle les annulait toutes les deux, si bien qu'un cadre posé au bord ne revenait
     * que sur un nouveau geste franc — « je n'arrive pas à ramener le cadre » (device S25).
     */
    @Test
    fun au_bord_l_inertie_qui_ramene_le_cadre_est_conservee() {
        val f = FloatingFrame()
        repeat(600) { f.step(flowDy = -200f, decisive = true) }
        assertEquals(-f.maxDy, f.dy, 1f)
        assertEquals("poussée vers le bord : vitesse annulée", 0f, f.vy, 0.001f)
        // Geste inverse d'une frame, puis plus rien : l'inertie doit continuer à ramener le cadre.
        f.step(flowDy = 40f, decisive = true)
        val afterGesture = f.dy
        assertTrue(afterGesture > -f.maxDy)
        f.step()
        assertTrue("le cadre doit revenir : ${f.dy} vs $afterGesture", f.dy > afterGesture)
    }

    /**
     * Une cible de snap HORS bornes (candidat projeté près du bord) ne doit pas laisser le cadre en
     * `snapping` indéfiniment : dans cet état, plus rien ne le pilote (ni gyro, ni aimant).
     */
    @Test
    fun une_cible_de_snap_hors_bornes_finit_par_se_caler() {
        val f = FloatingFrame()
        f.step() // installe les bornes (vue 1080×2340)
        val maxX = f.maxDx
        f.snapTo(maxX + 800f, 5000f)
        assertTrue(f.snapping)
        repeat(60) { f.step() }
        assertFalse("snapping bloqué : le cadre ne suivrait plus rien", f.snapping)
        assertTrue("dx=${f.dx} hors bornes ${f.maxDx}", abs(f.dx) <= maxX + 0.5f)
    }

    @Test
    fun vue_inconnue_ne_deplace_rien() {
        val f = FloatingFrame()
        f.step(frameMs, 0f, 0f, 50f, 50f, decisive = true)
        assertEquals(0f, f.dx, 0f)
    }

    // --- recentrage (double tap) --------------------------------------------------------------

    @Test
    fun recentrage_ramene_au_centre_en_200_ms() {
        val f = FloatingFrame()
        repeat(10) { f.step(flowDx = 40f, decisive = true) }
        assertTrue(f.isDisplaced())
        val start = f.dx
        f.recenter()
        assertTrue(f.recentering)
        repeat(12) { f.step() } // ~200 ms : l'essentiel du retour est fait
        assertTrue("reste ${f.dx} sur $start", kotlin.math.abs(f.dx) < start * 0.08f)
        repeat(12) { f.step() } // ~400 ms : recentrage terminé, plus d'animation
        assertEquals(0f, f.dx, 1.5f)
        assertEquals(0f, f.dy, 1.5f)
        assertFalse(f.recentering)
        assertFalse(f.snapping)
    }

    @Test
    fun reset_immediat_efface_offset_et_vitesse() {
        val f = FloatingFrame()
        repeat(5) { f.step(flowDx = 50f, flowDy = -20f, decisive = true) }
        f.reset()
        assertEquals(0f, f.dx, 0f)
        assertEquals(0f, f.dy, 0f)
        assertEquals(0f, f.speed(), 0f)
        assertFalse(f.snapping)
    }

    // --- (b) aimantation sur un filet ---------------------------------------------------------

    @Test
    fun aimantation_ramene_le_cadre_sur_le_filet() {
        val f = FloatingFrame()
        val target = 120f
        // Le cadre est à ~92 px ; le filet est à 120 px : le rappel doit converger dessus, sans
        // saut (il glisse), même sans geste franc.
        f.step(flowDx = 100f, decisive = true)
        repeat(90) { f.step(attractX = target) }
        assertEquals(target, f.dx, 1.5f)
        assertEquals(0f, f.dy, 0.001f)
    }

    /**
     * Accroche NETTE ET VISIBLE (retour Ric : « le guide n'accroche pas ») : 30 % de l'écart
     * rattrapé par frame, soit un calage en ~0,12 s — assez rapide pour être lu comme un aimant,
     * assez progressif pour ne pas être un saut (une frame ne fait pas plus d'un tiers de l'écart).
     */
    @Test
    fun aimantation_rattrape_l_essentiel_de_l_ecart_en_0_12_s() {
        val f = FloatingFrame()
        f.step(flowDx = 100f, decisive = true)
        val start = f.dx
        val target = 400f
        val gap = target - start
        f.step(attractX = target)
        val first = (f.dx - start) / gap
        assertTrue("1re frame = $first × l'écart : c'est un saut", first < 0.35f)
        assertTrue("1re frame = $first × l'écart : accroche trop molle", first > 0.25f)
        repeat(6) { f.step(attractX = target) } // 7 frames au total ≈ 117 ms
        assertTrue("reste ${(target - f.dx) / gap} de l'écart", (target - f.dx) / gap < 0.10f)
    }

    @Test
    fun rayon_d_accroche_elargi_a_13_pour_cent_de_la_diagonale() {
        assertEquals(0.13f, FloatingFramePolicy.ATTRACT_DIST_RATIO, 1e-6f)
        // Le rayon d'acceptation du VERROU sur un candidat reste indépendant et inchangé.
        assertEquals(0.10f, MagneticSnap.SNAP_DIST_RATIO, 1e-6f)
    }

    @Test
    fun aimantation_sans_filet_ne_deplace_pas_un_cadre_immobile() {
        val f = FloatingFrame()
        repeat(90) { f.step(attractX = null, attractY = null) }
        assertEquals(0f, f.dx, 0f)
        assertEquals(0f, f.dy, 0f)
    }

    /**
     * DÉCROCHAGE SANS SAUT (bug device S25 : « si je descends et qu'il décroche, il part en haut »).
     *
     * Pendant l'aimantation, le filet tient l'axe et la vitesse gyro de CET axe ne doit pas
     * s'accumuler : sinon elle est restituée d'un bloc à la frame où le filet disparaît.
     */
    @Test
    fun decrochage_du_filet_ne_projette_pas_le_cadre() {
        val f = FloatingFrame()
        f.step(flowDx = 100f, decisive = true)
        // L'utilisateur pivote (le contenu monte, flowDy < 0) alors qu'un filet horizontal tient y.
        repeat(30) { f.step(flowDy = -12f, decisive = true, attractY = 0f) }
        assertEquals("la vitesse de l'axe aimanté doit être nulle", 0f, f.vy, 0.001f)
        val atRelease = f.dy
        // Décrochage : plus d'aimant, la main s'arrête.
        f.step(flowDy = 0f, decisive = false)
        assertEquals("saut au décrochage", 0f, f.dy - atRelease, 0.5f)
        // Et aucune inertie résiduelle ne le fait dériver sur les frames suivantes.
        repeat(10) { f.step(flowDy = 0f, decisive = false) }
        assertEquals("dérive après décrochage", 0f, f.dy - atRelease, 0.5f)
    }

    @Test
    fun l_axe_non_aimante_continue_de_suivre_le_contenu() {
        val f = FloatingFrame()
        // Filet horizontal (y tenu) : l'axe x doit continuer de suivre le geste.
        f.step(flowDx = 100f, flowDy = -12f, decisive = true, attractY = 0f)
        assertTrue("x doit suivre : dx=${f.dx}", f.dx > 50f)
        assertEquals(0f, f.dy, 0.5f)
    }

    // --- Avenant 3 : reset d'orientation sur changement d'axe gravité --------------------------

    @Test
    fun axe_dominant_suit_la_gravite_projetee() {
        // Portrait tenu droit : gravité vers le bas de l'appareil (+y).
        assertEquals(1, OrientationResetPolicy.axisQuadrant(0f, 9.81f))
        // Paysage (rotation 90°) : gravité vers +x.
        assertEquals(0, OrientationResetPolicy.axisQuadrant(9.81f, 0f))
        // Portrait tête en bas / paysage dans l'autre sens.
        assertEquals(3, OrientationResetPolicy.axisQuadrant(0f, -9.81f))
        assertEquals(2, OrientationResetPolicy.axisQuadrant(-9.81f, 0f))
        // Téléphone à plat : aucune gravité dans le plan ⇒ axe inconnu (aucun reset).
        assertNull(OrientationResetPolicy.axisQuadrant(0.3f, -0.4f))
    }

    @Test
    fun changement_portrait_paysage_declenche_un_seul_reset() {
        val r = OrientationAxisReset()
        // Première mesure : installe la référence, ne recentre pas.
        assertFalse(r.update(0f, 9.81f, 1_000L))
        assertFalse(r.update(0f, 9.81f, 1_016L))
        // Passage en paysage (axe +x) : un reset.
        assertTrue(r.update(9.81f, 0f, 2_000L))
        // L'axe ne change plus : aucun reset supplémentaire.
        assertFalse(r.update(9.81f, 0.1f, 2_016L))
        assertFalse(r.update(9.81f, -0.1f, 2_032L))
    }

    @Test
    fun fremissement_autour_de_la_limite_ne_recentre_pas_en_boucle() {
        val r = OrientationAxisReset()
        assertFalse(r.update(0f, 9.81f, 1_000L))
        // 40° d'écart : sous le seuil de 45°, l'axe dominant n'a pas changé.
        val gx40 = 9.81f * kotlin.math.sin(Math.toRadians(40.0)).toFloat()
        val gy40 = 9.81f * kotlin.math.cos(Math.toRadians(40.0)).toFloat()
        assertFalse(r.update(gx40, gy40, 1_100L))
        // Bascule franche : un reset…
        assertTrue(r.update(9.81f, 0f, 1_200L))
        // …puis retour immédiat (< 600 ms) : le garde-fou anti-rafale le supprime.
        assertFalse(r.update(0f, 9.81f, 1_300L))
        // Passé le délai, une nouvelle bascule redevient légitime.
        assertTrue(r.update(9.81f, 0f, 2_000L))
    }

    @Test
    fun roulis_tenu_autour_de_45_degres_ne_recentre_pas_en_boucle() {
        // Revue B3-b : la quantification à 90° n'a aucune mémoire — à ~45° de roulis, le quadrant
        // basculait à chaque frame et le recentrage repartait à chaque fenêtre de 600 ms. La bande
        // morte (45° + 6°) exige de s'écarter FRANCHEMENT du centre de l'axe courant.
        val r = OrientationAxisReset()
        assertFalse(r.update(0f, 9.81f, 1_000L))          // référence : axe +y (90°)
        // 40° de gravité depuis +x ⇒ 50° d'écart au centre de l'axe : dans la bande morte.
        fun g(degFromX: Double): Pair<Float, Float> {
            val rad = Math.toRadians(degFromX)
            return (9.81f * kotlin.math.cos(rad).toFloat()) to (9.81f * kotlin.math.sin(rad).toFloat())
        }
        val (gx40, gy40) = g(50.0)
        assertFalse(r.update(gx40, gy40, 1_100L))
        // Insister en franchissant la limite de 45° de quantification : toujours rien.
        val (gx44, gy44) = g(44.0)
        repeat(20) { assertFalse(r.update(gx44, gy44, 1_200L + it * 1_000L)) }
        val (gx38, gy38) = g(38.0)
        // 52° d'écart : hors bande morte ⇒ le changement d'axe est enfin légitime.
        assertTrue(r.update(gx38, gy38, 40_000L))
    }

    @Test
    fun telephone_a_plat_remet_la_reference_sans_recentrer() {
        val r = OrientationAxisReset()
        assertFalse(r.update(0f, 9.81f, 1_000L))
        // À plat : axe inconnu, pas de reset…
        assertFalse(r.update(0f, 0.5f, 1_100L))
        // …et la mesure suivante réinstalle la référence sans recentrer une seconde fois.
        assertFalse(r.update(9.81f, 0f, 1_200L))
        assertTrue(r.update(0f, 9.81f, 2_000L))
    }

    // --- Threads (revue B3-a) : recenter() arrive du thread CAPTEUR ------------------------------
    //
    // `OrientationAxisReset` appelle `FloatingFrame.recenter()` depuis l'écouteur de capteurs alors
    // que `step()` tourne sur la boucle de dessin. Sans synchronisation, un recentrage pouvait
    // tomber au milieu d'un pas d'intégration (snapping/target/dx incohérents, voire un
    // `snapping = true` qui ne s'éteint jamais). Les mutateurs sont `@Synchronized` et les champs
    // publiés `@Volatile` : l'invariant de clamp doit tenir sous cette concurrence.

    @Test
    fun recenter_depuis_le_thread_capteur_ne_casse_pas_l_integration() {
        val f = FloatingFrame()
        val errors = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        val stop = java.util.concurrent.atomic.AtomicBoolean(false)
        val worker = Thread {
            try {
                while (!stop.get()) {
                    f.recenter()
                    Thread.yield()
                }
            } catch (t: Throwable) {
                errors.add(t)
            }
        }
        worker.start()
        try {
            repeat(2000) {
                f.step(16.7f, viewW, viewH, flowDx = 40f, flowDy = -25f, decisive = true)
                assertTrue("dx=${f.dx} maxDx=${f.maxDx}", abs(f.dx) <= f.maxDx + 0.01f)
                assertTrue("dy=${f.dy} maxDy=${f.maxDy}", abs(f.dy) <= f.maxDy + 0.01f)
                assertTrue(f.dx.isFinite() && f.dy.isFinite())
            }
        } finally {
            stop.set(true)
            worker.join(2_000)
        }
        assertTrue("exceptions en concurrence : ${errors.toList()}", errors.isEmpty())
    }
}
