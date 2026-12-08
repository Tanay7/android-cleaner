plugins { id("com.android.application") }

android {
    namespace = "io.github.tanay7.cleaner"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.tanay7.cleaner"
        minSdk = 36      // Android 16
        targetSdk = 37   // Android 17
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt() // grows with every CI build
        versionName = "1.0"
    }
    // One stable key for every build (CI included), so a new APK installs over the old one and keeps your settings.
    // It's committed, so it's only fit for sideloading: sign with your own key before publishing in a store.
    signingConfigs {
        create("sideload") {
            storeFile = file("lean-cleaner.keystore")
            storePassword = "leancleaner"
            keyAlias = "cleaner"
            keyPassword = "leancleaner"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("sideload") }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("sideload")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = true
        // English only; texts are built from counts and sizes in code.
        disable += listOf("SetTextI18n", "HardcodedText")
        // A cleaner's whole job: all files access, every installed app, and asking to uninstall.
        disable += listOf("ScopedStorage", "QueryAllPackagesPermission")
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "3g"
                // Each test's start in the log: if the process ever dies, the last one named is where.
                it.testLogging.events("started", "failed")
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("screenshots.dir", rootProject.layout.projectDirectory.dir("docs/screenshots").asFile.absolutePath)
            }
        }
    }
    packaging { resources.excludes += listOf("kotlin/**", "META-INF/*.kotlin_module", "META-INF/*.version", "DebugProbesKt.bin") }
}

// No libraries in the APK: the Android framework, the Kotlin standard library and Photo Cleaner (also library-free).
dependencies {
    implementation(project(":photocleaner"))
    testImplementation("junit:junit:4.13.2")
    // Runs the screen tests on Android 16 (SDK 36, see src/test/resources/robolectric.properties)
    testImplementation("org.robolectric:robolectric:4.18.1")
}
