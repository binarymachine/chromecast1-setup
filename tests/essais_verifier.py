# -*- coding: utf-8 -*-
"""
Essais de l'option --verifier, SANS multidiffusion reelle :
la question mDNS est envoyee en UDP simple a de fausses annonces sur 127.0.0.1.
"""

import struct
import unittest
from unittest import mock

from commun import cc, fc, lancer, port_ferme


class EssaisAnalyseMDNS(unittest.TestCase):
    def test_question(self):
        q = cc.question_mdns()
        self.assertEqual(q[:12], b"\x00\x00\x00\x00\x00\x01\x00\x00\x00\x00\x00\x00")
        self.assertIn(b"\x0b_googlecast\x04_tcp\x05local\x00", q)
        self.assertTrue(q.endswith(b"\x00\x0c\x80\x01"), "type PTR, classe IN, reponse en direct")
        self.assertIsNone(cc.analyser_reponse_mdns(q), "une question n'est pas une reponse")

    def test_reponse_avec_compression(self):
        r = fc.reponse_mdns("Salon essai", "Chromecast")
        self.assertEqual(cc.analyser_reponse_mdns(r), {"nom": "Salon essai", "modele": "Chromecast"})

    def test_reponse_sans_compression(self):
        r = fc.reponse_mdns("Salon essai", "Chromecast", compression=False)
        self.assertEqual(cc.analyser_reponse_mdns(r), {"nom": "Salon essai", "modele": "Chromecast"})

    def test_nom_avec_accents(self):
        r = fc.reponse_mdns("Télé du séjour", "Chromecast Ultra")
        self.assertEqual(cc.analyser_reponse_mdns(r), {"nom": "Télé du séjour", "modele": "Chromecast Ultra"})

    def test_champs_absents(self):
        self.assertEqual(cc.analyser_reponse_mdns(fc.reponse_mdns(None, None)), {"nom": "", "modele": ""})

    def test_autre_service_ignore(self):
        r = fc.reponse_mdns("Imprimante", "Laser", service="_ipp._tcp.local")
        self.assertIsNone(cc.analyser_reponse_mdns(r))

    def test_donnees_abimees(self):
        r = fc.reponse_mdns("Salon essai", "Chromecast")
        for i in range(len(r)):  # coupee a n'importe quel endroit : jamais d'erreur Python
            resultat = cc.analyser_reponse_mdns(r[:i])
            self.assertTrue(resultat is None or isinstance(resultat, dict))
        self.assertIsNone(cc.analyser_reponse_mdns(b""))
        self.assertIsNone(cc.analyser_reponse_mdns(b"\xff" * 40))
        # nom fait d'un pointeur qui pointe sur lui-meme : pas de boucle sans fin
        boucle = struct.pack(">HHHHHH", 0, 0x8400, 0, 1, 0, 0) + b"\xc0\x0c" + b"\x00" * 10
        self.assertIsNone(cc.analyser_reponse_mdns(boucle))

    def test_modeles(self):
        self.assertTrue(cc.est_chromecast("Chromecast"))
        self.assertTrue(cc.est_chromecast("Chromecast Ultra"))
        self.assertFalse(cc.est_chromecast("Google Home Mini"))
        self.assertFalse(cc.est_chromecast(""))


class EssaisVerifier(unittest.TestCase):
    def demarrer(self, **reglages):
        self.faux = fc.FauxReseauLocal(**reglages)
        port = self.faux.demarrer()
        self.addCleanup(self.faux.arreter)
        return ["--verifier", "--mdns-cible", "127.0.0.1:%d" % port, "--attente", "1.5"]

    def discretion(self, texte):
        self.assertNotIn(fc.NOM_RESEAU_CACHE, texte)
        self.assertNotIn(fc.ADRESSE_CACHEE, texte)
        self.assertNotIn("Traceback", texte)

    def test_chromecast_trouvee(self):
        code, texte = lancer(self.demarrer() + ["--lang", "fr"], [], [])
        self.assertEqual(code, 0, texte)
        self.assertIn("Chromecast trouvée : « Salon essai » (modèle : Chromecast), adresse IP 127.0.0.1.", texte)
        self.assertEqual(texte.count("Salon essai"), 1, "une seule ligne meme si l'appareil repond deux fois")
        self.assertNotIn("Autres appareils", texte)
        self.discretion(texte)
        self.assertGreaterEqual(self.faux.recus, 1)

    def test_chromecast_trouvee_en_anglais(self):
        code, texte = lancer(self.demarrer() + ["--lang", "en"], [], [])
        self.assertEqual(code, 0, texte)
        self.assertIn('Chromecast found: "Salon essai" (model: Chromecast), IP address 127.0.0.1.', texte)

    def test_chromecast_et_autres_appareils(self):
        args = self.demarrer(appareils=[("Cuisine essai", "Google Home Mini"), ("Salon essai", "Chromecast")])
        code, texte = lancer(args + ["--lang", "fr"], [], [])
        self.assertEqual(code, 0, texte)
        self.assertIn("Chromecast trouvée : « Salon essai »", texte)
        self.assertIn("Autres appareils de diffusion vus sur le réseau", texte)
        self.assertIn("  - Cuisine essai (Google Home Mini)", texte)
        self.discretion(texte)

    def test_autres_appareils_seulement(self):
        args = self.demarrer(appareils=[("Cuisine essai", "Google Home Mini")])
        code, texte = lancer(args + ["--lang", "fr"], [], [])
        self.assertEqual(code, cc.SORTIE_NON_TROUVE, texte)
        self.assertNotIn("Chromecast trouvée", texte)
        self.assertIn("  - Cuisine essai (Google Home Mini)", texte)
        self.assertIn("alors que la recherche marche", texte)
        self.discretion(texte)

    def test_aucune_reponse(self):
        code, texte = lancer(self.demarrer(repondre=False) + ["--lang", "fr"], [], [])
        self.assertEqual(code, cc.SORTIE_NON_TROUVE)
        self.assertIn("Cela ne veut pas dire que la configuration a échoué", texte)
        self.discretion(texte)

    def test_annonce_sans_nom_lu_par_http(self):
        args = self.demarrer(appareils=[(None, "Chromecast")], nom_http="Nom lu par HTTP")
        with mock.patch.object(cc, "PORT_HTTP_APPAREIL", self.faux.port_http):
            code, texte = lancer(args + ["--lang", "fr"], [], [])
        self.assertEqual(code, 0, texte)
        self.assertIn("Chromecast trouvée : « Nom lu par HTTP »", texte)
        self.discretion(texte)

    def test_annonce_sans_nom_ni_http(self):
        args = self.demarrer(appareils=[(None, "Chromecast")])
        with mock.patch.object(cc, "PORT_HTTP_APPAREIL", port_ferme()):
            code, texte = lancer(args + ["--lang", "fr"], [], [])
        self.assertEqual(code, 0, texte)
        self.assertIn("Chromecast trouvée : « ? »", texte)
        self.discretion(texte)


if __name__ == "__main__":
    unittest.main()
