plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.gridline.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gridline.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 2
        versionName = "2.0"
    }

    // A dedicated sideload key kept in the repo so every build can update
    // the installed app in place. It is not a secret and not for Play.
    signingConfigs {
        create("sideload") {
            storeFile = rootProject.file("keystore/gridline-sideload.jks")
            storePassword = "gridline"
            keyAlias = "gridline"
            keyPassword = "gridline"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("sideload")
        }
        debug {
            signingConfig = signingConfigs.getByName("sideload")
        }
    }

    androidResources {
        // MediaExtractor reads the track straight from the APK.
        noCompress += "mp3"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // Test-only: renders real Short frames on the JVM. Not shipped in the app.
    testImplementation("org.robolectric:robolectric:4.14.1")
}

// Lets the optional Short render test receive its output folder: -Dgridline.render=/some/dir
tasks.withType<Test>().configureEach {
    for (key in listOf("gridline.render", "gridline.music", "gridline.fps")) {
        System.getProperty(key)?.let { systemProperty(key, it) }
    }
    maxHeapSize = "3g"
    // Robolectric fetches its Android runtime at test time; use the same Central mirror as the build.
    systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/")
}
