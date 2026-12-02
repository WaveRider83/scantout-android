# checklist-pm — Rapport de Maintenance Préventive (échographe Samsung)

Outil local (100 % hors-ligne) pour produire le rapport PDF de maintenance
préventive à partir du formulaire web. Remplit le formulaire, génère le PDF
(A4) avec le layout du modèle « CHECKLIST_PM_ECHO… ».

## Utilisation

```bash
python3 checklist_pm.py          # http://127.0.0.1:8777
python3 checklist_pm.py --port 8899
```

Ouvrir le lien, remplir, cliquer **Générer le PDF** → le fichier
`CHECKLIST_PM_<WO>_<date>.pdf` est téléchargé et une copie est gardée dans `out/`.

## Données

- `defaults.json` — valeurs par défaut du formulaire (site, matériel, sondes, ingénieur…).
  **Non versionné** (données client/hôpital). Copier/adapter librement.
- `out/` — PDFs générés. **Non versionné**.
- Le modèle Word d'origine (client) n'est pas dans le repo.

## Technique

- Serveur stdlib `http.server`, aucun dépôt tiers.
- Rendu PDF : `google-chrome --headless --print-to-pdf` (Chrome requis sur la machine).
- Le HTML est généré à la volée ; la mise en page reproduit le rapport modèle
  (en-tête, sections I–VII, OK/NC/NA, tables tests fonctionnels et sondes).

## Évolution possible

Le rendu actuel n'est pas le .docx d'origine. Pour un PDF pixel-fidèle au
modèle Word : `sudo apt-get install -y libreoffice-writer-nogui` puis brancher
`soffice --headless --convert-to pdf` sur un .docx pré-rempli (non implémenté).
Le formulaire et les champs restent identiques.
