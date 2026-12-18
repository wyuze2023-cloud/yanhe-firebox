import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

val offlineModelSize = 1_148_903_001L
val offlineModelSha = "1396280961966da6d67f7b7411fe9ee2c929290a02c8fb5816304efdb9bfcddf"
val offlineModelParts = (1..17).map { it to 67_108_864L } + (18 to 8_052_313L)
val offlineModelBase = "https://github.com/wyuze2023-cloud/yanhe-firebox/releases/download/v1.1.0-rc4/yanhe-r3.zip."
// Vibe Lab build workers sit in mainland China where GitHub release assets can be too slow
// for the build timeout. Try public mirror prefixes first, keep GitHub as fallback, and
// always verify the assembled archive against the pinned SHA-256 below.
val offlineModelMirrorPrefixes = listOf(
    "https://gh-proxy.com/",
    "https://hk.gh-proxy.com/",
    "https://gh-proxy.org/",
    "https://gh.nxnow.top/",
    "https://cdn.gh-proxy.com/",
)

fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1024 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

val generatedOfflineAssets = layout.buildDirectory.dir("generated/offlineDirector")
val prepareOfflineDirector = tasks.register("prepareOfflineDirector") {
    group = "build"
    description = "Bundles the offline R3 show-direction model into the APK assets."
    outputs.file(generatedOfflineAssets.map { it.file("director/yanhe-r3.zip") })
    doLast {
        val outFile = generatedOfflineAssets.get().file("director/yanhe-r3.zip").asFile
        outFile.parentFile.mkdirs()
        if (outFile.isFile && outFile.length() == offlineModelSize && sha256Of(outFile) == offlineModelSha) {
            logger.lifecycle("Offline R3 model already prepared")
            return@doLast
        }
        // Local development can reuse the pinned archive before falling back to the public release parts.
        val local = rootProject.file(".pico/qwen2b/yanhe-r3.zip")
        if (providers.gradleProperty("forceOfflineModelDownload").orNull == null &&
            local.isFile && local.length() == offlineModelSize && sha256Of(local) == offlineModelSha
        ) {
            val temp = File(outFile.parentFile, "yanhe-r3.zip.copy")
            local.copyTo(temp, overwrite = true)
            Files.move(temp.toPath(), outFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            logger.lifecycle("Offline R3 model copied from local archive")
            return@doLast
        }

        val cacheDir = layout.buildDirectory.dir("offlineModelParts").get().asFile
        cacheDir.mkdirs()
        val errors = Collections.synchronizedList(mutableListOf<String>())
        val pool = Executors.newFixedThreadPool(12)
        offlineModelParts.forEach { (index, size) ->
            pool.execute {
                val name = "yanhe-r3.zip.%03d".format(index)
                val file = File(cacheDir, name)
                var attempt = 0
                var done = file.isFile && file.length() == size
                while (!done && attempt < 30) {
                    attempt += 1
                    try {
                        if (file.isFile && file.length() > size) file.delete()
                        if (file.isFile && file.length() == size) {
                            done = true
                            break
                        }
                        val officialUrl = offlineModelBase + "%03d".format(index)
                        val mirrorIndex = when {
                            attempt <= offlineModelMirrorPrefixes.size -> attempt - 1
                            attempt % 2 == 0 -> -1
                            else -> (attempt / 2) % offlineModelMirrorPrefixes.size
                        }
                        val sourceUrl = if (mirrorIndex < 0) officialUrl else offlineModelMirrorPrefixes[mirrorIndex] + officialUrl
                        val strictMirror = mirrorIndex >= 0
                        var offset = if (file.isFile) file.length() else 0L
                        var target = URI(sourceUrl).toURL()
                        var connection: HttpURLConnection? = null
                        for (hop in 0 until 8) {
                            val candidate = target.openConnection() as HttpURLConnection
                            candidate.connectTimeout = 20_000
                            candidate.readTimeout = if (strictMirror) 25_000 else 60_000
                            candidate.instanceFollowRedirects = false
                            candidate.setRequestProperty("User-Agent", "yanhe-vibelab-build")
                            candidate.setRequestProperty("Accept-Encoding", "identity")
                            if (offset > 0L) candidate.setRequestProperty("Range", "bytes=$offset-")
                            val code = try {
                                candidate.responseCode
                            } catch (error: Exception) {
                                candidate.disconnect()
                                throw error
                            }
                            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                                val location = candidate.getHeaderField("Location")
                                candidate.disconnect()
                                if (location.isNullOrBlank()) throw IOException("HTTP $code without Location")
                                // Follow the GitHub asset redirect by hand so the Range header survives it.
                                target = target.toURI().resolve(location).toURL()
                            } else {
                                connection = candidate
                                break
                            }
                        }
                        val conn = connection ?: throw IOException("Too many redirects")
                        try {
                            val code = conn.responseCode
                            if (code == 416) {
                                file.delete()
                                throw IOException("HTTP 416, restarting part from zero")
                            }
                            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                                val body = conn.errorStream?.bufferedReader()?.use { it.readText().take(160) }.orEmpty()
                                throw IOException("HTTP $code from $sourceUrl $body")
                            }
                            if (conn.contentType.orEmpty().lowercase().contains("text/html")) {
                                throw IOException("Unexpected HTML response from $sourceUrl")
                            }
                            val append = code == HttpURLConnection.HTTP_PARTIAL && offset > 0L
                            var copied = if (append) offset else 0L
                            val attemptStartBytes = copied
                            val attemptStartNs = System.nanoTime()
                            conn.inputStream.use { input ->
                                FileOutputStream(file, append).use { output ->
                                    val buffer = ByteArray(256 * 1024)
                                    while (copied < size) {
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        val wanted = minOf(count.toLong(), size - copied).toInt()
                                        if (wanted > 0) {
                                            output.write(buffer, 0, wanted)
                                            copied += wanted
                                        }
                                        if (strictMirror) {
                                            val elapsed = (System.nanoTime() - attemptStartNs) / 1_000_000_000.0
                                            val gained = copied - attemptStartBytes
                                            if (elapsed > 25.0 && gained > 0 && gained / elapsed < 80_000.0) {
                                                throw IOException("Mirror too slow: ${(gained / elapsed / 1024).toInt()} KB/s from $sourceUrl")
                                            }
                                        }
                                    }
                                    output.flush()
                                }
                            }
                            if (!file.isFile || file.length() != size) {
                                throw IOException("Part $index incomplete ${file.length()}/$size")
                            }
                            logger.lifecycle("Offline model part $name ready")
                            done = true
                        } finally {
                            conn.disconnect()
                        }
                    } catch (error: Exception) {
                        val message = "part $index attempt $attempt: ${error.javaClass.simpleName}: ${error.message}"
                        logger.warn(message)
                        if (attempt >= 30) {
                            errors += message
                        } else {
                            try {
                                Thread.sleep(minOf(15_000L, 800L * attempt))
                            } catch (_: InterruptedException) {
                                Thread.currentThread().interrupt()
                                errors += message
                                break
                            }
                        }
                    }
                }
            }
        }
        pool.shutdown()
        check(pool.awaitTermination(45, TimeUnit.MINUTES)) { "Offline model download timed out" }
        check(errors.isEmpty()) { "Offline model download failed: ${errors.joinToString(" | ")}" }

        val temp = File(outFile.parentFile, "yanhe-r3.zip.tmp")
        temp.delete()
        val digest = MessageDigest.getInstance("SHA-256")
        temp.outputStream().buffered(1024 * 1024).use { output ->
            offlineModelParts.forEach { (index, size) ->
                val part = File(cacheDir, "yanhe-r3.zip.%03d".format(index))
                check(part.isFile && part.length() == size) { "Missing offline model part $index" }
                part.inputStream().use { input ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                    }
                }
            }
        }
        check(temp.length() == offlineModelSize) { "Offline model size mismatch ${temp.length()}" }
        val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
        check(actualSha == offlineModelSha) { "Offline model checksum mismatch: $actualSha" }
        Files.move(temp.toPath(), outFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        logger.lifecycle("Offline R3 model verified: $actualSha")
    }
}

android {
    namespace = "app.yanhe.fireworks"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.yanhe.fireworks"
        minSdk = 35
        targetSdk = 35
        versionCode = 3
        versionName = "1.3"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters.add("arm64-v8a") }
    }

    buildTypes {
        debug {
            versionNameSuffix = "-rc11"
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
            versionNameSuffix = "-rc11"
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
        }
    }
    sourceSets.getByName("preview").manifest.srcFile("src/debug/AndroidManifest.xml")
    sourceSets.getByName("main").assets.srcDir(generatedOfflineAssets)
    tasks.named("preBuild") { dependsOn(prepareOfflineDirector) }
    androidResources.noCompress += "zip"
    packaging.jniLibs.useLegacyPackaging = true
    packaging.jniLibs.keepDebugSymbols.add("**/libdirector.so")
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
