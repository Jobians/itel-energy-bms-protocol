plugins {
  id("com.android.application")
}

val releaseSigningReady = listOf(
  "ANDROID_KEYSTORE_PATH",
  "ANDROID_KEYSTORE_PASSWORD",
  "ANDROID_KEY_ALIAS",
  "ANDROID_KEY_PASSWORD"
).all { !System.getenv(it).isNullOrBlank() }

android {
  compileSdk = 37
  namespace = "dev.jt.bmsmonitor"
  buildToolsVersion = "37.0.0"

  defaultConfig {
    minSdk = 24
    targetSdk = 37
    versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 2
    versionName = System.getenv("VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "0.2.0"
    applicationId = "dev.jt.bmsmonitor"
  }

  signingConfigs {
    if (releaseSigningReady) {
      create("release") {
        storeFile = file(System.getenv("ANDROID_KEYSTORE_PATH"))
        storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
        keyAlias = System.getenv("ANDROID_KEY_ALIAS")
        keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
      }
    }
  }

  buildTypes {
    release {
      if (releaseSigningReady) {
        signingConfig = signingConfigs.getByName("release")
      }
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
  }
}

kotlin {
  compilerOptions {
    jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
  }
}

dependencies {
}