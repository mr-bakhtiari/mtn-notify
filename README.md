# MTN notify

An Android 14+ app for monitoring an MTN Irancell Outlook Web App mailbox and calendar.

## Features

- Outlook Web App Forms Based Authentication using `user@mtnirancell.ir`
- Encrypted credential storage backed by Android Keystore
- Recent email list grouped by normalized subject and ordered by latest message
- Calendar meetings grouped by day
- Background refresh using WorkManager
- Notifications for new emails and newly added meetings
- Configurable meeting reminders
- Authenticated in-app WebView for opening email and meeting details
- Offline display of the last successful synchronization
- English, left-to-right interface

## Requirements

- Android 14 or newer (`minSdk 34`)
- JDK 17
- Android SDK 35
- Network access to `https://mail.mtnirancell.ir`

## Build

```powershell
./gradlew.bat assembleDebug
```

The debug APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Background behavior

Periodic synchronization uses Android WorkManager. Android enforces a minimum periodic interval of 15 minutes and may defer background work under battery or Doze restrictions. For more reliable checks, allow unrestricted battery usage for the app.

Meeting reminders are scheduled as individual one-time WorkManager jobs whenever the calendar is synchronized. Set the reminder value to `0` in Settings to disable them.

## Security

- Credentials are encrypted with AES/GCM using a key stored in Android Keystore.
- Android backup is disabled for the application.
- Credentials and session cookies are sent only to `mail.mtnirancell.ir` over HTTPS.
- Invalid TLS certificates are not accepted.
- Local SDK paths, build outputs, APK files, and credentials are excluded from Git.

## Notes

The app uses the same OWA form login and JSON service as the organization's webmail because direct EWS access is not available to regular mailbox accounts.
