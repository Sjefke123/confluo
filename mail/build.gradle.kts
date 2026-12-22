plugins { alias(libs.plugins.kotlin.jvm) }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    api(libs.android.mail)
    api(libs.android.activation)
    testImplementation(libs.greenmail) { exclude(group = "com.sun.mail"); exclude(group = "com.sun.activation"); exclude(group = "jakarta.activation") }
    testImplementation(libs.junit)
}
