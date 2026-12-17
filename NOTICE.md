# NOTICE — attributions et licences tierces

IsyCloudBuddy est développé par **SOS82 — Smart Energy & Automation**.
Le **code source** est distribué sous licence MIT (voir
[LICENSE](LICENSE)). Ce fichier liste les projets de référence, les
bibliothèques et les services de données utilisés, avec leurs licences.

## Projets communautaires de référence

Des portions de logique réseau ou des tables de registres sont portées
ou adaptées des projets suivants, remerciés ici. Chacun reste sous sa
propre licence, dont les notices de copyright sont conservées.

- **StefanPlizga/izypower_cloud** — intégration Home Assistant
  Isypower Cloud, référence du connecteur cloud Isypower.
  Licence MIT. https://github.com/StefanPlizga/izypower_cloud
- **khirale/izypower_titan** — lecture locale des batteries Titan,
  référence du mode local Titan (registres, alarme).
  Licence MIT. https://github.com/khirale/izypower_titan
- **khirale/MR1-D5-W_logger_Solarman_MaterFrance** — compteur
  Solarman MR1-D5-W, référence du connecteur compteur MR1.
  Licence MIT.
  https://github.com/khirale/MR1-D5-W_logger_Solarman_MaterFrance
- **WillSpecIm/Integration-f1atb** — routeur solaire F1ATB,
  référence du module Routeur (API HTTP locale).
  Licence MIT. https://github.com/WillSpecIm/Integration-f1atb
- **ha-solarman** (David Rapan) — intégration Home Assistant
  Solarman, référence des profils Modbus Deye locaux.
  Licence MIT. https://github.com/davidrapan/ha-solarman
- **pysolarmanv5** (Jonathan McCrohan) — bibliothèque Solarman V5,
  référence du protocole logger Deye/Solarman.
  Licence MIT. https://github.com/jmccrohan/pysolarmanv5
- **suaveolent/hoymiles-wifi et ha-hoymiles-wifi** — bibliothèque et
  intégration Home Assistant Hoymiles WiFi, références du connecteur
  Hoymiles WiFi officiel local (HMS-W / DTU-WLite, protocole TCP
  port 10081, lecture seule), réimplémenté en Kotlin, aucun code
  repris. Licence MIT. https://github.com/suaveolent/ha-hoymiles-wifi
- **enphase_envoy / pyenphase** — intégration Home Assistant Enphase
  et sa bibliothèque, référence du connecteur Enphase local
  (passerelle Envoy/IQ Gateway, obtention du jeton local).
  Aucun code repris : principe et champs relus, réimplémentés en
  Kotlin. Home Assistant et pyenphase sont sous licence Apache 2.0.
  https://github.com/home-assistant/core (enphase_envoy),
  https://github.com/pyenphase/pyenphase

Merci également à **Matthieu** pour le travail communautaire autour
d'Isypower et de Home Assistant, et à **Tim de MaterFrance** pour son
aide.

## Bibliothèques

Le projet utilise, via Gradle, les bibliothèques suivantes, chacune
sous sa propre licence (Apache License 2.0 sauf mention contraire) :

- AndroidX, Jetpack Compose, Material 3 et Material Icons (Google)
  — Apache 2.0
- Kotlin et kotlinx.coroutines (JetBrains) — Apache 2.0
- OkHttp (Square) — Apache 2.0
- JUnit (tests uniquement) — Eclipse Public License 2.0

Les textes complets de ces licences sont disponibles auprès de chaque
projet ; ils ne sont pas recopiés ici.

## Services et données publiques

- **Open-Meteo** — prévision solaire. Weather data by
  Open-Meteo.com, sous licence Creative Commons Attribution 4.0
  (CC BY 4.0). https://open-meteo.com
- **Open data de la CRE** (Commission de régulation de l'énergie) —
  tarifs réglementés de vente d'électricité, récupérés depuis les
  jeux de données ouverts de la CRE, sous Licence Ouverte.
  https://www.cre.fr
- **calendrier-tempo.fr** et **api-couleur-tempo.fr** — couleur
  Tempo du jour et du lendemain, services communautaires utilisés
  sans garantie, en repli l'un de l'autre.

## Marques

Application communautaire **non officielle** : ce n'est pas
l'application Materfrance, et le projet n'est affilié à aucun des
fabricants cités. Les noms de marques (Materfrance, Isypower,
Indevolt, Shelly, Solarman, Deye, Hoymiles, Enphase, F1ATB)
appartiennent à leurs propriétaires respectifs ; ils sont cités
uniquement pour décrire la compatibilité.

## Visuels

Les illustrations intégrées à l'application (maison et ses variantes,
logo SOS82, icônes de l'application) sont des créations SOS82.
Elles sont **hors du périmètre de la licence MIT** : tous droits
réservés, sauf accord écrit. Le code, lui, est sous licence MIT.
Les photos que vous insérez dans l'application restent les vôtres et
ne quittent jamais votre téléphone.
