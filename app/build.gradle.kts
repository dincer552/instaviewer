plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
}

val appVersionCode = providers.gradleProperty("appVersionCode").orNull?.toIntOrNull() ?: 1
val appVersionName = providers.gradleProperty("appVersionName").orNull ?: "1.0.0"
val signingStorePath = System.getenv("ANDROID_KEYSTORE_PATH")
val androidNdkVersion = "28.2.13676358"

android {
    namespace = "com.dincer552.instaviewer"
    compileSdk = 36
    ndkVersion = androidNdkVersion

    defaultConfig {
        applicationId = "com.dincer552.instaviewer"
        minSdk = 24
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "MEDIA_RESOLVER_BASE_URL", "\"https://signer.dinceryuksek.com\"")
        ndk {
            // Keep this release compatible with the owner's ARM64 Android phone.
            abiFilters.add("arm64-v8a")
        }
    }

    signingConfigs {
        create("releaseKey") {
            if (!signingStorePath.isNullOrBlank()) {
                storeFile = file(signingStorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = "hattrickssh"
                keyPassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
            }
        }
    }

    // Keep bundled yt-dlp Python/FFmpeg native libraries in APK lib/ so Android extracts them.
    packaging {
        jniLibs {
            useLegacyPackaging = true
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
        buildConfig = true
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (!signingStorePath.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("releaseKey")
            }
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}


// youtubedl-android 0.18.1's FFmpeg bundle links against libc++_shared.so,
// but that runtime is not included in every published FFmpeg AAR. Bundle the
// official NDK copy and install it into the FFmpeg package's LD_LIBRARY_PATH.
val androidSdkRootForLibcxx = System.getenv("ANDROID_SDK_ROOT")
    ?: System.getenv("ANDROID_HOME")
    ?: throw GradleException("ANDROID_SDK_ROOT/ANDROID_HOME is required to package libc++_shared.so")
val ndkHostTagForLibcxx = when {
    System.getProperty("os.name").lowercase().contains("win") -> "windows-x86_64"
    System.getProperty("os.name").lowercase().contains("mac") -> "darwin-x86_64"
    else -> "linux-x86_64"
}
val arm64LibcxxSource = File(
    androidSdkRootForLibcxx,
    "ndk/$androidNdkVersion/toolchains/llvm/prebuilt/$ndkHostTagForLibcxx/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so"
)
val generatedArm64JniLibs = layout.buildDirectory.dir("generated/arm64JniLibs")
val prepareArm64Libcxx by tasks.registering {
    val target = generatedArm64JniLibs.map { it.file("arm64-v8a/libc++_shared.so") }
    inputs.file(arm64LibcxxSource)
    outputs.file(target)
    doLast {
        if (!arm64LibcxxSource.isFile) {
            throw GradleException("NDK libc++_shared.so was not found at $arm64LibcxxSource")
        }
        val destination = target.get().asFile
        destination.parentFile.mkdirs()
        arm64LibcxxSource.copyTo(destination, overwrite = true)
    }
}
android.sourceSets.getByName("main").jniLibs.srcDir(generatedArm64JniLibs)
tasks.named("preBuild").configure {
    dependsOn(prepareArm64Libcxx)
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")

    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.fragment:fragment-ktx:1.8.5")

    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")

    implementation("androidx.navigation:navigation-fragment-ktx:2.7.7")
    implementation("androidx.navigation:navigation-ui-ktx:2.7.7")

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")

    // Maintained YouTube IFrame wrapper; sets the Android app identity as the player origin/Referer.
    implementation("com.pierfrancescosoffritti.androidyoutubeplayer:core:13.1.0")

    implementation("androidx.work:work-runtime-ktx:2.9.1")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // GPL-3.0 yt-dlp Android runtime used by the YTDLnis ecosystem.
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
}
