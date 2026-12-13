# IsyCloudBuddy

Application Android autonome de suivi et de pilotage d'une installation solaire
Isypower (Materfrance), sans serveur Home Assistant.

Développée par **SOS82** (Smart Energy & Automation) — licence MIT.

## Ce que fait l'application

- **Accueil** : scène illustrée de la maison avec les flux énergétiques en direct
  (production solaire, consommation, batterie, réseau, borne de recharge).
- **Production** : courbes du jour par source, historique jour / mois / année.
- **Batteries** : état de charge et flux de chaque batterie Titan.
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

À partir de la version 0.3.20, l'application vérifie une fois par jour si une
version plus récente est déposée dans le dossier `download/` de ce dépôt. Si
c'est le cas, elle vous la propose : le téléchargement et l'installation ne se
font qu'à votre demande, jamais automatiquement. Tant qu'une version plus
récente n'est pas téléchargée, une pastille discrète s'affiche à côté du
numéro de version dans le titre. La vérification manuelle et l'interrupteur
de la vérification automatique se trouvent en tête du **Guide et à propos**.

## Vie privée

- Vos identifiants sont saisis uniquement dans l'application, chiffrés sur
  votre téléphone, et envoyés uniquement aux services officiels concernés
  (Isypower, Solarman, Shelly, Enphase…).
- Les lectures locales (Titan, Deye, Hoymiles, Enphase, Shelly, Solarman)
  restent sur votre réseau domestique.
- Aucun compte SOS82, aucun serveur intermédiaire, aucune télémétrie.
- La vérification de mise à jour ne contacte que GitHub, sans envoyer
  d'identifiant ni de donnée personnelle.

## Remerciements

Merci à Khirale, Matthieu et Stefan pour leur travail communautaire autour
d'Isypower et de Home Assistant, et à Tim de MaterFrance pour son aide.

## Licence

MIT — voir le fichier `LICENSE`. Application communautaire non officielle :
ce n'est pas l'application Materfrance. Les noms de marques (Materfrance,
Isypower, Shelly, Solarman, Deye, Hoymiles, Enphase) appartiennent à leurs
propriétaires respectifs.
