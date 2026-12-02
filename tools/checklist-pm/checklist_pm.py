#!/usr/bin/env python3
"""Checklist PM Echo — outil local.

Génère le rapport de maintenance préventive (PDF) à partir du formulaire.
- Aucune donnée client n'est versionnée : les valeurs par défaut vivent dans
  defaults.json (git-ignoré). La mise en page HTML est intégrée ici.
- Rendu PDF via Google Chrome headless (google-chrome --print-to-pdf).
  Si LibreOffice devient disponible (sudo apt install libreoffice-writer-nogui),
  on pourra basculer sur soffice --convert-to pdf pour un rendu fidèle au .docx.

Usage :
  python3 checklist_pm.py            # sert http://127.0.0.1:8777
  python3 checklist_pm.py --port N
"""
import html
import json
import re
import subprocess
import sys
import tempfile
from datetime import date
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

BASE = Path(__file__).resolve().parent
OUT = BASE / "out"
TEMPLATE = BASE / "template.docx"
DEFAULTS_FILE = BASE / "defaults.json"
PORT = 8777

# ---------------------------------------------------------------- schema ---
def ok_nc_na(fid, label, obs_default=""):
    return {"id": fid, "kind": "okncna", "label": label, "obs_default": obs_default}

PHYS_ROWS = [
    ("p1", "Enquête s’il y a des précédents (accidents observés …)", "RAS"),
    ("p2", "Vérification de la présence des options", ""),
    ("p3", "Sauvegarde", ""),
    ("p4", "Sonde : L3-12A K0RZM3GR900085K 2021-09-27 USP-L03CF5C/WR", ""),
    ("p5", "Sonde : LA4-18B K0SQM3GX500003P 2024-05-02 USP-L04IF4B/WR", ""),
    ("p6", "Sonde : LA3-16AI K0EJM3GNC00006L 2020-12-03 USP-L03GF2A/WR", ""),
    ("p7", "Sonde :", ""),
    ("p8", "Sonde :", ""),
    ("p9", "Etiquettes (présente et visible)", ""),
    ("p10", "Capots externes", ""),
    ("p11", "Console de commandes (clavier, encodeurs, trackball …)", ""),
    ("p12", "Mouvement du console (pivot, monter/descente, blocage)", ""),
    ("p13", "Ecran LCD (ajustable, inclinable)", ""),
    ("p14", "Roues et Freins", ""),
    ("p15", "Câbles", ""),
    ("p16", "Portes Sondes", ""),
    ("p17", "Vérification les statuts des voyants", ""),
]

CLEAN_ROWS = [
    ("c1", "Nettoyage des filtres à air"),
    ("c2", "Nettoyage du Trackball"),
    ("c3", "Nettoyage des Capots, clavier, écran"),
]

FUNC_TESTS = [
    ("f1", "1", "Software système", "Vérification Version SW",
     ""),
    ("f2", "2", "Test d’initialisation normal",
     "Test d’initialisation\n\n※ Critères d’échec de test\n- Bug lors de l’initialisation\n- Sonde non détectée après initialisation\n- Clé non détectée après initialisation",
     "Power ON/OFF Test\n"),
    ("f3", "3", "Test fonctionnement normal",
     "Temps d’initialisation\n\n※Critère d’échec de test\n- Temps initialisation sup. à 2 min. 50 sec.",
     "Boot-up Test\n"),
    ("f4", "4", "Test fonctionnement normal",
     "Vérification des ports des sondes\n\n※Critères d’échec de test\n- Sonde non reconnue\n- Sonde Reconnue comme différente",
     "Vérification des ports des sondes\n\n"),
    ("f5", "5", "Test fonctionnement normal",
     "Vérification MODE B\n\n※Critères d’échec de test\n- Ligne verticale défectueuse\n- Pas d’affichage",
     "Vérification B MODE\n\nCommentaire :\n"),
    ("f6", "6", "Test fonctionnement normal",
     "Vérification Mode C\n\nAprès avoir modifié la taille de la « fenêtre couleur » en fonction du format, ajustez le gain de couleur de 1 à 100 pour vérifier si la couleur d’une pièce spécifique dans ROI BOX est floue.\n\n※Critère d’échec de test\n- Flou",
     "Vérification C MODE\n\nCommentaire :\n"),
    ("f7", "7", "Test fonctionnement normal",
     "Vérification Son\n\n※Critères d’échec de test\n- Pas de son\n- Distorsion du son du Doppler\n- Déséquilibre son (Gauche/Droit)",
     "Vérification son Doppler\n\nCommentaire :\n"),
    ("f8", "8", "Test fonctionnement normal",
     "Vérification touches, clavier\n\n※Critères d’échec de test\n- Touches de contrôle défectueuse\n- Clavier défectueux",
     "Vérification touches\n\nCommentaire :\n"),
    ("f9", "9", "Test fonctionnement normal",
     "Vérification Track Ball\n\n※Critères d’échec de test\n- Track ball défectueux\n- Réaction non conforme du pointeur\n- Saleté, corps étranger",
     "Vérification fonctionnement track ball\n\nCommentaire :\n"),
    ("f10", "10", "Test fonctionnement normal",
     "Vérification Moniteur\n\n※Critère d’échec de test\n- Moniteur défectueux",
     "Vérification moniteur\n\nCommentaire :\n"),
    ("f11", "11", "Test fonctionnement normal",
     "Vérification écran tactile\n\n※Critère d’échec de test\n- Ecran tactile défectueux",
     "Vérification écran tactile\n\nCommentaire :\n"),
]

