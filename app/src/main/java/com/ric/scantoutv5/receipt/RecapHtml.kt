package com.ric.scantoutv5.receipt

import java.util.Locale

/**
 * Récapitulatif HTML d'un partage (carte [NDF 11]) — **Kotlin pur** : aucun import Android, aucun
 * WebView. Le HTML est produit ici, l'appelant n'apporte que des données déjà lues (image en data
 * URI base64, fiche NDF, notes dynamiques, texte OCR).
 *
 * Modèle inspiré du récap notes-frais de Ric : image à côté des informations, montant TTC, TVA
 * **par taux**, paiement, notes ; totaux en tête ; ordre chronologique groupé par mois quand les
 * fiches portent une date.
 *
 * Règles :
 * - tout texte utilisateur est échappé ([echapper]) — un OCR ne doit jamais injecter de balise ;
 * - un bloc vide n'est jamais rendu (pas de « Notes : » sans valeur) ;
 * - les fiches sans date sont regroupées dans une section « Sans date », jamais datées d'office.
 */
data class HtmlCapture(
    val nom: String,
    /** Image déjà encodée, `data:image/jpeg;base64,…` ; `null` = pas d'image rendue. */
    val imageDataUri: String? = null,
    val fiche: TicketFiche? = null,
    val notes: List<TicketChamp> = emptyList(),
    /** Texte OCR de la capture ; `null` ou blanc = bloc OCR omis. */
    val ocr: String? = null,
    /** Date d'affichage préformatée pour le format « capture » (EXIF/mtime, jamais la fiche NDF). */
    val dateLabel: String? = null,
    /** Date de la capture (EXIF/mtime) quand il n'y a pas de fiche datée : sert au tri chronologique. */
    val dateCapture: java.time.LocalDate? = null,
    /** Champs de la fiche de la capture (modèle « fiche capture » du groupe parent). */
    val champs: List<Pair<String, String>> = emptyList(),
)

/** Un groupe du partage. [titre] `null` = sélection sans regroupement (pas d'en-tête). */
data class HtmlSection(
    val titre: String?,
    val notes: String?,
    val captures: List<HtmlCapture>,
    /** Champs de la fiche du groupe (modèle « fiche groupe », valeurs de la base). */
    val champs: List<Pair<String, String>> = emptyList(),
)

/** Un groupe du récap une fois trié par mois. [mois] `null` = section « Sans date ». */
data class HtmlMois(val libelle: String, val captures: List<HtmlCapture>)

object RecapHtml {

