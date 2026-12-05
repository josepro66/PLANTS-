plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Las librerias del SDK oficial de Veepoo (HBand) no se versionan en este repo:
// se descargan con tools/descargar_sdk.sh. Si faltan, el build avisa claramente.
val sdkLibs = file("libs")
if (!file("libs/vpprotocol.aar").exists()) {
    throw GradleException(
        "Falta el SDK de Veepoo. Ejecuta primero: ./tools/descargar_sdk.sh (desde la carpeta reloj-v45)"
    )
}

// Firma: en CI se usa una llave estable (ver .github/workflows/reloj-v45-apk.yml).
// En local, si no hay llave, se usa la firma debug normal de Android Studio.
val keystorePath: String? = System.getenv("RELOJ_KEYSTORE")

android {
    namespace = "com.relojv45.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.relojv45.app"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("RELOJ_VERSION_CODE") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("RELOJ_VERSION_CODE") ?: "0")
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (keystorePath != null) {
            create("estable") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("RELOJ_KEYSTORE_PASS")
                keyAlias = System.getenv("RELOJ_KEY_ALIAS")
                keyPassword = System.getenv("RELOJ_KEYSTORE_PASS")
            }
        }
    }

    // "completo": reenvia notificaciones al reloj (Play Protect puede bloquear la instalacion).
    // "lite": igual pero sin leer notificaciones, se instala sin bloqueos.
    flavorDimensions += "version"
    productFlavors {
        create("completo") {
            dimension = "version"
            buildConfigField("boolean", "REENVIO_AVISOS", "true")
        }
        create("lite") {
            dimension = "version"
            buildConfigField("boolean", "REENVIO_AVISOS", "false")
            versionNameSuffix = "-lite"
        }
    }

    buildTypes {
        debug {
            if (keystorePath != null) signingConfig = signingConfigs.getByName("estable")
        }
        release {
            isMinifyEnabled = false
            signingConfig = if (keystorePath != null) {
                signingConfigs.getByName("estable")
            } else {
                signingConfigs.getByName("debug")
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
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += setOf("META-INF/*.kotlin_module", "META-INF/DEPENDENCIES")
        }
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    // --- SDK oficial de Veepoo (HBand), Apache-2.0 ---
    implementation(fileTree(mapOf("dir" to sdkLibs, "include" to listOf("*.aar", "*.jar"))))
    implementation("no.nordicsemi.android:mcumgr-core:2.7.4")
    implementation("no.nordicsemi.android:mcumgr-ble:2.7.4")
    implementation("no.nordicsemi.android.support.v18:scanner:1.4.2")
    implementation("androidx.localbroadcastmanager:localbroadcastmanager:1.1.0")

    // --- App ---
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.health.connect:connect-client:1.1.0")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
}

configurations.all {
    // El SDK trae su propio gson-2.2.4.jar
    exclude(group = "com.google.code.gson", module = "gson")
}
