import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 途中の生成物は英数字だけの場所に置く（日本語のフォルダ名で失敗する道具があるため）
layout.buildDirectory.set(file("${System.getProperty("user.home")}/AndroidDev/build/spotnavi"))

// 配布用の署名（作った人が同じだと証明する印）。鍵はGitHubに上げないよう、このフォルダの外に置く
val keyInfo = Properties().apply {
    val f = file("${System.getProperty("user.home")}/AndroidDev/keys/spotnavi.properties")
    if (f.exists()) f.reader().use { load(it) }
}

android {
    namespace = "jp.spotnavi.app"
    compileSdk = 36
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "jp.spotnavi.app"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }
    if (!keyInfo.isEmpty) {
        signingConfigs.create("share") {
            storeFile = file(keyInfo.getProperty("storeFile"))
            storePassword = keyInfo.getProperty("password")
            keyAlias = keyInfo.getProperty("alias")
            keyPassword = keyInfo.getProperty("password")
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("share")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