PROBE_ROWS = [
    ("pb1", "1", "Test fonctionnement Sonde",
     "Vérification aspect sonde\n\n※Critères d’échec de test\n- Surface abimée\n- Fissure ou rayure",
     "Vérification aspect sondes\n\nCommentaire :\n"),
    ("pb2", "2", "Test fonctionnement Sonde",
     "Vérification Elément sonde\n\n※Critère d’échec de test\n- Plus d’un élément défectueux",
     "Vérification éléments\n\nCommentaire :\n"),
    ("pb3", "3", "Test fonctionnement Sonde",
     "Vérification Identification sonde\n\n※Critère d’échec de test\n- Défaut correspondance Identification / Nom",
     "Vérification Identification sonde\n\nCommentaire :\n"),
    ("pb4", "4", "Test fonctionnement Sonde",
     "Vérification sens de la sonde\n\n※Critères d’échec de test\n- Sens différent entre Elément #1 et Image",
     "Vérification sens de la sonde\n\nCommentaire :\n"),
    ("pb5", "5", "Test fonctionnement Sonde 3D",
     "Vérification moteur sonde 3D\n\n※Critère d’échec de test\n- Le moteur 3D s’arrête lors des essais",
     "Vérification moteur sonde 3D\n\nCommentaire :\n"),
    ("pb6", "6", "Test fonctionnement Sonde 3D",
     "Vérification fuite d’huile sonde 3D\n\n※Critère d’échec de test\n- Présence d’huile",
     "Vérification fuite d’huile\n\nCommentaire :\n"),
]

EQUIPMENT = [
    ("eq1_name", "eq1_model", "eq1_sn", "eq1_cal"),
    ("eq2_name", "eq2_model", "eq2_sn", "eq2_cal"),
    ("eq3_name", "eq3_model", "eq3_sn", "eq3_cal"),
    ("eq4_name", "eq4_model", "eq4_sn", "eq4_cal"),
    ("eq5_name", "eq5_model", "eq5_sn", "eq5_cal"),
]

HEADER_FIELDS = [
    ("site", "Site / Établissement"),
    ("dept", "Service / Département"),
    ("brand", "Marque"),
    ("doc_date", "Date"),
    ("wo", "N° WO"),
]

SECTION1_FIELDS = [
    ("maint_type", "Type de maintenance"),
    ("proc_ok", "Maintenance selon procédure constructeur"),
    ("ms_date", "Date de mise en service (M/S)"),
    ("corrective", "Action corrective nécessaire ?"),
    ("obs", "Observations"),
    ("engineer", "Nom de l’ingénieur"),
]

