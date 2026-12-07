import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// Versiunea aplicatiei — schimb-o aici la fiecare release (trebuie sa fie X.Y.Z)
val appVersion = "1.2.0"

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.foundation.ExperimentalFoundationApi",
        )
    }
}

dependencies {
    implementation(project(":innertube"))
    implementation(project(":lrclib"))
    implementation(project(":kugou"))

    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation(libs.coroutines.swing)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.jna)
    implementation(libs.jna.platform)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.okio)
    implementation(libs.jaudiotagger)
    implementation(libs.isoparser)
    implementation(libs.mp4muxer)
    implementation(libs.jcefmaven)
    implementation(libs.sqlite.jdbc)
    implementation(libs.ktor.client.core) // unele functii din innertube intorc tipuri ktor
}

compose.desktop {
    application {
        mainClass = "com.j.m3play.desktop.MainKt"
        jvmArgs += listOf("-Xmx512m", "-XX:+UseSerialGC", "-Dfile.encoding=UTF-8", "-Dm3play.version=$appVersion")
        // necesare pentru browserul de login (JCEF)
        jvmArgs += listOf(
            "--add-opens=java.desktop/sun.awt=ALL-UNNAMED",
            "--add-opens=java.desktop/sun.lwawt=ALL-UNNAMED",
            "--add-opens=java.desktop/sun.lwawt.macosx=ALL-UNNAMED",
            "--add-exports=java.base/java.lang=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
            "--add-exports=java.desktop/sun.java2d=ALL-UNNAMED",
        )

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Deb)
            packageName = "M3Play"
            packageVersion = appVersion
            description = "M3 Play pentru desktop"
            vendor = "M3Play Desktop"
            licenseFile.set(rootProject.file("LICENSE"))
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
            includeAllModules = true

            windows {
                menu = true
                shortcut = true
                dirChooser = true
                perUserInstall = true
                menuGroup = "M3Play"
                upgradeUuid = "8f0b6a52-3d0e-4d3c-9b1e-6a5f2c7e9d41"
            }
            linux {
                packageName = "m3play"
                shortcut = true
            }
        }
    }
}

// Test automat rulat in CI: cautare -> stream -> mpv -> descarcare -> taguri -> versuri
tasks.register<JavaExec>("smokeTest") {
    group = "verification"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.j.m3play.desktop.SmokeTestKt")
    workingDir = projectDir
    systemProperty("m3play.version", appVersion)
}

// Test automat CI pentru browserul de login (JCEF)
tasks.register<JavaExec>("loginSmoke") {
    group = "verification"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.j.m3play.desktop.LoginSmokeKt")
    workingDir = rootProject.projectDir
    jvmArgs(
        "--add-opens=java.desktop/sun.awt=ALL-UNNAMED",
        "--add-opens=java.desktop/sun.lwawt=ALL-UNNAMED",
        "--add-exports=java.base/java.lang=ALL-UNNAMED",
        "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
        "--add-exports=java.desktop/sun.java2d=ALL-UNNAMED",
    )
}
