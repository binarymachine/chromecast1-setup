#!/bin/sh
# Lance tous les essais : sh tests/tester.sh      (code de sortie 0 si tout est bon)
# Run all the tests:      sh tests/tester.sh      (exit code 0 when everything passes)
#
# ESSAIS_TMP          : dossier des fichiers temporaires (cles et certificats d'essai).
#                       Par defaut : un dossier temporaire cree pour l'occasion, efface a la fin.
# ORIGINAL_CHROMECAST : facultatif, pour le mainteneur. Chemin d'un ancien script prive dont le nom
#                       de reseau ne doit jamais apparaitre dans ce depot (controle saute sans lui).

ICI="$(cd "$(dirname "$0")" && pwd)"
A_EFFACER=""
if [ -z "$ESSAIS_TMP" ]; then
    ESSAIS_TMP="$(mktemp -d "${TMPDIR:-/tmp}/chromecast1-essais.XXXXXX")" || exit 1
    A_EFFACER="$ESSAIS_TMP"
fi
export ESSAIS_TMP
[ -n "$ORIGINAL_CHROMECAST" ] && export ORIGINAL_CHROMECAST
export PYTHONDONTWRITEBYTECODE=1

mkdir -p "$ESSAIS_TMP" || exit 1
python3 -B "$ICI/lancer_essais.py"
CODE=$?
[ -n "$A_EFFACER" ] && rm -rf "$A_EFFACER"
exit $CODE
