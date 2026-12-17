# Architecture multi-cloud — IsyCloudBuddy

Préparée dès la v0.2.0 (décision du 12 décembre 2026) pour accueillir
d'autres connecteurs (Shelly, Hoymiles, Deye, Enphase envisagés) sans réécrire
l'interface ni les calculs. Aujourd'hui, un seul cloud réel est branché :
**Isypower**. Le mode démo est le deuxième fournisseur, ce qui prouve que
les écrans ne dépendent pas d'Isypower.

## Principe

```
UI (Compose) ──► MainViewModel ──► EnergyProvider (interface)
                                        ├─ IsypowerProvider  (provider/isypower/)
                                        ├─ DemoProvider      (provider/demo/)
                                        └─ futurs connecteurs (provider/<nom>/)
Modèle normalisé : domain/Models.kt (Snapshot, LivePower, PeriodEnergy…)
```

Un connecteur traduit les réponses de son service vers le **modèle de
domaine normalisé**. L'interface, les tarifs, la prévision, les
notifications et le widget ne connaissent que ce modèle.

## Interface fournisseur

`provider/EnergyProvider.kt` :

- `ProviderInfo` : identité stable (`id`, utilisé comme clé de
  stockage), nom affiché, **capacités déclarées**
  (`ProviderCapability` : PV, batterie, borne, compteur réseau,
  consommation maison, énergies par période, liste d'appareils,
  contrôles batterie/borne/compteur), compte requis ou non.
- `connect()` : ouverture de session ; `fetchSnapshot()` : instantané
  normalisé complet.
- `ProviderException` : erreurs typées (`Authentication`,
  `Unreachable`, `Service`), messages affichables tels quels, jamais
  d'identifiant ni de jeton dans les messages.

## Modèle normalisé et conventions de signe

Obligatoires pour tout connecteur, quel que soit le signe natif du
service (c'est au connecteur de convertir) :

| Mesure | Convention |
|---|---|
| Réseau `gridPowerW` | **positif = import**, négatif = export |
| Batterie `batteryPowerW` | **positif = charge**, négatif = décharge |
| PV, maison, borne | puissances ≥ 0, en watts |
| Borne `evPowerW` | flux **additif**, hors consommation maison |

Bilan AC : `maison = PV toit + réseau − batterie AC − borne` ; le PV sol
(panneaux Titan) charge les batteries en DC, hors bilan AC (capture réelle
2026-12-12 : toit 45 W = maison 14 W + export 31 W, sol 221 W, batterie AC 0 W).
Production totale = toit + sol.
Exemple démo : 3 200 + (−550) − 1 200 − 700 = 750 W.
Un champ absent de la réponse du service reste `null` et s'affiche
« — » : aucune valeur n'est inventée.

## Sources, rôles, priorités, fusion

Une **source** (`EnergySource`) = un connecteur + un compte + les
**rôles de mesure** qu'elle fournit (`MeasureRole` : PV, réseau,
maison, batterie, borne), chacun avec une **priorité** (1 = fait foi).

`mergeSnapshots()` fusionne les instantanés de plusieurs sources,
rôle par rôle : pour chaque rôle, la source prioritaire qui fournit une
valeur non nulle gagne ; les autres sont ignorées pour ce rôle (**pas de
double comptage**). La **provenance** de chaque rôle est conservée pour
l'affichage. Les énergies de période suivent la même règle, champ par
champ selon le rôle correspondant.

Exemple testé (`ProviderMergeTest`) : PV 3 200 W + borne 700 W (source
A), réseau −550 W et maison 750 W (source B), batterie 1 200 W en
charge, SOC 80 % (source C) → bilan 3 200 − 550 − 1 200 − 700 =
750 W, égal à la maison mesurée.

Cas d'usage visé : PV chez un fournisseur, compteur maison chez un
autre, batterie chez un troisième — chaque rôle compté une seule fois,
depuis la source qui le mesure le mieux.

