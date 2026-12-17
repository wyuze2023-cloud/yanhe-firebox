plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

android {
    // Opt-in native runtime. Model weights are downloaded separately after user consent.
    if (providers.gradleProperty("directorRuntime").isPresent) {
        val suffix = if (providers.gradleProperty("directorRuntime").orNull == "cpu") "-cpu" else ""
        val runtime = rootProject.file(".pico/qwen2b/runtime$suffix")
        require(runtime.resolve("jniLibs/arm64-v8a/libdirector.so").isFile) {
            "Run python tools/prepare_director.py before building with -PdirectorRuntime"
        }
        sourceSets.getByName("main").jniLibs.srcDir(runtime.resolve("jniLibs"))
        sourceSets.getByName("main").assets.srcDir(runtime.resolve("assets"))
        packaging.jniLibs.useLegacyPackaging = true
        packaging.jniLibs.keepDebugSymbols.add("**/libdirector.so")
        packaging.jniLibs.keepDebugSymbols.add("**/libggml-htp-*.so")
    }
    namespace = "app.yanhe.fireworks"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.yanhe.fireworks"
        minSdk = 35
        targetSdk = 35
        versionCode = 2
        versionName = "1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters.add("arm64-v8a") }
    }

    buildTypes {
        debug {
            versionNameSuffix = "-rc5"
            if (providers.gradleProperty("sideBySideDebug").orNull != "false") {
                applicationIdSuffix = ".debug"
            }
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("preview") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            // Sideloadable competition build. Shares test data, never the store identity.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-rc5"
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
        }
    }
    sourceSets.getByName("preview").manifest.srcFile("src/debug/AndroidManifest.xml")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.ui.sense)
    implementation(libs.spatial.ui.tracking)
    implementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    testImplementation(libs.junit)
    testImplementation(libs.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.ui.tooling.preview)
}

configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}
