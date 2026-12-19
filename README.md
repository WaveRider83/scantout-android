# Scantout Android

<p align="center"><img src="logo.png" alt="Scantout logo" width="220"></p>

**Scantout** — scan OCR local pour Android : photographie un document, détection automatique des zones de texte, sélection tactile, copie en un geste. Sans compte, sans cloud, sans fioritures.

## Fonctionnalités

- 📷 Capture plein écran (CameraX) : tap-focus, torche, zoom pincement, mode rafale avec sélection de la meilleure image, aide au cadrage document
- 🔍 OCR 100 % local (ML Kit + PP-OCR ONNX), boîtes orientées, copies multi-zones
- ✋ Sélection multi-zones au toucher, copie de la sélection ou de tout le texte
- ✏️ Texte éditable avant copie
- 🗂️ Historique local : miniatures, ré-analyse à la demande, groupes et sous-groupes, notes par capture, export PDF/image/texte
- 🧾 Notes de frais : détection automatique des tickets (date, lieu, montant, TVA), fiches par capture, récap par mois
- ☁️ Sauvegarde OneDrive optionnelle (manuelle, miroir incrémental) — tout reste local par défaut
- 🔒 100 % local : aucun compte, aucune donnée envoyée sans action explicite

## Installation (beta)

Télécharger `scantout.apk` depuis la dernière [release](../../releases/latest), puis installer (autoriser les sources inconnues). Android 8.0+ (API 26), arm64-v8a.

Signature debug — Android peut afficher « Appli non sécurisée » : c'est normal pour une beta, valider quand même.

Premier test conseillé : ouvrir l'app et scanner une étiquette réelle pour vérifier la lecture OCR.

## Licence

Projet personnel — tous droits réservés (pas de licence open source pour l'instant).
