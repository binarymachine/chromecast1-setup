# Chromecast 1st generation: Wi-Fi setup without the app (unofficial)

*Version française : [LISEZMOI.md](LISEZMOI.md)*

A small Python script that connects a **1st generation Chromecast** to a Wi-Fi network from a
computer (Mac, Windows or Linux). It talks directly to the Chromecast while it broadcasts its
temporary Wi-Fi "ChromecastXXXX".

It asks for:
- the name to give to the Chromecast;
- the Wi-Fi network to connect it to (picked from the list of networks the Chromecast sees);
- the password of that network (hidden input).

Nothing to install besides Python: the script only uses the Python standard library.

**Unofficial.** Not affiliated with, endorsed by or supported by Google. It uses the local setup
interface of the device, which is not documented and comes with no guarantee.

## Why

Google no longer supports the 1st generation Chromecast. The device itself can still work. On the
Chromecast this script was written for, the app no longer offered to set it up, so it could not be
put on a Wi-Fi network anymore.

A device that works should not be thrown away because its setup app has moved on. When a product
leaves an app, a small standalone configurator should stay available. This is one.

## Android app

The folder [`android/`](android/) holds an Android app ("Revive Cast", « Seconde vie Cast » in French) that
does the same setup from a phone, with its
sources and a signed APK (`android/apk/`). It was tested on emulators, then on a real phone
(Pixel 8a, Android 17) with a real 1st generation Chromecast after a factory reset: the setup worked.
See [android/README.md](android/README.md).

## What you need

- Python 3.8 or newer. Nothing else to install.
- If Python is missing, get it from https://www.python.org/downloads/
  (on Windows, tick "Add python.exe to PATH" during the installation).
- A computer with Wi-Fi, and the Chromecast plugged into the TV.
- A 2.4 GHz Wi-Fi network with a password (the 1st generation Chromecast does not see 5 GHz).

## Run it

Open a terminal in the folder of the script, then:

| System | Command |
|---|---|
| Mac | `python3 chromecast1_setup.py` |
| Linux | `python3 chromecast1_setup.py` |
| Windows | `py chromecast1_setup.py` or `python chromecast1_setup.py` |

Messages are in French when the system is in French, in English otherwise.
Force a language with `--lang en` or `--lang fr`.

## Steps

1. **Setup screen**: if the TV does not show it, the script explains the factory reset
   (hold the button of the Chromecast for at least 25 seconds).
2. **Temporary Wi-Fi**: connect the computer to the network "ChromecastXXXX" (XXXX = digits shown
   on the TV). The system will probably say "no Internet": this is expected.
   - Mac: Wi-Fi icon at the top right.
   - Windows: network icon at the bottom right, then "Connect".
   - Linux: network icon, or in a terminal (NetworkManager):
     ```
     nmcli device wifi list
     nmcli device wifi connect ChromecastXXXX
     ```
   Turn off any VPN during the setup.
3. **Check**: the script contacts the Chromecast (a few attempts) and shows its name and version.
4. **Name**: the current name is offered; press Enter to keep it.
5. **Network**: the Chromecast scans for networks and the script shows a numbered list.
   Type the number or the exact name.
6. **Password**: typed twice, nothing is shown. It is never displayed nor written to a file.
   It is encrypted with the key of the Chromecast before it is sent.
7. **Sending**: name, network and encrypted password.
8. **End**: wait one or two minutes, then reconnect the computer to your usual network.
   On the TV, the setup screen should give way to the Chromecast home screen with its name.
   If the setup screen comes back, the network or the password was wrong: run the script again.

Stop at any time with Ctrl+C.

## Optional check afterwards

Once the computer is back on your usual network:

```
python3 chromecast1_setup.py --verifier      (Mac, Linux)
py chromecast1_setup.py --verifier           (Windows)
```

A connected Chromecast announces itself on the local network ("Google Cast" announcements, mDNS).
The script asks for a few seconds and shows:
- the Chromecasts found: name, model, IP address;
- separately, the other cast devices seen (speakers, TVs...): if they answer and the Chromecast
  does not, the search works and the Chromecast is off, still starting, or on another network.

If nothing answers, it does not mean the setup failed (firewall, guest Wi-Fi, device isolation...):
look at the TV or try casting from a phone.

## Exit codes

| Code | Meaning |
|---|---|
| 0 | Done, or stopped on request (factory reset not done) |
| 1 | The Chromecast does not answer |
| 2 | No public key, empty or unconfirmed password (also: mistyped option) |
| 3 | Network scan impossible, or unexpected answer |
| 4 | Chosen network not in the list |
| 5 | Unreadable Chromecast key, or password too long for that key |
| 6 | The Chromecast refused the setup |
| 7 | `--verifier`: no Chromecast answered (not necessarily a failure) |
| 130 | Stopped with Ctrl+C |

## Security: why the certificate is not verified

The Chromecast presents a self-signed certificate: no computer can verify it. The script therefore
turns that verification off. This is acceptable here because:
- the exchange happens on the temporary Wi-Fi of the Chromecast, between the computer and the device;
- the Wi-Fi password is encrypted (RSA) with the public key of the Chromecast before it is sent anyway.

If the Chromecast refuses the modern secure connection, the script tries again with settings that
old devices accept (older TLS versions and cipher suites).

The password is asked with hidden input. It is never printed, logged or saved.

## Limits

- Unofficial local interface, no guarantee. It may change or not work depending on the software
  version of the Chromecast.
- Open networks (no password) and hidden networks (not in the list) are not handled.
- 2.4 GHz networks only (a limit of the device).

## What was tested, and what was not

- **Tested on a real 1st generation Chromecast**, from a Mac: factory reset, then setup with the
  script; the Chromecast joined the network.
- **Tested** on a Mac (macOS, Python 3.9, LibreSSL 2.8.3) against a **fake** Chromecast running on
  the computer (folder `tests/`): 1024 and 2048 bit keys in two formats, passwords with accents or
  63 characters long, choice by number and by name, errors, French and English, an old device
  limited to TLS 1.0, the script run in a real terminal. The password received by the fake
  Chromecast is decrypted by the `openssl` command, independently from the script.
- `--verifier`: tested against fake local announcements, and on a real home network: with the
  Chromecast off, the search finds none (it sees the other cast devices); with it on, it finds it.
- **Not tested** on a real Windows nor on a real Linux.

## Tests (for developers, Mac or Linux)

```
sh tests/tester.sh
```

The `openssl` command is required. Test keys and certificates are created in a temporary folder
(or the one given by the `ESSAIS_TMP` variable), then deleted. The output ends with
"N bons, M mauvais" (N passed, M failed). Code comments and test names are in French.

## About

Written by Steve Colinet, with Claude (an AI made by Anthropic) as co-author. Maybe that is one of
the uses of AI for tomorrow: keeping alive things we would otherwise have thrown away.

## Licence

MIT, see [LICENSE](LICENSE).

Chromecast and Google Home are trademarks of Google LLC. This project is not affiliated with Google.
