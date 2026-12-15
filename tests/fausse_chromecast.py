# -*- coding: utf-8 -*-
"""
Fausse Chromecast pour les essais (bibliotheque standard + commande openssl).

- serveur HTTPS local (127.0.0.1, port libre) avec un certificat autosigne ;
- sert les six routes /setup/... utilisees par chromecast1_setup.py ;
- dechiffre "enc_passwd" avec SA cle privee par la commande openssl
  (verification independante du chiffrement du script) et note seulement
  si le mot de passe recu est le bon (jamais le mot de passe lui-meme).

Aussi : de fausses annonces mDNS "Google Cast" (UDP sur 127.0.0.1) et un faux
eureka_info en HTTP simple, pour l'option --verifier.

Les cles et certificats sont crees dans un dossier temporaire donne par
la variable ESSAIS_TMP (jamais dans le dossier du projet).
"""

import base64
import http.server
import json
import os
import socket
import ssl
import struct
import subprocess
import threading

NOM_RESEAU_CACHE = "ReseauSecretEssai"   # ne doit jamais etre affiche par le script
ADRESSE_CACHEE = "10.99.98.97"           # idem

RESEAUX_ESSAI = [
    {"ssid": "MonWifi", "wpa_auth": 7, "wpa_cipher": 4, "signal_level": -48},
    {"ssid": "Voisin 2.4", "wpa_auth": 5, "wpa_cipher": 3, "signal_level": -81},
    {"ssid": "MonWifi", "wpa_auth": 7, "wpa_cipher": 4, "signal_level": -70},
    {"ssid": "", "wpa_auth": 7, "wpa_cipher": 4, "signal_level": -60},
    {"ssid": "Café l'Étoile", "wpa_auth": 7, "wpa_cipher": 4, "signal_level": -75},
]


