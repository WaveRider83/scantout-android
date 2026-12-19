#!/usr/bin/env bash
# Publication vers GitHub — refusée si une seule donnée privée s'y trouve.
#
# Le dépôt local garde tout : branches de travail, essais, worktrees. GitHub ne reçoit que ce qui
# a été vérifié. Le contrôle porte sur les trois surfaces : ce que le commit va publier, tout
# l'arbre suivi, et l'historique complet des commits. Un seul refus arrête la publication.
set -euo pipefail

cd "$(dirname "$0")/.."
CONTROLE="python3 tools/check_no_leak.py"

echo "— contrôle : ce que le commit va publier"
$CONTROLE --staged

echo "— contrôle : tout l'arbre suivi"
$CONTROLE --all

echo "— contrôle : l'historique des commits"
$CONTROLE --history

echo "— publication vers $1"
git push "$@"
