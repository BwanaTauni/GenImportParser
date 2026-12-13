# Архитектура GenImport Parser v2.5

Карта проекта: что где лежит, как данные ходят между слоями и как за
десять минут пересадить это ядро на другой интернет-магазин.

Проект — Android-приложение на Kotlin + Jetpack Compose (minSdk 26,
targetSdk 34). Раньше это были два монолита на 3400 и 2700 строк; теперь
18 файлов на 12 090 строк, разложенных по четырём слоям.

---

## 1. Дерево проекта

```
app/src/main/java/com/genimport/parser/
│
├── MainActivity.kt                        1 337  Экран каталога: состояние, фильтрация,
│                                                  сборка LazyColumn. Тонкий координатор —
│                                                  вся логика вынесена в слои.
├── GenImportApplication.kt                   24  Подключение магазина к ядру одним вызовом
│                                                  CatalogService.install(...) в onCreate.
│
├── core/                                        УНИВЕРСАЛЬНОЕ ЯДРО
│   │                                            Не знает ни о конкретном магазине,
│   │                                            ни о дизайн-системе. Меняется только
│   │                                            вместе с форматом базы.
│   ├── SiteContracts.kt                      72  Два интерфейса, через которые ядро
│   │                                            общается с миром: SiteSourceAdapter
│   │                                            (магазин) и CatalogCategorizer (правила
│   │                                            группировки). Плюс DefaultCategorizer —
│   │                                            аварийная заглушка «всё в Прочее».
│   ├── CatalogService.kt                     31  Точка сборки: lateinit-поля classifier
│   │                                            и source, заполняются при старте.
│   ├── model/CatalogModels.kt               738  Product, CategoryLink, ParseProgress,
│   │                                            CatalogConfig, форматирование цен,
│   │                                            CustomGroupTree (дерево групп),
│   │                                            CatalogStorage — атомарное JSON-хранилище
│   │                                            (tmp + rename), миграция, слияние,
│   │                                            архив, избранное, новинки.
│   ├── export/CsvExporter.kt                110  buildCsv + exportCatalogCsv в «Загрузки»
│   │                                            через MediaStore (API 29+) с откатом
│   │                                            на каталог приложения (API 26–28).
│   ├── settings/AppSettings.kt              411  Реактивные настройки на
│   │                                            mutableStateOf + SharedPreferences.
│   │                                            Четыре enum (темы, скроллеры, видимость
│   │                                            шкалы, фоны) и миграция старых значений.
│   ├── log/EventLog.kt                      360  Терминальная консоль на 50 записей,
│   │                                            Compose-компонент EventConsole.
│   │                                            Цвета приходят извне через ConsoleColors —
│   │                                            ядро не зависит от ui/theme.
│   └── ota/OtaUpdater.kt                    229  Проверка GitHub Releases, сравнение
│                                                buildCode, скачивание APK и установка
│                                                через FileProvider + REQUEST_INSTALL.
│
├── site/genimport/                              СЛОЙ МАГАЗИНА (единственный такой)
│   ├── GenImportSource.kt                   677  ParserEngine : SiteSourceAdapter.
│   │                                            Jsoup-парсер OpenCart/UniShop2: главная
│   │                                            → категории → страницы ?limit=100&page=N,
│   │                                            сравнение цен, наличие, слияние с базой.
│   └── GenImportDictionary.kt             1 005  SubstanceDictionary (159 веществ) и
│                                                AutoCategorizer : CatalogCategorizer.
│                                                Плюс шесть методов пользовательских
│                                                групп, которые классифицируют товары.
│
├── ui/theme/ArenaTheme.kt                   420  ДИЗАЙН-СИСТЕМА
│                                                ArenaPalette (11 цветов + glow),
│                                                ArenaDesign (палитра + метрики + шрифты),
│                                                ArenaMaterialColors(), arenaCard(),
│                                                FadingText, ExpandArrow, TrashIcon,
│                                                CompactChip, QuietChip.
│
├── ui/backgrounds/                              ЖИВЫЕ ФОНЫ (4 штуки в 3 файлах)
│   ├── BackgroundHost.kt                    746  SensorDrift (калибровка «телефон в руке»),
│   │                                            BackgroundMotion (шина), ParticleTouchState,
│   │                                            ParticleField, ParticleBackground
│   │                                            и диспетчер всех четырёх движков через when.
│   ├── EnginesClassic.kt                    294  ConstellationsEngine (точечное поле
│   │                                            с линиями связи) и FlowEngine (400 частиц
│   │                                            в синус-поле, пути предвыделены).
│   └── EnginesAdvanced.kt                   600  BuildFieldEngine (модульное поле) и
│                                                DistributedNetworkEngine (сеть) +
│                                                BackgroundPreviewThumb и
│                                                drawBackgroundPreview: 4 ветки
│                                                миниатюр 36×24 dp.
│
├── ui/components/                               КОМПОНЕНТЫ КАТАЛОГА
│   ├── CategoryScrubber.kt                2 093  Тактильная скроллер-карта на 7 стилей
│   │                                            (Радар, Метки, Стекло-карта, Веер,
│   │                                            Бар-карта, Минимал, Индекс)
│   │                                            + плавающая кнопка ScrollToTopButton.
│   └── CatalogCards.kt                      735  GroupHeader, SubCategoryHeader,
│                                                SubGroupRow, TechnicalSubGroupRow,
│                                                CompactProductRow, FullTextPlate,
│                                                DiscountBadge, CompactTag, openUrl.
│
└── ui/dialogs/AppDialogs.kt               1 401  Все окна: ArenaDialogFrame (тап вне
                                                  окна закрывает), ArenaDialogHeader
                                                  (рельефная шапка вне скролла),
                                                  SettingsDialog (4 блока + стеклянная
                                                  линза лотков), GroupManagerDialog,
                                                  GroupPickerDialog, OtaUpdateDialog.
```

