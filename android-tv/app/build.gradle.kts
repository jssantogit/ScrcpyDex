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

val stageDexHelper by tasks.registering(Copy::class) {
    from(rootProject.file("../server/scrcpydex-server.jar"))
    into(layout.buildDirectory.dir("generated/dexAssets"))
    doFirst { check(rootProject.file("../server/scrcpydex-server.jar").isFile) }
}
android.sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/dexAssets"))
tasks.named("preBuild").configure { dependsOn(stageDexHelper) }
