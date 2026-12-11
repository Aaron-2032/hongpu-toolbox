import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signingProps = Properties().apply {
    val f = rootProject.file("signing/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

val versionProps = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}

android {
    namespace = "com.hongpu.autosilent"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.hongpu.autosilent"   // 不可更改，否則無法覆蓋安裝
        minSdk = 26
        targetSdk = 34
        versionCode = versionProps.getProperty("versionCode").toInt()
        versionName = versionProps.getProperty("versionName")
        buildConfigField("String", "UPDATE_URL",
            "\"https://github.com/Aaron-2032/hongpu-toolbox/releases/latest/download/version.json\"")
    }
    buildFeatures { buildConfig = true }
    signingConfigs {
        getByName("debug") {
            // 固定使用 v1 的同一把簽章，才能覆蓋安裝。金鑰與密碼都在 signing/（不進 git）
            storeFile = rootProject.file("signing/debug.keystore")
            storePassword = signingProps.getProperty("storePassword")
            keyAlias = signingProps.getProperty("keyAlias", "androiddebugkey")
            keyPassword = signingProps.getProperty("keyPassword")
        }
    }
    buildTypes {
        getByName("release") {
            // 正式版（不可除錯），沿用同一把簽章以便覆蓋安裝
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // 只在本機產生 UI 截圖時使用（SCREENSHOTS=1）；正式發佈的建置與測試不受影響
    if (System.getenv("SCREENSHOTS") == "1") {
        testOptions.unitTests.isIncludeAndroidResources = true
        sourceSets.getByName("test").java.srcDir("src/screenshotTest/java")
    }
}

dependencies {
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    if (System.getenv("SCREENSHOTS") == "1") testImplementation("org.robolectric:robolectric:4.13")
}
