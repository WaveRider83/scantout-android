# Module WO — plan & périmètre

Objectif : générer des **demandes de WO (Work Order)** remplies à partir d'une capture écran (photo de plaque SN), sans sortir de Scantout. Séparé strictement de la gestion captures/historique : le module vit dans `com.ric.scantoutv5.wo` et n'a **qu'un seul point d'entrée** côté app caméra (icône document dans la barre de sélection, `CapturesScreen.kt`).

## Frontière du module

- `com.ric.scantoutv5.wo.WoScreen` — écran unique (formulaire + profils + import + génération). Entré depuis la sélection de captures : la **photo la plus ancienne** de la sélection sert de source OCR (SN / modèle).
- `com.ric.scantoutv5.wo.WoDoc` — génération du `.docx` depuis `assets/wo_template.docx` (chirurgie XML dans le ZIP : remplacement des cellules « valeur » des deux tables CM/PM + bloc de signature). Aucun envoi réseau.
- `com.ric.scantoutv5.wo.WoClients` / `WoProfiles` — bases locales JSON (`files/wo_clients.json`, `files/wo_profiles.json`, signature PNG dans `files/signatures/`). **Rien n'est partagé, synchronisé ou envoyé.**
- `com.ric.scantoutv5.wo.ImportTable` — lecture `.xlsx` / `.csv` + détection multi-format des colonnes (synonymes FR/EN, scoring, profil de correspondance mémorisé par signature de fichier). Données importées → uniquement en local.
- La caméra/historique ne connaît du module que `WoScreen` (paramètre `sourcePath`). Aucune donnée client/machine ne remonte vers la gestion des captures.

Confidentialité : le classeur Excel reste sur l'appareil ; suppression possible (bouton « Base : N » → effacer). Seule exception réseau, **optionnelle et déclenchée par l'utilisateur** : validation du N° TVA FR sur l'API publique française/européenne (VIES) — n'envoie que le SIREN, jamais le nom/adresse/téléphone du client. La TVA peut aussi être calculée **hors ligne** depuis le SIREN (formule officielle `clé = (12 + 3 × (SIREN mod 97)) mod 97`).

## Contenu du document généré

En-tête libre (en-tête « sous garantie », client, à l'attention de, adresse, téléphone, ligne machine `Modèle   SN          descriptif`), puis les deux tables du modèle : **CM** et **PM** (mêmes données), puis **Signature** : image dessinée/importée + nom/fonction/e-mail/matricule du profil.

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
- Modèles : pour changer la mise en page, remplacer `assets/wo_template.docx` (les libellés de cellules sont les ancres)
- Tests : vérifier l'ouverture dans Word/LibreOffice (structure minimale validity), écran vérifié sur S22

## Backup

État avant intervention complet dans `~/projects/backups/scantout-v5_20261130_2155_pre-wo/` (copie complète du repo).
