# HisabPro

HisabPro is an Android bookkeeping and billing app. GST billing is intentionally excluded.

## Currently implemented
- Local SQLite storage for products, parties and transactions
- Sales, purchases, returns, payment-in and payment-out entries
- Stock updates for transactions and manual stock adjustments
- Customer and supplier ledgers
- Dashboard totals, CSV export and PDF transaction receipts
- Manual JSON backup and restore through Android's document picker (the user can choose Google Drive as the save location)
- Business profile details for receipts

## Still in development
- Firebase Google sign-in and account-based access
- Direct Google Drive integration and automatic/managed cloud backup
- Multi-item invoices, richer product/party editing and expanded reports
- Full device testing and release signing

## Build
The GitHub Actions workflow builds a debug APK with JDK 17 and uploads it as the HisabPro-debug artifact.

Open this repository in Android Studio with JDK 17 and Android SDK 35 installed to build locally. The current debug APK is for testing; it is not a Play Store release build.
