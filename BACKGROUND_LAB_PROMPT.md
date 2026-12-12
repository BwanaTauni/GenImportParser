# Лаборатория фонов — задание для внешнего агента

Копируйте этот файл целиком в диалог с AI-дизайнером/разработчиком,
который **не видел наш проект**. Каждый раздел самодостаточен: там есть
всё нужное, без ссылок на закрытые файлы.

---

## Часть 1. Что нужно сделать

Создать **один автономный файл `backgrounds_lab.html`** — интерактивный
прототип мобильного экрана с живыми процедурными фонами. Никаких внешних
библиотек, CDN, шрифтов и картинок: один файл, открывается двойным
кликом в любом браузере, работает офлайн.

### Состав прототипа

1. **Мобильная сцена**: контейнер с соотношением сторон телефона
   (примерно 390 × 780 CSS-пикселей), по центру страницы. Внутри —
   полупрозрачные карточки каталога (4–6 штук): заголовок, строка цены,
   кнопка. Фон должен просвечивать сквозь них стеклянным блюром
   (`backdrop-filter: blur(...)`), чтобы был виден контраст «фон ↔ контент».

2. **Переключатель фонов**: 3–5 кнопок или таблеток внизу экрана.
   Каждый концепт — отдельный процедурный фон.

3. **Переключатель палитр**: 4 цветовых схемы, которые перекрашивают
   **и фон, и карточки** одновременно. Требование: если поменять палитру,
   фон обязан перекраситься без правки его кода — только за счёт того,
   что все цвета берутся из токенов.

4. **Управление наклоном**: джойстик или пара ползунков `tiltX` / `tiltY`
   в диапазоне −1…+1. Наклон должен влиять на фон (течение, перекос,
   смещение поля), как будто это данные акселерометра.

5. **Реакция на касание**: клик и перетаскивание по сцене передают в фон
   координаты пальца (`touchX`, `touchY`, `hasTouch`). У фона должна быть
   осмысленная реакция: воронка, вихрь, расхождение полей, рябь —
   на выбор концепта.

6. **Счётчик производительности**: показывать FPS (обновлять раз в секунду)
   и число вызовов отрисовки в кадре. Это нужно, чтобы сразу видеть,
   какой концепт слишком тяжёлый.

### Какими должны быть концепты

**3–5 принципиально разных процедурных фонов.** Помимо уже существующих
в приложении (их повторять не нужно):

- «Созвездия» — точечное поле с линиями связи;
- «Поток» — 400 частиц в синус-поле с хвостами;
- «Квантовая решётка» — изометрическая сетка с волнами высоты
  и воронкой под пальцем.

Новые концепты должны быть **технологичными и эстетичными**: спокойными
и глубокими, а не «празднично-мигающими». Хорошие направления (выберите
свои, это не жёсткий список):

- волюметрический туман / дым, движимый наклоном;
- жидкий металл или ртутные капли с поверхностным натяжением;
- нейронная сеть с импульсами по рёбрам;
- полярное сияние (шум Перлина в полосах);
- молекулярная решётка с орбитами и «дышащими» связями;
- вольфрамовые нити накала с нагревом к центру;
- топографические контурные линии (изолинии высоты);
- призма / преломление градиентных полос.

**Критерии хорошего концепта:**

- читается как единая картинка, а не набор случайных точек;
- есть глубина: параллакс или размытие между слоями;
- касание даёт физически внятную реакцию;
- при 60 FPS держит кадр без рывков на среднем телефоне;
- одинаково выглядит при любой палитре.

### Формат выдачи

Прототип — это **инструмент дизайна**, но за ним должен идти
**исполняемый Kotlin-код**. Поэтому по каждому выбранному концепту
выдайте готовый класс (контракты ниже):

```kotlin
internal class MyConceptEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    // поля: предвыделенные буферы, константы
    override fun resize(width: Float, height: Float) { ... }
    override fun update(motion: BackgroundMotion) { ... }
    override fun draw(scope: DrawScope) { ... }
}
```

