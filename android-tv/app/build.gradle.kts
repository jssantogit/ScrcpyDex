import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
}
android {
    namespace = "com.scrcpydex.tv"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.scrcpydex.tv"
        minSdk = 26
        targetSdk = 33
        versionCode = 3
        versionName = "0.3.1-alpha"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("com.github.Ernest-su:adb:v0.2.1")
    implementation("org.conscrypt:conscrypt-android:2.5.2")
    implementation("org.bouncycastle:bcprov-jdk18on:1.82")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.82")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
}

abstract class StageDexHelper : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val helper: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun stage() {
        val destination = outputDir.file("scrcpydex-server.jar").get().asFile
        destination.parentFile.mkdirs()
        helper.get().asFile.copyTo(destination, overwrite = true)
    }
}

/** Reuse the desktop artwork in place, never maintain a second binary copy. */
abstract class StageDesktopArtwork : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val logo: RegularFileProperty
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val devices: DirectoryProperty
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty
    @TaskAction
    fun stage() {
        val target=outputDir.get().asFile
        target.deleteRecursively()
        val brand=target.resolve("brand")
        brand.mkdirs()
        logo.get().asFile.copyTo(brand.resolve("app_transparent.png"),overwrite=true)
        val renders=target.resolve("devices")
        renders.mkdirs()
        devices.get().asFile.listFiles().orEmpty().filter { it.isFile && it.extension.equals("png",true) }
            .forEach { it.copyTo(renders.resolve(it.name),overwrite=true) }
        check(renders.resolve("s23.png").isFile) { "Missing desktop Galaxy S23 artwork" }
    }
}

abstract class StageScrcpyServer : DefaultTask() {
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun stage() {
        val destination = outputDir.file("scrcpy-server-v5.0.1").get().asFile
        destination.parentFile.mkdirs()
        val temporary = destination.resolveSibling(destination.name + ".tmp")
        try {
            val connection = URI("https://github.com/Genymobile/scrcpy/releases/download/v5.0.1/scrcpy-server-v5.0.1").toURL().openConnection()
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.getInputStream().use { input ->
                temporary.outputStream().use { output ->
                    val bytes = ByteArray(8192)
                    var size = 0
                    while (true) {
                        val count = input.read(bytes)
                        if (count < 0) break
                        size += count
                        check(size <= 733930) { "Unexpected server size" }
                        output.write(bytes, 0, count)
                    }
                    check(size == 733930) { "Incomplete scrcpy server" }
                }
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(temporary.readBytes())
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            check(digest == "764eb6f79811d5211fe9df341120882ba9994c7a61b897d7bf3fb662e53bc536") { "scrcpy server SHA-256 mismatch" }
            temporary.copyTo(destination, overwrite = true)
        } finally {
            temporary.delete()
        }
    }
}

androidComponents {
    onVariants(selector().all()) { variant ->
        val task = tasks.register<StageDexHelper>("stageDexHelper" + variant.name.replaceFirstChar { it.uppercaseChar() }) {
            helper.set(rootProject.layout.projectDirectory.file("../server/scrcpydex-server.jar"))
            outputDir.set(layout.buildDirectory.dir("generated/dexAssets/" + variant.name))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(task, StageDexHelper::outputDir)
        val artwork = tasks.register<StageDesktopArtwork>("stageDesktopArtwork" + variant.name.replaceFirstChar { it.uppercaseChar() }) {
            logo.set(rootProject.layout.projectDirectory.file("../assets/app_transparent.png"))
            devices.set(rootProject.layout.projectDirectory.dir("../src/ScrcpyDex.App/Assets/Devices"))
            outputDir.set(layout.buildDirectory.dir("generated/desktopArtwork/" + variant.name))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(artwork, StageDesktopArtwork::outputDir)
        val server = tasks.register<StageScrcpyServer>("stageScrcpyServer" + variant.name.replaceFirstChar { it.uppercaseChar() }) {
            outputDir.set(layout.buildDirectory.dir("generated/scrcpyAssets/" + variant.name))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(server, StageScrcpyServer::outputDir)
    }
}

/** Evidence for audit; hashes record resolved bytes, not an independently trusted lockfile. */
tasks.register("auditRuntimeArtifacts") {
    val runtime = configurations.named("debugRuntimeClasspath")
    val report = layout.buildDirectory.file("reports/audit/runtime-artifacts.tsv")
    outputs.file(report)
    outputs.upToDateWhen { false }
    doLast {
        val file = report.get().asFile
        file.parentFile.mkdirs()
        val artifacts = runtime.get().incoming.artifacts.artifacts.sortedBy { it.id.componentIdentifier.displayName + ":" + it.file.name }
        check(artifacts.isNotEmpty()) { "No runtime dependencies resolved" }
        file.bufferedWriter().use { writer ->
            writer.appendLine("component\tartifact\tbytes\tsha256")
            for (artifact in artifacts) {
                val digest = MessageDigest.getInstance("SHA-256")
                artifact.file.inputStream().use { input ->
                    val bytes = ByteArray(65536)
                    while (true) {
                        val count = input.read(bytes)
                        if (count < 0) break
                        digest.update(bytes,0,count)
                    }
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                writer.appendLine(listOf(artifact.id.componentIdentifier.displayName,artifact.file.name,artifact.file.length(),hash).joinToString("\t"))
            }
        }
    }
}
