# Seconde vie Cast : application Android pour le Wi-Fi d'une Chromecast 1re génération (non officielle)

*English version: [README.md](README.md)*

Une application Android qui connecte une **Chromecast de 1re génération** à un réseau Wi-Fi, comme le
script Python de ce dépôt (`../chromecast1_setup.py`), mais depuis un téléphone. Google ne prend plus
en charge la Chromecast de 1re génération.

**Non officielle, sans lien avec Google.** Elle utilise l'interface locale de configuration de
l'appareil, qui n'est pas documentée et reste sans garantie.

**Essayée sur un vrai téléphone avec une vraie Chromecast 1re génération** (Pixel 8a, Android 17,
Chromecast remise à zéro avant) : la configuration a marché. Voir
[Ce qui a été essayé](#ce-qui-a-été-essayé).

## Installer

L'APK signée est dans [`apk/chromecast1-1.0.apk`](apk/chromecast1-1.0.apk)
(SHA-256 `615a013b29ae659750f69ef25764d1a211fc8735ad0f4b3d608b1d6796f023d4`).
Android 5.0 ou plus récent. Android demande d'autoriser l'installation depuis cette source ;
Google Play Protect peut aussi afficher un avertissement pour une application qui ne vient pas du
Play Store.

## Ce qu'elle fait

Un seul écran, étape par étape :

1. **Écran de configuration** : la télé affiche-t-elle l'écran de configuration de la Chromecast ?
   Sinon, l'application explique la remise à zéro (bouton appuyé 25 secondes).
2. **Se connecter à la Chromecast**, à son Wi-Fi « ChromecastXXXX » (sans mot de passe, sans Internet) :
   - Android 10 et plus : Android affiche sa propre liste des réseaux « Chromecast… », tu touches le
     tien. Le téléphone garde ses données mobiles pour tout le reste, et revient tout seul sur ton
     Wi-Fi habituel à la fin ;
   - Android 5 à 9, ou si cette liste n'aboutit pas : tu rejoins le réseau toi-même dans le réglage
     Wi-Fi (un bouton l'ouvre) et l'application s'en aperçoit.
3. **Nom** : pré-rempli avec le nom actuel.
4. **Réseau Wi-Fi** : la liste des réseaux vus par la Chromecast (2,4 GHz seulement) ; touche le tien.
5. **Mot de passe** : masqué, avec un bouton **Afficher** (sinon une faute de frappe ne se voit pas).
   Il est chiffré avec la clé publique de la Chromecast (RSA PKCS#1 v1.5) avant l'envoi.
6. **Fin**, avec un bouton facultatif **Vérifier** qui cherche la Chromecast sur ton réseau (mDNS).

Une petite ligne « Détails » indique la version de TLS réellement utilisée avec la Chromecast.

En français ou en anglais, selon la langue du téléphone.

## Autorisations

Trois autorisations, toutes « normales » (accordées à l'installation, **aucune fenêtre de demande**) :

| Autorisation | Pourquoi |
|---|---|
| `INTERNET` | ouvrir une connexion vers la Chromecast (l'application ne contacte jamais Internet) |
| `ACCESS_NETWORK_STATE` | trouver le réseau Wi-Fi de la Chromecast et y lier les connexions |
| `CHANGE_NETWORK_STATE` | demander à Android de rejoindre ce Wi-Fi (Android 10 et plus) |

Ni position, ni « appareils à proximité ». L'application ne lit pas le nom du Wi-Fi du téléphone :
elle reconnaît le réseau de la Chromecast à son adresse (192.168.255.x).

## Vie privée et sécurité

- **Aucune connexion à Internet** : pas de vérification de mise à jour, pas de statistiques, pas de
  publicité. L'application ne parle qu'à la Chromecast, à l'adresse 192.168.255.249:8443, sur le Wi-Fi
  de la Chromecast, et, pour la vérification facultative, au réseau local (mDNS, par Android).
- Le mot de passe du Wi-Fi n'est **jamais enregistré, jamais journalisé** (l'application n'écrit aucun
  journal), il est exclu de l'autoremplissage, des suggestions du clavier et des sauvegardes d'Android,
  et le champ est vidé après l'envoi. Tant qu'il est affiché en clair, l'écran ne peut pas être capturé.
- La Chromecast présente un certificat autosigné que personne ne peut vérifier. L'application
  l'accepte **seulement** pour cette adresse, sur ce Wi-Fi, et seulement ce même certificat pendant
  toute la session ; rien n'est changé dans les réglages généraux du téléphone. Le mot de passe est de
  toute façon chiffré avec la clé de l'appareil.
- TLS 1.2 ou 1.3 d'abord ; si la poignée de main échoue, nouvel essai avec TLS 1.0/1.1 permis (anciens
  appareils). **Les Android récents ne permettent plus TLS 1.0/1.1** (vu sur un émulateur Android 17) :
  si une Chromecast ne parlait que TLS 1.0, il faudrait un téléphone plus ancien pour la configurer
  (ça a marché sous Android 8.0). La vraie Chromecast de l'essai a été configurée depuis un téléphone
  Android 17 : cet appareil accepte donc une version de TLS que les Android récents parlent encore.
  D'autres appareils ou versions de logiciel peuvent différer : la ligne « Détails » indique la version
  utilisée.

## Limites

- Mêmes limites que le script : pas de réseau ouvert (sans mot de passe), pas de réseau masqué,
  2,4 GHz seulement.
- Interface locale non officielle : elle peut changer ou ne pas marcher selon la version du logiciel
  de la Chromecast.
- Certains téléphones quittent tout seuls un Wi-Fi sans Internet : la liste d'Android 10 et plus
  évite ce problème.
- Construite avec `targetSdkVersion 34`. Pour cibler Android 17 (SDK 37), il faudrait en plus
  l'autorisation « réseau local ».

## La construire avec ta propre clé

Sans Gradle : `aapt2`, `javac`, `d8`, `zipalign`, `apksigner` (build-tools 34.0.0 et platform
android-34 du SDK Android, JDK 17 ou plus récent).

```
# une seule fois : crée ta clé, garde-la précieusement et HORS de ce dépôt
keytool -genkeypair -keystore ma-cle.p12 -storetype PKCS12 -alias chromecast1 \
        -keyalg RSA -keysize 4096 -validity 36500

# construction
export ANDROID_HOME=/chemin/du/sdk/android      # s'il n'est pas trouvé tout seul
export CC1_KEYSTORE=/chemin/de/ma-cle.p12
export CC1_KS_PASS_FILE=/chemin/d/un/fichier/avec/le/mot/de/passe   # ou CC1_KS_PASS
./build.sh                                       # -> build/chromecast1.apk
```

Le mot de passe est donné à `apksigner` par `file:` ou `env:` : il n'apparaît ni dans la ligne de
commande, ni à l'écran. Juste pour essayer : `./build.sh --cle-locale` signe avec une clé jetable
créée dans `build/`. Une APK signée avec une autre clé ne peut pas mettre à jour celle signée avec la
clé de ce dépôt (et inversement).

## Essais

```
sh tests.sh        # sur l'ordinateur : « N bons, M mauvais », code de sortie 0 si tout est bon
```

Il faut un JDK, `python3` et `openssl`. Les essais font tourner la logique de l'application sur
l'ordinateur (Java, sans classe d'Android) : base64, JSON, liste des réseaux, clé RSA sous ses deux
formes (PKCS#1 et SubjectPublicKeyInfo) et chiffrement (**déchiffré par la commande `openssl`**,
indépendamment de l'application), réponses HTTP, épinglage du certificat, et le **dialogue complet**
avec la fausse Chromecast de `../tests/` (lancée par `tests/fausse_pour_java.py`), y compris un ancien
appareil qui ne parle que TLS 1.0.

Variante d'essai pour l'émulateur : `./build.sh --essai` donne `build/chromecast1-essai.apk` (autre
identifiant, jamais publiée). Elle seule peut viser l'ordinateur vu depuis l'émulateur (10.0.2.2) :

```
python3 -B tests/fausse_pour_java.py /tmp/un-dossier --serveur     # affiche le port
adb install -r build/chromecast1-essai.apk
adb shell am start -n fr.stevecolinet.chromecast1.essai/fr.stevecolinet.chromecast1.MainActivity \
    --es hote 10.0.2.2 --ei port PORT --es reseau defaut      # ou : wifi, fenetre (avec --es prefixe AndroidWifi)
```

L'APK publiée vise toujours 192.168.255.249:8443.

## Ce qui a été essayé

- **Sur l'ordinateur** : `tests.sh`, 30 bons, 0 mauvais.
- **Vrai téléphone, vraie Chromecast** : version 1.0 du dossier `apk/`, sur un Pixel 8a (Android 17),
  avec une Chromecast 1re génération remise à zéro : la configuration a marché. Non relevés pendant cet
  essai : la ligne « Détails » (version de TLS) et la façon dont le téléphone a rejoint le Wi-Fi de la
  Chromecast.
- **Émulateur Android 17**, variante d'essai, contre la fausse Chromecast : la configuration complète
  des trois façons (réseau par défaut ; application liée au réseau Wi-Fi ; liste Wi-Fi d'Android, avec
  le Wi-Fi de l'émulateur à la place d'un Wi-Fi de Chromecast, obtenu sans autorisation de position) ;
  la fausse Chromecast a reçu le bon mot de passe ; capture d'écran bloquée quand le mot de passe est
  affiché ; rotation ; le mot de passe n'apparaît jamais dans le journal d'Android. Repli TLS 1.0 :
  **impossible** sous Android 17.
- **Émulateur Android 8.0** (en anglais) : configuration avec le Wi-Fi rejoint à la main, et repli
  TLS 1.0.
- Le bouton « Vérifier » a été lancé une fois sur un émulateur dont le réseau atteignait un vrai réseau
  local : il a listé les appareils de diffusion présents. Il n'a pas été essayé avec une Chromecast qui
  vient d'être configurée.
- **Pas essayé** : d'autres vrais téléphones et d'autres versions d'Android sur du vrai matériel, les
  variantes des fabricants de téléphones, le bouton « Vérifier » juste après une vraie configuration.

## Captures

Faites sur l'émulateur contre la fausse Chromecast (noms de réseaux inventés) :
[1](captures/1-depart.png), [2](captures/2-nom-et-reseaux.png), [3](captures/3-mot-de-passe.png),
[4](captures/4-fin.png).

## Fichiers

| Fichier | Rôle |
|---|---|
| `app/src/main/java/.../MainActivity.java` | l'écran et ses étapes |
| `.../ReseauChromecast.java` | obtenir le réseau Wi-Fi de la Chromecast (liste d'Android, ou rejoint à la main) |
| `.../Appareil.java` | dialogue avec la Chromecast (`/setup/...`) |
| `.../ClientHttps.java` | petit client HTTPS : prise liée au Wi-Fi, certificat épinglé, repli TLS |
| `.../CleRsa.java` | lecture de la clé publique, chiffrement RSA PKCS#1 v1.5 |
| `.../Reseaux.java`, `Json.java`, `Base64Simple.java` | liste des réseaux, JSON, base64 |
| `.../Verification.java` | vérification facultative (`NsdManager` d'Android) |
| `app/src/main/res/values/`, `values-fr/` | textes anglais et français |
| `build.sh`, `tests.sh`, `version.properties` | construction, essais, version |
| `tests/fausse_pour_java.py` | lance la fausse Chromecast de `../tests/` pour les essais |
| `apk/` | APK signée |

Le nom de l'application est dans `app/src/main/res/values*/strings.xml` (`app_name`).
