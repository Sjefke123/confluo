import java.util.Properties

plugins {
    alias(libs.plugins.android.app)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val signing = Properties().apply { rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }

android {
    namespace = "nl.confluo.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.confluo.messenger"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "0.1.9"
        buildConfigField("boolean", "FULL", "true")
        // On-device AI is not released yet: it was never run inside the app. Try it with -PlocalAi.
        buildConfigField("boolean", "LOCAL_AI", providers.gradleProperty("localAi").isPresent.toString())
    }
    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
            // Some vendor installers are stricter than stock Android, so include every signature scheme.
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        create("lite") {
            initWith(getByName("release"))
            applicationIdSuffix = ".lite"
            matchingFallbacks += "release"
            buildConfigField("boolean", "FULL", "false")
        }
    }
    sourceSets["debug"].manifest.srcFile("src/release/AndroidManifest.xml")
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    packaging { resources.excludes += setOf("META-INF/LICENSE.md", "META-INF/NOTICE.md", "META-INF/DEPENDENCIES") }
    // The AI engine is 20 MB per processor type. Phones are arm64; -Pemulator keeps the x86_64 one for testing.
    packaging { if (!providers.gradleProperty("localAi").isPresent) jniLibs.excludes += "lib/*/liblitertlm_jni.so" }
    packaging { if (!providers.gradleProperty("emulator").isPresent) jniLibs.excludes += "lib/x86_64/liblitertlm_jni.so"; jniLibs.useLegacyPackaging = true }
    testOptions { unitTests { isIncludeAndroidResources = true } }
    lint { abortOnError = true; warningsAsErrors = false }
}
kotlin { jvmToolchain(21); compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(project(":design"))
    implementation(project(":mail"))
    implementation(project(":sms"))
    implementation(project(":bridge"))
    implementation(project(":contacts"))
    implementation(project(":discord"))
    implementation(project(":ai"))
    implementation(project(":backup"))
    implementation(libs.activity.compose)
    implementation(libs.fragment)
    implementation(libs.biometric)
    implementation(libs.work)
    implementation(libs.webkit)
    implementation(libs.litertlm)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.work.testing)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.test.manifest)
}

// Optional offline Robolectric jars, for networks where Robolectric's own download is blocked.
tasks.withType<Test>().configureEach {
    providers.gradleProperty("screenshots").orNull?.let { systemProperty("roborazzi.test.record", "true") }
    providers.gradleProperty("robolectricDir").orNull?.let { systemProperty("robolectric.offline", "true"); systemProperty("robolectric.dependency.dir", it) }
}

// The UI test needs the debug-only test activity.
androidComponents { beforeVariants(selector().all()) { if (it.buildType != "debug") (it as com.android.build.api.variant.HasUnitTestBuilder).enableUnitTest = false } }