CSS = """
@page { size: A4; margin: 12mm 13mm; }
* { box-sizing: border-box; }
body { font-family: 'DejaVu Sans', Arial, sans-serif; font-size: 8.5pt; color:#1a1a1a; }
h1,h2,h3 { font-family: Georgia, 'DejaVu Serif', serif; }
.band { background:#12365e; color:#fff; padding:8px 12px; display:flex; justify-content:space-between; align-items:center; border-radius:3px; }
.band .t1 { font-size:15px; letter-spacing:1px; font-weight:bold; }
.band .t2 { font-size:8px; opacity:.85; letter-spacing:.5px; }
.band .brand { font-size:17px; font-weight:800; color:#fff; font-style:italic; }
table { width:100%; border-collapse:collapse; margin:8px 0 10px; page-break-inside:auto; }
th, td { border:0.6pt solid #9db2c8; padding:3px 5px; font-size:8pt; vertical-align:middle; }
th { background:#dce6f2; text-align:left; font-size:7.5pt; text-transform:uppercase; letter-spacing:.4px; }
tr { page-break-inside: avoid; }
h2.sec { font-size:10.5px; color:#12365e; border-bottom:2px solid #12365e; padding-bottom:2px; margin:14px 0 6px; letter-spacing:.5px; }
tr.sectr td { background:#12365e; color:#fff; font-weight:bold; font-size:8.5pt; letter-spacing:1px; }
.ok { text-align:center; font-weight:bold; color:#0a6b2d; }
.nc { color:#b3261e; font-weight:bold; }
pre.cell { font-family:inherit; white-space:pre-wrap; margin:0; font-size:7.5pt; }
.small { font-size:7pt; color:#555; }
.sig { margin-top:18px; display:flex; justify-content:space-between; gap:30px; }
.sig .box { flex:1; border-top:0.8pt solid #333; padding-top:4px; font-size:8pt; color:#333; }
.footer { margin-top:14px; border-top:0.6pt solid #9db2c8; padding-top:4px; font-size:7pt; color:#666; display:flex; justify-content:space-between; }
"""

def esc(s):
    return html.escape(str(s if s is not None else ""))

def okncna_cell(v):
    v = (v or "").upper()
    return {"OK": '<td class="ok">✔ OD</td>', "NC": '<td class="nc">✘ NC</td>', "NA": "<td>N/A</td>"}.get(v, "<td></td>")