Плюс ветку для диспетчера движков и ветку мини-превью (см. контракты 1 и 3).

---

## Часть 2. Контракты нашего ядра

Ниже — **настоящие сигнатуры из рабочего кода**. Класс, который вы
напишете, должен им соответствовать без правок.

### Контракт 1. Движок и шина движения

```kotlin
internal interface BackgroundEngine {
    fun resize(width: Float, height: Float)
    fun update(motion: BackgroundMotion)
    fun draw(scope: DrawScope)
}
```

Движок живёт **один** на выбранный стиль, создаётся в `remember` и
переживает повороты экрана. Вызывается из кадра так:

```kotlin
Canvas(modifier = modifier) {
    engine.resize(size.width, size.height)   // каждый кадр, но дешёвый
    engine.draw(this)                        // DrawScope
}
```

А `update` вызывается в цикле кадров `withFrameNanos` до `draw`.

```kotlin
internal class BackgroundMotion {
    var dt = 0f          // секунды с прошлого кадра (~0.0166 при 60 FPS)
    var time = 0f        // общее время жизни, секунды
    var driftX = 0f      // калиброванный дрейф сенсора, ~−0.45..0.45
    var driftY = 0f
    var impulse = 0f     // импульс встряски, гаснет к 0
    var touchX = 0f      // координаты пальца в пикселях экрана
    var touchY = 0f
    var touchDown = false

    /** Палец сейчас на экране и координаты валидны. */
    val hasTouch: Boolean get() = touchDown

    /** Наклон, уже приведённый к диапазону −1..+1. */
    val tiltX: Float get() = (driftX * 2.2f).coerceIn(−1f, 1f)
    val tiltY: Float get() = (driftY * 2.2f).coerceIn(−1f, 1f)

    /** Множитель «сколько кадров прошло при 60 Гц»: 0..2.5. */
    val frameFactor: Float get() = (dt * 60f).coerceIn(0f, 2.5f)
}
```

**Как этим пользоваться в движке:**

- всё, что движется, умножайте на `motion.frameFactor`, чтобы скорость не
  зависела от частоты кадров;
- наклон читайте через `tiltX` / `tiltY`, а не через `driftX` / `driftY`
  — они уже нормализованы в −1…+1;
- касание проверяйте через `motion.hasTouch`, координаты — `touchX/touchY`;
- `motion.impulse` гасится сам, идеален для «встряски» — всплеска энергии.

**Масштабирование под экран.** В ядре есть константа:

```kotlin
internal const val DEMO_BASE_WIDTH = 390f
```

Прототип рисовался под ширину 390 px. В движке принято считать так:

```kotlin
private var k = 1f

override fun resize(width: Float, height: Float) {
    if (width <= 0f || height <= 0f) return
    k = width / DEMO_BASE_WIDTH     // 720 px → k≈1.85, 1080 px → k≈2.77
}
```

Дальше все радиусы, толщины линий и амплитуды умножайте на `k` —
тогда фон выглядит одинаково на любом телефоне.

### Контракт 2. Цвета: только из палитры

**Это самое строгое правило.** Ни одного захардкоженного цвета.

```kotlin
data class ArenaPalette(
    val background: Color,        // самый тёмный — подложка
    val surface: Color,           // панели, карточки
    val border: Color,            // рамки, тонкие линии
    val divider: Color,           // разделители
    val accent: Color,            // главный акцент — им же светится фон
    val accentSecondary: Color,   // второй акцент, для контраста
    val accentContainer: Color,   // приглушённая подложка акцента
    val textPrimary: Color,
    val textMuted: Color,
    val gold: Color,              // тёплый акцент для выделений
    val glow: Float               // 0 — обычный режим, >0 — неоновый ореол
)
```

Доступ в движке — через объект `ArenaDesign`, который проксирует текущую
тему:

```kotlin
val accent    = ArenaDesign.Accent           // Color
val secondary = ArenaDesign.AccentSecondary
val muted     = ArenaDesign.TextMuted
val surface   = ArenaDesign.Surface
val border    = ArenaDesign.Border
val bg        = ArenaDesign.Background

// Поля палитры без прямого прокси берутся через palette:
val soft      = ArenaDesign.palette.accentContainer

// Модификаторы прозрачности — встроенные расширения ядра:
drawPath(path, accent.atAlpha(0.35f))
drawCircle(secondary.atAlpha(0.8f), radius, center)
```

> **Внимание по API.** Прямые прокси в `ArenaDesign` есть не для всех
> полей палитры. Полный список прокси: `Background`, `Surface`,
> `SurfaceTranslucent`, `Border`, `Divider`, `Accent`, `AccentSecondary`,
> `Gold`, `TextPrimary`, `TextMuted`, `Glow`. Всё остальное
> (`accentContainer` и любой добавленный в будущем цвет) — только через
> `ArenaDesign.palette.<имя>`. Если символ не компилируется — значит,
> прокси нет, берите из `palette`.

**Четыре текущие темы** (все обязаны выглядеть хорошо):

| Тема | Метка | Характер |
|---|---|---|
| `CYBER_BLUE` | Кибер-синий | классическая тёмно-синяя, accent — голубой |
| `ARENA_GRAY` | Графит | строгий серый, низкая насыщенность |
| `OBSIDIAN_DARK` | Обсидиан OLED | почти чёрный, экономия батареи |
| `NEON_VIOLET` | Неон-фиолет | тёмный киберпанк, `glow > 0` |

Правило самопроверки: **если код концепта перестаёт компилироваться
после замены палитры** — значит, где-то был захардкожен цвет.
Единственные допустимые константы — прозрачности (`alpha`) и
коэффициенты смешивания. Если нужен белый блик — используйте
`ArenaDesign.TextPrimary.atAlpha(0.3f)`, а не `Color.White`.

Флаг `glow` — уважайте его: если `ArenaDesign.Glow > 0f`, включите
дополнительный ореол (в `NEON_VIOLET` он и создаёт «неоновость»).

### Контракт 3. Мини-превью 36 × 24 dp

У каждой строки настроек рисуется крошечная миниатюра фона.

```kotlin
@Composable
fun BackgroundPreviewThumb(
    style: BackgroundStyle,
    modifier: Modifier = Modifier   // передаётся .size(width = 36.dp, height = 24.dp)
)

/** Рисует узор миниатюры в произвольном DrawScope. */
internal fun DrawScope.drawBackgroundPreview(style: BackgroundStyle, glow: Float)
```

Внутри `drawBackgroundPreview` есть `when (style)` — по ветке на каждый
фон. Требования к ветке:

- **никакой анимации**: превью статично, это один кадр;
- работать от `size.width` / `size.height`, а не от констант;
- выглядеть читаемо в 36 × 24 dp: 3–8 крупных элементов, не 200 точек;
- цвета — только из палитры;
- функция `thumbGlow(x, y, radius, color, alpha)` уже доступна —
  рисует мягкое радиальное свечение, удобно для «ядра» превью.

Пример скелета ветки:

```kotlin
BackgroundStyle.MY_CONCEPT -> {
    val unit = minOf(w, h)
    val thin = (unit * 0.03f).coerceAtLeast(0.6f)
    // 5–8 крупных форм, читаемых на 36×24
    for (i in 0 until 6) {
        val x = w * (0.15f + i * 0.14f)
        val y = h * (0.4f + 0.2f * sin(i.toDouble()).toFloat())
        drawCircle(accent.atAlpha(0.8f), thin * 1.4f, Offset(x, y))
    }
    thumbGlow(w * 0.5f, h * 0.5f, w * 0.4f, accent, 0.3f)
}
```

### Контракт 4. Требования к 60 FPS (жёсткие)

Движок вызывается 60 раз в секунду. Всё, что аллоцирует память в кадре,
создаёт мусор для GC и роняет кадры на слабых устройствах.

