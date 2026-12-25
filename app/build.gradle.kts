plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

android {
    namespace = "com.shopledger.pos"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.shopledger.pos"
        minSdk = 24
        targetSdk = 36
        val vCode = project.findProperty("versionCode")?.toString()?.toIntOrNull() ?: 1
        val vName = project.findProperty("versionName")?.toString() ?: "1.0.0"
        versionCode = vCode
        versionName = vName
        // WhatsApp number for support with country code, e.g. 9198XXXXXXXX. Blank hides the direct chat.
        val supportWhatsApp = (System.getenv("SUPPORT_WHATSAPP") ?: project.findProperty("SUPPORT_WHATSAPP")?.toString()).orEmpty()
        buildConfigField("String", "SUPPORT_WHATSAPP", "\"${supportWhatsApp.filter { it.isDigit() }}\"")
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    // Installs outside debug builds are signed only with the shop's private release key. There is no fallback: an app
    // signed with the public debug key could be replaced by anyone. Without the key the release build stays unsigned.
    fun releaseSecret(name: String): String? =
        (System.getenv(name) ?: project.findProperty(name)?.toString())?.takeIf { it.isNotBlank() }
    val releaseKeystore = releaseSecret("RELEASE_KEYSTORE_PATH")?.let { rootProject.file(it) }?.takeIf { it.exists() }

    signingConfigs {
        getByName("debug") {
            val rootKeystore = rootProject.file("debug.keystore")
            if (rootKeystore.exists()) {
                storeFile = rootKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = releaseSecret("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = releaseSecret("RELEASE_KEY_ALIAS")
                keyPassword = releaseSecret("RELEASE_KEY_PASSWORD") ?: releaseSecret("RELEASE_KEYSTORE_PASSWORD")
            }
        }
    }

    // Two editions of the same app. "direct" is the APK given out by link or WhatsApp and updates itself; "play" is for the
    // Play Store, which updates apps on its own and does not allow an app like this to install packages.
    flavorDimensions += "store"
    productFlavors {
        create("direct") {
            dimension = "store"
            isDefault = true
            buildConfigField("boolean", "SELF_UPDATE", "true")
        }
        create("play") {
            dimension = "store"
            buildConfigField("boolean", "SELF_UPDATE", "false")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    androidResources {
        // Only languages the app is translated into; libraries bring about 80 more.
        localeFilters += listOf("en", "hi")
    }

    // The language is chosen inside the app, so Hindi must be on every phone. By default the Play Store would leave it
    // out on a phone that is set to English.
    bundle {
        language { enableSplit = false }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        resources.excludes += "META-INF/DEPENDENCIES"
        resources.excludes += "META-INF/INDEX.LIST"
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
    sourceSets {
        // MigrationTestHelper under Robolectric reads schemas from the merged app assets, not the test source set.
        // Debug builds only; the released app does not contain them.
        getByName("debug") {
            assets.srcDir("$projectDir/schemas")
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.okhttp)
    implementation(libs.play.services.auth)
    implementation(libs.play.services.code.scanner)
    implementation(libs.play.services.mlkit.text.recognition)
    implementation(libs.play.services.mlkit.document.scanner)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.room.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
