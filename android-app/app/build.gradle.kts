plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "cl.porticoschile"
    compileSdk = 36

    defaultConfig {
        applicationId = "cl.porticoschile"
        minSdk = 26
        targetSdk = 36
        // La publicación pasa la versión desde la etiqueta: v2.1.0 -> 2.1.0 y 20100
        versionName = providers.gradleProperty("version_name").getOrElse("2.1.0")
        versionCode = versionName!!.split(".").map(String::toInt).let { (a, b, c) -> a * 10_000 + b * 100 + c }

    }

    // Uno por procesador, más uno universal. MapLibre trae una biblioteca nativa grande para cada uno
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    // Credenciales de firma: ~/.gradle/gradle.properties o variables de entorno. Nunca en el repo.
    fun secret(name: String): String? =
        providers.gradleProperty("PORTICOS_$name").orElse(providers.environmentVariable(name)).orNull

    val releaseKeystore = file("../release.jks")
    val canSignRelease = releaseKeystore.exists() &&
        secret("KEYSTORE_PASSWORD") != null && secret("KEY_PASSWORD") != null

    signingConfigs {
        if (canSignRelease) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = secret("KEYSTORE_PASSWORD")
                keyAlias = secret("KEY_ALIAS") ?: "mapa-key"
                keyPassword = secret("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (canSignRelease) signingConfig = signingConfigs.getByName("release")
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
    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":toll-core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    // MapLibre Maps SDK (Open Source)
    implementation(libs.maplibre.android.sdk)

    // Android Auto (CarAppService)
    implementation(libs.androidx.car.app)
    implementation(libs.androidx.car.app.projected)

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("org.json:json:20240303")
}
