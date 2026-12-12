plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.genimport.parser"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.genimport.parser"
        minSdk = 26
        targetSdk = 34
        // Номер сборки приходит из GitHub Actions: каждый прогон даёт
        // уникальный versionCode, поэтому OTA-апдейтер может сравнить
        // BuildConfig.VERSION_CODE с маркером BUILD_CODE в релизе.
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1)
        versionName = "1.2.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
    }

    /**
     * Постоянный ключ подписи: один и тот же сертификат на каждой сборке.
     * Файл app/genimport_signing.jks кладёт CI из base64-строки в build.yml,
     * поэтому APK обновляется поверх установленного без «Android запретил
     * установку из-за конфликта подписи». Если файла нет (локальная сборка
     * без ключа) — применяется стандартная debug-подпись.
     */
    signingConfigs {
        create("persistent") {
            storeFile = file("genimport_signing.jks")
            storePassword = "genimport123"
            keyAlias = "genimport"
            keyPassword = "genimport123"
        }
    }

    buildTypes {
        getByName("debug") {
            if (file("genimport_signing.jks").exists()) {
                signingConfig = signingConfigs.getByName("persistent")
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
        // BuildConfig нужен OTA-апдейтеру: BuildConfig.VERSION_CODE.
        buildConfig = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    implementation("org.jsoup:jsoup:1.17.2")
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    debugImplementation(composeBom)
    debugImplementation("androidx.compose.ui:ui-tooling")
}
