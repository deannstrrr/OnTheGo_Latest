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
    (project.findProperty(name) as String?) ?: localProps.getProperty(name) ?: ""

android {
    namespace = "com.onthego.qc"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.onthego.qc"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.1.0"
        buildConfigField("String", "BACKEND_URL", "\"${backendSetting("onthego.backendUrl")}\"")
        buildConfigField("String", "BACKEND_PUBLISHABLE_KEY", "\"${backendSetting("onthego.publishableKey")}\"")
    }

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