    private val MOIS_FR = java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)

    /** Échappement HTML minimal mais suffisant : `&` d'abord, puis les délimiteurs. */
    fun echapper(texte: String): String = buildString(texte.length + 16) {
        texte.forEach { c ->
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }

    /** « 12,40 € » ; « — » quand le montant n'est pas renseigné. */
    fun montant(v: Double?): String =
        if (v == null || !v.isFinite()) "—" else String.format(Locale.FRANCE, "%.2f €", v)

    /** « 20 % », « 5,5 % » — jamais de décimale inutile. */
    fun pourcent(taux: Double): String =
        if (taux.isFinite() && taux == Math.floor(taux)) "${taux.toInt()} %"
        else String.format(Locale.FRANCE, "%.1f %%", taux)

    fun dateHeure(fiche: TicketFiche): String {
        val date = fiche.date?.let { d ->
            String.format(Locale.FRANCE, "%02d/%02d/%04d", d.dayOfMonth, d.monthValue, d.year)
        } ?: "date ?"
        val heure = fiche.heure?.let { h -> String.format(Locale.FRANCE, "%02d:%02d", h.hour, h.minute) }
        return if (heure != null) "$date · $heure" else date
    }

    /**
     * Groupe les captures par mois, **du plus ancien au plus récent** (décision Ric 21/12/2026),
     * chronologique à l'intérieur (date, puis heure, captures sans heure en fin de journée). Les
     * captures sans fiche datée vont dans « Sans date » en dernier, triées par date de capture
     * (EXIF/mtime) quand elle est connue. Ordre stable entre captures de même date (ordre d'entrée).
     */
    fun grouperParMois(captures: List<HtmlCapture>): List<HtmlMois> {
        // Index d'entrée conservé comme départage stable entre captures de même date/heure.
        val (datees, sansDate) = captures.withIndex().partition { it.value.fiche?.date != null }
        val parMois = LinkedHashMap<java.time.YearMonth, MutableList<IndexedValue<HtmlCapture>>>()
        datees.sortedWith(
            compareBy(
                { it.value.fiche!!.date },
                { it.value.fiche!!.heure ?: java.time.LocalTime.MAX },
                { it.index },
            )
        ).forEach { e -> parMois.getOrPut(java.time.YearMonth.from(e.value.fiche!!.date!!)) { mutableListOf() }.add(e) }
        val out = parMois.entries.sortedBy { it.key }.map { (mois, liste) ->
            val brut = mois.format(MOIS_FR)
            HtmlMois(brut.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.FRENCH) else it.toString() },
                liste.map { it.value })
        }.toMutableList()
        if (sansDate.isNotEmpty()) {
            val tries = sansDate.sortedWith(
                compareBy({ it.value.dateCapture ?: java.time.LocalDate.MAX }, { it.index })
            )
            out += HtmlMois("Sans date", tries.map { it.value })
        }
        return out
    }

    /**
     * Tri chronologique « date réelle du ticket » : captures avec fiche datée d'abord (date, puis
     * heure, sans heure en fin de journée), captures sans date de fiche ensuite triées par date
     * de capture (EXIF/mtime), sans date en dernier. Ordre d'entrée conservé à égalité. Même règle
     * que [grouperParMois], à plat, pour le rendu « capture ».
     */
    fun trierChronologiquement(captures: List<HtmlCapture>): List<HtmlCapture> {
        val (datees, sansDate) = captures.withIndex().partition { it.value.fiche?.date != null }
        val triees = datees.sortedWith(
            compareBy(
                { it.value.fiche!!.date },
                { it.value.fiche!!.heure ?: java.time.LocalTime.MAX },
                { it.index },
            )
        )
        val sansDateTri = sansDate.sortedWith(
            compareBy({ it.value.dateCapture ?: java.time.LocalDate.MAX }, { it.index })
        )
        return (triees + sansDateTri).map { it.value }
    }

    /**
     * Date affichée sur une cellule du style « capture » : la date du **ticket** (fiche) si elle
     * existe, sinon la date de capture (EXIF/mtime) préformatée par l'appelant.
     */
    fun dateLabelCapture(c: HtmlCapture): String? =
        c.fiche?.date?.let { d -> String.format(Locale.FRANCE, "%02d/%02d/%04d", d.dayOfMonth, d.monthValue, d.year) }
            ?: c.dateLabel

    /**
     * Styles et script partagés par les deux rendus : bouton de copie à côté de chaque OCR et
     * visionneuse d'image (plein écran, glisser d'une capture à l'autre, pincer ou double-taper
     * pour zoomer, enregistrer). Aucune ressource externe : le fichier reste autonome.
     */
    private const val CSS_UI = """
    .ocrbloc { position: relative; }
    .ocrbloc .copy { position: absolute; top: 6px; right: 6px; border: 1px solid #d1d5db; background: #fff;
                     color: #374151; border-radius: 6px; padding: 3px 9px; font-size: 11px; line-height: 1.4;
                     cursor: pointer; }
    .ocrbloc .copy.ok { background: #dcfce7; border-color: #86efac; color: #166534; }
    .ocrbloc pre.ocr { padding-right: 80px; }
    img.zoomable { cursor: zoom-in; }
    .dl { display: inline-block; align-self: flex-start; margin: 4px 0 0; padding: 3px 9px; font-size: 11px;
          line-height: 1.4; color: #0f766e; background: #f0fdfa; border: 1px solid #99f6e4;
          border-radius: 6px; text-decoration: none; }
    .dl:hover { background: #ccfbf1; }
    .dlbar { margin: 0 0 14px; font-size: 12px; }
    .dlbar a { font-weight: 600; }
    .valid { display: inline-flex; align-items: center; gap: 5px; font-size: 12px; color: #4b5563;
             margin: 2px 0; cursor: pointer; -webkit-user-select: none; user-select: none; }
    .valid input { width: 15px; height: 15px; margin: 0; accent-color: #16a34a; cursor: pointer; }
    .carte.valide, .cell.valide { border-color: #86efac; background: #f0fdf4; }
    #ov { position: fixed; inset: 0; z-index: 999; display: none; flex-direction: column;
          background: rgba(9, 11, 16, .97); color: #e5e7eb; }
    #ov.on { display: flex; }
    #ovbar { display: flex; align-items: center; gap: 10px; padding: 10px 14px; font-size: 12px; }
    #ovbar span { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    #ovbar button { border: 0; border-radius: 8px; padding: 9px 13px; font-size: 12px; background: #1f2937;
                    color: #e5e7eb; cursor: pointer; }
    #ovzone { flex: 1; overflow: hidden; touch-action: none; display: flex; align-items: center;
              justify-content: center; }
    #ovimg { max-width: 100%; max-height: 100%; transform-origin: center center; user-select: none;
             -webkit-user-drag: none; }
    """

    private const val JS_UI = """
    (function () {
      function texteDe(b) {
        var bl = b.closest ? b.closest('.ocrbloc') : null;
        var p = bl ? bl.querySelector('.ocr') : null;
        return p ? (p.textContent || '') : '';
      }
      function fini(b, ok) {
        b.textContent = ok ? 'Copié' : 'Réessayer';
        b.className = 'copy' + (ok ? ' ok' : '');
        setTimeout(function () { b.textContent = 'Copier'; b.className = 'copy'; }, 1400);
      }
      function copieAncienne(t, b) {
        var ta = document.createElement('textarea');
        ta.value = t; ta.setAttribute('readonly', '');
        ta.style.position = 'fixed'; ta.style.top = '-2000px';
        document.body.appendChild(ta); ta.select();
        var ok = false;
        try { ok = document.execCommand('copy'); } catch (e) { ok = false; }
        document.body.removeChild(ta); fini(b, ok);
      }
      window.sCopier = function (b) {
        var t = texteDe(b);
        if (navigator.clipboard && navigator.clipboard.writeText) {
          navigator.clipboard.writeText(t).then(function () { fini(b, true); },
                                               function () { copieAncienne(t, b); });
        } else { copieAncienne(t, b); }
      };

      // Case « Validée » par capture : état conservé dans localStorage (clé data-cle), sans
      // réseau ni storage requis — un stockage indisponible (file://, visionneuse) laisse la
      // case fonctionnelle le temps de la session, sans erreur.
      function boiteDe(el) { return el && el.closest ? el.closest('.carte, .cell') : null; }
      function poseValide(el) {
        var b = boiteDe(el);
        if (!b) return;
        if (el.checked) {
          if ((' ' + b.className + ' ').indexOf(' valide ') < 0) b.className = (b.className ? b.className + ' ' : '') + 'valide';
        } else {
          b.className = b.className.replace(/\s*\bvalide\b/g, '');
        }
      }
      window.sValid = function (el) {
        var cle = el.getAttribute('data-cle') || '';
        poseValide(el);
        try { localStorage.setItem(cle, el.checked ? '1' : '0'); } catch (e) {}
      };
      function restaureValid() {
        var cases = document.querySelectorAll ? document.querySelectorAll('input.validbox') : [];
        for (var i = 0; i < cases.length; i++) {
          var c = cases[i], v = null;
          try { v = localStorage.getItem(c.getAttribute('data-cle') || ''); } catch (e) { v = null; }
          if (v === '1' || v === 'true') { c.checked = true; poseValide(c); }
        }
      }

      var imgs = [], cur = 0, sc = 1, ox = 0, oy = 0, d0 = 0, x0 = 0, y0 = 0;
      function el(id) { return document.getElementById(id); }
      function pose() {
        el('ovimg').style.transform = 'translate(' + ox + 'px,' + oy + 'px) scale(' + sc + ')';
      }
      function montre() {
        var i = imgs[cur];
        if (!i) return;
        var im = el('ovimg');
        im.src = i.getAttribute('src');
        im.alt = i.getAttribute('data-nom') || '';
        el('ovn').textContent = (cur + 1) + ' / ' + imgs.length + '  ·  ' + (i.getAttribute('data-nom') || '');
        sc = 1; ox = 0; oy = 0; pose();
      }
      function ouvrir(i) { cur = i; el('ov').className = 'on'; montre(); }
      window.sFermer = function () { el('ov').className = ''; };
      window.sBouge = function (d) {
        if (!imgs.length) return;
        cur = (cur + d + imgs.length) % imgs.length;
        montre();
      };
      window.sZoom = function () { sc = sc > 1 ? 1 : 2.5; ox = 0; oy = 0; pose(); };
      // Un seul chemin pour enregistrer une image : le data URI est converti en blob pour que le
      // nom du fichier soit respecté (un lien direct le ferait parfois nommer « download »).
      function enregistre(src, nom) {
        var a = document.createElement('a');
        a.download = nom || 'image.jpg';
        if (window.fetch) {
          fetch(src).then(function (r) { return r.blob(); }).then(function (b) {
            a.href = URL.createObjectURL(b);
            document.body.appendChild(a); a.click();
            setTimeout(function () { URL.revokeObjectURL(a.href); a.remove(); }, 5000);
          }).catch(function () { a.href = src; a.click(); });
        } else { a.href = src; a.click(); }
      }
      window.sDl = function () {
        var i = imgs[cur];
        if (!i) return;
        enregistre(i.getAttribute('src'), i.getAttribute('data-nom'));
      };
      // Le lien « Télécharger » posé sous une image : il enregistre CETTE image, pas celle de la
      // visionneuse (qui peut être fermée).
      window.sEnr = function (a) {
        var cell = a.parentNode, i = null;
        while (cell && !i) { i = cell.querySelector && cell.querySelector('img.zoomable'); cell = cell.parentNode; }
        if (i) enregistre(i.getAttribute('src'), i.getAttribute('data-nom'));
      };
      // Toutes les images du document dans un SEUL ZIP (méthode « store », aucun réseau, aucune
      // lib externe) : le navigateur ne demande plus « plusieurs téléchargements ».
      var crcTable = null;
      function crc32(u8) {
        if (!crcTable) {
          crcTable = new Uint32Array(256);
          for (var n = 0; n < 256; n++) {
            var c = n;
            for (var k = 0; k < 8; k++) c = (c & 1) ? (0xEDB88320 ^ (c >>> 1)) : (c >>> 1);
            crcTable[n] = c >>> 0;
          }
        }
        var crc = 0xFFFFFFFF;
        for (var i = 0; i < u8.length; i++) crc = (crc >>> 8) ^ crcTable[(crc ^ u8[i]) & 0xFF];
        return (crc ^ 0xFFFFFFFF) >>> 0;
      }
      function utf8(s) {
        if (window.TextEncoder) return new TextEncoder().encode(s);
        var e = unescape(encodeURIComponent(s)), b = new Uint8Array(e.length);
        for (var i = 0; i < e.length; i++) b[i] = e.charCodeAt(i);
        return b;
      }
      function decodeDataUri(src) {
        var i = src.indexOf(',');
        var bin = atob(i >= 0 ? src.slice(i + 1) : src);
        var out = new Uint8Array(bin.length);
        for (var k = 0; k < bin.length; k++) out[k] = bin.charCodeAt(k);
        return out;
      }
      function zipStore(fichiers) {
        var parts = [], central = [], offset = 0, n = fichiers.length;
        // Date/heure DOS valides (0 = « 1980-00-00 », refusé par certains dézippeurs).
        var now = new Date();
        var dosTime = (now.getHours() << 11) | (now.getMinutes() << 5) | (now.getSeconds() >> 1);
        var dosDate = ((Math.max(1980, now.getFullYear()) - 1980) << 9) | ((now.getMonth() + 1) << 5) | now.getDate();
        function entete(taille, sig) {
          var b = new Uint8Array(taille);
          new DataView(b.buffer).setUint32(0, sig, true);
          return b;
        }
        for (var i = 0; i < n; i++) {
          var nom = utf8(fichiers[i].nom), data = fichiers[i].data;
          var crc = crc32(data);
          var lh = entete(30, 0x04034b50), dv = new DataView(lh.buffer);
          dv.setUint16(4, 20, true);       // version nécessaire
          dv.setUint16(6, 0x0800, true);   // flag bit 11 : noms UTF-8
          dv.setUint16(8, 0, true);        // méthode 0 = store
          dv.setUint16(10, dosTime, true); // heure
          dv.setUint16(12, dosDate, true); // date
          dv.setUint32(14, crc, true);
          dv.setUint32(18, data.length, true);
          dv.setUint32(22, data.length, true);
          dv.setUint16(26, nom.length, true);
          dv.setUint16(28, 0, true);
          parts.push(lh, nom, data);
          var ch = entete(46, 0x02014b50), cv = new DataView(ch.buffer);
          cv.setUint16(4, 20, true);       // version créée par
          cv.setUint16(6, 20, true);       // version nécessaire
          cv.setUint16(8, 0x0800, true);   // flag bit 11
          cv.setUint16(10, 0, true);       // méthode store
          cv.setUint16(12, dosTime, true);
          cv.setUint16(14, dosDate, true);
          cv.setUint32(16, crc, true);
          cv.setUint32(20, data.length, true);
          cv.setUint32(24, data.length, true);
          cv.setUint16(28, nom.length, true);
          cv.setUint16(30, 0, true);
          cv.setUint16(32, 0, true);
          cv.setUint16(34, 0, true);
          cv.setUint16(36, 0, true);
          cv.setUint32(38, 0, true);
          cv.setUint32(42, offset, true);
          central.push(ch, nom);
          offset += 30 + nom.length + data.length;
        }
        var csize = 0;
        central.forEach(function (c) { csize += c.length; });
        var eocd = entete(22, 0x06054b50), ev = new DataView(eocd.buffer);
        ev.setUint16(4, 0, true);
        ev.setUint16(6, 0, true);
        ev.setUint16(8, n, true);
        ev.setUint16(10, n, true);
        ev.setUint32(12, csize, true);
        ev.setUint32(16, offset, true);
        ev.setUint16(20, 0, true);
        return new Blob(parts.concat(central, [eocd]), { type: 'application/zip' });
      }
      window.sTout = function (a) {
        var l = [].slice.call(document.querySelectorAll('img.zoomable'));
        if (!l.length) return;
        var lib = a.textContent, fichiers = [];
        for (var i = 0; i < l.length; i++) {
          var src = l[i].getAttribute('src') || '';
          var nom = l[i].getAttribute('data-nom') || ('image_' + (i + 1) + '.jpg');
          if (src.indexOf('data:') !== 0) continue;
          try { fichiers.push({ nom: nom, data: decodeDataUri(src) }); } catch (e) {}
        }
        if (!fichiers.length) return;
        a.textContent = 'Préparation du ZIP…';
        setTimeout(function () {
          try {
            var url = URL.createObjectURL(zipStore(fichiers));
            var dl = document.createElement('a');
            dl.href = url;
            dl.download = (a.getAttribute('data-zip') || 'captures') + '.zip';
            document.body.appendChild(dl); dl.click();
            setTimeout(function () { URL.revokeObjectURL(url); dl.remove(); }, 5000);
          } catch (e) {}
          a.textContent = lib;
        }, 30);
      };

      document.addEventListener('click', function (e) {
        var i = e.target;
        if (i && i.tagName === 'IMG' && i.className.indexOf('zoomable') >= 0) {
          e.preventDefault();
          imgs = [].slice.call(document.querySelectorAll('img.zoomable'));
          ouvrir(imgs.indexOf(i));
        }
      });
      document.addEventListener('keydown', function (e) {
        if (el('ov').className !== 'on') return;
        if (e.key === 'Escape') window.sFermer();
        if (e.key === 'ArrowRight') window.sBouge(1);
        if (e.key === 'ArrowLeft') window.sBouge(-1);
      });
      document.addEventListener('DOMContentLoaded', function () {
        restaureValid();
        var z = el('ovzone');
        if (!z) return;
        var pts = {};
        function deux() { return Object.keys(pts).length >= 2; }
        function ecart() {
          var k = Object.keys(pts), a = pts[k[0]], b = pts[k[1]];
          return Math.hypot(a.x - b.x, a.y - b.y);
        }
        z.addEventListener('pointerdown', function (e) {
          pts[e.pointerId] = { x: e.clientX, y: e.clientY };
          x0 = e.clientX; y0 = e.clientY;
          if (deux()) d0 = ecart();
          z.setPointerCapture && z.setPointerCapture(e.pointerId);
        });
        z.addEventListener('pointermove', function (e) {
          if (!pts[e.pointerId]) return;
          pts[e.pointerId] = { x: e.clientX, y: e.clientY };
          if (deux() && d0 > 0) {
            sc = Math.min(6, Math.max(1, sc * (ecart() / d0)));
            d0 = ecart(); pose();
          } else if (sc > 1) {
            ox += e.movementX || 0; oy += e.movementY || 0; pose();
          }
        });
        function fin(e) {
          if (!deux() && sc === 1) {
            var dx = e.clientX - x0;
            if (Math.abs(dx) > 60) window.sBouge(dx < 0 ? 1 : -1);
          }
          delete pts[e.pointerId];
        }
        z.addEventListener('pointerup', fin);
        z.addEventListener('pointercancel', fin);
        z.addEventListener('wheel', function (e) {
          e.preventDefault();
          sc = Math.min(6, Math.max(1, sc * (e.deltaY < 0 ? 1.15 : 0.87))); pose();
        }, { passive: false });
        z.addEventListener('dblclick', function () { window.sZoom(); });
      });
    })();
    """

    private const val OVERLAY = """
    <div id="ov"><div id="ovbar"><span id="ovn"></span><button type="button" onclick="sDl()">Enregistrer</button><button type="button" onclick="sFermer()">Fermer</button></div><div id="ovzone"><img id="ovimg" alt=""></div></div>
    """

    private val CSS = """
    :root { color-scheme: light dark; }
    * { box-sizing: border-box; }
    body { margin: 0; padding: 24px; font-family: -apple-system, "Segoe UI", Roboto, Arial, sans-serif;
           background: #f5f6f8; color: #16181d; }
    .wrap { max-width: 980px; margin: 0 auto; }
    h1 { font-size: 22px; margin: 0 0 4px; }
    .meta { color: #6b7280; font-size: 13px; margin-bottom: 16px; }
    .totaux { background: #fff; border: 1px solid #e5e7eb; border-radius: 12px; padding: 14px 16px;
              margin-bottom: 20px; }
    .totaux h2 { font-size: 15px; margin: 0 0 8px; }
    .totaux table { border-collapse: collapse; font-size: 14px; }
    .totaux td { padding: 2px 16px 2px 0; }
    .totaux td:first-child { color: #6b7280; }
    h2.mois { font-size: 16px; margin: 22px 0 8px; }
    .groupe-notes { margin: -4px 0 10px; color: #4b5563; font-size: 13px; font-style: italic; }
    .carte { display: flex; gap: 14px; background: #fff; border: 1px solid #e5e7eb; border-radius: 12px;
             padding: 12px; margin-bottom: 12px; }
    .carte .media { width: 240px; max-width: 40%; flex: 0 0 auto; display: flex; flex-direction: column;
                    align-items: flex-start; gap: 4px; align-self: flex-start; }
    .carte .media img { width: 100%; height: auto; border-radius: 8px; object-fit: contain;
                        background: #f3f4f6; display: block; }
    .carte .media .dl { align-self: flex-start; }
    .infos { flex: 1; min-width: 0; }
    .nom { font-weight: 600; font-size: 14px; margin-bottom: 6px; word-break: break-word; }
    .infos table { border-collapse: collapse; font-size: 13px; }
    .infos td { padding: 1px 14px 1px 0; vertical-align: top; }
    .infos td:first-child { color: #6b7280; white-space: nowrap; }
    .notes { margin: 8px 0 0; font-size: 13px; }
    .notes li { margin: 2px 0; }
    .groupe-fiche { background: #fff; border: 1px solid #e5e7eb; border-radius: 10px; padding: 10px 14px;
                    margin: -2px 0 12px; }
    .groupe-fiche div { display: flex; gap: 10px; font-size: 13px; line-height: 1.5; }
    .groupe-fiche b { color: #6b7280; font-weight: 400; flex: 0 0 35%; }
    .groupe-fiche span { flex: 1 1 auto; word-break: break-word; }
    .alerte { color: #b91c1c; font-size: 13px; margin-top: 6px; }
    pre.ocr { white-space: pre-wrap; word-break: break-word; margin: 4px 0 0; max-height: 280px; overflow: auto;
          background: #f9fafb; border: 1px solid #e5e7eb; border-radius: 8px; padding: 8px; font-size: 12px; }
    @media (max-width: 560px) {
      .carte { flex-direction: column; }
      .carte .media { width: 100%; max-width: 100%; }
    }
    @media print { body { background: #fff; padding: 0; } .carte, .totaux { break-inside: avoid; } }
    """ + CSS_UI


    private val CSS_CAPTURE = """
    :root { color-scheme: light dark; }
    * { box-sizing: border-box; }
    body { margin: 0; padding: 24px; font-family: -apple-system, "Segoe UI", Roboto, Arial, sans-serif;
           background: #f5f6f8; color: #16181d; }
    .wrap { max-width: 1080px; margin: 0 auto; }
    h1 { font-size: 22px; margin: 0 0 4px; }
    .meta { color: #6b7280; font-size: 13px; margin-bottom: 16px; }
    .band { background: #1f2937; color: #fff; border-radius: 10px; padding: 12px 14px; margin: 18px 0 12px; }
    .band .path { font-weight: 700; font-size: 14px; }
    .band .count { color: #9ca3af; font-size: 12px; margin-top: 2px; }
    .band .gnotes { color: #e5e7eb; font-size: 12px; font-style: italic; margin-top: 6px; }
    .fiche { margin: 8px 0 0; border-top: 1px solid rgba(255,255,255,.14); padding-top: 6px; }
    .fiche div { display: flex; gap: 10px; font-size: 12px; line-height: 1.5; }
    .fiche b { color: #9ca3af; font-weight: 400; flex: 0 0 40%; }
    .fiche span { color: #fff; flex: 1 1 auto; word-break: break-word; }
    .cell .fiche { border-top: 0; margin: 0; padding-top: 0; }
    .cell .fiche b { flex: 0 0 38%; color: #6b7280; }
    .cell .fiche span { color: #16181d; }
    .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(280px, 1fr)); gap: 14px; }
    .cell { background: #fff; border: 1px solid #e5e7eb; border-radius: 12px; padding: 10px;
            display: flex; flex-direction: column; gap: 6px; }
    .cell a img { width: 100%; height: auto; max-height: 300px; object-fit: contain; background: #f3f4f6;
                  border-radius: 8px; display: block; }
    .cap { display: flex; justify-content: space-between; gap: 8px; font-size: 12px; }
    .cap b { font-size: 12px; word-break: break-word; }
    .cap span { color: #6b7280; white-space: nowrap; }
    .notes { margin: 0; font-size: 12px; padding-left: 18px; }
    .notes li { margin: 2px 0; }
    pre.ocr { white-space: pre-wrap; word-break: break-word; margin: 2px 0 0; max-height: 240px; overflow: auto;
              background: #f9fafb; border: 1px solid #e5e7eb; border-radius: 8px; padding: 8px; font-size: 11px; }
    @media print { body { background: #fff; padding: 0; } .cell, .band { break-inside: avoid; } }
    """ + CSS_UI

    /**
     * Format « capture » (défaut) : mise en page proche du PDF — un bandeau par groupe (chemin,
     * nombre de captures, notes de groupe) puis une grille de cellules image + nom + date +
     * OCR visible + notes. Aucune donnée fiche NDF n'est imposée ; les notes dynamiques, si
     * présentes, sont affichées. Pour la version complète fiche NDF (montants, TVA), voir [render].
     */
    fun renderCapture(titre: String, sections: List<HtmlSection>, genereLe: String): String {
        val captures = sections.flatMap { it.captures }
        return buildString {
            append("<!doctype html>\n<html lang=\"fr\">\n<head>\n<meta charset=\"utf-8\">\n")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
            append("<title>").append(echapper(titre)).append("</title>\n<style>").append(CSS_CAPTURE).append("</style>\n")
            append("</head>\n<body>\n<div class=\"wrap\">\n")
            append("<h1>").append(echapper(titre)).append("</h1>\n")
            append("<div class=\"meta\">").append(echapper(genereLe)).append(" · ")
                .append(captures.size).append(" capture(s)</div>\n")
            appendDlBar(titre, captures)
            sections.forEach { sec ->
                val titreSection = sec.titre?.takeIf { it.isNotBlank() }
                val gnotes = sec.notes?.takeIf { it.isNotBlank() }
                // Les notes du groupe s'affichent même sans chemin : une section sans titre n'est
                // pas une raison pour perdre ce que l'utilisateur a écrit.
                if (titreSection != null || gnotes != null) {
                    append("<div class=\"band\">")
                    if (titreSection != null) append("<div class=\"path\">").append(echapper(titreSection)).append("</div>\n")
                    append("<div class=\"count\">").append(sec.captures.size).append(" capture(s)</div>\n")
                    if (gnotes != null) append("<div class=\"gnotes\">").append(echapper(gnotes)).append("</div>\n")
                    appendFiche(sec.champs)
                    append("</div>\n")
                }
                // Tri par date réelle lue sur le ticket (fiche.date/heure), date de capture en repli.
                val triees = trierChronologiquement(sec.captures)
                append("<div class=\"grid\">\n")
                triees.forEach { c ->
                    append("<div class=\"cell\">\n")
                    appendImage(c)
                    append("<div class=\"cap\"><b>").append(echapper(c.nom)).append("</b>")
                    dateLabelCapture(c)?.takeIf { it.isNotBlank() }?.let { append("<span>").append(echapper(it)).append("</span>") }
                    append("</div>\n")
                    appendValid(titre, c.nom)
                    appendFiche(c.champs)
                    val notes = NotesCapture.lignes(c.notes)
                    if (notes.isNotEmpty()) {
                        append("<ul class=\"notes\">\n")
                        notes.forEach { append("<li>").append(echapper(it)).append("</li>\n") }
                        append("</ul>\n")
                    }
                    appendOcr(c.ocr)
                    append("</div>\n")
                }
                append("</div>\n")
            }
            append(OVERLAY)
            append("<script>").append(JS_UI).append("</script>\n")
            append("</div>\n</body>\n</html>\n")
        }
    }

    /**
     * Document HTML autonome (aucune ressource externe : images en data URI). [titre] est le nom
     * choisi par l'utilisateur ; [genereLe] une chaîne déjà formatée (l'appelant garde la locale).
     */
    fun render(
        titre: String,
        sections: List<HtmlSection>,
        genereLe: String,
    ): String {
        val captures = sections.flatMap { it.captures }
        val fiches = captures.mapNotNull { it.fiche }
        val totaux = totauxTickets(fiches)
        val multiSection = sections.size > 1 || sections.any { it.titre != null }
        return buildString {
            append("<!doctype html>\n<html lang=\"fr\">\n<head>\n<meta charset=\"utf-8\">\n")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
            append("<title>").append(echapper(titre)).append("</title>\n<style>").append(CSS).append("</style>\n")
            append("</head>\n<body>\n<div class=\"wrap\">\n")
            append("<h1>").append(echapper(titre)).append("</h1>\n")
            append("<div class=\"meta\">").append(echapper(genereLe)).append(" · ")
                .append(captures.size).append(" capture(s)")
            if (totaux.nb > 0) append(" · ").append(totaux.nb).append(" fiche(s) NDF")
            append("</div>\n")
            appendDlBar(titre, captures)
            if (totaux.nb > 0) {
                append("<div class=\"totaux\"><h2>Totaux</h2><table>\n")
                append("<tr><td>Tickets</td><td>").append(totaux.nb).append("</td></tr>\n")
                append("<tr><td>TTC</td><td>").append(montant(totaux.ttc)).append("</td></tr>\n")
                append("<tr><td>TVA</td><td>").append(montant(totaux.tva)).append("</td></tr>\n")
                totaux.tvaParTaux.forEach { (taux, m) ->
                    append("<tr><td>TVA ").append(pourcent(taux)).append("</td><td>")
                        .append(montant(m)).append("</td></tr>\n")
                }
                append("<tr><td>Carte</td><td>").append(montant(totaux.carte)).append("</td></tr>\n")
                append("<tr><td>Hors carte</td><td>").append(montant(totaux.horsCarte)).append("</td></tr>\n")
                if (totaux.sansMontant > 0) {
                    append("<tr><td>Sans montant</td><td>").append(totaux.sansMontant).append("</td></tr>\n")
                }
                append("</table></div>\n")
            }
            sections.forEach { sec ->
                val blocs = grouperParMois(sec.captures)
                val titreSection = sec.titre?.takeIf { it.isNotBlank() }
                val gnotes = sec.notes?.takeIf { it.isNotBlank() }
                if (titreSection != null) {
                    append("<h2 class=\"mois\">").append(echapper(titreSection)).append("</h2>\n")
                }
                // Les notes du groupe restent visibles même quand la section n'a pas de titre.
                if (gnotes != null) {
                    append("<p class=\"groupe-notes\">").append(echapper(gnotes)).append("</p>\n")
                }
                // Champs de la fiche du groupe (modèle « fiche groupe », valeurs de la base).
                appendFicheGroupe(sec.champs)
                blocs.forEach { mois ->
                    if (fiches.isNotEmpty() && mois.libelle.isNotBlank()) {
                        append("<h2 class=\"mois\">").append(echapper(mois.libelle)).append("</h2>\n")
                    }
                    mois.captures.forEach { c -> append(carteHtml(c, titre)) }
                }
            }
            append(OVERLAY)
            append("<script>").append(JS_UI).append("</script>\n")
            append("</div>\n</body>\n</html>\n")
        }
    }

    /** Une carte du récap (image + informations + notes + OCR replié). */
    private fun carteHtml(c: HtmlCapture, titre: String): String = buildString {
        append("<article class=\"carte\">\n")
        // Image + lien « Télécharger » dans UNE colonne (.media) : sans ce conteneur, le lien
        // devenait un troisième enfant flex de .carte et occupait une colonne à lui seul.
        appendMedia(c)
        append("<div class=\"infos\">\n<div class=\"nom\">").append(echapper(c.nom)).append("</div>\n")
        appendValid(titre, c.nom)
        val f = c.fiche
        if (f != null) {
            append("<table>\n")
            ligne("Date", dateHeure(f))
            ligne("Statut", if (f.statut == StatutFiche.EN_COURS) "EN_COURS" else "DISPO")
            f.lieu?.takeIf { it.isNotBlank() }?.let { ligne("Lieu", it) }
            f.ville?.takeIf { it.isNotBlank() }?.let { ligne("Ville", it) }
            f.type?.takeIf { it.isNotBlank() }?.let { ligne("Type", it) }
            ligne("TTC", montant(f.ttc))
            f.tvaParTaux.forEach { t -> ligne("TVA ${pourcent(t.taux)}", montant(t.montant)) }
            ligne("Paiement", when (f.carte) { true -> "Carte"; false -> "Espèces"; null -> "—" })
            f.refExterne?.takeIf { it.isNotBlank() }?.let { ligne("Référence", it) }
            append("</table>\n")
        }
        val notes = NotesCapture.lignes(c.notes)
        if (notes.isNotEmpty()) {
            append("<ul class=\"notes\">\n")
            notes.forEach { append("<li>").append(echapper(it)).append("</li>\n") }
            append("</ul>\n")
        }
        f?.noteAnomalie?.takeIf { it.isNotBlank() }?.let {
            append("<div class=\"alerte\">⚠ ").append(echapper(it)).append("</div>\n")
        }
        c.ocr?.takeIf { it.isNotBlank() }?.let {
            appendOcr(it)
        }
        append("</div>\n</article>\n")
    }

    /** Nom d'archive sûr dérivé du titre : tout caractère hors `[A-Za-z0-9._-]` devient `_`. */
    fun nomArchive(titre: String): String {
        val s = titre.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_')
        return s.ifBlank { "captures" }
    }

    /**
     * Barre de téléchargement du document : un seul ZIP contenant toutes les images du groupe,
     * dans l'ordre du document (nom du fichier = `data-nom` de chaque image).
     */
    private fun StringBuilder.appendDlBar(titre: String, captures: List<HtmlCapture>) {
        val n = captures.count { !it.imageDataUri.isNullOrBlank() }
        if (n == 0) return
        append("<div class=\"dlbar\"><a class=\"dl\" href=\"#\" data-zip=\"")
            .append(echapper(nomArchive(titre)))
            .append("\" onclick=\"sTout(this);return false\">")
            .append("⤓ Télécharger les ").append(n).append(" image(s) (ZIP)</a></div>\n")
    }

    /** Champs de la fiche, rendus en paires libellé / valeur. Liste vide = rien dans le document. */
    private fun StringBuilder.appendFiche(champs: List<Pair<String, String>>) {
        val visibles = champs.filter { it.second.isNotBlank() }
        if (visibles.isEmpty()) return
        append("<div class=\"fiche\">\n")
        visibles.forEach { (k, v) ->
            append("<div><b>").append(echapper(k)).append("</b><span>")
                .append(echapper(v)).append("</span></div>\n")
        }
        append("</div>\n")
    }

    /** Champs du groupe dans le rendu NDF (carte claire, lisible hors bandeau sombre). */
    private fun StringBuilder.appendFicheGroupe(champs: List<Pair<String, String>>) {
        val visibles = champs.filter { it.second.isNotBlank() }
        if (visibles.isEmpty()) return
        append("<div class=\"groupe-fiche\">\n")
        visibles.forEach { (k, v) ->
            append("<div><b>").append(echapper(k)).append("</b><span>")
                .append(echapper(v)).append("</span></div>\n")
        }
        append("</div>\n")
    }

    /**
     * Case à cocher « Validée » de la capture : conservée au rechargement par le script
     * embarqué (`localStorage`, clé `valid_<titre>|<nom>`), sans réseau.
     */
    private fun StringBuilder.appendValid(titre: String, nom: String) {
        append("<label class=\"valid\"><input type=\"checkbox\" class=\"validbox\" data-cle=\"")
            .append(echapper("valid_$titre|$nom"))
            .append("\" onchange=\"sValid(this)\"> Validée</label>\n")
    }

    /**
     * Colonne média d'une carte NDF : l'image et son lien « Télécharger » empilés dans un même
     * enfant flex (`div.media`) pour que `.infos` reste la deuxième et dernière colonne.
     */
    private fun StringBuilder.appendMedia(c: HtmlCapture) {
        if (c.imageDataUri.isNullOrBlank()) return
        append("<div class=\"media\">\n")
        appendImage(c)
        append("</div>\n")
    }

    /**
     * Image cliquable (visionneuse) suivie du lien qui l'enregistre sur l'appareil. Le lien
     * n'embarque pas de copie de l'image : le fichier HTML reste autonome, et un `href` en data
     * URI doublerait son poids pour un document qui en contient déjà dix-sept.
     */
    private fun StringBuilder.appendImage(c: HtmlCapture) {
        val uri = c.imageDataUri?.takeIf { it.isNotBlank() } ?: return
        append("<img class=\"zoomable\" alt=\"").append(echapper(c.nom))
            .append("\" data-nom=\"").append(echapper(c.nom))
            .append("\" src=\"").append(echapper(uri)).append("\">\n")
        append("<a class=\"dl\" href=\"#\" onclick=\"sEnr(this);return false\">⤓ Télécharger</a>\n")
    }

    /**
     * Bloc OCR : le texte brut et, en face, un bouton qui le met dans le presse-papiers tel quel —
     * un appui suffit, pas de sélection au doigt ni de libellé à effacer ensuite.
     */
    private fun StringBuilder.appendOcr(ocr: String?) {
        if (ocr.isNullOrBlank()) return
        append("<div class=\"ocrbloc\"><button class=\"copy\" type=\"button\" onclick=\"sCopier(this)\">Copier</button>")
        append("<pre class=\"ocr\">").append(echapper(ocr)).append("</pre></div>\n")
    }

    private fun StringBuilder.ligne(label: String, valeur: String) {
        append("<tr><td>").append(echapper(label)).append("</td><td>")
            .append(echapper(valeur)).append("</td></tr>\n")
    }
}
