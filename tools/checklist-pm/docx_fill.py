"""Remplissage du modèle Word (template.docx) de la checklist PM.

Stratégie : indices (table, ligne, colonne) figés — le modèle est stable.
Les cellules fusionnées sont gérées par python-docx (row.cells retourne la
même cellule pour chaque colonne couverte).
On préserve la mise en forme : on réutilise le rPr du premier run existant.
"""
from pathlib import Path

from docx import Document
from docx.oxml.ns import qn
from docx.oxml import OxmlElement

# phys rows: (table, row, label_cell=2, ok=3, nc=4, na=5, obs=6)
PHYS_MAP = [(3, r, f"p{i+1}") for i, r in enumerate(range(2, 10))] + \
           [(4, r, f"p{i+9}") for i, r in enumerate(range(2, 11))]
CLEAN_MAP = [(7, r, f"c{i+1}") for i, r in enumerate(range(2, 5))]
FUNC_MAP = {"f1": (5, 1), "f2": (5, 2), "f3": (5, 3), "f4": (5, 4), "f5": (5, 5), "f6": (5, 6),
            "f7": (6, 0), "f8": (6, 1), "f9": (6, 2), "f10": (6, 3), "f11": (6, 4)}
PROBE_MAP = {f"pb{i}": (9, i) for i in range(1, 7)}
MAT_NAMES = {1: "Multimètre", 2: "Clé USB 16 GB", 3: "Fantôme", 4: "PC de service"}


def _clear_cell(cell):
    """Réduit la cellule à un seul paragraphe vide ; retourne le Paragraph python-docx."""
    paras = cell.paragraphs
    if not paras:
        return cell.add_paragraph()
    first = paras[0]
    for p in paras[1:]:
        p._element.getparent().remove(p._element)
    for run in list(first.runs):
        run._element.getparent().remove(run._element)
    for hl in first._p.findall(qn('w:hyperlink')):
        first._p.remove(hl)
    return first


def _write_cell(cell, text, align=None):
    """Écrit text (multi-lignes accepté) dans la cellule."""
    from docx.enum.text import WD_ALIGN_PARAGRAPH
    p = _clear_cell(cell)
    if align == 'center':
        p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    lines = str(text).split('\n') if str(text) else ['']
    for i, line in enumerate(lines):
        if i > 0:
            r = p.add_run()
            r.add_break()
        p.add_run(line)


def fill_docx(values, template_path, out_path):
    doc = Document(str(template_path))
    t = doc.tables

    def set_cell(table_idx, row, col, text, align=None):
        _write_cell(t[table_idx].rows[row].cells[col], text, align)

    # ---- En-tête (table 0)
    site_block = f"{values.get('site', '')}\n{values.get('dept', '')}".strip()
    set_cell(0, 1, 2, site_block)
    set_cell(0, 1, 3, site_block)  # cellules fusionnées — même cellule
    set_cell(0, 2, 2, values.get('doc_date', ''), align='center')
    set_cell(0, 2, 3, values.get('doc_date', ''), align='center')
    set_cell(0, 2, 4, values.get('wo', ''))

    # ---- I. Maintenance générale (table 1) — R1 et R2 sont deux cellules distinctes identiques
    for r in (1, 2):
        set_cell(1, r, 2, values.get('maint_type', ''))
        set_cell(1, r, 5, values.get('proc_ok', ''))
    set_cell(1, 3, 2, values.get('ms_date', ''))
    set_cell(1, 3, 5, values.get('corrective', ''))
    obs = values.get('obs', '')
    # Observations : cellules fusionnées (1,4)-(2,4)
    set_cell(1, 4, 1, obs)
    set_cell(1, 4, 2, obs)
    set_cell(1, 4, 4, values.get('engineer', ''))
    set_cell(1, 4, 5, values.get('engineer', ''))

    # ---- II. Matériel utilisé (table 2, lignes 2..5)
    mat_rows = [2, 3, 4, 5]
    for i, row_i in enumerate(mat_rows, start=1):
        name = values.get(f'eq{i}_name', '')
        if any(values.get(f'eq{i}_{k}', '').strip() for k in ('name', 'model', 'sn', 'cal')):
            set_cell(2, row_i, 1, values.get(f'eq{i}_name', ''))
            set_cell(2, row_i, 2, values.get(f'eq{i}_model', ''))
            set_cell(2, row_i, 3, values.get(f'eq{i}_sn', ''))
            set_cell(2, row_i, 4, values.get(f'eq{i}_cal', ''))

    # ---- IV. Inspection physique + VI. Nettoyage : OK/NC/NA + observations
    for t_idx, row_i, fid in PHYS_MAP + CLEAN_MAP:
        _tick(t, t_idx, row_i, values.get(fid, ''), values.get(fid + '_obs', ''))
        # libellé éditable (cell 2)
        if fid.startswith('p'):
            pass  # on ne réécrit pas les libellés pour préserver le style d'origine

    # ---- V. Tests fonctionnels (result cell = col 3)
    for fid, (t_idx, row_i) in FUNC_MAP.items():
        set_cell(t_idx, row_i, 3, values.get(fid, ''))

    # ---- VII. Probes (result cell = col 3)
    for fid, (t_idx, row_i) in PROBE_MAP.items():
        set_cell(t_idx, row_i, 3, values.get(fid, ''))

    doc.save(str(out_path))
    return out_path


def _tick(t, t_idx, row_i, val, obs):
    val = (val or '').upper()
    cells = t[t_idx].rows[row_i].cells
    for col, mark in ((3, 'OK'), (4, 'NC'), (5, 'NA')):
        _write_cell(cells[col], 'X' if val == mark else '', align='center')
    _write_cell(cells[6], obs or '')
