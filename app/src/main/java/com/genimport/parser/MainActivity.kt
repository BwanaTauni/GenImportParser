package com.genimport.parser

import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.genimport.parser.core.CatalogService
import com.genimport.parser.core.export.exportCatalogCsv
import com.genimport.parser.core.log.ConsoleColors
import com.genimport.parser.core.log.EventConsole
import com.genimport.parser.core.log.EventLog
import com.genimport.parser.core.log.LogKind
import com.genimport.parser.core.model.CatalogStorage
import com.genimport.parser.core.model.CustomGroupTree
import com.genimport.parser.core.model.Product
import com.genimport.parser.core.model.formatPrice
import com.genimport.parser.core.model.hasDiscount
import com.genimport.parser.core.ota.OtaUpdater
import com.genimport.parser.core.ota.UpdateInfo
import com.genimport.parser.core.settings.AppSettings
import com.genimport.parser.site.genimport.AutoCategorizer
import com.genimport.parser.site.genimport.ParserEngine
import com.genimport.parser.ui.backgrounds.ParticleBackground
import com.genimport.parser.ui.backgrounds.rememberParticleTouchState
import com.genimport.parser.ui.backgrounds.trackParticleTouches
import com.genimport.parser.ui.components.CategoryScrubber
import com.genimport.parser.ui.components.CategorySegment
import com.genimport.parser.ui.components.CompactProductRow
import com.genimport.parser.ui.components.GroupHeader
import com.genimport.parser.ui.components.ScrollToTopButton
import com.genimport.parser.ui.components.SubCategoryHeader
import com.genimport.parser.ui.components.SubGroupRow
import com.genimport.parser.ui.components.TechnicalSubGroupRow
import com.genimport.parser.ui.components.openUrl
import com.genimport.parser.ui.dialogs.GroupManagerDialog
import com.genimport.parser.ui.dialogs.GroupPickerDialog
import com.genimport.parser.ui.dialogs.OtaUpdateDialog
import com.genimport.parser.ui.dialogs.SettingsDialog
import com.genimport.parser.ui.theme.ArenaDesign
import com.genimport.parser.ui.theme.ArenaMaterialColors
import com.genimport.parser.ui.theme.CompactChip
import com.genimport.parser.ui.theme.QuietChip
import com.genimport.parser.ui.theme.arenaCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Экран каталога — тонкий координатор.
 *
 * Здесь только состояние экрана (товары, фильтр, поиск, диалоги) и сборка
 * `LazyColumn`. Всё остальное разложено по слоям:
 *
 * - `core/`  — модели, хранилище, настройки, консоль, OTA, CSV;
 * - `site/`  — единственное место, знающее про конкретный магазин;
 * - `ui/`    — тема, фоны, карточки, шкала и диалоги.
 *
 * Смена магазина не требует правок в этом файле: см. ARCHITECTURE.md.
 */

enum class CatalogFilter {
    ALL,
    DISCOUNTS,
    IN_STOCK,
    NEW,
    ARCHIVE
}

/** Метка-бейдж в строке товара. Приоритет: архив, отсутствие, новинка, снижение цены. */
enum class RowTag {
    NONE,
    ARCHIVED,
    OUT_OF_STOCK,
    NEW,
    PRICE_DROP
}

/** Что показать в бейдже строки: архив важнее наличия, наличие важнее новинки. */
fun rowTagFor(product: Product, archiveMode: Boolean): RowTag = when {
    archiveMode -> RowTag.ARCHIVED
    !product.inStock -> RowTag.OUT_OF_STOCK
    product.isNew -> RowTag.NEW
    product.priceDropFlag -> RowTag.PRICE_DROP
    else -> RowTag.NONE
}

/** Параметры одной строки товара, чтобы не тянуть десяток аргументов в Composable. */
class RowActions(
    val indent: Dp = 0.dp,
    val tag: RowTag = RowTag.NONE,
    val fullOpen: Boolean = false,
    val newMode: Boolean = false,
    val onTap: (Product) -> Unit,
    val onShowFull: (Product) -> Unit = {},
    val onDismissFull: () -> Unit = {},
    val onLongPress: (Product) -> Unit = {},
    val onSelectGroup: (Product) -> Unit = {},
    val onFavorite: (Product) -> Unit,
    val onArchive: (Product) -> Unit,
    val onRestore: (Product) -> Unit,
    val onDismissNew: (Product) -> Unit = onArchive
)

/**
 * Режим сортировки. DEFAULT — порядок каталога как есть (по убыванию скидки,
 * его задаёт ParserEngine.sortByDiscount), поэтому «Скидка ↓» = DISCOUNT_DESC.
 */
enum class SortMode(val label: String) {
    DEFAULT("—"),
    DISCOUNT_DESC("% ↓"),
    DISCOUNT_ASC("% ↑"),
    PRICE_ASC("Цена ↑"),
    PRICE_DESC("Цена ↓")
}

fun sortProducts(products: List<Product>, mode: SortMode): List<Product> = when (mode) {
    SortMode.DEFAULT -> products
    SortMode.DISCOUNT_DESC -> products.sortedByDescending { it.discountPercent }
    SortMode.DISCOUNT_ASC -> products.sortedBy { it.discountPercent }
    SortMode.PRICE_ASC -> products.sortedBy { it.currentPrice }
    SortMode.PRICE_DESC -> products.sortedByDescending { it.currentPrice }
}