**Запрещено в `draw()`:**

| Плохо | Хорошо |
|---|---|
| `val p = Path()` | `private val p = Path()`, в кадре `p.reset()` |
| `floatArrayOf(0.1f, 0.2f)` | `private val alphas = floatArrayOf(...)` |
| `Array(6) { Path() }` | `private val paths = Array(6) { Path() }` |
| `listOf(...)`, `mutableListOf(...)` | `ArrayList` в поле, `clear()` в кадре |
| создание `Shuffle`/`Random` каждый кадр | `private val random = Random(seed)` в поле |
| строковая интерполяция в цикле | не нужно в `draw()` вовсе |

**Разрешено:**

- `Offset(x, y)` — это value class, живёт на стеке, не аллоцируется;
- `Rect(...)` для `addOval` — тоже легковесный;
- `Stroke(...)` создаётся раз на кадр в худшем случае — лучше в поле.

**Батчинг вместо циклов отрисовки.** Один `drawPath` с сотней подпутей
дешевле ста вызовов `drawCircle`:

```kotlin
// плохо: 400 вызовов в кадре
for (dot in dots) scope.drawCircle(color, radius, center)

// хорошо: два drawPath
dotsPath.reset()
for (dot in dots) {
    dotsPath.addOval(Rect(dx - r, dy - r, dx + r, dy + r))
}
scope.drawPath(dotsPath, accent.atAlpha(0.42f))
```

**Отсечение за экраном.** Если матрица больше экрана, не пишите в путь
сегменты за пределами `0..width` / `0..height` с запасом ~26 px.

**Целевые цифры:**

| Метрика | Бюджет |
|---|---|
| Кадр | ≤ 16.6 мс (60 FPS) |
| Аллокации в `draw()` | **0** |
| `drawPath` / `drawCircle` в кадре | ≤ 20 суммарно |
| Частиц в поле | до 400 (проверено в бою) |
| Узлов в решётке | до 651 (21 × 31) |

### Контракт 5. Встраивание (что вы получаете на выходе)

По каждому концепту отдайте три фрагмента.

**1) Класс движка** — файл `ui/backgrounds/`, например `MyConcept.kt`.

**2) Ветка в диспетчере** (`BackgroundHost.kt`):

```kotlin
val engine = remember(AppSettings.backgroundStyle /* ... */) {
    when (AppSettings.backgroundStyle) {
        BackgroundStyle.CONSTELLATIONS -> constellations()
        BackgroundStyle.FLOW           -> FlowEngine(motion, flowParticleCount)
        BackgroundStyle.QUANTUM_GRID   -> QuantumGridEngine(motion)
        BackgroundStyle.MY_CONCEPT     -> MyConceptEngine(motion)   // новая
    }
}
```

**3) Ветка превью** (`drawBackgroundPreview` в `EnginesAdvanced.kt`) —
по контракту 3.

Плюс значение enum в `core/settings/AppSettings.kt`:

```kotlin
enum class BackgroundStyle(val label: String) {
    CONSTELLATIONS("Созвездия"),
    FLOW("Поток"),
    QUANTUM_GRID("Квантовая решётка"),
    MY_CONCEPT("Мой концепт");     // новая строка, метка — по-русски
}
```

---

## Часть 3. Технические детали для прототипа

### Как передавать состояние в JS-прототипе

Прототип должен повторять ту же шину, чтобы при переносе в Kotlin
ничего не менялось:

```javascript
const motion = {
    dt: 0,           // секунды
    time: 0,
    driftX: 0,
    driftY: 0,
    impulse: 0,
    touchX: 0,
    touchY: 0,
    touchDown: false,
    get hasTouch() { return this.touchDown; },
    get tiltX() { return Math.max(-1, Math.min(1, this.driftX * 2.2)); },
    get tiltY() { return Math.max(-1, Math.min(1, this.driftY * 2.2)); },
    get frameFactor() { return Math.max(0, Math.min(2.5, this.dt * 60)); },
};
```

