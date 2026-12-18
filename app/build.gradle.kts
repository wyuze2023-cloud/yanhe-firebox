import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

android {
    // Builds with a native director must also work on a completely offline headset.
    if (providers.gradleProperty("directorRuntime").isPresent) {
        // The Snapdragon runtime links OpenCL even in CPU mode. Space Pro does not
        // expose that dependency to our executable. Keep HTP opt-in for lab builds.
        val suffix = if (providers.gradleProperty("directorRuntime").orNull == "htp") "" else "-cpu"
        val runtime = rootProject.file(".pico/qwen2b/runtime$suffix")
        require(runtime.resolve("jniLibs/arm64-v8a/libdirector.so").isFile) {
            "Run python tools/prepare_director.py --cpu and build with -PdirectorRuntime=cpu"
        }
        sourceSets.getByName("main").jniLibs.srcDir(runtime.resolve("jniLibs"))
        sourceSets.getByName("main").assets.srcDir(runtime.resolve("assets"))
        val archive = rootProject.file(".pico/qwen2b/yanhe-r3.zip")
        require(archive.isFile) { "Missing offline R3 archive: $archive (see README.md)" }
        val offlineAssets = tasks.register<Sync>("prepareOfflineDirector") {
            from(archive) { into("director") }
            into(layout.buildDirectory.dir("generated/offlineDirector"))
            doFirst {
                val digest = MessageDigest.getInstance("SHA-256")
                archive.inputStream().use { input ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                check(digest.digest().joinToString("") { "%02x".format(it) } ==
                    "1396280961966da6d67f7b7411fe9ee2c929290a02c8fb5816304efdb9bfcddf") {
                    "Unexpected R3 archive. Use the pinned ZIP from README.md."
                }
            }
        }
        sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/offlineDirector"))
        tasks.named("preBuild") { dependsOn(offlineAssets) }
        androidResources.noCompress += "zip"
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
            versionNameSuffix = "-rc10"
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
            versionNameSuffix = "-rc10"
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
