import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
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
        // 후기 받는 구글 시트(Apps Script 웹앱) 주소. local.properties 의 review.url (깃허브에 안 올라감)
        val local = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
        buildConfigField("String", "REVIEW_URL", "\"${local.getProperty("review.url", "")}\"")
        // 후기를 Supabase reviews 표에도 넣음. local.properties 의 supabase.url, supabase.key (공개용 키 sb_publishable_… 만. 비밀 키 금지)
        buildConfigField("String", "SUPABASE_URL", "\"${local.getProperty("supabase.url", "")}\"")
        buildConfigField("String", "SUPABASE_KEY", "\"${local.getProperty("supabase.key", "")}\"")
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
