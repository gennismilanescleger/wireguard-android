@file:Suppress("UnstableApiUsage")

val pkg: String = providers.gradleProperty("wireguardPackageName").get()

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.legacy.kapt)
}

android {
    compileSdk = 36
    buildFeatures {
        buildConfig = true
        dataBinding = true
        viewBinding = true
    }
    // Namespace stays com.wireguard.android (code/R/BuildConfig packages);
    // only applicationId (pkg) changes so WG Turbo coexists with the official app.
    namespace = "com.wireguard.android"
    ndkVersion = "27.2.12479018"
    defaultConfig {
        applicationId = pkg
        minSdk = 24
        versionCode = providers.gradleProperty("wireguardVersionCode").get().toInt()
        versionName = providers.gradleProperty("wireguardVersionName").get()
        buildConfigField("int", "MIN_SDK_VERSION", minSdk.toString())
        // WG Turbo targets only the Samsung Galaxy S20 FE 5G.
        ndk {
            abiFilters += "arm64-v8a"
        }
        // WG Turbo is only for Saw: Spanish resources only, to slim the
        // APK (resources.arsc carried ~30 locales). The default values/
        // remain as fallback for any string without a Spanish translation.
        // S20 FE density bucket only; other densities scale from xxhdpi.
        resConfigs("es", "xxhdpi")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    signingConfigs {
        create("releaseStable") {
            // Stable signing key approved by Saw (2026-12-13). The keystore
            // and passwords come ONLY from GitHub Actions secrets, injected
            // as environment variables by the workflow. Never commit the
            // keystore or passwords, and never fall back to the debug key:
            // a release build without these variables fails (see below).
            val keystorePath = System.getenv("WG_TURBO_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("WG_TURBO_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("WG_TURBO_KEY_ALIAS")
                keyPassword = System.getenv("WG_TURBO_KEY_PASSWORD")
            }
        }
    }
    packaging {
        jniLibs {
            // WG Turbo turbo3: compress native libs in the APK (extracted
            // on install). ~2.15 MB smaller download; +~1.34 MB installed.
            useLegacyPackaging = true
        }
        resources {
            excludes += "DebugProbesKt.bin"
            excludes += "kotlin-tooling-metadata.json"
            excludes += "META-INF/*.version"
            excludes += "META-INF/version-control-info.textproto"
            // Kotlin reflection metadata; not used by WG Turbo.
            excludes += "**/*.kotlin_builtins"
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("releaseStable")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles("proguard-android-optimize.txt")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        create("googleplay") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
        }
    }
    androidResources {
        generateLocaleConfig = true
    }
    lint {
        disable += "LongLogTag"
        warning += "MissingTranslation"
        warning += "ImpliedQuantity"
    }
}

dependencies {
    implementation(project(":tunnel"))
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.coordinatorlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.preference.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.google.material)
    implementation(libs.kotlinx.coroutines.android)
    coreLibraryDesugaring(libs.desugarJdkLibs)
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:unchecked")
    options.isDeprecation = true
}

// Fail closed: assembling any release variant without the stable signing
// secrets is an error, never a silent debug-signed artifact.
gradle.taskGraph.whenReady {
    val needsRelease = allTasks.any { it.name.contains("Release") }
    if (needsRelease) {
        val required = listOf(
            "WG_TURBO_KEYSTORE_PATH",
            "WG_TURBO_KEYSTORE_PASSWORD",
            "WG_TURBO_KEY_ALIAS",
            "WG_TURBO_KEY_PASSWORD"
        )
        val missing = required.filter { System.getenv(it).isNullOrBlank() }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Faltan secretos de firma estable WG Turbo: " +
                    missing.joinToString(", ") +
                    ". El release no se firma con la llave debug."
            )
        }
    }
}
