# -*- coding: utf-8 -*-
"""
Essais de bout en bout : le script est lance comme un vrai programme, dans un
pseudo-terminal (pour que getpass masque vraiment la saisie), contre la fausse
Chromecast locale. La langue vient de la variable LANG (pas de --lang).
"""

import os
import pty
import select
import signal
import sys
import time
import unittest

import commun
from commun import cc, fc, MDP_ACCENTS, MDP_SIMPLE


class Terminal:
    def __init__(self, args, lang):
        env = dict(os.environ)
        for var in ("LC_ALL", "LC_MESSAGES", "LANGUAGE"):
            env.pop(var, None)
        env["LANG"] = lang
        env["PYTHONDONTWRITEBYTECODE"] = "1"
        env.pop("PYTHONIOENCODING", None)
        self.pid, self.fd = pty.fork()
        if self.pid == 0:
            try:
                os.execve(sys.executable, [sys.executable, commun.SCRIPT] + args, env)
            finally:
                os._exit(127)
        self.tampon = b""
        self.code = None

    def _lire(self, delai):
        prets, _, _ = select.select([self.fd], [], [], delai)
        if not prets:
            return False
        try:
            morceau = os.read(self.fd, 4096)
        except OSError:
            return None
        if not morceau:
            return None
        self.tampon += morceau
        return True

    def attendre(self, motif, delai=30):
        motif = motif.encode("utf-8")
        fin = time.monotonic() + delai
        while motif not in self.tampon:
            if time.monotonic() > fin:
                raise AssertionError("attendu %r, recu la fin : %r" % (motif, self.tampon[-400:]))
            if self._lire(0.2) is None:
                raise AssertionError("fin du programme avant %r : %r" % (motif, self.tampon[-400:]))
        # on consomme jusqu'au motif pour l'attente suivante
        i = self.tampon.index(motif) + len(motif)
        self.vu = getattr(self, "vu", b"") + self.tampon[:i]
        self.tampon = self.tampon[i:]

    def taper(self, texte):
        os.write(self.fd, texte.encode("utf-8") + b"\r")

    def finir(self, delai=60):
        fin = time.monotonic() + delai
        while time.monotonic() < fin:
            if self._lire(0.2) is None:
                break
        _, statut = os.waitpid(self.pid, 0)
        try:
            os.close(self.fd)
        except OSError:
            pass
        self.vu = getattr(self, "vu", b"") + self.tampon
        self.code = os.waitstatus_to_exitcode(statut) if hasattr(os, "waitstatus_to_exitcode") \
            else (os.WEXITSTATUS(statut) if os.WIFEXITED(statut) else -1)
        return self.code, self.vu.decode("utf-8", "replace")

    def tuer(self):
        try:
            os.kill(self.pid, signal.SIGKILL)
            os.waitpid(self.pid, 0)
        except (OSError, ChildProcessError):
            pass