/** Трёхпозиционный цикл кнопки `%`: выкл → % ↓ → % ↑ → выкл. */
fun nextDiscountSort(current: SortMode): SortMode = when (current) {
    SortMode.DISCOUNT_DESC -> SortMode.DISCOUNT_ASC
    SortMode.DISCOUNT_ASC -> SortMode.DEFAULT
    else -> SortMode.DISCOUNT_DESC
}

/** Трёхпозиционный цикл кнопки «Цена»: выкл → Цена ↑ → Цена ↓ → выкл. */
fun nextPriceSort(current: SortMode): SortMode = when (current) {
    SortMode.PRICE_ASC -> SortMode.PRICE_DESC
    SortMode.PRICE_DESC -> SortMode.DEFAULT
    else -> SortMode.PRICE_ASC
}

/** Подпись кнопки сортировки по скидке: «%», «% ↓» или «% ↑». */
fun discountSortLabel(mode: SortMode): String = when (mode) {
    SortMode.DISCOUNT_DESC -> "% ↓"
    SortMode.DISCOUNT_ASC -> "% ↑"
    else -> "%"
}

/** Подпись кнопки сортировки по цене: «Цена», «Цена ↑» или «Цена ↓». */
fun priceSortLabel(mode: SortMode): String = when (mode) {
    SortMode.PRICE_ASC -> "Цена ↑"
    SortMode.PRICE_DESC -> "Цена ↓"
    else -> "Цена"
}

/** Диапазон скидок подгруппы: от большей к меньшей через дефис. */
fun discountRange(products: List<Product>): String {
    val values = products.map { it.discountPercent }
        .filter { it > 0 }
        .distinct()
        .sortedDescending()
    return when {
        values.isEmpty() -> "—"
        values.size == 1 -> "-${values.first()}%"
        else -> "-${values.first()}%..-${values.last()}%"
    }
}

/**
 * Сколько Lazy-элементов отрисует [renderTechnicalLevel]: ровно по одному
 * item на подгруппу вещества. Одиночный товар — `single-…`, два и более —
 * одна свёрнутая строка `sub-…` со счётчиком и ценой; дозировки внутри неё
 * раскрываются локальным state и новых позиций списка не занимают, поэтому
 * `subProducts.size` здесь не подходит.
 */
fun technicalRowCount(products: List<Product>): Int =
    products.groupBy { it.subGroupName.ifBlank { AutoCategorizer.GROUP_OTHER } }.size

/**
 * Короткая подпись группы для шкалы. У десяти встроенных групп подписи
 * закреплены вручную — шкала узкая (88.dp), длинные имена в веере не
 * помещаются; пользовательские группы дают первые восемь символов имени.
 */
fun scrubberShortName(group: String): String = when (group) {
    AutoCategorizer.GROUP_GLP1 -> "GLP-1"
    AutoCategorizer.GROUP_REGEN -> "Пептиды"
    AutoCategorizer.GROUP_NOOTROPES -> "Ноотропы"
    AutoCategorizer.GROUP_SARMS -> "SARMs"
    AutoCategorizer.GROUP_THYROID -> "Т3/Т4"
    AutoCategorizer.GROUP_PDE5 -> "PDE-5"
    AutoCategorizer.GROUP_MITO -> "Мито"
    AutoCategorizer.GROUP_AMINO -> "Амино"
    AutoCategorizer.GROUP_ADAPTOGENS -> "Адаптог."
    AutoCategorizer.GROUP_OTHER -> "Прочее"
    else -> group.take(8)
}

/** Время первого обнаружения товара во вкладке «Новые». */
fun formatSeenAt(timestamp: Long): String {
    if (timestamp <= 0L) return "—"
    return SimpleDateFormat("dd.MM HH:mm", Locale("ru", "RU")).format(Date(timestamp))
}

/** Ближайший LifecycleOwner вверх по цепочке ContextWrapper. */
fun Context.findActivityLifecycleOwner(): LifecycleOwner? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is LifecycleOwner) return current
        current = current.baseContext
    }
    return current as? LifecycleOwner
}





