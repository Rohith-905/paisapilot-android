# Verification

Run `gradle testDebugUnitTest lintDebug assembleDebug` on JDK 17 with Android SDK 36 and Build Tools 35.0.0. Run `gradle connectedDebugAndroidTest` with a fresh Android emulator or test device.

## Observed runs

- Standalone JUnit run using the Kotlin compiler bundled with Gradle 8.13 passed 7 ledger tests.
- Standalone JUnit run with actual Room annotation dependencies passed 14 domain tests. These covered synthetic SMS/app notifications, account-aware duplicate matching, user-defined merchant rules, CSV statement validation, ledger results, and backup cipher round-trip and tamper detection.
- Initial local Gradle build failed resolving the Android Gradle Plugin via Google Maven. A local HTTP relay advanced dependency resolution. The installed Java runtime lacked javac, so the full build ran on the hosted JDK 17 runner.
- GitHub Actions run 46301531459 failed in Android setup when a legacy setup action requested the retired SDK Tools package. Run 46301678955 reached the direct SDK step, which failed because sdkmanager was absent from PATH. The workflow was changed to resolve sdkmanager under ANDROID_HOME.
- GitHub Actions run 46301821172 compiled Room/Hilt stubs, then failed because Android PdfDocument requires explicit close rather than Kotlin Closeable.use. The export lifecycle was corrected.
- GitHub Actions run 46302163218 passed compilation, unit tests and APK assembly. Lint required an optional telephony hardware declaration for the SMS permissions. The manifest now declares telephony optional.
- GitHub Actions run 46302451147 passed Android compilation, 14 unit tests, lint, APK assembly and signature verification. Android 10 ran 3 instrumentation tests successfully. The independent download matched SHA-256 a7af72fb310d39397afeb413308d5ad5141fbf6a803cec822ad3ad82ecdb89a9 and verified with APK Signature Scheme v2.
- GitHub Actions run 46302915575 passed compilation, unit tests, lint, and all four Android 10 emulator tests. Covered permission-free launch, onboarding and manual posting through the UI, persistence through Room reopen, a v1-to-v2 migration, and PDF/XLSX/CSV export structure. The application source in this run matches the released preview.

## Device checklist

1. Install a verified APK and open in airplane mode. Configure an account and post a transaction.
2. Restart the app and verify data and selected theme. Check light/dark layouts and large text.
3. Deny SMS and notification permissions and verify manual posting and browsing. Enable supported sources separately and send synthetic alerts. Test repeated references and similar legitimate payments.
4. Export each report format and open it in a compatible viewer. Save an encrypted backup, verify a wrong passphrase fails, then restore and compare accounts, entries, obligations and settings.
5. Check notifications after background restrictions, reboot and permission changes. Verify Android's permissions for sideloaded apps on the target phone.