Палитра — один объект, из которого берут цвета и фон, и карточки:

```javascript
const palettes = [
    { name: 'Кибер-синий', background: '#05080F', surface: '#0F1523',
      border: '#1E293B', divider: '#16203A', accent: '#38BDF8',
      accentSecondary: '#7DD3FC', accentContainer: '#123044',
      textPrimary: '#E2E8F0', textMuted: '#94A3B8', gold: '#FBBF24', glow: 0 },
    { name: 'Графит',      /* ... */ },
    { name: 'Обсидиан OLED', /* ... */ },
    { name: 'Неон-фиолет',  /* glow: 0.8 */ },
];
```

При смене палитры прототип обязан перекрашивать **и сцену, и фоны** —
если для этого приходится править код концепта, концепт неверен.

### Сцена и карточки

Карточки должны быть полупрозрачными, чтобы фон был виден:

```css
.card {
    background: color-mix(in srgb, var(--surface) 72%, transparent);
    backdrop-filter: blur(14px);
    border: 1px solid var(--border);
    border-radius: 14px;
    padding: 12px 14px;
}
```

### Чего избегать

- **Не** используйте `requestAnimationFrame` с ручным `setTimeout` —
  только `requestAnimationFrame` с `dt` из timestamp.
- **Не** делайте десятки `beginPath()` в кадре — группируйте в один путь.
- **Не** добавляйте тени `shadowBlur` на каждый элемент — это самый
  дорогой способ убить 60 FPS на мобильном GPU.
- **Не** используйте фильтры CSS (`filter: blur`) на больших площадях
  в анимации: только статичный `backdrop-filter` на карточках.

---

## Часть 4. Чек-лист приёмки

Перед сдачей прогоните каждый пункт.

### Прототип

- [ ] Один файл `backgrounds_lab.html`, работает офлайн, без CDN и шрифтов
- [ ] 3–5 фоном, все принципиально разные (не вариации одного)
- [ ] Переключатель фонов переключает мгновенно, без перезагрузки
- [ ] 4 палитры перекрашивают фон и карточки одновременно
- [ ] Джойстик/ползунки меняют `tiltX`/`tiltY`, фон реагирует
- [ ] Клик и перетаскивание дают осмысленную реакцию касания
- [ ] FPS-счётчик работает и показывает ≥ 55 в покое
- [ ] На сцене 4–6 полупрозрачных карточек со стеклянным блюром
- [ ] Телефонная рамка 390 × 780, адаптивна к окну браузера

### Код (по каждому концепту)

- [ ] Класс реализует `BackgroundEngine` (`resize` / `update` / `draw`)
- [ ] `0` аллокаций в `draw()` — все буферы в полях, `reset()` в кадре
- [ ] `0` захардкоженных цветов — только `ArenaDesign.*` + `atAlpha`
- [ ] Адаптация через `k = width / DEMO_BASE_WIDTH`
- [ ] Движение через `motion.frameFactor`, а не по кадрам
- [ ] Наклон через `motion.tiltX` / `tiltY`
- [ ] Касание через `motion.hasTouch` / `touchX` / `touchY`
- [ ] Работает при `glow = 0` и при `glow > 0`
- [ ] Ветка превью читается в 36 × 24 dp
- [ ] Ветка диспетчера и значение enum с русской меткой

### Производительность

- [ ] `drawPath` + `drawCircle` в кадре ≤ 20
- [ ] нет `shadowBlur`, `filter: blur` в анимации
- [ ] нет создания массивов/объектов внутри цикла кадра
- [ ] отсечение сегментов за пределами экрана

---

## Часть 5. Пример: разбор одного концепта от идеи до класса

Чтобы формат выдачи был однозначным.

**Идея:** «Топографические изолинии» — карта высот, по которой медленно
текут линии уровня; касание поднимает локальный «холм».

