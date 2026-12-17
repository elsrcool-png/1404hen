# PS4 Host 1404 for Android

Android wrapper for the existing 1404hen HTTP host. Repository assets are downloaded from this public fork's main branch at build time and packaged as app assets. The Python server is retained; the Android adapter adds a controlled shutdown hook.

## Target device

- Motorola Moto G51 5G
- Android 12
- ARM64 (arm64-v8a)
- minSdk 24, targetSdk 32

## Build

1. Open this android-host directory in Android Studio.
2. Install Android SDK 36 and JDK 17.
3. Allow Gradle to sync and download the repository archive.
4. Build the debug APK from Build > Build Bundle(s) / APK(s) > Build APK(s).

The first build requires internet access because Gradle downloads the repository archive from this public fork. No exploit payload is generated or rewritten by the build task.

## Use

1. Install the APK on the Moto G51.
2. Connect the phone and PS4 to the same Wi-Fi network.
3. Tap INICIAR SERVIDOR and keep the foreground notification active.
4. Open the displayed http://PHONE-IP:1992/index.html URL in the PS4 browser.
5. Continue using the PC for FTP transfers as before.

## Implementation notes

- The original serve_1404.py and repository assets are copied into app-private storage.
- Python standard library provides the original threaded HTTP server, queues, POST routes, and long-polling behavior.
- The Android adapter applies one exact, checked source substitution to expose a shutdown hook. It does not modify exploit JavaScript or binary payloads.
- CPU and Wi-Fi locks are held while the server is running.
- Do not expose this host to untrusted networks. The original server includes a remote command endpoint.
- This initial scaffold requires a device build and end-to-end test before it can be considered a verified APK.
