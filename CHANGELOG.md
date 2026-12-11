# Changelog — GenImport Parser

## v0.7 — 2026-12-11

Точечная полировка по итогам живого теста v0.6. Изменены `Models.kt` (Волна 1) и `MainActivity.kt` (Волна 2); `ParserEngine.kt`, `ParticleBackground.kt` и конфиги не тронуты.

- **`Models.kt` — первый прогон и массовый сброс новинок:**
  - `CatalogStorage.merge`: добавлен флаг `val isInitialSeed = existing.isEmpty()`; для нового URL ставится `isNew = !isInitialSeed`, то есть первый парсинг на пустом каталоге наполняет базу без «новинок», а метку получают только товары, появившиеся при последующих обновлениях. `firstSeenAt` заполняется всегда.
  - Новый `dismissSubGroupNew(context, groupName, subGroupName)` — массово снимает `isNew` у подгруппы внутри группы (регистронезависимо), не удаляя товары и не отправляя их в архив.
- **`MainActivity.kt` — компактная шапка:**
  - Шапка приведена к одной строке фиксированной высоты `36.dp`: слева `GENIMPORT // CATALOG` (`11.sp`), справа компактно `Всего: X · Скидки: Y · Новые: Z` (`9.sp`, mono). Двухэтажные `HeaderStat` с `В НАЛ.` убраны — вёрстка больше не едет.
- **`MainActivity.kt` — фильтры и сортировка разведены на две строки:**
  - Строка 1 (фильтры, `LazyRow`, чипы `32.dp`, яркий акцент): только `Все`, `%`, `NEW (X)`, `Архив (X)`; чипы «В наличии» и «Снижение цен» удалены.
  - Строка 2 (сортировка и сворачивание): новые приглушённые кнопки `QuietChip` высотой `26.dp`, шрифт `10.sp`, тихий контур и фон, без слова «СОРТ» и без `А-Я`.
  - Трёхпозиционная кнопка `%`: `%` → `% ↓` → `% ↑` → сброс в `SortMode.DEFAULT` (`nextDiscountSort`, `discountSortLabel`).
  - Трёхпозиционная кнопка `Цена`: `Цена` → `Цена ↑` → `Цена ↓` → сброс (`nextPriceSort`, `priceSortLabel`).
  - `SortMode` переработан: `DEFAULT`, `DISCOUNT_DESC`, `DISCOUNT_ASC`, `PRICE_ASC`, `PRICE_DESC`; `DEFAULT` возвращает каталог в исходном порядке парсера.
  - В той же строке — компактные `Свернуть все` / `Развернуть все`.
- **`MainActivity.kt` — векторная урна вместо эмодзи:**
  - Убран `🗑`. Добавлен `TrashIcon(tint = ArenaDesign.TextMuted)` на `Canvas` `14.dp x 14.dp` с `strokeWidth = 1.3.dp`: крышка с ручкой сверху, трапеция корзины через `Path` и две вертикальные штрих-линии внутри (`StrokeCap.Round`, `StrokeJoin.Round`).
  - `TrashIcon` используется в режиме «Новые» и у одиночных товаров (`CatalogStorage.dismissNew`), и у составных подгрупп (`SubGroupRow` → `CatalogStorage.dismissSubGroupNew(context, group, name)`).
- **`MainActivity.kt` — непрозрачный попап:**
  - `FullTextPlate` больше не использует полупрозрачный `.arenaCard()`: фон `ArenaDesign.Surface` (без альфы) с рамкой `ArenaDesign.Hairline` и скруглением `ArenaDesign.Shape`, поэтому текст нижней карточки не просвечивает.
- **Проверка:** все четыре Kotlin-файла собираются фронтенд-проверкой `kotlinc 1.9.24` против Android API 34 (`android-all-14`), Compose BOM 2024.06.00 / Material3 1.2.1 / animation 1.6.7, Activity 1.9.0 + activity-compose, lifecycle 2.8.2, jsoup 1.17.2, Gson 2.10.1, coroutines 1.8.1 — ошибок нет. Логика трёхпозиционных кнопок проверена отдельным тестом: `% → % ↓ → % ↑ → %`, `Цена → Цена ↑ → Цена ↓ → Цена`, взаимный сброс режимов работает. `Models.kt` проверен тестами: первый прогон на пустой базе даёт 0 новинок, второй прогон помечает только появившиеся, `dismissSubGroupNew` снимает метку у подгруппы и не трогает остальные.
- **Релиз:** `GenImportParser_v0.7.zip` (11 записей) и `bundle_v0.7.txt` (дерево 11 файлов + полный `CHANGELOG.md` + все 11 файлов полностью, разделитель из 80 `=` и строка `FILE: путь (v0.7)`).

## v0.6 — 2026-12-11

Финальная полировка UX. Изменён **только** `MainActivity.kt`; остальные 10 файлов (`Models.kt`, `ParserEngine.kt`, `ParticleBackground.kt`, конфиги) не тронуты. Проект — 11 файлов, временных файлов нет.

