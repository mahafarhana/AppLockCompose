# Play Console: text and answers to copy

## Main store listing
**App name (30 characters max)**
AppLock: PIN & Fingerprint

**Short description (80 characters max)**
Lock your apps with a PIN, pattern, password or fingerprint. Works offline.

**Full description**
Keep your private apps private. AppLock asks for your PIN, pattern, password or fingerprint before a locked app can be used.

FEATURES
• Lock any app that has an icon on your home screen
• Unlock with a PIN, pattern, password or fingerprint
• Choose when apps lock again: right away, when the screen turns off, after 30 seconds or after 5 minutes
• Waiting time after 5 wrong attempts
• Shuffled PIN keypad and hidden pattern lines
• Hides AppLock from screenshots and recent apps

PRIVATE BY DESIGN
• No internet access, no ads, no tracking
• Your PIN, pattern and password never leave your phone

PERMISSIONS
• Display over other apps: shows the lock screen
• Usage access: knows which app was opened
• Accessibility service (optional): AppLock uses the AccessibilityService API only to know which app opens, so the lock screen appears sooner. It does not read your screen or collect any data.

Please remember your PIN. AppLock has no internet access, so a forgotten PIN cannot be recovered.

**Category:** Tools

## App content
| Form | Answer |
|---|---|
| Privacy policy | The public link to your privacy policy |
| Ads | No, my app does not contain ads |
| App access | All functionality is available without special access. The user creates a PIN on first launch |
| Target audience | 18 and over |
| Data safety: does your app collect or share user data? | No |
| Government, financial or health app | No |
| Advertising ID | No |

Answer the content rating questions truthfully: the app has no violence, no user content, no purchases and no location sharing.

## Accessibility API declaration
**Is it an accessibility tool?** No

**Why do you use it?**
AppLock lets users lock apps they choose. The service listens only for window state changes to learn the package name of the app that opened, so the lock screen appears before the app can be used. It cannot retrieve window content (canRetrieveWindowContent is false) and performs no actions. No data is collected, stored or shared. It is optional: Usage Access is the main method. The app shows a disclosure and asks for consent before opening Accessibility settings.

**Video:** record Permissions > Accessibility Service > Grant, the disclosure, Agree, turning the service on, then opening a locked app.

## Foreground service declaration (specialUse)
**What does it do?**
Keeps the app lock running. It watches which app is opened and shows the lock screen over apps the user locked.

**Why must it run continuously?**
If it were delayed or stopped, locked apps would open without a lock. No other foreground service type covers this. The user starts it by setting up AppLock, and a notification shows while it runs.

**Video:** record the notification, then opening a locked app and unlocking it.

## Release notes (1.1.1)
Fixed: locked apps could open without a lock on some phones when fingerprint was used. The app is now hidden while the fingerprint screen opens. Added setup help for Xiaomi, Redmi and POCO phones.
