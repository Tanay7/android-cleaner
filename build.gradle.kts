// AGP 9 compiles Kotlin itself (built-in Kotlin): no Kotlin plugin, no libraries in the APK.
plugins {
    id("com.android.application") version "9.5.1" apply false
    id("com.android.library") version "9.5.1" apply false
}
