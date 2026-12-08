// Photo Cleaner (github.com/Tanay7/Android-Duplicate-finder), built into Lean Cleaner: identical copies of photos and
// videos byte for byte, look-alike photos (resized, saved again, turned, mirrored or cropped), burst shots (keeping
// the sharpest) and blurry, dark and badly exposed photos. Kotlin on Android's framework, no libraries.
plugins { id("com.android.library") }

android {
    namespace = "io.github.tanay7.photocleaner"
    compileSdk = 37
    defaultConfig {
        minSdk = 36
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        abortOnError = false
        disable += "SetTextI18n" // English only, its texts built from counts (as in the standalone app)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