- **Полные заголовки без троеточия:**
  - Заголовки товаров и подгрупп больше не обрезаются `…`: `TextOverflow.Clip` + маска плавного затухания правого края на последних `18.dp` (`graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)` + `drawWithContent` с `Brush.horizontalGradient` от `Color.Black` к `Color.Transparent` через `BlendMode.DstIn`), вынесено в `FadingText`.
  - Справа от текста — кнопка `→` (`ExpandArrow`) с зоной нажатия `28.dp x 40.dp` цветом `TextMuted`.
  - По тапу на `→` поверх строки в той же карточке раскрывается плоская плашка `FullTextPlate` (`arenaCard()`, без теней и без затемнения экрана) с полным названием и описанием на любое число строк; высота карточки плавно анимируется `animateContentSize()`.
  - Плашка закрывается через **5 секунд** (`LaunchedEffect` + `delay(5000L)`) с `AnimatedVisibility(exit = fadeOut())`, по тапу на саму плашку, а также мгновенно по тапу в любое свободное место экрана — перехват `PointerEventPass.Initial` в корневом `Box`.
- **Сброс навязчивого фокуса поиска:**
  - `WindowInsets.ime.getBottom(LocalDensity.current) == 0` — клавиатура закрыта, вызывается `LocalFocusManager.current.clearFocus()`, список больше не прыгает наверх.
  - `LifecycleEventObserver` с `ON_PAUSE` / `ON_RESUME` снимает фокус при уходе в фон и возврате в приложение; `LifecycleOwner` ищется по цепочке `ContextWrapper` (`findActivityLifecycleOwner`).
- **Единая иконка архива `▣` на трёх уровнях:**
  - Одиночные товары: `[×]` заменён на `▣` (зона `26.dp x 30.dp`).
  - `SubGroupRow` получил такую же кнопку `▣` справа от цены — архивирует всю составную подгруппу через `CatalogStorage.setSubGroupArchived(context, group, name, true)` со статусом; в режиме архива показывает «Восстановить».
  - `GroupHeader` — без изменений, тот же символ.
- **Вкладка «Новые» вместо «Снижение цен»:**
  - Чип `Снижение цен` убран; порядок фильтров: `Все`, `Скидки`, `В наличии (X)`, `Новые (X)`, `Архив (X)`.
  - В режиме «Новые» под названием/описанием выводится моноширинная метка **`Найдено: dd.MM HH:mm`** из `product.firstSeenAt` (`formatSeenAt`, пустой timestamp — `—`).
  - Звезда `★` работает как раньше; справа вместо `▣` — корзина `🗑`, вызывающая `CatalogStorage.dismissNew(url)`: товар исчезает только из «Новых», оставаясь в общем каталоге.
  - Вкладка «Скидки» фильтрует по `hasDiscount`; метка `↓ ЦЕНА` у товаров со снижением цены сохранена.
- **Проверка:** все четыре Kotlin-файла проходят фронтенд-проверку `kotlinc 1.9.24` против Android API 34, Compose BOM 2024.06.00 / Material3 1.2.1, Activity 1.9.0, lifecycle 2.8.2, jsoup 1.17.2, Gson 2.10.1, coroutines 1.8.1 — ошибок нет. Формат `dd.MM HH:mm` проверен отдельным тестом. В `MainActivity.kt` 1355 строк; `TextOverflow.Ellipsis` остался только у строки статуса и заголовка группы (по протоколу они не меняются).
- **Релиз:** `GenImportParser_v0.6.zip` (11 записей) и `bundle_v0.6.txt` (дерево 11 файлов + полный `CHANGELOG.md` + все 11 файлов полностью, разделитель из 80 `=` и строка `FILE: путь (v0.6)`).

## v0.5 — 2026-12-11

Слияние отложенных итераций v0.4 и v0.5 в один чистый релиз: **наличие на складе**, **встроенный справочник веществ**, **учёт новинок** и **новый UI каталога**. `ParticleBackground.kt` уже содержал антигравитацию из v0.4 и в этой итерации не изменялся. Проект содержит 11 файлов, включая скрытый `.github/workflows/build.yml`, `CHANGELOG.md` и `ParticleBackground.kt`; временных файлов в срезе нет.

