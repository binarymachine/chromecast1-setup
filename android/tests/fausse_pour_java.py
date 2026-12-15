# -*- coding: utf-8 -*-
"""
Lance la fausse Chromecast des essais (../../tests/fausse_chromecast.py, reprise telle quelle)
pour les essais de l'application Android.

Deux usages (toujours avec python3 -B, pour ne laisser aucun cache dans le dossier) :

1. Pilote par les essais Java (android/tests.sh) :
       python3 -B fausse_pour_java.py DOSSIER_TEMPORAIRE
   Une commande JSON par ligne sur l'entree standard, une reponse JSON par ligne en sortie :
       {"cmd": "demarrer", "bits": 2048, "forme": "pkcs1", "attendu": "...", "tls_ancien": false,
        "avec_cle": true, "enveloppe": null, "nom": "..."}   -> {"id": 0, "port": 12345}
       {"cmd": "etat", "id": 0}                             -> ce que la fausse Chromecast a recu
       {"cmd": "arreter"}                                   -> tout s'arrete

2. Serveur pour l'emulateur (l'ordinateur est joignable a l'adresse 10.0.2.2 depuis l'emulateur) :
       python3 -B fausse_pour_java.py DOSSIER_TEMPORAIRE --serveur [--tls-ancien]
   Le mot de passe attendu est lu dans DOSSIER_TEMPORAIRE/attendu.txt ; le port est ecrit dans
   DOSSIER_TEMPORAIRE/port.txt et l'etat dans DOSSIER_TEMPORAIRE/etat.json (le mot de passe lui-meme
   n'y figure jamais : seulement s'il etait le bon). Arret : creer DOSSIER_TEMPORAIRE/arreter.

Les cles et certificats d'essai sont crees dans DOSSIER_TEMPORAIRE (jamais dans le projet).
"""

import json
import os
import sys
import time

sys.dont_write_bytecode = True
ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(ICI)), "tests"))

import fausse_chromecast as fc  # noqa: E402


def etat(fausse):
    return {
        "chemins": [list(c) for c in fausse.chemins],
        "renomme": fausse.renomme,
        "connect": fausse.connect,
        "mdp_ok": fausse.mdp_ok,
        "taille_chiffre": fausse.taille_chiffre,
        "save": fausse.save,
        "versions_tls": sorted(v for v in fausse.versions_tls if v),
    }


def repondre(objet):
    sys.stdout.write(json.dumps(objet) + "\n")
    sys.stdout.flush()


def pilote(dossier):
    materiel = fc.Materiel(os.path.join(dossier, "cles"))
    fausses = []
    repondre({"pret": True})
    try:
        for ligne in sys.stdin:
            ligne = ligne.strip()
            if not ligne:
                continue
            cmd = json.loads(ligne)
            if cmd["cmd"] == "demarrer":
                fausse = fc.FausseChromecast(
                    materiel,
                    bits=cmd.get("bits", 2048),
                    forme=cmd.get("forme", "pkcs1"),
                    attendu=cmd.get("attendu", "").encode("utf-8"),
                    avec_cle=cmd.get("avec_cle", True),
                    tls_ancien=cmd.get("tls_ancien", False),
                    enveloppe=cmd.get("enveloppe"),
                    nom=cmd.get("nom", "Chromecast-essai"),
                )
                port = fausse.demarrer()
                fausses.append(fausse)
                repondre({"id": len(fausses) - 1, "port": port})
            elif cmd["cmd"] == "etat":
                repondre(etat(fausses[cmd["id"]]))
            elif cmd["cmd"] == "arreter":
                repondre({"fini": True})
                break
            else:
                repondre({"erreur": "commande inconnue"})
    finally:
        for fausse in fausses:
            fausse.arreter()


def serveur(dossier, tls_ancien):
    with open(os.path.join(dossier, "attendu.txt"), "r", encoding="utf-8") as f:
        attendu = f.read().rstrip("\n").encode("utf-8")
    materiel = fc.Materiel(os.path.join(dossier, "cles"))
    fausse = fc.FausseChromecast(materiel, bits=2048, forme="spki", attendu=attendu,
                                 tls_ancien=tls_ancien, nom="Chromecast-essai")
    port = fausse.demarrer()
    with open(os.path.join(dossier, "port.txt"), "w") as f:
        f.write("%d\n" % port)
    print("fausse Chromecast sur 127.0.0.1:%d (10.0.2.2:%d depuis l'emulateur)" % (port, port))
    sys.stdout.flush()
    arret = os.path.join(dossier, "arreter")
    try:
        while not os.path.exists(arret):
            with open(os.path.join(dossier, "etat.json.tmp"), "w") as f:
                json.dump(etat(fausse), f)
            os.replace(os.path.join(dossier, "etat.json.tmp"), os.path.join(dossier, "etat.json"))
            time.sleep(0.5)
    finally:
        fausse.arreter()


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    dossier = sys.argv[1]
    os.makedirs(dossier, exist_ok=True)
    if "--serveur" in sys.argv[2:]:
        serveur(dossier, "--tls-ancien" in sys.argv[2:])
    else:
        pilote(dossier)
    return 0


if __name__ == "__main__":
    sys.exit(main())