class EssaisBoutEnBout(unittest.TestCase):
    def demarrer(self, mdp, bits=2048, forme="spki"):
        self.fausse = fc.FausseChromecast(commun.materiel(), bits=bits, forme=forme,
                                          attendu=mdp.encode("utf-8"))
        port = self.fausse.demarrer()
        self.addCleanup(self.fausse.arreter)
        return ["--host", "127.0.0.1", "--port", str(port), "--delai-scan", "0"]

    def lancer(self, args, lang):
        t = Terminal(args, lang)
        self.addCleanup(t.tuer)
        return t

    def test_francais_par_lang_et_saisie_masquee(self):
        t = self.lancer(self.demarrer(MDP_ACCENTS, bits=1024, forme="pkcs1"), "fr_FR.UTF-8")
        t.attendre("(O/N) :")
        t.taper("o")
        t.attendre("Appuie sur Entrée")
        t.taper("")
        t.attendre("Nom à donner à la Chromecast [Chromecast-essai] :")
        t.taper("Salon bout en bout")
        t.attendre("Numéro ou nom exact du réseau")
        t.taper("1")
        t.attendre("rien ne s'affiche pendant la saisie) :")
        t.taper(MDP_ACCENTS)
        t.attendre("Retape le mot de passe pour confirmer :")
        t.taper(MDP_ACCENTS)
        code, texte = t.finir()
        self.assertEqual(code, 0, texte[-600:])
        self.assertTrue(self.fausse.mdp_ok)
        self.assertEqual(self.fausse.renomme, "Salon bout en bout")
        self.assertIn("ÉTAPE 8", texte)
        # Temoin : une saisie ordinaire est bien renvoyee par le terminal (echo actif)...
        self.assertIn("[Chromecast-essai] : Salon bout en bout", texte)
        # ... mais pas le mot de passe (getpass coupe l'echo).
        self.assertNotIn(MDP_ACCENTS, texte, "le mot de passe s'affiche dans le terminal")
        self.assertNotIn("Warning", texte)
        self.assertNotIn(MDP_ACCENTS[:12], texte)
        self.assertNotIn(fc.NOM_RESEAU_CACHE, texte)
        self.assertNotIn("Traceback", texte)

    def test_anglais_par_lang(self):
        t = self.lancer(self.demarrer(MDP_SIMPLE), "en_US.UTF-8")
        t.attendre("(Y/N):")
        t.taper("y")
        t.attendre("Press Enter")
        t.taper("")
        t.attendre("Name for the Chromecast")
        t.taper("")
        t.attendre("Number or exact name")
        t.taper("Voisin 2.4")
        t.attendre("nothing is shown while typing):")
        t.taper(MDP_SIMPLE)
        t.attendre("Type the password again")
        t.taper(MDP_SIMPLE)
        code, texte = t.finir()
        self.assertEqual(code, 0, texte[-600:])
        self.assertTrue(self.fausse.mdp_ok)
        self.assertEqual(self.fausse.connect["ssid"], "Voisin 2.4")
        self.assertIn("STEP 8", texte)
        self.assertNotIn(MDP_SIMPLE, texte)

    def test_ctrl_c_arret_propre(self):
        t = self.lancer(self.demarrer(MDP_SIMPLE), "fr_FR.UTF-8")
        t.attendre("(O/N) :")
        t.taper("o")
        t.attendre("Appuie sur Entrée")
        t.taper("")
        t.attendre("Nom à donner")
        t.taper("")
        t.attendre("Numéro ou nom exact du réseau")
        os.write(t.fd, b"\x03")  # Ctrl+C
        code, texte = t.finir()
        self.assertEqual(code, cc.SORTIE_INTERROMPU, texte[-600:])
        self.assertIn("Arrêt demandé (Ctrl+C)", texte)
        self.assertNotIn("Traceback", texte)
        self.assertIsNone(self.fausse.connect)

    def test_ctrl_c_pendant_le_mot_de_passe(self):
        t = self.lancer(self.demarrer(MDP_SIMPLE), "fr_FR.UTF-8")
        t.attendre("(O/N) :")
        t.taper("o")
        t.attendre("Appuie sur Entrée")
        t.taper("")
        t.attendre("Nom à donner")
        t.taper("")
        t.attendre("Numéro ou nom exact du réseau")
        t.taper("1")
        t.attendre("rien ne s'affiche pendant la saisie) :")
        os.write(t.fd, b"abc\x03")
        code, texte = t.finir()
        self.assertEqual(code, cc.SORTIE_INTERROMPU, texte[-600:])
        self.assertNotIn("Traceback", texte)
        self.assertNotIn("abc", texte.split("pendant la saisie) :", 1)[1])
        self.assertIsNone(self.fausse.connect)

    def test_appareil_absent(self):
        args = ["--host", "127.0.0.1", "--port", str(commun.port_ferme()), "--lang", "fr"]
        t = self.lancer(args, "fr_FR.UTF-8")
        t.attendre("(O/N) :")
        t.taper("o")
        t.attendre("Appuie sur Entrée")
        t.taper("")
        code, texte = t.finir(delai=60)
        self.assertEqual(code, cc.SORTIE_INJOIGNABLE, texte[-600:])
        self.assertIn("L'appareil ne répond pas.", texte)


if __name__ == "__main__":
    unittest.main()
