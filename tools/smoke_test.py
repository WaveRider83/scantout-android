#!/usr/bin/env python3
"""
Smoke test non-régression — scantout-v5 (téléphone de Ric).

Vérifie l'app réelle installée sur l'appareil :
  A. Données     : groups.json valide (ids uniques, parents résolus, acyclique,
                   pages existantes et sans appartenance multiple)
  B. UI          : écran historique joignable, entrée "Sélection multiple"
                   bascule dans les deux sens, dépliage/repliage d'un groupe,
                   bascule de tri — le tout réversible, RIEN de destructif.

Usage :
  python3 tools/smoke_test.py            # tout le scénario
  python3 tools/smoke_test.py --no-ui    # uniquement les vérifications données
  python3 tools/smoke_test.py --install  # réinstalle d'abord l'APK debug

Env :
  ADB                chemin adb (défaut: ~/android-sdk/platform-tools/adb)
  SMOKE_SERIAL       série adb (défaut: unique appareil connecté)
  SMOKE_HISTORY_TAP  "x,y" du bouton Historique si non détecté (défaut 125,2763)

Sortie : code 0 si tout passe, 1 sinon. Captures : tools/smoke_shots/
"""
import json
import os
import re
import subprocess
import sys
import time

APK = "app/build/outputs/apk/debug/app-debug.apk"
PKG = "com.ric.scantoutv5"
SHOT_DIR = os.path.join(os.path.dirname(__file__), "smoke_shots")
ADB = os.environ.get("ADB", os.path.expanduser("~/android-sdk/platform-tools/adb"))
SERIAL = os.environ.get("SMOKE_SERIAL", "").strip()
HISTORY_TAP = tuple(int(v) for v in os.environ.get("SMOKE_HISTORY_TAP", "125,2763").split(","))

results = []
def check(name, ok, detail=""):
    results.append((name, bool(ok), detail))
    print(f"[{'PASS' if ok else 'FAIL'}] {name}" + (f" — {detail}" if detail else ""))

def adb(*args, check_=True):
    cmd = [ADB] + (["-s", SERIAL] if SERIAL else []) + list(args)
    r = subprocess.run(cmd, capture_output=True, text=True, timeout=120)
    if check_ and r.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} -> {r.returncode}: {r.stderr.strip()}")
    return r.stdout

def sh(cmd, check_=True):
    return adb("shell", cmd, check_=check_)

def dump_ui():
    sh("uiautomator dump /sdcard/smoke_view.xml >/dev/null", check_=False)
    return sh("cat /sdcard/smoke_view.xml")

def nodes(xml):
    """(text, desc, bounds, clickable) pour chaque node."""
    out = []
    for m in re.finditer(r"<node ([^/]*)/>", xml):
        attrs = dict(re.findall(r'([\w-]+)="([^"]*)"', m.group(1)))
        b = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", attrs.get("bounds", ""))
        if b:
            out.append((attrs.get("text", ""), attrs.get("content-desc", ""),
                        tuple(int(v) for v in b.groups()), attrs.get("clickable") == "true"))
    return out

def find(xml, desc=None, text=None):
    for t, d, b, _ in nodes(xml):
        if desc is not None and d == desc:
            return t, d, b
        if text is not None and t == text:
            return t, d, b
    return None

def tap_bounds(b):
    adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
    time.sleep(0.8)

def screenshot(name):
    os.makedirs(SHOT_DIR, exist_ok=True)
    path = os.path.join(SHOT_DIR, name)
    cmd = [ADB] + (["-s", SERIAL] if SERIAL else []) + ["exec-out", "screencap", "-p"]
    with open(path, "wb") as f:
        f.write(subprocess.run(cmd, capture_output=True, check=True).stdout)
    return path

def groups_json():
    raw = sh(f"run-as {PKG} cat files/groups.json")
    return json.loads(raw)

def disk_files():
    out = sh(f"run-as {PKG} ls files/scans")
    return set(out.split())

def check_data():
    try:
        g = groups_json()
    except Exception as e:
        check("groups.json lisible", False, str(e))
        return
    groups = g.get("groups", [])
    ids = [x["id"] for x in groups]
    check("ids uniques", len(set(ids)) == len(ids), f"{len(ids)} groupes")
    idset = set(ids)
    refs_ok = all(x.get("parentId") in idset for x in groups if x.get("parentId"))
    check("parentId résolus", refs_ok)
    # acyclicité
    parent = {x["id"]: x.get("parentId") for x in groups}
    acyclic = True
    for start in ids:
        seen, cur = set(), parent.get(start)
        while cur:
            if cur in seen:
                acyclic = False
                break
            seen.add(cur)
            cur = parent.get(cur)
    check("pas de cycle parent", acyclic)
    pages = [p for x in groups for p in x.get("pages", [])]
    check("aucune page dans deux groupes", len(pages) == len(set(pages)), f"{len(pages)} pages")
    try:
        files = disk_files()
        missing = [p for p in pages if p not in files]
        check("toutes les pages existent sur disque", not missing, f"manquantes: {missing[:3]}")
    except Exception as e:
        check("accès fichiers (run-as)", False, str(e))

