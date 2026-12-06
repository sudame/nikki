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
