# Changelog — GenImport Parser

## v0.2 — 2026-12-11

Первый полный срез проекта: выполнены все 5 волн, структура из 9 файлов проекта завершена.

- **Интерфейс (`MainActivity.kt`):** тёмная тема Material3 на одном экране; шапка «GenImport Parser» со счётчиками «Всего в базе: X | Со скидкой: Y»; кнопка «Обновить каталог» с `LinearProgressIndicator`, статусом текущей категории и числом собранных товаров; кнопка «Экспорт CSV»; поиск по названию через `OutlinedTextField`; `FilterChip` «Только со скидкой»; `LazyColumn` с карточками (название, жирная актуальная цена, зачёркнутая старая цена, красный бейдж `-X%`); открытие товара в браузере через `Intent.ACTION_VIEW`.
- **Экспорт CSV:** запись в публичную папку `Downloads` через `MediaStore.Downloads` (API 29+) в UTF-8 с BOM `\uFEFF`, с `IS_PENDING` и `Toast` об успехе; для API 26–28 — `MediaStore.Files` с безопасным откатом на каталог `Downloads` приложения; данные формируются CSV-билдером с экранированием из `Models.kt`.
- **Состояние и асинхронность:** база читается в `LaunchedEffect` на `Dispatchers.IO`, парсинг запускается в `rememberCoroutineScope`, прогресс приходит из колбэка `ParserEngine.onProgress`, ошибки сети и записи перехватываются и показываются в `Toast`.
- **Проверка:** все три Kotlin-файла проходят фронтенд `kotlinc 1.9.24` (разрешение символов и проверка типов) против реальных AAR из Compose BOM 2024.06.00 / Material3, `android.jar` API 34, jsoup 1.17.2, Gson 2.10.1, coroutines 1.8.1 — ошибок разрешения и типов нет. Ранее `Models.kt` + `ParserEngine.kt` собирались в байткод, а на живом HTML сайта парсер нашёл 28 категорий и разобрал 70/70 карточек.

### Ограничения локальной проверки

Полный `gradle assembleDebug --stacktrace` с Gradle 8.7 + AGP 8.5.0 + SDK 34 в песочнице Arena (лимит ~2 ГБ ОЗУ) доходит до задачи `:app:compileDebugKotlin`, после чего Gradle-демон принудительно завершается OOM-killer; повтор с урезанной кучей падает с `SIGBUS` внутри JVM. Это ограничение окружения, а не ошибка исходников. В `.github/workflows/build.yml` сборка идёт на `ubuntu-latest` с JDK 17 и достаточным объёмом памяти, APK публикуется артефактом `GenImportParser-APK`.

## v0.1 — 2026-12-11

Промежуточный срез проекта: выполнены **Волны 1–4 из 5**.

- **Инфраструктура сборки:** GitHub Actions (`push` в `main` + `workflow_dispatch`), Gradle 8.7 через `gradle/actions/setup-gradle@v3` без `gradle-wrapper.jar`, Java 17 (temurin), `gradle assembleDebug --stacktrace`, публикация `app-debug.apk` артефактом `GenImportParser-APK` через `actions/upload-artifact@v4`.
- **Конфигурация Gradle:** AGP 8.5.0, Kotlin 1.9.24, `compileSdk/targetSdk 34`, `minSdk 26`, Jetpack Compose BOM 2024.06.00 + Material3, Compose Compiler 1.5.14, jsoup 1.17.2, Gson 2.10.1, `kotlinx-coroutines-android` 1.8.1, без кастомных `signingConfigs`.
- **Манифест:** только `INTERNET` и `ACCESS_NETWORK_STATE`, без `android:icon` / `android:roundIcon`, тема `@android:style/Theme.Material.NoActionBar`.
- **Модели и хранилище:** `Product`, `CategoryLink`, `ParseProgress`, `CatalogConfig`, Gson-база `context.filesDir/catalog_db.json`, слияние по ключу `url` с сохранением `isFavorite` / `isArchived` / `customGroup`, форматирование цен и CSV-билдер с экранированием.
- **Движок парсера:** `ParserEngine` для OpenCart 3 / UniShop2 — реалистичный `User-Agent`, таймаут 15 с, `ignoreHttpErrors(true)`, сбор уникальных категорий с главной (`#menu`, `route=product/category`) с отсечением информационных разделов, пагинация `?limit=100&page=N` / `&limit=100&page=N` с `delay(300)` и остановкой по дубликатам URL, разбор цен, старых цен и процента скидки.
- **Проверка:** `Models.kt` и `ParserEngine.kt` компилируются `kotlinc 1.9.24` с jsoup 1.17.2 / Gson 2.10.1 / coroutines 1.8.1; на живом HTML сайта найдено 28 категорий и разобрано 70/70 карточек (скидка `6730 → 6170 ₽ = −8 %`).

> Внимание: до выдачи Волны 5 в проекте отсутствует `MainActivity.kt`, поэтому срез **не является готовым к запуску APK**. Это контрольная точка разработки, а не финальный релиз.

### Планируется в v0.2 (Волна 5)

- `app/src/main/java/com/genimport/parser/MainActivity.kt`: тёмная тема Material3, шапка со счётчиками, кнопка «Обновить каталог» с прогрессом и статусом, кнопка «Экспорт CSV» в публичную папку Downloads через `MediaStore` (UTF-8 с BOM + Toast), поиск по названию, `FilterChip` «Только со скидкой», `LazyColumn` с карточками и открытием товара через `Intent.ACTION_VIEW`.
- Итоговая сверка всех файлов и пробный `gradle assembleDebug --stacktrace` / прогон workflow в `main`.