## Identifiants par source

Chiffrés AES-256-GCM (clé Android Keystore), une clé de stockage par
source : `credentials_encrypted_<sourceId>`. Migration douce depuis
l'ancienne clé unique des versions ≤ 0.1.3 : les identifiants Isypower
existants sont recopiés sous `credentials_encrypted_isypower` à la
première lecture, sans ressaisie du mot de passe. Les identifiants se
saisissent uniquement dans l'application, ne sont jamais journalisés ni
envoyés ailleurs qu'au service de la source.

## Ce qui reste couplé (assumé)

- **Contrôles spécifiques** : les écrans Batterie/Borne/Compteur
  appellent encore `IzyClient` directement (via
  `IsypowerProvider.client`), car ces commandes (modes, délestage,
  priorité…) sont propres à Isypower et pas encore normalisées. Un
  futur connecteur avec contrôles devra soit les exposer de la même
  façon, soit motiver une interface de contrôle normalisée.
- **Modèle d'appareil** : `Device` porte des champs Isypower
  (cluster, CT, `batteryCmd`, `evseCmd`…). Un connecteur simple
  (compteur seul, par exemple) peut ne remplir que le sous-ensemble
  pertinent ; un champ généralisé sera introduit si un deuxième
  connecteur réel l'exige.
- **Historique et widget** : alimentés depuis l'instantané normalisé,
  déjà indépendants du fournisseur.

## Ajouter un connecteur — étapes

1. Créer `provider/<nom>/` : client HTTP (ou local), parseur, dépôt.
2. Implémenter `EnergyProvider` : `ProviderInfo` avec capacités
   honnêtes (ne déclarer que ce qui est réellement lu), `connect()`,
   `fetchSnapshot()` vers le modèle normalisé, signes convertis selon
   le tableau ci-dessus, erreurs en `ProviderException`.
3. Tests unitaires du parseur sur réponses synthétiques (aucune donnée
   personnelle, aucun numéro de série réel) + bilan qui se recoupe à
   la main.
4. Brancher la source dans les Réglages (section « Sources ») :
   formulaire de connexion propre au connecteur, identifiants chiffrés
   sous `credentials_encrypted_<id>`, choix des rôles et priorités.
5. Mettre à jour README, PRIVACY (nouveau service contacté) et ce
   document.

## Pistes futures — à vérifier, pas des promesses

