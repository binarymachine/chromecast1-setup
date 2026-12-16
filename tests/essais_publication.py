# -*- coding: utf-8 -*-
"""
Controles avant publication du dossier.

Le nom du Wi-Fi ecrit dans l'ancien script ne doit apparaitre nulle part ici.
Il est lu dans l'ancien script au moment du controle et n'est JAMAIS affiche :
seul un nombre d'occurrences sort. Chemin de l'ancien script : variable
ORIGINAL_CHROMECAST (controle saute si le fichier n'existe pas).
"""

import ast
import importlib.util
import os
import py_compile
import re
import sys
import sysconfig
import unittest

import commun

MOTIF_POINT_ACCES = re.compile(rb"chromecast[ _-]?\d{4}", re.IGNORECASE)
# Chemins personnels (dossier d'un compte sur Mac, Linux ou Windows) : jamais dans le depot.
MOTIF_CHEMIN_PERSONNEL = re.compile(rb"/Users/[A-Za-z0-9._-]+|/home/[A-Za-z0-9._-]+|[A-Za-z]:\\Users\\[A-Za-z0-9._-]+")
# Dossiers qui ne font pas partie de ce qui est publie.
# "Vid\u00e9o" : dossier de travail local (video et post), ecarte par .gitignore, jamais publie.
DOSSIERS_IGNORES = {"__pycache__", ".git", "build", "Vid\u00e9o"}
LOCAUX = {"chromecast1_setup", "commun", "fausse_chromecast",
          "essais_script", "essais_verifier", "essais_bout_en_bout", "essais_publication"}
# Caracteres non ASCII permis dans le script (francais seulement, pas de fleche ni d'emoji).
PERMIS = set("éèêëàâäîïôöùûüçÉÈÊËÀÂÎÏÔÙÛÇ«»")


def fichiers_du_dossier():
    for racine, dossiers, fichiers in os.walk(commun.PROJET):
        dossiers[:] = [d for d in dossiers if d not in DOSSIERS_IGNORES]
        for nom in fichiers:
            yield os.path.join(racine, nom)


def fichiers_python():
    return [f for f in fichiers_du_dossier() if f.endswith(".py")]


def nom_wifi_de_l_original():
    chemin = os.environ.get("ORIGINAL_CHROMECAST", "")
    if not chemin or not os.path.isfile(chemin):
        return None
    with open(chemin, "r", encoding="utf-8") as f:
        m = re.search(r'^SSID_DEFAUT\s*=\s*"([^"]+)"', f.read(), re.MULTILINE)
    return m.group(1) if m else None


def compter(octets_cherches, insensible=True):
    total = 0
    motif = re.compile(re.escape(octets_cherches), re.IGNORECASE if insensible else 0)
    for chemin in fichiers_du_dossier():
        with open(chemin, "rb") as f:
            total += len(motif.findall(f.read()))
    return total


def est_standard(module):
    if module in sys.builtin_module_names:
        return True
    spec = importlib.util.find_spec(module)
    if spec is None:
        return False
    origine = spec.origin or ""
    if origine in ("built-in", "frozen"):
        return True
    stdlib = os.path.realpath(sysconfig.get_paths()["stdlib"])
    origine = os.path.realpath(origine)
    return origine.startswith(stdlib + os.sep) and "site-packages" not in origine


