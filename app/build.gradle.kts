plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signingStorePath = System.getenv("ANDROID_KEYSTORE_PATH")
val signingStorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val signingKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
val signingKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")
val signingValues = listOf(signingStorePath, signingStorePassword, signingKeyAlias, signingKeyPassword)
val hasAnySigningValue = signingValues.any { !it.isNullOrBlank() }
val hasAllSigningValues = signingValues.all { !it.isNullOrBlank() }
if (hasAnySigningValue && !hasAllSigningValues) {
    throw GradleException("Signing config tidak lengkap. Periksa ANDROID_KEYSTORE_PATH, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, dan ANDROID_KEY_PASSWORD.")
}

android {
    namespace = "dev.andikune.iokorokorotv"
    compileSdk = 34
    defaultConfig {
        applicationId = "dev.andikune.iokorokorotv"
        minSdk = 14
        targetSdk = 34
        val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        versionCode = runNumber?.coerceAtLeast(1) ?: 1
        versionName = System.getenv("APP_VERSION_NAME") ?: "0.1.0"
        multiDexEnabled = true
        testInstrumentationRunner = "android.test.InstrumentationTestRunner"
    }
    if (hasAllSigningValues) {
        signingConfigs {
            create("releaseSigning") {
                storeFile = file(signingStorePath!!)
                storePassword = signingStorePassword!!
                keyAlias = signingKeyAlias!!
                keyPassword = signingKeyPassword!!
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "1.8" }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasAllSigningValues) signingConfig = signingConfigs.getByName("releaseSigning")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            if (hasAllSigningValues) signingConfig = signingConfigs.getByName("releaseSigning")
        }
    }
    lint { abortOnError = true; checkReleaseBuilds = true }
    testOptions { unitTests.isReturnDefaultValues = true }
}
dependencies {
    implementation("org.jetbrains.kotlin:kotlin-stdlib:1.9.22")
    implementation("androidx.core:core:1.9.0")
    implementation("androidx.vectordrawable:vectordrawable:1.1.0")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
    implementation("androidx.multidex:multidex:2.0.1")
    implementation("com.google.android.exoplayer:exoplayer-core:2.19.1")
    implementation("com.google.android.exoplayer:exoplayer-hls:2.19.1")
    implementation("com.google.android.exoplayer:exoplayer-dash:2.19.1")
    // OkHttp 3.12 keeps compatibility with the app minimum API 14; NSiO uses 4.10 because its minimum is API 24.
    implementation("com.squareup.okhttp3:okhttp:3.12.13")
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")
    testImplementation("junit:junit:4.13.2")
}
