# Changelog — GenImport Parser

## v0.3 — 2026-12-11

Финальный срез итерации v0.3: **Этап 3А** (бэкенд) + **Этап 3Б** (компактный умный каталог, сворачивание, архив, избранное, дизайн Arena.ai с партиклами). Проект содержит 11 файлов, включая скрытый `.github/workflows/build.yml`, `CHANGELOG.md` и новый `ParticleBackground.kt`; временных и мусорных файлов в срезе нет.

- **Этап 3А — `Models.kt` (Волна 1):**
  - `Product` расширен полями `groupName`, `subGroupName`, `priceDropFlag` при полной совместимости со всеми полями v0.2.
  - Добавлен `AutoCategorizer`: детерминированный словарь регулярных выражений (RU/EN, без учёта регистра) на 6 верхних групп — «GLP-1 и метаболика», «Пептиды регенерации и GH», «Ноотропы и нейро», «SARMs и ПКТ», «Гормоны щитовидной (Т3/Т4)», «Прочее»; разные дозировки одного вещества сводятся в одну подгруппу, для неизвестных веществ берётся очищенное основное слово названия до дозировки.
  - `CatalogStorage`: атомарная запись `catalog_db.json.tmp` → `flush()` → `renameTo(catalog_db.json)` (fallback `Files.move`); чтение через nullable-DTO `ProductJson` с автоматической миграцией базы v0.2, сохранением ручного `customGroup` и восстановлением из `.tmp` при повреждении основного файла.
  - Массовые операции `setGroupArchived`, две перегрузки `setSubGroupArchived`, `setFavorite` / `toggleFavorite`, `setArchived` / `toggleArchived`, `setCustomGroup`, `clearPriceDropFlags`; CSV дополнен колонками группы, подгруппы и снижения цены.
- **Этап 3А — `ParserEngine.kt` (Волна 2):**
  - `computePriceDropUrls`: сравнение новой `currentPrice` с сохранённой, отслеживание появления и роста скидки (`discountPercent`, `oldPrice`); новые товары флаг не получают.
  - `preserveUserState`: автокаталогизация свежих карточек с приоритетом ручного `customGroup` и переносом `isFavorite` / `isArchived`; `parseCard` сразу назначает группу и подгруппу.
  - `refreshCatalog` читает базу до сетевых запросов, передаёт `priceDropUrls` в `CatalogStorage.merge`, атомарно сохраняет результат, возвращает `sortByDiscount(...)` и сообщает число снижений через `ParseProgress.priceDrops`. Сохранены User-Agent, таймаут 15 с, `ignoreHttpErrors(true)`, уникальные категории, пагинация `limit=100&page=N` с `delay(300)` и остановкой по дубликатам URL.
- **Этап 3Б — `Models.kt` (Волна 1):**
  - Правило `5-Amino-1MQ` расширено синонимами `nnmti`, `ннмти`, `5-amino-1mq`: лиофилизат, капсулы и раствор объединяются в подгруппу `5-Amino-1MQ (NNMTI)` группы «GLP-1 и метаболика».
- **Этап 3Б — `ParticleBackground.kt` (Волна 1):**
  - `ArenaDesign`, `ArenaDarkColors`, `Modifier.arenaCard()`: фон `#0B0E14`, карточки `#131822` с `alpha = 0.88f`, рамка `1.dp` цвета `#1E293B`, углы `4.dp`; акценты `#38BDF8` (цены/активные чипы), `#10B981` (`NEW`), `#EF4444` (скидки), `#FBBF24` (звезда избранного); цены, проценты и счётчики — `FontFamily.Monospace`.
  - `ParticleBackground`: Canvas с 38 микрочастицами, параллакс-слоями и линиями связи; `SensorManager.TYPE_ACCELEROMETER` через `DisposableEffect` + `LifecycleEventObserver` (`ON_RESUME` / `ON_PAUSE`), наклон меняет вектор дрейфа, встряхивание даёт импульс с затуханием; `ParticleTouchState` и `Modifier.trackParticleTouches` на `PointerEventPass.Initial` раздвигают частицы в радиусе `120.dp`, не перехватывая клики списка.
- **Этап 3Б — `MainActivity.kt` (Волна 2):**
  - Единый `LazyColumn` с плотными строками (`padding(horizontal = 10.dp, vertical = 6.dp)`, строка `46.dp`, заголовок группы `34.dp`): шапка `GENIMPORT // CATALOG` со статистикой «Всего / Скидки / Снижения», кнопки `36.dp` «Обновить» (тонкий `LinearProgressIndicator`) и «CSV», поиск, горизонтальный `LazyRow` компактных чипов.
  - Фильтры `Все`, `Скидки`, `Снижение цен`, `Архив (X)`; переключаемая сортировка `Скидка % ↓`, `Цена ↑`, `Цена ↓`, `А-Я`; кнопки `Свернуть все` / `Развернуть все`.
  - Закреплённый блок «★ ИЗБРАННОЕ»; аккордеоны верхних групп с шевроном `▼/▸`, счётчиком позиций/подгрупп и архивированием всей группы в один тап. Одиночная подгруппа — компактная строка товара (`★`, бейдж `NEW`, `-X%`, цена, `[×]`); составная подгруппа — строка той же высоты с диапазоном скидок (`-42%..-15%`) и ценой самого дорогого товара, разворачивающаяся во вложенные фасовки с индивидуальной звездой, архивом и переходом на сайт.
  - Режим «Архив»: скрытые группы и товары с кнопкой «Восстановить» для группы и отдельной позиции; экспорт CSV через `MediaStore.Downloads` (API 29+, `IS_PENDING`, BOM `\uFEFF`) с откатом для API 26–28; открытие товара через `Intent.ACTION_VIEW`.
  - Фон подключён в корневом `Box` через `rememberParticleTouchState()`, `trackParticleTouches` и `ParticleBackground`; полупрозрачные карточки пропускают частицы, клики и скролл доходят до списка без блокировки.
- **Проверка:** `Models.kt` + `ParserEngine.kt` собираются в байткод `kotlinc 1.9.24`; все четыре Kotlin-файла проходят фронтенд-проверку (разрешение символов и типов) против Android API 34, Compose BOM 2024.06.00 / Material3 1.2.1, Activity 1.9.0, lifecycle 2.8.2, jsoup 1.17.2, Gson 2.10.1, coroutines 1.8.1 — ошибок разрешения и типов нет. Полная кодогенерация Compose требует плагина `1.5.14`, подключаемого в Gradle/CI. Smoke-тесты подтвердили миграцию v0.2 → v0.3, атомарную запись, детекцию снижений цены, сохранение пользовательских полей, классификацию NNMTI, сортировку и диапазоны скидок.
- **Релиз:** `GenImportParser_v0.3.zip` (11 записей, включая скрытый workflow, `CHANGELOG.md` и `ParticleBackground.kt`) и `bundle_v0.3.txt` (актуальное дерево 11 файлов + полный `CHANGELOG.md` + все 11 файлов полностью, разделитель из 80 `=` и строка `FILE: путь (v0.3)` перед каждым файлом).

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