class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Настройки читаются до первого кадра: от них зависят OTA и скраббер.
        AppSettings.init(applicationContext)
        // Отсрочка OTA — состояние одного запуска: при повороте экрана
        // диалог не должен всплывать заново, пока сутки не истекли.
        savedInstanceState?.getLong(KEY_OTA_SNOOZE, 0L)?.let { AppSettings.restoreOtaSnooze(it) }
        setContent {
            // Схема считается от текущей палитры: смена темы в настройках
            // мгновенно перекрашивает диалоги, поля и переключатели.
            MaterialTheme(colorScheme = ArenaMaterialColors()) {
                val touchState = rememberParticleTouchState()
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ArenaDesign.Background)
                        .trackParticleTouches(touchState)
                ) {
                    ParticleBackground(
                        modifier = Modifier.matchParentSize(),
                        touchState = touchState
                    )
                    GenImportParserScreen(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                    )
                }
            }
        }
    }

    /** Сохраняет отсрочку OTA, чтобы диалог не всплывал после поворота экрана. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(KEY_OTA_SNOOZE, AppSettings.otaSnoozeUntil)
    }

    private companion object {
        const val KEY_OTA_SNOOZE = "ota_snooze_until_state"
    }
}

@Composable
fun GenImportParserScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current

    var products by remember { mutableStateOf(emptyList<Product>()) }
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(CatalogFilter.ALL) }
    var sortMode by remember { mutableStateOf(SortMode.DISCOUNT_DESC) }
    var collapsedGroups by remember { mutableStateOf(emptySet<String>()) }
    var expandedSubGroups by remember { mutableStateOf(emptySet<String>()) }
    var fullKey by remember { mutableStateOf<String?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var groupDialogFor by remember { mutableStateOf<Product?>(null) }
    var showGroupManager by remember { mutableStateOf(false) }
    var groupTree by remember { mutableStateOf(CustomGroupTree.Snapshot()) }
    var expandedSubCategories by remember { mutableStateOf(emptySet<String>()) }
    var showSettings by remember { mutableStateOf(false) }
    var otaInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var otaProgress by remember { mutableStateOf(0f) }
    var otaInstalling by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()


    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { CatalogStorage.load(context) }
        products = loaded
        groupTree = withContext(Dispatchers.IO) { CustomGroupTree.load(context) }
        EventLog.log(LogKind.INFO, "[БАЗА]", "Загружено позиций: ${loaded.size}")
    }

    // Клавиатура закрыта — снимаем фокус, чтобы список не прыгал наверх.
    val imeBottom = WindowInsets.ime.getBottom(density)
    LaunchedEffect(imeBottom) {
        if (imeBottom == 0) focusManager.clearFocus()
    }

    // Уход в фон и возврат в приложение тоже сбрасывают фокус поиска.
    val lifecycleOwner = remember(context) { context.findActivityLifecycleOwner() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_RESUME) {
                focusManager.clearFocus()
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    fun applyStorage(block: suspend () -> List<Product>) {
        scope.launch {
            products = withContext(Dispatchers.IO) { block() }
        }
    }

    /**
     * Действие над деревом групп: сразу пишет событие в консоль, затем
     * на диске применяет block (он может вернуть новый каталог) и
     * перечитывает файл custom_groups.json, чтобы UI увидел изменения.
     */
    fun runGroupChange(
        logKind: LogKind,
        prefix: String,
        subject: String,
        detail: String,
        block: suspend () -> List<Product>?
    ) {
        EventLog.log(logKind, prefix, subject, detail)
        scope.launch {
            val updated = withContext(Dispatchers.IO) { block() }
            if (updated != null) products = updated
            groupTree = withContext(Dispatchers.IO) { CustomGroupTree.load(context) }
        }
    }

    fun archiveItem(item: Product) {
        EventLog.log(LogKind.ARCHIVE, "[АРХИВ]", item.subGroupName, item.title)
        applyStorage { CatalogStorage.setArchived(context, item.url, true) }
    }

    fun restoreItem(item: Product) {
        EventLog.log(LogKind.RESTORE, "[ВОССТ]", item.title, "возвращено из архива")
        applyStorage { CatalogStorage.setArchived(context, item.url, false) }
    }

    fun dismissNewItem(item: Product) {
        EventLog.log(LogKind.ARCHIVE, "[НОВИНКИ]", item.subGroupName, "убрано из списка новых")
        applyStorage { CatalogStorage.dismissNew(context, item.url) }
    }

    fun favoriteItem(item: Product) {
        if (item.isFavorite) {
            EventLog.log(LogKind.INFO, "[ИЗБР]", item.subGroupName, "убрано из избранного")
        } else {
            EventLog.log(LogKind.FAVORITE, "[ИЗБР]", item.subGroupName, "в избранное")
        }
        applyStorage { CatalogStorage.toggleFavorite(context, item.url) }
    }

    /**
     * Единый набор действий строки: метка, раскрытие полного текста,
     * избранное, архив/восстановление, снятие новинки и смена группы
     * долгим нажатием. Настройки строки зависят только от товара и фильтра.
     */
    fun rowActionsFor(product: Product, archiveMode: Boolean, indent: Dp = 0.dp): RowActions =
        RowActions(
            indent = indent,
            tag = rowTagFor(product, archiveMode),
            fullOpen = fullKey == product.url,
            newMode = filter == CatalogFilter.NEW,
            onTap = { item -> openUrl(context, item.url) },
            onShowFull = { item -> fullKey = item.url },
            onDismissFull = { fullKey = null },
            onLongPress = { item -> dismissNewItem(item) },
            onSelectGroup = { item -> groupDialogFor = item },
            onFavorite = { item -> favoriteItem(item) },
            onArchive = { item -> archiveItem(item) },
            onRestore = { item -> restoreItem(item) },
            onDismissNew = { item -> dismissNewItem(item) }
        )

    fun refreshCatalog() {
        if (isRefreshing) return
        scope.launch {
            isRefreshing = true
            EventLog.log(LogKind.INFO, "[ПАРСЕР]", "Обновление каталога…")

            // OTA-проверка идёт параллельно парсингу и не тормозит каталог.
            if (AppSettings.shouldCheckOta()) {
                scope.launch {
                    val info = OtaUpdater.checkForUpdate(context)
                    if (info != null && otaInfo == null) {
                        otaInfo = info
                    }
                }
            }
            // Пустая база: первый прогон наполняет каталог целиком,
            // поэтому сотни строк «новинок» здесь не нужны — только сводка.
            val wasEmpty = products.isEmpty()
            val previousUrls = products.map { it.url }.toSet()
            try {
                val result = CatalogService.source.refreshCatalog(context) { }
                products = result

                if (wasEmpty) {
                    // Первое наполнение: одна итоговая строка вместо 170+ «новинок».
                    EventLog.log(
                        LogKind.INFO,
                        "[ПАРСЕР]",
                        "Каталог наполнен — всего ${result.size} поз."
                    )
                } else {
                    // Новинки этого запуска — позиции, которых не было до обновления.
                    val freshItems = result.filter { it.url !in previousUrls }
                    freshItems.take(10).forEach { item ->
                        EventLog.log(LogKind.NEW_ITEM, "[НОВИНКА]", item.subGroupName, item.title)
                    }
                    if (freshItems.size > 10) {
                        EventLog.log(
                            LogKind.NEW_ITEM,
                            "[НОВИНКА]",
                            "…ещё ${freshItems.size - 10}",
                            "новых позиций в каталоге"
                        )
                    }

                    val priceDrops = result.filter { it.priceDropFlag && !it.isArchived }
                    priceDrops.take(10).forEach { item ->
                        EventLog.log(
                            LogKind.PRICE_DROP,
                            "[СКИДКА]",
                            item.subGroupName,
                            "-${item.discountPercent}% (${formatPrice(item.currentPrice)})"
                        )
                    }
                    if (priceDrops.size > 10) {
                        EventLog.log(
                            LogKind.PRICE_DROP,
                            "[СКИДКА]",
                            "…ещё ${priceDrops.size - 10}",
                            "позиций подешевели"
                        )
                    }

                    EventLog.log(
                        LogKind.INFO,
                        "[ПАРСЕР]",
                        "Готово",
                        "всего ${result.size}, новинок ${freshItems.size}"
                    )
                }
            } catch (e: Exception) {
                EventLog.log(
                    LogKind.INFO,
                    "[ПАРСЕР]",
                    "Ошибка обновления",
                    e.message.orEmpty()
                )
            } finally {
                isRefreshing = false
            }
        }
    }

    val archivedCount = products.count { it.isArchived }
    val discountCount = products.count { it.hasDiscount }
    val newCount = products.count { it.isNew && !it.isArchived }
    val activeForStats = products.filter { !it.isArchived }

    val query = searchQuery.trim()
    val base = when (filter) {
        CatalogFilter.ARCHIVE -> products.filter { it.isArchived }
        else -> {
            val active = activeForStats
            when (filter) {
                CatalogFilter.DISCOUNTS -> active.filter { it.hasDiscount }
                CatalogFilter.IN_STOCK -> active.filter { it.inStock }
                CatalogFilter.NEW -> active.filter { it.isNew }
                else -> active
            }
        }
    }
    val searched = if (query.isEmpty()) {
        base
    } else {
        base.filter { product ->
            product.title.contains(query, ignoreCase = true) ||
                product.groupName.contains(query, ignoreCase = true) ||
                product.subGroupName.contains(query, ignoreCase = true) ||
                product.aliasesAndSummary.contains(query, ignoreCase = true) ||
                product.customGroup.orEmpty().contains(query, ignoreCase = true)
        }
    }
    val visible = sortProducts(searched, sortMode)
    val favorites = if (filter != CatalogFilter.ARCHIVE) {
        sortProducts(visible.filter { it.isFavorite }, sortMode)
    } else {
        emptyList()
    }

    val grouped = visible.groupBy {
        it.groupName.ifBlank { AutoCategorizer.GROUP_OTHER }
    }

    // Пользовательские группы 1-го уровня из дерева живут даже пустыми:
    // так видно, куда складывать товары, ещё до первого назначения.
    val customGroupNames = groupTree.groups.map { it.name }
    val treeGroupNames = customGroupNames
        .filterNot { name -> AutoCategorizer.ALL_GROUPS.any { it.equals(name, true) } }
    val hiddenBuiltIn = groupTree.hiddenBuiltInGroups

    val builtInOrder = AutoCategorizer.ALL_GROUPS
        .filterNot { group -> hiddenBuiltIn.any { it.equals(group, true) } }
    val extraGroups = grouped.keys
        .filterNot { key -> builtInOrder.any { it.equals(key, true) } }
        .filterNot { key -> treeGroupNames.any { it.equals(key, true) } }
        .sorted()

    // Порядок: встроенные, затем пользовательские (в порядке дерева), затем прочие.
    val groupOrder = builtInOrder + treeGroupNames + extraGroups
    val visibleGroupNames = groupOrder.filter {
        grouped[it].orEmpty().isNotEmpty() || treeGroupNames.any { name -> name == it }
    }

    /**
     * Сегменты шкалы категорий. Индекс считается тем же проходом, что и
     * DSL-блок LazyColumn ниже, поэтому [CategorySegment.firstLazyIndex]
     * строго указывает на заголовок группы `group-…`:
     *
     *  1. шесть служебных строк — шапка, кнопки, консоль, поиск, чипы, сортировка;
     *  2. строка «пусто», если показывать нечего;
     *  3. блок избранного — подпись `favorites-header` и `fav-…` по товару;
     *  4. на каждую видимую группу — отбивка `gap-…` (кроме первой) и заголовок
     *     `group-…`; в развёрнутой группе — заголовок каждой именованной
     *     подкатегории `subcat-…` и техуровень: ровно одна строка на подгруппу
     *     вещества (одиночный товар — `single-…`, два и более — свёрнутая
     *     `sub-…`, а не по строке на дозировку); пустая пользовательская
     *     группа добавляет строку `empty-group-…`.
     */
    val scrubberSegments: List<CategorySegment> = run {
        val segments = ArrayList<CategorySegment>()
        // Служебный блок: шапка, кнопки, консоль, поиск, чипы, сортировка.
        var lazyIndex = 6

        if (visible.isEmpty() && favorites.isEmpty()) {
            lazyIndex += 1 // item(key = "empty")
        }
        if (favorites.isNotEmpty()) {
            lazyIndex += 1 // favorites-header
            lazyIndex += favorites.size // fav-… по товару
        }

        var firstGroup = true
        groupOrder.forEach { group ->
            val groupProducts = grouped[group].orEmpty()
            val isEmptyCustom = groupProducts.isEmpty() &&
                treeGroupNames.any { name -> name == group }
            if (groupProducts.isEmpty() && !isEmptyCustom) return@forEach

            if (!firstGroup) lazyIndex += 1 // gap-$group
            firstGroup = false

            // Сегмент встаёт ровно на заголовок группы: он следующий в списке.
            segments.add(
                CategorySegment(
                    name = group,
                    itemCount = groupProducts.size,
                    firstLazyIndex = lazyIndex,
                    shortName = scrubberShortName(group)
                )
            )
            lazyIndex += 1 // group-$group

            if (group in collapsedGroups) return@forEach

            val bySub = groupProducts.groupBy { product ->
                product.customSubCategory?.trim()?.takeIf { it.isNotEmpty() }
            }
            // 2-й уровень: заголовок подкатегории + её тело при развороте.
            bySub.forEach { (subCategory, subProducts) ->
                if (subCategory == null) return@forEach
                lazyIndex += 1 // subcat-$group|$subCategory
                val childKey = "$group|$subCategory"
                if (childKey in expandedSubCategories) {
                    lazyIndex += technicalRowCount(subProducts)
                }
            }
            // Товары без подкатегории — сразу техуровень в теле группы.
            val ungraded = bySub[null].orEmpty()
            if (ungraded.isNotEmpty()) {
                lazyIndex += technicalRowCount(ungraded)
            }
            // Пустая пользовательская группа: одна строка-подсказка.
            if (groupProducts.isEmpty() && isEmptyCustom) {
                lazyIndex += 1 // empty-group-$group
            }
        }
        segments
    }

    val allSubKeys = grouped.flatMap { (group, list) ->
        list.groupBy { it.subGroupName.ifBlank { AutoCategorizer.GROUP_OTHER } }
            .filter { it.value.size > 1 }
            .map { "$group|${it.key}" }
    }.toSet()
    val allSubCategoryKeys = grouped.flatMap { (group, list) ->
        list.mapNotNull { it.customSubCategory?.trim()?.takeIf { name -> name.isNotEmpty() } }
            .distinct()
            .map { child -> "$group|$child" }
    }.toSet()

    Box(
        modifier = modifier.pointerInput(Unit) {
            // Любое нажатие вне попапа мгновенно закрывает раскрытую плашку.
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press) fullKey = null
                }
            }
        }
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // Отступ фиксирован: карточки никогда не сдвигаются вбок и не
            // «дышат» при прокрутке. Шкала слева цен не перекрывает.
            contentPadding = PaddingValues(top = 8.dp, end = 0.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .height(36.dp)
                        .arenaCard()
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "GENIMPORT",
                        color = ArenaDesign.Accent,
                        fontSize = 11.sp,
                        fontFamily = ArenaDesign.Mono,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Всего: ${products.size} · Скидки: $discountCount · Новые: $newCount",
                        color = ArenaDesign.TextMuted,
                        fontSize = 8.5.sp,
                        fontFamily = ArenaDesign.Mono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(6.dp))
                    // Шестерёнка: версия и переключатели OTA, вибро, звука.
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(ArenaDesign.Shape)
                            .clickable { showSettings = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "⚙",
                            color = ArenaDesign.Accent,
                            fontSize = 15.sp,
                            fontFamily = ArenaDesign.Mono
                        )
                    }
                }
            }

            item(key = "buttons") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .arenaCard()
                            .clickable(enabled = !isRefreshing) { refreshCatalog() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isRefreshing) "Обновить…" else "Обновить",
                            color = ArenaDesign.Accent,
                            fontSize = 12.sp,
                            fontFamily = ArenaDesign.Mono
                        )
                        if (isRefreshing) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .align(Alignment.BottomStart),
                                color = ArenaDesign.Accent,
                                trackColor = ArenaDesign.Border
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .width(66.dp)
                            .height(36.dp)
                            .arenaCard()
                            .clickable {
                                val exportedName = exportCatalogCsv(context, products)
                                if (exportedName != null) {
                                    EventLog.log(
                                        LogKind.EXPORT,
                                        "[CSV]",
                                        exportedName,
                                        "экспортировано ${products.size} поз."
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "CSV",
                            color = ArenaDesign.Accent,
                            fontSize = 12.sp,
                            fontFamily = ArenaDesign.Mono
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(80.dp)
                            .height(36.dp)
                            .arenaCard()
                            .clickable { showGroupManager = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Группы",
                            color = ArenaDesign.Accent,
                            fontSize = 12.sp,
                            fontFamily = ArenaDesign.Mono
                        )
                    }
                }
            }

            item(key = "console") {
                EventConsole(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp),
                    colors = ConsoleColors(
                        muted = ArenaDesign.TextMuted,
                        success = ArenaDesign.Success,
                        accent = ArenaDesign.Accent,
                        gold = ArenaDesign.Gold,
                        danger = ArenaDesign.Danger,
                        textPrimary = ArenaDesign.TextPrimary,
                        mono = ArenaDesign.Mono
                    )
                )
            }

            item(key = "search") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .height(38.dp)
                        .arenaCard()
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        textStyle = TextStyle(
                            fontSize = 13.sp,
                            color = ArenaDesign.TextPrimary
                        ),
                        cursorBrush = SolidColor(ArenaDesign.Accent),
                        decorationBox = { innerTextField ->
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "Поиск: название, группа, вещество",
                                    fontSize = 12.sp,
                                    color = ArenaDesign.TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip
                                )
                            }
                            innerTextField()
                        }
                    )
                    if (searchQuery.isNotEmpty()) {
                        Text(
                            text = "×",
                            color = ArenaDesign.TextMuted,
                            fontSize = 16.sp,
                            modifier = Modifier
                                .clickable { searchQuery = "" }
                                .padding(start = 8.dp)
                        )
                    }
                }
            }

            item(key = "chips") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        CompactChip(
                            text = "Все",
                            selected = filter == CatalogFilter.ALL,
                            onClick = { filter = CatalogFilter.ALL }
                        )
                    }
                    item {
                        CompactChip(
                            text = "%",
                            selected = filter == CatalogFilter.DISCOUNTS,
                            onClick = { filter = CatalogFilter.DISCOUNTS },
                            mono = true
                        )
                    }
                    item {
                        CompactChip(
                            text = "NEW ($newCount)",
                            selected = filter == CatalogFilter.NEW,
                            onClick = { filter = CatalogFilter.NEW },
                            mono = true
                        )
                    }
                    item {
                        CompactChip(
                            text = "Архив ($archivedCount)",
                            selected = filter == CatalogFilter.ARCHIVE,
                            onClick = { filter = CatalogFilter.ARCHIVE },
                            mono = true
                        )
                    }
                }
            }

            item(key = "sortrow") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item {
                        QuietChip(
                            text = discountSortLabel(sortMode),
                            active = sortMode == SortMode.DISCOUNT_DESC ||
                                sortMode == SortMode.DISCOUNT_ASC,
                            onClick = { sortMode = nextDiscountSort(sortMode) }
                        )
                    }
                    item {
                        QuietChip(
                            text = priceSortLabel(sortMode),
                            active = sortMode == SortMode.PRICE_ASC ||
                                sortMode == SortMode.PRICE_DESC,
                            onClick = { sortMode = nextPriceSort(sortMode) }
                        )
                    }
                    item {
                        QuietChip(
                            text = "Свернуть все",
                            active = false,
                            onClick = {
                                collapsedGroups = visibleGroupNames.toSet()
                                expandedSubGroups = emptySet()
                                expandedSubCategories = emptySet()
                            }
                        )
                    }
                    item {
                        QuietChip(
                            text = "Развернуть все",
                            active = false,
                            onClick = {
                                collapsedGroups = emptySet()
                                expandedSubGroups = allSubKeys
                                expandedSubCategories = allSubCategoryKeys
                            }
                        )
                    }
                }
            }

            if (visible.isEmpty() && favorites.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = when {
                            filter == CatalogFilter.ARCHIVE -> "Архив пуст"
                            filter == CatalogFilter.NEW -> "Новых товаров нет"
                            filter == CatalogFilter.IN_STOCK -> "Нет товаров в наличии"
                            query.isNotEmpty() -> "Ничего не найдено"
                            else -> "Каталог пуст — нажмите «Обновить»"
                        },
                        color = ArenaDesign.TextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp)
                    )
                }
            }

            if (favorites.isNotEmpty()) {
                item(key = "favorites-header") {
                    Text(
                        text = "★ ИЗБРАННОЕ (${favorites.size})",
                        color = ArenaDesign.Gold,
                        fontSize = 11.sp,
                        fontFamily = ArenaDesign.Mono,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                    )
                }
                items(favorites, key = { "fav-" + it.url }) { product ->
                    CompactProductRow(
                        product = product,
                        archiveMode = false,
                        actions = rowActionsFor(product, archiveMode = false)
                    )
                }
            }

            // Первая видимая группа идёт без отбивки: верх списка уже отбит.
            var isFirstGroup = true
            groupOrder.forEach { group ->
                val groupProducts = grouped[group].orEmpty()
                val isEmptyCustom = groupProducts.isEmpty() &&
                    treeGroupNames.any { name -> name == group }
                if (groupProducts.isEmpty() && !isEmptyCustom) return@forEach

                val collapsed = group in collapsedGroups
                val archiveMode = filter == CatalogFilter.ARCHIVE

                // Разбивка на 2-й пользовательский уровень и техническую подгруппу.
                val bySubCategory = groupProducts.groupBy { product ->
                    product.customSubCategory?.trim()?.takeIf { it.isNotEmpty() }
                }

                // Отбивка сверху отделяет каждую группу от предыдущей.
                if (!isFirstGroup) {
                    item(key = "gap-$group") {
                        Spacer(Modifier.height(8.dp))
                    }
                }
                isFirstGroup = false

                item(key = "group-$group") {
                    GroupHeader(
                        title = group,
                        positionCount = groupProducts.size,
                        subGroupCount = groupProducts
                            .map { it.subGroupName.ifBlank { AutoCategorizer.GROUP_OTHER } }
                            .distinct()
                            .size,
                        collapsed = collapsed,
                        archiveMode = archiveMode,
                        onToggle = {
                            collapsedGroups = if (collapsed) {
                                collapsedGroups - group
                            } else {
                                collapsedGroups + group
                            }
                        },
                        onArchive = {
                            EventLog.log(LogKind.ARCHIVE, "[АРХИВ]", group, "вся группа")
                            applyStorage { CatalogStorage.setGroupArchived(context, group, true) }
                        },
                        onRestore = {
                            EventLog.log(LogKind.RESTORE, "[ВОССТ]", group, "возвращено из архива")
                            applyStorage { CatalogStorage.setGroupArchived(context, group, false) }
                        }
                    )
                }

                if (!collapsed) {
                    // 2-й уровень: пользовательские подкатегории (Сушка -> Энергия).
                    val namedSubs = bySubCategory.filterKeys { it != null }
                    namedSubs.forEach { (subCategory, subProducts) ->
                        val childName = subCategory.orEmpty()
                        val childKey = "$group|$childName"
                        val childExpanded = childKey in expandedSubCategories
                        val childFullKey = "subcat|$childKey"
                        val sortedChild = sortProducts(subProducts, sortMode)

                        item(key = "subcat-$childKey") {
                            SubCategoryHeader(
                                name = childName,
                                count = sortedChild.size,
                                expanded = childExpanded,
                                discountRange = discountRange(sortedChild),
                                fullOpen = fullKey == childFullKey,
                                onToggle = {
                                    expandedSubCategories = if (childExpanded) {
                                        expandedSubCategories - childKey
                                    } else {
                                        expandedSubCategories + childKey
                                    }
                                },
                                onShowFull = { fullKey = childFullKey },
                                onDismissFull = { fullKey = null }
                            )
                        }

                        if (childExpanded) {
                            renderTechnicalLevel(
                                group = group,
                                subCategory = childName,
                                indent = 18.dp,
                                products = sortedChild,
                                archiveMode = archiveMode,
                                rowActionsFor = { item, mode, itemIndent ->
                                    rowActionsFor(item, mode, itemIndent)
                                }
                            )
                        }
                    }

                    // Товары без пользовательской подкатегории — сразу на 2-м уровне.
                    val ungraded = bySubCategory[null].orEmpty()
                    renderTechnicalLevel(
                        group = group,
                        subCategory = null,
                        indent = 0.dp,
                        products = ungraded,
                        archiveMode = archiveMode,
                        rowActionsFor = { item, mode, itemIndent ->
                            rowActionsFor(item, mode, itemIndent)
                        }
                    )

                    // Пустая пользовательская группа: место под товары видно заранее.
                    if (groupProducts.isEmpty() && isEmptyCustom) {
                        item(key = "empty-group-$group") {
                            Text(
                                text = "Пустая группа — назначьте товар долгим нажатием",
                                color = ArenaDesign.TextMuted,
                                fontSize = 10.sp,
                                fontFamily = ArenaDesign.Mono,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        // Компактный диалог ручной категории: открывается долгим нажатием на товар.
        GroupPickerDialog(
            product = groupDialogFor,
            tree = groupTree,
            onDismiss = { groupDialogFor = null },
            onPick = { item, group, subCategory ->
                val path = when {
                    group == null -> "Авто (сброс ручной)"
                    subCategory == null -> group
                    else -> "$group -> $subCategory"
                }
                EventLog.log(LogKind.MOVE, "[КАТЕГ]", item.subGroupName, "-> $path")
                groupDialogFor = null
                applyStorage {
                    CatalogStorage.assignCustomPath(context, item.url, group, subCategory)
                }
            },
            onCreateGroup = { name, parent ->
                runGroupChange(
                    LogKind.MOVE,
                    "[ГРУППА]",
                    if (parent == null) name else "$parent -> $name",
                    if (parent == null) "создана группа" else "создана подгруппа",
                    block = {
                        CatalogStorage.createCustomGroup(context, name, parent)
                        null
                    }
                )
            }
        )

        // Управление группами: создание, удаление, массовые сбросы.
        GroupManagerDialog(
            visible = showGroupManager,
            tree = groupTree,
            onDismiss = { showGroupManager = false },
            onCreate = { name, parent ->
                runGroupChange(
                    LogKind.MOVE,
                    "[ГРУППА]",
                    if (parent == null) name else "$parent -> $name",
                    if (parent == null) "создана группа" else "создана подгруппа",
                    block = {
                        CatalogStorage.createCustomGroup(context, name, parent)
                        null
                    }
                )
            },
            onDelete = { group, child ->
                runGroupChange(
                    LogKind.ARCHIVE,
                    "[ГРУППА]",
                    if (child == null) group else "$group -> $child",
                    if (child == null) "удалена группа" else "удалена подгруппа",
                    block = { CatalogStorage.deleteCustomGroup(context, group, child) }
                )
            },
            onDeleteAll = {
                runGroupChange(
                    LogKind.ARCHIVE,
                    "[ГРУППА]",
                    "Все группы",
                    "пользовательские группы удалены",
                    block = { CatalogStorage.deleteAllCustomGroups(context) }
                )
            },
            onResetAll = {
                runGroupChange(
                    LogKind.RESTORE,
                    "[СБРОС]",
                    "Все настройки",
                    "каталог возвращён к автоматике",
                    block = { CatalogStorage.resetAllCatalogSettings(context) }
                )
            }
        )

        // Карта категорий: появляется при прокрутке, ведёт по группам.
        CategoryScrubber(
            listState = listState,
            segments = scrubberSegments,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 4.dp)
        )

        // Возврат в начало длинного каталога.
        ScrollToTopButton(
            listState = listState,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = 18.dp)
        )

        // Настройки: версия сборки, OTA, виброотклик и звук скраббера.
        SettingsDialog(
            visible = showSettings,
            onDismiss = { showSettings = false },
            onCheckNow = {
                scope.launch {
                    val info = OtaUpdater.checkForUpdate(context)
                    if (info != null) {
                        showSettings = false
                        otaInfo = info
                    } else {
                        EventLog.log(LogKind.INFO, "[OTA]", "Обновлений нет", "установлена свежая сборка")
                    }
                }
            }
        )

        // Диалог OTA: три исхода — обновить, отложить на сутки, отключить.
        val pendingOta = otaInfo
        if (pendingOta != null) {
            OtaUpdateDialog(
                info = pendingOta,
                progress = otaProgress,
                installing = otaInstalling,
                onUpdate = {
                    if (!otaInstalling) {
                        otaInstalling = true
                        otaProgress = 0f
                        scope.launch {
                            val ok = OtaUpdater.downloadAndInstall(context, pendingOta.downloadUrl) {
                                otaProgress = it
                            }
                            if (!ok) {
                                otaProgress = 0f
                                otaInstalling = false
                            }
                        }
                    }
                },
                onSnooze = {
                    AppSettings.snoozeOtaForDay()
                    otaInfo = null
                    otaProgress = 0f
                    otaInstalling = false
                },
                onDisable = {
                    AppSettings.disableOtaForever()
                    otaInfo = null
                    otaProgress = 0f
                    otaInstalling = false
                },
                onDismiss = {
                    otaInfo = null
                    otaProgress = 0f
                    otaInstalling = false
                }
            )
        }
    }
}















/**
 * 3-й уровень каталога внутри группы: технические подгруппы вещества.
 * Это нерасчленяемый контейнер товара, поэтому здесь только две ветки —
 * одиночный товар или подгруппа со счётчиком, ценой и раскрытием.
 */
private fun LazyListScope.renderTechnicalLevel(
    group: String,
    subCategory: String?,
    indent: Dp,
    products: List<Product>,
    archiveMode: Boolean,
    rowActionsFor: (Product, Boolean, Dp) -> RowActions
) {
    if (products.isEmpty()) return
    val subGroups = products.groupBy {
        it.subGroupName.ifBlank { AutoCategorizer.GROUP_OTHER }
    }
    subGroups.forEach { (subName, subProducts) ->
        val sortedSub = subProducts.sortedByDescending { it.discountPercent }
        if (sortedSub.size == 1) {
            val singleItem = sortedSub.first()
            item(key = "single-$group|${subCategory ?: ""}|$subName|${singleItem.url}") {
                CompactProductRow(
                    product = singleItem,
                    archiveMode = archiveMode,
                    actions = rowActionsFor(singleItem, archiveMode, indent)
                )
            }
        } else {
            // Подгруппу раскрывает сама строка SubGroupRow через свой state-хуки,
            // поэтому здесь используется только компактная строка со счётчиком.
            item(key = "sub-$group|${subCategory ?: ""}|$subName") {
                TechnicalSubGroupRow(
                    name = subName,
                    products = sortedSub,
                    indent = indent,
                    archiveMode = archiveMode,
                    rowActionsFor = rowActionsFor
                )
            }
        }
    }
}