def render_html(v):
    today = v.get("doc_date") or date.today().strftime("%d/%m/%Y")
    parts = [f"<!DOCTYPE html><html lang='fr'><head><meta charset='utf-8'><title>Rapport PM — WO {esc(v.get('wo',''))}</title><style>{CSS}</style></head><body>"]
    # ---- bande en-tête
    parts.append(f"""<div class="band"><div><div class="t1">RAPPORT DE MAINTENANCE PRÉVENTIVE</div>
<div class="t2">Maintenance des équipements d’imagerie médicale</div></div>
<div class="brand">{esc(v.get('brand') or 'SAMSUNG')}</div></div>""")
    # ---- bloc site / WO
    parts.append(f"""<table>
<tr><th style="width:32%">Site</th><td>{esc(v.get('site'))}</td></tr>
<tr><th>Service / Département</th><td>{esc(v.get('dept'))}</td></tr>
<tr><th>Date</th><td>{esc(today)}</td></tr>
<tr><th>N° WO</th><td>{esc(v.get('wo'))}</td></tr></table>""")
    # ---- I. Maintenance générale
    parts.append("<h2 class='sec'>I - Maintenance générale</h2><table>")
    parts.append(f"<tr><th style='width:44%'>Type de maintenance</th><td>{esc(v.get('maint_type'))}</td></tr>")
    parts.append(f"<tr><th>Réalisée selon la procédure constructeur</th><td>{esc(v.get('proc_ok'))}</td></tr>")
    parts.append(f"<tr><th>Date de mise en service (M/S)</th><td>{esc(v.get('ms_date'))}</td></tr>")
    parts.append(f"<tr><th>Action corrective nécessaire ?</th><td>{esc(v.get('corrective'))}</td></tr>")
    parts.append(f"<tr><th>Observations</th><td>{esc(v.get('obs'))}</td></tr>")
    parts.append(f"<tr><th>Nom de l’ingénieur</th><td>{esc(v.get('engineer'))}</td></tr>")
    parts.append("</table>")
    # ---- II. Matériel utilisé
    parts.append("<h2 class='sec'>II - Matériel utilisé</h2><table><thead><tr><th>Dénomination</th><th>Modèle</th><th>N° Série</th><th>Étalonnage</th></tr></thead><tbody>")
    for i in range(1, 6):
        cells = [v.get(f'eq{i}_{k}') or '' for k in ('name', 'model', 'sn', 'cal')]
        if not any(c.strip() for c in cells):
            continue
        parts.append(f"<tr><td>{esc(cells[0])}</td><td>{esc(cells[1])}</td><td>{esc(cells[2])}</td><td>{esc(cells[3])}</td></tr>")
    parts.append("</tbody></table>")
    # ---- IV. Inspection physique
    parts.append("<h2 class='sec'>IV – Inspection Physique</h2><table><thead><tr><th style='width:6%'>Pér</th><th>Action à réaliser</th><th style='width:6%'>OK</th><th style='width:6%'>NC</th><th style='width:6%'>NA</th><th style='width:26%'>Observations</th></tr></thead><tbody>")
    for fid, label, _ in PHYS_ROWS:
        val = (v.get(fid) or "").upper()
        ok = '✔' if val == 'OK' else ''
        nc = '✘' if val == 'NC' else ''
        na = 'N/A' if val == 'NA' else ''
        parts.append(f"<tr><td style='text-align:center'>A</td><td>{esc(label)}</td><td class='ok'>{ok}</td><td class='nc'>{nc}</td><td style='text-align:center'>{na}</td><td>{esc(v.get(fid + '_obs'))}</td></tr>")
    parts.append("</tbody></table>")
    # ---- V. Tests fonctionnels
    parts.append("<h2 class='sec'>V - Tests Fonctionnels</h2><table><thead><tr><th style='width:5%'>No.</th><th style='width:55%'>Critère</th><th>Résultat du test (C/NC)</th></tr></thead><tbody>")
    for fid, no, cat, crit, dflt in FUNC_TESTS:
        res = v.get(fid) if v.get(fid) not in (None, "") else dflt
        parts.append(f"<tr><td style='text-align:center'><b>{no}</b><br><span class='small'>{esc(cat)}</span></td><td><pre class='cell'>{esc(crit)}</pre></td><td><pre class='cell'>{esc(res)}</pre></td></tr>")
    parts.append("</tbody></table>")
    # ---- VI. Nettoyage
    parts.append("<h2 class='sec'>VI - Nettoyage</h2><table><thead><tr><th style='width:6%'>Pér</th><th>Action à réaliser</th><th style='width:6%'>OK</th><th style='width:6%'>NC</th><th style='width:6%'>NA</th><th style='width:26%'>Observations</th></tr></thead><tbody>")
    for fid, label in CLEAN_ROWS:
        val = (v.get(fid) or "").upper()
        ok = '✔' if val == 'OK' else ''
        nc = '✘' if val == 'NC' else ''
        na = 'N/A' if val == 'NA' else ''
        parts.append(f"<tr><td style='text-align:center'>A</td><td>{esc(label)}</td><td class='ok'>{ok}</td><td class='nc'>{nc}</td><td style='text-align:center'>{na}</td><td>{esc(v.get(fid + '_obs'))}</td></tr>")
    parts.append("</tbody></table>")
    # ---- VII. Probes
    parts.append("<h2 class='sec'>VII - Inspection Checklist for Probes</h2><table><thead><tr><th style='width:5%'>No.</th><th style='width:34%'>Test</th><th>Résultats des tests (C/NC)</th></tr></thead><tbody>")
    for fid, no, cat, crit, dflt in PROBE_ROWS:
        res = v.get(fid) if v.get(fid) not in (None, "") else dflt
        parts.append(f"<tr><td style='text-align:center'><b>{no}</b><br><span class='small'>{esc(cat)}</span></td><td><pre class='cell'>{esc(crit)}</pre></td><td><pre class='cell'>{esc(res)}</pre></td></tr>")
    parts.append("</tbody></table>")
    # ---- signature
    parts.append(f"""<div class="sig"><div class="box">Ingénieur — {esc(v.get('engineer') or '________________')}</div>
<div class="box">Signature</div></div>""")
    parts.append(f"<div class='footer'><span>Rapport PM — {esc(v.get('wo'))}</span><span>Généré le {esc(today)}</span></div>")
    parts.append("</body></html>")
    return "".join(parts)

def render_form():
    defaults = {}
    if DEFAULTS_FILE.exists():
        try:
            defaults = json.loads(DEFAULTS_FILE.read_text())
        except Exception:
            defaults = {}
    return FORM_HTML.replace("__DEFAULTS__", json.dumps(defaults, ensure_ascii=False))

def safe_filename(s):
    s = re.sub(r"[^A-Za-z0-9._-]+", "_", s or "").strip("_")
    return s or "checklist"

