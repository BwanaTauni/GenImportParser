import org.gradle.api.GradleException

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
        versionName = "2.5.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
    }

    /**
     * Постоянный ключ подписи: один и тот же сертификат на каждой сборке,
     * иначе Android отказывается ставить новый APK поверх установленного.
     *
     * v2.5: пароли берутся СТРОГО из окружения — фолбэков больше нет.
     *
     * v2.4 оставляла в коде запасные значения пароля и алиаса, чтобы
     * `assembleRelease` работал на ноутбуке без секретов. Это сводило защиту
     * на нет: пароль по-прежнему лежал в репозитории открытым текстом, и
     * любой, кто получил доступ к исходникам, подписывал APK, который Android
     * примет поверх установленного приложения.
     *
     * Теперь при отсутствии переменной сборка падает сразу и внятно, а не
     * тихо подписывается известным всему миру ключом. CI передаёт значения из
     * GitHub Secrets:
     *   SIGNING_STORE_PASSWORD, SIGNING_KEY_ALIAS, SIGNING_KEY_PASSWORD.
     * Сам .jks приходит из секрета SIGNING_KEYSTORE_BASE64 и распаковывается
     * шагом workflow до сборки.
     *
     * Для локальной сборки переменные задаются вручную в окружении терминала.
     */
    signingConfigs {
        create("persistent") {
            storeFile = file("genimport_signing.jks")
            /*
             * Только из окружения, без запасных значений: если переменной
             * нет, поле остаётся null, и подпись не пройдёт. Проверка
             * вынесена на этап выполнения задачи упаковки (см. конец файла),
             * чтобы конфигурация проекта не падала при sync в Android Studio
             * и `./gradlew tasks`, где подпись не нужна вовсе.
             */
            storePassword = System.getenv("SIGNING_STORE_PASSWORD")
            keyAlias = System.getenv("SIGNING_KEY_ALIAS")
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
        }
    }

    buildTypes {
        /**
         * Debug-ветка осталась только для локальной отладки: в CI она больше
         * не собирается, а APK из неё помечен `debuggable=true`, из-за чего
         * Google Play Защита ругается на установку и OTA-обновление.
         */
        getByName("debug") {
            if (file("genimport_signing.jks").exists()) {
                signingConfig = signingConfigs.getByName("persistent")
            }
        }

        /**
         * Единственная сборка для CI и релизов (v2.2+).
         *
         * - R8 (`isMinifyEnabled`) срезает неиспользуемый код и переименовывает
         *   классы — это и даёт запас по CPU для 60 FPS фонов на живом железе;
         * - `isShrinkResources` убирает недостижимые ресурсы;
         * - правила сохранения моделей лежат в `app/proguard-rules.pro`:
         *   без них R8 переименовал бы поля Gson-базы и `catalog_db.json`
         *   перестал бы читаться после обновления;
         * - подпись — тот же постоянный ключ, поэтому APK ставится поверх
         *   debug-версии, если сертификат совпал.
         */
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("persistent")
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

/*
 * Проверка подписи на этапе выполнения, а не конфигурации.
 *
 * Если переменных окружения нет, AGP упал бы с невнятным сообщением о
 * невозможности подписать APK (или, хуже, собрал бы неподписанный релиз).
 * Здесь сборка останавливается сразу и говорит, чего именно не хватает.
 *
 * Проверяется только при реальной упаковке: `./gradlew tasks`, lint и sync
 * в Android Studio проходят без секретов.
 */
tasks.matching { task ->
    task.name.startsWith("assemble") || task.name.startsWith("bundle")
}.configureEach {
    doFirst {
        val required = listOf(
            "SIGNING_STORE_PASSWORD" to System.getenv("SIGNING_STORE_PASSWORD"),
            "SIGNING_KEY_ALIAS" to System.getenv("SIGNING_KEY_ALIAS"),
            "SIGNING_KEY_PASSWORD" to System.getenv("SIGNING_KEY_PASSWORD")
        )
        val missing = required.filter { (_, value) -> value.isNullOrBlank() }
            .map { (name, _) -> name }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Не заданы переменные окружения: ${missing.joinToString(", ")}. " +
                    "В CI они приходят из GitHub Secrets; для локальной сборки " +
                    "задайте их вручную перед запуском."
            )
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
