import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.roborazzi)
}

// 地図の API キーはリポジトリに入れず、環境変数 GOOGLE_MAPS_API_KEY か local.properties の maps.apiKey から読む。
// キーがなければ地図の代わりに案内を出す。
val localProperties =
  Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
  }
val mapsApiKey: String =
  providers
    .environmentVariable("GOOGLE_MAPS_API_KEY")
    .orNull
    ?.takeIf { it.isNotBlank() }
    ?: localProperties.getProperty("maps.apiKey").orEmpty()

// 滞在に当てる施設を Jev（TypeSafe AI）に選ばせるキー。環境変数 TYPESAFE_API_KEY か local.properties の typesafe.apiKey から読む。
// キーがなければ Jev に問わず、規則だけで選ぶ。
val typesafeApiKey: String =
  providers
    .environmentVariable("TYPESAFE_API_KEY")
    .orNull
    ?.takeIf { it.isNotBlank() }
    ?: localProperties.getProperty("typesafe.apiKey").orEmpty()

android {
  namespace = "net.sudame.nikki"
  compileSdk { version = release(37) { minorApiLevel = 2 } }

  defaultConfig {
    applicationId = "net.sudame.nikki"
    minSdk = 34
    targetSdk = 37
    versionCode = 1
    versionName = "0.1"
    manifestPlaceholders["mapsApiKey"] = mapsApiKey
    buildConfigField("boolean", "HAS_MAPS_KEY", (mapsApiKey.isNotBlank()).toString())
    // Places API で施設の名前を引くのにも同じキーを使う。キーは Android アプリに制限してある
    buildConfigField("String", "MAPS_API_KEY", "\"$mapsApiKey\"")
    buildConfigField("String", "TYPESAFE_API_KEY", "\"$typesafeApiKey\"")
  }

  buildTypes {
    release {
      isMinifyEnabled = false
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    buildConfig = true
  }

  // 警告も 0 件に保つ。依存の新しい版の知らせは Renovate に任せる（lint.xml で切っている）
  lint {
    warningsAsErrors = true
    abortOnError = true
    checkDependencies = true
  }

  testOptions {
    unitTests.isIncludeAndroidResources = true
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

// 画面のスクリーンショットの基準の画像は、リポジトリの src/test/screenshots に置く。
// 比べて違ったときの画像は build/outputs/roborazzi に出る
roborazzi {
  outputDir.set(file("src/test/screenshots"))
}

kotlin {
  compilerOptions {
    allWarningsAsErrors.set(true)
  }
}

dependencies {
  constraints {
    // Health Connect が引き込む古い Guava に脆弱性があるので、直った版を下限にする
    implementation(libs.guava)
    // Android lint の道具はプラグインとは別に依存を解決するので、ここでも下限を決める
    androidLintTool(libs.bouncycastle.bcpkix)
    androidLintTool(libs.bouncycastle.bcprov)
    androidLintTool(libs.bouncycastle.bcutil)
    androidLintTool(libs.commons.lang3)
    androidLintTool(libs.guava)
    androidLintTool(libs.httpclient)
  }

  implementation(project(":core"))

  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.lifecycle.service)
  implementation(libs.androidx.activity.compose)
  // Play services が古い Fragment を引き込むので、ActivityResult が使える版を明示する
  implementation(libs.androidx.fragment)

  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  debugImplementation(libs.androidx.compose.ui.tooling)

  implementation(libs.androidx.exifinterface)
  implementation(libs.androidx.health.connect)
  implementation(libs.play.services.location)
  implementation(libs.maps.compose)
  implementation(libs.kotlinx.coroutines.play.services)

  testImplementation(libs.junit)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.test.core)
  testImplementation(composeBom)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.roborazzi)
  // createComposeRule が開く空の Activity を、デバッグ版のマニフェストに足す
  debugImplementation(libs.androidx.compose.ui.test.manifest)
}
