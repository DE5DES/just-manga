import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val versionNameValue = "2027.01.01-1826Z"
val versionCodeValue = 29980466

android {
    namespace = "com.de5des.justmanga"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.de5des.justmanga"
        minSdk = 28
        targetSdk = 36
        versionCode = versionCodeValue
        versionName = versionNameValue

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        buildConfigField("long", "APP_VERSION_CODE", "${versionCodeValue}L")
        buildConfigField("String", "APP_VERSION_NAME", "\"$versionNameValue\"")
    }

    signingConfigs {
        create("release") {
            val ksCandidates = listOf(
                rootProject.file("../.keys/keystore.properties"),
                rootProject.file("keystore.properties"),
            )
            val ksProps = Properties()
            ksCandidates.firstOrNull { it.exists() }?.reader(Charsets.UTF_8)?.use { ksProps.load(it) }

            val storePath = System.getenv("JUST_MANGA_KEYSTORE_PATH") ?: ksProps.getProperty("storeFile")
            if (!storePath.isNullOrBlank()) {
                storeFile = file(storePath)
                storePassword = System.getenv("JUST_MANGA_KEYSTORE_PASSWORD") ?: ksProps.getProperty("storePassword")
                keyAlias = System.getenv("JUST_MANGA_KEY_ALIAS") ?: ksProps.getProperty("keyAlias")
                keyPassword = System.getenv("JUST_MANGA_KEY_PASSWORD") ?: ksProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            val relSigning = signingConfigs.getByName("release")
            signingConfig = if (relSigning.storeFile != null) relSigning else signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/*.kotlin_module",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
            )
        }
        jniLibs {
            useLegacyPackaging = false
        }
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    implementation(platform("androidx.compose:compose-bom:2025.05.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")

    // Native reader canvas & multi-format decoding (RAR/RAR5/7z/TAR via NDK libarchive)
    implementation("me.zhanghai.android.libarchive:library:1.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.viewpager2:viewpager2:1.1.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
