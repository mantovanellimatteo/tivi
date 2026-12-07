import java.util.Properties

// Chiavi personali facoltative in local.properties (mai nel repository): tmdb.key=…, omdb.key=…
val localProps = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
// Build da distribuire (./gradlew assembleRelease -PpublicBuild): niente chiavi personali né strumenti di sviluppo.
val publicBuild = project.hasProperty("publicBuild")
fun localKey(name: String) = "\"" + (if (publicBuild) "" else localProps.getProperty(name) ?: "").trim().replace("\"", "") + "\""

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.iptvapp.tv"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "com.iptvapp.tv"
        minSdk = 28
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
        // Strumenti di sviluppo (playlist via adb). Da disattivare per la versione finale.
        buildConfigField("boolean", "DEBUG_TOOLS", (!publicBuild).toString())
        buildConfigField("String", "TMDB_KEY", localKey("tmdb.key"))
        buildConfigField("String", "OMDB_KEY", localKey("omdb.key"))
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.tv.material)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.navigation.compose)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.hls)
    implementation(libs.media3.okhttp)
    implementation(libs.media3.ui.compose)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime)
    implementation(libs.datastore)

    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.okhttp)
    implementation(libs.serialization.json)
    implementation(libs.smbj)
    implementation(libs.zxing.core)
    testImplementation(libs.junit)
}