**Итого:** 18 файлов, 12 090 строк.

### Правила зависимостей

```
                     ┌──────────────┐
                     │   site/      │  знает про конкретный магазин
                     └──────┬───────┘
                            │ зависит от
                     ┌──────▼───────┐
        ┌───────────►│   core/      │◄───────────┐
        │            └──────▲───────┘            │
        │                   │ зависит от         │
   ┌────┴─────┐             │              ┌─────┴──────┐
   │  root    │─────────────┴─────────────►│    ui/     │
   │MainActivity                            └─────┬──────┘
   └──────────┘                                   │
        ▲                                         │
        └─────────────────────────────────────────┘
                     (ui/ зависит от core/)
```

Строгое правило: **`core/` не импортирует ничего из `site/` и `ui/`**.
Проверяется регуляркой в аудите — ноль нарушений. Единственная внешняя
зависимость ядра — `BuildConfig` для OTA.

---

## 2. Потоки данных

### 2.1 Парсинг: как товары попадают в базу

```
 Пользователь нажимает «Обновить»
            │
            ▼
 MainActivity  ──►  CatalogService.source.refreshCatalog(context) { progress }
                            │
                            │  это ParserEngine из site/genimport/
                            ▼
        ┌───────────────────────────────────────────────┐
        │ 1. CatalogStorage.load(context)               │
        │    читает catalog_db.json, мигрирует записи   │
        │ 2. Jsoup: главная страница                    │
        │ 3. collectCategories(home) → List<CategoryLink│
        │ 4. для каждой категории:                      │
        │      ?limit=100&page=N, пока есть товары      │
        │      классификация через                        │
        │      CatalogService.classifier.applyTo(...)    │
        │ 5. CatalogStorage.merge(existing, fresh,      │
        │                        priceDropUrls)         │
        │ 6. CatalogStorage.save(context, merged)       │
        │    tmp + flush + renameTo — атомарно          │
        └───────────────────────────────────────────────┘
                            │
                            │  на каждом шаге
                            ▼
        EventLog.liveStatus = "Обновляю [3/12]: ..."
        EventLog.log(LogKind.NEW_ITEM, "[НОВИНКА]", ...)
                            │
                            ▼
              EventConsole в LazyColumn
              (Compose перерисовывается сам)
```

**Почему классификатор через сервис, а не напрямую.** `CatalogStorage`
лежит в `core/` и не имеет права знать про `AutoCategorizer` из `site/`.
Поэтому в шести местах хранилища стоит `CatalogService.classifier.categorize(title)`,
а `GenImportApplication.onCreate` подставляет туда `AutoCategorizer`:

```kotlin
CatalogService.install(
    classifier = AutoCategorizer,   // из site/genimport/
    source = ParserEngine           // из site/genimport/
)
```

### 2.2 События: как EventLog получает записи

