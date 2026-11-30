# Relay

Forwards calls and SMS from this phone to your other phone. One switch, optional "only while charging" mode.

- Android 14+ (minSdk 34). Pure Kotlin, so it works on 32-bit and 64-bit phones.
- Jetpack Compose UI with a soft, neutral palette. Follows light/dark mode.

## How it works

| Piece | What it does |
|---|---|
| **Calls** | Sends your carrier's call-forwarding code (`**21*number#` on, `##21#` off) through the system phone stack on the SIM you pick. The carrier then forwards every call, even if this phone is off. |
| **Messages** | A receiver catches each incoming SMS and resends it to your other number as `sender:\nmessage`. |
| **Only while charging** | A foreground service watches the charger. Plug in and forwarding turns on. Unplug and it turns off (with a 4 s debounce). |
| **Switch off** | Sends the off code and stops relaying SMS. |

Codes are only sent when the state actually changes, so you won't get repeated carrier popups.

## Build

**Easiest:** push this folder to a GitHub repo. The included workflow (`.github/workflows/build.yml`) builds `Relay-apk` and you download it from the Actions tab.

**Locally:** open the folder in Android Studio and run it, or use `./gradlew assembleRelease`.
The APK ends up in `app/build/outputs/apk/release/`.

The release build is signed with the debug key so it installs directly. Use your own key before you publish it.

## First run

1. Enter your other number and turn the switch on. Allow Phone and SMS access when asked.
2. Tap **Keep running** so the system doesn't pause Relay (this matters on Xiaomi, Realme, Oppo and Vivo).
3. If SMS permission is greyed out (a sideloading restriction), go to App info, tap ⋮, choose **Allow restricted settings**, and then grant it.

## Notes

- **Carrier codes:** Standard (`**21*number#` / `##21#`) works on Jio, Airtel, Vi and BSNL. Your phone turns it into the same request its call settings send. Jio's `*401` code is dialled as a normal call and doesn't set forwarding, so it isn't offered.
- Forwarded SMS are normal outgoing texts, so your plan's SMS rates apply.
- Forwarding is stored on the carrier side. If you uninstall while it's on, dial `##21#` (or `*402` on Jio) to clear it.
- OTP verification of the destination number isn't included in this version.
