#!/bin/bash
# Construit l'APK sans Gradle : aapt2 + javac + d8 + zipalign + apksigner.
# Builds the APK without Gradle: aapt2 + javac + d8 + zipalign + apksigner.
#
# Usage :
#   ./build.sh                 APK signee avec TA cle (variables ci-dessous) -> build/chromecast1.apk
#   ./build.sh --cle-locale    APK signee avec une cle jetable creee dans build/cle-locale/ (pour essayer)
#   ./build.sh --essai         variante d'essai pour l'emulateur (autre identifiant, jamais publiee),
#                              signee avec la cle jetable -> build/chromecast1-essai.apk
#   -o FICHIER                 copie de l'APK en plus
#
# Signature (la cle et son mot de passe ne sont JAMAIS dans ce depot ni affiches) :
#   CC1_KEYSTORE      chemin du fichier de cles (.jks ou .p12)
#   CC1_KEY_ALIAS     alias de la cle (par defaut : chromecast1)
#   CC1_KS_PASS_FILE  fichier qui contient le mot de passe (prefere), ou
#   CC1_KS_PASS       variable qui contient le mot de passe
#   Le mot de passe est passe a apksigner par "file:" ou "env:" : il n'apparait ni dans la ligne
#   de commande, ni a l'ecran.
#
# Outils : ANDROID_HOME (ou ANDROID_SDK_ROOT) avec build-tools 34.0.0 et platforms/android-34 ;
# JDK 17 ou plus (JAVA_HOME, ou celui d'Android Studio).
set -euo pipefail

ICI="$(cd "$(dirname "$0")" && pwd)"
PKG="fr.stevecolinet.chromecast1"
NOM="chromecast1"
MIN_SDK=21
TARGET_SDK=34
ESSAI=0
CLE_LOCALE=0
COPIE=""
while [ $# -gt 0 ]; do
    case "$1" in
        --essai) ESSAI=1; CLE_LOCALE=1; shift ;;
        --cle-locale) CLE_LOCALE=1; shift ;;
        -o) COPIE="$2"; shift 2 ;;
        -h|--help) sed -n '2,24p' "$0"; exit 0 ;;
        *) echo "Option inconnue : $1" >&2; exit 1 ;;
    esac
done

# --- Outils ---------------------------------------------------------------------------------------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
    for d in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
        if [ -d "$d" ]; then SDK="$d"; break; fi
    done
fi
BT="$SDK/build-tools/${BUILD_TOOLS:-34.0.0}"
JAR="$SDK/platforms/android-34/android.jar"
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/javac" ]; then
    for d in "/Applications/Android Studio.app/Contents/jbr/Contents/Home" "/opt/android-studio/jbr"; do
        if [ -x "$d/bin/javac" ]; then JAVA_HOME="$d"; break; fi
    done
fi
export JAVA_HOME
for f in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$JAR" "${JAVA_HOME:-}/bin/javac"; do
    [ -e "$f" ] || { echo "Introuvable : $f (voir ANDROID_HOME / JAVA_HOME)" >&2; exit 1; }
done

VCODE="$(sed -n 's/^versionCode=//p' "$ICI/version.properties")"
VNAME="$(sed -n 's/^versionName=//p' "$ICI/version.properties")"

# --- Signature ------------------------------------------------------------------------------------
B="$ICI/build"
mkdir -p "$B"
if [ "$CLE_LOCALE" = 1 ]; then
    LOC="$B/cle-locale"
    KS="$LOC/locale.p12"
    ALIAS="locale"
    if [ ! -f "$KS" ]; then
        mkdir -p "$LOC"; chmod 700 "$LOC"
        ( umask 077; openssl rand -base64 33 | tr -dc 'A-Za-z0-9' | cut -c1-32 > "$LOC/mot-de-passe.txt" )
        "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KS" -storetype PKCS12 \
            -storepass:file "$LOC/mot-de-passe.txt" -keypass:file "$LOC/mot-de-passe.txt" \
            -alias "$ALIAS" -keyalg RSA -keysize 2048 -validity 3650 \
            -dname "CN=Cle locale jetable" >/dev/null 2>&1
        echo "Cle jetable creee dans build/cle-locale/ (ne sert qu'aux essais)."
    fi
    PASSE="file:$LOC/mot-de-passe.txt"
else
    KS="${CC1_KEYSTORE:-}"
    ALIAS="${CC1_KEY_ALIAS:-chromecast1}"
    if [ -z "$KS" ] || [ ! -f "$KS" ]; then
        cat >&2 <<'EOT'
