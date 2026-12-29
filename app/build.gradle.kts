plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
}

android {
    namespace = "io.github.joshi903.subdroid"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "io.github.joshi903.subdroid"
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "1.5.0"

        // The device test of the updater has its own release page, and builds the version to update to.
        val releases = providers.gradleProperty("releases").orNull
        buildConfigField("String", "RELEASES", "\"${releases ?: "https://api.github.com/repos/joshi903/subdroid/releases/latest"}\"")
        manifestPlaceholders["cleartext"] = "${releases != null}"
        providers.gradleProperty("nextVersion").orNull?.let {
            versionCode = 1000
            versionName = it
        }
    }
    // Set SUBDROID_KEYSTORE and SUBDROID_KEYSTORE_PASSWORD for an APK that can update an installed one.
    val keystore = providers.environmentVariable("SUBDROID_KEYSTORE").orNull
    if (keystore != null) signingConfigs.create("release") {
        storeFile = file(keystore)
        storePassword = providers.environmentVariable("SUBDROID_KEYSTORE_PASSWORD").get()
        keyAlias = "subdroid"
        keyPassword = storePassword
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName(if (keystore != null) "release" else "debug")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources.localeFilters += "en"
    lint.disable += "UnsafeOptInUsageError" // Media3 marks most of its player setup as unstable
}

kotlin {
    jvmToolchain(21)
    compilerOptions.optIn.addAll(
        "androidx.compose.material3.ExperimentalMaterial3Api",
        "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        "androidx.compose.foundation.ExperimentalFoundationApi",
        "androidx.compose.foundation.layout.ExperimentalLayoutApi",
    )
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.okhttp)
    implementation(libs.serialization.json)
    implementation(libs.material.kolor)
    testImplementation(libs.junit)
}
