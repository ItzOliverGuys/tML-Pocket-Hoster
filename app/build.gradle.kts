import java.io.File
import java.net.URI
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val targetAbiProp = (findProperty("targetAbi") as String?)?.trim().orEmpty().ifEmpty { "universal" }

val requestedAbis: List<String> = when (targetAbiProp) {
    "all" -> listOf("arm64-v8a", "armeabi-v7a")
    "arm64-v8a" -> listOf("arm64-v8a")
    "armeabi-v7a" -> listOf("armeabi-v7a")
    "x86_64" -> listOf("x86_64")
    else -> listOf("arm64-v8a", "armeabi-v7a", "x86_64")
}

// -PappVersionCode wins; on GitHub Actions it is 100 + the workflow run number (always increasing);
// local builds use 7. The floor of 7 keeps it above every APK published before 1.0.0.
val appVersionCode: Int = (
    (findProperty("appVersionCode") as String?)?.trim()?.toIntOrNull()
        ?: System.getenv("GITHUB_RUN_NUMBER")?.trim()?.toIntOrNull()?.let { 100 + it }
        ?: 7
    ).coerceAtLeast(7)

val generatedWorkshopAssetsDir = layout.buildDirectory.dir("generated/workshop/assets")

android {
    namespace = "com.tml.pockethoster"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.tml.pockethoster"
        minSdk = 26
        targetSdk = 36
        // versionCode only ever goes up (see appVersionCode above). Android refuses a lower one over a higher one.
        versionCode = appVersionCode
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "TARGET_ABI", "\"$targetAbiProp\"")

        ndk {
            abiFilters += requestedAbis
        }
    }

    sourceSets {
        getByName("main") {
            assets.srcDir(generatedWorkshopAssetsDir)
        }
    }

    // Signing: a private key from the POCKETHOSTER_KEYSTORE_* env vars (CI secrets) wins when present;
    // otherwise the committed shared key in app/signing/ signs BOTH debug and release builds, so every
    // APK carries the same signature and installs over the previous one (no "package conflicts").
    val releaseKeystorePath = System.getenv("POCKETHOSTER_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
    val releaseKeystorePassword = System.getenv("POCKETHOSTER_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
    val releaseKeyAlias = System.getenv("POCKETHOSTER_KEY_ALIAS")?.takeIf { it.isNotBlank() }
    val releaseKeyPassword = System.getenv("POCKETHOSTER_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
    val hasSecretSigning = releaseKeystorePath != null &&
        File(releaseKeystorePath).isFile &&
        releaseKeystorePassword != null &&
        releaseKeyAlias != null &&
        releaseKeyPassword != null
    val sharedSigningDir = project.file("signing")
    val sharedSigningProps = Properties().apply {
        val f = File(sharedSigningDir, "shared-signing.properties")
        if (f.isFile) f.inputStream().use { load(it) }
    }
    val sharedStoreFile = sharedSigningProps.getProperty("storeFile")?.let { File(sharedSigningDir, it) }
    val hasSharedSigning = sharedStoreFile?.isFile == true
    val minifyReleaseProp = ((findProperty("minifyRelease") as String?) ?: "false").toBoolean()

    signingConfigs {
        if (hasSecretSigning || hasSharedSigning) {
            create("pockethoster") {
                if (hasSecretSigning) {
                    storeFile = File(releaseKeystorePath!!)
                    storePassword = releaseKeystorePassword
                    keyAlias = releaseKeyAlias
                    keyPassword = releaseKeyPassword
                } else {
                    storeFile = sharedStoreFile
                    storeType = sharedSigningProps.getProperty("storeType", "pkcs12")
                    storePassword = sharedSigningProps.getProperty("storePassword")
                    keyAlias = sharedSigningProps.getProperty("keyAlias")
                    keyPassword = sharedSigningProps.getProperty("keyPassword")
                }
            }
        }
    }
    val appSigning = if (hasSecretSigning || hasSharedSigning) signingConfigs.getByName("pockethoster") else null
    logger.lifecycle(
        "tML Pocket Hoster signing: " + when {
            hasSecretSigning -> "private key from POCKETHOSTER_KEYSTORE_* (CI secret)"
            hasSharedSigning -> "shared key app/signing/${sharedStoreFile!!.name}"
            else -> "Android debug key (app/signing missing)"
        } + ", versionCode $appVersionCode",
    )

    buildTypes {
        debug {
            // Same applicationId and same key as release, so debug and release install over each other.
            if (appSigning != null) signingConfig = appSigning
        }
        release {
            // Non-debuggable release build removes ART JDWP overhead & Compose debug tracing.
            isDebuggable = false
            isMinifyEnabled = minifyReleaseProp
            if (minifyReleaseProp) {
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            }
            signingConfig = appSigning ?: signingConfigs.getByName("debug")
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

    lint {
        checkReleaseBuilds = false
    }

    packaging {
        // libproot.so and libproot-loader.so (built by native/proot/build-proot.sh, placed in
        // src/main/jniLibs/arm64-v8a by CI) are executables, not libraries the app loads. They
        // must be extracted to nativeLibraryDir at install time, the only app folder Android 10+
        // lets an app execute files from (W^X), so legacy (extracted) packaging is required.
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // commons-compress, commons-io and commons-lang3 each ship these.
            excludes += "/META-INF/{LICENSE.txt,NOTICE.txt}"
            excludes += "/META-INF/versions/*/module-info.class"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// ---- UI text: one strings file per language ------------------------------------------------
// All UI text lives in sharedUi/src/commonMain/composeResources/values/strings.xml (English) and
// one values-<code>/strings.xml per translation (values-ru = Russian). A new language is just a
// translated copy of that file in a new values-<code>/ folder. :sharedUi reads these files as
// Compose resources (Res.string.*). This task hands every one of them to the Android app as
// Android resources (R.string.*), so the app has no strings.xml of its own, and writes
// res/xml/locales_config.xml listing each language. Compose takes ' and " literally while Android
// needs them escaped, so the copy adds those backslashes (and keeps edge spaces with "...").
@CacheableTask
abstract class SyncSharedStringsTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val stringFiles: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun sync() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        val tags = mutableListOf<String>()
        stringFiles.files.sortedBy { it.path }.forEach { src ->
            val folder = src.parentFile.name // values, values-ru, values-pt-rBR, ...
            val dst = File(out, "$folder/strings.xml")
            dst.parentFile.mkdirs()
            dst.writeText(toAndroidXml(src.readText(Charsets.UTF_8)), Charsets.UTF_8)
            languageTagOf(folder)?.let { tags += it }
        }
        // The manifest's android:localeConfig (Android 13+ "App languages"): one entry per folder.
        val ordered = tags.distinct().sortedWith(compareBy({ it != "en" }, { it }))
        File(out, "xml").mkdirs()
        File(out, "xml/locales_config.xml").writeText(
            buildString {
                append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
                append("<!-- Generated from sharedUi composeResources/values*/strings.xml. -->\n")
                append("<locale-config xmlns:android=\"http://schemas.android.com/apk/res/android\">\n")
                ordered.forEach { append("    <locale android:name=\"$it\" />\n") }
                append("</locale-config>\n")
            },
            Charsets.UTF_8,
        )
    }

    // values -> en (the default file is English), values-ru -> ru, values-pt-rBR -> pt-BR,
    // values-b+sr+Latn -> sr-Latn. Same mapping as :sharedUi's generateSupportedLanguages.
    private fun languageTagOf(folder: String): String? = when {
        folder == "values" -> "en"
        folder.startsWith("values-b+") -> folder.removePrefix("values-b+").replace('+', '-')
        folder.startsWith("values-") -> folder.removePrefix("values-").split('-')
            .let { parts -> (listOf(parts.first()) + parts.drop(1).map { it.removePrefix("r") }).joinToString("-") }
        else -> null
    }

    private fun toAndroidXml(xml: String): String {
        val noComments = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL).replace(xml, "")
        val textElement = Regex("(<(string|item)(?:\\s[^>]*)?>)(.*?)(</\\2>)", RegexOption.DOT_MATCHES_ALL)
        return textElement.replace(noComments) { m ->
            m.groupValues[1] + toAndroidText(m.groupValues[3]) + m.groupValues[4]
        }
    }

    // Compose text -> Android text: escape ' and ", leave existing \x escapes (\n, \u0020) alone,
    // escape a leading @ or ?, and wrap in quotes when it starts or ends with a space.
    private fun toAndroidText(text: String): String {
        val s = text.replace("&quot;", "\"").replace("&apos;", "'")
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                sb.append(c).append(s[i + 1]); i += 2; continue
            }
            if (c == '\'' || c == '"') sb.append('\\')
            sb.append(c)
            i++
        }
        var r = sb.toString()
        if (r.startsWith("@") || r.startsWith("?")) r = "\\" + r
        if (r.isNotEmpty() && (r.first().isWhitespace() || r.last().isWhitespace())) r = "\"" + r + "\""
        return r
    }
}

val sharedStringsDir = rootProject.layout.projectDirectory.dir("sharedUi/src/commonMain/composeResources")

androidComponents {
    onVariants { variant ->
        val syncTask = tasks.register<SyncSharedStringsTask>(
            "syncSharedStrings" + variant.name.replaceFirstChar { it.uppercase() },
        ) {
            group = "build"
            description = "Copies every shared values*/strings.xml into the app's Android resources."
            // Every language folder: values/ (English), values-ru/, and any values-<code>/ added later.
            stringFiles.from(sharedStringsDir.asFileTree.matching { include("values*/strings.xml") })
        }
        variant.sources.res?.addGeneratedSourceDirectory(syncTask, SyncSharedStringsTask::outputDir)
    }
}

val syncWorkshopBridge by tasks.registering {
    group = "workshop"
    description = "Packages compiled SteamKit2 Workshop bridge assemblies into assets/workshop/workshop.zip."

    val publishDir = rootProject.file("workshop-bridge/publish")
    val outAssetsDir = generatedWorkshopAssetsDir

    // Rebuild the bundle if the bridge was published after an initial UI-only build.
    inputs.files(fileTree(publishDir) { include("*.dll", "*.json") })
    outputs.dir(outAssetsDir)

    doLast {
        val assetsRoot = outAssetsDir.get().asFile
        assetsRoot.deleteRecursively()
        val workshopDir = File(assetsRoot, "workshop").apply { mkdirs() }
        val manifest = Properties()

        val entryDll = File(publishDir, "PocketHoster.Workshop.dll")
        if (entryDll.isFile) {
            val zipOutFile = File(workshopDir, "workshop.zip")
            var dllCount = 0
            ZipOutputStream(zipOutFile.outputStream().buffered()).use { zos ->
                publishDir.listFiles()
                    ?.filter { it.isFile && (it.name.endsWith(".dll") || it.name.endsWith(".json")) }
                    ?.sortedBy { it.name }
                    ?.forEach { f ->
                        zos.putNextEntry(ZipEntry(f.name))
                        f.inputStream().use { input -> input.copyTo(zos) }
                        zos.closeEntry()
                        if (f.name.endsWith(".dll")) dllCount++
                    }
            }
            manifest.setProperty("bundled", "true")
            manifest.setProperty("dllCount", dllCount.toString())
            logger.lifecycle("Bundled PocketHoster.Workshop bridge ($dllCount assemblies)")
        } else {
            manifest.setProperty("bundled", "false")
            logger.lifecycle("workshop-bridge/publish not found; skipping Workshop bridge bundling")
        }
        File(workshopDir, "manifest.properties").outputStream().use { manifest.store(it, null) }
    }
}

tasks.matching { task ->
    task.name != "syncWorkshopBridge" &&
        !task.name.contains("UnitTest") && (
            task.name.endsWith("Assets") ||
                task.name.endsWith("JniLibFolders") ||
                task.name.contains("Lint") ||
                task.name.contains("SourceSetPaths")
            )
}.configureEach {
    dependsOn(syncWorkshopBridge)
}

dependencies {
    // Platform-free core shared with the iOS app (Kotlin Multiplatform).
    implementation(project(":shared"))
    // The app's UI in Compose Multiplatform (theme, components, screens), shared with iOS.
    implementation(project(":sharedUi"))

    implementation("androidx.core:core-ktx:1.15.0")
    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // tar.gz and zip extraction with symlinks, hard links and Unix modes (Installations).
    implementation("org.apache.commons:commons-compress:1.28.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    // Real org.json for JVM unit tests (android.jar only has stubs that throw).
    testImplementation("org.json:json:20250517")

    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
