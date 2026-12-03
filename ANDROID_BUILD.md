# Android build configuration

The Android build uses the latest stable Android Gradle Plugin 9.5.0, Gradle 9.6.0, and Kotlin Gradle Plugin 2.5.0 on JDK 17. Kotlin uses AGP's built-in support. These versions support API 37.

The app compiles against Android API 37 and emits Java/Kotlin bytecode targeting JVM 11. `minSdk` remains 30 and `targetSdk` is 36. The target update satisfies the current Google Play API requirement. Android 16 changes edge-to-edge rendering and ignores orientation locks on large-screen devices for apps targeting API 36, so those runtime behaviors require verification.

AndroidX Core KTX, AppCompat, Material Components, ConstraintLayout, Navigation, CameraX, and AndroidX test dependencies use stable releases. CameraX is aligned at 1.7.0. Material Components 1.14.0 requires minSdk 23, so it does not raise this app's minSdk.

Use the checked-in wrapper to build from a JDK 17 environment:

```sh
./gradlew assembleDebug
```
