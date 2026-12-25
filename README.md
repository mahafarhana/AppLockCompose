# AppLock (Play Console Ready Android Studio Project)

## How to Open & Run
1. Unzip this folder (`AppLockCompose`).
2. Open **Android Studio** -> **File -> Open** -> select the `AppLockCompose` folder.
3. Wait for Gradle Sync to finish (uses Gradle 8.11.1, AGP 8.8.2, Kotlin 2.1.20, targetSdk 35, Jetpack Compose BOM).
4. Note before publishing on Google Play: update `applicationId` in `app/build.gradle.kts` (currently `com.applock.securevault`) to your own unique reverse-domain package ID.
5. Click **Run** on an Android device or emulator (API 26+).

## Release Signing (.jks) for Google Play Console
For security, no shared private `.jks` is pre-bundled. Generate your own private release keystore using either option:
- **Option A (Script included)**:
  - Windows: run `create-release-keystore.bat`
  - macOS/Linux: run `chmod +x create-release-keystore.sh && ./create-release-keystore.sh`
  This creates a unique `app/applock-release.jks`, a random password, and `keystore.properties`, then run `./gradlew bundleRelease`.
- **Option B (Android Studio UI)**:
  - Click **Build -> Generate Signed Bundle / APK -> Android App Bundle -> Create new...**

## First Run
There are no default credentials. On first launch you create your own 4 to 6 digit PIN, entered twice.
- AppLock always asks for your unlock method when you open it.
- Changing a PIN, pattern or password asks for your current one.
- After 5 wrong attempts there is a 30 second wait, which doubles with each further wrong attempt up to 15 minutes.
- The PIN is the backup when fingerprint does not work. A forgotten PIN cannot be recovered.

## Required Runtime Permissions
Open the **Permissions** tab inside the app to grant:
- Display Over Other Apps (instant zero-branding lock overlay)
- Usage Access or Accessibility Service (foreground app detection)
- Notifications & Battery Optimization settings
