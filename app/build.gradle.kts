import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.beyondvision.playme"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.beyondvision.playme"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    // The release key lives outside the repo, in %USERPROFILE%\keys\play-me-android\ (back it up).
    // tools/make-keystore.ps1 creates it; keystore.properties there holds storeFile, storePassword, keyAlias and keyPassword.
    val keyProps = File(System.getProperty("user.home"), "keys/play-me-android/keystore.properties")
    signingConfigs {
        if (keyProps.exists()) {
            create("release") {
                val p = Properties().apply { keyProps.inputStream().use(::load) }
                val store = File(p.getProperty("storeFile"))
                storeFile = if (store.isAbsolute) store else File(keyProps.parentFile, store.path)
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.09.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")

    // Playback: ExoPlayer in a media session service (notification and lock-screen controls).
    val media3 = "1.8.0"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")

    testImplementation("junit:junit:4.13.2")
    // The real org.json for unit tests; Android's copy is only a stub off-device.
    testImplementation("org.json:json:20240303")
}
