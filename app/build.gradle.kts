plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val appVersion = "0.3.0"

// Release signing comes from environment variables (set by the GitHub Actions release workflow).
val nyxKeystorePath: String? = providers.environmentVariable("NYX_KEYSTORE_PATH").orNull
val defaultServerUrl = providers.environmentVariable("NYX_SUPABASE_API_BASE_URL")
    .map { it.ifBlank { "https://nyx-server.nyxapp.workers.dev" } }
    .orElse("https://nyx-server.nyxapp.workers.dev").get()
val supabasePublishableKey = providers.environmentVariable("NYX_SUPABASE_PUBLISHABLE_KEY")
    .map { it.ifBlank { "sb_publishable_epWLmYYB5oFVSseH0Qi4hA_4pwpSV72" } }
    .orElse("sb_publishable_epWLmYYB5oFVSseH0Qi4hA_4pwpSV72").get()
val supabaseProjectUrl = providers.environmentVariable("NYX_SUPABASE_PROJECT_URL")
    .map { it.ifBlank { "https://ojvqriovedmweitvooxz.supabase.co" } }
    .orElse("https://ojvqriovedmweitvooxz.supabase.co").get()
fun buildConfigSecret(name: String): String = providers.environmentVariable(name).orElse("").get()
    .replace("\\", "\\\\").replace("\"", "\\\"")

android {
    namespace = "com.nyx.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.nyx.app"
        minSdk = 26
        targetSdk = 36
        // versionCode grows with every CI run so updates always install over older builds.
        versionCode = providers.environmentVariable("GITHUB_RUN_NUMBER").map { it.toInt() }.getOrElse(1)
        versionName = appVersion

        buildConfigField("String", "APP_VERSION", "\"$appVersion\"")
        buildConfigField("String", "DEFAULT_SERVER_URL", "\"$defaultServerUrl\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabasePublishableKey\"")
        buildConfigField("String", "SUPABASE_PROJECT_URL", "\"$supabaseProjectUrl\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\"${buildConfigSecret("NYX_FIREBASE_API_KEY")}\"")
        buildConfigField("String", "FIREBASE_APP_ID", "\"${buildConfigSecret("NYX_FIREBASE_APP_ID")}\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${buildConfigSecret("NYX_FIREBASE_PROJECT_ID")}\"")
        buildConfigField("String", "FIREBASE_SENDER_ID", "\"${buildConfigSecret("NYX_FIREBASE_SENDER_ID")}\"")
        buildConfigField("String", "GOOGLE_SERVER_CLIENT_ID", "\"${buildConfigSecret("NYX_GOOGLE_SERVER_CLIENT_ID")}\"")
    }

    signingConfigs {
        if (nyxKeystorePath != null) {
            create("release") {
                storeFile = file(nyxKeystorePath)
                storePassword = providers.environmentVariable("NYX_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("NYX_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("NYX_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfigs.findByName("release")?.let { signingConfig = it }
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
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(libs.play.services.location)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.webrtc.android)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.sqlite)

    testImplementation(libs.junit)
}
