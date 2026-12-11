plugins {
    id("com.android.application")
}

android {
    namespace = "uz.sayfiddin.jarvis"
    compileSdk = 35

    defaultConfig {
        applicationId = "uz.sayfiddin.jarvis"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "1.2.1"
        ndk {
            // Zamonaviy telefonlar uchun yetarli, APK hajmini kichraytiradi
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        // Doimiy kalit: har yangi yig'ishni eski ilova ustidan, o'chirmasdan o'rnatish mumkin
        getByName("debug") {
            storeFile = file("jarvis-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // Ogohlantirishlar APK yig'ishni to'xtatmasin
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    // Vosk — internetsiz ishlaydigan ovoz tanish (o'zbek modeli bor)
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")

    testImplementation("junit:junit:4.13.2")
}
