# Google Play listing kit

Everything you need to paste into Play Console. Listing text and graphics live in `fastlane/metadata/android/en-US/`.

## Store listing

| Field | Value |
|---|---|
| App name | Relay |
| Short description | `fastlane/metadata/android/en-US/short_description.txt` (80 characters) |
| Full description | `fastlane/metadata/android/en-US/full_description.txt` |
| App icon (512×512) | `fastlane/metadata/android/en-US/images/icon.png` |
| Feature graphic (1024×500) | `fastlane/metadata/android/en-US/images/featureGraphic.png` |
| Category | Communication |
| Privacy policy URL | https://github.com/Paradox-ultra/relay/blob/main/PRIVACY.md |
| Contact | Your email (required), website https://github.com/Paradox-ultra/relay |

**Screenshots (you need at least 2):** take them on your phone with a placeholder number such as `+91 98765 43210` saved, not your real one. Good shots:
1. Home screen with **Forwarding** on.
2. The "Forward to" list with two saved numbers.
3. The notification shade showing "Tap to turn off".

## Permissions declaration form (SMS)

- **Core functionality:** Cross-device synchronization or transfer of SMS or calls.
- **Description to paste:**
  > Relay's sole purpose is forwarding a user's calls and SMS from one of their phones to another phone they own. When the user turns forwarding on, RECEIVE_SMS is used to receive each incoming text and SEND_SMS resends it to the destination number the user saved and selected. Nothing is sent anywhere else. The app has no INTERNET permission, so message content never leaves the device except as the forwarded SMS. Forwarding is off by default, and a persistent notification shows when it is active, with a one-tap way to stop it.
- **Video:** record a 30 to 60 second screen recording: add a number, turn Relay on, receive a test SMS, show it arriving on the second phone, then tap the notification to stop. Upload it unlisted to YouTube and paste the link.

## Foreground service declaration (special use)

> A foreground service runs only while the user has forwarding turned on. It watches charger connect and disconnect events, so "only while charging" mode can switch carrier call forwarding on and off, and it shows the persistent status notification with a tap-to-stop action.

## Data safety form

- Data collected: **No**. Nothing is sent to the developer or any third party.
- Data shared: **No**. Forwarded SMS go to a number the user picked, on the user's request, which Google treats as user-initiated transfer, not sharing.
- Encrypted in transit: not applicable (no network).
- Users can request deletion: Yes, by clearing app storage or uninstalling.

## Content rating and audience

- Questionnaire: Utility, no objectionable content → rated Everyone / 3+.
- Target audience: 18+ (avoids the extra rules for apps aimed at kids).

## Build to upload

Play needs an **AAB** signed with *your* upload key, not the GitHub APK. When you're ready:
1. Create an upload keystore in Android Studio (**Build → Generate Signed Bundle**). Keep the file and passwords safe and never put them in chat.
2. Add them as GitHub repo secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
3. Ask Claude to add a `bundleRelease` job that uses those secrets. The workflow will then attach `Relay.aab` to each release.

The $25 Play developer account and the review itself have to be done from your Google account. Expect a few days for the SMS permission review.