- **`Models.kt` — модель и справочник (Волна 1):**
  - `Product` расширен полями `inStock: Boolean = true`, `aliasesAndSummary: String = ""`, `firstSeenAt: Long = 0L`, `isNew: Boolean = false`; все поля v0.3 сохранены.
  - `ProductJson` получил nullable-поля и совместимые дефолты (`inStock = true`, `aliasesAndSummary = ""`, `firstSeenAt = 0`, `isNew = false`), поэтому базы v0.2/v0.3 читаются без исключений.
  - Новый `SubstanceDictionary` — локальный встроенный справочник на **159 записей** (никаких внешних нейросетей и API): пептиды, ноотропы, GLP-1, SARMs, ПКТ, метаболика, митохондриальные пептиды, аминокислоты, адаптогены, PDE-5, гормоны щитовидной и расходники. Каждая запись возвращает `groupName`, `subGroupName` (склейка объёмов и форм выпуска) и `aliasesAndSummary` вида «алиас · краткая суть».
  - `AutoCategorizer` расширен до **10 групп** (`GROUP_MITO`, `GROUP_AMINO`, `GROUP_ADAPTOGENS`, `GROUP_PDE5` добавлены) и делегирует поиск в `SubstanceDictionary`; `Classification` получил поле `aliasesAndSummary`; `applyTo` заполняет его из справочника, не затирая уже сохранённое значение пустой строкой.
  - Миграция: `firstSeenAt` подтягивается из `lastUpdated`, если равен `0`; `inStock` по умолчанию `true`, `isNew` — `false`; алиасы и группа/подгруппа пересчитываются по справочнику, кроме ручной `customGroup`.
  - `CatalogStorage.merge`: новый URL получает `firstSeenAt = now` и `isNew = true`, существующий сохраняет `firstSeenAt`, `isNew`, `isFavorite`, `isArchived`, `customGroup`; добавлен `dismissNew(context, url)` — снимает метку «новинка» только у выбранного товара, не удаляя его и не отправляя в архив.
  - `buildCsv` расширен до **17 колонок**: добавлены `В наличии`, `Алиасы и описание`, `Найдено (timestamp)`, `Новинка`.
- **`ParserEngine.kt` — парсинг наличия и новинок (Волна 1):**
  - `detectInStock`: товар считается отсутствующим при `.product-thumb__cart.disabled`, `.out-of-stock`, `data-quantity="0"`, кнопке/тексте «Уведомить» или «Нет в наличии», а также при индикаторе количества с `title="Закончился"` или классом `percent-0`.
  - По ходу разбора живого каталога выяснилось, что `.uni-href` в теме UniShop2 — это **счётчик отзывов** (`data-href="...#tab-review"`), а не признак отсутствия, и ссылка на наличие не влияет: иначе треть каталога ложно помечалась бы отсутствующей. Промежуточные статусы индикатора («Почти закончился», «Мало») трактуются как «в наличии».
  - `extractActiveSubstance` — опциональный fallback для веществ вне справочника: берёт строку «Действующее вещество» из атрибутов карточки, дополнительных запросов не делает и парсинг не замедляет.
  - `ParseProgress.message` в финале сообщает число новинок и отсутствующих позиций; `preserveUserState` сохраняет пользовательские поля и алиасы.
- **`MainActivity.kt` — UI каталога (Волна 2):**
  - Строка товара `54.dp`: название `13.sp` / `FontWeight.Medium`, вторая строка алиасов `10.sp` цвета `TextMuted` с `maxLines = 1` и `TextOverflow.Ellipsis` (скрывается при пустом значении).
  - Товары `inStock = false` остаются в списке, но строка приглушается `alpha = 0.48f`, а рядом с ценой показывается компактный серый бейдж `НЕТ В НАЛИЧИИ`; метки `NEW`, `PRICE DROP` и `В АРХИВЕ` выстроены по приоритету (`rowTagFor`).
  - Фильтры-чипы: добавлены `В наличии (X)` и `Новые (X)`; поиск учитывает `aliasesAndSummary`.
  - `OutlinedTextField` заменён на компактный `BasicTextField` внутри `.arenaCard()` высотой `38.dp` с `Alignment.CenterVertically` — плейсхолдер больше не обрезается.
  - В шапку добавлены счётчики `В НАЛ.` и `НОВЫЕ`; долгий тап по бейджу снимает метку новинки (`dismissNew`).
- **`ParticleBackground.kt`:** без изменений в этой итерации — осталась v0.4-физика (антигравитация, калибровка нуля сенсора, low-pass `0.985/0.015`, броуновский дрейф, упругие границы, радиусы `2.2.dp..5.2.dp`, линии `130.dp` при `strokeWidth = 1.dp`, `touchRadius = 140.dp`, 38 частиц).
- **Проверка:** `Models.kt` + `ParserEngine.kt` компилируются в байткод `kotlinc 1.9.24` (EXIT 0); все четыре Kotlin-файла проходят фронтенд-проверку против Android API 34, Compose BOM 2024.06.00 / Material3 1.2.1, Activity 1.9.0, lifecycle 2.8.2, jsoup 1.17.2, Gson 2.10.1, coroutines 1.8.1 без ошибок разрешения и типов (полная IR-кодогенерация Compose требует плагина `1.5.14` в Gradle/CI). Тесты на живых страницах каталога: справочник покрывает **107 из 107** названий текущего ассортимента (SARMs 6 в наличии / 10 нет, пептиды 67 / 3), обязательные примеры (`PHPIR`, `5-Amino-1MQ`, `Retatrutide`, `Semax`, `BPC-157`) совпадают посимвольно, миграция v0.3 и `dismissNew` проверены, CSV — 17 колонок.
- **Релиз:** `GenImportParser_v0.5.zip` (11 записей, включая скрытый workflow, `CHANGELOG.md` и `ParticleBackground.kt`) и `bundle_v0.5.txt` (актуальное дерево 11 файлов + полный `CHANGELOG.md` + все 11 файлов полностью, разделитель из 80 `=` и строка `FILE: путь (v0.5)` перед каждым файлом).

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
