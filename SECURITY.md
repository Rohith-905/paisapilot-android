# Security and privacy

PaisaPilot bundles no network client, uses no Internet permission, and has no account or analytics. Room and DataStore use the Android application sandbox. Manifest backup and data extraction rules exclude app data from platform cloud and device-transfer backups.

The SMS receiver requires the Android broadcast permission and an opt-in setting. Historical read access requires a separate consent screen. Notification ingestion checks the app package allowlist before reading notification text and requires Android listener access plus independent in-app opt-in. Raw SMS and notifications stay out of storage and logs. Synthetic examples are used for tests.

Local backups use AES-256-GCM with a randomized 96-bit nonce and a 16-byte salt. PBKDF2-HMAC-SHA256 derives the key with 600,000 iterations. The version header is authenticated. Restore validates encrypted content before changing Room and restores settings separately, with automatic tracking paused. Room remains protected by the device sandbox and device encryption.

CSV, PDF and XLSX contain financial data. Pick a trusted destination when sharing. The app guards CSV text cells against formula interpretation. Delete all data removes the ledger and local report cache. Previously exported copies are independent.

Signing keys stay outside Git. The tagged release workflow reads optional signing material from secrets and verifies the delivered APK signature.
