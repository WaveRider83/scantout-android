plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.ric.scantoutv5"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ric.scantoutv5"
        minSdk = 26
        targetSdk = 35
        versionCode = 42
        versionName = "1.1.10"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        release {
            // Release : R8 (code mort + obfuscation) + ressources non référencées retirées.
            // Signature : debug.keystore (identité inchangée — pas de keystore release dédié ;
            // en changer casserait les mises à jour in-place sur les appareils installés).
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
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
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation("androidx.exifinterface:exifinterface:1.3.2")
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.mlkit.text)
    implementation(libs.onnxruntime.android)
    implementation(libs.mlkit.barcode)
    // Détection document (Canny + findContours) : OpenCV officiel publié sur Maven Central.
    // Licence Apache-2.0 (OpenCV ≥ 4.5.0) — compatible. AAR 110 Mo, seules les libs de l'ABI
    // retenue (abiFilters arm64-v8a) entrent dans l'APK : ~24 Mo (libopencv_java4 22,6 Mo + libc++_shared 1,3 Mo).
    implementation("org.opencv:opencv:4.11.0")

    // Tests unitaires JVM (géométrie pure de la détection doc) — aucun test instrumenté dans le projet.
    testImplementation(libs.junit)
    // org.json réel pour les tests JVM : le android.jar mockable des unit tests lève
    // « not mocked » sur JSONObject/JSONArray (utilisés par GroupsStore/OcrSelectionStore/TicketsStore).
    testImplementation("org.json:json:20240303")
    debugImplementation(libs.androidx.compose.ui.tooling)
}