- **Shelly** : API cloud (compte, clé d'autorisation) et API locale
  (HTTP sur le réseau domestique, sans cloud), les deux envisagés.
  Le local éviterait un compte de plus, mais suppose le téléphone
  sur le même réseau. Périmètre probable : compteurs et prises
  (mesure réseau/consommation), pas de batterie. Une entrée
  « Shelly — à venir » figure dans la fenêtre
  Appareils → Ajouter un appareil, avec explication au toucher et
  aucun écran de connexion factice, comme Hoymiles WiFi officiel.
  (« Solarman local · Modbus », annoncé à venir en v0.3.1, est
  implémenté en v0.3.2, voir ci-dessous.)
- **Enphase** : micro-onduleurs via passerelle Envoy, accès local
  et cloud envisagés. Entrée « Enphase — à venir » dans la fenêtre
  Ajouter un appareil, aucun faux écran de connexion.
- **Hoymiles** : portail S-Miles ; pas d'API publique officielle
  connue à ce jour — les accès existants sont non officiels et peuvent
  casser à tout moment. À évaluer prudemment avant tout engagement.
- **Deye** : passerelle Solarman ; API développeur sur demande
  (compte, appId/secret), accès non trivial pour une application
  diffusée publiquement. À vérifier.

Aucun de ces connecteurs n'est implémenté en v0.2.0 ; l'interface des
Réglages le dit sobrement (« autres clouds à venir ») sans écran de
connexion factice.

## Connecteurs micro-onduleurs — v0.3.0

Deux sources PV supplémentaires, micro-onduleurs uniquement
(capacités PV, énergies de période, liste d'appareils ; ni batterie,
ni réseau, ni borne, ni contrôles), derrière `EnergyProvider` :

- **Deye — Solarman Cloud** (`provider/solarman/`) : OpenAPI
  officielle `globalapi.solarmanpv.com`. Le repo de référence cité,
  `davidrapan/ha-solarman` (MIT), est un client **local** Modbus
  (logger, port 8899), pas cloud : le connecteur suit donc la
  documentation officielle Solarman, réimplémentée depuis les faits
  d'API, aucun code repris. Auth : appId/appSecret personnels
  (activation API à demander à Solarman, jamais embarqués dans
  l'app), email + mot de passe en SHA-256 hexadécimal, orgId si
  compte Business. Endpoints `station/v1.0/list`,
  `station/v1.0/device` (collecteur exclu, un Deye micro remonte
  souvent en `INVERTER`), `device/v1.0/currentData` (clés `APo_t1`,
  `Etdy_ge1`, `Et_ge0`, `DP1..4`/`DV`/`DC`, repli par nom pour les
  énergies par MPPT, unité lue dans la réponse). Quota gratuit
  200 000 appels/an et logger ~5 min : relecture au plus toutes les
  5 minutes, listes en cache de session.
- **Hoymiles — OpenDTU local** (`provider/opendtu/`) : boîtier DIY
  OpenDTU (GPL-2.0, client HTTP sans code repris), API
  `/api/livedata/status` + `?inv=<série>`, Basic Auth optionnelle
  (admin). Adresse IP/hostname saisie manuellement, aucun scan.
  HTTP en clair **limité par construction** à l'adresse locale
  saisie et validée (IP privée, `.local`, nom LAN) : client socket
  minimal dédié, manifeste `usesCleartextTraffic=false` conservé,
  car Android ne permet pas de network security config dynamique
  par adresse saisie.
- **Hoymiles WiFi officiel** (HMS-xxxxW, DTU-WLite, d'après
  `suaveolent/hoymiles-wifi` et `ha-hoymiles-wifi`, MIT, aucun code
  repris) : protocole TCP local port 10081, trames HM + protobuf,
  chiffrement AES-128-GCM des firmwares v01.x géré (enc_rand lu sur
  l'appareil, jamais embarqué), matériel **différent** d'OpenDTU
  (inchangé). Lecture seule, sans login, relecture ~60 s (le DTU
  impose au moins 32 s entre lectures), aucune commande même en
  Expert ; protocole sans authentification sur le LAN, averti dans
  l'UI. Validation sur matériel réel requise (v0.3.80-dev).

### Fusion PV anti-double-comptage (`domain/PvConnectors.kt`)

Un micro-onduleur alimente le côté AC : rattachement au champ toit,
jamais au PV sol DC des batteries Titan. Rôle par source, choisi par
l'utilisateur : **affichage seul** (défaut sûr, totaux Isypower
inchangés), **remplace le PV toit** (premier remplacement fait foi),
**ajout au PV toit** (champ distinct additionné après remplacement).
Énergies jour/total suivent la même règle si fournies ; mois/année
restent Isypower. Source en erreur ou sans valeur : ignorée dans les
totaux, erreur affichée. L'instantané affiché est toujours recalculé
depuis l'instantané Isypower brut (`MainViewModel.publish`), donc un
changement de rôle recalcule sans relecture. Hero, Production,
Bilan, historique, widget et arrière-plan (`PvSourcesSync` partagé)
utilisent l'instantané fusionné. Le mode live reste Isypower.
Identifiants chiffrés par source (`credentials_encrypted_<sourceId>`),
configuration non secrète sous `pv_sources`, suppression = secrets
effacés, déconnexion = sources et secrets effacés.

## Connecteur Solarman local — v0.3.2

Retour utilisateur : pour un micro-onduleur Deye, le chemin simple
est celui de Home Assistant (ha-solarman), pas le cloud. Le
« Solarman local · Modbus — à venir » devient donc disponible et
mis en avant (« Deye — Solarman local (recommandé) »), le cloud
restant une source distincte aux libellés sans ambiguïté.

- **Protocole** (`provider/solarmanlocal/`) : trame Solarman V5
  (requête 0x4510, réponse 0x1510, checksum somme mod 256) encapsulant
  du Modbus RTU FC03/FC04 (CRC16 0xA001), socket TCP port 8899,
  lecture de trames fragmentées/accolées par le champ Length,
  acquittement des trames non sollicitées, bug « double CRC » Deye
  géré. Réimplémentation propre d'après ha-solarman (David Rapan,
  MIT) et pysolarmanv5 (Jonathan McCrohan, MIT), aucun code repris.
- **Formulaire** : adresse IP/hostname local validée (même règle
  qu'OpenDTU), port (8899 par défaut), profil (deye_micro par
  défaut ; astro-energy_micro et tsun_tsol-ms limités aux grandeurs
  PV), numéro de série du logger en champ avancé optionnel (secret
  chiffré). Découverte automatique du numéro en UDP 48899 unicast
  vers l'adresse saisie (aucun broadcast/scan), sinon 0 puis
  adoption du numéro porté par la réponse. Lecture seule : aucune
  écriture de registre, aucune reconfiguration du logger.
- **Registres deye_micro** : info 0x0000×19 (type 0x0004/0x0400,
  série ASCII 0x0003–0x0007, nominale 0x0010–0x0011 ×0,1 W mot
  faible d'abord, MPPT/phases 0x0012), temps réel 0x003B×58 (état,
  jour 0x003C ×0,1 kWh, total 0x003F–0x0040, jour par panneau
  0x0041–0x0044, AC 0x0056–0x0057 ×0,1 W avec garde-fou ≤ 1,1 ×
  nominale, température 0x005A (brut−1000)×0,01, PVn tension/
  courant 0x006D–0x0074 ×0,1, puissance calculée V×I). Total par
  panneau lu sur le seul registre du profil amont (0x0045/47/4A/4D),
  sans inventer le mot haut non documenté.
- **Hoymiles/OpenDTU, nominale** : la nominale vraie est
  `max_power` de `GET /api/limit/status` (rapportée par l'onduleur,
  0 tant qu'inconnue) ; `limit_absolute` est la limite actuelle
  (un 2000 W bridé à 50 % donne 1000) et la somme des
  `channel[].max_power` de `/api/inverter/list` les Wp panneaux
  déclarés — trois valeurs désormais lues et étiquetées
  séparément, famille `type` affichée. Nominale déclarée éditable
  par source en secours, la valeur de l'appareil faisant foi.
  Aucun plafond de production dans les calculs/fusion.

## Cadences, fraîcheur et courbes de vérification — v0.3.3

Constat : avant la v0.3.3, les sources locales n'étaient relues que
dans le rafraîchissement cloud Isypower (3 min) ; un Hoymiles
OpenDTU paraissait figé alors qu'il est quasi-live. Cadences au
premier plan, différenciées par type de source (`PvCadence`) :

- OpenDTU/Hoymiles : ~8 s, et ~6 s pendant le mode live Isypower
  (synchronisé sur ses vagues, relu dès le démarrage du live).
- Solarman local/Deye : ~30 s, relu au démarrage du live puis à sa
  cadence propre. ha-solarman vise 5 s par défaut mais le stick
  répond souvent en ~20 s et se sature si on le martèle, surtout si
  Home Assistant le lit aussi en parallèle.
- Solarman Cloud : ~5 min (quota), Isypower : rythme réglé (3 min
  par défaut), live 2 min à ~6 s. Inchangés.

Une requête à la fois par source, backoff doublé en erreur
(plafond 2 min en local), arrêt en arrière-plan. Le bouton
Actualiser force aussi les sources locales. En cas d'échec, les
dernières valeurs sont conservées avec leur horodatage d'origine :
l'âge affiché grandit et passe « Figé depuis… » en orange au-delà
de deux fois la cadence attendue (Production, Appareils, détail,
ligne d'âges pendant le live). Une valeur figée ne passe plus pour
du live.

Échantillons horodatés par source (`PvSample`, 1 par source et par
30 s au stockage, rétention 7 jours, agrégation 5 min au-delà de
48 h), alimentés par chaque relecture réussie, arrière-plan
WorkManager compris. PV toit/sol Isypower historisés bruts (avant
fusion) pour comparer une source en remplacement au champ qu'elle
remplace. Module Production : courbes du jour superposées par
source, légende basculable, rupture sur trou de données (> 20 min,
pas d'interpolation), curseur au toucher, comparaison chiffrée
(dernier relevé, max + heure, énergie du jour compteur ou estimée
intégrée, étiquetée), écart moyen vs PV toit en rôle remplacement,
échantillons bruts et cadence en mode Expert.

## PV sol par Titan — v0.3.4

Retour utilisateur : avec 2 batteries Titan, la production totale
semblait oublier la 2e. Cause : le PV sol ne lisait que l'agrégat
station `battery_pv_power`, dont le périmètre n'est pas documenté
dans l'amont (exposé tel quel) et qui ne couvre pas de façon fiable
toutes les batteries. Le détail par appareil existait déjà :
`pvData[] {sn, pv, pvPower}` (endpoint component), chaque Titan
portant ses chaînes PV, le micro-onduleur toit les siennes.

Règle (`domain/GroundPv.kt`, testée) — une seule source fait foi,
jamais l'addition des deux : détail complet (chaque batterie a ses
chaînes) → PV sol = somme des chaînes de toutes les Titan ; détail
partiel → la plus grande des deux mesures ; aucun détail → agrégat
station comme avant. L'agrégat brut est conservé
(`batteryPvStationW`) et affiché en mode Expert avec l'écart.
La résolution est appliquée dans le repository Isypower (lecture
complète et poll live, qui relit aussi l'endpoint component) ;
Hero, bilan, courbes, widget, mural et historique lisent
`batteryPvPowerW` et en bénéficient sans autre changement.
Détail par Titan et équation de recoupement affichés dans
Production et Batteries.

Emplacement par appareil/source (même v0.3.4, retour utilisateur :
« le souci c'est le manque de choix sol, toit ou autre (à entrer)
sur les appareils ») : `PvPlacement` Toit / Sol / Autre + libellé
libre, choix dans la fiche appareil (Titan individuellement,
micro-onduleur Isypower) et à l'ajout/gestion d'une source externe,
persistant localement, défauts historiques conservés. L'emplacement
physique reste distinct du circuit électrique : AC (toit/sol/autre
externes) entre au bilan AC, DC Titan charge en DC quel que soit
l'emplacement. Rôles reformulés par emplacement (« Remplace le
champ Sol », « Ajouté au champ Pergola »), totaux regroupés par
emplacement avec somme recoupée (Production, pastille Hero),
légendes de courbes avec emplacement. Prévision : champs toit/sol
existants ; un champ Autre se déclare en kWc dans le champ le plus
proche. Renommage de tous les appareils 100 % local (Titan,
compteur, micro-onduleur Isypower, borne, sources et
micro-onduleurs externes Deye/Hoymiles), nom persistant prioritaire
sur le nom cloud/API, vide = nom d'origine, aucune écriture vers
les clouds/appareils.

## Consommation maison et bilan AC — v0.3.5

La maison affichée est le champ cloud `consumption` tel quel tant
qu'aucune source externe ne contribue au PV AC. Dès qu'une source
Deye/Hoymiles en rôle Ajout ou Remplace contribue (valeur lue, pas
d'erreur), le cloud Isypower ignorant cette production, la maison
est recalculée dans `applyPvSources` depuis le bilan AC complet :
PV AC toutes sources retenues + réseau signé (import +) − batterie
AC (charge +) − borne. Le PV Titan DC reste hors bilan AC. La
valeur cloud brute est conservée (`consumptionCloudW`, mode Expert
avec écart), un bilan négatif est planché à 0 et signalé
(`houseBalanceNegativeW`). Hero, Accueil, Bilan, widget, mural,
historique et alertes lisent tous `consumptionW` corrigée. La carte
Puissances de l'Accueil affiche l'équation chiffrée du moment.

Sélecteur de voie Deye (même v0.3.5, demande utilisateur) :
recherche du 2026-12-12 (officielle et communautaire : aide
Solarman, portail développeur Deye, intégrations Home Assistant,
flux Node-RED, librairies clientes) — aucun flux login/mot de
passe seul documenté et fonctionnel, ni Solarman Smart ni Deye
Cloud ; tous les projets exigent un appId/appSecret personnel en
plus du compte (Solarman : activation sur demande à
service@solarmanpv.com ; Deye : application sur
developer.deyecloud.com). Embarquer des identifiants extraits de
l'app mobile est exclu (fragile, contraire aux conditions).
Formulaire cloud simple : login + mot de passe uniquement,
chiffrés dans l'app ; les clés imposées par Solarman ne sont
visibles et saisissables qu'en mode Expert, et leur absence donne
une erreur explicite plutôt qu'un faux écran. Livré : `PvTransportMode` Local / Cloud /
Automatique par source Deye, même micro-onduleur et mêmes secrets
chiffrés par source (logger + cloud), bascule automatique
local→cloud si le local est injoignable avec `transportUsed`
affiché (« Cloud (repli, local injoignable) ») et âge des données,
retour au local dès qu'il répond, cache cloud 5 min partagé entre
instances pour respecter le quota, aucun double comptage (une
seule source, une seule lecture retenue). Hoymiles : sélecteur
présenté en Local seul, cloud S-Miles non implémenté, aucun faux
choix.

## Bilan du jour et compteurs réseau — v0.3.6

Bug « production du jour 37,7 kWh » (capture 2026-12-12, live
65 s) : le poll live repartait de l'instantané affiché déjà
fusionné et réappliquait la fusion PV, additionnant l'énergie
du jour des sources externes à chaque vague (~6 s). Corrections :
le live repart de la base brute, et la fusion est idempotente
(production cloud brute conservée dans PeriodEnergy, détail par
source affiché avec somme recoupée). Taux couverture/
autoconsommation recalculés depuis les énergies affichées et
bornés 0–100 % (le cloud affichait 116,5 %), résidu du bilan
chiffré et signalé si incohérent, consommation depuis PV
« non disponible » si incohérente.

Compteurs réseau : Shelly Smart Meter (local RPC Gen2/Gen3
EM/EM1 + EMData, Gen1 /status, auth Digest ; cloud officiel
/device/status avec clé d'autorisation, lecture ≤ 60 s) et
logger Solarman MaterFrance MR1-D5-W (API locale HTTP JSON
port 8080 /rpc/Meter.JsonData, d'après l'intégration MIT de
Khirale — ni Solarman V5 ni Modbus ; serveur mono-connexion,
requêtes sérialisées, lecture seule). Signe unique positif =
import, option pince inversée. Énergies du jour par delta
d'index persisté. Sélecteur du compteur qui fait foi
(Isypower défaut / Shelly / Solarman) appliqué dans
applyGridMeter après la fusion PV : Hero, équation maison
(maison recalculée avec le compteur choisi), Bilan
import/export jour et total, widget, mural, historique ;
repli Isypower explicite si le compteur choisi est
injoignable, comparaison Expert avec écart.


## Mode sans compte Isypower — v0.3.8

`domain/Standalone.kt` construit un instantané local synthétique
(centrale `LOCAL_STATION_ID`, Titan locales comme appareils
batterie) puis réutilise exactement la même chaîne de fusion que
le mode compte : `applyTitanLocal` → `applyPvSources(standalone)`
→ `applyGridMeter(standalone)`. Différences assumées : chaque
source PV activée contribue à son emplacement (les rôles
affichage/remplace/ajout protègent une base cloud absente), le
premier compteur activé fait foi si le choix stocké est encore
Isypower, aucun repli cloud n'est promis (compteur ou Titan
injoignable = valeur inconnue signalée), maison recalculée par le
bilan AC v0.3.5, consommation de période déduite du bilan
d'énergie uniquement sans batterie. Le drapeau persistant
`standalone_no_account` (SecureStore) n'est jamais déduit : des
identifiants Isypower présents priment toujours et effacent le
drapeau (installations existantes strictement inchangées).
Ajout du compte depuis le mode sans compte : connexion normale,
sources/secrets par source/emplacements/renommages/compteur/
historique conservés. Retrait du compte : seuls identifiants et
cache cloud sont effacés (`clearCredentialsOnly`), bascule en
mode sans compte. Arrière-plan : `BackgroundSync` lit les seuls
connecteurs sans compte. Limite connue : une Titan ajoutée sans
compte porte un identifiant local ; après ajout d'un compte, son
rattachement à la Titan cloud du même appareil n'est pas
automatique (reconfigurer le mode local sur la Titan cloud).
Indevolt : entrée « à venir » dans Ajouter un appareil, aucun
faux écran ; les Titan sont déjà lues en local via le protocole
Indevolt RPC 8080.

## Double plage HC, saisons et jours passés — v0.3.11

`domain/Tariffs.kt` : `TariffSettings` gagne des champs rétro-compatibles
(JSON ancien valide, migration douce) — `hcSeasonalEnabled`,
`hcRangesSummer`/`tempoHcRangesSummer` (vide = mêmes plages que l'hiver)
et dates de bascule été/hiver configurables (défauts 1er avril /
1er novembre). `hcRanges`/`tempoHcRanges` sont le jeu d'hiver (ou le jeu
unique hors saisons), jusqu'à 2 plages par jour, traversée de minuit
admise. `seasonAt(date)`, `hcRangesAt(date)`, `isHcAt(dateTime)` ;
total HC = union des plages (`hcUnionMinutes`), chevauchement détecté
(`hcRangesOverlap`) et bloquant à l'enregistrement dans les Réglages.
`nextTariffBoundaryMs` borne les segments d'intégration avec les
plages du jour candidat (la bascule de saison à minuit est une
frontière) ; `nextTariffChange` donne le prochain poste effectif
(affiché sur la carte Tarif en cours avec les plages du jour).
`estimatePeriodCost` prend une date de référence pour la part HC
théorique de la saison. Aucune notification HP/HC n'existe (seule
Tempo rouge demain, inchangée).

Réglages : l'engrenage bascule ouverture/fermeture (icône ✕ quand
ouvert), `BackHandler` ferme, en-tête fixe au-dessus du contenu
défilant, toucher un onglet ferme aussi.

`domain/DayHistory.kt` : `clampSelectedDate`, `earliestHistoryDate`,
`pastDayEnergies` (intégration trapèzes des `HistorySample` du jour,
trous > 20 min exclus, couverture, coûts découpés par poste via
`integrateSamples`). Bilan Jour et courbes Production partagent
`ui/DateNav.kt` (flèches veille/lendemain, sélecteur de date,
retour à aujourd'hui, jamais après aujourd'hui). Sources d'un jour
passé, libellées dans l'UI : calculé depuis les relevés locaux
(40 jours), énergie du jour lue chez chaque source PV (dernier
`yieldDayKwh` du jour, échantillons 7 jours), import/export lus dans
l'historique interne d'un Shelly local (`MeterProviders.
fetchShellyHistoryDay`, EMData/EM1Data GetData sur la journée,
inversion de pince appliquée, garde-fou anti-index, cache de session
par date dans le ViewModel) y compris avant l'installation.

## Historique cloud lu — v0.3.12

Correction : le cloud donne les périodes passées (application
officielle, Statistiques). `IzyRepository.fetchCloudPeriod` appelle
`report/v2/powerStations/data` avec `timeType={day|month|year}` et
`searchTime` à la date choisie ; `fetchCloudDayCurve` appelle
`report/layoutPower` daté. `domain/CloudHistory.kt` porte le modèle
(`CloudPeriodReport` : répartitions production/consommation, écarts
somme − total, taux recalculés bornés en contrôle ; `CloudDayCurve`),
`cloudSearchTime`, bornes de navigation (`clampPeriodAnchor`, jamais
après la période courante). Valeurs lues prioritaires ; calcul local
v0.3.11 en contrôle Expert ; Shelly lu à côté avec écarts ; sources
externes séparées (périmètre Isypower dit sur les cartes) ; cache
session par date/période dans le ViewModel ; sans compte, comportement
v0.3.11 inchangé. Parseur layoutPower tolérant (champs de puissance
non documentés dans l'amont, synonymes de l'info centrale, kW/W).
Sans données : état vide « aucune donnée ce jour-là », jamais de
valeur inventée ni le jour courant déguisé en passé.

Boutons stats (v0.3.12) : `domain/StatsSelection.kt` (clés
`device:{id}` / `pv:{sourceId}` / `meter:isypower|{sourceId}`,
sélection persistée dans UserSettings, défaut comparaison
compteurs), cartes Bilan `ui/StatsCards.kt`. Stats par appareil :
composant daté + layoutPower daté par série
(`parseDeviceDayStats`), borne depuis le rapport cloud, externes
depuis l'historique local (jour lu, max) ; mois/année non ventilés
par appareil, dit dans l'UI. Comparaison compteurs : cloud lu,
Shelly local lu par compteur (`fetchMeterPastDay`), Shelly
cloud/MR1 sans historique jour (note honnête), écarts face au
compteur qui fait foi (`meterComparisonWithGaps`), aucun mélange.

Échelles (v0.3.12) : `domain/ChartScales.kt` (`powerAxis` :
graduations rondes 0,1–5 kW selon amplitude des séries visibles,
négatifs inclus, zéro marqué ; `DAY_HOUR_TICKS` 00:00→23:59 ;
`SOC_TICKS_PERCENT` axe droit). Appliquées aux courbes cloud,
par source et à la prévision.

Module Borne (v0.3.13) : onglet dédié visible seulement si une
borne est découverte (`Tab.EVSE`, 6 entrées max), écran
`ui/EvseScreen.kt` réutilisant `EvseControls` (confirmations
inchangées) ; Appareils ne garde qu'une ligne compacte vers le
module, pastille Borne du Hero → module. État et énergies lus
(rapport cloud `ev`), session/branchement non exposés, dits
dans l'UI. Stats par jour : rapport + courbe cloud datés
(v0.3.12), coût estimé `domain/EvseStats.kt`
(`integrateEvCharge` : trapèzes découpés aux frontières
tarifaires, double plage HC et saisons, part solaire non
déduite, libellé estimation).

Maison personnalisée (v0.3.13, prototype) :
`domain/HeroLayout.kt` (épingles en fractions d'image,
défauts = nœuds historiques, encodage persistant,
`placeHeroChips` anti-chevauchement testé),
`data/HeroPhoto.kt` (import galerie, EXIF appliquée,
recadrage centré au ratio Hero, ré-encodage JPEG sans
métadonnées, fichier privé jamais envoyé),
`ui/HeroCustomUi.kt` (carte Réglages + éditeur de placement,
décalage au-dessus du doigt + viseur). Scène personnalisée :
photo ou positions éditées → flux entre épingles, pastilles
mesurées placées automatiquement avec traits de rappel ;
sinon ancrage historique inchangé. Mode mural cohérent.
