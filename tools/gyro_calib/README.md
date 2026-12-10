# Calibration gyro rotation-seule (P4) — capture + fit

Chaîne en deux temps, volontairement séparée : **l'app ne calcule aucune constante**, elle
enregistre ; **le fit tourne hors app** et imprime la ligne Kotlin à coller dans
`ImuCalibration.byModel`.

## 1. Capture sur l'appareil

1. Caméra → menu ⋮ → *Détection doc : OpenCV* (la capture a besoin des quads).
2. Menu ⋮ → **Capture calib gyro : ON**. Fichier ouvert :
   `filesDir/gyro_calib/calib_<Build.MODEL>_<epoch>.csv`.
3. « Shake » **20 s** : document bien visible, cadré, puis rotations franches mais continues —
   **autour des 3 axes** (lacet, tangage, roulis), ±10 à 20° par mouvement, sans translation
   volontaire ni sortie de cadre. Un mouvement mono-axe rend `scale` et l'offset de cet axe
   indiscernables : le fit le signalera par un résidu qui ne baisse pas.
4. Menu ⋮ → **Capture calib gyro : OFF**, puis récupérer le fichier :

       adb shell run-as com.ric.scantoutv5 cat files/gyro_calib/calib_<MODELE>_<ms>.csv > capture.csv
       # ou : adb exec-out run-as com.ric.scantoutv5 cat files/gyro_calib/<fichier> > capture.csv

## 2. Fit et validation (PC)

    python3 tools/gyro_calib/fit_gyro_calib.py capture.csv --model SM-S901B

Sortie : résidu de reprojection **avant** (identité) et **après** (RMS et par axe, px), les
4 paramètres, et la ligne Kotlin prête à coller. Le script refuse (`exit 3`) si la calibration
n'améliore pas le résidu : dans ce cas **ne rien intégrer**.

Auto-test du pipeline (à relancer après toute modification du script) :

    python3 tools/gyro_calib/fit_gyro_calib.py --selftest

Il génère une capture synthétique dont les paramètres sont connus et vérifie que le fit les
retrouve (erreur constatée < 0.01° et < 1e-4 sur `scale`, résidu ramené au plancher de bruit).

## 3. Critère de validation sur device (§2 de la carte t_dc35f0b1)

- résidu de reprojection en baisse sur la capture de validation (pas celle du fit) ;
- sur **S22** (gyro plus bruité), la borne 150 ms tient **sans dérive visible** sur 30 s de
  preview continue.

## État (10/12)

- Outillage : livré (capture + fit + tests).
- Table `ImuCalibration.byModel` : **vide**. Aucune constante n'est inventée ; tant qu'elle est
  vide, tous les modèles utilisent l'identité et la chaîne P1 est inchangée.
- **Bloqué sur la donnée** : capture « shake » S22 et S25 non disponibles (S25 bientôt
  indisponible) ⇒ calibration = dette capteur, à lever avec une session de 20 s par modèle.
