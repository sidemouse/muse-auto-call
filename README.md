# Auto Call for Muse

One job: when the Muse app opens by voice, tap the Call button so a voice
call starts by itself — hands-free, while driving.

Current release: v1.1992 (version code 31). Download the signed APK from
https://peoplesoftware.app/auto-call.html — sideload only, no Play Store
listing. Full instructions are in the PDF linked on that page.

## How it works

- Say "Hey Google, call Liliana" (or "open Muse app") — any combination of
  open/call and Muse app / Liliana / Lilliana / Leilani works.
- The app watches for Muse (`com.facebook.aura`) coming to the foreground
  and only acts on a voice open: it looks for a voice signal in the 12
  seconds before Muse opens — a Bluetooth SCO voice link from a headset,
  or the Assistant's recording signal, heard through the headset mic or
  the phone mic.
- Opening Muse by hand never starts a call.
- It finds the Call button by its on-screen label and taps it, then drops
  back to Home when the call ends.
- "Call [name]" goes through a placeholder contact (555-0199) the app
  watches for; while Google Maps is navigating it cancels the cellular
  call and opens Muse over Maps instead.
- Works with a trucker's headset (one ear + mic), any Bluetooth radio, or
  just the phone.

## First launch: safety consent

On first launch the app shows its Safe Driving & Terms of Use and asks you
to agree before it does anything. The terms can be re-read any time from
Advanced → Safety Terms. Use it responsibly — don't let it distract you
while driving.

## Permissions — what they are for

- Accessibility service: watches for Muse coming to the foreground and
  taps the Call button. Android will ask you to allow restricted settings
  for it — see [docs/restricted-settings.md](docs/restricted-settings.md).
- Call redirection role: intercepts the placeholder "call Liliana" so it
  opens Muse instead of dialing.
- Microphone: lets the voice gate see when the Assistant is listening via
  the phone mic. The app never records or stores audio — it only watches
  for the Assistant's recording signal.
- Display over other apps: fallback so the call can be launched from the
  background.
- Bluetooth: checks whether a headset is connected when "Require Bluetooth
  headset" is on.

## Privacy

The app collects nothing. Nothing leaves the phone. No account, no
analytics, no ads.

## Features

- Voice launcher names: five pre-declared launcher slots (Muse, Muse App,
  Liliana, Lilliana, Leilani), off by default, plus type-a-name dynamic
  shortcuts ("open [name]").
- Typed names stick between updates.
- Home-screen widget showing whether the service is on.
- Turn-it-off shortcuts that open the right Settings screen.
- Speaker icon mutes/unmutes the door whoosh sound.

## Install

1. Download the APK from https://peoplesoftware.app/auto-call.html.
2. Install it (sideload — allow install from your browser/files app if
   asked).
3. Open the app, agree to the safety terms, and follow the setup steps:
   grant the permissions, set the call redirection role, enable the
   accessibility service (see
   [docs/restricted-settings.md](docs/restricted-settings.md) if Android
   blocks it).
4. After every app update, re-enable the accessibility service and
   re-allow restricted settings — Android switches them off on update.

## Build it yourself

Requires JDK 17 and Android SDK 34 (build-tools 34.0.0).

- Standard Gradle build: `./gradlew assembleDebug` (minSdk 26, targetSdk
  34, no dependencies).
- Or the manual pipeline, which is how the releases here were built:
  `KEYSTORE_PASS=<your keystore password> ./build-manual.sh` (signs with
  a `debug.keystore` you generate yourself with keytool), or
  `./build-manual-release.sh` for an unsigned APK you sign yourself with
  your own release keystore.
- `synth-whoosh.py` regenerates the door whoosh sound (pure synthesis, no
  samples) into `app/src/main/res/raw/whoosh.wav`.

## License

MIT — see LICENSE. Not affiliated with or endorsed by Meta.
