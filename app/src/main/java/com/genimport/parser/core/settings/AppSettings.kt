package com.genimport.parser.core.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Цветовой стиль приложения. Порядок объявления — порядок в меню
 * настроек и в переключателе тем; [label] — человекочитаемое имя плитки.
 */
enum class AppThemeStyle(val label: String) {
    /** Классическая тёмно-синяя схема GenImport. */
    CYBER_BLUE("Кибер-синий"),

    /** Строгий графитово-серый стиль как на Arena.ai. */
    ARENA_GRAY("Графит"),

    /** Глубокий угольно-чёрный OLED без лишнего свечения. */
    OBSIDIAN_DARK("Обсидиан OLED"),

    /** Тёмный киберпанк с неоновой подсветкой рамок и частиц. */
    NEON_VIOLET("Неон-фиолет");
}

/**
 * Стиль скроллера-карты категорий. Все семь режимов перенесены из
 * визуального прототипа `scrubber_demo.html`; [label] и [hint] —
 * строка в меню настроек.
 */
enum class ScrubberStyle(
    val label: String,
    val hint: String,
    /** Линза-курсор отдельно от пальца (без зажатия) — для демо-прототипов. */
    val showsIdleLens: Boolean = true
) {
    /** Б · Radar Rail — тонкая ось, веер из трёх категорий у пальца. */
    RADAR_RAIL("Б · Радар", "веер у пальца, остальные точки"),

    /** А · Compact Tags — все категории подписаны, волна расширения. */
    COMPACT_TAGS("А · Метки", "все подписи и волна 4→10"),

    /** В · Glass Capsule Map — стеклянная мини-карта с полосками товаров. */
    GLASS_CAPSULE("В · Стекло", "полоски товаров, окно экрана"),

    /** Г · Fan + Strips — веер из Б поверх полосок товаров из В. */
    FAN_STRIPS("Г · Веер+полоски", "веер и плотность товаров"),

    /** Д · Bar Map — шипы слева от оси, счётчики справа. */
    BAR_MAP("Д · Бар-карта", "шипы и счётчики позиций"),

    /** Е · Minimal Track — горизонтальный трек под шапкой. */
    MINIMAL_TRACK("Е · Минимал", "тонкий трек без подписей", false),

    /** Ж · Index Panel — панель-индекс с переходом по тапу. */
    INDEX_PANEL("Ж · Индекс", "строки категорий и тап");
}

/**
 * Когда шкала категорий видна на экране. В режиме [ON_SCROLL] список в покое
 * занимает всю ширину, а полоса справа проявляется на прокрутке и драге —
 * под неё плавно уезжает end-отступ списка.
 */
enum class ScrubberVisibility(val label: String, val hint: String) {
    /** Шкала проявляется при прокрутке и гаснет через секунду после остановки. */
    ON_SCROLL("При прокрутке", "в покое список во всю ширину"),

    /** Шкала закреплена справа постоянно. */
    ALWAYS("Всегда", "полоса закреплена справа");
}

/**
 * Процедурный стиль живого фона. Все семь режимов перенесены из прототипа
 * `backgrounds_demo.html`; [label] и [hint] — строка в меню настроек,
 * миниатюру для каждой строки рисует слой ui/backgrounds.
 *
 * Порядок объявления — порядок в списке настроек. Первым идёт [PARTICLES]:
 * это наш откалиброванный фон эпохи v1.0–v1.5.1, он остаётся по умолчанию.
 */
enum class BackgroundStyle(val label: String) {
    /** Созвездия — бывший «Планктон»: частицы трёх глубин и линии-связи. */
    CONSTELLATIONS("Созвездия"),

    /** Поток — частицы, ведомые синус-полем (400 на телефоне). */
    FLOW("Поток"),

    /** Квантовая решётка — изометрическая матрица на весь экран. */
    QUANTUM_GRID("Квантовая решётка"),

    /** Трасса сборки — направляющие, модули, бегущие головки монтажа. */
    BUILD_TRACE("Трасса сборки"),

    /** Диффузия — гауссовы ядра и адвекция плотности с изолиниями. */
    GAUSSIAN_FLOW("Диффузия"),

    /** Изолинии волн — волновая поверхность на устойчивом уравнении. */
    WAVE_SOLVER("Изолинии волн"),

    /** Синтаксис — дерево токенов с ветвями и подсветкой узлов. */
    SYNTAX_TREE("Синтаксис"),

    /** Фаза — фазовое поле: изолинии уровня и зародыши фаз. */
    PHASE_FIELD("Фаза"),

    /** Сияние — шёлковые магнитные завесы, сдвигаемые наклоном. */
    AURORA("Сияние"),

