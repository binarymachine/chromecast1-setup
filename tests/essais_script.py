# -*- coding: utf-8 -*-
"""Essais du deroule complet contre la fausse Chromecast (dans ce processus)."""

import base64
import os
import subprocess
import sys
import unittest

import commun
from commun import cc, fc, lancer, MDP_ACCENTS, MDP_63, MDP_SIMPLE, TOUS_LES_MDP


class BaseFausse(unittest.TestCase):
    def demarrer(self, **options):
        self.fausse = fc.FausseChromecast(commun.materiel(), **options)
        self.port = self.fausse.demarrer()
        self.addCleanup(self.fausse.arreter)
        return ["--host", "127.0.0.1", "--port", str(self.port)]

    def verifier_discretion(self, texte):
        for mdp in TOUS_LES_MDP:
            self.assertNotIn(mdp, texte, "un mot de passe d'essai apparait dans la sortie")
            self.assertNotIn(mdp[:12], texte, "un debut de mot de passe apparait dans la sortie")
        self.assertNotIn(fc.NOM_RESEAU_CACHE, texte, "nom de reseau de eureka_info affiche")
        self.assertNotIn(fc.ADRESSE_CACHEE, texte, "adresse de eureka_info affichee")
        self.assertNotIn("Traceback", texte)

    def reussite(self, args, reponses, mdp, systeme="Darwin"):
        code, texte = lancer(args, reponses, [mdp, mdp], systeme=systeme)
        self.verifier_discretion(texte)
        self.assertEqual(code, 0, texte[-800:])
        self.assertTrue(self.fausse.mdp_ok, "mot de passe dechiffre par openssl different")
        self.assertEqual(self.fausse.save, {"keep_hotspot_until_connected": True})
        return texte


