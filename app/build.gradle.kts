import java.net.URI
import java.util.Base64
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    id("com.google.devtools.ksp") version "2.0.21-1.0.28"
}

// Routing backend settings. Put these in local.properties (not committed) or pass -P on the command line:
//   onthego.backendUrl=https://<project-ref>.supabase.co
//   onthego.publishableKey=sb_publishable_...   (the public client key, never the openrouteservice key)
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun backendSetting(name: String): String =
    ((project.findProperty(name) as String?) ?: localProps.getProperty(name) ?: "").trim()

val backendUrl = backendSetting("onthego.backendUrl").trimEnd('/')
val clientKey = backendSetting("onthego.publishableKey")
require(backendUrl.isEmpty() == clientKey.isEmpty()) {
    "Set the backend URL and public client key together."
}
if (backendUrl.isNotEmpty()) {
    val uri = URI(backendUrl)
    require(uri.scheme == "https" && uri.host != null && uri.rawUserInfo == null &&
        uri.rawPath.isEmpty() && uri.rawQuery == null && uri.rawFragment == null) {
        "Use the HTTPS origin of the Supabase project."
    }
    val publishable = clientKey.matches(Regex("sb_publishable_[A-Za-z0-9_-]+"))
    val legacyAnon = clientKey.matches(Regex("[A-Za-z0-9_-]+[.][A-Za-z0-9_-]+[.][A-Za-z0-9_-]+")) &&
        runCatching {
            val payload = String(Base64.getUrlDecoder().decode(clientKey.split('.')[1]), Charsets.UTF_8)
            groovy.json.JsonSlurper().parseText(payload).let { it is Map<*, *> && it["role"] == "anon" }
        }.getOrDefault(false)
    require(publishable || legacyAnon) { "Use a Supabase publishable or legacy anon key." }
}

android {
    namespace = "com.onthego.qc"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.onthego.qc"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.0.1"
        buildConfigField("String", "BACKEND_URL", "\"${backendUrl}\"")
        buildConfigField("String", "BACKEND_PUBLISHABLE_KEY", "\"${clientKey}\"")
    }

    sourceSets.getByName("test").java.srcDir(rootProject.file("tests"))
    testOptions.unitTests.all { it.workingDir = rootProject.projectDir }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("io.coil-kt:coil-compose:2.7.0") // reference photos (authenticated, disk-cached)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