def _openssl(*args, entree=None):
    r = subprocess.run(["openssl"] + list(args), input=entree,
                       stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if r.returncode != 0:
        raise RuntimeError("openssl %s : %s" % (args[0], r.stderr.decode("utf-8", "replace")[:300]))
    return r.stdout


class Materiel:
    """Cles RSA (512, 1024, 2048 bits) et certificat TLS, crees par openssl."""

    def __init__(self, dossier):
        os.makedirs(dossier, exist_ok=True)
        self.dossier = dossier
        self.cert = os.path.join(dossier, "tls.crt")
        self.cle_tls = os.path.join(dossier, "tls.key")
        _openssl("req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", self.cle_tls,
                 "-out", self.cert, "-days", "2", "-subj", "/CN=fausse-chromecast")
        self.cles = {}
        for bits in (512, 1024, 2048):
            privee = os.path.join(dossier, "rsa%d.pem" % bits)
            _openssl("genrsa", "-out", privee, str(bits))
            spki = _openssl("rsa", "-in", privee, "-pubout", "-outform", "DER")
            pkcs1 = _openssl("rsa", "-in", privee, "-RSAPublicKey_out", "-outform", "DER")
            module = _openssl("rsa", "-in", privee, "-noout", "-modulus").decode().strip()
            self.cles[bits] = {
                "privee": privee,
                "spki": base64.b64encode(spki).decode("ascii"),
                "pkcs1": base64.b64encode(pkcs1).decode("ascii"),
                "n": int(module.split("=", 1)[1], 16),
            }

    def dechiffrer(self, bits, chiffre, brut=False):
        args = ["rsautl", "-decrypt", "-inkey", self.cles[bits]["privee"]]
        if brut:
            args.append("-raw")
        return _openssl(*args, entree=chiffre)


class FausseChromecast:
    def __init__(self, materiel, bits=2048, forme="pkcs1", attendu=b"", avec_cle=True,
                 tls_ancien=False, enveloppe=None, reseaux=None, nom="Chromecast-essai"):
        self.materiel = materiel
        self.bits = bits
        self.forme = forme
        self.attendu = attendu
        self.avec_cle = avec_cle
        self.tls_ancien = tls_ancien
        self.enveloppe = enveloppe
        self.reseaux = RESEAUX_ESSAI if reseaux is None else reseaux
        self.nom = nom
        self.chemins = []
        self.renomme = None
        self.connect = None      # charge recue sans enc_passwd
        self.mdp_ok = None       # True / False une fois connect_wifi recu
        self.taille_chiffre = None
        self.save = None
        self.versions_tls = set()
        self._serveur = None

    def eureka_info(self):
        info = {
            "name": self.nom,
            "build_version": "1.36.159268",
            "cast_build_revision": "1.36.159268",
            "ssid": NOM_RESEAU_CACHE,
            "ip_address": ADRESSE_CACHEE,
            "mac_address": "00:11:22:33:44:55",
            "setup_state": 11,
        }
        if self.avec_cle:
            info["public_key"] = self.materiel.cles[self.bits][self.forme]
        return info

    def _gestionnaire(self):
        fausse = self

        class Gestionnaire(http.server.BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass

            def _repondre(self, code, objet=None):
                corps = b"" if objet is None else json.dumps(objet).encode("utf-8")
                self.send_response(code)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(corps)))
                self.end_headers()
                self.wfile.write(corps)

            def _noter_tls(self):
                try:
                    fausse.versions_tls.add(self.connection.version())
                except Exception:
                    pass

            def do_GET(self):
                self._noter_tls()
                fausse.chemins.append(("GET", self.path))
                if self.path == "/setup/eureka_info":
                    self._repondre(200, fausse.eureka_info())
                elif self.path == "/setup/scan_results":
                    liste = fausse.reseaux
                    if fausse.enveloppe:
                        liste = {fausse.enveloppe: liste}
                    self._repondre(200, liste)
                else:
                    self._repondre(404)

            def do_POST(self):
                self._noter_tls()
                fausse.chemins.append(("POST", self.path))
                taille = int(self.headers.get("Content-Length") or 0)
                try:
                    corps = json.loads(self.rfile.read(taille).decode("utf-8") or "null")
                except ValueError:
                    self._repondre(400)
                    return
                if self.path == "/setup/set_eureka_info":
                    fausse.renomme = corps.get("name")
                    self._repondre(200)
                elif self.path == "/setup/scan_wifi":
                    self._repondre(200)
                elif self.path == "/setup/connect_wifi":
                    chiffre = base64.b64decode(corps.get("enc_passwd", ""))
                    fausse.taille_chiffre = len(chiffre)
                    try:
                        clair = fausse.materiel.dechiffrer(fausse.bits, chiffre)
                        fausse.mdp_ok = (clair == fausse.attendu)
                    except RuntimeError:
                        fausse.mdp_ok = False
                    fausse.connect = {k: v for k, v in corps.items() if k != "enc_passwd"}
                    self._repondre(200)
                elif self.path == "/setup/save_wifi":
                    fausse.save = corps
                    self._repondre(200)
                else:
                    self._repondre(404)

        return Gestionnaire

    def demarrer(self):
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(self.materiel.cert, self.materiel.cle_tls)
        if self.tls_ancien:
            ctx.minimum_version = ssl.TLSVersion.TLSv1
            ctx.maximum_version = ssl.TLSVersion.TLSv1
        serveur = http.server.ThreadingHTTPServer(("127.0.0.1", 0), self._gestionnaire())
        serveur.socket = ctx.wrap_socket(serveur.socket, server_side=True)
        serveur.daemon_threads = True
        self._serveur = serveur
        threading.Thread(target=serveur.serve_forever, kwargs={"poll_interval": 0.1},
                         daemon=True).start()
        return serveur.server_address[1]

    def arreter(self):
        if self._serveur is not None:
            self._serveur.shutdown()
            self._serveur.server_close()
            self._serveur = None


def _nom_dns(nom):
    return b"".join(bytes([len(e)]) + e for e in nom.encode("utf-8").split(b".")) + b"\x00"


