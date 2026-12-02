# checklist-pm — Rapport de Maintenance Préventive (échographe Samsung)

Outil local (100 % hors-ligne) pour produire le rapport de maintenance
préventive depuis un formulaire web : remplit le **.docx modèle** (format officiel
conservé) et/ou génère un PDF d'aperçu.

## Utilisation

```bash
python3 checklist_pm.py          # http://127.0.0.1:8777
python3 checklist_pm.py --port 8899
```

Dépendance pour la sortie .docx : `python3 -m pip install python-docx`.
Ouvrir le lien, remplir, puis :

- **Générer le .docx (format officiel)** → copie remplie du modèle, mise en page Word d'origine conservée (déposée aussi dans `out/`) — c'est le fichier à archiver/diffuser ;
- **PDF (aperçu)** → rendu HTML→Chrome, pratique en aperçu, pas le format officiel.


## Données

- `template.docx` — copie locale du modèle client (**non versionné**). Le remplissage utilise des indices (table, ligne, cellule) figés sur ce modèle : si le modèle change de structure, mettre à jour `docx_fill.py`.
- `defaults.json` — valeurs par défaut du formulaire (site, matériel, sondes, ingénieur…).
  **Non versionné** (données client/hôpital). Copier/adapter librement.
- `out/` — .docx/PDF générés. **Non versionné**.
- Le modèle Word d'origine (client) n'est pas dans le repo.

## Technique

- Serveur stdlib `http.server`, aucun dépôt tiers.
- Rendu PDF : `google-chrome --headless --print-to-pdf` (Chrome requis sur la machine).
- Le HTML est généré à la volée ; la mise en page reproduit le rapport modèle
  (en-tête, sections I–VII, OK/NC/NA, tables tests fonctionnels et sondes).


