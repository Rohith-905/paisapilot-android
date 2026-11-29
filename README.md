# PaisaPilot

An Android 10+ personal finance tracker for INR. Data is stored per installation. The app uses offline rules and runs without an account, remote services, analytics or ads.

## Install

Download [PaisaPilot.apk](https://github.com/Rohith-905/paisapilot-android/releases/download/v0.1.0-preview.1/PaisaPilot.apk) from the debug preview release. For later CI builds, open the Android verification workflow in GitHub Actions and select a successful run. Download and unzip the **PaisaPilot** artifact, then open **PaisaPilot.apk** on Android. When the installer asks, allow installation from the app that opened the file. Optional SMS and notification controls are in **More → Settings**.

Debug APKs from separate clean runners can have different signing keys. Export an encrypted backup before uninstalling an APK signed with a different key. Signed releases can update an existing signed release when the signing key, application ID and version rules match.

## Build and verify

Use JDK 17, Gradle 8.13, Android SDK 36 and Android Build Tools 35.0.0.

```sh
gradle testDebugUnitTest lintDebug assembleDebug
gradle connectedDebugAndroidTest
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. The workflow verifies its signature and exposes it as `PaisaPilot.apk`. The manual workflow supports an optional Android 10 emulator. Version tags publish the verified artifact to GitHub Releases. For signed distribution, configure the repository secrets `PAISA_KEYSTORE_B64`, `PAISA_STORE_PASSWORD`, `PAISA_KEY_ALIAS` and `PAISA_KEY_PASSWORD`. Keep a private, recoverable copy of the signing key.

## Daily use

Set opening balances in onboarding. Use an ATM withdrawal, internal transfer or card repayment to move money between tracked accounts. Refunds reduce recorded expenses. Calculated balances use the ledger and opening balances. Bank-reported balances include their alert date when available.

Category overrides can be saved for future transactions with the same merchant. Financial planning records keep manually entered target, progress and due-date values. Recording a payment in the ledger and marking a reminder paid are separate actions. Subscription due dates can be advanced by one month. Investment values are entered manually.

Historical SMS import uses the selected date range and explicit permission. If you add transactions from before your opening balance date, adjust the opening balance to the amount just before the earliest included transaction. The review inbox accepts supported pasted text and normalized CSV statements with the columns `date,direction,amount,merchant,reference,masked`. Dates use YYYY-MM-DD, direction uses debit or credit, and amount uses rupees.

## Limits

Bank message templates and payment app package names vary. Matching uses an allowlist and synthetic fixtures. Review messages before relying on automatic balances. Android and the installing app can restrict SMS and notification access. WorkManager reminders follow Android background limits.

Gmail OAuth is a future optional integration. It would require explicit authorization, constrained scopes and an online path. The current app supports pasted bank email transaction text offline.

See [PROGRESS.md](PROGRESS.md), [TESTING.md](TESTING.md) and [SECURITY.md](SECURITY.md).
