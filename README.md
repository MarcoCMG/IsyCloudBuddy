# IsyCloudBuddy

Application Android autonome de suivi et de pilotage d'une installation solaire
Isypower (Materfrance), sans serveur Home Assistant.

Développée par **SOS82** (Smart Energy & Automation) — licence MIT.

## Installation

### Recommandé : Google Play

Installez IsyCloudBuddy depuis le [Google Play Store](https://play.google.com/store/apps/details?id=fr.sos82.isycloudbuddy) : installation simple, mises à jour automatiques par Google Play, aucune autorisation d'installation à accorder.

### Versions testeurs (GitHub)

Les versions de test, en avance sur la version Play Store, restent disponibles dans le dossier [`download/`](download/) de ce dépôt, sous la forme `IsyCloudBuddy-X.Y.Z-debug.apk`. Elles s'adressent aux testeurs qui veulent essayer les nouveautés avant leur publication : téléchargez le fichier `.apk` le plus récent, ouvrez-le sur votre téléphone et autorisez l'installation depuis cette source si Android vous le demande. Android peut afficher un avertissement Play Protect sur ces versions de test : choisissez « Plus de détails », puis « Installer quand même », uniquement si le fichier vient bien de ce dépôt ou de la mise à jour intégrée à l'application. Les mises à jour testeurs s'installent par-dessus la version testeurs précédente, sans perte de vos réglages. La version Play Store et la version testeurs ne s'installent pas l'une par-dessus l'autre : en cas de changement de canal, désinstallez d'abord l'ancienne version, vos réglages locaux seront à ressaisir.

## Nouveautés 0.3.85

Depuis la 0.3.72, plusieurs versions de développement regroupées :

- **Planificateur de la borne** : nouvel onglet Planification dans le
  module Borne, comme pour les batteries. En mode Hybride, vous voyez
  vos programmes de charge (nom, jours, périodes Manuel / Veille /
  Intelligent, anneau 24 h) et vous pouvez les créer, modifier,
  activer ou supprimer, avec confirmation et relecture de contrôle.
  Hors mode Hybride, la bascule vous est proposée, jamais faite en
  silence.
- **Hoymiles WiFi officiel en local** : micro-onduleurs HMS-W à WiFi
  intégré et boîtier DTU-WLite pris en charge en lecture seule, sans
  login ni cloud, adresse locale détectée ou saisie, relecture
  environ toutes les 60 s. OpenDTU reste inchangé, c'est un autre
  matériel. Validation sur matériel réel bienvenue : si vous en avez,
  comparez les valeurs à l'application officielle et dites-nous.
- **Style verre et barre flottante en options** : deux interrupteurs
  séparés dans Réglages → Affichage, éteints par défaut. Activés,
  cartes translucides à bordure lumineuse et barre du bas flottante,
  identité cyan SOS82, chiffres gardant leur contraste. La barre
  flottante suit l'interrupteur « Bandeaux translucides ».
- **Suppression de source enfin trouvable** : bouton visible en bas de
  chaque source, confirmation nommant la source avant suppression,
  accessible depuis Appareils même si la source est en échec ou hors
  ligne. Fini les doublons impossibles à retirer.
- **Appareils en mode Simple simplifié** : lignes compactes comme les
  autres modules, module teinté en alerte, valeur Wi-Fi affichée,
  appareil hors ligne dit explicitement avec sa dernière lecture.
  Le détail complet reste en mode Expert. Icônes sobres dans les
  panneaux, aide contextuelle en petite fenêtre au contact des
  libellés des commandes Borne et Titan.
- **Deye en mode Expert enrichi** : panneaux et chaînes distincts
  (puissance, tension, courant, énergies, température quand ils sont
  remontés), réseau AC et limiteur de puissance lus, et commande du
  limiteur en Expert seulement, avec confirmation et relecture.
- **LED des Titan** : un seul bouton Allumer / Éteindre, coloré selon
  l'état, commande en local d'abord et cloud en repli seulement.
  Animations d'attente sur les commandes : halo pendant l'envoi et la
  relecture, confirmation seulement quand l'état relu confirme.
  Messages de résultat éphémères, détail en Expert.
- **Maison pleine largeur** : l'image de l'Accueil occupe la même
  largeur que les modules du bas, marges latérales alignées sur
  toutes les pages. Flux en pause quand la production est nulle,
  chiffres tabulaires qui ne bougent plus à chaque rafraîchissement.
- **Compteurs Indevolt SMD1 / SMD3** : ligne « à venir » dans
  Ajouter un appareil, limites dites — lecture uniquement à travers
  une batterie appairée, pas encore intégrés.

## Nouveautés 0.3.72

- **Bandeaux translucides en option** : nouvel interrupteur
  « Bandeaux translucides » dans Réglages → Affichage et mode
  mural, éteint par défaut — rien ne change tant que vous ne
  l'activez pas. Activé, les bandeaux du haut et du bas
  deviennent translucides ensemble : le contenu défile dessous
  et se devine à travers, pour un écran qui respire davantage.
  Aperçu immédiat, libellés et icônes gardent leur contraste,
  rien n'est masqué au repos.

## Nouveautés 0.3.70

- **Réglages réorganisés** : fini le long défilement. Un index d'un
  écran avec 8 entrées et leur résumé, une recherche en haut
  (tapez « tempo », « mural », « abonnement »…), et des sous-pages
  courtes. Aucun réglage supprimé.
- **Contrôles batteries sans attente** : les réglages ne sont plus
  grisés pendant une lecture cloud, seulement pendant l'envoi
  d'une commande.
- **Mode mural sobre** : interrupteur « Rendu sobre » dans les
  réglages du mode mural — maison en plein écran, quatre gros
  chiffres à droite, heure en grand, ni prévision ni statistiques.
  Le mural normal reste exactement celui d'avant. Bouton « Mural »
  à droite du sélecteur Simple/Expert. Tailles adaptées au
  téléphone comme à la tablette.
- **Mises à jour des appareils Isypower** : nouvelle carte en fin
  d'Accueil, détail par appareil existant avec sa version actuelle,
  « aucune nouvelle mise à jour » quand tout est à jour.
  Vérification au lancement uniquement.
- **Coût du jour avec abonnement** : abonnement en €/mois éditable
  dans les réglages tarif (0 par défaut, chiffres inchangés),
  proratisé au jour, coût du jour affiché discrètement à côté du
  bouton Live et cohérent dans le Bilan.
- **Maison corrigée** : quand le bilan calculé tombait à 0 W à
  tort, l'affichage retombe sur la consommation cloud lue,
  source nommée en mode Expert.
- **Bouton Live** : décompte seul, détail des rafraîchements en
  mode Expert uniquement.

## Nouveautés 0.3.63

- **Sobriété cloud Isypower** : l'application sollicite moins le cloud.
  Les informations qui changent lentement (rapports du mois, de
  l'année et total, Wi-Fi des appareils, état des mises à jour) sont
  relues au plus une fois par heure au lieu de toutes les 3 minutes,
  la liste des appareils toutes les 15 minutes. La session cloud est
  partagée entre l'application ouverte et l'arrière-plan, au lieu
  d'une reconnexion à chaque cycle. En arrière-plan, seul le cycle
  périodique (~15 minutes) lit le cloud. Et si le serveur demande de
  ralentir, l'application fait une pause puis reprend seule.
  Chiffres et écrans inchangés.

## Nouveautés 0.3.62

- **Faux message de démarrage supprimé** : après une mise à jour,
  l'écran « lancement précédent interrompu » pouvait apparaître alors
  que tout allait bien. Il ne s'affiche plus que sur une vraie
  interruption avant l'affichage de l'interface.

## Nouveautés 0.3.61

- **Aide pas à pas pour ajouter vos appareils** : nouveau chapitre du
  guide, une procédure numérotée par appareil (compte Isypower, sans
  compte, Deye local et cloud, Shelly, OpenDTU, Enphase, Titan local,
  routeur F1ATB, compteur MR1), accessible aussi depuis l'écran
  « Ajouter un appareil ». Guide entièrement aéré, plus lisible.
- **Ajout Deye local fiabilisé** : les profils connus sont essayés
  automatiquement un par un, une source illisible n'est plus
  enregistrée, et le message d'erreur Modbus 5 dit ce qu'il signifie
  vraiment (appareil occupé).
- **Barre de statut Android** : le titre et le bouton paramètres ne se
  mélangent plus avec le bandeau supérieur, en portrait comme en
  paysage.
- **Mode mural personnalisable** : choix d'afficher ou non prévision,
  tarif, heure et détail, dans Réglages → Mode mural.
- **Séparation production toit / sol** : deux modes au choix, par
  appareil ou partage simple estimé au prorata des kWc déclarés,
  total inchangé.

## Nouveautés 0.3.60

- **Mise à jour automatique au lancement** : le contrôle part désormais
  à chaque lancement à froid, même si une version a été déposée pendant
  que l'application était fermée. En mode Expert, la carte « Mises à
  jour testeurs » du guide affiche le diagnostic du dernier contrôle
  automatique (heure, déclencheur, décision, résultat).

## Nouveautés 0.3.59

- **Mise à jour automatique corrigée** : une version déposée pendant que
  l'application reste ouverte est désormais découverte toute seule
  (contrôle reprogrammé toutes les 5 minutes au premier plan), sans
  devoir vérifier manuellement dans le guide.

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
- **Micro-onduleurs Hoymiles** via OpenDTU en local, ou Hoymiles WiFi
  officiel (HMS-W / DTU-WLite) en local sans login, lecture seule.
- **Micro-onduleurs Enphase** via la passerelle Envoy / IQ Gateway en local.
- **Compteurs Shelly** (Smart Meter) en local ou en cloud, et **Solarman
  MR1-D5-W** en local, avec choix du compteur réseau qui fait foi.
- **Routeur solaire F1ATB** en local, sans broker : lecture et pilotage
  directs sur votre réseau domestique.

## Versions testeurs : détails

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