`EventLog` — `object` с `mutableStateListOf<LogEntry>` на 50 записей.
Любой слой зовёт `EventLog.log(kind, prefix, subject, detail)` — из
парсера, из UI-обработчиков, из OTA. Консоль подписана на список через
Compose: `EventLog.entries` читается внутри `EventConsole`, поэтому
перерисовка происходит автоматически, без ручных подписок.

Цвета консоли передаются снаружи — `ConsoleColors` из `MainActivity`:

```kotlin
EventConsole(
    colors = ConsoleColors(
        muted = ArenaDesign.TextMuted,
        success = ArenaDesign.Success,
        accent = ArenaDesign.Accent,
        // ...
    )
)
```

Так ядро логирования осталось свободным от дизайн-системы, а консоль
выглядит ровно как в v1.7.

### 2.3 Фон: как сенсоры доходят до движков

```
 Акселерометр ──► SensorDrift.onAcceleration(x, y, z)
                       │  калибровка 15 отсчётов + сглаживание
                       ▼
                  driftX / driftY
                       │
 Касания ─────► ParticleTouchState ──┐
                       │             │
                       ▼             ▼
            BackgroundMotion.pump(dt, driftX, driftY, touch)
                       │
                       │  публичные поля:
                       │  dt, time, tiltX, tiltY, impulse,
                       │  touchX, touchY, hasTouch, frameFactor
                       ▼
            ┌──────────────────────┐
            │  engine.update(motion)│   один вызов на кадр
            │  engine.draw(scope)   │
            └──────────────────────┘
                       ▲
                       │  выбирается один раз на стиль
            when (AppSettings.backgroundStyle) {
                CONSTELLATIONS      -> ConstellationsEngine(...)
                FLOW                -> FlowEngine(...)
                BUILD_FIELD         -> BuildFieldEngine(...)
                DISTRIBUTED_NETWORK -> DistributedNetworkEngine(...)
            }
```

Ключевое: **сенсор и цикл кадров не пересоздаются при смене стиля**.
`ParticleBackground` держит `motion` и `sensorDrift` в `remember`,
а `engine` — тоже в `remember` с ключом `AppSettings.backgroundStyle`.
Смена стиля в настройках подменяет только движок.

Кадр рисуется через `withFrameNanos` в `LaunchedEffect(engine, sensorDrift, touchState)`:

```kotlin
Canvas(modifier = modifier) {
    val frame = frameTick        // чтение тика = перерисовка кадра
    engine.resize(size.width, size.height)
    engine.draw(this)
}
```

---

## 3. Как за 10 минут клонировать ядро под новый магазин

Задача: приложение, которое парсит **другой** сайт, но с теми же
каталогом, группами, архивом, CSV, OTA и фонами.

### Шаг 1. Заменить два файла в `site/`

```
site/genimport/  →  site/myshop/
    GenImportSource.kt      →  MyShopSource.kt
    GenImportDictionary.kt  →  MyShopDictionary.kt
```

**`MyShopSource.kt`** — реализация `SiteSourceAdapter`. Скопируйте
`GenImportSource.kt` и перепишите только разбор HTML:

```kotlin
object MyShopParser : SiteSourceAdapter {

    override val siteName: String = "Мой магазин"
    override val baseUrl: String = "https://myshop.ru/"

    suspend fun refreshCatalog(
        context: Context,
        onProgress: (ParseProgress) -> Unit = {}
    ): List<Product> = withContext(Dispatchers.IO) {
        // 1. CatalogStorage.load(context)      — как в оригинале
        // 2. Jsoup: главная страница           — СВОИ селекторы
        // 3. collectCategories()               — СВОИ селекторы меню
        // 4. обход страниц каталога            — СВОЯ пагинация
        //    каждый товар: CatalogService.classifier.applyTo(product)
        // 5. CatalogStorage.merge(...) + save  — как в оригинале
        // 6. вернуть отсортированный список
    }
}
```

Остальное (хранилище, слияние цен, новинки, архив, CSV) уже работает —
трогать не нужно.

**`MyShopDictionary.kt`** — реализация `CatalogCategorizer`. Если у
магазина другая товарная матрица, замените `SubstanceDictionary` на свой
список правил и константы `GROUP_*`. Если товары не про вещества —
оставьте одну группу:

```kotlin
object MyShopCategorizer : CatalogCategorizer {
    override val otherGroup: String = "Прочее"
    override val allGroups: List<String> = listOf(otherGroup)
    override fun categorize(title: String): Classification =
        Classification(groupName = otherGroup, subGroupName = title.trim())
    override fun applyTo(product: Product): Product = product.copy(
        groupName = otherGroup,
        subGroupName = categorize(product.title).subGroupName
    )
}
```

