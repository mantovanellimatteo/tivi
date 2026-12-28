import java.util.Properties

// Chiavi personali facoltative in local.properties (mai nel repository): tmdb.key=…, omdb.key=…
val localProps = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
// Build da distribuire (./gradlew assembleRelease -PpublicBuild): niente chiavi personali né strumenti di sviluppo.
val publicBuild = project.hasProperty("publicBuild")
// Identità dell'app presso Google (accesso a Drive): non è personale, va anche nelle build da distribuire.
// -Pgoogle.clientId=… -Pgoogle.clientSecret=… le sostituiscono (prove).
fun appKey(name: String) = "\"" + (project.findProperty(name) as String? ?: localProps.getProperty(name) ?: "").trim().replace("\"", "") + "\""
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
        minSdk = 25
        targetSdk = 36
        versionCode = 41
        versionName = "0.8.1b8"
        // Strumenti di sviluppo (playlist via adb). Da disattivare per la versione finale.
        buildConfigField("boolean", "DEBUG_TOOLS", (!publicBuild).toString())
        buildConfigField("String", "TMDB_KEY", localKey("tmdb.key"))
        buildConfigField("String", "OMDB_KEY", localKey("omdb.key"))
        buildConfigField("String", "GOOGLE_CLIENT_ID", appKey("google.clientId"))
        buildConfigField("String", "GOOGLE_CLIENT_SECRET", appKey("google.clientSecret"))
        // Repository GitHub da cui l'app scarica gli aggiornamenti (release con l'APK allegato).
        // -PupdateApi=URL sostituisce l'indirizzo della release (prove con un server locale).
        val updateApi = (project.findProperty("updateApi") as String?) ?: "https://api.github.com/repos/mantovanellimatteo/tivi/releases/latest"
        buildConfigField("String", "UPDATE_API", "\"$updateApi\"")
        // -PforceTouch: interfaccia da telefono anche sulla TV (per provare i comandi a tocco con adb).
        buildConfigField("boolean", "FORCE_TOUCH", project.hasProperty("forceTouch").toString())
        (project.findProperty("versionNameOverride") as String?)?.let { versionName = it }
        (project.findProperty("versionCodeOverride") as String?)?.let { versionCode = it.toInt() }
    }

    // Firma delle release: chiave dedicata indicata in local.properties (release.storeFile…).
    // Senza, si usa quella di sviluppo: va bene per provare, ma gli aggiornamenti richiedono sempre la stessa chiave.
    // -PdevSigning: firma di sviluppo anche se la chiave dedicata c'è (per TV con una build di sviluppo installata).
    val releaseStore = localProps.getProperty("release.storeFile")?.takeUnless { project.hasProperty("devSigning") }?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseStore != null) create("release") {
            storeFile = releaseStore
            storePassword = localProps.getProperty("release.storePassword")
            keyAlias = localProps.getProperty("release.keyAlias")
            keyPassword = localProps.getProperty("release.keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (releaseStore != null) "release" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources {
            // Dati di Bouncy Castle che l'app non usa (algoritmi post-quantistici, messaggi dei certificati
            // in varie lingue) e file di licenza/versione delle librerie: solo peso nell'APK.
            excludes += listOf(
                "org/bouncycastle/**",
                "META-INF/*.version", "META-INF/**/LICENSE.txt", "META-INF/LICENSE*", "META-INF/NOTICE*",
                "META-INF/*.kotlin_module", "DebugProbesKt.bin", "kotlin-tooling-metadata.json",
            )
        }
    }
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