class EssaisConfiguration(BaseFausse):
    def test_pkcs1_1024_par_numero_mdp_accents(self):
        args = self.demarrer(bits=1024, forme="pkcs1", attendu=MDP_ACCENTS.encode("utf-8"))
        texte = self.reussite(args + ["--lang", "fr"], ["o", "", "Salon", "1"], MDP_ACCENTS)
        self.assertEqual(self.fausse.taille_chiffre, 128)
        self.assertEqual(self.fausse.connect, {"ssid": "MonWifi", "wpa_auth": 7, "wpa_cipher": 4})
        self.assertEqual(self.fausse.renomme, "Salon")
        self.assertIn("Nom actuel : Chromecast-essai", texte)
        self.assertIn("1.36.159268", texte)
        self.assertIn("2,4 GHz", texte)
        self.assertIn("ÉTAPE 8", texte)

    def test_spki_2048_par_nom_mdp_63(self):
        args = self.demarrer(bits=2048, forme="spki", attendu=MDP_63.encode("utf-8"))
        self.reussite(args + ["--lang", "fr"], ["o", "", "Chambre", "Café l'Étoile"], MDP_63)
        self.assertEqual(self.fausse.taille_chiffre, 256)
        self.assertEqual(self.fausse.connect["ssid"], "Café l'Étoile")

    def test_pkcs1_2048_par_nom(self):
        args = self.demarrer(bits=2048, forme="pkcs1", attendu=MDP_SIMPLE.encode("utf-8"))
        self.reussite(args + ["--lang", "fr"], ["o", "", "", "Voisin 2.4"], MDP_SIMPLE)
        self.assertEqual(self.fausse.connect, {"ssid": "Voisin 2.4", "wpa_auth": 5, "wpa_cipher": 3})
        self.assertEqual(self.fausse.renomme, "Chromecast-essai", "nom par defaut = nom actuel")

    def test_spki_1024_par_numero_mdp_accents(self):
        args = self.demarrer(bits=1024, forme="spki", attendu=MDP_ACCENTS.encode("utf-8"))
        self.reussite(args + ["--lang", "fr"], ["o", "", "Salon", "3"], MDP_ACCENTS)
        self.assertEqual(self.fausse.connect["ssid"], "Café l'Étoile")

    def test_liste_sans_doublon_ni_reseau_cache(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"))
        texte = self.reussite(args + ["--lang", "fr"], ["o", "", "", "1"], MDP_SIMPLE)
        liste = texte.split("Réseaux vus par la Chromecast", 1)[1].split("Numéro ou nom", 1)[0]
        self.assertEqual(liste.count("MonWifi"), 1)
        self.assertIn(" 3. Café l'Étoile", liste)
        self.assertNotIn(" 4.", liste)

    def test_resultats_dans_un_objet(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"), enveloppe="wifi_networks")
        self.reussite(args + ["--lang", "fr"], ["o", "", "", "2"], MDP_SIMPLE)
        self.assertEqual(self.fausse.connect["ssid"], "Voisin 2.4")

    def test_reseau_absent(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"))
        code, texte = lancer(args + ["--lang", "fr"], ["o", "", "", "AutreWifi"], [MDP_SIMPLE] * 2)
        self.verifier_discretion(texte)
        self.assertEqual(code, cc.SORTIE_RESEAU_ABSENT)
        self.assertIn("« AutreWifi » n'est pas dans la liste", texte)
        apres = texte.split("n'est pas dans la liste", 1)[1]
        self.assertIn("MonWifi", apres)
        self.assertIn("Voisin 2.4", apres)
        self.assertNotIn(("POST", "/setup/connect_wifi"), self.fausse.chemins)
        self.assertIsNone(self.fausse.renomme)

    def test_numero_hors_liste(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"))
        code, texte = lancer(args + ["--lang", "fr"], ["o", "", "", "9"], [MDP_SIMPLE] * 2)
        self.assertEqual(code, cc.SORTIE_RESEAU_ABSENT)

    def test_appareil_injoignable(self):
        args = ["--host", "127.0.0.1", "--port", str(commun.port_ferme()), "--lang", "fr"]
        code, texte = lancer(args, ["o", ""], [])
        self.assertEqual(code, cc.SORTIE_INJOIGNABLE)
        self.assertIn("essai 4 sur 4", texte)
        self.assertIn("L'appareil ne répond pas.", texte)
        self.assertIn("ChromecastXXXX", texte)
        self.assertNotIn("Traceback", texte)

    def test_reponse_sans_cle_publique(self):
        args = self.demarrer(avec_cle=False)
        code, texte = lancer(args + ["--lang", "fr"], ["o", ""], [])
        self.verifier_discretion(texte)
        self.assertEqual(code, cc.SORTIE_DONNEES)
        self.assertIn("ne donne pas de clé publique", texte)

    def test_mot_de_passe_vide(self):
        args = self.demarrer(attendu=b"")
        code, texte = lancer(args + ["--lang", "fr"], ["o", "", "", "1"], [""])
        self.assertEqual(code, cc.SORTIE_DONNEES)
        self.assertIn("Mot de passe vide", texte)
        self.assertIn("réseaux ouverts", texte)
        self.assertIsNone(self.fausse.connect)

    def test_confirmation_ratee_puis_bonne(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"))
        code, texte = lancer(args + ["--lang", "fr"], ["o", "", "", "1"],
                             [MDP_SIMPLE, "autre-chose-invente", MDP_SIMPLE, MDP_SIMPLE])
        self.verifier_discretion(texte)
        self.assertEqual(code, 0)
        self.assertIn("Les deux saisies sont différentes", texte)
        self.assertTrue(self.fausse.mdp_ok)

    def test_confirmation_ratee_trois_fois(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"))
        code, texte = lancer(args + ["--lang", "fr"], ["o", "", "", "1"],
                             [MDP_SIMPLE, "x-1", MDP_SIMPLE, "x-2", MDP_SIMPLE, "x-3"])
        self.assertEqual(code, cc.SORTIE_DONNEES)
        self.assertIsNone(self.fausse.connect)

    def test_mot_de_passe_trop_long_pour_la_cle(self):
        args = self.demarrer(bits=512, forme="spki", attendu=MDP_63.encode("utf-8"))
        code, texte = lancer(args + ["--lang", "fr"], ["o", "", "", "1"], [MDP_63, MDP_63])
        self.verifier_discretion(texte)
        self.assertEqual(code, cc.SORTIE_CHIFFREMENT)
        self.assertIn("trop long pour la clé de l'appareil (53 octets au plus)", texte)
        self.assertIsNone(self.fausse.connect)
        self.assertIsNone(self.fausse.renomme)

    def test_messages_en_anglais(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"))
        texte = self.reussite(args + ["--lang", "en"], ["Y", "", "Living room", "1"], MDP_SIMPLE)
        self.assertIn("STEP 8", texte)
        self.assertIn("(Y/N)", texte)
        self.assertIn("Password for \"MonWifi\"", texte)
        self.assertIn("only sees 2.4 GHz", texte)
        self.assertNotIn("ÉTAPE", texte)
        self.assertNotIn("Réseau", texte)

    def test_anglais_refuse_oui(self):
        code, texte = lancer(["--lang", "en", "--port", str(commun.port_ferme()), "--host", "127.0.0.1"],
                             ["oui", "no"], [])
        self.assertEqual(code, 0, "en anglais, « oui » n'est pas un oui : remise a zero, puis arret")
        self.assertIn("reset the Chromecast", texte)

    def test_remise_a_zero_puis_arret(self):
        args = self.demarrer()
        code, texte = lancer(args + ["--lang", "fr"], ["n", "n"], [])
        self.assertEqual(code, 0)
        self.assertIn("25 secondes", texte)
        self.assertIn("Arrêt : fais la remise à zéro", texte)
        self.assertEqual(self.fausse.chemins, [], "aucune requete ne doit partir")

    def test_remise_a_zero_puis_suite(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"))
        texte = self.reussite(args + ["--lang", "fr"], ["N", "O", "", "", "1"], MDP_SIMPLE)
        self.assertIn("25 secondes", texte)

    def test_repli_tls_ancien(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"), tls_ancien=True)
        texte = self.reussite(args + ["--lang", "fr"], ["o", "", "", "1"], MDP_SIMPLE)
        self.assertIn("mode compatible", texte)
        self.assertEqual(texte.count("mode compatible"), 1)
        self.assertEqual(self.fausse.versions_tls, {"TLSv1"})

    def test_sans_repli_tls_si_inutile(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"))
        texte = self.reussite(args + ["--lang", "fr"], ["o", "", "", "1"], MDP_SIMPLE)
        self.assertNotIn("mode compatible", texte)
        self.assertTrue(all(v in ("TLSv1.2", "TLSv1.3") for v in self.fausse.versions_tls),
                        self.fausse.versions_tls)

    def test_ctrl_c_pendant_une_question(self):
        args = self.demarrer()
        code, texte = lancer(args + ["--lang", "fr"], ["o", "", KeyboardInterrupt()], [])
        self.assertEqual(code, cc.SORTIE_INTERROMPU)
        self.assertIn("Ctrl+C", texte)
        self.assertNotIn("Traceback", texte)

    def test_ctrl_c_pendant_le_mot_de_passe(self):
        args = self.demarrer()
        code, texte = lancer(args + ["--lang", "fr"], ["o", "", "", "1"], [KeyboardInterrupt()])
        self.assertEqual(code, cc.SORTIE_INTERROMPU)
        self.assertIn("Ctrl+C", texte)
        self.assertIsNone(self.fausse.connect)

    def test_saisie_fermee(self):
        args = self.demarrer()
        code, texte = lancer(args + ["--lang", "fr"], ["o", "", "", "1"], [])
        self.assertEqual(code, cc.SORTIE_INTERROMPU, "saisie fermee = arret propre")
        self.assertIn("Saisie interrompue", texte)
        self.assertNotIn("Traceback", texte)
        self.assertIsNone(self.fausse.connect)

    def test_consignes_windows(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"))
        texte = self.reussite(args + ["--lang", "fr"], ["o", "", "", "1"], MDP_SIMPLE, systeme="Windows")
        self.assertIn("icône réseau en bas à droite", texte)
        self.assertIn("py chromecast1_setup.py --verifier", texte)
        self.assertNotIn("nmcli", texte)

    def test_consignes_linux(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"))
        texte = self.reussite(args + ["--lang", "en"], ["y", "", "", "1"], MDP_SIMPLE, systeme="Linux")
        self.assertIn("nmcli device wifi connect ChromecastXXXX", texte)
        self.assertIn("python3 chromecast1_setup.py --verifier", texte)

    def test_consignes_mac(self):
        args = self.demarrer(attendu=MDP_SIMPLE.encode("utf-8"))
        texte = self.reussite(args + ["--lang", "fr"], ["o", "", "", "1"], MDP_SIMPLE, systeme="Darwin")
        self.assertIn("Réglages Système > Wi-Fi", texte)


class EssaisRSA(unittest.TestCase):
    def test_deux_formes_de_cle_meme_module(self):
        m = commun.materiel()
        for bits in (512, 1024, 2048):
            n1, e1 = cc.lire_cle_publique(m.cles[bits]["pkcs1"])
            n2, e2 = cc.lire_cle_publique(m.cles[bits]["spki"])
            self.assertEqual(n1, m.cles[bits]["n"])
            self.assertEqual(n2, m.cles[bits]["n"])
            self.assertEqual((e1, e2), (65537, 65537))

    def test_cle_en_pem_acceptee(self):
        m = commun.materiel()
        b64 = m.cles[1024]["spki"]
        pem = "-----BEGIN PUBLIC KEY-----\n" + "\n".join(b64[i:i + 64] for i in range(0, len(b64), 64)) \
              + "\n-----END PUBLIC KEY-----\n"
        self.assertEqual(cc.lire_cle_publique(pem)[0], m.cles[1024]["n"])

    def test_cles_invalides(self):
        for mauvaise in ("", "pas du base64 !!", base64.b64encode(b"\x30\x03\x02\x01\x05").decode(),
                         base64.b64encode(b"\x04\x02ab").decode()):
            with self.assertRaises(cc.ErreurCle):
                cc.lire_cle_publique(mauvaise)
        # SubjectPublicKeyInfo avec un autre algorithme (OID EC 1.2.840.10045.2.1)
        m = commun.materiel()
        der = bytearray(base64.b64decode(m.cles[1024]["spki"]))
        oid_rsa = bytes.fromhex("06092a864886f70d010101")
        i = der.find(oid_rsa)
        der[i + 2:i + 11] = bytes.fromhex("2a8648ce3d02010000")
        with self.assertRaises(cc.ErreurCle):
            cc.lire_cle_publique(base64.b64encode(bytes(der)).decode())

    def test_dechiffrement_independant_par_openssl(self):
        m = commun.materiel()
        for bits in (512, 1024, 2048):
            n, e = cc.lire_cle_publique(m.cles[bits]["pkcs1"])
            k = bits // 8
            for taille in sorted(set(t for t in (1, 8, 53, 63, k - 11) if t <= k - 11)):
                message = os.urandom(taille)
                chiffre = cc.chiffrer_pkcs1_v15(n, e, message)
                self.assertEqual(len(chiffre), k)
                self.assertEqual(m.dechiffrer(bits, chiffre), message)

    def test_structure_du_bourrage(self):
        m = commun.materiel()
        n, e = cc.lire_cle_publique(m.cles[1024]["spki"])
        for _ in range(20):
            message = b"essai-" + os.urandom(10)
            bloc = m.dechiffrer(1024, cc.chiffrer_pkcs1_v15(n, e, message), brut=True)
            self.assertEqual(len(bloc), 128)
            self.assertEqual(bloc[:2], b"\x00\x02")
            fin_alea = bloc.index(b"\x00", 2)
            self.assertGreaterEqual(fin_alea - 2, 8)
            self.assertNotIn(0, bloc[2:fin_alea])
            self.assertEqual(bloc[fin_alea + 1:], message)

    def test_alea_different_a_chaque_fois(self):
        n, e = cc.lire_cle_publique(commun.materiel().cles[1024]["pkcs1"])
        self.assertNotEqual(cc.chiffrer_pkcs1_v15(n, e, b"abc"), cc.chiffrer_pkcs1_v15(n, e, b"abc"))

    def test_message_trop_long(self):
        n, e = cc.lire_cle_publique(commun.materiel().cles[2048]["pkcs1"])
        cc.chiffrer_pkcs1_v15(n, e, b"a" * 245)
        with self.assertRaises(cc.MotDePasseTropLong) as ctx:
            cc.chiffrer_pkcs1_v15(n, e, b"a" * 246)
        self.assertEqual(ctx.exception.maximum, 245)


class EssaisDivers(unittest.TestCase):
    def test_extraire_reseaux(self):
        liste = [{"ssid": "A"}, {"ssid": "B", "signal_level": -60}, {"ssid": "B", "signal_level": -40},
                 {"ssid": ""}, "bruit", {"pas_de_ssid": 1}]
        r = cc.extraire_reseaux(liste)
        self.assertEqual([x["ssid"] for x in r], ["A", "B"])
        self.assertEqual(r[1]["signal_level"], -40)
        for cle in ("wifi_networks", "networks", "scan_results"):
            self.assertEqual(len(cc.extraire_reseaux({cle: liste})), 2)
        self.assertIsNone(cc.extraire_reseaux({"autre": []}))
        self.assertIsNone(cc.extraire_reseaux("texte"))

    def test_choisir_reseau(self):
        reseaux = [{"ssid": "A"}, {"ssid": "2"}, {"ssid": "C"}]
        self.assertEqual(cc.choisir_reseau("1", reseaux)["ssid"], "A")
        self.assertEqual(cc.choisir_reseau("2", reseaux)["ssid"], "2", "le nom exact passe avant le numero")
        self.assertEqual(cc.choisir_reseau("3", reseaux)["ssid"], "C")
        self.assertIsNone(cc.choisir_reseau("0", reseaux))
        self.assertIsNone(cc.choisir_reseau("c", reseaux), "le nom doit etre exact")
        self.assertIsNone(cc.choisir_reseau("\u00b2", reseaux), "exposant : ni nom ni numero, sans plantage")

    def test_detection_de_la_langue(self):
        self.assertEqual(cc.detecter_langue({"LANG": "fr_FR.UTF-8"}), "fr")
        self.assertEqual(cc.detecter_langue({"LANG": "fr_CA.UTF-8"}), "fr")
        self.assertEqual(cc.detecter_langue({"LANG": "de_DE.UTF-8"}), "en")
        self.assertEqual(cc.detecter_langue({"LC_ALL": "en_US.UTF-8", "LANG": "fr_FR.UTF-8"}), "en")
        self.assertEqual(cc.detecter_langue({"LANGUAGE": "fr:en"}), "fr")

    def test_memes_textes_dans_les_deux_langues(self):
        self.assertEqual(set(cc.TEXTES["fr"]), set(cc.TEXTES["en"]))
        for cle in cc.TEXTES["fr"]:
            self.assertEqual(type(cc.TEXTES["fr"][cle]), type(cc.TEXTES["en"][cle]), cle)

    def test_import_sans_effet(self):
        r = subprocess.run([sys.executable, "-B", "-c", "import chromecast1_setup"], cwd=commun.PROJET,
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=20)
        self.assertEqual(r.returncode, 0)
        self.assertEqual(r.stdout, b"")

    def test_aide(self):
        r = subprocess.run([sys.executable, "-B", commun.SCRIPT, "--help"],
                           stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=20)
        self.assertEqual(r.returncode, 0)
        self.assertIn(b"--verifier", r.stdout)
        self.assertNotIn(b"--delai-scan", r.stdout)


if __name__ == "__main__":
    unittest.main()
