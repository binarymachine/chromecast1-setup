# Chromecast 1re génération : configurer le Wi-Fi sans l'application (non officiel)

*English version: [README.md](README.md)*

Un petit script Python qui connecte une **Chromecast de 1re génération** à un réseau Wi-Fi depuis
un ordinateur (Mac, Windows ou Linux). Il parle directement à la Chromecast pendant qu'elle
diffuse son Wi-Fi temporaire « ChromecastXXXX ».

Il demande :
- le nom à donner à la Chromecast ;
- le réseau Wi-Fi sur lequel la connecter (choisi dans la liste des réseaux qu'elle voit) ;
- le mot de passe de ce réseau (saisie masquée).

Rien à installer en dehors de Python : le script n'utilise que la bibliothèque standard de Python.
Il ne lit pas le Wi-Fi de l'ordinateur et n'a aucun nom de réseau par défaut.

**Non officiel.** Sans lien avec Google, ni soutenu ni approuvé par Google. Il utilise l'interface
locale de configuration de l'appareil, qui n'est pas documentée et vient sans garantie.

## Pourquoi

Google ne prend plus en charge la Chromecast de 1re génération. L'appareil, lui, peut encore
fonctionner. Sur la Chromecast à l'origine de ce script, l'application ne permettait plus de la
configurer : impossible de la remettre sur un réseau Wi-Fi.

Un appareil qui marche ne devrait pas partir à la déchèterie parce que son application de
configuration est passée à autre chose. Quand un produit sort d'une application, un petit
configurateur autonome devrait rester disponible. En voici un.

## Application Android

Le dossier [`android/`](android/) contient une application Android, « Seconde vie Cast », qui fait la même configuration
depuis un téléphone, avec ses sources et une APK signée (`android/apk/`). Elle a été essayée sur des
émulateurs, puis sur un vrai téléphone (Pixel 8a, Android 17) avec une vraie Chromecast 1re génération
remise à zéro : la configuration a marché. Voir [android/LISEZMOI.md](android/LISEZMOI.md).

## Ce qu'il faut

- Python 3.8 ou plus récent. Rien d'autre à installer : le script n'utilise que la
  bibliothèque standard de Python.
- S'il manque, Python se télécharge sur https://www.python.org/downloads/
  (sous Windows, coche « Add python.exe to PATH » pendant l'installation).
- Un ordinateur avec le Wi-Fi, la Chromecast branchée à la télé.
- Un réseau Wi-Fi en 2,4 GHz avec mot de passe (la Chromecast 1re génération ne voit pas le 5 GHz).

## Lancer le script

Ouvre un terminal dans le dossier du script, puis :

| Système | Commande |
|---|---|
| Mac | `python3 chromecast1_setup.py` |
| Linux | `python3 chromecast1_setup.py` |
| Windows | `py chromecast1_setup.py` ou `python chromecast1_setup.py` |

Messages en anglais : ajoute `--lang en` (en français : `--lang fr`). Sans cette option,
le script parle français si le système est en français, anglais sinon.

## Déroulé

1. **Écran de configuration** : si la télé ne l'affiche pas, le script explique la remise
   à zéro (bouton de la Chromecast appuyé au moins 25 secondes).
2. **Wi-Fi temporaire** : connecte l'ordinateur au réseau « ChromecastXXXX » (XXXX = des
   chiffres affichés sur la télé). Le système dira sans doute « pas d'Internet » : c'est normal.
   - Mac : icône Wi-Fi en haut à droite.
   - Windows : icône réseau en bas à droite, puis « Se connecter ».
   - Linux : icône réseau, ou dans un terminal (gestionnaire de réseau NetworkManager) :
     ```
     nmcli device wifi list
     nmcli device wifi connect ChromecastXXXX
     ```
   Coupe un éventuel VPN pendant la configuration.
3. **Vérification** : le script contacte la Chromecast (quelques essais) et affiche son nom
   et sa version.
4. **Nom** : le nom actuel est proposé ; Entrée pour le garder.
5. **Réseau** : la Chromecast cherche les réseaux et le script affiche la liste numérotée.
   Tape le numéro ou le nom exact.
6. **Mot de passe** : tapé deux fois, rien ne s'affiche. Il n'est jamais affiché ni écrit
   dans un fichier. Il est chiffré avec la clé de la Chromecast avant l'envoi.
7. **Envoi** : nom, réseau et mot de passe chiffré.
8. **Fin** : attends une à deux minutes, puis reconnecte l'ordinateur à ton réseau habituel.
   Sur la télé, l'écran de configuration doit laisser la place à l'écran d'accueil de la
   Chromecast avec son nom. Si l'écran de configuration revient, le réseau ou le mot de
   passe n'était pas le bon : relance le script.

Arrêt à tout moment : Ctrl+C.

## Vérification facultative après coup

Une fois l'ordinateur revenu sur ton réseau habituel :

```
python3 chromecast1_setup.py --verifier      (Mac, Linux)
py chromecast1_setup.py --verifier           (Windows)
```

Une Chromecast connectée s'annonce sur le réseau local (annonces « Google Cast », mDNS).
Le script pose la question pendant quelques secondes et affiche :
- les Chromecast trouvées : nom, modèle, adresse IP ;
- à part, les autres appareils de diffusion vus (enceintes, télés...) : s'ils répondent
  et pas la Chromecast, c'est que la recherche marche et que la Chromecast est éteinte,
  en train de démarrer ou sur un autre réseau.

Si rien ne répond, cela ne veut pas dire que la configuration a échoué (pare-feu, Wi-Fi
invité, isolation des appareils...) : regarde la télé ou essaie de diffuser depuis un téléphone.

## Codes de sortie

| Code | Sens |
|---|---|
| 0 | Terminé, ou arrêt demandé (remise à zéro pas faite) |
| 1 | La Chromecast ne répond pas |
| 2 | Pas de clé publique, mot de passe vide ou non confirmé (aussi : option mal écrite) |
| 3 | Recherche des réseaux impossible ou réponse inattendue |
| 4 | Réseau choisi absent de la liste |
| 5 | Clé de la Chromecast illisible, ou mot de passe trop long pour cette clé |
| 6 | La Chromecast a refusé la configuration |
| 7 | `--verifier` : aucune Chromecast n'a répondu (pas forcément un échec) |
| 130 | Arrêt par Ctrl+C |

## Sécurité : pourquoi le certificat n'est pas vérifié

La Chromecast présente un certificat autosigné : aucun ordinateur ne peut le vérifier.
Le script coupe donc cette vérification. C'est acceptable ici parce que :
- l'échange se fait sur le Wi-Fi temporaire de la Chromecast, entre l'ordinateur et elle ;
- le mot de passe du réseau est de toute façon chiffré (RSA) avec la clé publique de la
  Chromecast avant l'envoi.

Si la Chromecast refuse la connexion sécurisée moderne, le script réessaie avec des réglages
compatibles avec les anciens appareils (versions de TLS et suites de chiffrement plus anciennes).

Le mot de passe est demandé en saisie masquée. Il n'est jamais affiché, journalisé ni enregistré.

## Limites

- Interface locale non officielle, sans garantie. Elle peut changer ou ne pas marcher selon
  la version du logiciel de la Chromecast.
- Les réseaux ouverts (sans mot de passe) ne sont pas gérés, ni les réseaux masqués
  (absents de la liste).
- Réseaux 2,4 GHz seulement (limite de l'appareil).

## Ce qui a été essayé, et ce qui ne l'a pas été

- **Essayé sur une vraie Chromecast 1re génération**, depuis un Mac : remise à zéro, puis
  configuration par le script ; la Chromecast a rejoint le réseau.
- **Essayé** sur un Mac (macOS, Python 3.9, LibreSSL 2.8.3), contre une **fausse** Chromecast
  lancée sur l'ordinateur (dossier `tests/`) : clés de 1024 et 2048 bits sous deux formes, mots
  de passe avec accents ou de 63 caractères, choix par numéro et par nom, erreurs, français et
  anglais, appareil ancien en TLS 1.0, script lancé dans un vrai terminal. Le mot de passe reçu
  par la fausse Chromecast est déchiffré par la commande `openssl`, indépendamment du script.
- `--verifier` : essayé contre de fausses annonces locales, et sur un vrai réseau domestique :
  Chromecast éteinte, la recherche n'en trouve pas (elle voit les autres appareils de diffusion) ;
  Chromecast allumée, elle la trouve.
- **Pas essayé** sur un vrai Windows ni sur un vrai Linux.

## Essais (pour les développeurs, Mac ou Linux)

```
sh tests/tester.sh
```

Il faut la commande `openssl`. Les clés et certificats d'essai sont créés dans un dossier
temporaire (ou celui de la variable `ESSAIS_TMP`), puis effacés. Le résultat finit par
« N bons, M mauvais ».

## À propos

Écrit par Steve Colinet, avec Claude (une IA d'Anthropic) comme co-auteur. C'est peut-être un des
intérêts de l'IA pour demain : continuer de faire vivre des choses que l'on aurait jetées.

## Licence

MIT, voir [LICENSE](LICENSE).

Chromecast et Google Home sont des marques de Google LLC. Ce projet n'a aucun lien avec Google.
