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
        versionCode = 1
        versionName = "0.1.0-usb-probe"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("com.github.Ernest-su:adb:v0.2.1")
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

androidComponents {
    onVariants(selector().all()) { variant ->
        val task = tasks.register<StageDexHelper>("stageDexHelper" + variant.name.replaceFirstChar { it.uppercaseChar() }) {
            helper.set(rootProject.layout.projectDirectory.file("../server/scrcpydex-server.jar"))
            outputDir.set(layout.buildDirectory.dir("generated/dexAssets/" + variant.name))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(task, StageDexHelper::outputDir)
    }
}
