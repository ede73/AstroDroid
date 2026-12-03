# Android build configuration

The Android build uses Android Gradle Plugin 9.3.3, Gradle 9.5.0, and Kotlin 2.4.21 on JDK 17. AGP 9.3 supports API 37 and requires Gradle 9.5. The app uses AGP's built-in Kotlin support, with Kotlin Gradle Plugin 2.4.21 pinned for the compiler toolchain.

The app compiles against Android API 37 and emits Java/Kotlin bytecode targeting JVM 11. `minSdk` remains 30 and `targetSdk` remains 32: this update preserves the existing installable device range and runtime-target behavior. Raising the target SDK is a separate compatibility change because it opts into Android platform behavior changes that need app-level review.

AndroidX Core KTX, AppCompat, Material Components, ConstraintLayout, Navigation, CameraX, and AndroidX test dependencies use stable releases. CameraX is aligned at 1.7.0. Material Components 1.14.0 requires minSdk 23, so it does not raise this app's minSdk.

Use the checked-in wrapper to build from a JDK 17 environment:

```sh
./gradlew assembleDebug
```
