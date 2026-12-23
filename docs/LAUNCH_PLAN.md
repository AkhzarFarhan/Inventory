# Launch plan: ShopLedger for 100 shops

Goal: a shopkeeper gets the app, sets it up in Hindi or English within two minutes, bills the first customer the same day,
and never loses the shop's data.

## Decide first: how shops get the app

| | Google Play | APK by link or WhatsApp |
|---|---|---|
| Install | One tap, no warnings | "Unknown sources" warnings, varies by phone |
| Updates | Automatic | The app offers the update; the owner taps Install |
| Google checks | Developer account. A new personal account must first run a test with 12 people for 14 days in a row | From 2027 Android asks for a verified developer for APKs too. Until you are verified, installing means extra steps and a wait of about a day |
| Cost | One-time registration fee | None in the app itself |

**Recommendation: Google Play for the 100 shops, the APK for the first pilot shops.** The pilot shops can be the 12 testers.
The code builds both editions: `direct` (APK, updates itself) and `play` (no self-update, as Play requires).

A shop cannot switch between the two editions without a reinstall if they are signed with different keys. When you create
the app in Play Console, choose to **use your own existing signing key** (the one from step 1 below). Then both match.

Rules checked in December 2026; look again before you register:
[target API level](https://support.google.com/googleplay/android-developer/answer/11926878),
[testing for new personal accounts](https://support.google.com/googleplay/android-developer/answer/14151465),
[developer verification](https://developer.android.com/developer-verification/guides),
[install permission](https://support.google.com/googleplay/android-developer/answer/12085295).

## What only you can do

### 1. Create the signing key (10 minutes, needed before any release)

Until now releases were signed with `debug.keystore`, which is public in this repository. Anyone could build a fake update
that phones accept. Releases now stop unless a private key is set. On your own computer:

```bash
keytool -genkeypair -v -keystore shopledger-release.jks -alias shopledger -keyalg RSA -keysize 4096 -validity 10000
```

Keep the file and its password in two safe places. **If you lose them, no shop can ever be updated again.** Never put them
in this repository.

Turn the file into text:

```bash
base64 -w0 shopledger-release.jks > key.txt
```

(On a Mac: `base64 -i shopledger-release.jks -o key.txt`.)

In GitHub: Settings, Secrets and variables, Actions, add these **secrets**, then delete `key.txt`:

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | the text in `key.txt` |
| `RELEASE_KEYSTORE_PASSWORD` | the keystore password |
| `RELEASE_KEY_ALIAS` | `shopledger` |
| `RELEASE_KEY_PASSWORD` | the key password (usually the same) |

`debug.keystore` is also registered for the Ubiverse app in `google-services.json`. If Ubiverse releases use it, that app
has the same problem.

### 2. Give shops a support number

Add a GitHub Actions **variable** (not a secret) `SUPPORT_WHATSAPP`, for example `9198XXXXXXXX`. "Send problem report" in
Help then opens a WhatsApp chat with you. Without it, the owner picks an app to share the report. Use a business number: it
is visible inside the app.

### 3. Move the existing installs (once)

The new key cannot update old installs. On each phone that has the app today:

1. Open the old app, More, Backup, and export a backup to Google Drive or WhatsApp.
2. Remove the old app. This deletes the data on the phone, so step 1 must be done.
3. Install the new one and tap "Restore my backup" on the first screen.
4. Enter the shop name, UPI ID and PIN again. Old backups do not contain them; new ones do, except the PIN.

### 4. For Google Play

1. Register at Play Console and complete identity verification.
2. Put `docs/PRIVACY_POLICY.md` on a public web page (GitHub Pages is free) after filling in the contact line.
3. Data safety form: no data collected by you. Bills and backups leave the phone only when the owner shares them.
4. Upload the `.aab` from the workflow run ("play-bundle-and-mapping"), then start the closed test with 12 shops.

## Rollout

| Stage | Shops | Move on when |
|---|---|---|
| 1. Beside you | 2 or 3, different trades, you visit | A full day of billing without your help |
| 2. Pilot | 12 to 15, for 2 weeks | No lost data, every shop has saved a copy outside the phone, fewer than one support message per shop per week |
| 3. Launch | 50 | One week without a serious problem |
| 4. Full | 100 and more | |

Already tried with the release build on virtual phones (Android 10, 11 and 16): setup, a sale, the receipt with the keyboard
open, installing an update over the previous build with the data kept, last night's backup, and restoring a backup file after
a complete uninstall.

Check these on real phones in stage 1, because they cannot be tested without the hardware:

- Printing in Hindi and English on a 58 mm and an 80 mm Bluetooth printer.
- Scanning a barcode, and photographing a distributor's bill.
- Voice search in Hindi.
- Sending a receipt and a backup to WhatsApp and Google Drive, then restoring that backup on a second phone.
- Speed on a cheap phone with 2 or 3 GB memory.
- The in-app update: download, the "install unknown apps" question and the install itself.

First visit to a shop, about 10 minutes: install, setup with the shop type and PIN, sell one practice item together, remove
the practice items, add the 10 best-selling items, enter the UPI ID and test it with ₹1, save the first copy to Google Drive.

## Known limits

- **One phone per shop.** Phones do not share data yet. This is the largest missing piece from the design
  (`docs/superpowers/specs/2026-11-19-data-core-ledger-design.md`, "Cloud & accounts") and needs its own Firebase project.
  Do not promise it to shops that have two counters.
- The photo reader reads English letters only, not Hindi bills.
- A customer account cannot be deleted or merged. If a customer asks for their data to be erased, there is no button for it.
- The whole item list and all bills are kept in memory. This is fine for a few thousand items; measure before a wholesale
  shop with 10,000 or more items joins.

## Making a release

Merging to `main` tests, builds, signs and publishes. For a named version with a note for shopkeepers: Actions, "Test &
Release ShopLedger", Run workflow. The version code is the number of commits, so it always goes up. Keep the `mapping` files
of each release: without them a problem report from a shop cannot be read.
