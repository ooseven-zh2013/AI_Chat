import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
}

// 接口的默认地址和模型名来自项目根目录的 ai.properties（已 gitignore）。
// API Key 不打包进应用：只能由用户在设置页自己填。
val aiProperties = Properties().apply {
  val text = providers.fileContents(
    rootProject.layout.projectDirectory.file("ai.properties")
  ).asText.getOrElse("")
  if (text.isNotBlank()) load(text.reader())
}

fun aiValue(key: String): String =
  aiProperties.getProperty(key, "").trim()
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

// 签名配置单独放 keystore.properties（同样 gitignore），别把密码写进构建脚本
val keystoreProperties = Properties().apply {
  val text = providers.fileContents(
    rootProject.layout.projectDirectory.file("keystore.properties")
  ).asText.getOrElse("")
  if (text.isNotBlank()) load(text.reader())
}

// 版本号：CI 发版时用 -PappVersionName / -PappVersionCode 传入真实版本；
// 本地构建默认取最近一个 git tag（没有就用 1.0），和当前发布版本对齐。
fun gitTagVersion(): String {
  val tag = try {
    providers.exec {
      commandLine("git", "describe", "--tags", "--abbrev=0")
      workingDir(rootProject.projectDir)
      isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
  } catch (_: Exception) {
    ""
  }
  return tag.removePrefix("v").ifEmpty { "1.0" }
}

val appVersionName = providers.gradleProperty("appVersionName").orNull?.trim().orEmpty().ifEmpty { gitTagVersion() }
val appVersionCode = providers.gradleProperty("appVersionCode").orNull?.toIntOrNull() ?: 1

android {
  namespace = "com.example.aichat"
  compileSdk {
    version = release(37)
  }

  defaultConfig {
    applicationId = "com.example.aichat"
    minSdk = 24
    targetSdk = 37
    versionCode = appVersionCode
    versionName = appVersionName

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    buildConfigField("String", "AI_BASE_URL", "\"${aiValue("ai.baseUrl")}\"")
    buildConfigField("String", "AI_MODEL", "\"${aiValue("ai.model")}\"")
  }

  signingConfigs {
    create("release") {
      storeFile = rootProject.file(keystoreProperties.getProperty("storeFile", "release.keystore"))
      storePassword = keystoreProperties.getProperty("storePassword")
      keyAlias = keystoreProperties.getProperty("keyAlias")
      keyPassword = keystoreProperties.getProperty("keyPassword")
    }
  }

  buildTypes {
    release {
      signingConfig = signingConfigs.getByName("release")

      // 正式包里不留任何厂商默认值：地址、模型、密钥全空，由用户自己填。
      // ai.properties 里的值只给 debug 包用（debug 变体不覆盖，走 defaultConfig）。
      buildConfigField("String", "AI_BASE_URL", "\"\"")
      buildConfigField("String", "AI_MODEL", "\"\"")

      // 只开优化，不指定 packageScope：默认 scope 不会把类重打包到根包，
      // 否则 kotlin 的包私有类会报 IllegalAccessError。
      optimization {
        enable = true
      }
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
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.okhttp)
  testImplementation(libs.junit)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
}