FORM_HTML = r"""<!DOCTYPE html><html lang="fr"><head><meta charset="utf-8"><title>Checklist PM — formulaire</title>
<style>
:root { --navy:#12365e; }
body { font-family: system-ui, sans-serif; background:#eef1f6; margin:0; padding:18px 12px 80px; color:#1a1a1a; }
.wrap { max-width: 980px; margin: 0 auto; }
h1 { font-size:19px; color:var(--navy); margin:6px 0 2px; }
.sub { color:#555; font-size:12px; margin-bottom:14px; }
section { background:#fff; border:1px solid #d5dce6; border-radius:8px; padding:14px; margin:10px 0; }
h2 { font-size:13px; color:var(--navy); text-transform:uppercase; letter-spacing:.6px; border-bottom:2px solid var(--navy); padding-bottom:4px; margin:0 0 10px; }
label.f { display:block; font-size:11px; color:#444; margin:6px 0 2px; font-weight:600; }
input[type=text], select, textarea { width:100%; box-sizing:border-box; border:1px solid #b9c4d2; border-radius:5px; padding:6px 8px; font-size:13px; font-family:inherit; }
textarea { min-height:60px; resize:vertical; }
.grid { display:grid; grid-template-columns:repeat(auto-fit,minmax(220px,1fr)); gap:10px; }
table { width:100%; border-collapse:collapse; font-size:12px; }
th,td { border-bottom:1px solid #e1e6ee; padding:6px 4px; text-align:left; vertical-align:middle; }
th { color:var(--navy); font-size:10.5px; text-transform:uppercase; }
.radios label { margin-right:8px; font-size:12px; cursor:pointer; }
.stickybar { position:fixed; bottom:0; left:0; right:0; background:#fff; border-top:1px solid #d5dce6; padding:10px; text-align:center; }
button { background:var(--navy); color:#fff; border:0; border-radius:6px; padding:10px 26px; font-size:14px; cursor:pointer; }
button:hover { background:#1d4a7a; }
.small { font-size:11px; color:#666; }
</style></head><body>
<div class="wrap">
<h1>Rapport de Maintenance Préventive — Échographe</h1>
<div class="sub">Formulaire unique modèle Samsung. Les champs pré-remplis = dernière intervention (modifiables). « Générer le PDF » produit le rapport final.</div>
<form id="f">
<section><h2>En-tête</h2><div class="grid" id="hdr"></div></section>
<section><h2>I — Maintenance générale</h2>
<div class="grid">
<div><label class="f">Type de maintenance</label><input type="text" name="maint_type"></div>
<div><label class="f">Procédure constructeur</label><select name="proc_ok"><option>OUI</option><option>NON</option></select></div>
<div><label class="f">Date M/S</label><input type="text" name="ms_date" placeholder="jj/mm/aaaa"></div>
<div><label class="f">Action corrective nécessaire ?</label><select name="corrective"><option>NON</option><option>OUI</option></select></div>
</div>
<label class="f">Observations</label><textarea name="obs"></textarea>
<label class="f">Nom de l’ingénieur</label><input type="text" name="engineer" style="max-width:320px">
</section>
<section><h2>II — Matériel utilisé</h2><table id="eq"><thead><tr><th>Dénomination</th><th>Modèle</th><th>N° série</th><th>Étalonnage</th></tr></thead><tbody></tbody></table></section>
<section><h2>IV — Inspection physique</h2><table id="phys"><thead><tr><th>Action</th><th style="width:150px">Résultat</th><th>Observations</th></tr></thead><tbody></tbody></table></section>
<section><h2>V — Tests fonctionnels</h2><div id="func"></div></section>
<section><h2>VI — Nettoyage</h2><table id="clean"><thead><tr><th>Action</th><th style="width:150px">Résultat</th><th>Observations</th></tr></thead><tbody></tbody></table></section>
<section><h2>VII — Inspection Checklist for Probes</h2><div id="probes"></div></section>
</form>
</div>
<div class="stickybar"><button id="go">Générer le .docx (format officiel)</button> <button id="goPdf" style="background:#3c5a7a">PDF (aperçu)</button> <span class="small" id="msg"></span></div>
<script>
const DEFAULTS = __DEFAULTS__;
const $ = (s, p=document) => p.querySelector(s);
const el = (h) => { const t=document.createElement('template'); t.innerHTML=h.trim(); return t.content.firstChild; };
const val = (n, v) => (DEFAULTS[n] ?? v ?? '');
// header
const hdr = [["site","Site / Établissement"],["dept","Service / Département"],["brand","Marque"],["doc_date","Date"],["wo","N° WO"]];
const todayFr = new Date().toLocaleDateString('fr-FR');
for (const [n,l] of hdr) { const dv = (n==='doc_date' && !val(n)) ? todayFr : val(n); $('#hdr').appendChild(el(`<div><label class="f">${l}</label><input type="text" name="${n}" value="${String(dv).replace(/"/g,'&quot;')}"></div>`)); }
// scalar fields
document.querySelectorAll('[name=maint_type],[name=ms_date],[name=engineer],[name=obs]').forEach(e => e.value = val(e.name, e.type==='textarea'?'':''));
document.querySelector('[name=proc_ok]').value = DEFAULTS.proc_ok || 'OUI';
document.querySelector('[name=corrective]').value = DEFAULTS.corrective || 'NON';
// equipment rows
const eqBody = $('#eq tbody');
for (let i=1;i<=5;i++){
  const tr = document.createElement('tr');
  for (const k of ['name','model','sn','cal']){
    tr.innerHTML += `<td><input type="text" name="eq${i}_${k}" value="${String(val('eq'+i+'_'+k)).replace(/"/g,'&quot;')}"></td>`;
  }
  eqBody.appendChild(tr);
}
// ok/nc/na rows
function okNaRow(tb, id, label){
  const tr = document.createElement('tr');
  const cur = DEFAULTS[id] || '';
  tr.innerHTML = `<td>${label}</td><td class="radios">${['OK','NC','NA'].map(o=>`<label><input type="radio" name="${id}" value="${o}" ${cur===o?'checked':''}>${o}</label>`).join('')}</td><td><input type="text" name="${id}_obs" value="${String(val(id+'_obs')).replace(/"/g,'&quot;')}"></td>`;
  tb.appendChild(tr);
}
const PHYS = __PHYS__;
const physTb = $('#phys tbody'); PHYS.forEach(([id,label]) => okNaRow(physTb, id, label));
const CLEAN = __CLEAN__;
const cleanTb = $('#clean tbody'); CLEAN.forEach(([id,label]) => okNaRow(cleanTb, id, label));
// functional tests
const FUNC = __FUNC__;
const func = $('#func');
FUNC.forEach(([id,no,cat,crit]) => {
  const d = el(`<div style="border:1px solid #e1e6ee;border-radius:6px;padding:8px;margin:6px 0"><div style="font-size:12px;font-weight:700;color:#12365e">Test ${no} — ${cat}</div><div class="small" style="white-space:pre-wrap;margin:4px 0">${crit}</div><label class="f">Résultat (C/NC) / Commentaire</label><textarea name="${id}" style="min-height:70px">${(DEFAULTS[id]||'').replace(/</g,'&lt;')}</textarea></div>`);
  func.appendChild(d);
});
const PROBES = __PROBES__;
const probes = $('#probes');
PROBES.forEach(([id,no,cat,crit]) => {
  const d = el(`<div style="border:1px solid #e1e6ee;border-radius:6px;padding:8px;margin:6px 0"><div style="font-size:12px;font-weight:700;color:#12365e">Sonde ${no} — ${cat}</div><label class="f">${crit}</label><textarea name="${id}" style="min-height:70px">${(DEFAULTS[id]||'').replace(/</g,'&lt;')}</textarea></div>`);
  probes.appendChild(d);
});
// submit
async function submitForm(fmt) {
  const fd = new FormData(document.getElementById('f'));
  const data = {};
  for (const [k,v] of fd.entries()) data[k] = v;
  document.getElementById('msg').textContent = 'Génération…';
  const res = await fetch('/api/generate?format=' + fmt, {method:'POST', headers:{'Content-Type':'application/json'}, body: JSON.stringify(data)});
  if (!res.ok) { document.getElementById('msg').textContent = 'Erreur : ' + await res.text(); return; }
  const blob = await res.blob();
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = res.headers.get('X-Filename') || 'checklist.pdf';
  a.click();
  document.getElementById('msg').textContent = (fmt === 'pdf' ? 'PDF' : '.docx') + ' généré ✓';
}
document.getElementById('go').addEventListener('click', () => submitForm('docx'));
document.getElementById('goPdf').addEventListener('click', () => submitForm('pdf'));
</script>
</body></html>"""

