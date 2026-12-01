# Module WO — plan & périmètre

Objectif : générer des **demandes de WO (Work Order)** remplies à partir d'une capture écran (photo de plaque SN), sans sortir de Scantout. Séparé strictement de la gestion captures/historique : le module vit dans `com.ric.scantoutv5.wo` et n'a **qu'un seul point d'entrée** côté app caméra (icône document dans la barre de sélection, `CapturesScreen.kt`).

## Frontière du module

- `com.ric.scantoutv5.wo.WoScreen` — écran unique (formulaire + profils + import + génération). Entré depuis la sélection de captures : la **photo la plus ancienne** de la sélection sert de source OCR (SN / modèle).
- `com.ric.scantoutv5.wo.WoDoc` — utilitaires (`tvaFrFromSiren`). **Aucun modèle n'est embarqué** : la génération passe exclusivement par les modèles `.docx` importés par l'utilisateur (voir « Modèles de documents »).
- `com.ric.scantoutv5.wo.WoClients` / `WoProfiles` — bases locales JSON (`files/wo_clients.json`, `files/wo_profiles.json`, signature PNG dans `files/signatures/`). **Rien n'est partagé, synchronisé ou envoyé.**
- `com.ric.scantoutv5.wo.ImportTable` — lecture `.xlsx` / `.csv` + détection multi-format des colonnes (synonymes FR/EN, scoring, profil de correspondance mémorisé par signature de fichier). Données importées → uniquement en local.
- La caméra/historique ne connaît du module que `WoScreen` (paramètre `sourcePath`). Aucune donnée client/machine ne remonte vers la gestion des captures.

Confidentialité : le classeur Excel reste sur l'appareil ; suppression possible (bouton « Base : N » → effacer). Seule exception réseau, **optionnelle et déclenchée par l'utilisateur** : validation du N° TVA FR sur l'API publique française/européenne (VIES) — n'envoie que le SIREN, jamais le nom/adresse/téléphone du client. La TVA peut aussi être calculée **hors ligne** depuis le SIREN (formule officielle `clé = (12 + 3 × (SIREN mod 97)) mod 97`).

## Contenu du document généré

La mise en page dépend du modèle importé par le technicien. Le document généré contient les valeurs des jetons mappés (`{{token}}`) : client, machine, garantie, appel, signature du profil si le modèle gère la signature. Scantout n'embarque aucun modèle ; chaque technicien importe le sien (Réglages → Modèles).

## Profils technicien/ingénieur

Nom, fonction, e-mail pro, matricule, signature (dessin au doigt ou image importée). Un profil est sélectionné dans le formulaire ; nom + matricule pré-remplissent le WO ; la signature est intégrée au `.docx`.

## Base clients/machines locale

Import multi-format : `.xlsx` (styles dates gérés) et `.csv` (`;`, `,`, tabulation). Détection des colonnes par en-têtes (nom, adresse, CP/ville, téléphone, TVA, SIREN/SIRET, warranties, modèle, SN, contrat, technicien, à l'attention de) avec écran de confirmation et mémorisation par signature de fichier. Recherche instantanée dans le formulaire (nom / SN / SIREN).

## État v0.1 (dans cette livraison)

- Écran WO complet, génération + partage Android (`.docx`)
- Profils (CRUD + signature), TVA auto + validation VIES optionnelle
- Import clients/machines, base locale, recherche/remplissage
- Séparation package `com.ric.scantoutv5.wo` ; entrée unique dans la gestion des captures

## Limites / suites possibles

- Pas d'envoi e-mail direct (partage Android uniquement) ; ajouter un `ACTION_SENDTO mailto:` si voulu
- Lecture xlsx sans styles complexes (formules non évaluées : on lit la valeur en cache)
- Modèles : aucun modèle embarqué ; chaque technicien importe le sien (icône crayon « Modèles » dans l'écran WO). Pas de fallback caché.
- Tests : vérifier l'ouverture dans Word/LibreOffice (structure minimale validity), écran vérifié sur S22

## Backup

État avant intervention complet dans `~/projects/backups/scantout-v5_20261130_2155_pre-wo/` (copie complète du repo).

## Assistant document (v0.1.1)

Le bouton « Charger un fichier » (icône dans le champ de recherche Client) accepte tout type de fichier :
- .xlsx / .csv / .tsv → choix : « Assistant » (détection de valeurs : SN, SIREN/SIRET, TVA FR, téléphone, adresse, dates, ingénieur, réf. rapport) ou « Import tableau » (lignes clients/machines, mapping mémorisé)
- tout le reste (txt, md, log, docx…) → extraction de texte 100 % locale, détection des mêmes candidats ; chaque candidat s'applique d'un tap (bouton « Appliquer »).
- Rien n'est envoyé en ligne ; le document n'est lu qu'en local, à la demande.

## Modèles de documents (2026-11-30)

Système d'import de modèles `.docx` avec jetons `{{token}}` :

- `Templates.kt` : stockage privé (`files/templates/<id>.docx` + `<id>.json` mapping token→source), détection des jetons (`{{token}}` dans document/header/footer), génération (remplacement XML-échappé dans les zip entries du .docx).
- `TemplatesScreen.kt` : liste, import via SAF, suppression, écran « Régler » (mapping jeton→champ), « Générer » depuis le WO courant.
- Sources de données : champs du formulaire WO (sn, modele, client…), profil technicien, système (date, wo_numero). Valeurs vides → jeton laissé tel quel + avertissement « jetons non remplis ».
- `BaseScreen.kt` : gestion de la base locale (liste/recherche/édition/suppression, import fichier → mapping existant, vidage). Ouverture via le bouton « Base : N » dans le formulaire WO.
- Auto-remplissage : `LaunchedEffect(sn)` → `WoClients.findBySn` (correspondance exacte normalisée, ≥4 car.) remplit les champs.

Jetons standard : sn, modele, matricule, client_nom, adresse, telephone, attention, siren, siret, tva, contrat, wty_start, wty_end, garantie_ligne, appel_date, appel_heure, down, panne, objet, technicien, prof_nom, prof_role, prof_email, prof_matricule, date, date_iso, wo_numero.

Note : jetons à l'intérieur d'un unique run Word obligatoire (valable pour les docs tokenisés par string-replace). En-tête signature des modèles NON géré (le WO natif garde sa signature via profile).
