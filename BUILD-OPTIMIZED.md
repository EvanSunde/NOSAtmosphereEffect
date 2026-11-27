# Atmo Engine optimized build: automatic clock and date

Android 13+, version 7.4.6 (build 300750). This is the complete project
with the local changes already applied to upstream commit
7455bc386f10913957442038722517740e420468.

In the clock editor's Adjust tab, select the clock or date and toggle
Auto adjust for that item. For hour and minute layering, choose Adaptive
or Adaptive Stacked, then open Hour and minute depth in Adjust. Subject
depth needs the subject model installed in Fine Tuning.

## Build

Use JDK 21, Android SDK API 37, and NDK 30.0.16248370. Set ANDROID_HOME
to the SDK, or let Android Studio configure the SDK path.

    ./gradlew :app:assembleV33PlayOptimized
    ./gradlew :app:testV33PlayDebugUnitTest

Use gradlew.bat on Windows. The APK goes under
app/build/outputs/apk/v33Play/optimized/. The wrapper resolves build
dependencies; the build compiles native code and Vulkan shaders.
To update an existing install with a local rebuild, use its original
signing key. Signing keys and local SDK settings are separate.