    /** Гауссов поток — перетекающие ядра и трассы адвекции. */
    GAUSSIAN_VORTEX("Гауссов поток"),

    /** Туман — глубинные ленты тумана с вихрем под касанием. */
    VOLUMETRIC_MIST("Туман"),

    /** Сеть — топология с бегущими импульсами по рёбрам. */
    DISTRIBUTED_NETWORK("Сеть"),

    /** Рябь поверхности — мелкая вода и волны от касания. */
    RIPPLE_SURFACE("Рябь поверхности"),

    /** Модульное поле — ортогональные трассы и модульные узлы. */
    BUILD_FIELD("Модульное поле"),

    /** Ртуть — жидкий металл с натяжением, бликами и кольцами. */
    MERCURY_MEMBRANE("Ртуть"),

    /** Рельеф — топографические изолинии поля высот. */
    TOPOGRAPHIC_CONTOUR("Рельеф"),

    /** Живой срез — клетки, деление и поток под наклоном. */
    LIVING_SLICE("Живой срез"),

    /** Излом — фронт трещины расклинивается от касания. */
    FRACTURE("Излом"),

    /** Фильтр — зернистая среда с просачиванием и осадком. */
    FILTER("Фильтр"),

    /** Препарат — ядра, орбиты и дрейф под микроскопом. */
    SPECIMEN("Препарат"),

    /** Пластинки — тектонические блоки с трением по границам. */
    PLATES("Пластинки"),

    /** Осадок — слои оседают и перемываются наклоном. */
    SEDIMENT("Осадок"),

    /** Память давления — следы касаний медленно рассасываются. */
    PRESSURE_MEMORY("Память давления"),

    /** Реактивный слой — диффузия двух веществ и импульсы. */
    REACTIVE_LAYER("Реактивный слой"),

    /** Экспозиция — световые зоны и ink-растр, AGSL-шейдер (API 33+). */
    EXPOSURE("Экспозиция"),

    /** Фазовый сдвиг — фасеточные грани и тональный сдвиг, AGSL (API 33+). */
    PHASE_SHIFT("Фазовый сдвиг"),
}

/**
 * Настройки приложения: реактивный объект поверх SharedPreferences.
 *
 * Каждое поле — `mutableStateOf`, поэтому Compose перерисовывает экран
 * сразу после записи, а на диск значение попадает тем же вызовом сеттера.
 * Инициализация — [init] в `onCreate` приложения, до первого чтения.
 *
 * Запись снаружи идёт через `enable… / apply…`-функции, а не через
 * присваивание свойствам: у всех `var` сеттер закрыт `private set`.
 * Функции-сеттеры названы `apply…`, а не `set…`: у свойства `var themeStyle`
 * Kotlin генерирует JVM-метод `setThemeStyle(...)`, и функция с тем же именем
 * давала бы с ним Platform declaration clash.
 *
 * Ключи:
 *  - `otaEnabled`     — автопроверка обновлений при нажатии «Обновить»
 *                       (снимается пунктом «Без обновлений» в диалоге OTA);
 *  - `otaSnoozeUntil` — момент, до которого OTA молчит («Отложить на 24 часа»);
 *  - `hapticEnabled`  — виброотклик скроллера категорий;
 *  - `soundEnabled`   — тихий механический щелчок скроллера;
 *  - `themeStyle`     — цветовая тема (палитра + акценты + частицы);
 *  - `scrubberStyle`  — один из семи стилей скроллера-карты;
 *  - `scrubberVisibility` — когда шкала видна: при прокрутке или всегда;
 *  - `particlesEnabled` — живой фон с частицами (false — статичный фон);
 *  - `backgroundStyle` — какой из 26 процедурных фонов рисовать
 *                       (3 базовых + 23 из лаборатории).
 */
object AppSettings {

    /** Имя файла настроек в приватном каталоге приложения. */
    const val PREFS_NAME = "genimport_prefs"

    /** Сутки в миллисекундах: столько длится отсрочка OTA-диалога. */
    const val SNOOZE_MILLIS = 86_400_000L

    private const val KEY_OTA_ENABLED = "ota_enabled"
    private const val KEY_OTA_SNOOZE_UNTIL = "ota_snooze_until"
    private const val KEY_HAPTIC_ENABLED = "haptic_enabled"
    private const val KEY_SOUND_ENABLED = "sound_enabled"
    private const val KEY_THEME_STYLE = "theme_style"
    private const val KEY_SCRUBBER_STYLE = "scrubber_style"
    private const val KEY_SCRUBBER_VISIBILITY = "scrubber_visibility"
    private const val KEY_PARTICLES_ENABLED = "particles_enabled"
    private const val KEY_BACKGROUND_STYLE = "background_style"