**Скетч в прототипе:** сетка 12 × 12 значений шума, обновляется каждый
кадр; линии уровня рисуются изолиниями через marching squares.
Наклон сдвигает поле, касание добавляет гауссов холм.

**Kotlin-класс:**

```kotlin
internal class TopoContourEngine(private val motion: BackgroundMotion) : BackgroundEngine {

    private companion object {
        const val GRID = 14
        const val CONTOUR_STEP = 0.14f
    }

    private var width = 0f
    private var height = 0f
    private var k = 1f

    // предвыделенные буферы — ноль аллокаций в кадре
    private val field = FloatArray(GRID * GRID)
    private val contours = Path()
    private val crestDots = Path()

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
    }

    override fun update(motion: BackgroundMotion) {
        if (width <= 0f || height <= 0f) return
        val t = motion.time
        // поле высот: два синуса + наклон + холм под пальцем
        for (gy in 0 until GRID) {
            for (gx in 0 until GRID) {
                val fx = gx / (GRID - 1f) - 0.5f
                val fy = gy / (GRID - 1f) - 0.5f
                var h = fsin(fx * 4f + t * 0.4f) * 0.5f +
                        fsin(fy * 3.4f - t * 0.3f) * 0.5f
                h += motion.tiltX * fx * 0.4f + motion.tiltY * fy * 0.4f
                if (motion.hasTouch) {
                    val nx = (motion.touchX / width - 0.5f)
                    val ny = (motion.touchY / height - 0.5f)
                    val d2 = (fx - nx).pow(2) + (fy - ny).pow(2)
                    h += fexp(-d2 * 14f) * 0.9f
                }
                field[gy * GRID + gx] = h
            }
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent

        contours.reset()
        // marching squares по 11×11 ячейкам
        for (gy in 0 until GRID - 1) {
            for (gx in 0 until GRID - 1) {
                val x0 = gx / (GRID - 1f) * width
                val y0 = gy / (GRID - 1f) * height
                val x1 = (gx + 1) / (GRID - 1f) * width
                val y1 = (gy + 1) / (GRID - 1f) * height
                val h00 = field[gy * GRID + gx]
                val h10 = field[gy * GRID + gx + 1]
                val h01 = field[(gy + 1) * GRID + gx]
                val h11 = field[(gy + 1) * GRID + gx + 1]
                // единственная изолиния на ячейку: порог 0
                if ((h00 < 0f) != (h10 < 0f)) {
                    val mx = x0 + (x1 - x0) * (0f - h00) / (h10 - h00)
                    contours.moveTo(mx, y0)
                    contours.lineTo(mx, y1)
                }
                if ((h00 < 0f) != (h01 < 0f)) {
                    val my = y0 + (y1 - y0) * (0f - h00) / (h01 - h00)
                    contours.moveTo(x0, my)
                    contours.lineTo(x1, my)
                }
            }
        }
        scope.drawPath(
            path = contours,
            color = accent.atAlpha(0.28f),
            style = Stroke(width = 1f * k)
        )
    }
}
```

Обратите внимание на качества этого примера:

- `field`, `contours` — в полях, `reset()` в кадре;
- цвета — только `ArenaDesign.Accent`;
- масштаб — через `k`;
- наклон и касание читаются из `motion`;
- фрагмент рисуется одним `drawPath`.

Именно в таком виде мы ждём и ваши концепты.

---

## Часть 6. Что прислать в ответ

1. `backgrounds_lab.html` — целиком, одним блоком кода.
2. По каждому концепту — Kotlin-класс (файл целиком).
3. По каждому концепту — ветка диспетчера и ветка превью.
4. Короткая таблица самопроверки: имя концепта | аллокаций в `draw()`
   | `drawPath` в кадре | FPS в прототипе.
5. Одна строка на концепт: чем он отличается от трёх существующих.

Если какой-то пункт контракта кажется неудобным — скажите прямо, но не
нарушайте его молча: ядро рассчитано на 60 FPS и четыре палитры, и это
не предмет переговоров.