def reponse_mdns(nom, modele, instance="Essai-0000", service="_googlecast._tcp.local",
                 compression=True):
    """
    Fabrique une reponse mDNS comme celle d'un appareil Google Cast : PTR, TXT, SRV et A.
    nom=None : pas de champ "fn" ; modele=None : pas de champ "md".
    """
    def enregistrement(nom_octets, genre, donnees):
        return nom_octets + struct.pack(">HHIH", genre, 1, 120, len(donnees)) + donnees

    question = _nom_dns(service) + struct.pack(">HH", 12, 1)      # commence a l'octet 12
    nom_service = b"\xc0\x0c" if compression else _nom_dns(service)
    etiquette = instance.encode("utf-8")
    nom_instance = bytes([len(etiquette)]) + etiquette + nom_service
    champs = [b"id=00000000000000000000000000000000"]
    if modele is not None:
        champs.append(b"md=" + modele.encode("utf-8"))
    if nom is not None:
        champs.append(b"fn=" + nom.encode("utf-8"))
    champs.append(b"rs=")
    txt = b"".join(bytes([len(c)]) + c for c in champs)
    hote = _nom_dns("essai.local")
    corps = (enregistrement(nom_service, 12, nom_instance)
             + enregistrement(nom_instance, 16, txt)
             + enregistrement(nom_instance, 33, struct.pack(">HHH", 0, 0, 8009) + hote)
             + enregistrement(hote, 1, socket.inet_aton("127.0.0.1")))
    return struct.pack(">HHHHHH", 0, 0x8400, 1, 1, 0, 3) + question + corps


class FauxReseauLocal:
    """Fausses annonces mDNS (UDP) + faux eureka_info HTTP, tout sur 127.0.0.1."""

    def __init__(self, appareils=(("Salon essai", "Chromecast"),), repondre=True, nom_http="Salon essai"):
        self.appareils = list(appareils)   # (nom, modele) ; None = champ absent de l'annonce
        self.repondre = repondre
        self.nom_http = nom_http
        self.recus = 0
        self.port_http = None
        self._http = None
        self._udp = None
        self._fin = threading.Event()

    def demarrer(self):
        fausse = self

        class Gestionnaire(http.server.BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass

            def do_GET(self):
                if self.path.startswith("/setup/eureka_info"):
                    corps = json.dumps({"name": fausse.nom_http, "ssid": NOM_RESEAU_CACHE,
                                        "ip_address": ADRESSE_CACHEE}).encode("utf-8")
                    self.send_response(200)
                    self.send_header("Content-Length", str(len(corps)))
                    self.end_headers()
                    self.wfile.write(corps)
                else:
                    self.send_response(404)
                    self.end_headers()

        self._http = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Gestionnaire)
        self._http.daemon_threads = True
        threading.Thread(target=self._http.serve_forever, kwargs={"poll_interval": 0.1},
                         daemon=True).start()
        self.port_http = self._http.server_address[1]

        self._udp = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self._udp.bind(("127.0.0.1", 0))
        self._udp.settimeout(0.2)
        reponses = [reponse_mdns(nom, modele, instance="Essai-%04d" % i)
                    for i, (nom, modele) in enumerate(self.appareils)]

        def boucle():
            while not self._fin.is_set():
                try:
                    donnees, source = self._udp.recvfrom(4096)
                except socket.timeout:
                    continue
                except OSError:
                    break
                if b"\x0b_googlecast\x04_tcp\x05local" in donnees:
                    self.recus += 1
                    if self.repondre:
                        for reponse in reponses:
                            self._udp.sendto(reponse, source)

        threading.Thread(target=boucle, daemon=True).start()
        return self._udp.getsockname()[1]

    def arreter(self):
        self._fin.set()
        if self._http is not None:
            self._http.shutdown()
            self._http.server_close()
        if self._udp is not None:
            self._udp.close()