    private var prefs: SharedPreferences? = null

    /** Тема по умолчанию для новых установок. */
    val DefaultTheme: AppThemeStyle = AppThemeStyle.CYBER_BLUE

    /** Скроллер по умолчанию: выбранный в прототипе «Б · Radar Rail». */
    val DefaultScrubber: ScrubberStyle = ScrubberStyle.RADAR_RAIL

    /** Видимость шкалы по умолчанию: список в покое занимает всю ширину. */
    val DefaultScrubberVisibility: ScrubberVisibility = ScrubberVisibility.ON_SCROLL

    /** Фон по умолчанию: текущий «Планктон» — фон эпохи v1.0–v1.5.1. */
    val DefaultBackground: BackgroundStyle = BackgroundStyle.CONSTELLATIONS

    /** Проверять обновления при запуске парсинга. По умолчанию включено. */
    var otaEnabled by mutableStateOf(true)
        private set

    /** До этого времени OTA-диалог не показывается (0 — показа не было). */
    var otaSnoozeUntil by mutableStateOf(0L)
        internal set

    /** Виброотклик секторизованного скроллера. По умолчанию выключен. */
    var hapticEnabled by mutableStateOf(false)
        private set

    /** Щелчки секторизованного скроллера. По умолчанию выключены. */
    var soundEnabled by mutableStateOf(false)
        private set

    /**
     * Цветовая тема интерфейса и частиц.
     * Публичный сеттер закрыт: запись — только через [applyThemeStyle].
     */
    var themeStyle by mutableStateOf(DefaultTheme)
        private set

    /**
     * Стиль скроллера-карты категорий.
     * Публичный сеттер закрыт: запись — только через [applyScrubberStyle].
     */
    var scrubberStyle by mutableStateOf(DefaultScrubber)
        private set

    /**
     * Когда шкала категорий видна: на прокрутке или постоянно.
     * Публичный сеттер закрыт: запись — только через [applyScrubberVisibility].
     */
    var scrubberVisibility by mutableStateOf(DefaultScrubberVisibility)
        private set

    /**
     * Живой фон с частицами. По умолчанию включён; false — статичный фон.
     * Публичный сеттер закрыт: запись — только через [applyParticlesEnabled].
     */
    var particlesEnabled by mutableStateOf(true)
        private set

    /**
     * Процедурный стиль живого фона: «Планктон», «Сияние», «Поток» и др.
     * Публичный сеттер закрыт: запись — только через [applyBackgroundStyle].
     */
    var backgroundStyle by mutableStateOf(DefaultBackground)
        private set

    /**
     * Читает сохранённые значения. Вызывается один раз при старте экрана;
     * повторный вызов безопасен — настройки просто перечитываются.
     */
    fun init(context: Context) {
        val store = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = store
        otaEnabled = store.getBoolean(KEY_OTA_ENABLED, true)
        otaSnoozeUntil = store.getLong(KEY_OTA_SNOOZE_UNTIL, 0L)
        hapticEnabled = store.getBoolean(KEY_HAPTIC_ENABLED, false)
        soundEnabled = store.getBoolean(KEY_SOUND_ENABLED, false)
        themeStyle = enumOf(store.getString(KEY_THEME_STYLE, null), DefaultTheme)
        scrubberStyle = enumOf(store.getString(KEY_SCRUBBER_STYLE, null), DefaultScrubber)
        scrubberVisibility = enumOf(
            store.getString(KEY_SCRUBBER_VISIBILITY, null),
            DefaultScrubberVisibility
        )
        particlesEnabled = store.getBoolean(KEY_PARTICLES_ENABLED, true)
        // v2.0: в сборке остались три фона. Всё остальное — старый «Планктон»
        // (PARTICLES), «Стекло», «Фрактальная сеть», «Жидкая гладь» и
        // «Феррофлюид» — мягко переводим на «Созвездия», чтобы у пользователя
        // после обновления не оказался выбран несуществующий стиль.
        val savedBackground = store.getString(KEY_BACKGROUND_STYLE, null)
        backgroundStyle = if (savedBackground != null && savedBackground in RETIRED_BACKGROUND_STYLES) {
            BackgroundStyle.CONSTELLATIONS
        } else {
            enumOf(savedBackground, DefaultBackground)
        }
    }

    /** Строка из хранилища → элемент enum; неизвестное имя даёт [fallback]. */
    private inline fun <reified T : Enum<T>> enumOf(value: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == value } ?: fallback

