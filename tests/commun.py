# -*- coding: utf-8 -*-
"""Outils communs aux essais."""

import contextlib
import io
import os
import sys

ICI = os.path.dirname(os.path.abspath(__file__))
PROJET = os.path.dirname(ICI)
SCRIPT = os.path.join(PROJET, "chromecast1_setup.py")
if PROJET not in sys.path:
    sys.path.insert(0, PROJET)
if ICI not in sys.path:
    sys.path.insert(0, ICI)

import chromecast1_setup as cc  # noqa: E402
import fausse_chromecast as fc  # noqa: E402

# Mots de passe inventes pour les essais (aucun n'est reel).
MDP_ACCENTS = "Été à Noël : ça coûte 5 € ! \"#$%&'()*+,-./;<=>?@[\\]^_`{|}~ ok"
MDP_63 = "Essai-63-caracteres-AbCdEfGhIjKlMnOpQrStUvWxYz-0123456789-xyz!?"
MDP_SIMPLE = "motdepasse-invente-42"
TOUS_LES_MDP = (MDP_ACCENTS, MDP_63, MDP_SIMPLE)
assert len(MDP_63) == 63

_MATERIEL = None


def dossier_essais():
    dossier = os.environ.get("ESSAIS_TMP")
    if not dossier:
        raise RuntimeError("ESSAIS_TMP non defini : lance les essais par tests/tester.sh")
    return os.path.join(dossier, "essais")


def materiel():
    global _MATERIEL
    if _MATERIEL is None:
        _MATERIEL = fc.Materiel(os.path.join(dossier_essais(), "cles"))
    return _MATERIEL


def lancer(args, reponses, secrets=(), systeme="Darwin"):
    """Lance main() dans ce processus avec des saisies preparees ; renvoie (code, texte)."""
    reponses = list(reponses)
    secrets = list(secrets)
    sortie = io.StringIO()

    def lire(question):
        sortie.write(question)
        if not reponses:
            raise EOFError
        valeur = reponses.pop(0)
        if isinstance(valeur, BaseException):
            raise valeur
        sortie.write(valeur + "\n")
        return valeur

    def lire_secret(question):
        sortie.write(question + "\n")
        if not secrets:
            raise EOFError
        valeur = secrets.pop(0)
        if isinstance(valeur, BaseException):
            raise valeur
        return valeur

    with contextlib.redirect_stdout(sortie), contextlib.redirect_stderr(sortie):
        code = cc.main(list(args), lire=lire, lire_secret=lire_secret,
                       dormir=lambda s: None, systeme=systeme)
    return code, sortie.getvalue()


def port_ferme():
    import socket
    s = socket.socket()
    s.bind(("127.0.0.1", 0))
    port = s.getsockname()[1]
    s.close()
    return port
