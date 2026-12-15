# -*- coding: utf-8 -*-
"""Lance tous les essais et affiche « N bons, M mauvais ». A lancer par tester.sh."""

import os
import shutil
import sys
import unittest

sys.dont_write_bytecode = True
ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, ICI)


def main():
    import commun
    dossier = commun.dossier_essais()
    if os.path.isdir(dossier):
        shutil.rmtree(dossier)
    os.makedirs(dossier)
    try:
        suite = unittest.defaultTestLoader.discover(ICI, pattern="essais_*.py", top_level_dir=ICI)
        resultat = unittest.TextTestRunner(stream=sys.stdout, verbosity=2).run(suite)
    finally:
        # Les cles et certificats d'essai ne restent pas apres les essais.
        shutil.rmtree(dossier, ignore_errors=True)
    mauvais = len(resultat.failures) + len(resultat.errors) + len(resultat.unexpectedSuccesses)
    sautes = len(resultat.skipped)
    bons = resultat.testsRun - mauvais - sautes
    print()
    print("%d bons, %d mauvais" % (bons, mauvais) + (", %d non faits" % sautes if sautes else ""))
    return 0 if mauvais == 0 and resultat.testsRun > 0 else 1


if __name__ == "__main__":
    sys.exit(main())
