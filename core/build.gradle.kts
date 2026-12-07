import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.kover)
}

java {
  sourceCompatibility = JavaVersion.VERSION_17
  targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_17)
    allWarningsAsErrors.set(true)
  }
}

dependencies {
  testImplementation(libs.junit)
}

tasks.test {
  useJUnit()
  // RailDataTest が読む。入力に入れないと、データを作り直してもテストの結果がキャッシュから返る
  inputs
    .file(rootProject.file("app/src/main/assets/rail.bin"))
    .withPropertyName("railData")
    .withPathSensitivity(PathSensitivity.NONE)
}

// タイムラインの組み立てはすべて :core にあるので、ここの網羅率を高く保つ
kover {
  reports {
    verify {
      rule {
        minBound(90)
      }
    }
  }
}