### Шаг 2. Подключить в `GenImportApplication.kt` (одна строка в аргументах)

```kotlin
CatalogService.install(
    classifier = MyShopCategorizer,   // было AutoCategorizer
    source = MyShopParser             // было ParserEngine
)
```

### Шаг 3. Поправить две строки в `app/build.gradle.kts`

```kotlin
namespace = "com.myshop.parser"        // было com.genimport.parser
applicationId = "com.myshop.parser"    // было com.genimport.parser
```

И **две строки в `core/ota/OtaUpdater.kt`** — репозиторий релизов:

```kotlin
private const val RELEASES_API =
    "https://api.github.com/repos/ВАШ_АККАУНТ/ВАШ_РЕПОЗИТОРИЙ/releases/latest"
```

(если OTA не нужен — просто не вызывайте `OtaUpdater.checkForUpdate`
в `MainActivity`, остальное ядро не пострадает).

### Шаг 4. Проверить, что `CatalogConfig.BASE_URL` совпадает

В `core/model/CatalogModels.kt` живёт `CatalogConfig`:

```kotlin
object CatalogConfig {
    const val BASE_URL = "https://b.genimport.org/"
    // ...
}
```

Это общая настройка ядра — **её тоже надо сменить** на адрес вашего
магазина (или перенести в `site/`, если хотите держать `core/` совсем
чистым: `BASE_URL` используется и парсером, и хранилищем для построения
ссылок).

### Что НЕ нужно менять

| Слой | Почему |
|---|---|
| `core/` (кроме `BASE_URL`) | Универсальная модель, хранилище, настройки, CSV, консоль, OTA |
| `ui/theme/` | Дизайн-система: 4 темы, палитры, метрики |
| `ui/backgrounds/` | Три фона работают от палитры, от магазина не зависят |
| `ui/components/` | Карточки и шкала дергают `Product` — та же модель |
| `ui/dialogs/` | Настройки, группы, OTA — всё через `core/` |
| `MainActivity.kt` | Координатор экрана; знает только `CatalogService` и `Product` |

### Чек-лист «10 минут»

- [ ] Скопировать `site/genimport/` → `site/myshop/`, переименовать классы
- [ ] Заменить селекторы Jsoup в `MyShopSource.refreshCatalog`
- [ ] Заменить `SubstanceDictionary`/`GROUP_*` в `MyShopDictionary`
- [ ] В `GenImportApplication` подставить `MyShopCategorizer` + `MyShopParser`
- [ ] В `build.gradle.kts` поменять `namespace` и `applicationId`
- [ ] В `CatalogConfig.BASE_URL` поставить адрес магазина
- [ ] В `OtaUpdater.RELEASES_API` поставить свой репозиторий
- [ ] Проверить, что `AndroidManifest.xml` не ссылается на старое имя пакета
- [ ] Собрать, убедиться, что первый парсинг наполнил базу

Всё. Ядро, дизайн и фоновая система остались нетронутыми.

---

## 4. Галерея фонов: 4 движка

Все фоны подчиняются одному контракту и одной шине движения, поэтому
добавление нового концепта не требует трогать ядро.

| Файл | Фоны |
|---|---|
| `EnginesClassic.kt` | Созвездия (по умолчанию), Поток |
| `EnginesAdvanced.kt` | Модульное поле, Сеть |

Любой неизвестный или удалённый в v2.1 стиль при чтении настроек
мигрирует в `CONSTELLATIONS` — так старые установки не падают
на пустом фоне (`RETIRED_BACKGROUND_STYLES` в `AppSettings.kt`).

### Техники рендера

Проект держит два подхода для сравнения на живом железе.

1. **Прямая отрисовка собранных путей** (`ConstellationsEngine`,
   `FlowEngine`, `BuildFieldEngine`, `DistributedNetworkEngine`).
   Состояние считается в `update()`, геометрия собирается в предвыделенные
   `Path` и уходит в `drawPath`. Между кадрами не создаётся ни одного объекта.

2. **Мягкие ореолы поверх путей** (`BuildFieldEngine`). Квадраты сетки
   рисуются заливкой на 12–18 %, поверх — тонкий контур: свечение
   из палитры `glow`, без отдельного blur-прохода и без Bitmap.

### Общие требования (проверены во всех 4)

- **60 FPS, ноль аллокаций в `draw()`:** все буферы, `Path`, `Stroke`
  и массивы живут в полях класса; в кадре только `reset()` и запись.
