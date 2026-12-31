plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.fitbitreader"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.fitbitreader"
        minSdk = 26
        targetSdk = 34
    }
    
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.6.1") // Manifestのテーマ用
    implementation("androidx.media:media:1.7.0") // イヤホンボタン検知用
}
