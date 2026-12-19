#!/bin/sh
# Installe le garde-fou anti-fuite dans un clone de scantout-v5.
#
# Le dépôt est public : un commit publié ne s'efface pas, il faut réécrire l'historique
# (554 commits l'ont été une fois). Ce hook fait tourner le contrôle avant chaque commit,
# pour que la question « comment être sûr de ne pas refaire l'erreur » ait une réponse
# mécanique et non un effort de mémoire.
set -e
cd "$(git rev-parse --show-toplevel)"
HOOK="$(git rev-parse --git-common-dir)/hooks/pre-commit"

if [ ! -f tools/check_no_leak.py ]; then
    echo "tools/check_no_leak.py introuvable : rien installé" >&2
    exit 1
fi

cat > "$HOOK" <<'HOOK_EOF'
#!/bin/sh
# Refuse un commit qui publierait une donnée privée (termes, plaques, chemins interdits).
# Posé par tools/install_hooks.sh — ne pas éditer ici.
[ -f tools/check_no_leak.py ] || exit 0
exec python3 tools/check_no_leak.py --staged
HOOK_EOF
chmod +x "$HOOK"
echo "hook installé : $HOOK"

if [ ! -f "$HOME/.config/scantout/private-terms.txt" ]; then
    echo "! liste de termes absente : $HOME/.config/scantout/private-terms.txt" >&2
    echo "  recopie les noms depuis groups.json du téléphone, une ligne par nom." >&2
fi
