# Privacy Policy: Relay

_Last updated: 30 November 2026_

Relay is an open-source Android app by Chinmay Shastry ([Paradox-ultra](https://github.com/Paradox-ultra)). It forwards calls and text messages from your phone to a phone number you choose.

## What Relay accesses and why

| Permission | Why it's used |
|---|---|
| Phone (`CALL_PHONE`, `READ_PHONE_STATE`) | To send your carrier's call-forwarding code (`**21*number#` / `##21#`) and to let you choose which SIM to forward. |
| SMS (`RECEIVE_SMS`, `SEND_SMS`) | To read each incoming text and resend it to the number you chose, while forwarding is on. |
| Notifications | To show whether forwarding is on, with a tap to turn it off. |
| Run at startup / in background | To restore forwarding after a reboot and to react when the charger is plugged in or out. |

## What happens to your data

- **Nothing leaves your phone except what you ask for.** Incoming texts are resent as normal SMS through your mobile carrier, only to the number you selected and only while forwarding is on.
- **No servers.** Relay has no internet permission. It can't upload, sync or share data with the developer or anyone else.
- **Remote control (optional, off by default):** Relay reads incoming texts that start with `RELAY` to check for a command. It obeys only saved numbers with the correct PIN and replies by SMS to that number. Command texts are never forwarded. If you grant notification access, Relay also reads notifications from messaging apps (to catch commands sent as Chat/RCS messages). It acts only on text that is a RELAY command and doesn't store or send anything else.
- **Stored on your device only:** your saved numbers and names, your settings, a salted hash of your remote-control PIN (never the PIN itself), and a one-line status of the last action. Relay doesn't keep message content.
- **No ads, analytics, trackers or accounts.**

Your carrier handles call forwarding and SMS delivery under its own privacy policy.

## Deleting your data

Clear Relay's storage or uninstall the app to delete everything it stored. If forwarding is on when you uninstall, dial `##21#` to clear it at your carrier.

## Children

Relay isn't directed at children under 13.

## Contact

Open an issue at https://github.com/Paradox-ultra/relay/issues.
