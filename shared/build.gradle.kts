plugins {
  alias(libs.plugins.android.library)
}

android {
  namespace = "com.photocast.shared"
  compileSdk { version = release(37) { minorApiLevel = 0 } }

  defaultConfig {
    minSdk = 26
    consumerProguardFiles("consumer-rules.pro")
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
}

dependencies {
  implementation(libs.androidx.core.ktx)
  implementation(libs.kotlinx.coroutines.core)

  testImplementation(libs.junit)
}