class EssaisPublication(unittest.TestCase):
    def test_nom_du_wifi_de_l_original_absent(self):
        nom = nom_wifi_de_l_original()
        if nom is None:
            self.skipTest("ancien script introuvable (variable ORIGINAL_CHROMECAST)")
        n = compter(nom.encode("utf-8"))
        # Controle positif : la recherche trouve bien le nom dans l'ancien script.
        with open(os.environ["ORIGINAL_CHROMECAST"], "rb") as f:
            temoin = len(re.findall(re.escape(nom.encode("utf-8")), f.read(), re.IGNORECASE))
        nom = None
        print("  temoin (ancien script) : %d" % temoin)
        self.assertGreater(temoin, 0, "controle sans effet : nom introuvable dans l'ancien script")
        print("  occurrences du nom du Wi-Fi de l'ancien script : %d" % n)
        self.assertEqual(n, 0, "%d occurrence(s) du nom du Wi-Fi de l'ancien script" % n)

    def test_nom_de_point_d_acces_absent(self):
        n = 0
        for chemin in fichiers_du_dossier():
            with open(chemin, "rb") as f:
                n += len(MOTIF_POINT_ACCES.findall(f.read()))
        print("  occurrences de « Chromecast » suivi de 4 chiffres : %d" % n)
        chemin = os.environ.get("ORIGINAL_CHROMECAST", "")
        if os.path.isfile(chemin):
            with open(chemin, "rb") as f:
                temoin = len(MOTIF_POINT_ACCES.findall(f.read()))
            print("  temoin (ancien script) : %d" % temoin)
            self.assertGreater(temoin, 0, "controle sans effet : motif introuvable dans l'ancien script")
        self.assertEqual(n, 0, "%d occurrence(s) de Chromecast suivi de 4 chiffres" % n)

    def test_aucune_cle_privee_ni_certificat(self):
        for chemin in fichiers_du_dossier():
            self.assertFalse(chemin.endswith((".pem", ".key", ".crt", ".der", ".p12", ".p8", ".jks", ".keystore")), chemin)
            with open(chemin, "rb") as f:
                trouve = (b"PRIVATE " + b"KEY-----") in f.read()
            self.assertFalse(trouve, "cle privee dans " + chemin)

    def test_aucun_chemin_personnel(self):
        trouves = []
        for chemin in fichiers_du_dossier():
            with open(chemin, "rb") as f:
                if MOTIF_CHEMIN_PERSONNEL.search(f.read()):
                    trouves.append(os.path.relpath(chemin, commun.PROJET))
        self.assertEqual(trouves, [], "chemin d'un dossier personnel dans : %s" % ", ".join(trouves))

    def test_compilation(self):
        cible = os.path.join(commun.dossier_essais(), "compilation.pyc")
        for chemin in fichiers_python():
            py_compile.compile(chemin, cfile=cible, doraise=True)

    def test_syntaxe_python_3_8(self):
        for chemin in fichiers_python():
            with open(chemin, "r", encoding="utf-8") as f:
                ast.parse(f.read(), filename=chemin, feature_version=(3, 8))

    def test_bibliotheque_standard_seulement(self):
        for chemin in fichiers_python():
            with open(chemin, "r", encoding="utf-8") as f:
                arbre = ast.parse(f.read())
            for noeud in ast.walk(arbre):
                if isinstance(noeud, ast.Import):
                    modules = [a.name.split(".")[0] for a in noeud.names]
                elif isinstance(noeud, ast.ImportFrom) and noeud.level == 0:
                    modules = [noeud.module.split(".")[0]]
                else:
                    continue
                for module in modules:
                    if module in LOCAUX:
                        continue
                    self.assertTrue(est_standard(module), "%s : %s hors bibliotheque standard"
                                    % (os.path.basename(chemin), module))

    def test_caracteres_du_script(self):
        with open(commun.SCRIPT, "r", encoding="utf-8") as f:
            texte = f.read()
        autres = sorted(set(c for c in texte if ord(c) > 127 and c not in PERMIS))
        self.assertEqual(autres, [], "caracteres non prevus : %r" % autres)

    def test_aucune_valeur_par_defaut_pour_le_reseau(self):
        with open(commun.SCRIPT, "r", encoding="utf-8") as f:
            texte = f.read()
        self.assertNotIn("SSID_DEFAUT", texte)
        self.assertNotIn("networksetup", texte)
        self.assertNotIn("MonWifi", texte)

    def test_pas_de_cache_python_dans_le_dossier(self):
        for racine, dossiers, _ in os.walk(commun.PROJET):
            self.assertNotIn("__pycache__", dossiers, racine)


if __name__ == "__main__":
    unittest.main()
