# Confidentialité — IsyCloudBuddy

- Vos identifiants Isypower Cloud sont saisis **uniquement dans
  l'application** et chiffrés sur le téléphone (AES-256-GCM, clé dans le
  Keystore Android). Ils ne sont jamais stockés en clair, jamais écrits
  dans les journaux, et ne transitent que vers le cloud Isypower
  (`application.izypowercloud.fr`) en HTTPS.
- Les **photos personnalisées** (maison et véhicule, optionnelles) restent dans le
  stockage privé de l'application sur votre téléphone : elles ne
  sont jamais envoyées, leurs métadonnées (dont la position GPS
  éventuelle) sont retirées à l'import, et vous pouvez les
  supprimer à tout moment (Réglages pour la maison, page Borne
  pour le véhicule).
- Ni télémétrie, ni publicité, ni analyse d'audience. Deux services
  publics **optionnels**, sans clé ni identifiant, uniquement si vous
  activez la fonction : la couleur Tempo du jour et du lendemain
  (`calendrier-tempo.fr`, repli `api-couleur-tempo.fr` ; seule la date est demandée) ; la récupération des tarifs réglementés interroge l'open data de la CRE (`cre.fr`), sans aucune donnée personnelle et la prévision
  solaire Open-Meteo (`api.open-meteo.com` et
  `geocoding-api.open-meteo.com` : la ville que vous saisissez et ses
  coordonnées, jamais votre compte Isypower). Aucune permission de
  localisation n'est demandée : la ville est saisie manuellement.
- La **détection automatique des appareils locaux** (bouton
  « Détecter sur le réseau » dans Ajouter un appareil) ne scanne que
  votre réseau local (annonces mDNS et sondes sur les ports 80, 443, 8080
  et 8899 du sous-réseau du téléphone), uniquement quand vous touchez
  le bouton, en lecture seule. Les adresses trouvées restent sur le
  téléphone et ne sont transmises à aucun serveur. Aucune permission
  de localisation n'est requise.
- Les **notifications sont locales** : aucun serveur push, aucun envoi.
  Le rafraîchissement d'arrière-plan (notifications, widget, relevé des
  coûts, prévision) interroge le cloud Isypower avec votre compte toutes
  les ~15 minutes quand une de ces fonctions est active.
- Les mesures de votre installation restent sur votre téléphone : cache
  d'affichage hors ligne, historique local des puissances (40 jours, pour
  le relevé des coûts HP/HC/Tempo), alias de renommage des appareils,
  tarifs, ville de prévision, seuils d'alerte, dernier instantané du
  widget. La déconnexion efface identifiants, cache et historique.
- Le diagnostic copiable depuis les Réglages est **minimal** : version de
  l'application, écran, code/message d'erreur, nombre de centrales et types
  d'appareils. Il ne contient ni identifiant, ni mot de passe, ni jeton, ni
  numéro de série, ni adresse IP, ni nom de réseau Wi-Fi. Rien ne quitte le
  téléphone sans votre geste explicite de copie.
- L'export CSV du bilan n'est créé qu'à votre demande, à l'emplacement que
  vous choisissez.
- Les numéros de série des appareils sont affichés masqués (4 derniers
  caractères).

## Sources PV supplémentaires (optionnelles)

- **Deye — Solarman Cloud** : si vous ajoutez cette source, vos
  identifiants Solarman personnels (appId, appSecret, email, mot de
  passe envoyé en empreinte SHA-256 comme l'exige l'API, orgId
  éventuel) sont stockés chiffrés sur le téléphone et transmis
  uniquement à `globalapi.solarmanpv.com`. Aucun identifiant
  Solarman n'est embarqué dans l'application. Lecture au plus toutes
  les 5 minutes.
- **Deye — Solarman local** : aucun cloud, aucun compte. Le
  téléphone parle directement au logger Solarman à l'adresse locale
  que vous saisissez (même réseau Wi-Fi, port 8899), en lecture
  seule ; le numéro de série du logger, découvert automatiquement
  sur votre réseau ou saisi par vous, n'est transmis qu'à ce logger.
- **Hoymiles — OpenDTU** : aucun cloud. Le téléphone parle
  directement au boîtier OpenDTU à l'adresse locale que vous saisissez
  (même réseau Wi-Fi), en HTTP local limité à cette adresse ; le mot
  de passe optionnel, stocké chiffré, n'est envoyé qu'à ce boîtier.
- **Hoymiles WiFi officiel (HMS-W / DTU-WLite, local)** : aucun
  cloud, aucun login. Le téléphone parle directement à l'appareil à
  l'adresse locale que vous saisissez (même réseau Wi-Fi, port
  10081), en lecture seule, toutes les ~60 s. Ce protocole local
  Hoymiles est sans authentification sur le réseau domestique :
  n'exposez jamais ce port sur Internet.
- **Enphase — Envoy / IQ Gateway (local)** : la lecture est locale
  (même réseau Wi-Fi, HTTPS vers la passerelle à l'adresse que vous
  saisissez, lecture seule). Firmware 7 et plus : si vous saisissez
  votre login et mot de passe Enlighten, ils sont stockés chiffrés
  sur le téléphone et transmis uniquement aux serveurs Enphase
  (`enlighten.enphaseenergy.com` et `entrez.enphaseenergy.com`, en
  HTTPS) pour obtenir et renouveler le jeton d'accès local ; le
  jeton, conservé chiffré, n'est envoyé qu'à votre passerelle. Si
  vous collez un jeton manuel à la place, aucun identifiant ne
  quitte le téléphone. Le cloud Enphase (API Enlighten v4) n'est
  pas utilisé.

Surveillance renforcée (optionnelle, désactivée par défaut, v0.3.15) : service de premier plan de type `specialUse` démarré uniquement sur votre action dans Réglages → Notifications, notification permanente discrète avec arrêt, aucun envoi supplémentaire : mêmes services que sans l'option, cloud Isypower à sa cadence réglée, sources locales chaque minute environ. Arrêt depuis les Réglages ou la notification.

## Mise à jour testeurs (version debug uniquement, v0.3.20)

- Cette fonction n'existe **que dans la version testeurs (debug)**
  distribuée hors Play Store. La version du Play Store ne vérifie
  ni ne télécharge aucune mise à jour : ses mises à jour passent
  par le Play Store.
- Au plus **une fois par 24 heures** au lancement (désactivable
  dans Réglages → Mises à jour testeurs), ou à votre demande par
  le bouton « Vérifier les mises à jour », l'application
  interroge l'API publique de GitHub (`api.github.com`) pour
  lister le dossier `download` du dépôt du développeur
  (MarcoCMG/IsyCloudBuddy). Aucun identifiant, aucun compte,
  aucune donnée d'installation n'est envoyé.
- **Rien n'est téléchargé ni installé sans votre appui.** Si
  vous touchez « Télécharger », l'APK est récupéré depuis GitHub
  (`raw.githubusercontent.com`) dans le cache privé de
  l'application, sa taille est contrôlée et, si un fichier
  `.sha256` compagnon est déposé, son empreinte SHA-256 est
  vérifiée avant installation. L'installation passe par
  l'installeur Android standard, qui exige la même signature ;
  Android peut vous demander d'autoriser l'installation depuis
  cette source, autorisation retirable à tout moment.
