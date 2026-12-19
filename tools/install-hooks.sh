#!/usr/bin/env bash
# Installe le contrôle anti-fuite dans ce dépôt : aucun push ne part sans vérification.
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
cp tools/git-hooks/pre-push .git/hooks/pre-push
chmod +x .git/hooks/pre-push
chmod +x tools/publish.sh
echo "contrôle installé : .git/hooks/pre-push"
