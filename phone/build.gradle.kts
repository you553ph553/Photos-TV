plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
}

android {
  namespace = "com.photocast.phone"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  defaultConfig {
    applicationId = "com.photocast.phone"
    minSdk = 26
    targetSdk = 37
    versionCode = 1
    versionName = "0.1.0"
    val rawGithubRepo = (project.findProperty("githubRepo") as String?)
      ?: System.getenv("GITHUB_REPOSITORY")
      ?: ""
    val safeGithubRepo = rawGithubRepo.trim().takeIf {
      Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(it)
    }.orEmpty()
    val buildRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
    buildConfigField("String", "GITHUB_REPO", "\"$safeGithubRepo\"")
    buildConfigField("int", "BUILD_RUN_NUMBER", "$buildRunNumber")
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
    debug {
      applicationIdSuffix = ".debug"
      versionNameSuffix = "-debug"
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }

  buildFeatures {
    compose = true
    buildConfig = true
  }

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
    }
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
      excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
      excludes += "/META-INF/INDEX.LIST"
      excludes += "/META-INF/BCKEY.*"
      excludes += "/META-INF/BC*.DSA"
      excludes += "/META-INF/BC*.SF"
    }
  }
}

dependencies {
  implementation(project(":shared"))

  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)

  debugImplementation(libs.androidx.compose.ui.tooling)
  testImplementation(libs.junit)
}
