#!/bin/sh
# Essais de l'application Android sur l'ordinateur (Mac ou Linux), sans emulateur ni telephone :
#   sh android/tests.sh            (code de sortie 0 si tout est bon ; fin : « N bons, M mauvais »)
# Tests of the Android app on the computer (Mac or Linux), without emulator or phone.
#
# Il faut : un JDK 17 ou plus (JAVA_HOME, ou celui d'Android Studio, ou javac dans le PATH),
# python3 (pour la fausse Chromecast de ../tests) et la commande openssl.
# ESSAIS_TMP : dossier des fichiers temporaires (cles d'essai) ; par defaut un dossier cree puis efface.

ICI="$(cd "$(dirname "$0")" && pwd)"

trouver_java() {
    if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/javac" ]; then echo "$JAVA_HOME"; return; fi
    for d in "/Applications/Android Studio.app/Contents/jbr/Contents/Home" "/opt/android-studio/jbr"; do
        if [ -x "$d/bin/javac" ]; then echo "$d"; return; fi
    done
    if [ -x /usr/libexec/java_home ] && /usr/libexec/java_home >/dev/null 2>&1; then /usr/libexec/java_home; return; fi
    if command -v javac >/dev/null 2>&1; then
        dirname "$(dirname "$(command -v javac)")"
        return
    fi
}

JH="$(trouver_java)"
if [ -z "$JH" ]; then echo "JDK introuvable (javac) : definis JAVA_HOME." >&2; exit 1; fi
for outil in python3 openssl; do
    command -v "$outil" >/dev/null 2>&1 || { echo "Commande introuvable : $outil" >&2; exit 1; }
done

A_EFFACER=""
if [ -z "$ESSAIS_TMP" ]; then
    ESSAIS_TMP="$(mktemp -d "${TMPDIR:-/tmp}/chromecast1-android.XXXXXX")" || exit 1
    A_EFFACER="$ESSAIS_TMP"
fi
TRAVAIL="$ESSAIS_TMP/android-essais"
rm -rf "$TRAVAIL"
mkdir -p "$TRAVAIL/classes" || exit 1

SRC="$ICI/app/src/main/java/fr/stevecolinet/chromecast1"
TST="$ICI/app/src/test/java/fr/stevecolinet/chromecast1"
echo "Compilation (javac, Java 8)"
"$JH/bin/javac" -encoding UTF-8 --release 8 -Xlint:-options -d "$TRAVAIL/classes" \
    "$SRC/Base64Simple.java" "$SRC/Json.java" "$SRC/Reseaux.java" "$SRC/CleRsa.java" \
    "$SRC/ClientHttps.java" "$SRC/Appareil.java" "$TST/TestsUnitaires.java"
CODE=$?
if [ $CODE -eq 0 ]; then
    PYTHONDONTWRITEBYTECODE=1 "$JH/bin/java" -Dfile.encoding=UTF-8 -cp "$TRAVAIL/classes" \
        fr.stevecolinet.chromecast1.TestsUnitaires "$ICI" "$TRAVAIL"
    CODE=$?
fi
rm -rf "$TRAVAIL"
[ -n "$A_EFFACER" ] && rm -rf "$A_EFFACER"
exit $CODE
