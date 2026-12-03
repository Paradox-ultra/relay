<p align="center"><img src="docs/icon.png" width="96" alt="Relay icon"></p>

<h1 align="center">Relay</h1>

<p align="center">Forward calls and SMS from one Android phone to another. One switch.</p>

<p align="center"><a href="https://github.com/Paradox-ultra/relay/releases/latest"><b>Download the latest APK</b></a></p>

---

Carry one phone and leave the other at home or on the charger. Relay forwards that phone's calls and texts to the one you carry.

## Features

- **One switch:** turn it on and calls and messages go to your other number. Turn it off and they come back.
- **Only while charging:** optionally, forwarding switches on when the phone is plugged in and off when it's unplugged.
- **Saved numbers:** keep several destinations, add them by hand or straight from your contacts, and pick one before you start.
- **SMS remote control:** text `RELAY ON 1234`, `RELAY OFF 1234` or `RELAY STATUS 1234` from a saved number, and Relay replies with the result. Other senders and wrong PINs are ignored, three wrong PINs lock it for an hour, and the PIN is stored only as a salted hash.
- **Control the other phone:** with Relay on both phones, tap Turn on, Turn off or Status to text the other phone its command. Its reply shows up in the app.
- **Tap to stop:** tap the notification to turn forwarding off without opening the app.
- **Shortcuts:** one tap to Wi-Fi calling settings, the hidden Phone info screen (`*#*#4636#*#*`) and call settings.
- **Dual SIM:** choose which SIM's calls get forwarded.
- **Themes:** Auto, Light, Dark or AMOLED Black.
- **Small and native:** about 1.7 MB, written in Kotlin with Jetpack Compose, with no ads, analytics or network access.

## Requirements

- Android 14 or newer, on 32-bit or 64-bit phones.
- A carrier that supports call forwarding. Tested on Jio (VoLTE) with a Samsung phone.

## How it works

| | |
|---|---|
| **Calls** | Relay sends the standard GSM code (`**21*number#` to turn on, `##21#` to turn off) with `TelephonyManager.sendUssdRequest`. The phone's telephony stack handles it the same way as the call-forwarding screen in Settings, so the carrier does the forwarding and it keeps working even if the phone is off. |
| **Messages** | A broadcast receiver picks up each incoming SMS and resends it to the selected number as `sender:\nmessage`. |
| **Charging mode** | A foreground service watches charger connect and disconnect events, with a 4-second debounce. |

Relay only sends a code when the forwarding state actually changes.

## Install

1. Download `Relay.apk` from [Releases](https://github.com/Paradox-ultra/relay/releases/latest) and install it.
2. Grant Phone and SMS access. If the SMS permission is greyed out, open **App info → ⋮ → Allow restricted settings** and try again.
3. Tap **Keep running** in the app so the system doesn't pause it in the background.

## Build

```bash
./gradlew assembleRelease
```

Every push builds an APK with GitHub Actions and publishes it as a release. Release builds are signed with the debug key, so use your own key if you distribute it.

## Good to know

- Forwarded texts are sent as normal SMS from your plan.
- Call forwarding is stored on the carrier's side. If you uninstall Relay while forwarding is on, dial `##21#` to clear it.
- Your phone may show its own "Forwarding all calls" notification. That notification comes from the system, and you can hide it by long-pressing it.

## Privacy

Relay has no internet access and collects nothing. See [PRIVACY.md](PRIVACY.md).

## License

[MIT](LICENSE)