def schema_for_js():
    func = [[fid, no, cat, crit] for fid, no, cat, crit, _ in FUNC_TESTS]
    probes = [[fid, no, cat, crit] for fid, no, cat, crit, _ in PROBE_ROWS]
    return {"PHYS": [[fid, label] for fid, label, _ in PHYS_ROWS],
            "CLEAN": CLEAN_ROWS, "FUNC": func, "PROBES": probes}

class Handler(BaseHTTPRequestHandler):
    def _send(self, code, body, ctype="application/json; charset=utf-8", headers=None):
        data = body if isinstance(body, bytes) else body.encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        for k, v in (headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, format, *args):
        pass

    def do_GET(self):
        if self.path == "/":
            s = schema_for_js()
            html_out = (FORM_HTML.replace("__DEFAULTS__", json.dumps(_load_defaults(), ensure_ascii=False))
                        .replace("__PHYS__", json.dumps(s["PHYS"], ensure_ascii=False))
                        .replace("__CLEAN__", json.dumps(s["CLEAN"], ensure_ascii=False))
                        .replace("__FUNC__", json.dumps(s["FUNC"], ensure_ascii=False))
                        .replace("__PROBES__", json.dumps(s["PROBES"], ensure_ascii=False)))
            self._send(200, html_out, "text/html; charset=utf-8")
        elif self.path == "/api/defaults":
            self._send(200, json.dumps(_load_defaults(), ensure_ascii=False))
        else:
            self._send(404, '{"error":"not found"}')

    def do_POST(self):
        from urllib.parse import urlparse, parse_qs
        parsed = urlparse(self.path)
        if parsed.path != "/api/generate":
            self._send(404, "not found"); return
        fmt = (parse_qs(parsed.query).get("format") or ["docx"])[0]
        try:
            length = int(self.headers.get("Content-Length", "0"))
            values = json.loads(self.rfile.read(length) or b"{}")
            if fmt == "pdf":
                payload, filename = generate_pdf(values)
                ctype = "application/pdf"
            else:
                payload, filename = generate_docx(values)
                ctype = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            self._send(200, payload, ctype,
                       {"Content-Disposition": f'attachment; filename="{filename}"',
                        "X-Filename": filename})
        except Exception as e:
            self._send(500, str(e).encode(), "text/plain; charset=utf-8")

