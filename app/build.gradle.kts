plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.mototube.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.santolege.mototubecodex"
        minSdk = 23
        targetSdk = 34
        testInstrumentationRunner = "com.mototube.app.OverlayChecks"
        versionCode = 21
        versionName = "1.6.11"

        vectorDrawables.useSupportLibrary = true
    }

    // Local upgrade candidate uses the existing installation certificate.
    val candidate = providers.gradleProperty("localCandidate").orNull == "true"
    if (candidate) testBuildType = "release"
    buildTypes {
        release {
            isDebuggable = false
            if (candidate) signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.github.bumptech.glide:glide:4.16.0")

    // Media3 ExoPlayer (hardware-accelerated video/HLS/DASH playback on Android 6.0+)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")

    // RootEncoder (hardware H.264/AAC RTMP/RTMPS camera & screen live streaming)
    implementation("com.github.pedroSG94.RootEncoder:library:2.5.4")
}
