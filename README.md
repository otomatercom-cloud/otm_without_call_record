# Otomater Calls Lite (Android)

Same as Otomater Calls, **without call recordings**. It sends only the call log (number, direction, time, duration)
of lead numbers to Odoo `custom_leads_19`, and shows the Call Center + notifications.
It never reads audio files and asks for no storage / audio / "all files" permission.

Package id `com.otomater.callslite` - it can be installed next to the normal Otomater Calls app.
The Odoo server needs no change.

## Build the APK (no Android Studio needed)
GitHub > Actions > "Build APK" > Run workflow (it also runs on every push) > download artifact `OtomaterCallsLite-apk`.

## Set up each phone
1. In Odoo: Leads Management > Phone App Key > Make my key, copy the key.
2. Open the app: enter the Call Center address, the Odoo address and the key, then press buttons 1 to 4 in order.
