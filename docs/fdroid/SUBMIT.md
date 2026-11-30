# Submitting Relay to F-Droid

F-Droid builds Relay from this repo's source and signs it with its own key. The store text, icon and changelogs come from `fastlane/metadata/android/en-US/` in this repo automatically.

## One-time submission (about 10 minutes)

1. Sign in at https://gitlab.com (or create an account).
2. Fork https://gitlab.com/fdroid/fdroiddata.
3. In your fork, add the file `metadata/app.relay.forward.yml`, using the contents of [`app.relay.forward.yml`](app.relay.forward.yml) in this folder.
4. Commit it to a new branch called `app.relay.forward`.
5. Open a merge request against `fdroid/fdroiddata` titled **New app: Relay**.
6. The CI pipeline test-builds the app. Reviewers usually reply within a few days to a few weeks, so watch the merge request for questions.

## After it's accepted

- To release an update, bump `versionCode` and `versionName` in `app/build.gradle.kts`, add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`, then push a tag like `v1.5`. F-Droid picks it up on its own (`UpdateCheckMode: Tags`).
- F-Droid installs use a different signature from GitHub APKs, so users can't switch between the two without uninstalling first.

## Notes for reviewers (paste into the merge request)

> Relay forwards calls (via standard GSM `**21*n#` codes sent with `TelephonyManager.sendUssdRequest`) and incoming SMS to a user-chosen number. It has no INTERNET permission, no trackers and no proprietary dependencies (AndroidX/Compose only). MIT licensed.
