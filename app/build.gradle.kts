import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keyPropsFile = rootProject.file("key.properties")
val keyProps = Properties().apply {
    if (keyPropsFile.exists()) {
        keyPropsFile.inputStream().use { load(it) }
    }
}

fun signingValue(envName: String, propName: String): String? {
    val envVal = System.getenv(envName)?.takeIf { it.isNotBlank() }
    if (envVal != null) return envVal
    return keyProps.getProperty(propName)?.takeIf { it.isNotBlank() }
}

val keystorePath = signingValue("EVRAKLENS_KEYSTORE_PATH", "storeFile")
val keystorePassword = signingValue("EVRAKLENS_KEYSTORE_PASSWORD", "storePassword")
val signingKeyAlias = signingValue("EVRAKLENS_KEY_ALIAS", "keyAlias")
val signingKeyPassword = signingValue("EVRAKLENS_KEY_PASSWORD", "keyPassword")

val releaseKeystoreFile = keystorePath?.let { path ->
    val f = File(path)
    if (f.isAbsolute) f else rootProject.file(path)
}

val hasReleaseSigning = releaseKeystoreFile != null &&
    releaseKeystoreFile.exists() &&
    keystorePassword != null &&
    signingKeyAlias != null &&
    signingKeyPassword != null

val ciVersionCode = System.getenv("EVRAKLENS_VERSION_CODE")?.toIntOrNull()
val ciVersionName = System.getenv("EVRAKLENS_VERSION_NAME")?.takeIf { it.isNotBlank() }

android {
    namespace = "com.evraklens.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.evraklens.app"
        minSdk = 26
        targetSdk = 35
        versionCode = ciVersionCode ?: 1
        versionName = ciVersionName ?: "0.1.0"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = requireNotNull(releaseKeystoreFile)
                storePassword = requireNotNull(keystorePassword)
                keyAlias = requireNotNull(signingKeyAlias)
                keyPassword = requireNotNull(signingKeyPassword)
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

tasks.configureEach {
    if (name == "preReleaseBuild" || name == "assembleRelease" || name == "bundleRelease") {
        doFirst {
            if (!hasReleaseSigning) {
                throw GradleException(
                    "Release imza bilgileri bulunamadi. EVRAKLENS_KEYSTORE_PATH, " +
                        "EVRAKLENS_KEYSTORE_PASSWORD, EVRAKLENS_KEY_ALIAS ve " +
                        "EVRAKLENS_KEY_PASSWORD degiskenlerini veya key.properties dosyasini ayarlayin."
                )
            }
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
}
