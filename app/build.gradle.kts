val defaultPackIndexUrl = "https://raw.githubusercontent.com/moonwhaler/hush-sounds/main/index.json"

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.ksp)
  alias(libs.plugins.hilt)
  alias(libs.plugins.aboutlibraries)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "com.nordinary.hush"
  compileSdk {
    version = release(37) { minorApiLevel = 2 }
  }

  defaultConfig {
    applicationId = "com.nordinary.hush"
    minSdk = 31
    targetSdk = 37
    versionCode = 14
    versionName = "1.5.0"
    testInstrumentationRunner = "com.nordinary.hush.InstrumentedTestRunner"
    buildConfigField("String", "PACK_INDEX_URL", "\"$defaultPackIndexUrl\"")
  }

  signingConfigs {
    create("release") {
      val keystore = rootProject.file("keystore.jks")
      if (keystore.exists()) {
        storeFile = keystore
        keyAlias = System.getenv("KEY_ALIAS")
        storePassword = System.getenv("STORE_PASSWORD")
        keyPassword = System.getenv("KEY_PASSWORD")
      }
    }
  }

  androidResources {
    noCompress += "opus"
  }

  buildFeatures {
    buildConfig = true
    compose = true
  }

  buildTypes {
    debug {
      val packIndexUrl = providers.gradleProperty("hush.packIndexUrl").orNull ?: defaultPackIndexUrl
      buildConfigField("String", "PACK_INDEX_URL", "\"$packIndexUrl\"")
    }

    release {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
  }

  lint {
    ignoreTestSources = true
  }

  sourceSets {
    getByName("androidTest").assets.directories.add("$projectDir/schemas")
  }

  testOptions {
    unitTests.isIncludeAndroidResources = true
    unitTests.all { it.systemProperty("user.timezone", "UTC") }
  }

  packaging {
    // https://github.com/Kotlin/kotlinx.coroutines#avoiding-including-the-debug-infrastructure-in-the-resulting-apk
    resources.excludes += "DebugProbesKt.bin"
    // MockK attaches its JVMTI agent from an extracted .so in instrumented tests.
    jniLibs.useLegacyPackaging = true
  }
}

kotlin {
  jvmToolchain(21)
  compilerOptions {
    optIn.add("kotlinx.coroutines.ExperimentalCoroutinesApi")
    optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
    optIn.add("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
  }
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

aboutLibraries {
  collect {
    configPath = file("config")
  }
}

dependencies {
  ksp(libs.hilt.compiler)
  ksp(libs.androidx.room.compiler)
  ksp(libs.kotlin.metadata.jvm)
  annotationProcessor(libs.kotlin.metadata.jvm)

  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.aboutlibraries.compose.m3)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.activity.ktx)
  implementation(libs.androidx.browser)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material3.adaptive)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.hilt.navigation.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.service)
  implementation(libs.androidx.lifecycle.viewmodel.ktx)
  implementation(libs.androidx.media)
  implementation(libs.androidx.media3.common)
  implementation(libs.androidx.media3.session)
  implementation(libs.androidx.mediarouter)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.gson)
  implementation(libs.hilt.android)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.materialkolor)
  implementation(libs.haze.blur)
  implementation(libs.reorderable)
  constraints {
    // mediarouter asks for appcompat 1.1.0 and recyclerview 1.1.0, which Google Maven no longer serves.
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.recyclerview)
  }
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)

  kspTest(libs.hilt.compiler)
  testImplementation(libs.androidx.test.core)
  testImplementation(libs.hilt.android.testing)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.mockk.jvm)
  testImplementation(libs.mockwebserver)
  testImplementation(libs.robolectric)

  kspAndroidTest(libs.hilt.compiler)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.room.testing)
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.rules)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.espresso.core)
  androidTestImplementation(libs.espresso.intents)
  androidTestImplementation(libs.hilt.android.testing)
  androidTestImplementation(libs.junit)
  androidTestImplementation(libs.mockk.android) {
    exclude(group = "org.junit.jupiter")
  }
}
