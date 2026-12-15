# IsyCloudBuddy

Application Android autonome de suivi et de pilotage d'une installation solaire
Isypower (Materfrance), sans serveur Home Assistant.

Développée par **SOS82** (Smart Energy & Automation) — licence MIT.

## Nouveautés 0.3.58

- **Accueil allégé** : la prévision solaire sort de l'image, en ligne
  discrète dessous ; pastilles plus légères et translucides, maison et
  décor dégagés, **transparence des pastilles réglable** dans
  Réglages → Maison personnalisée.
- **La villa suit vos panneaux** : toit seul, sol seul ou les deux selon
  les cases cochées (option inactive si vous avez inséré votre propre
  photo). Panneaux toit/sol décochés : valeur et flux retirés de
  l'Accueil, total PV réel conservé avec mention « part masquée incluse ».
- **Placement des équipements** aussi sur la villa par défaut, pas
  seulement sur photo personnalisée.
- **Micro-onduleur sur prise backup Titan** : si vous branchez un
  micro-onduleur en production sur la prise backup, l'application peut
  l'afficher (puissance et énergie du jour lues en local), **uniquement
  à votre demande**, par Titan — désactivé par défaut pour éviter tout
  doublon si l'appareil remonte déjà par son connecteur.
- Calage des pages corrigé au clic sur la barre du bas ; libellé
  « Production » entier même avec sept modules.

## Nouveautés 0.3.49

- **Programmes batteries cloud Isypower** : liste, activation, création,
  modification et suppression des programmes, anneau 24 h par programme,
  modèles HC nuit et Tempo rouge (charge HC + pilotage automatique en HP).
- **Alerte veille de jour rouge Tempo** : proposition d'activer le programme
  Tempo, jamais de bascule silencieuse.
- **Heures super creuses éditables** (désactivées par défaut), en plus de
  HP/HC et Tempo.
- **SOH et cycles par élément** Titan et Links, lus en local.
- **État LED Titan** affiché, **mise à jour firmware disponible** signalée
  par appareil, avec option « Oublier pour la journée ».
- **Smart Meter Isypower monophasé / triphasé** : rôle des sondes
  (Linky, production, phases L1/L2/L3) et graphiques adaptés.
- Puissance réseau de la courbe cloud du jour corrigée.

## Ce que fait l'application

- **Accueil** : scène illustrée de la maison avec les flux énergétiques en direct
  (production solaire, consommation, batterie, réseau, borne de recharge).
- **Production** : courbes du jour par source, historique jour / mois / année.
- **Batteries** : état de charge et flux de chaque batterie Titan, métriques
  et commandes sur des écrans séparés, et **planification** des modes :
  règles par plage horaire, modèles Tempo prêts à ajuster, récapitulatif
  visuel de votre journée planifiée sur 24 h. Les règles partent depuis
  l'appareil où l'application est installée, qui doit rester allumé et
  connecté (mode tablette toujours connectée disponible).
- **Routeur solaire F1ATB** (si vous en avez un) : puissance routée,
  températures, ouvertures par action, et pilotage des actions, en local.
- **Bilan** : énergies du jour et des jours passés, coûts selon votre contrat
  (Base, Heures Pleines / Heures Creuses, Tempo), économies, export CSV.
- **Appareils** : tous vos équipements, avec détection automatique sur le
  réseau local et ajout manuel.
- **Réglages** : sources, tarifs, notifications, mode mural, widget.

## Équipements pris en charge

- **Isypower Cloud** (compte Materfrance) : station, batteries Titan, borne de
  recharge, Smart Meter. Le mode **sans compte Isypower** est aussi possible.
- **Batteries Titan en local** (lecture directe sur le réseau, repli cloud).
- **Micro-onduleurs Deye / Solarman** en local (Modbus) ou en cloud.
- **Micro-onduleurs Hoymiles** via OpenDTU en local.
- **Micro-onduleurs Enphase** via la passerelle Envoy / IQ Gateway en local.
- **Compteurs Shelly** (Smart Meter) en local ou en cloud, et **Solarman
  MR1-D5-W** en local, avec choix du compteur réseau qui fait foi.
- **Routeur solaire F1ATB** en local, sans broker : lecture et pilotage
  directs sur votre réseau domestique.

## Téléchargement et installation (version testeurs)

Les versions de test se trouvent dans le dossier
[`download/`](download/) de ce dépôt, sous la forme
`IsyCloudBuddy-X.Y.Z-debug.apk`.

1. Téléchargez le fichier `.apk` de la version la plus récente.
2. Ouvrez-le sur votre téléphone Android et autorisez l'installation depuis
   cette source si Android vous le demande.
3. Les mises à jour s'installent par-dessus la version précédente, sans perte
   de vos réglages ni de vos identifiants.

> Il s'agit de versions de test (debug), diffusées hors Play Store. Elles
> évoluent vite : pensez à signaler tout comportement anormal, avec la version
> de l'application et l'écran concerné.

## Mises à jour automatiques (testeurs)

À partir de la version 0.3.24, l'application vérifie, au lancement et à
chaque retour au premier plan (au plus une fois toutes les 5 minutes), si une version
plus récente est déposée dans le dossier `download/` de ce dépôt. Si
c'est le cas, elle vous la propose : le téléchargement et l'installation ne se
font qu'à votre demande, jamais automatiquement. Tant qu'une version plus
récente n'est pas téléchargée, une pastille discrète s'affiche à côté du
numéro de version dans le titre. La vérification manuelle et l'interrupteur
de la vérification automatique se trouvent en tête du **Guide et à propos**.

## Vie privée

- Vos identifiants sont saisis uniquement dans l'application, chiffrés sur
  votre téléphone, et envoyés uniquement aux services officiels concernés
  (Isypower, Solarman, Shelly, Enphase…).
- Les lectures locales (Titan, Deye, Hoymiles, Enphase, Shelly, Solarman,
  F1ATB) restent sur votre réseau domestique. L'interface locale du routeur
  F1ATB ne demande pas de mot de passe : elle n'est joignable que depuis
  votre réseau, et l'application ne contacte que l'adresse que vous avez
  saisie ou détectée.
- Aucun compte SOS82, aucun serveur intermédiaire, aucune télémétrie.
- La vérification de mise à jour ne contacte que GitHub, sans envoyer
  d'identifiant ni de donnée personnelle.

## Remerciements

Merci à Khirale, Matthieu et Stefan pour leur travail communautaire autour
d'Isypower et de Home Assistant, à Tim de MaterFrance pour son aide, et à
WillSpecIm pour son intégration F1ATB, référence du module Routeur.

## Licence

MIT — voir le fichier `LICENSE`. Application communautaire non officielle :
ce n'est pas l'application Materfrance. Les noms de marques (Materfrance,
Isypower, Shelly, Solarman, Deye, Hoymiles, Enphase) appartiennent à leurs
propriétaires respectifs.
