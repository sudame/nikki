// プラグイン（Android Gradle Plugin と Kover）が引き込む古い版に脆弱性があるので、直った版を下限にする。
// プラグインが同じかより新しい版を引き込むようになったら、その行は消してよい
buildscript {
  dependencies {
    constraints {
      classpath(libs.bouncycastle.bcpkix)
      classpath(libs.bouncycastle.bcprov)
      classpath(libs.bouncycastle.bcutil)
      classpath(libs.commons.lang3)
      classpath(libs.freemarker)
      classpath(libs.guava)
      classpath(libs.httpclient)
      classpath(libs.jdom2)
      classpath(libs.jose4j)
    }
  }
}

plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.compose.compiler) apply false
  alias(libs.plugins.kotlin.jvm) apply false
  alias(libs.plugins.kover) apply false
  alias(libs.plugins.roborazzi) apply false
}
