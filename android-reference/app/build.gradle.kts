plugins {
  id("com.android.application")
}

android {
  compileSdk = 37
  namespace = "dev.jt.bmsmonitor"
  buildToolsVersion = "37.0.0"

  defaultConfig {
    minSdk = 24
    targetSdk = 37
    versionCode = 1
    versionName = "0.1.0"
    applicationId = "dev.jt.bmsmonitor"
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