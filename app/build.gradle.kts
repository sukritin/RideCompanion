import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.google.services)
}

// Release signing: keystore.properties at the repo root (never committed), or RC_* environment variables (CI).
// keystore.properties holds: storeFile=/path/to/release.jks, storePassword=..., keyAlias=..., keyPassword=...
val signing = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun signingValue(key: String, env: String): String? = signing.getProperty(key) ?: System.getenv(env)

android {
    namespace = "app.ridecompanion"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.ridecompanion"
        minSdk = 28
        targetSdk = 35
        versionCode = 3
        versionName = "0.3.0"
    }

    signingConfigs {
        val storePath = signingValue("storeFile", "RC_STORE_FILE")
        if (storePath != null) {
            create("release") {
                storeFile = file(storePath)
                storePassword = signingValue("storePassword", "RC_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "RC_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "RC_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // The panel is inflated in a service with the framework inflater (no AppCompat views),
        // so android:tint / android:drawableStart are the attributes that actually apply there.
        disable += setOf("UseAppTint", "UseCompatTextViewDrawableXml", "UseCompatTextViewDrawableApis")
    }

    buildFeatures {
        viewBinding = true
    }
}

kotlin {
    jvmToolchain(17)
}

// Name the release APK after the version, e.g. RideCompanion-0.2.0.apk.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.outputs.forEach { output ->
            (output as? com.android.build.api.variant.impl.VariantOutputImpl)
                ?.outputFileName?.set("RideCompanion-${android.defaultConfig.versionName}.apk")
        }
    }
}

// A release must be signed, or phones refuse to install it.
tasks.matching { it.name == "assembleRelease" }.configureEach {
    doFirst {
        check(android.signingConfigs.findByName("release") != null) {
            "No release key. Create keystore.properties at the repo root (see README, 'Release build')."
        }
    }
}

dependencies {
    implementation(project(":adapters-android"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    // Group rides: QR code for the group (drawn here), Google's code scanner (no camera permission needed).
    implementation(libs.zxing.core)
    implementation(libs.code.scanner)
}