- **Цвета только из `ArenaDesign`:** ни одного `Color(0x…)` в новых
  движках — иначе при смене темы фон выпадает из палитры.
- **Масштаб от `DEMO_BASE_WIDTH = 390f`:** `k = width / DEMO_BASE_WIDTH`,
  все радиусы и толщины умножаются на `k`.
- **Сенсоры только через шину:** ни один движок не обращается
  к `SensorManager`; калибровка 15 кадров «телефон в руке» действует
  одинаково для всех четырёх фонов.
- **Безопасность первого кадра:** `update()` может прийти до `resize()`,
  поэтому `draw()` каждого движка начинается с
  `if (width <= 0f || height <= 0f) return`.

## 5. Как добавить новый фон

Фоны — самый изолированный слой, трогать ядро вообще не нужно.

1. **Добавить значение** в `enum class BackgroundStyle` (`core/settings/AppSettings.kt`):

```kotlin
NEW_CONCEPT("Мой фон"),
```

2. **Написать движок** в `ui/backgrounds/` (новый файл или в существующий):

```kotlin
internal class MyConceptEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    override fun resize(width: Float, height: Float) { /* запомнить размеры */ }
    override fun update(motion: BackgroundMotion) { /* пересчитать состояние */ }
    override fun draw(scope: DrawScope) { /* нарисовать */ }
}
```

3. **Подключить в диспетчере** `BackgroundHost.kt`:

```kotlin
BackgroundStyle.NEW_CONCEPT -> MyConceptEngine(motion)
```

4. **Добавить ветку превью** в `drawBackgroundPreview` (`EnginesAdvanced.kt`).

Контракты, которым обязан следовать движок, — в
[`BACKGROUND_LAB_PROMPT.md`](BACKGROUND_LAB_PROMPT.md). Главное:

- **никаких захардкоженных цветов** — только `ArenaDesign.Accent`,
  `ArenaDesign.Background` и остальные поля палитры;
- **ноль аллокаций в `draw()`** — `Path` и массивы создаются один раз
  в полях класса и очищаются через `reset()`;
- **работать от `k = width / DEMO_BASE_WIDTH`**, чтобы выглядеть
  одинаково на 720 и 1440 px.

---

## 6. Сборка и релиз

Версия приходит из GitHub Actions: `versionName = "2.3.<GITHUB_RUN_NUMBER>"`,
`versionCode` — тот же номер прогона. OTA-апдейтер сравнивает
`BuildConfig.VERSION_CODE` с маркером `BUILD_CODE` в теле релиза.

Сборка на каждое изменение:

```
git push origin main
  → .github/workflows/build.yml
  → gradle assembleRelease с ключом из base64
  → GitHub Release с APK
```

### Release-режим (v2.2+)

С v2.2 CI собирает **только release**: `isMinifyEnabled = true`,
`isShrinkResources = true`, `proguard-android-optimize.txt` +
`app/proguard-rules.pro`.

Зачем:

- **`debuggable=true` ушёл.** Debug-APK помечен отладочным флагом, из-за
  чего Google Play Защита срабатывает на установку и OTA-обновление.
  Release-сборка этого флага не несёт.
- **R8 освобождает CPU.** Сжатый и переименованный код быстрее — для
  четырёх фонов с 60 FPS на живом железе это заметный запас.

Что R8 **не имеет права** трогать (всё записано в `proguard-rules.pro`):

| Что сохраняется | Почему |
|---|---|
| `core.model.**` | Gson пишет `catalog_db.json` по именам полей Kotlin-классов; переименование = потеря избранного, архива и групп после обновления |
| `CustomGroupTree$*` | Вложенный `Snapshot` разбирается Gson'ом рекурсивно |
| Enum-классы | Настройки хранят `it.name` строкой в SharedPreferences; срез константы = сброс темы, скроллера и фона |
| `GenImportApplication`, `MainActivity` | Android читает их по имени из манифеста |
| `-keepattributes Signature, *Annotation*` | `TypeToken<MutableList<Product>>` вычисляет тип рефлексией |
| `org.jsoup.**` | Парсер HTML, внутренняя рефлексия библиотеки |
| `UpdateInfo` | Контракт OTA-релиза |

Локально `kotlinc` не запускается: проверка — баланс скобок сканером,
разрешимость импортов и сверка контрактов (см. `bundle_v*.txt` в
релизах). Фактическая компиляция — за CI.
