plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersionName = providers.gradleProperty("appVersionName").orElse("1.0.1-universal").get()
val appVersionCode = providers.gradleProperty("appVersionCode").orElse("1000001").get().toInt()

// Firma fija de uso personal. El almacén se restaura desde GitHub Secrets en CI
// y también puede colocarse en keystore/asistvoz.keystore para compilar en local.
// Si no existe, se usa la firma debug estándar (solo para desarrollo).
val fixedKeystore = rootProject.file("keystore/asistvoz.keystore")

android {
    namespace = "com.asistvoz.app"
    compileSdk = 34

    defaultConfig {
        // Variante independiente: convive con la app personal com.asistvoz.app.
        applicationId = "com.asistvoz.universal"
        minSdk = 26
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName

        ndk {
            // sherpa-onnx y Vosk se empaquetan para arm64-v8a.
            abiFilters.add("arm64-v8a")
        }
    }

    signingConfigs {
        if (fixedKeystore.exists()) {
            create("asistvoz") {
                storeFile = fixedKeystore
                storePassword = providers.gradleProperty("asistvozStorePassword").orNull ?: ""
                keyAlias = providers.gradleProperty("asistvozKeyAlias").orNull ?: "asistvoz"
                keyPassword = providers.gradleProperty("asistvozKeyPassword").orNull ?: ""
            }
        }
    }

    buildTypes {
        debug {
            if (fixedKeystore.exists()) {
                signingConfig = signingConfigs.getByName("asistvoz")
            }
        }
        release {
            isMinifyEnabled = false
            if (fixedKeystore.exists()) {
                signingConfig = signingConfigs.getByName("asistvoz")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
            pickFirsts.add("**/libc++_shared.so")
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/INDEX.LIST"
            )
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.activity:activity-ktx:1.9.0")

    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Reconocimiento de voz offline (última versión disponible en Maven Central).
    implementation("com.alphacephei:vosk-android:0.3.75")

    // Llave de voz offline: embeddings de locutor con sherpa-onnx (JitPack).
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v2.0.4")
}
