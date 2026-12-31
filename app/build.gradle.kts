plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Sätts automatiskt av GitHub när appen byggs där (se .github/workflows/release.yml).
val updateUrl: String = (project.findProperty("UPDATE_URL") as String?)?.trim() ?: ""
// Inbyggda nycklar (GitHub-secrets TMDB_KEY och SPORTS_KEY). Användaren kan ändå lägga in egna.
val tmdbKey: String = (project.findProperty("TMDB_KEY") as String?)?.trim() ?: ""
val sportsKey: String = (project.findProperty("SPORTS_KEY") as String?)?.trim() ?: ""
val buildNumber: Int = (project.findProperty("BUILD_NUMBER") as String?)?.toIntOrNull() ?: 0
val keystorePath: String? = System.getenv("AIPTV_KEYSTORE")
val keystorePassword: String? = System.getenv("AIPTV_KEYSTORE_PASSWORD")

android {
    namespace = "se.aiptv.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "se.aiptv.tv"
        minSdk = 26
        targetSdk = 35
        // Numreras automatiskt av GitHub: bygge nr 7 blir version 1.0.7.
        versionCode = 100 + buildNumber
        versionName = "1.0.$buildNumber"
        buildConfigField("String", "TMDB_KEY", "\"$tmdbKey\"")
        buildConfigField("String", "SPORTS_KEY", "\"$sportsKey\"")
    }

    signingConfigs {
        if (keystorePath != null) create("release") {
            storeFile = file(keystorePath)
            storePassword = keystorePassword
            keyAlias = "aiptv"
            keyPassword = keystorePassword
        }
    }

    buildTypes {
        debug {
            // Testkörning från Android Studio: uppdaterar sig aldrig själv.
            buildConfigField("String", "UPDATE_URL", "\"\"")
        }
        release {
            // Optimerad kod (R8): märkbart snabbare menyer och rullning på TV:n.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "UPDATE_URL", "\"$updateUrl\"")
            // Samma nyckel för varje version, annars vägrar TV:n uppdatera.
            signingConfig = if (keystorePath != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        // Robolectric ger testerna riktiga Android-klasser (JsonReader, org.json) utan TV eller emulator.
        unitTests.isIncludeAndroidResources = true
    }
    packaging {
        jniLibs { useLegacyPackaging = true }
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    // Ikonerna i mobilens meny (Live-TV, Film, Serier, Sport). R8 tar bort de som inte används.
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")
    // Förkompilerar gränssnittet vid installation (Compose skickar med färdiga prestandaprofiler).
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")   // lag- och ligaloggor kommer ofta som SVG
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.tvprovider:tvprovider:1.0.0")
    // VLC-motorn: spelar allt, inkl. text-TV- och DVB-undertexter.
    implementation("org.videolan.android:libvlc-all:3.6.0")
    // ExoPlayer (Media3): kan väljas som första spelare i Inställningar, med VLC som reserv.
    // 1.9 är den senaste som går med compileSdk 35.
    val media3 = "1.9.5"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    implementation("androidx.media3:media3-ui:$media3")

    // Enhetstester (körs av GitHub innan en ny version publiceras).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