    /**
     * Стили фонов, удалённые в v2.0. Храним их имена отдельным списком, а не
     * в enum: значения нужны только миграции, а движков у них больше нет.
     */
    private val RETIRED_BACKGROUND_STYLES = setOf(
        "PARTICLES",
        "FROSTED_GLASS",
        "FRACTAL_NET",
        "LIQUID_WATER",
        "FERROFLUID"
    )

    /**
     * Автопроверка обновлений: вкл/выкл (шестерёнка и «Без обновлений»).
     * Сеттеры названы `enable…`, а не `set…`: свойство `var otaEnabled`
     * уже генерирует JVM-метод `setOtaEnabled` и имя бы конфликтовало.
     */
    fun enableOta(enabled: Boolean) {
        otaEnabled = enabled
        prefs?.edit()?.putBoolean(KEY_OTA_ENABLED, enabled)?.apply()
    }

    /**
     * Пункт «Без обновлений» в диалоге OTA: проверка выключается совсем,
     * а текущая отсрочка снимается, чтобы после повторного включения через
     * шестерёнку диалог показался сразу, а не через остаток суток.
     */
    fun disableOtaForever() {
        otaEnabled = false
        otaSnoozeUntil = 0L
        prefs?.edit()
            ?.putBoolean(KEY_OTA_ENABLED, false)
            ?.putLong(KEY_OTA_SNOOZE_UNTIL, 0L)
            ?.apply()
    }

    /** Отложить OTA-диалог на 24 часа от текущего момента. */
    fun snoozeOtaForDay() {
        val until = System.currentTimeMillis() + SNOOZE_MILLIS
        otaSnoozeUntil = until
        prefs?.edit()?.putLong(KEY_OTA_SNOOZE_UNTIL, until)?.apply()
    }

    /** Досрочно снять отсрочку: диалог снова покажется при следующей проверке. */
    fun clearOtaSnooze() {
        otaSnoozeUntil = 0L
        prefs?.edit()?.putLong(KEY_OTA_SNOOZE_UNTIL, 0L)?.apply()
    }

    /** Виброотклик скроллера категорий. */
    fun enableHaptic(enabled: Boolean) {
        hapticEnabled = enabled
        prefs?.edit()?.putBoolean(KEY_HAPTIC_ENABLED, enabled)?.apply()
    }

    /** Звук щелчков скроллера категорий. */
    fun enableSound(enabled: Boolean) {
        soundEnabled = enabled
        prefs?.edit()?.putBoolean(KEY_SOUND_ENABLED, enabled)?.apply()
    }

    /** Цветовая тема: перекрашивает фон, карточки, рамки, акценты и частицы. */
    fun applyThemeStyle(style: AppThemeStyle) {
        themeStyle = style
        prefs?.edit()?.putString(KEY_THEME_STYLE, style.name)?.apply()
    }

    /** Стиль скроллера-карты категорий. */
    fun applyScrubberStyle(style: ScrubberStyle) {
        scrubberStyle = style
        prefs?.edit()?.putString(KEY_SCRUBBER_STYLE, style.name)?.apply()
    }

    /** Видимость шкалы категорий: на прокрутке или постоянно. */
    fun applyScrubberVisibility(mode: ScrubberVisibility) {
        scrubberVisibility = mode
        prefs?.edit()?.putString(KEY_SCRUBBER_VISIBILITY, mode.name)?.apply()
    }

    /** Живой фон с частицами; false — анимация и сенсор не запускаются. */
    fun applyParticlesEnabled(enabled: Boolean) {
        particlesEnabled = enabled
        prefs?.edit()?.putBoolean(KEY_PARTICLES_ENABLED, enabled)?.apply()
    }

    /** Процедурный стиль живого фона: «Планктон», «Сияние», «Поток» и др. */
    fun applyBackgroundStyle(style: BackgroundStyle) {
        backgroundStyle = style
        prefs?.edit()?.putString(KEY_BACKGROUND_STYLE, style.name)?.apply()
    }

    /**
     * Восстанавливает момент отсрочки из `savedInstanceState`: при повороте
     * экрана диалог не должен всплывать заново, пока идёт «пропущенные» сутки.
     * В обычном хранилище не пишется — это состояние одного запуска.
     */
    fun restoreOtaSnooze(until: Long) {
        otaSnoozeUntil = until
    }

    /**
     * Пора ли показывать OTA-диалог: проверка включена и отсрочка истекла.
     * Используется экраном перед обращением к GitHub Releases.
     */
    fun shouldCheckOta(): Boolean =
        otaEnabled && System.currentTimeMillis() >= otaSnoozeUntil
}