Pas de cle de signature : definis CC1_KEYSTORE (et CC1_KS_PASS_FILE ou CC1_KS_PASS),
ou lance ./build.sh --cle-locale pour signer avec une cle jetable.
Creer ta propre cle (une seule fois, a garder precieusement, HORS de ce depot) :
  keytool -genkeypair -keystore ma-cle.p12 -storetype PKCS12 -alias chromecast1 \
          -keyalg RSA -keysize 4096 -validity 36500
EOT
        exit 1
    fi
    if [ -n "${CC1_KS_PASS_FILE:-}" ]; then
        PASSE="file:$CC1_KS_PASS_FILE"
    elif [ -n "${CC1_KS_PASS:-}" ]; then
        PASSE="env:CC1_KS_PASS"
    else
        echo "Mot de passe de la cle : definis CC1_KS_PASS_FILE ou CC1_KS_PASS." >&2
        exit 1
    fi
fi

# --- Construction ---------------------------------------------------------------------------------
if [ "$ESSAI" = 1 ]; then SORTIE="$NOM-essai"; APP_ID="$PKG.essai"; else SORTIE="$NOM"; APP_ID="$PKG"; fi
T="$B/tmp-$SORTIE"
rm -rf "$T"
mkdir -p "$T/gen/fr/stevecolinet/chromecast1" "$T/classes" "$T/dex"
SRC="$ICI/app/src/main"

sed "s#<manifest #<manifest package=\"$PKG\" #" "$SRC/AndroidManifest.xml" > "$T/AndroidManifest.xml"
if [ "$ESSAI" = 1 ]; then
    sed -i.bak 's#android:label="@string/app_name"#android:label="@string/app_name_essai"#' "$T/AndroidManifest.xml"
    rm -f "$T/AndroidManifest.xml.bak"
fi
ACTIF=false; [ "$ESSAI" = 1 ] && ACTIF=true
cat > "$T/gen/fr/stevecolinet/chromecast1/Essai.java" <<EOJ
package fr.stevecolinet.chromecast1;

/** Fichier ecrit par build.sh. true seulement dans la variante d'essai (jamais publiee). */
final class Essai {
    static final boolean ACTIF = $ACTIF;

    private Essai() {
    }
}
EOJ

echo "-> aapt2"
"$BT/aapt2" compile --dir "$SRC/res" -o "$T/res.zip"
"$BT/aapt2" link -o "$T/base.apk" -I "$JAR" --manifest "$T/AndroidManifest.xml" \
    --rename-manifest-package "$APP_ID" --custom-package "$PKG" \
    --min-sdk-version $MIN_SDK --target-sdk-version $TARGET_SDK \
    --version-code "$VCODE" --version-name "$VNAME" --replace-version \
    --java "$T/gen" --auto-add-overlay "$T/res.zip"

echo "-> javac"
# chemins entre guillemets : le dossier du projet peut contenir des espaces
find "$SRC/java" "$T/gen" -name '*.java' | sed 's/.*/"&"/' > "$T/sources.txt"
"$JAVA_HOME/bin/javac" -encoding UTF-8 --release 8 -classpath "$JAR" -Xlint:-options -nowarn \
    -d "$T/classes" @"$T/sources.txt"

echo "-> d8"
(cd "$T/classes" && find . -name '*.class' > "$T/classes.txt")
(cd "$T/classes" && "$BT/d8" --release --min-api $MIN_SDK --lib "$JAR" --output "$T/dex" @"$T/classes.txt")

echo "-> zipalign, apksigner"
(cd "$T/dex" && zip -q -X "$T/base.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$T/base.apk" "$T/aligne.apk"
"$BT/apksigner" sign --ks "$KS" --ks-key-alias "$ALIAS" --ks-pass "$PASSE" \
    --min-sdk-version $MIN_SDK --out "$B/$SORTIE.apk" "$T/aligne.apk"
"$BT/apksigner" verify --min-sdk-version $MIN_SDK "$B/$SORTIE.apk"
rm -f "$B/$SORTIE.apk.idsig"
rm -rf "$T"

echo "APK : build/$SORTIE.apk ($(wc -c < "$B/$SORTIE.apk" | tr -d ' ') octets, $APP_ID $VNAME ($VCODE))"
echo "sha256 : $(shasum -a 256 "$B/$SORTIE.apk" 2>/dev/null | cut -d' ' -f1 || sha256sum "$B/$SORTIE.apk" | cut -d' ' -f1)"
if [ -n "$COPIE" ]; then mkdir -p "$(dirname "$COPIE")"; cp "$B/$SORTIE.apk" "$COPIE"; echo "copie : $COPIE"; fi
