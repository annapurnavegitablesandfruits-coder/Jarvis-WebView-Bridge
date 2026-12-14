# JARVIS WebView + Native Bridge
Standalone Android project: package com.jarvis.ai, minSdk 26, targetSdk 34, compileSdk 34, Java 17.
Web app: https://ais-dev-d7uuuexy5ziyyoyrqhexrr-792815373543.asia-northeast1.run.app

## Build APK
1. Push/commit these files to GitHub.
2. Open the repository Actions tab and select Build JARVIS APK.
3. When complete, download the JARVIS-APK artifact.
4. To create a GitHub Release, push a version tag such as v1.0.0; workflow attaches the APK.

## Accessibility
User must manually enable Settings > Accessibility > JARVIS. Android does not let an app silently enable its own Accessibility Service.

## Permissions and limits
Microphone/camera need runtime permission. Call control depends on Android version, device manufacturer and Telecom permission; end-call may not work on every phone. This app does not place calls silently. External links open outside WebView. Native bridge is intended only for the configured HTTPS origin.

## JavaScript bridge
window.JarvisNative exposes answerCall(), endCall(), goBack(), goHome(), recents(), openNotifications(), clickTextOnScreen(label), tapPoint(x,y), openAccessibilitySettings(), showMessage(message).


Build dependencies include AndroidX Core KTX for runtime permission helpers.


Build verification: AndroidX Core KTX is declared in the app module for ActivityCompat and ContextCompat.
