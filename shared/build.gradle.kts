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
  api(libs.androidx.core.ktx)
  api(libs.kotlinx.coroutines.core)
  api(libs.bouncycastle.bcprov)
  api(libs.bouncycastle.bcpkix)
  api(libs.gson)
  api(libs.okhttp)
  api(libs.zxing.core)

  testImplementation(libs.junit)
}