def ensure_history():
    xml = dump_ui()
    if find(xml, desc="Sélection multiple"):
        return True
    adb("shell", "input", "tap", str(HISTORY_TAP[0]), str(HISTORY_TAP[1]))
    time.sleep(1.5)
    xml = dump_ui()
    return bool(find(xml, desc="Sélection multiple"))

def check_ui():
    if not ensure_history():
        check("écran Historique joignable", False, "bouton Historique introuvable (SMOKE_HISTORY_TAP ?)")
        return
    check("écran Historique joignable", True)

    # --- bascule sélection multiple on/off (réversible)
    def sel_active(xml):
        return any("Tout sélect" in d or "Tout sélect" in t for t, d, _, _ in nodes(xml))

    def exit_selection():
        xml = dump_ui()
        hit = find(xml, desc="Quitter la sélection")
        if hit:
            tap_bounds(hit[2])
            time.sleep(0.6)
            return True
        return False

    xml = dump_ui()
    if sel_active(xml):  # état de départ normalisé
        exit_selection()
        xml = dump_ui()
    before = sel_active(xml)
    hit = find(xml, desc="Sélection multiple")
    tap_bounds(hit[2])
    time.sleep(0.6)
    xml = dump_ui()
    after = sel_active(xml)
    check("mode sélection activé au tap", not before and after, f"avant={before} après={after}")
    exit_selection()
    xml = dump_ui()
    check("mode sélection quitté via « Quitter la sélection »", not sel_active(xml))

    # --- déplier/replier un groupe (réversible)
    xml = dump_ui()
    expand = find(xml, desc="Déplier le groupe")
    collapse = find(xml, desc="Replier le groupe")
    if expand:
        target_desc, other = "Déplier le groupe", "Replier le groupe"
        hit = expand
    elif collapse:
        target_desc, other = "Replier le groupe", "Déplier le groupe"
        hit = collapse
    else:
        check("bouton déplier/replier présent", False)
        target_desc = None
    if target_desc:
        tap_bounds(hit[2]); time.sleep(0.8)
        xml = dump_ui()
        flipped = find(xml, desc=other)
        check(f"bascule {target_desc.lower()} -> {other.lower()}", bool(flipped))
        if flipped:  # revenir à l'état initial
            tap_bounds(flipped[2]); time.sleep(0.8)

    # --- bascule de tri (réversible)
    xml = dump_ui()
    # sécurité : si le mode sélection est resté actif, on le quitte
    if any("Tout sélect" in d for t, d, _, _ in nodes(xml)):
        hit = find(xml, desc="Quitter la sélection")
        if hit:
            tap_bounds(hit[2])
            time.sleep(0.6)
            xml = dump_ui()
    sort_btn = None
    for t, d, b, _ in nodes(xml):
        if d.startswith("Ordre "):
            sort_btn = (t, d, b)
            break
    if sort_btn:
        before = sort_btn[1]
        tap_bounds(sort_btn[2]); time.sleep(0.8)
        xml = dump_ui()
        after = None
        after = None
        for t, d, b, _ in nodes(xml):
            if d.startswith("Ordre "):
                after = d
        check("bascule de tri change d'état", after is not None and after != before, f"{before} -> {after}")
        # restaurer l'ordre d'origine (cycle à 3 états)
        for _ in range(3):
            cur = next((d for t, d, b, _ in nodes(dump_ui()) if d.startswith("Ordre ")), None)
            if cur == before:
                break
            xml2 = dump_ui()
            for t, d, b, _ in nodes(xml2):
                if d.startswith("Ordre "):
                    tap_bounds(b)
                    break
            time.sleep(0.6)
    else:
        check("bouton de tri trouvé", False)
    screenshot("smoke_final.png")

def main():
    if "--install" in sys.argv:
        print("== install ==")
        adb("install", "-r", APK)
    print("== données ==")
    # relancer l'app proprement
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
    time.sleep(3)
    check_data()
    if "--no-ui" not in sys.argv:
        print("== ui ==")
        check_ui()
    failed = [n for n, ok, _ in results if not ok]
    print()
    print(f"{len(results) - len(failed)}/{len(results)} checks OK")
    sys.exit(1 if failed else 0)

if __name__ == "__main__":
    main()
