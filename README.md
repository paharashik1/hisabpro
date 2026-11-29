# HisabPro

HisabPro is an Android bookkeeping and billing app. GST billing is intentionally excluded.

## Implemented
- Local SQLite storage for products, parties and transactions
- Sales, purchases, sales returns, purchase returns, payment received and payment made
- Automatic stock movement for transactions and manual stock adjustment
- Customer and supplier ledgers
- Dashboard totals, CSV export and PDF transaction receipts
- Business profile details for receipts
- Firebase Google account sign-in
- User-triggered backup to the app's private Google Drive folder and restore of the latest backup
- Manual JSON backup and restore using Android's file picker

## Google setup required
The Firebase project's Android configuration must contain a Web OAuth client ID. In Firebase Console, enable Google as an Authentication provider, configure the Android app's signing certificate fingerprints, and download the updated `google-services.json`. Enable the Google Drive API in the linked Google Cloud project. Until this is configured, the Google sign-in and Drive buttons cannot complete authentication.

Drive backup is manual (the user taps Backup); automatic scheduled backup is not included.

## Build
GitHub Actions builds a debug APK with JDK 17 and uploads it as the `HisabPro-debug` artifact. This debug APK is for testing, not a Play Store release build.

Open this repository in Android Studio with JDK 17 and Android SDK 35 installed to build locally.
