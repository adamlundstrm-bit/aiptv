import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Datorversionen av AIP TV (Windows).
// Den använder samma källkod som TV-appen (app/src/main/java) – allt utom det som bara finns på Android
// (uppstarten, uppdatering via APK och Google TV:s "Fortsätt titta"). De få Android-klasser som den
// gemensamma koden använder finns i en tunn dator-version under desktop/src/main/kotlin/compat.

val buildNumber: Int = (project.findProperty("BUILD_NUMBER") as String?)?.toIntOrNull() ?: 0
val updateUrl: String = (project.findProperty("UPDATE_URL") as String?)?.trim() ?: ""
val tmdbKey: String = (project.findProperty("TMDB_KEY") as String?)?.trim() ?: ""
val sportsKey: String = (project.findProperty("SPORTS_KEY") as String?)?.trim() ?: ""

val shared = "../app/src/main/java"
val sharedExcludes = listOf(
    "se/aiptv/tv/App.kt",
    "se/aiptv/tv/MainActivity.kt",
    "se/aiptv/tv/data/Services.kt",
    "se/aiptv/tv/player/ExoEngine.kt",
    "se/aiptv/tv/ui/PlatformFont.kt",
)

// BuildConfig som på Android (version, nycklar och uppdateringsadress).
val genDir = layout.buildDirectory.dir("generated/buildconfig")
val genBuildConfig by tasks.registering {
    val out = genDir
    inputs.property("v", "$buildNumber|$updateUrl|${tmdbKey.length}|${sportsKey.length}")
    outputs.dir(out)
    doLast {
        val f = out.get().file("se/aiptv/tv/BuildConfig.kt").asFile
        f.parentFile.mkdirs()
        f.writeText("""
            package se.aiptv.tv
            object BuildConfig {
                const val VERSION_CODE: Int = ${100 + buildNumber}
                const val VERSION_NAME: String = "1.0.$buildNumber"
                const val UPDATE_URL: String = "$updateUrl"
                const val TMDB_KEY: String = "$tmdbKey"
                const val SPORTS_KEY: String = "$sportsKey"
                const val DEBUG: Boolean = false
            }
        """.trimIndent())
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    sourceSets["main"].kotlin.srcDir(genDir)
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
sourceSets["main"].kotlin {
    srcDir(shared)
    exclude(sharedExcludes)
}
tasks.named("compileKotlin") { dependsOn(genBuildConfig) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.desktop.windows_x64)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Samma org.json som på Android, och JSON-läsaren som Androids JsonReader bygger på.
    implementation("org.json:json:20240303")
    implementation("com.google.code.gson:gson:2.11.0")
    // Androids XML-läsare (XmlPullParser) för programguiden.
    implementation("net.sf.kxml:kxml2:2.3.0")
    // Bilder: Coil 3 fungerar på datorn.
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")
    implementation("io.coil-kt.coil3:coil-svg:3.0.4")
    // SVG-loggor (sportlagen): JSVG klarar CSS-klasser i <style>, som Skias egen SVG-läsare ritar svart.
    implementation("com.github.weisj:jsvg:2.2.0")
    implementation("com.google.zxing:core:3.5.3")
    // VLC-motorn på datorn.
    implementation("uk.co.caprica:vlcj:4.8.3")
}

compose.desktop {
    application {
        mainClass = "se.aiptv.tv.desktop.MainKt"
        // Kraschar Java själv (t.ex. i VLC) skrivs en logg i installationsmappen (%LOCALAPPDATA%\AIP TV).
        jvmArgs += listOf("-Xmx1g", "-Dfile.encoding=UTF-8", "-XX:ErrorFile=\$ROOTDIR/krasch-%p.log")
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "AIP TV"
            packageVersion = "1.0.$buildNumber"
            description = "AIP TV"
            vendor = "AIP TV"
            // VLC (libvlc.dll + plugins) läggs här av GitHub innan bygget, så att ingen separat VLC behövs.
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
            // jdk.crypto.ec behövs för HTTPS (TLS), resten enligt suggestRuntimeModules.
            modules("java.instrument", "java.sql", "java.naming", "jdk.unsupported", "jdk.crypto.ec")
            windows {
                // Samma id varje gång, så att en ny version ersätter den gamla vid installation.
                upgradeUuid = "6f1c2a7e-4b8d-4c1e-9a52-3d7e0b9f8a11"
                menuGroup = "AIP TV"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                iconFile.set(project.file("icon.ico"))
            }
        }
    }
}