def _load_defaults():
    if DEFAULTS_FILE.exists():
        try:
            return json.loads(DEFAULTS_FILE.read_text())
        except Exception:
            return {}
    return {}

def generate_docx(values):
    try:
        import docx_fill
    except ImportError as e:
        raise RuntimeError("python-docx manquant : pip install python-docx (" + str(e) + ")")
    if not TEMPLATE.exists():
        raise RuntimeError(f"Modèle introuvable : {TEMPLATE} (déposer le .docx modèle à cet emplacement — non versionné)")
    OUT.mkdir(exist_ok=True)
    wo = safe_filename(values.get("wo") or "WO")
    stamp = date.today().strftime("%Y%m%d")
    filename = f"CHECKLIST_PM_{wo}_{stamp}.docx"
    tmp = OUT / filename
    docx_fill.fill_docx(values, TEMPLATE, tmp)
    return tmp.read_bytes(), filename

def generate_pdf(values):
    OUT.mkdir(exist_ok=True)
    wo = safe_filename(values.get("wo") or "WO")
    stamp = date.today().strftime("%Y%m%d")
    filename = f"CHECKLIST_PM_{wo}_{stamp}.pdf"
    out_pdf = OUT / filename
    html_doc = render_html(values)
    with tempfile.NamedTemporaryFile("w", suffix=".html", delete=False, dir=OUT) as f:
        f.write(html_doc)
        tmp_html = Path(f.name)
    try:
        subprocess.run(
            ["google-chrome", "--headless=new", "--disable-gpu", "--no-sandbox",
             "--no-pdf-header-footer", "--print-to-pdf=" + str(out_pdf), tmp_html.as_uri()],
            check=True, timeout=120,
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    finally:
        tmp_html.unlink(missing_ok=True)
    if not out_pdf.exists() or out_pdf.stat().st_size < 1000:
        raise RuntimeError("La génération PDF a échoué (chrome headless)")
    return out_pdf.read_bytes(), filename

def main():
    port = PORT
    if "--port" in sys.argv:
        port = int(sys.argv[sys.argv.index("--port") + 1])
    print(f"Checklist PM — http://127.0.0.1:{port}")
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()

if __name__ == "__main__":
    main()
