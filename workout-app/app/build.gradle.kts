import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// 공공데이터포털 인증키(일반 인증키 Decoding): local.properties 에 dataGoKrKey=... (저장소에 안 올라감). 없으면 날씨 없이 짬
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "app.workoutplanner"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.workoutplanner"
        minSdk = 28
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"
        buildConfigField("String", "DATA_GO_KR_KEY", "\"${localProps.getProperty("dataGoKrKey", "")}\"")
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
    implementation(project(":planner"))
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation("androidx.health.connect:connect-client:1.1.0")
}
