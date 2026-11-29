# Building this copy

This is a public snapshot of a personal project; the history is not included.
Release builds are unsigned here: the author signs them with the Android debug keystore by adding
to gradle.properties

    android.injected.signing.store.file=/absolute/path/to/.android/debug.keystore
    android.injected.signing.store.password=android
    android.injected.signing.key.alias=androiddebugkey
    android.injected.signing.key.password=android

Unit tests: `./gradlew testDebugUnitTest`.
