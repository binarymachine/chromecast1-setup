#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Configurer une Chromecast de 1re generation (Mac, Windows, Linux).
Set up a 1st generation Chromecast (Mac, Windows, Linux).

Google ne prend plus en charge la Chromecast de 1re generation. Ce script
parle directement a l'appareil, en local, pendant qu'il diffuse son Wi-Fi
temporaire "ChromecastXXXX", pour lui donner :
- un nom ;
- le nom (SSID) et le mot de passe du reseau Wi-Fi a utiliser.

Bibliotheque standard de Python seulement (Python 3.8 ou plus) : rien a
installer. Interface locale non officielle, sans garantie.

Utilisation :
    python3 chromecast1_setup.py            (Mac, Linux)
    py chromecast1_setup.py                 (Windows)
    python3 chromecast1_setup.py --lang en  (messages en anglais)
    python3 chromecast1_setup.py --verifier (chercher l'appareil apres coup)
"""

import argparse
import base64
import getpass
import http.client
import json
import locale
import os
import platform
import secrets
import socket
import ssl
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

HOTE_DEFAUT = "192.168.255.249"
PORT_DEFAUT = 8443
DELAI_SCAN = 8          # secondes laissees a l'appareil pour chercher les reseaux
TENTATIVES_APPAREIL = 4  # essais pour joindre l'appareil
PAUSE_TENTATIVES = 3     # secondes entre deux essais
DELAI_GET = 8
DELAI_POST = 12
PORT_HTTP_APPAREIL = 8008
MDNS_GROUPE = ("224.0.0.251", 5353)
MDNS_SERVICE = "_googlecast._tcp.local"  # annonces des appareils Google Cast

# Codes de sortie (proches de ceux de l'ancien script)
SORTIE_OK = 0             # termine, ou arret demande par l'utilisateur
SORTIE_INJOIGNABLE = 1    # l'appareil ne repond pas
SORTIE_DONNEES = 2        # pas de cle publique, mot de passe vide ou non confirme
SORTIE_SCAN = 3           # recherche des reseaux impossible
SORTIE_RESEAU_ABSENT = 4  # reseau choisi absent de la liste
SORTIE_CHIFFREMENT = 5    # cle illisible ou mot de passe trop long pour la cle
SORTIE_REFUS = 6          # l'appareil a refuse la configuration
SORTIE_NON_TROUVE = 7     # --verifier : aucune reponse (pas forcement un echec)
SORTIE_INTERROMPU = 130   # Ctrl+C

# ---------------------------------------------------------------------------
# Textes (francais, anglais)
# ---------------------------------------------------------------------------

TEXTES = {
    "fr": {
        "titre": "=== Configuration d'une Chromecast 1re génération ===",
        "oui": ("o", "oui"),
        "on": "(O/N)",
        "etape": "ÉTAPE {n} - {titre}",
        "e1_titre": "ÉCRAN DE CONFIGURATION SUR LA TÉLÉ",
        "e1_question": "La télé affiche-t-elle l'écran de configuration de la Chromecast (avec un nom du type « ChromecastXXXX ») ? {on} : ",
        "e1_reset": [
            "Il faut d'abord remettre la Chromecast à zéro :",
            "1. Laisse la Chromecast branchée à la télé et à son alimentation.",
            "2. Repère le petit bouton sur la Chromecast.",
            "3. Garde ce bouton appuyé au moins 25 secondes,",
            "   jusqu'à ce que le voyant clignote.",
            "4. Relâche, puis attends le redémarrage (une à deux minutes).",
            "La remise à zéro efface les réglages enregistrés dans l'appareil.",
        ],
        "e1_fini": "L'écran de configuration est-il maintenant affiché ? {on} : ",
        "e1_stop": "Arrêt : fais la remise à zéro, puis relance le script.",
        "e2_titre": "REJOINDRE LE WI-FI TEMPORAIRE DE LA CHROMECAST",
        "e2_commun": [
            "La Chromecast diffuse un Wi-Fi sans mot de passe nommé « ChromecastXXXX »",
            "(XXXX = des chiffres, affichés sur la télé).",
            "Connecte CET ordinateur à ce réseau :",
        ],
        "e2_mac": [
            "- Mac : clique sur l'icône Wi-Fi en haut à droite de l'écran",
            "  (ou Réglages Système > Wi-Fi) et choisis « ChromecastXXXX ».",
            "- macOS peut dire « Pas de connexion à Internet » : c'est normal.",
        ],
        "e2_windows": [
            "- Windows : clique sur l'icône réseau en bas à droite de l'écran,",
            "  choisis « ChromecastXXXX », puis « Se connecter ».",
            "- Windows peut dire « Aucun Internet » : c'est normal, reste connecté.",
        ],
        "e2_linux": [
            "- Linux : icône réseau de la barre du haut, choisis « ChromecastXXXX ».",
            "- Ou, dans un terminal, avec le gestionnaire de réseau :",
            "    nmcli device wifi list",
            "    nmcli device wifi connect ChromecastXXXX",
            "  (remplace ChromecastXXXX par le nom affiché sur la télé).",
        ],
        "e2_autre": [
            "- Ouvre les réglages Wi-Fi de ton système et choisis « ChromecastXXXX ».",
        ],
        "e2_fin": [
            "- Si un VPN est actif, coupe-le le temps de la configuration.",
        ],
        "e2_entree": "Appuie sur Entrée quand l'ordinateur est connecté à « ChromecastXXXX »...",
        "e3_titre": "VÉRIFICATION DE L'APPAREIL",
        "e3_contact": "Contact avec l'appareil : https://{hote}:{port} (essai {i} sur {n})...",
        "e3_tls_repli": "Poignée de main TLS refusée : nouvel essai en mode compatible avec les anciens appareils.",
        "e3_injoignable": [
            "L'appareil ne répond pas.",
            "Vérifie que l'ordinateur est bien connecté au Wi-Fi « ChromecastXXXX »",
            "(et pas à ton réseau habituel), qu'aucun VPN n'est actif,",
            "et que la télé affiche toujours l'écran de configuration. Puis relance le script.",
        ],
        "e3_detail": "Détail : {detail}",
        "e3_ok": "L'appareil répond.",
        "e3_nom": "Nom actuel : {nom}",
        "e3_version": "Version du logiciel de l'appareil : {version}",
        "e3_pas_de_cle": [
            "L'appareil répond, mais ne donne pas de clé publique.",
            "Sans elle, le mot de passe ne peut pas être chiffré : arrêt.",
            "Essaie une remise à zéro (bouton 25 secondes) puis relance.",
        ],
        "e3_cle_illisible": "La clé publique de l'appareil est illisible : {detail}",
        "e4_titre": "NOM DE LA CHROMECAST",
        "e4_question": "Nom à donner à la Chromecast [{defaut}] : ",
        "e5_titre": "CHOIX DU RÉSEAU WI-FI",
        "e5_recherche": "La Chromecast cherche les réseaux Wi-Fi (environ {s} secondes)...",
        "e5_echec": "La recherche des réseaux a échoué.",
        "e5_format": "Réponse de l'appareil dans un format inattendu : arrêt.",
        "e5_liste": "Réseaux vus par la Chromecast (elle ne voit que le Wi-Fi 2,4 GHz) :",
        "e5_aucun": "(aucun réseau)",
        "e5_signal": "signal {db} dBm",
        "e5_question": "Numéro ou nom exact du réseau sur lequel connecter la Chromecast : ",
        "e5_absent": "Le réseau « {ssid} » n'est pas dans la liste.",
        "e5_conseils": [
            "Vérifie le nom exact (majuscules comprises), que le réseau diffuse en 2,4 GHz",
            "et que la box ou le point d'accès est assez proche. Puis relance le script.",
        ],
        "e5_choisi": "Réseau choisi : « {ssid} »",
        "e6_titre": "MOT DE PASSE DU RÉSEAU",
        "e6_question": "Mot de passe du réseau « {ssid} » (rien ne s'affiche pendant la saisie) : ",
        "e6_confirmer": "Retape le mot de passe pour confirmer : ",
        "e6_different": "Les deux saisies sont différentes. Recommence.",
        "e6_abandon": "Mot de passe non confirmé : arrêt.",
        "e6_vide": [
            "Mot de passe vide : arrêt.",
            "Les réseaux ouverts (sans mot de passe) ne sont pas gérés par ce script.",
        ],
        "e6_trop_long": "Mot de passe trop long pour la clé de l'appareil ({max} octets au plus) : arrêt.",
        "e6_chiffre": "Mot de passe chiffré avec la clé de l'appareil.",
        "e7_titre": "ENVOI DE LA CONFIGURATION",
        "e7_renommage": "Renommage en « {nom} »...",
        "e7_renommage_ok": "Nom envoyé.",
        "e7_renommage_echec": "Attention : renommage non confirmé ({detail}). On continue.",
        "e7_envoi": "Envoi du réseau et du mot de passe chiffré...",
        "e7_refus": "La Chromecast a refusé la configuration.",
        "e7_ok": "Configuration acceptée par l'appareil.",
        "e8_titre": "FIN",
        "e8_fin": [
            "Attends une à deux minutes : la Chromecast se connecte à « {ssid} ».",
            "Le Wi-Fi « ChromecastXXXX » va disparaître.",
            "Reconnecte maintenant cet ordinateur à ton réseau habituel.",
            "Sur la télé, l'écran de configuration doit laisser la place à l'écran",
            "d'accueil de la Chromecast, avec son nom. Si l'écran de configuration",
            "revient, le réseau ou le mot de passe n'était pas le bon : relance le script.",
            "Pour diffuser, le téléphone ou l'ordinateur doit être sur le même réseau.",
            "Vérification facultative, une fois l'ordinateur revenu sur ton réseau :",
            "    {commande} --verifier",
        ],
        "interrompu": "Arrêt demandé (Ctrl+C). Rien d'autre n'a été envoyé.",
        "saisie_fermee": "Saisie interrompue : arrêt.",
        "v_titre": "=== Recherche de la Chromecast sur le réseau local ===",
        "v_recherche": "Recherche pendant {s} secondes...",
        "v_trouve": "Chromecast trouvée : « {nom} » (modèle : {modele}), adresse IP {ip}. Elle est connectée au réseau.",
        "v_autres": "Autres appareils de diffusion vus sur le réseau (ce ne sont pas des Chromecast) :",
        "v_aucun_mais_autres": [
            "Aucune Chromecast n'a répondu, alors que la recherche marche",
            "(d'autres appareils ont répondu).",
            "La Chromecast est peut-être éteinte, encore en train de démarrer, ou sur un autre réseau.",
            "Attends une minute et relance, ou regarde l'écran de la télé.",
        ],
        "v_aucun": [
            "Aucune Chromecast n'a répondu.",
            "Cela ne veut pas dire que la configuration a échoué : la recherche peut être",
            "bloquée par le pare-feu de l'ordinateur, par le réseau (Wi-Fi invité, isolation",
            "des appareils) ou l'ordinateur n'est pas sur le même réseau.",
            "Le plus simple : regarde l'écran de la télé, ou essaie de diffuser depuis un téléphone.",
        ],
        "v_erreur": "Recherche impossible : {detail}",
    },
    "en": {
        "titre": "=== 1st generation Chromecast setup ===",
        "oui": ("y", "yes"),
        "on": "(Y/N)",
        "etape": "STEP {n} - {titre}",
        "e1_titre": "SETUP SCREEN ON THE TV",
        "e1_question": "Does the TV show the Chromecast setup screen (with a name like \"ChromecastXXXX\")? {on}: ",
        "e1_reset": [
            "First, reset the Chromecast:",
            "1. Leave the Chromecast plugged into the TV and its power supply.",
            "2. Find the small button on the Chromecast.",
            "3. Hold the button down for at least 25 seconds,",
            "   until the light blinks.",
            "4. Release it, then wait for the restart (one to two minutes).",
            "The reset erases the settings stored in the device.",
        ],
        "e1_fini": "Is the setup screen now displayed? {on}: ",
        "e1_stop": "Stopping: reset the device, then run the script again.",
        "e2_titre": "JOIN THE CHROMECAST TEMPORARY WI-FI",
        "e2_commun": [
            "The Chromecast broadcasts an open Wi-Fi named \"ChromecastXXXX\"",
            "(XXXX = digits, shown on the TV).",
            "Connect THIS computer to that network:",
        ],
        "e2_mac": [
            "- Mac: click the Wi-Fi icon at the top right of the screen",
            "  (or System Settings > Wi-Fi) and choose \"ChromecastXXXX\".",
            "- macOS may say \"No Internet connection\": that is expected.",
        ],
        "e2_windows": [
            "- Windows: click the network icon at the bottom right of the screen,",
            "  choose \"ChromecastXXXX\", then \"Connect\".",
            "- Windows may say \"No Internet\": that is expected, stay connected.",
        ],
        "e2_linux": [
            "- Linux: network icon in the top bar, choose \"ChromecastXXXX\".",
            "- Or, in a terminal, with NetworkManager:",
            "    nmcli device wifi list",
            "    nmcli device wifi connect ChromecastXXXX",
            "  (replace ChromecastXXXX with the name shown on the TV).",
        ],
        "e2_autre": [
            "- Open your system's Wi-Fi settings and choose \"ChromecastXXXX\".",
        ],
        "e2_fin": [
            "- If a VPN is active, turn it off during the setup.",
        ],
        "e2_entree": "Press Enter when the computer is connected to \"ChromecastXXXX\"...",
        "e3_titre": "CHECKING THE DEVICE",
        "e3_contact": "Contacting the device: https://{hote}:{port} (attempt {i} of {n})...",
        "e3_tls_repli": "TLS handshake refused: trying again in a mode compatible with older devices.",
        "e3_injoignable": [
            "The device does not answer.",
            "Check that the computer is connected to the \"ChromecastXXXX\" Wi-Fi",
            "(not to your usual network), that no VPN is active,",
            "and that the TV still shows the setup screen. Then run the script again.",
        ],
        "e3_detail": "Details: {detail}",
        "e3_ok": "The device answers.",
        "e3_nom": "Current name: {nom}",
        "e3_version": "Device software version: {version}",
        "e3_pas_de_cle": [
            "The device answers, but gives no public key.",
            "Without it the password cannot be encrypted: stopping.",
            "Try a reset (button, 25 seconds) and run the script again.",
        ],
        "e3_cle_illisible": "The device public key cannot be read: {detail}",
        "e4_titre": "CHROMECAST NAME",
        "e4_question": "Name for the Chromecast [{defaut}]: ",
        "e5_titre": "CHOOSING THE WI-FI NETWORK",
        "e5_recherche": "The Chromecast is looking for Wi-Fi networks (about {s} seconds)...",
        "e5_echec": "The network search failed.",
        "e5_format": "Unexpected answer format from the device: stopping.",
        "e5_liste": "Networks seen by the Chromecast (it only sees 2.4 GHz Wi-Fi):",
        "e5_aucun": "(no network)",
        "e5_signal": "signal {db} dBm",
        "e5_question": "Number or exact name of the network for the Chromecast: ",
        "e5_absent": "The network \"{ssid}\" is not in the list.",
        "e5_conseils": [
            "Check the exact name (upper/lower case), that the network uses 2.4 GHz",
            "and that the router or access point is close enough. Then run the script again.",
        ],
        "e5_choisi": "Chosen network: \"{ssid}\"",
        "e6_titre": "NETWORK PASSWORD",
        "e6_question": "Password for \"{ssid}\" (nothing is shown while typing): ",
        "e6_confirmer": "Type the password again to confirm: ",
        "e6_different": "The two entries differ. Try again.",
        "e6_abandon": "Password not confirmed: stopping.",
        "e6_vide": [
            "Empty password: stopping.",
            "Open networks (without a password) are not supported by this script.",
        ],
        "e6_trop_long": "Password too long for the device key ({max} bytes at most): stopping.",
        "e6_chiffre": "Password encrypted with the device key.",
        "e7_titre": "SENDING THE SETUP",
        "e7_renommage": "Renaming to \"{nom}\"...",
        "e7_renommage_ok": "Name sent.",
        "e7_renommage_echec": "Warning: renaming not confirmed ({detail}). Going on.",
        "e7_envoi": "Sending the network and the encrypted password...",
        "e7_refus": "The Chromecast refused the setup.",
        "e7_ok": "Setup accepted by the device.",
        "e8_titre": "DONE",
        "e8_fin": [
            "Wait one to two minutes: the Chromecast connects to \"{ssid}\".",
            "The \"ChromecastXXXX\" Wi-Fi will disappear.",
            "Now reconnect this computer to your usual network.",
            "On the TV, the setup screen should give way to the Chromecast home",
            "screen, showing its name. If the setup screen comes back, the network",
            "or the password was wrong: run the script again.",
            "To cast, the phone or computer must be on the same network.",
            "Optional check, once the computer is back on your network:",
            "    {commande} --verifier",
        ],
        "interrompu": "Stopped (Ctrl+C). Nothing else was sent.",
        "saisie_fermee": "Input closed: stopping.",
        "v_titre": "=== Looking for the Chromecast on the local network ===",
        "v_recherche": "Searching for {s} seconds...",
        "v_trouve": "Chromecast found: \"{nom}\" (model: {modele}), IP address {ip}. It is connected to the network.",
        "v_autres": "Other cast devices seen on the network (these are not Chromecasts):",
        "v_aucun_mais_autres": [
            "No Chromecast answered, although the search works",
            "(other devices answered).",
            "The Chromecast may be off, still starting, or on another network.",
            "Wait a minute and run this again, or look at the TV screen.",
        ],
        "v_aucun": [
            "No Chromecast answered.",
            "This does not mean the setup failed: the search can be blocked by the",
            "computer firewall, by the network (guest Wi-Fi, device isolation), or the",
            "computer is not on the same network.",
            "Easiest check: look at the TV screen, or try casting from a phone.",
        ],
        "v_erreur": "Search impossible: {detail}",
    },
}


class Arret(Exception):
    """Arret du deroule avec un code de sortie."""

    def __init__(self, code):
        Exception.__init__(self, code)
        self.code = code


class ErreurAppareil(Exception):
    """L'appareil n'a pas repondu correctement."""


class ErreurCle(Exception):
    """Cle publique illisible ou message trop long."""


class MotDePasseTropLong(ErreurCle):
    def __init__(self, maximum):
        ErreurCle.__init__(self, maximum)
        self.maximum = maximum


# ---------------------------------------------------------------------------
# Console et langue
# ---------------------------------------------------------------------------

def preparer_console():
    """Evite un plantage si la console (Windows) ne sait pas afficher un caractere."""
    for flux in (sys.stdout, sys.stderr):
        try:
            flux.reconfigure(errors="replace")
        except Exception:
            pass


def detecter_langue(environ=None, systeme=None):
    """'fr' si la langue du systeme est le francais, sinon 'en'."""
    if environ is None:
        environ = os.environ
    for var in ("LC_ALL", "LC_MESSAGES", "LANG", "LANGUAGE"):
        valeur = environ.get(var, "")
        if valeur and valeur not in ("C", "POSIX") and not valeur.startswith("C."):
            return "fr" if valeur.lower().startswith("fr") else "en"
    if systeme is None:
        systeme = platform.system()
    try:
        if systeme == "Windows":
            import ctypes
            langue = ctypes.windll.kernel32.GetUserDefaultUILanguage()
            return "fr" if (langue & 0x3FF) == 0x0C else "en"
        if systeme == "Darwin":
            import subprocess
            sortie = subprocess.run(
                ["defaults", "read", "-g", "AppleLocale"],
                stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                universal_newlines=True, timeout=3,
            ).stdout.strip()
            if sortie:
                return "fr" if sortie.lower().startswith("fr") else "en"
    except Exception:
        pass
    try:
        code = locale.getlocale()[0] or ""
    except Exception:
        code = ""
    return "fr" if code.lower().startswith("fr") else "en"


class Interface:
    """Affichage et saisies, dans la langue choisie."""

    def __init__(self, langue, lire, lire_secret):
        self.textes = TEXTES[langue]
        self.lire = lire
        self.lire_secret = lire_secret

    def t(self, cle, **valeurs):
        texte = self.textes[cle]
        if isinstance(texte, (list, tuple)) and cle != "oui":
            return "\n".join(ligne.format(**valeurs) for ligne in texte)
        return texte.format(**valeurs) if valeurs else texte

    def dire(self, cle, **valeurs):
        print(self.t(cle, **valeurs))

    def titre(self, n, cle):
        print()
        print("=" * 66)
        print(self.t("etape", n=n, titre=self.t(cle)))
        print("=" * 66)

    def demander(self, cle, **valeurs):
        return self.lire(self.t(cle, **valeurs)).strip()

    def oui(self, cle):
        reponse = self.demander(cle, on=self.textes["on"]).lower()
        return reponse in self.textes["oui"]

    def secret(self, cle, **valeurs):
        return self.lire_secret(self.t(cle, **valeurs))


# ---------------------------------------------------------------------------
# RSA en Python pur (lecture DER, chiffrement PKCS#1 v1.5)
# ---------------------------------------------------------------------------

OID_RSA = bytes.fromhex("2a864886f70d010101")  # 1.2.840.113549.1.1.1


def _lire_tlv(donnees, pos):
    """Lit un element DER ; renvoie (etiquette, debut, fin) du contenu."""
    if pos + 2 > len(donnees):
        raise ErreurCle("DER tronque")
    etiquette = donnees[pos]
    longueur = donnees[pos + 1]
    pos += 2
    if longueur & 0x80:
        nb = longueur & 0x7F
        if nb == 0 or nb > 4 or pos + nb > len(donnees):
            raise ErreurCle("longueur DER invalide")
        longueur = int.from_bytes(donnees[pos:pos + nb], "big")
        pos += nb
    fin = pos + longueur
    if fin > len(donnees):
        raise ErreurCle("DER tronque")
    return etiquette, pos, fin


def _lire_rsapublickey(donnees, pos=0):
    """RSAPublicKey (PKCS#1) : SEQUENCE { INTEGER n, INTEGER e }."""
    etiquette, debut, fin = _lire_tlv(donnees, pos)
    if etiquette != 0x30:
        raise ErreurCle("SEQUENCE attendue")
    nombres = []
    p = debut
    while p < fin and len(nombres) < 2:
        etiquette, d, f = _lire_tlv(donnees, p)
        if etiquette != 0x02:
            raise ErreurCle("INTEGER attendu")
        nombres.append(int.from_bytes(donnees[d:f], "big"))
        p = f
    if len(nombres) != 2:
        raise ErreurCle("n et e attendus")
    return nombres[0], nombres[1]


def lire_cle_publique(texte_base64):
    """
    Lit la cle publique de l'appareil (base64 d'un DER).
    Accepte RSAPublicKey (PKCS#1) et SubjectPublicKeyInfo. Renvoie (n, e).
    """
    if not isinstance(texte_base64, str) or not texte_base64.strip():
        raise ErreurCle("cle vide")
    lignes = [l for l in texte_base64.strip().splitlines() if not l.startswith("-----")]
    compact = "".join("".join(lignes).split())
    compact += "=" * (-len(compact) % 4)
    try:
        der = base64.b64decode(compact)
    except Exception:
        raise ErreurCle("base64 invalide")

    etiquette, debut, fin = _lire_tlv(der, 0)
    if etiquette != 0x30:
        raise ErreurCle("SEQUENCE attendue")
    premier, d1, f1 = _lire_tlv(der, debut)
    if premier == 0x02:
        n, e = _lire_rsapublickey(der, 0)
    elif premier == 0x30:
        # SubjectPublicKeyInfo : SEQUENCE { SEQUENCE { OID, NULL }, BIT STRING }
        oid_et, od, of = _lire_tlv(der, d1)
        if oid_et != 0x06 or der[od:of] != OID_RSA:
            raise ErreurCle("cle qui n'est pas RSA")
        bits_et, bd, bf = _lire_tlv(der, f1)
        if bits_et != 0x03 or bf - bd < 2 or der[bd] != 0:
            raise ErreurCle("BIT STRING attendue")
        n, e = _lire_rsapublickey(der[bd + 1:bf], 0)
    else:
        raise ErreurCle("forme de cle inconnue")
    if n < 2 ** 255 or e < 3 or e % 2 == 0:
        raise ErreurCle("valeurs RSA invalides")
    return n, e


def chiffrer_pkcs1_v15(n, e, message):
    """
    Chiffrement RSA PKCS#1 v1.5 (type 2) :
    00 02 | octets aleatoires non nuls (8 au moins) | 00 | message.
    Le resultat fait exactement la longueur du module.
    """
    k = (n.bit_length() + 7) // 8
    maximum = k - 11
    if len(message) > maximum:
        raise MotDePasseTropLong(maximum)
    taille_alea = k - 3 - len(message)
    alea = bytearray()
    while len(alea) < taille_alea:
        alea.extend(o for o in secrets.token_bytes(taille_alea) if o != 0)
    del alea[taille_alea:]
    bloc = bytearray(k)
    bloc[1] = 2
    bloc[2:2 + taille_alea] = alea
    bloc[3 + taille_alea:] = message
    entier = int.from_bytes(bloc, "big")
    for i in range(len(bloc)):
        bloc[i] = 0
    for i in range(len(alea)):
        alea[i] = 0
    return pow(entier, e, n).to_bytes(k, "big")


# ---------------------------------------------------------------------------
# Echanges HTTPS avec l'appareil
# ---------------------------------------------------------------------------

def contexte_tls(compatible=False):
    """
    Le certificat de l'appareil est autosigne : la verification est coupee.
    C'est acceptable ici car on est sur le Wi-Fi temporaire de l'appareil
    (lien direct ordinateur - Chromecast) et le mot de passe est de toute
    facon chiffre avec la cle publique de l'appareil avant l'envoi.
    """
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    if not compatible:
        try:
            ctx.minimum_version = ssl.TLSVersion.TLSv1_2
        except (AttributeError, ValueError):
            pass
        return ctx
    # Mode compatible pour un appareil ancien : TLS 1.0 accepte, suites anciennes.
    try:
        ctx.minimum_version = ssl.TLSVersion.TLSv1
    except (AttributeError, ValueError):
        pass
    for suites in ("ALL:@SECLEVEL=0", "ALL:COMPLEMENTOFDEFAULT", "ALL", "DEFAULT"):
        try:
            ctx.set_ciphers(suites)  # @SECLEVEL=0 n'existe pas avec LibreSSL
            break
        except ssl.SSLError:
            continue
    try:
        ctx.options |= getattr(ssl, "OP_LEGACY_SERVER_CONNECT", 0x4)
    except Exception:
        pass
    return ctx


def _resume_erreur(exc):
    raison = getattr(exc, "reason", None)
    if isinstance(exc, urllib.error.HTTPError):
        return "HTTP %s" % exc.code
    if raison is not None:
        exc = raison
    texte = str(exc) or exc.__class__.__name__
    return texte[:160]


def _erreur_de_poignee(exc):
    """Vrai si l'echec vient de la poignee de main TLS (et pas d'une absence de reponse)."""
    raison = getattr(exc, "reason", exc)
    if isinstance(exc, urllib.error.HTTPError):
        return False
    if isinstance(raison, ssl.SSLError) and not isinstance(raison, ssl.SSLCertVerificationError):
        return True
    return isinstance(raison, (ConnectionResetError, ssl.SSLEOFError))


class Appareil:
    def __init__(self, hote, port, signaler_repli=None):
        self.base = "https://%s:%d" % (hote, port)
        self.compatible = False
        self.signaler_repli = signaler_repli
        self._ouvreurs = {}

    def _ouvreur(self):
        if self.compatible not in self._ouvreurs:
            self._ouvreurs[self.compatible] = urllib.request.build_opener(
                urllib.request.ProxyHandler({}),  # jamais de proxy : appareil local
                urllib.request.HTTPSHandler(context=contexte_tls(self.compatible)),
            )
        return self._ouvreurs[self.compatible]

    def _envoyer(self, chemin, donnees, delai):
        corps = None if donnees is None else json.dumps(donnees).encode("utf-8")
        requete = urllib.request.Request(
            self.base + chemin, data=corps,
            headers={"Content-Type": "application/json"},
            method="GET" if donnees is None else "POST",
        )
        with self._ouvreur().open(requete, timeout=delai) as reponse:
            return reponse.read()

    def requete(self, chemin, donnees=None):
        delai = DELAI_GET if donnees is None else DELAI_POST
        try:
            try:
                brut = self._envoyer(chemin, donnees, delai)
            except (urllib.error.URLError, OSError) as exc:
                if self.compatible or not _erreur_de_poignee(exc):
                    raise
                self.compatible = True
                if self.signaler_repli:
                    self.signaler_repli()
                brut = self._envoyer(chemin, donnees, delai)
        except (urllib.error.URLError, OSError, ValueError, http.client.HTTPException) as exc:
            raise ErreurAppareil(_resume_erreur(exc))
        texte = brut.decode("utf-8", "replace").strip()
        if not texte:
            return None
        try:
            return json.loads(texte)
        except ValueError:
            return texte

    def get(self, chemin):
        return self.requete(chemin)

    def post(self, chemin, donnees):
        return self.requete(chemin, donnees)


def extraire_reseaux(reponse):
    """Liste des reseaux vus, sans doublon ni reseau cache ; None si format inconnu."""
    if isinstance(reponse, dict):
        for cle in ("wifi_networks", "networks", "scan_results"):
            if isinstance(reponse.get(cle), list):
                reponse = reponse[cle]
                break
    if not isinstance(reponse, list):
        return None
    vus = {}
    ordre = []
    for reseau in reponse:
        if not isinstance(reseau, dict):
            continue
        ssid = reseau.get("ssid")
        if not isinstance(ssid, str) or not ssid:
            continue
        if ssid not in vus:
            vus[ssid] = reseau
            ordre.append(ssid)
        else:
            ancien = vus[ssid].get("signal_level")
            nouveau = reseau.get("signal_level")
            if isinstance(nouveau, int) and (not isinstance(ancien, int) or nouveau > ancien):
                vus[ssid] = reseau
    return [vus[s] for s in ordre]


def choisir_reseau(saisie, reseaux):
    """Nom exact d'abord, puis numero de la liste ; None si absent."""
    for reseau in reseaux:
        if reseau["ssid"] == saisie:
            return reseau
    if saisie.isdecimal():
        i = int(saisie)
        if 1 <= i <= len(reseaux):
            return reseaux[i - 1]
    return None


# ---------------------------------------------------------------------------
# Deroule de la configuration
# ---------------------------------------------------------------------------

def _secondes(valeur):
    return int(valeur) if float(valeur).is_integer() else valeur


def _consignes_wifi(ui, systeme):
    ui.dire("e2_commun")
    cle = {"Darwin": "e2_mac", "Windows": "e2_windows", "Linux": "e2_linux"}.get(systeme, "e2_autre")
    ui.dire(cle)
    ui.dire("e2_fin")


def _commande_relance(systeme):
    nom = os.path.basename(__file__) or "chromecast1_setup.py"
    return ("py " if systeme == "Windows" else "python3 ") + nom


def configurer(ui, args, dormir, systeme):
    print(ui.t("titre"))

    # 1. Ecran de configuration / remise a zero
    ui.titre(1, "e1_titre")
    if not ui.oui("e1_question"):
        ui.dire("e1_reset")
        print()
        if not ui.oui("e1_fini"):
            ui.dire("e1_stop")
            raise Arret(SORTIE_OK)

    # 2. Wi-Fi temporaire de l'appareil
    ui.titre(2, "e2_titre")
    _consignes_wifi(ui, systeme)
    print()
    ui.lire(ui.t("e2_entree"))

    # 3. L'appareil repond-il ?
    ui.titre(3, "e3_titre")
    appareil = Appareil(args.host, args.port, signaler_repli=lambda: ui.dire("e3_tls_repli"))
    info = None
    detail = ""
    for i in range(1, TENTATIVES_APPAREIL + 1):
        ui.dire("e3_contact", hote=args.host, port=args.port, i=i, n=TENTATIVES_APPAREIL)
        try:
            info = appareil.get("/setup/eureka_info")
            break
        except ErreurAppareil as exc:
            detail = str(exc)
            if i < TENTATIVES_APPAREIL:
                dormir(PAUSE_TENTATIVES)
    if not isinstance(info, dict):
        ui.dire("e3_injoignable")
        if detail:
            ui.dire("e3_detail", detail=detail)
        raise Arret(SORTIE_INJOIGNABLE)

    ui.dire("e3_ok")
    # On n'affiche jamais la reponse entiere (adresses, noms de reseaux...).
    nom_actuel = info.get("name") if isinstance(info.get("name"), str) else ""
    if nom_actuel:
        ui.dire("e3_nom", nom=nom_actuel)
    for cle in ("cast_build_revision", "build_version"):
        if isinstance(info.get(cle), (str, int)) and str(info.get(cle)):
            ui.dire("e3_version", version=info.get(cle))
            break

    cle_b64 = info.get("public_key")
    if not cle_b64:
        ui.dire("e3_pas_de_cle")
        raise Arret(SORTIE_DONNEES)
    try:
        n, e = lire_cle_publique(cle_b64)
    except ErreurCle as exc:
        ui.dire("e3_cle_illisible", detail=exc)
        raise Arret(SORTIE_CHIFFREMENT)

    # 4. Nom de l'appareil
    ui.titre(4, "e4_titre")
    defaut = nom_actuel or "Chromecast"
    nom = ui.demander("e4_question", defaut=defaut) or defaut

    # 5. Choix du reseau dans la liste vue par l'appareil
    ui.titre(5, "e5_titre")
    ui.dire("e5_recherche", s=_secondes(args.delai_scan))
    reseaux = None
    try:
        appareil.post("/setup/scan_wifi", {})
        dormir(args.delai_scan)
        for essai in range(3):
            reseaux = extraire_reseaux(appareil.get("/setup/scan_results"))
            if reseaux is None or reseaux or essai == 2:
                break
            dormir(4)  # liste encore vide : on laisse un peu plus de temps
    except ErreurAppareil as exc:
        ui.dire("e5_echec")
        ui.dire("e3_detail", detail=exc)
        raise Arret(SORTIE_SCAN)
    if reseaux is None:
        ui.dire("e5_format")
        raise Arret(SORTIE_SCAN)

    def afficher_liste():
        ui.dire("e5_liste")
        if not reseaux:
            print("  " + ui.t("e5_aucun"))
        for i, reseau in enumerate(reseaux, 1):
            ligne = "  %2d. %s" % (i, reseau["ssid"])
            if isinstance(reseau.get("signal_level"), int):
                ligne += "   (" + ui.t("e5_signal", db=reseau["signal_level"]) + ")"
            print(ligne)

    afficher_liste()
    print()
    saisie = ""
    while not saisie:
        saisie = ui.demander("e5_question")
    cible = choisir_reseau(saisie, reseaux)
    if cible is None:
        print()
        ui.dire("e5_absent", ssid=saisie)
        afficher_liste()
        ui.dire("e5_conseils")
        raise Arret(SORTIE_RESEAU_ABSENT)
    ssid = cible["ssid"]
    ui.dire("e5_choisi", ssid=ssid)

    # 6. Mot de passe : saisie masquee, jamais affiche ni ecrit, efface apres usage
    ui.titre(6, "e6_titre")
    mot_de_passe = None
    for essai in range(3):
        premier = ui.secret("e6_question", ssid=ssid)
        if not premier:
            ui.dire("e6_vide")
            raise Arret(SORTIE_DONNEES)
        second = ui.secret("e6_confirmer")
        if premier == second:
            mot_de_passe = premier
            premier = second = None
            break
        premier = second = None
        ui.dire("e6_different")
    if mot_de_passe is None:
        ui.dire("e6_abandon")
        raise Arret(SORTIE_DONNEES)

    octets = bytearray(mot_de_passe.encode("utf-8"))
    mot_de_passe = None  # Python ne permet pas d'effacer la memoire : on lache la reference
    try:
        chiffre = chiffrer_pkcs1_v15(n, e, octets)
    except MotDePasseTropLong as exc:
        ui.dire("e6_trop_long", max=exc.maximum)
        raise Arret(SORTIE_CHIFFREMENT)
    finally:
        for i in range(len(octets)):
            octets[i] = 0
        del octets
    ui.dire("e6_chiffre")

    # 7. Envoi : nom, reseau, enregistrement
    ui.titre(7, "e7_titre")
    ui.dire("e7_renommage", nom=nom)
    try:
        appareil.post("/setup/set_eureka_info", {"name": nom})
        ui.dire("e7_renommage_ok")
    except ErreurAppareil as exc:
        ui.dire("e7_renommage_echec", detail=exc)

    charge = {
        "ssid": ssid,
        "wpa_auth": cible.get("wpa_auth", 0),
        "wpa_cipher": cible.get("wpa_cipher", 0),
        "enc_passwd": base64.b64encode(chiffre).decode("ascii"),
    }
    ui.dire("e7_envoi")
    try:
        appareil.post("/setup/connect_wifi", charge)
        appareil.post("/setup/save_wifi", {"keep_hotspot_until_connected": True})
    except ErreurAppareil as exc:
        ui.dire("e7_refus")
        ui.dire("e3_detail", detail=exc)
        raise Arret(SORTIE_REFUS)
    ui.dire("e7_ok")

    # 8. Fin
    ui.titre(8, "e8_titre")
    ui.dire("e8_fin", ssid=ssid, commande=_commande_relance(systeme))
    return SORTIE_OK


# ---------------------------------------------------------------------------
# Verification facultative apres coup (mDNS : annonces "Google Cast" du reseau local)
# ---------------------------------------------------------------------------
# Une Chromecast connectee s'annonce sur le reseau local par mDNS (service
# _googlecast._tcp). On pose la question une fois, depuis un port quelconque :
# chaque appareil repond alors directement a ce port (pas besoin d'ecouter le
# port 5353 ni de rejoindre le groupe de multidiffusion).

def question_mdns():
    """Question DNS (PTR) sur le service Google Cast, reponse demandee en direct (bit QU)."""
    corps = b"".join(bytes([len(e)]) + e.encode("ascii") for e in MDNS_SERVICE.split(".")) + b"\x00"
    # En-tete : identifiant 0, drapeaux 0, 1 question. Puis type PTR (12), classe IN + bit QU.
    return b"\x00\x00\x00\x00\x00\x01\x00\x00\x00\x00\x00\x00" + corps + b"\x00\x0c\x80\x01"


def _lire_nom_dns(donnees, pos):
    """Lit un nom DNS (pointeurs de compression compris) ; renvoie (nom, position suivante)."""
    etiquettes = []
    suite = None
    sauts = 0
    while True:
        if pos >= len(donnees):
            raise ValueError("nom tronque")
        longueur = donnees[pos]
        if longueur == 0:
            pos += 1
            break
        if longueur & 0xC0 == 0xC0:
            if pos + 1 >= len(donnees):
                raise ValueError("pointeur tronque")
            if suite is None:
                suite = pos + 2
            pos = ((longueur & 0x3F) << 8) | donnees[pos + 1]
            sauts += 1
            if sauts > 20:
                raise ValueError("pointeurs en boucle")
            continue
        if longueur & 0xC0:
            raise ValueError("etiquette invalide")
        pos += 1
        if pos + longueur > len(donnees):
            raise ValueError("etiquette tronquee")
        etiquettes.append(donnees[pos:pos + longueur].decode("utf-8", "replace"))
        pos += longueur
    return ".".join(etiquettes), (suite if suite is not None else pos)


def analyser_reponse_mdns(donnees):
    """
    Lit une reponse mDNS. Renvoie {"nom": ..., "modele": ...} si elle annonce un
    appareil Google Cast (champs "fn" et "md" de son enregistrement TXT), sinon None.
    """
    try:
        if len(donnees) < 12 or not donnees[2] & 0x80:
            return None  # trop court, ou une question et pas une reponse
        nb_questions = int.from_bytes(donnees[4:6], "big")
        nb_reponses = sum(int.from_bytes(donnees[i:i + 2], "big") for i in (6, 8, 10))
        pos = 12
        for _ in range(nb_questions):
            _nom, pos = _lire_nom_dns(donnees, pos)
            pos += 4
        cast = False
        champs = {}
        for _ in range(nb_reponses):
            nom, pos = _lire_nom_dns(donnees, pos)
            if pos + 10 > len(donnees):
                raise ValueError("enregistrement tronque")
            genre = int.from_bytes(donnees[pos:pos + 2], "big")
            debut = pos + 10
            fin = debut + int.from_bytes(donnees[pos + 8:pos + 10], "big")
            if fin > len(donnees):
                raise ValueError("donnees tronquees")
            pos = fin
            if "_googlecast._tcp" not in nom.lower():
                continue
            cast = True
            if genre == 16:  # TXT : suite de "cle=valeur" precedes de leur longueur
                p = debut
                while p < fin:
                    taille = donnees[p]
                    cle, egal, valeur = donnees[p + 1:p + 1 + taille].partition(b"=")
                    p += 1 + taille
                    if egal:
                        champs[cle.decode("ascii", "replace").lower()] = valeur.decode("utf-8", "replace")
        if not cast:
            return None
        return {"nom": champs.get("fn", "").strip(), "modele": champs.get("md", "").strip()}
    except (ValueError, IndexError):
        return None


def chercher_mdns(attente, cible=None):
    """Pose la question et renvoie les appareils Google Cast qui repondent : (ip, nom, modele)."""
    message = question_mdns()
    trouves = []
    prise = socket.socket(socket.AF_INET, socket.SOCK_DGRAM, socket.IPPROTO_UDP)
    try:
        try:
            prise.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 255)
        except OSError:
            pass
        prise.settimeout(0.5)
        destination = cible or MDNS_GROUPE
        prise.sendto(message, destination)
        fin = time.monotonic() + attente
        envoye_deux_fois = False
        while time.monotonic() < fin:
            if not envoye_deux_fois and time.monotonic() > fin - attente / 2.0:
                prise.sendto(message, destination)  # UDP : un second envoi au cas ou
                envoye_deux_fois = True
            try:
                donnees, source = prise.recvfrom(65507)
            except socket.timeout:
                continue
            appareil = analyser_reponse_mdns(donnees)
            if appareil is None:
                continue
            fiche = (source[0], appareil["nom"], appareil["modele"])
            if fiche not in trouves:
                trouves.append(fiche)
    finally:
        prise.close()
    return trouves


def lire_nom_appareil(hote, port=None):
    """Lit le nom de l'appareil (http://hote:8008/setup/eureka_info) ; None si ce n'en est pas un."""
    ouvreur = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    url = "http://%s:%d/setup/eureka_info" % (hote, port or PORT_HTTP_APPAREIL)
    try:
        with ouvreur.open(url, timeout=4) as reponse:
            info = json.loads(reponse.read().decode("utf-8", "replace"))
    except (urllib.error.URLError, OSError, ValueError, http.client.HTTPException):
        return None
    if isinstance(info, dict) and isinstance(info.get("name"), str):
        return info["name"]  # seul le nom est garde ; jamais le nom du reseau
    return None


def est_chromecast(modele):
    """Vrai pour les modeles "Chromecast", "Chromecast Ultra", "Chromecast Audio"..."""
    return modele.strip().lower().startswith("chromecast")


def verifier(ui, args):
    print(ui.t("v_titre"))
    ui.dire("v_recherche", s=_secondes(args.attente))
    cible = None
    if args.mdns_cible:
        hote, _, port = args.mdns_cible.rpartition(":")
        cible = (hote, int(port))
    try:
        appareils = chercher_mdns(args.attente, cible)
    except OSError as exc:
        ui.dire("v_erreur", detail=_resume_erreur(exc))
        ui.dire("v_aucun")
        return SORTIE_NON_TROUVE
    chromecasts = []
    autres = []
    for ip, nom, modele in appareils:
        if not nom:
            nom = lire_nom_appareil(ip) or "?"  # annonce sans nom : on le demande a l'appareil
        fiche = (ip, nom, modele or "?")
        if est_chromecast(modele):
            if fiche not in chromecasts:
                chromecasts.append(fiche)
        elif fiche not in autres:
            autres.append(fiche)
    for ip, nom, modele in chromecasts:
        ui.dire("v_trouve", nom=nom, modele=modele, ip=ip)
    if autres:
        ui.dire("v_autres")
        for _ip, nom, modele in autres:
            print("  - %s (%s)" % (nom, modele))
    if chromecasts:
        return SORTIE_OK
    ui.dire("v_aucun_mais_autres" if autres else "v_aucun")
    return SORTIE_NON_TROUVE


# ---------------------------------------------------------------------------
# Point d'entree
# ---------------------------------------------------------------------------

def lire_arguments(argv):
    p = argparse.ArgumentParser(
        description="Chromecast 1re generation : configuration du Wi-Fi / 1st gen Chromecast Wi-Fi setup",
    )
    p.add_argument("--lang", choices=("fr", "en"), help="fr ou en (par defaut : langue du systeme)")
    p.add_argument("--host", default=HOTE_DEFAUT, help="adresse de l'appareil (defaut %(default)s)")
    p.add_argument("--port", type=int, default=PORT_DEFAUT, help="port HTTPS (defaut %(default)s)")
    p.add_argument("--verifier", action="store_true",
                   help="chercher la Chromecast sur le reseau local apres la configuration")
    p.add_argument("--attente", type=float, default=5.0,
                   help="--verifier : secondes d'attente des reponses (defaut %(default)s)")
    # Reglages reserves aux essais automatiques :
    p.add_argument("--delai-scan", type=float, default=DELAI_SCAN, help=argparse.SUPPRESS)
    p.add_argument("--mdns-cible", default=None, help=argparse.SUPPRESS)
    return p.parse_args(argv)


def main(argv=None, lire=input, lire_secret=getpass.getpass, dormir=time.sleep, systeme=None):
    """Lance le script ; renvoie le code de sortie (rien ne se passe au simple import)."""
    preparer_console()
    args = lire_arguments(argv)
    langue = args.lang or detecter_langue()
    ui = Interface(langue, lire, lire_secret)
    if systeme is None:
        systeme = platform.system()
    try:
        if args.verifier:
            return verifier(ui, args)
        return configurer(ui, args, dormir, systeme)
    except Arret as arret:
        return arret.code
    except KeyboardInterrupt:
        print()
        ui.dire("interrompu")
        return SORTIE_INTERROMPU
    except EOFError:
        print()
        ui.dire("saisie_fermee")
        return SORTIE_INTERROMPU


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        # Ctrl+C pendant le demarrage ou l'arret : pas de trace Python.
        sys.exit(SORTIE_INTERROMPU)
