#!/usr/bin/env python3
"""Garde-fou anti-fuite pour un dépôt public.

Le dépôt `scantout-android` est public : tout ce qui entre dans un commit est publié,
et un fichier retiré plus tard **reste** dans l'historique (il a fallu réécrire 554
commits pour en sortir des rapports de test). Ce script est le contrôle qui aurait
dû tourner avant chacun de ces commits.

Ce qu'il refuse :
  - les termes privés d'une liste tenue HORS du dépôt (noms de groupes, de clients,
    de personnes) : ~/.config/scantout/private-terms.txt, une ligne par terme ;
  - les motifs qui ressemblent à une donnée personnelle : plaques d'immatriculation,
    adresses IP privées, adresses mail, jetons d'API, chemins Windows utilisateur ;
  - les chemins qui n'ont rien à faire dans un dépôt public : docs/, qa/, kanban/,
    rapports de test, archives.

Usage :
  python3 tools/check_no_leak.py --staged     # ce que le commit va publier (hook)
  python3 tools/check_no_leak.py --all        # tout l'arbre suivi
  python3 tools/check_no_leak.py --history    # tous les commits (lent, avant un push)

Sortie : 0 si propre, 1 avec la liste des endroits à nettoyer.
"""
from __future__ import annotations

import argparse
import re
import subprocess
import sys
from pathlib import Path

TERMS_PATH = Path.home() / ".config" / "scantout" / "private-terms.txt"

# Motifs génériques : ils n'ont pas besoin de connaître les données de Ric, ils
# reconnaissent la *forme* d'une donnée qu'on ne publie pas.
PATTERNS = {
    "plaque ou numéro de série": re.compile(r"\b[A-Z][0-9][A-Z0-9]{10,}\b"),
    "immatriculation française": re.compile(r"\b[A-Z]{2}[- ]?[0-9]{3}[- ]?[A-Z]{2}\b"),
    "adresse IP privée": re.compile(r"\b(?:192\.168|10\.[0-9]|172\.(?:1[6-9]|2[0-9]|3[01]))\.\d+\.\d+\b"),
    # Les domaines d'exemple sont exclus : ils sont là pour illustrer, pas pour fuiter.
    "adresse mail": re.compile(
        r"\b[\w.+-]+@(?!example\.|entreprise\.|domain\.|test\.|mail\.example)"
        r"[\w-]+\.[\w.]{2,}\b"
    ),
    # no-leak-ok : ce sont les préfixes à détecter, pas un jeton.
    "jeton d'API": re.compile(r"\b(?:ghp_|gho_|github_pat_|sk-[A-Za-z0-9]{16,}|AKIA[0-9A-Z]{16})"),  # no-leak-ok : ce sont les prefixes a detecter, pas un jeton
    "chemin utilisateur Windows": re.compile(r"[A-Za-z]:\\\\?Users\\\\?[A-Za-z]"),
}

# Valeurs d'exemple publiques : elles ressemblent à une donnée privée sans en être une
# (format administratif, jeu de test GS1). Les lister ici est un choix explicite, relu.
EXEMPLES_PUBLICS = {
    "AB-123-CD": "format d'immatriculation d'exemple",
    "K111M3GL800027T": "code-barres GS1 d'exemple",
}

FORBIDDEN_PATHS = [
    re.compile(r"^docs/"),
    re.compile(r"^qa/"),
    re.compile(r"^kanban/"),
    re.compile(r"(^|/)rapport[-_]", re.I),
    re.compile(r"\.(zip|bundle|apk|aab|pdf)$"),
]

# Fichiers binaires : pas de scan textuel, seulement le chemin.
BINARY_SUFFIXES = {".png", ".jpg", ".jpeg", ".webp", ".onnx", ".jar", ".ttf", ".otf", ".so"}


def git(*args: str) -> str:
    return subprocess.run(["git", *args], capture_output=True, text=True, check=True).stdout


def git_bytes(*args: str) -> bytes:
    """Objets bruts : l'historique contient des binaires (png, onnx), on ne décode pas au vol."""
    return subprocess.run(["git", *args], capture_output=True, check=True).stdout


def load_terms() -> list[str]:
    if not TERMS_PATH.exists():
        print(f"! liste de termes absente : {TERMS_PATH}", file=sys.stderr)
        print("  seuls les motifs génériques seront contrôlés", file=sys.stderr)
        return []
    terms = [l.strip() for l in TERMS_PATH.read_text(encoding="utf-8").splitlines()]
    return [t for t in terms if t and not t.startswith("#")]


