import java.net.URI
import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

/** Downloads the pinned build of sonora-core, refuses it when its checksum is off, and unpacks it. */
abstract class FetchCore : DefaultTask() {
    @get:Input abstract val commit: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:OutputDirectory abstract val out: DirectoryProperty
    @get:Inject abstract val files: FileSystemOperations
    @get:Inject abstract val archives: ArchiveOperations

    @TaskAction
    fun fetch() {
        val archive = temporaryDir.resolve("android.tar.gz")
        // The registry hands a pass for public packages to anyone, and names each file by its checksum.
        val pass = URI("https://ghcr.io/token?service=ghcr.io&scope=repository:sonorahq/sonora-core:pull").toURL().readText()
        val token = checkNotNull(Regex("\"token\":\"([^\"]+)\"").find(pass)) { "ghcr.io handed out no pass" }.groupValues[1]
        val file = URI("https://ghcr.io/v2/sonorahq/sonora-core/blobs/sha256:${sha256.get()}").toURL().openConnection()
        file.setRequestProperty("Authorization", "Bearer $token")
        file.getInputStream().use { from -> archive.outputStream().use { from.copyTo(it) } }
        val found = MessageDigest.getInstance("SHA-256").digest(archive.readBytes())
            .joinToString("") { "%02x".format(it) }
        check(found == sha256.get()) { "sonora-core ${commit.get()} has checksum $found, core.lock names ${sha256.get()}" }
        files.sync {
            from(archives.tarTree(archives.gzip(archive)))
            into(out)
        }
    }
}

/** Takes the desktop app's Inter faces under names Android accepts. */
abstract class CopyFonts : DefaultTask() {
    @get:InputFiles abstract val fonts: ConfigurableFileCollection
    @get:OutputDirectory abstract val out: DirectoryProperty

    @TaskAction
    fun copy() = fonts.forEach {
        it.copyTo(out.get().file("font/" + it.name.lowercase().replace('-', '_')).asFile, overwrite = true)
    }
}

val lock = Properties().apply { rootProject.file("core.lock").inputStream().use(::load) }
val fetchCore = tasks.register<FetchCore>("fetchCore") {
    commit = lock.getProperty("commit")
    sha256 = lock.getProperty("sha256")
    out = layout.buildDirectory.dir("core")
}

// SONORA_CORE names a folder that sonora-core's `scripts/mobile android` wrote, to try a change out.
val ownCore: String? = providers.environmentVariable("SONORA_CORE").orNull
val core: File = ownCore?.let(::File) ?: layout.buildDirectory.dir("core").get().asFile
if (ownCore == null) tasks.named { it == "preBuild" }.configureEach { dependsOn(fetchCore) }

val copyFonts = tasks.register<CopyFonts>("copyFonts") {
    fonts.from(listOf("Regular", "Medium", "SemiBold", "Bold").map { rootProject.file("../assets/fonts/Inter-$it.ttf") })
    out = layout.buildDirectory.dir("generated/fonts")
}

/** The licences of what the core links, for the page that lists them. */
val copyNotices = tasks.register<CopyNotices>("copyNotices") {
    from = core.resolve("crates.json")
    if (ownCore == null) dependsOn(fetchCore)
    out = layout.buildDirectory.dir("generated/notices")
}

abstract class CopyNotices : DefaultTask() {
    @get:InputFile abstract val from: RegularFileProperty
    @get:OutputDirectory abstract val out: DirectoryProperty

    @TaskAction
    fun copy() {
        from.get().asFile.copyTo(out.get().file("crates.json").asFile, overwrite = true)
    }
}

/** The version of the desktop app this fork stands on. */
val sonoraVersion = Regex("""(?m)^version = "(\d+)\.(\d+)\.(\d+)"""")
    .find(rootProject.file("../Cargo.toml").readText())!!.groupValues.drop(1).map(String::toInt)

android {
    namespace = "org.sonorahq.sonora"
    compileSdk = 36

    defaultConfig {
        // Not the id of an official build, so both can be installed side by side.
        applicationId = "org.sonorahq.sonora.community"
        // The bindings of the core call Reference.reachabilityFence, which Android 9 brought.
        minSdk = 28
        targetSdk = 36
        versionCode = sonoraVersion.fold(0) { code, part -> code * 1000 + part }
        versionName = sonoraVersion.joinToString(".")
        // The published core is built for 64-bit ARM alone.
        ndk { abiFilters += "arm64-v8a" }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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

    sourceSets["main"].apply {
        jniLibs.srcDir(core.resolve("jniLibs"))
        kotlin.srcDir(core.resolve("bindings"))
    }
}

androidComponents.onVariants { variant ->
    variant.sources.res?.addGeneratedSourceDirectory(copyFonts, CopyFonts::out)
    variant.sources.assets?.addGeneratedSourceDirectory(copyNotices, CopyNotices::out)
}

kotlin {
    jvmToolchain(21)
    compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.runtime)
    implementation(libs.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
    implementation(libs.webkit)
    implementation(libs.browser)
    implementation(libs.annotation)
    implementation(libs.jna) { artifact { type = "aar" } }
    testImplementation(libs.junit)
    // Android's own JSON classes are empty shells in unit tests.
    testImplementation(libs.json)
}
