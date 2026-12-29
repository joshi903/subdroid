// Drives the shrunk release APK from outside, on a device, against the public demo server of Navidrome.
plugins { alias(libs.plugins.android.test) }

android {
    namespace = "io.github.joshi903.subdroid.smoke"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes { create("release") { signingConfig = signingConfigs.getByName("debug") } }
    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

kotlin.jvmToolchain(21)

androidComponents.beforeVariants { it.enable = it.buildType == "release" }

dependencies {
    implementation(libs.junit)
    implementation(libs.test.junit)
    implementation(libs.test.runner)
    implementation(libs.uiautomator)
}