def check_path(path: str, problems: list[str]) -> bool:
    for rx in FORBIDDEN_PATHS:
        if rx.search(path):
            problems.append(f"{path} : chemin interdit dans un dépôt public")
            return True
    return False


def term_pattern(term: str) -> re.Pattern[str]:
    """Un nom propre se cherche tel quel et en mot entier.

    Sans la casse exacte, un nom de groupe court attrapait une variable de code (`tsSt`)
    les bornes de mot, « pm » attraperait `pMap`. Les identifiants longs (plaques)
    n'ont pas ce problème : on les cherche en minuscules pour ne rien laisser passer.
    """
    if term.islower() and len(term) >= 8:
        return re.compile(rf"\b{re.escape(term)}\b", re.I)
    return re.compile(rf"\b{re.escape(term)}\b")


def check_text(path: str, text: str, terms: list[str], problems: list[str]) -> None:
    compiled = [(t, term_pattern(t)) for t in terms]
    for lineno, line in enumerate(text.splitlines(), 1):
        # Échappatoire explicite : une ligne qui porte « no-leak-ok » est un faux positif
        # assumé (exemple de code-barres public, adresse de test). Elle doit le dire.
        if "no-leak-ok" in line:
            continue
        for term, rx in compiled:
            if rx.search(line):
                problems.append(f"{path}:{lineno} : terme privé « {term} »")
        for label, rx in PATTERNS.items():
            for m in rx.finditer(line):
                if m.group(0) in EXEMPLES_PUBLICS:
                    continue
                problems.append(f"{path}:{lineno} : {label} → {m.group(0)}")


def staged_files() -> list[str]:
    return [f for f in git("diff", "--cached", "--name-only", "--diff-filter=ACM").split("\n") if f]


def all_files() -> list[str]:
    return [f for f in git("ls-files").split("\n") if f]


def scan(files: list[str], terms: list[str], problems: list[str], staged: bool) -> None:
    for path in files:
        if check_path(path, problems):
            continue
        if Path(path).suffix.lower() in BINARY_SUFFIXES:
            continue
        try:
            if staged:
                text = git("show", f":{path}")
            else:
                text = Path(path).read_text(encoding="utf-8", errors="replace")
        except (subprocess.CalledProcessError, FileNotFoundError, UnicodeError):
            continue
        check_text(path, text, terms, problems)


def scan_history(terms: list[str], problems: list[str]) -> None:
    commits = [c for c in git("rev-list", "--all").split("\n") if c]
    blobs = git("rev-list", "--all", "--objects").split("\n")
    seen: set[str] = set()
    for line in blobs:
        parts = line.split(" ", 1)
        if len(parts) < 2:
            continue
        sha, path = parts
        if sha in seen or check_path(path, problems):
            seen.add(sha)
            continue
        seen.add(sha)
        try:
            if git("cat-file", "-t", sha).strip() != "blob":
                continue  # commits et arbres : l'identité d'auteur n'est pas du contenu publié
            raw = git_bytes("cat-file", "-p", sha)
        except subprocess.CalledProcessError:
            continue
        if b"\x00" in raw[:8000]:
            continue  # binaire : ni lisible ni utile à fouiller
        text = raw.decode("utf-8", errors="replace")
        if any(p.search(path) for p in FORBIDDEN_PATHS):
            continue
        check_text(f"{path} (historique)", text, terms, problems)
    print(f"  {len(commits)} commits, {len(seen)} objets contrôlés", file=sys.stderr)


def main() -> int:
    ap = argparse.ArgumentParser(description="Refuse de publier une donnée privée.")
    g = ap.add_mutually_exclusive_group(required=True)
    g.add_argument("--staged", action="store_true", help="ce que le commit va publier")
    g.add_argument("--all", action="store_true", help="tout l'arbre suivi")
    g.add_argument("--history", action="store_true", help="tous les commits")
    args = ap.parse_args()

    terms = load_terms()
    problems: list[str] = []

    if args.history:
        scan_history(terms, problems)
    else:
        files = staged_files() if args.staged else all_files()
        if not files:
            return 0
        scan(files, terms, problems, staged=args.staged)

    # Déduplique : un même terme apparaissant 40 fois reste une ligne.
    unique = sorted(set(problems))
    if unique:
        print("ARRÊT : ce contenu ne peut pas être publié.", file=sys.stderr)
        for p in unique[:40]:
            print(f"  - {p}", file=sys.stderr)
        if len(unique) > 40:
            print(f"  … et {len(unique) - 40} autre(s)", file=sys.stderr)
        print("\nCorrige, ou ajoute une exception justifiée dans le contrôle.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
