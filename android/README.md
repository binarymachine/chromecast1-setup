# Revive Cast: Android app to set up the Wi-Fi of a 1st generation Chromecast (unofficial)

*Called « Seconde vie Cast » ("second life") on a phone set to French.*

*Version française : [LISEZMOI.md](LISEZMOI.md)*

An Android app that connects a **1st generation Chromecast** to a Wi-Fi network, like the Python
script of this repository (`../chromecast1_setup.py`), but from a phone. Google no longer supports the
1st generation Chromecast.

**Unofficial, not affiliated with Google.** It uses the local setup interface of the device, which
is not documented and comes with no guarantee.

**Tested on a real phone with a real 1st generation Chromecast** (Pixel 8a, Android 17, Chromecast
factory reset first): the setup worked. See [What was tested](#what-was-tested).

## Install

The signed APK is in [`apk/chromecast1-1.0.apk`](apk/chromecast1-1.0.apk)
(SHA-256 `c5ed0830a6e0bb5de401251a0a66fedb9e37f7d0a95cdaba77b27e832f7fe039`).
Android 5.0 or later. Android asks to allow installing apps from this source; Google Play Protect
may also show a warning for an app that does not come from the Play Store.

## What it does

One screen, step by step:

1. **Setup screen**: does the TV show the Chromecast setup screen? If not, how to reset it
   (button held 25 seconds).
2. **Connect to the Chromecast** Wi-Fi "ChromecastXXXX" (open, without Internet):
   - Android 10 and later: Android shows its own list of "Chromecast…" networks, you pick yours.
     The phone keeps its mobile data for everything else, and goes back to your usual Wi-Fi
     by itself at the end;
   - Android 5 to 9, or if that list fails: you join the network yourself in the Wi-Fi settings
     (a button opens them) and the app notices it.
3. **Name**: pre-filled with the current name.
4. **Wi-Fi network**: the list of networks seen by the Chromecast (2.4 GHz only); tap yours.
5. **Password**: hidden, with a **Show** button (a typo cannot be seen otherwise). It is encrypted with
   the Chromecast public key (RSA PKCS#1 v1.5) before sending.
6. **Done**, with an optional **Check** button that looks for the Chromecast on your network (mDNS).

A small "Details" line shows the TLS version actually used with the Chromecast.

English or French, depending on the phone language.

## Permissions

Three permissions, all "normal" ones (granted at install time, **no permission prompt**):

| Permission | Why |
|---|---|
| `INTERNET` | open a connection to the Chromecast (the app never contacts the Internet) |
| `ACCESS_NETWORK_STATE` | find the Chromecast Wi-Fi network and bind the connections to it |
| `CHANGE_NETWORK_STATE` | ask Android to join that Wi-Fi (Android 10 and later) |

No location, no "nearby devices". The app does not read the name of the Wi-Fi the phone is on:
it recognizes the Chromecast network by its address (192.168.255.x).

## Privacy and security

- **No Internet connection**: no update check, no statistics, no advertising. The app only talks to
  the Chromecast at 192.168.255.249:8443, on the Chromecast Wi-Fi, and, for the optional check, to the
  local network (mDNS, through Android).
- The Wi-Fi password is **never saved, never logged** (there is no logging in the app), excluded from
  autofill, keyboard suggestions and Android backups, and the field is cleared after sending. While it is
  shown in clear, the screen cannot be captured.
- The Chromecast presents a self-signed certificate that nobody can verify. The app accepts it **only**
  for that address, on that Wi-Fi, and only that same certificate for the rest of the session; nothing
  is changed in the phone's global settings. The password is encrypted with the device key anyway.
- TLS 1.2 or 1.3 first; if the handshake fails, a second try with TLS 1.0/1.1 allowed (older devices).
  **Recent Android versions no longer allow TLS 1.0/1.1** (seen on an Android 17 emulator): if a
  Chromecast only spoke TLS 1.0, setting it up would need an older phone (it worked on Android 8.0).
  The real Chromecast used for the test was set up from an Android 17 phone, so that device accepts a
  TLS version recent Android still speaks. Other devices or software versions may differ: the
  "Details" line shows the version used.

## Limits

- Same limits as the script: no open network (without password), no hidden network, 2.4 GHz only.
- Unofficial local interface: it may change or not work with some Chromecast software versions.
- Some phones leave a Wi-Fi without Internet by themselves: the Android 10+ list avoids that problem.
- Built with `targetSdkVersion 34`. When targeting Android 17 (SDK 37), the app would also need the
  "local network" permission.

## Build it with your own key

No Gradle: `aapt2`, `javac`, `d8`, `zipalign`, `apksigner` (Android SDK build-tools 34.0.0 and
platform android-34, JDK 17 or later).

```
# once: create your own key, keep it safe and OUTSIDE this repository
keytool -genkeypair -keystore my-key.p12 -storetype PKCS12 -alias chromecast1 \
        -keyalg RSA -keysize 4096 -validity 36500

# build
export ANDROID_HOME=/path/to/android/sdk        # if not found by itself
export CC1_KEYSTORE=/path/to/my-key.p12
export CC1_KS_PASS_FILE=/path/to/a/file/with/the/password   # or CC1_KS_PASS
./build.sh                                       # -> build/chromecast1.apk
```

The password is given to `apksigner` with `file:` or `env:`: it never appears on the command line or
on screen. Just to try: `./build.sh --cle-locale` signs with a throwaway key created in `build/`.
An APK signed with another key cannot update one signed with this repository's key (and the reverse).

## Tests

```
sh tests.sh        # on the computer: "N passed (bons), M failed (mauvais)", exit code 0 when all pass
```

Needs a JDK, `python3` and `openssl`. It runs the app logic on the computer (Java, no Android classes):
base64, JSON, the network list, the RSA key in both forms (PKCS#1 and SubjectPublicKeyInfo) and the
encryption (**decrypted by the `openssl` command**, independently of the app), HTTP replies,
certificate pinning, and the **whole dialogue** against the fake Chromecast of `../tests/`
(`tests/fausse_pour_java.py` starts it), including an old device speaking TLS 1.0 only.

Test build for the emulator: `./build.sh --essai` gives `build/chromecast1-essai.apk` (other package
name, never published). Only this build can aim at the computer seen from the emulator (10.0.2.2):

```
python3 -B tests/fausse_pour_java.py /tmp/somewhere --serveur      # prints the port
adb install -r build/chromecast1-essai.apk
adb shell am start -n fr.stevecolinet.chromecast1.essai/fr.stevecolinet.chromecast1.MainActivity \
    --es hote 10.0.2.2 --ei port PORT --es reseau defaut      # or: wifi, fenetre (with --es prefixe AndroidWifi)
```

The published APK always aims at 192.168.255.249:8443.

## What was tested

- **On the computer**: `tests.sh`, 30 passed, 0 failed.
- **Real phone, real Chromecast**: version 1.0 from `apk/`, on a Pixel 8a (Android 17), with a 1st
  generation Chromecast after a factory reset: the setup worked. Not noted during that test: the
  "Details" line (TLS version), and which way the phone joined the Chromecast's Wi-Fi.
- **Android 17 emulator**, test build, against the fake Chromecast: the whole setup in the three ways
  (default network; app bound to the Wi-Fi network; Android's Wi-Fi list, using the emulator's own
  Wi-Fi network instead of a Chromecast one, obtained without location permission); the fake device
  received the right password; screen capture blocked while the password is shown; rotation; the
  password never appears in the Android log. TLS 1.0 fallback: **not possible** on Android 17.
- **Android 8.0 emulator** (English): setup with the Wi-Fi joined by hand, and TLS 1.0 fallback.
- The "Check" button was run once on an emulator whose network reached a real local network: it listed
  the Cast devices there. It was not tested against a Chromecast just set up.
- **Not tested**: other real phones and other Android versions on real hardware, phone makers'
  variations, the "Check" button right after a real setup.

## Screenshots

Made on the emulator against the fake Chromecast (invented network names), in French:
[1](captures/1-depart.png), [2](captures/2-nom-et-reseaux.png), [3](captures/3-mot-de-passe.png),
[4](captures/4-fin.png).

## Files

| File | Role |
|---|---|
| `app/src/main/java/.../MainActivity.java` | the screen and its steps |
| `.../ReseauChromecast.java` | get the Chromecast Wi-Fi network (Android list, or joined by hand) |
| `.../Appareil.java` | dialogue with the Chromecast (`/setup/...`) |
| `.../ClientHttps.java` | small HTTPS client: Wi-Fi bound socket, pinned certificate, TLS fallback |
| `.../CleRsa.java` | read the public key, RSA PKCS#1 v1.5 encryption |
| `.../Reseaux.java`, `Json.java`, `Base64Simple.java` | network list, JSON, base64 |
| `.../Verification.java` | optional check (Android `NsdManager`) |
| `app/src/main/res/values/`, `values-fr/` | English and French texts |
| `build.sh`, `tests.sh`, `version.properties` | build, tests, version |
| `tests/fausse_pour_java.py` | starts the fake Chromecast of `../tests/` for the tests |
| `apk/` | signed APK |

The app name is in `app/src/main/res/values*/strings.xml` (`app_name`).
