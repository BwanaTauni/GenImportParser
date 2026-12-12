package com.genimport.parser

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class CatalogFilter {
    ALL,
    DISCOUNTS,
    IN_STOCK,
    NEW,
    ARCHIVE
}

/** Метка-бейдж в строке товара. Приоритет: архив, отсутствие, новинка, снижение цены. */
private enum class RowTag {
    NONE,
    ARCHIVED,
    OUT_OF_STOCK,
    NEW,
    PRICE_DROP
}

/** Что показать в бейдже строки: архив важнее наличия, наличие важнее новинки. */
private fun rowTagFor(product: Product, archiveMode: Boolean): RowTag = when {
    archiveMode -> RowTag.ARCHIVED
    !product.inStock -> RowTag.OUT_OF_STOCK
    product.isNew -> RowTag.NEW
    product.priceDropFlag -> RowTag.PRICE_DROP
    else -> RowTag.NONE
}

/** Параметры одной строки товара, чтобы не тянуть десяток аргументов в Composable. */
private class RowActions(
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
private enum class SortMode(val label: String) {
    DEFAULT("—"),
    DISCOUNT_DESC("% ↓"),
    DISCOUNT_ASC("% ↑"),
    PRICE_ASC("Цена ↑"),
    PRICE_DESC("Цена ↓")
}

private fun sortProducts(products: List<Product>, mode: SortMode): List<Product> = when (mode) {
    SortMode.DEFAULT -> products
    SortMode.DISCOUNT_DESC -> products.sortedByDescending { it.discountPercent }
    SortMode.DISCOUNT_ASC -> products.sortedBy { it.discountPercent }
    SortMode.PRICE_ASC -> products.sortedBy { it.currentPrice }
    SortMode.PRICE_DESC -> products.sortedByDescending { it.currentPrice }
}

/** Трёхпозиционный цикл кнопки `%`: выкл → % ↓ → % ↑ → выкл. */
private fun nextDiscountSort(current: SortMode): SortMode = when (current) {
    SortMode.DISCOUNT_DESC -> SortMode.DISCOUNT_ASC
    SortMode.DISCOUNT_ASC -> SortMode.DEFAULT
    else -> SortMode.DISCOUNT_DESC
}

/** Трёхпозиционный цикл кнопки «Цена»: выкл → Цена ↑ → Цена ↓ → выкл. */
private fun nextPriceSort(current: SortMode): SortMode = when (current) {
    SortMode.PRICE_ASC -> SortMode.PRICE_DESC
    SortMode.PRICE_DESC -> SortMode.DEFAULT
    else -> SortMode.PRICE_ASC
}

/** Подпись кнопки сортировки по скидке: «%», «% ↓» или «% ↑». */
private fun discountSortLabel(mode: SortMode): String = when (mode) {
    SortMode.DISCOUNT_DESC -> "% ↓"
    SortMode.DISCOUNT_ASC -> "% ↑"
    else -> "%"
}

/** Подпись кнопки сортировки по цене: «Цена», «Цена ↑» или «Цена ↓». */
private fun priceSortLabel(mode: SortMode): String = when (mode) {
    SortMode.PRICE_ASC -> "Цена ↑"
    SortMode.PRICE_DESC -> "Цена ↓"
    else -> "Цена"
}

/** Диапазон скидок подгруппы: от большей к меньшей через дефис. */
private fun discountRange(products: List<Product>): String {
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
private fun technicalRowCount(products: List<Product>): Int =
    products.groupBy { it.subGroupName.ifBlank { AutoCategorizer.GROUP_OTHER } }.size

/**
 * Короткая подпись группы для шкалы. У десяти встроенных групп подписи
 * закреплены вручную — шкала узкая (88.dp), длинные имена в веере не
 * помещаются; пользовательские группы дают первые восемь символов имени.
 */
private fun scrubberShortName(group: String): String = when (group) {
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
private fun formatSeenAt(timestamp: Long): String {
    if (timestamp <= 0L) return "—"
    return SimpleDateFormat("dd.MM HH:mm", Locale("ru", "RU")).format(Date(timestamp))
}

/** Ближайший LifecycleOwner вверх по цепочке ContextWrapper. */
private fun Context.findActivityLifecycleOwner(): LifecycleOwner? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is LifecycleOwner) return current
        current = current.baseContext
    }
    return current as? LifecycleOwner
}

/**
 * Горизонтальная маска плавного затухания правого края текста:
 * последние [fade] dp уходят в прозрачность без троеточия.
 */
@Composable
private fun FadingText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    fade: Dp = 18.dp
) {
    val fadePx = with(LocalDensity.current) { fade.toPx() }
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        maxLines = 1,
        overflow = TextOverflow.Clip,
        modifier = modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                val width = size.width.coerceAtLeast(1f)
                val solidStop = ((width - fadePx) / width).coerceIn(0f, 1f)
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Black,
                        solidStop to Color.Black,
                        1f to Color.Transparent
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
    )
}

/** Кнопка раскрытия полного текста: компактная стрелка с увеличенной зоной нажатия. */
@Composable
private fun ExpandArrow(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(28.dp)
            .height(40.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "→",
            color = ArenaDesign.TextMuted,
            fontSize = 14.sp,
            fontFamily = ArenaDesign.Mono
        )
    }
}

/**
 * Схематичная векторная урна: тонкая крышка с ручкой, трапеция корзины
 * и две вертикальные штрих-линии внутри. Без эмодзи и внешних ресурсов.
 */
@Composable
private fun TrashIcon(tint: Color = ArenaDesign.TextMuted) {
    Canvas(
        modifier = Modifier
            .width(14.dp)
            .height(14.dp)
    ) {
        val stroke = 1.3.dp.toPx()
        val w = size.width
        val h = size.height
        val strokeStyle = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Крышка.
        drawLine(
            color = tint,
            start = Offset(w * 0.12f, h * 0.24f),
            end = Offset(w * 0.88f, h * 0.24f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        // Ручка сверху.
        drawLine(
            color = tint,
            start = Offset(w * 0.38f, h * 0.24f),
            end = Offset(w * 0.38f, h * 0.12f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.62f, h * 0.24f),
            end = Offset(w * 0.62f, h * 0.12f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.38f, h * 0.12f),
            end = Offset(w * 0.62f, h * 0.12f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        // Трапеция корзины.
        val body = Path().apply {
            moveTo(w * 0.20f, h * 0.24f)
            lineTo(w * 0.28f, h * 0.92f)
            lineTo(w * 0.72f, h * 0.92f)
            lineTo(w * 0.80f, h * 0.24f)
        }
        drawPath(path = body, color = tint, style = strokeStyle)
        // Два вертикальных штриха внутри.
        drawLine(
            color = tint,
            start = Offset(w * 0.42f, h * 0.38f),
            end = Offset(w * 0.45f, h * 0.78f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.58f, h * 0.38f),
            end = Offset(w * 0.55f, h * 0.78f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

/**
 * Плоская плашка поверх строки: полный заголовок и описание без обрезки.
 * Фон непрозрачный (ArenaDesign.Surface), чтобы нижняя карточка не просвечивала.
 */
@Composable
private fun FullTextPlate(
    title: String,
    summary: String,
    meta: String,
    alpha: Float,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ArenaDesign.Shape)
            .background(ArenaDesign.Surface)
            .border(ArenaDesign.Hairline, ArenaDesign.Shape)
            .clickable(onClick = onDismiss)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = title,
            color = ArenaDesign.TextPrimary.copy(alpha = alpha),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
        if (summary.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = summary,
                color = ArenaDesign.TextMuted.copy(alpha = alpha),
                fontSize = 10.sp
            )
        }
        if (meta.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = meta,
                color = ArenaDesign.TextMuted.copy(alpha = alpha),
                fontSize = 9.sp,
                fontFamily = ArenaDesign.Mono
            )
        }
    }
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
private fun GenImportParserScreen(modifier: Modifier = Modifier) {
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

    fun applyStorage(block: () -> List<Product>) {
        scope.launch {
            products = withContext(Dispatchers.IO) { block() }
        }
    }

    /** Перечитывает дерево групп после любой операции над ним. */
    fun reloadTree() {
        scope.launch {
            groupTree = withContext(Dispatchers.IO) { CustomGroupTree.load(context) }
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
        block: () -> List<Product>?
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
                val result = ParserEngine.refreshCatalog(context) { }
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
    val dropCount = products.count { it.priceDropFlag }
    val inStockCount = products.count { it.inStock && !it.isArchived }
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
                        .padding(horizontal = 10.dp)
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
 * Каркас любого окна на экране: компактная плоская карточка ArenaDesign
 * в `androidx.compose.ui.window.Dialog` вместо системного AlertDialog.
 *
 * У системного диалога — огромная нижняя полоса кнопок и лишние отступы,
 * у нашего — строгая технологичная плашка: рамка 1.dp по цвету границы,
 * углы ArenaDesign.Shape без «двойного» скругления системной подложки
 * (она отключена через `usePlatformDefaultWidth = false`).
 */
@Composable
private fun ArenaDialogFrame(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        // Окно диалога отдаётся нам целиком: без системных полей ширины
        // и с собственной плоской карточкой ровно по центру экрана.
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                // Порядок важен: клип + заливка + рамка, затем внутренние поля.
                modifier = modifier
                    .fillMaxWidth()
                    .clip(ArenaDesign.Shape)
                    .background(ArenaDesign.Surface)
                    .border(BorderStroke(1.dp, ArenaDesign.Border), ArenaDesign.Shape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                content = content
            )
        }
    }
}

/**
 * Шапка окна: слева заголовок, справа квадратная кнопка `[ × ]` 28.dp.
 * Заменяет нижнюю полосу «Закрыть» — окно закрывается из любого места.
 */
@Composable
private fun ArenaDialogHeader(
    title: String,
    onClose: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = ArenaDesign.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            trailing()
            Spacer(Modifier.width(6.dp))
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(ArenaDesign.Shape)
                .border(BorderStroke(1.dp, ArenaDesign.Border), ArenaDesign.Shape)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "×",
                color = ArenaDesign.TextMuted,
                fontSize = 15.sp,
                fontFamily = ArenaDesign.Mono
            )
        }
    }
}

/**
 * Плоский диалог настроек на каркасе [ArenaDialogFrame]: компактная шапка
 * с крестиком вместо нижней полосы кнопок.
 *
 * Четыре блока в стиле ArenaDesign:
 *  1. «Обновления» — автопроверка APK и ручная кнопка «Проверить сейчас»;
 *  2. «Цветовая схема» — четыре плитки [AppThemeStyle.entries], выбор в один
 *     тап: плитка показывает свои настоящие цвета, рядом — текущая пометка;
 *  3. «Скроллер-карта» — сегментированный выбор [ScrubberStyle.entries]
 *     (каждый режим со своей подсказкой [ScrubberStyle.hint]), когда шкала
 *     видна, и тактильные переключатели вибро/звука;
 *  4. «Фон и экран» — Switch [AppSettings.particlesEnabled] и лоток
 *     «Стиль фона» [BackgroundStyle.entries] со скользящей плашкой:
 *     выбор применяется на лету, окно настроек остаётся открытым.
 *
 * Каждый элемент сразу пишет в [AppSettings]; диалог лишь отражает
 * состояние, поэтому все изменения видны без кнопки «Сохранить».
 */
@Composable
private fun SettingsDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    onCheckNow: () -> Unit
) {
    if (!visible) return
    ArenaDialogFrame(onDismiss = onDismiss) {
        ArenaDialogHeader(
            title = "Настройки",
            onClose = onDismiss,
            trailing = {
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    color = ArenaDesign.TextMuted,
                    fontSize = 9.sp,
                    fontFamily = ArenaDesign.Mono
                )
            }
        )
        Spacer(Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
        ) {
                Text(
                    text = "Версия ${BuildConfig.VERSION_NAME} · сборка #${BuildConfig.VERSION_CODE}",
                    color = ArenaDesign.TextMuted,
                    fontSize = 10.sp,
                    fontFamily = ArenaDesign.Mono
                )

                // --- 1. Обновления -----------------------------------------
                SettingsSection(title = "ОБНОВЛЕНИЯ") {
                    SettingsToggleRow(
                        title = "Проверять обновления APK",
                        subtitle = "при нажатии «Обновить»",
                        checked = AppSettings.otaEnabled,
                        onCheckedChange = { AppSettings.enableOta(it) }
                    )
                    SettingsActionRow(
                        title = "Проверить сейчас",
                        subtitle = "ручной поиск новой сборки на GitHub",
                        onClick = onCheckNow
                    )
                }

                // --- 2. Цветовая схема -------------------------------------
                SettingsSection(title = "ЦВЕТОВАЯ СХЕМА") {
                    ThemeSwatchGrid(
                        current = AppSettings.themeStyle,
                        onPick = { AppSettings.applyThemeStyle(it) }
                    )
                }

                // --- 3. Скроллер-карта -------------------------------------
                SettingsSection(title = "СКРОЛЛЕР-КАРТА") {
                    Text(
                        text = "Стиль",
                        color = ArenaDesign.TextMuted,
                        fontSize = 9.sp,
                        fontFamily = ArenaDesign.Mono
                    )
                    Spacer(Modifier.height(4.dp))
                    ScrubberStyleList(
                        current = AppSettings.scrubberStyle,
                        onPick = { AppSettings.applyScrubberStyle(it) }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Когда показывать шкалу",
                        color = ArenaDesign.TextMuted,
                        fontSize = 9.sp,
                        fontFamily = ArenaDesign.Mono
                    )
                    Spacer(Modifier.height(4.dp))
                    SegmentedRow(
                        options = ScrubberVisibility.entries.map { it.label },
                        selectedIndex = ScrubberVisibility.entries
                            .indexOf(AppSettings.scrubberVisibility),
                        onSelect = {
                            AppSettings.applyScrubberVisibility(ScrubberVisibility.entries[it])
                        }
                    )
                    Text(
                        text = AppSettings.scrubberVisibility.hint,
                        color = ArenaDesign.TextMuted,
                        fontSize = 8.sp,
                        fontFamily = ArenaDesign.Mono,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    SettingsToggleRow(
                        title = "Виброотклик скроллера",
                        subtitle = "лёгкий импульс на смене категории",
                        checked = AppSettings.hapticEnabled,
                        onCheckedChange = { AppSettings.enableHaptic(it) }
                    )
                    SettingsToggleRow(
                        title = "Звук щелчков скроллера",
                        subtitle = "тихий механический клац",
                        checked = AppSettings.soundEnabled,
                        onCheckedChange = { AppSettings.enableSound(it) }
                    )
                }

                // --- 4. Живой фон -------------------------------------------
                SettingsSection(title = "ФОН И ЭКРАН") {
                    SettingsToggleRow(
                        title = "Живой фон",
                        subtitle = "процедурный фон с наклоном и касаниями; выкл — статичная заливка",
                        checked = AppSettings.particlesEnabled,
                        onCheckedChange = { AppSettings.applyParticlesEnabled(it) }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Стиль фона",
                        color = ArenaDesign.TextMuted,
                        fontSize = 9.sp,
                        fontFamily = ArenaDesign.Mono
                    )
                    Spacer(Modifier.height(4.dp))
                    BackgroundStyleTray(
                        current = AppSettings.backgroundStyle,
                        onPick = { AppSettings.applyBackgroundStyle(it) }
                    )
                }
            }
        }
    }

/** Блок настроек: моноширинный заголовок с волосяной линией под ним. */
@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.padding(top = 9.dp)) {
        Text(
            text = title,
            color = ArenaDesign.Accent,
            fontSize = 9.sp,
            fontFamily = ArenaDesign.Mono,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp
        )
        Spacer(Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(ArenaDesign.Divider)
        )
        Spacer(Modifier.height(2.dp))
        content()
    }
}

/**
 * Плитка цвета темы: настоящие цвета палитры в миниатюре — фон, карточка,
 * акцентная полоска и две строки текста. Текущая тема помечена точкой
 * акцента и рамкой, выбор — один тап по всей плитке.
 */
@Composable
private fun ThemeSwatchGrid(
    current: AppThemeStyle,
    onPick: (AppThemeStyle) -> Unit
) {
    val entries = AppThemeStyle.entries
    // Две колонки по две плитки: ряды фиксированы, без вложенных скроллов.
    entries.chunked(2).forEach { rowEntries ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            rowEntries.forEach { style ->
                ThemeSwatch(
                    style = style,
                    active = style == current,
                    onPick = { onPick(style) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** Одна плитка-превью темы. */
@Composable
private fun ThemeSwatch(
    style: AppThemeStyle,
    active: Boolean,
    onPick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = ArenaDesign.paletteFor(style)
    Column(
        modifier = modifier
            .clip(ArenaDesign.Shape)
            .background(palette.background)
            .border(
                width = 1.dp,
                color = if (active) palette.accent else palette.border,
                shape = ArenaDesign.Shape
            )
            .clickable { onPick() }
            .padding(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.border, RoundedCornerShape(2.dp))
            )
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.accent)
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (active) "●" else "",
                color = palette.accent,
                fontSize = 8.sp,
                fontFamily = ArenaDesign.Mono
            )
        }
        Spacer(Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(palette.accent.copy(alpha = 0.85f))
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = style.label,
            color = palette.textPrimary,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "Arena · Tech-Minimalism",
            color = palette.textMuted,
            fontSize = 8.sp,
            fontFamily = ArenaDesign.Mono,
            maxLines = 1
        )
    }
}

/**
 * Список стилей скроллера: слева подпись режима («А · Метки», «Б · Радар»,
 * …), справа — подсказка [ScrubberStyle.hint]. Активная строка обведена
 * акцентом, выбор — один тап по всей строке.
 */
@Composable
private fun ScrubberStyleList(
    current: ScrubberStyle,
    onPick: (ScrubberStyle) -> Unit
) {
    ScrubberStyle.entries.forEach { style ->
        val active = style == current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 1.dp)
                .clip(ArenaDesign.Shape)
                .background(
                    if (active) ArenaDesign.Accent.copy(alpha = 0.08f)
                    else Color.Transparent
                )
                .border(
                    1.dp,
                    if (active) ArenaDesign.Accent.copy(alpha = 0.45f)
                    else ArenaDesign.Border.copy(alpha = 0.5f),
                    ArenaDesign.Shape
                )
                .clickable { onPick(style) }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = style.label,
                color = if (active) ArenaDesign.Accent else ArenaDesign.TextPrimary,
                fontSize = 11.sp,
                fontFamily = ArenaDesign.Mono,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.width(118.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = style.hint,
                color = ArenaDesign.TextMuted,
                fontSize = 9.sp,
                fontFamily = ArenaDesign.Mono,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/**
 * Утопленный лоток выбора стиля живого фона: `BackgroundStyle.entries`
 * строками по 42.dp — превью 36×24.dp, название и подсказка.
 *
 * Выбранную строку подсвечивает **плавающая плашка** с акцентной рамкой и
 * мягкой заливкой: она лежит поверх строк (а не внутри них), поэтому при
 * смене стиля кадр не мигает между двумя «активными» строками — плашка
 * просто скользит к новой позиции через `animateDpAsState` + `spring`.
 * Тап по строке пишет [AppSettings.applyBackgroundStyle] и ничего не
 * закрывает: окно остаётся открытым, а фон за его полупрозрачными
 * стенками перестраивается в реальном времени.
 */
@Composable
private fun BackgroundStyleTray(
    current: BackgroundStyle,
    onPick: (BackgroundStyle) -> Unit
) {
    val entries = BackgroundStyle.entries
    val rowHeight = 42.dp
    val selectedIndex = entries.indexOf(current).coerceAtLeast(0)
    // Пружина с демпфированием 0.78 и жёсткостью 420: плашка долетает
    // быстро, но без телепорта и без дрожи на финише.
    val offsetY by animateDpAsState(
        targetValue = rowHeight * selectedIndex,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "backgroundTrayIndicator"
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ArenaDesign.Shape)
            .background(ArenaDesign.Background)
            .border(BorderStroke(1.dp, ArenaDesign.Border), ArenaDesign.Shape)
            .padding(4.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Плавающая подложка: акцентная рамка + мягкая подсветка.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .offset(y = offsetY)
                    .clip(ArenaDesign.Shape)
                    .background(ArenaDesign.Accent.copy(alpha = 0.12f))
                    .border(
                        BorderStroke(1.dp, ArenaDesign.Accent.copy(alpha = 0.7f)),
                        ArenaDesign.Shape
                    )
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                entries.forEach { style ->
                    BackgroundStyleRow(
                        style = style,
                        active = style == current,
                        onPick = { onPick(style) }
                    )
                }
            }
        }
    }
}

/** Одна строка лотка: превью, название и подсказка. Высота строго 42.dp. */
@Composable
private fun BackgroundStyleRow(
    style: BackgroundStyle,
    active: Boolean,
    onPick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(ArenaDesign.Shape)
            .clickable(onClick = onPick)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BackgroundPreviewThumb(
            style = style,
            modifier = Modifier.size(width = 36.dp, height = 24.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = style.label,
                color = if (active) ArenaDesign.Accent else ArenaDesign.TextPrimary,
                fontSize = 11.sp,
                fontFamily = ArenaDesign.Mono,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = style.hint,
                color = ArenaDesign.TextMuted,
                fontSize = 8.sp,
                fontFamily = ArenaDesign.Mono,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (active) {
            // Точка-маркер справа: читается и на светлой, и на цветной палитре.
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(ArenaDesign.Accent)
            )
            Spacer(Modifier.width(6.dp))
        }
    }
}

/**
 * Сегментированный выбор из двух-трёх вариантов: та же геометрия рамок,
 * что у чипов каталога, поэтому он не выбивается из дизайна.
 */
@Composable
private fun SegmentedRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { index, label ->
            val active = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(ArenaDesign.Shape)
                    .background(
                        if (active) ArenaDesign.Accent.copy(alpha = 0.14f)
                        else Color.Transparent
                    )
                    .border(
                        1.dp,
                        if (active) ArenaDesign.Accent.copy(alpha = 0.6f) else ArenaDesign.Border,
                        ArenaDesign.Shape
                    )
                    .clickable { onSelect(index) }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (active) ArenaDesign.Accent else ArenaDesign.TextMuted,
                    fontSize = 10.sp,
                    fontFamily = ArenaDesign.Mono,
                    maxLines = 1
                )
            }
        }
    }
}

/** Строка-действие: название, подсказка и акцентная стрелка справа. */
@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ArenaDesign.Shape)
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = ArenaDesign.Accent,
                fontSize = 12.sp
            )
            Text(
                text = subtitle,
                color = ArenaDesign.TextMuted,
                fontSize = 9.sp,
                fontFamily = ArenaDesign.Mono,
                maxLines = 2
            )
        }
        Text(
            text = "→",
            color = ArenaDesign.Accent,
            fontSize = 13.sp,
            fontFamily = ArenaDesign.Mono
        )
    }
}

/** Строка переключателя: название, подсказка и Switch акцентного цвета. */
@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = ArenaDesign.TextPrimary,
                fontSize = 12.sp,
                maxLines = 2
            )
            Text(
                text = subtitle,
                color = ArenaDesign.TextMuted,
                fontSize = 9.sp,
                fontFamily = ArenaDesign.Mono,
                maxLines = 2
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ArenaDesign.Background,
                checkedTrackColor = ArenaDesign.Accent,
                uncheckedThumbColor = ArenaDesign.TextMuted,
                uncheckedTrackColor = ArenaDesign.Border,
                uncheckedBorderColor = ArenaDesign.Border
            )
        )
    }
}

/**
 * Диалог доступного обновления: номер сборки, заметки релиза без маркера
 * BUILD_CODE и три исхода. Во время скачивания «Обновить» превращается
 * в прогресс-бар 0f..1f, повторный тап заблокирован.
 */
@Composable
private fun OtaUpdateDialog(
    info: UpdateInfo,
    progress: Float,
    installing: Boolean,
    onUpdate: () -> Unit,
    onSnooze: () -> Unit,
    onDisable: () -> Unit,
    onDismiss: () -> Unit
) {
    ArenaDialogFrame(onDismiss = onDismiss) {
        ArenaDialogHeader(
            title = "Доступно обновление (сборка #${info.buildCode})",
            onClose = onDismiss
        )
        Spacer(Modifier.height(6.dp))
        val notes = info.releaseNotes
            .lineSequence()
            .filterNot { it.startsWith("BUILD_CODE:") }
            .joinToString("\n")
            .trim()
        Text(
            text = notes.ifBlank { "Прямая загрузка APK для Android 8.0+." },
            color = ArenaDesign.TextMuted,
            fontSize = 10.sp,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis
        )

        if (installing) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Загрузка ${(progress * 100).toInt()}%",
                color = ArenaDesign.Accent,
                fontSize = 10.sp,
                fontFamily = ArenaDesign.Mono
            )
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = progress,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = ArenaDesign.Accent,
                trackColor = ArenaDesign.Border
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            QuietChip(
                text = if (installing) "Загрузка…" else "Обновить",
                active = !installing,
                onClick = { if (!installing) onUpdate() }
            )
            QuietChip(
                text = "Отложить 24 ч",
                active = false,
                onClick = onSnooze
            )
            QuietChip(
                text = "Без обновлений",
                active = false,
                onClick = onDisable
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
            item(key = "single-$group|$subName|${singleItem.url}") {
                CompactProductRow(
                    product = singleItem,
                    archiveMode = archiveMode,
                    actions = rowActionsFor(singleItem, archiveMode, indent)
                )
            }
        } else {
            // Подгруппу раскрывает сама строка SubGroupRow через свой state-хуки,
            // поэтому здесь используется только компактная строка со счётчиком.
            item(key = "sub-$group|$subName") {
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

/**
 * Компактная строка технической подгруппы с локальным раскрытием:
 * своё состояние на каждый экземпляр, чтобы не держать ключи в экране.
 */
@Composable
private fun TechnicalSubGroupRow(
    name: String,
    products: List<Product>,
    indent: Dp,
    archiveMode: Boolean,
    rowActionsFor: (Product, Boolean, Dp) -> RowActions
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.padding(start = indent)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .height(40.dp)
                .arenaCard()
                .clickable { expanded = !expanded }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (expanded) "▼" else "▸",
                color = ArenaDesign.Accent,
                fontSize = 11.sp,
                fontFamily = ArenaDesign.Mono,
                modifier = Modifier.width(14.dp)
            )
            FadingText(
                text = name,
                color = ArenaDesign.TextPrimary,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "(${products.size})",
                color = ArenaDesign.TextMuted,
                fontSize = 9.sp,
                fontFamily = ArenaDesign.Mono
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = discountRange(products),
                color = if (discountRange(products) == "—") ArenaDesign.TextMuted else ArenaDesign.Danger,
                fontSize = 9.sp,
                fontFamily = ArenaDesign.Mono
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = formatPrice(products.maxOf { it.currentPrice }),
                color = ArenaDesign.Accent,
                fontSize = 10.sp,
                fontFamily = ArenaDesign.Mono,
                maxLines = 1
            )
        }
        if (expanded) {
            products.forEach { product ->
                CompactProductRow(
                    product = product,
                    archiveMode = archiveMode,
                    actions = rowActionsFor(product, archiveMode, indent + 12.dp)
                )
            }
        }
    }
}

/**
 * Заголовок пользовательской подкатегории 2-го уровня: «└ ▼ Энергия».
 * Скидка, количество и цена — те же, что у технической подгруппы,
 * поэтому строка читается как естественное продолжение дерева.
 */
@Composable
private fun SubCategoryHeader(
    name: String,
    count: Int,
    expanded: Boolean,
    discountRange: String,
    fullOpen: Boolean,
    onToggle: () -> Unit,
    onShowFull: () -> Unit,
    onDismissFull: () -> Unit
) {
    LaunchedEffect(fullOpen) {
        if (fullOpen) {
            delay(5000L)
            onDismissFull()
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .animateContentSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(ArenaDesign.Shape)
                .background(ArenaDesign.Accent.copy(alpha = 0.06f))
                .border(BorderStroke(1.dp, ArenaDesign.Accent.copy(alpha = 0.28f)), ArenaDesign.Shape)
                .clickable(onClick = onToggle)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "└",
                color = ArenaDesign.Accent.copy(alpha = 0.75f),
                fontSize = 11.sp,
                fontFamily = ArenaDesign.Mono,
                modifier = Modifier.width(12.dp)
            )
            Text(
                text = if (expanded) "▼" else "▸",
                color = ArenaDesign.Accent,
                fontSize = 10.sp,
                fontFamily = ArenaDesign.Mono,
                modifier = Modifier.width(12.dp)
            )
            FadingText(
                text = name,
                color = ArenaDesign.Accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "($count)",
                color = ArenaDesign.TextMuted,
                fontSize = 9.sp,
                fontFamily = ArenaDesign.Mono
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = discountRange,
                color = if (discountRange == "—") ArenaDesign.TextMuted else ArenaDesign.Danger,
                fontSize = 9.sp,
                fontFamily = ArenaDesign.Mono
            )
            ExpandArrow(onClick = onShowFull)
        }
        AnimatedVisibility(
            visible = fullOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart)
        ) {
            FullTextPlate(
                title = name,
                summary = "Подкатегория: $count поз. · скидка $discountRange",
                meta = "",
                alpha = 1f,
                onDismiss = onDismissFull
            )
        }
    }
}

/**
 * Диалог ручной смены категории: любые ветки «Группа -> Подгруппа»,
 * встроенные группы, сброс на «Авто» и быстрая кнопка «+ Новая группа».
 * Оформление в стиле ArenaDesign: непрозрачный фон, тонкая рамка, mono.
 */
@Composable
private fun GroupPickerDialog(
    product: Product?,
    tree: CustomGroupTree.Snapshot,
    onDismiss: () -> Unit,
    onPick: (Product, String?, String?) -> Unit,
    onCreateGroup: (String, String?) -> Unit
) {
    val current = product ?: return
    var newGroupMode by remember { mutableStateOf(false) }
    var newGroupName by remember { mutableStateOf("") }
    var newGroupParent by remember { mutableStateOf<String?>(null) }

    ArenaDialogFrame(onDismiss = onDismiss) {
        ArenaDialogHeader(
            title = "Категория: ${current.subGroupName}",
            onClose = onDismiss
        )
        Spacer(Modifier.height(4.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp)
                .verticalScroll(rememberScrollState())
        ) {
                // Пользовательские ветки «Группа -> Подгруппа».
                tree.groups.forEach { node ->
                    val isCurrentGroup = node.name.equals(current.customGroup.orEmpty(), true)
                    Text(
                        text = node.name,
                        color = if (isCurrentGroup && current.customSubCategory == null) {
                            ArenaDesign.Accent
                        } else {
                            ArenaDesign.TextPrimary
                        },
                        fontSize = 12.sp,
                        fontFamily = ArenaDesign.Mono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ArenaDesign.Shape)
                            .clickable { onPick(current, node.name, null) }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                    node.children.forEach { child ->
                        val childActive = isCurrentGroup &&
                            child.equals(current.customSubCategory.orEmpty(), true)
                        Text(
                            text = "└ $child",
                            color = if (childActive) ArenaDesign.Accent else ArenaDesign.TextMuted,
                            fontSize = 11.sp,
                            fontFamily = ArenaDesign.Mono,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ArenaDesign.Shape)
                                .clickable { onPick(current, node.name, child) }
                                .padding(start = 18.dp, end = 8.dp, top = 7.dp, bottom = 7.dp)
                        )
                    }
                }

                if (tree.groups.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                }

                // Встроенные группы автокаталогизатора.
                AutoCategorizer.ALL_GROUPS.forEach { group ->
                    val active = current.customGroup == null && group == current.groupName
                    Text(
                        text = group,
                        color = if (active) ArenaDesign.Accent else ArenaDesign.TextPrimary,
                        fontSize = 12.sp,
                        fontFamily = ArenaDesign.Mono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ArenaDesign.Shape)
                            .clickable { onPick(current, group, null) }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                }

                Spacer(Modifier.height(6.dp))

                if (newGroupMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .border(BorderStroke(1.dp, ArenaDesign.Border), ArenaDesign.Shape)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicTextField(
                            value = newGroupName,
                            onValueChange = { newGroupName = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            textStyle = TextStyle(
                                fontSize = 12.sp,
                                color = ArenaDesign.TextPrimary,
                                fontFamily = ArenaDesign.Mono
                            ),
                            cursorBrush = SolidColor(ArenaDesign.Accent),
                            decorationBox = { inner ->
                                if (newGroupName.isEmpty()) {
                                    Text(
                                        text = "Название группы",
                                        color = ArenaDesign.TextMuted,
                                        fontSize = 11.sp,
                                        fontFamily = ArenaDesign.Mono
                                    )
                                }
                                inner()
                            }
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    // Родитель новой группы: верхний уровень или одна из групп.
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        QuietChip(
                            text = "Верхний уровень",
                            active = newGroupParent == null,
                            onClick = { newGroupParent = null }
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(tree.groups, key = { "parent-${it.name}" }) { node ->
                            QuietChip(
                                text = node.name,
                                active = newGroupParent == node.name,
                                onClick = { newGroupParent = node.name }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        QuietChip(
                            text = "Создать и переместить",
                            active = true,
                            onClick = {
                                val name = newGroupName.trim()
                                if (name.isNotEmpty()) {
                                    onCreateGroup(name, newGroupParent)
                                    onPick(current, newGroupParent ?: name, if (newGroupParent == null) null else name)
                                    newGroupName = ""
                                    newGroupMode = false
                                }
                            }
                        )
                        QuietChip(
                            text = "Отмена",
                            active = false,
                            onClick = {
                                newGroupMode = false
                                newGroupName = ""
                            }
                        )
                    }
                } else {
                    Text(
                        text = "+ Новая группа",
                        color = ArenaDesign.Accent,
                        fontSize = 11.sp,
                        fontFamily = ArenaDesign.Mono,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ArenaDesign.Shape)
                            .clickable { newGroupMode = true }
                            .padding(horizontal = 8.dp, vertical = 7.dp)
                    )
                }

                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Авто (сбросить ручную)",
                    color = ArenaDesign.Gold,
                    fontSize = 11.sp,
                    fontFamily = ArenaDesign.Mono,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ArenaDesign.Shape)
                        .clickable { onPick(current, null, null) }
                        .padding(horizontal = 8.dp, vertical = 7.dp)
                )
            }
        }
    }

/**
 * Менеджер групп: создание групп/подгрупп, просмотр дерева и встроенных
 * групп, удаление любого узла, массовые «Удалить все группы» и
 * «Сбросить все настройки» с подтверждением. Каждое действие пишется
 * в консоль событий через колбэки экрана.
 */
@Composable
private fun GroupManagerDialog(
    visible: Boolean,
    tree: CustomGroupTree.Snapshot,
    onDismiss: () -> Unit,
    onCreate: (String, String?) -> Unit,
    onDelete: (String, String?) -> Unit,
    onDeleteAll: () -> Unit,
    onResetAll: () -> Unit
) {
    if (!visible) return
    var name by remember { mutableStateOf("") }
    var parent by remember { mutableStateOf<String?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var confirmResetAll by remember { mutableStateOf(false) }

    ArenaDialogFrame(onDismiss = onDismiss) {
        ArenaDialogHeader(title = "Группы каталога", onClose = onDismiss)
        Spacer(Modifier.height(4.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 430.dp)
                .verticalScroll(rememberScrollState())
        ) {
                // ---------- Создание ----------
                Text(
                    text = "НОВАЯ ГРУППА / ПОДГРУППА",
                    color = ArenaDesign.TextMuted,
                    fontSize = 9.sp,
                    fontFamily = ArenaDesign.Mono
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .border(BorderStroke(1.dp, ArenaDesign.Border), ArenaDesign.Shape)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        textStyle = TextStyle(
                            fontSize = 12.sp,
                            color = ArenaDesign.TextPrimary,
                            fontFamily = ArenaDesign.Mono
                        ),
                        cursorBrush = SolidColor(ArenaDesign.Accent),
                        decorationBox = { inner ->
                            if (name.isEmpty()) {
                                Text(
                                    text = "Название",
                                    color = ArenaDesign.TextMuted,
                                    fontSize = 11.sp,
                                    fontFamily = ArenaDesign.Mono
                                )
                            }
                            inner()
                        }
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Родитель: ${parent ?: "Верхний уровень"}",
                    color = ArenaDesign.TextMuted,
                    fontSize = 10.sp,
                    fontFamily = ArenaDesign.Mono
                )
                Spacer(Modifier.height(3.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        QuietChip(
                            text = "Верхний уровень",
                            active = parent == null,
                            onClick = { parent = null }
                        )
                    }
                    items(tree.groups, key = { "mgr-parent-${it.name}" }) { node ->
                        QuietChip(
                            text = node.name,
                            active = parent == node.name,
                            onClick = { parent = node.name }
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                QuietChip(
                    text = "Создать",
                    active = true,
                    onClick = {
                        val clean = name.trim()
                        if (clean.isNotEmpty()) {
                            onCreate(clean, parent)
                            name = ""
                        }
                    }
                )

                Spacer(Modifier.height(10.dp))

                // ---------- Дерево ----------
                Text(
                    text = "ПОЛЬЗОВАТЕЛЬСКИЕ ГРУППЫ",
                    color = ArenaDesign.TextMuted,
                    fontSize = 9.sp,
                    fontFamily = ArenaDesign.Mono
                )
                Spacer(Modifier.height(3.dp))
                if (tree.groups.isEmpty()) {
                    Text(
                        text = "Пока пусто",
                        color = ArenaDesign.TextMuted,
                        fontSize = 11.sp,
                        fontFamily = ArenaDesign.Mono,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                tree.groups.forEach { node ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(30.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = node.name,
                            color = ArenaDesign.TextPrimary,
                            fontSize = 12.sp,
                            fontFamily = ArenaDesign.Mono,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "×",
                            color = ArenaDesign.Danger,
                            fontSize = 15.sp,
                            fontFamily = ArenaDesign.Mono,
                            modifier = Modifier
                                .clickable { onDelete(node.name, null) }
                                .padding(horizontal = 8.dp)
                        )
                    }
                    node.children.forEach { child ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "└ $child",
                                color = ArenaDesign.TextMuted,
                                fontSize = 11.sp,
                                fontFamily = ArenaDesign.Mono,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 14.dp)
                            )
                            Text(
                                text = "×",
                                color = ArenaDesign.Danger,
                                fontSize = 14.sp,
                                fontFamily = ArenaDesign.Mono,
                                modifier = Modifier
                                    .clickable { onDelete(node.name, child) }
                                    .padding(horizontal = 8.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = "ВСТРОЕННЫЕ ГРУППЫ",
                    color = ArenaDesign.TextMuted,
                    fontSize = 9.sp,
                    fontFamily = ArenaDesign.Mono
                )
                Spacer(Modifier.height(3.dp))
                AutoCategorizer.ALL_GROUPS.forEach { group ->
                    val hidden = tree.hiddenBuiltInGroups.any { it.equals(group, true) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = group,
                            color = if (hidden) ArenaDesign.TextMuted else ArenaDesign.TextPrimary,
                            fontSize = 11.sp,
                            fontFamily = ArenaDesign.Mono,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (hidden) "скрыта" else "×",
                            color = if (hidden) ArenaDesign.TextMuted else ArenaDesign.Danger,
                            fontSize = if (hidden) 9.sp else 14.sp,
                            fontFamily = ArenaDesign.Mono,
                            modifier = if (hidden) {
                                Modifier.padding(horizontal = 8.dp)
                            } else {
                                Modifier
                                    .clickable { onDelete(group, null) }
                                    .padding(horizontal = 8.dp)
                            }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // ---------- Массовые действия с подтверждением ----------
                if (confirmDeleteAll) {
                    Text(
                        text = "Удалить все пользовательские группы? Товары вернутся в автоматические группы.",
                        color = ArenaDesign.Danger,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        QuietChip(
                            text = "Да, удалить",
                            active = true,
                            onClick = {
                                onDeleteAll()
                                confirmDeleteAll = false
                            }
                        )
                        QuietChip(
                            text = "Отмена",
                            active = false,
                            onClick = { confirmDeleteAll = false }
                        )
                    }
                } else if (confirmResetAll) {
                    Text(
                        text = "Сбросить ВСЁ: группы, архив, избранное, ручные категории?",
                        color = ArenaDesign.Gold,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        QuietChip(
                            text = "Да, сбросить",
                            active = true,
                            onClick = {
                                onResetAll()
                                confirmResetAll = false
                            }
                        )
                        QuietChip(
                            text = "Отмена",
                            active = false,
                            onClick = { confirmResetAll = false }
                        )
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        QuietChip(
                            text = "Удалить все группы",
                            active = false,
                            onClick = { confirmDeleteAll = true }
                        )
                        QuietChip(
                            text = "Сбросить все настройки",
                            active = false,
                            onClick = { confirmResetAll = true }
                        )
                    }
                }
        }
    }
}

@Composable
private fun HeaderStat(label: String, value: Int, valueColor: Color = ArenaDesign.Accent) {
    Column(horizontalAlignment = Alignment.End) {
        Text(
            text = label.uppercase(Locale.ROOT),
            color = ArenaDesign.TextMuted,
            fontSize = 8.sp
        )
        Text(
            text = value.toString(),
            color = valueColor,
            fontSize = 12.sp,
            fontFamily = ArenaDesign.Mono
        )
    }
}

/**
 * Компактная кнопка-фильтр каталога: «Все», «%», «NEW», «Архив».
 *
 * Своя рамка вместо Material `FilterChip`: тот подмешивает в активное
 * состояние `secondaryContainer` из M3, и по экрану расползался
 * розово-лиловый оттенок. Здесь только цвета ArenaDesign — акцентная
 * рамка и лёгкая акцентная подложка у выбранного, тихий контур у прочих.
 */
@Composable
private fun CompactChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    mono: Boolean = false
) {
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(ArenaDesign.Shape)
            .background(
                if (selected) ArenaDesign.Accent.copy(alpha = 0.16f)
                else ArenaDesign.SurfaceTranslucent
            )
            .border(
                BorderStroke(
                    1.dp,
                    if (selected) ArenaDesign.Accent else ArenaDesign.Border
                ),
                ArenaDesign.Shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) ArenaDesign.Accent else ArenaDesign.TextPrimary,
            fontSize = 11.sp,
            fontFamily = if (mono) ArenaDesign.Mono else FontFamily.Default,
            maxLines = 1
        )
    }
}

/**
 * Приглушённая компактная кнопка второй строки: высота 26.dp, шрифт 10.sp,
 * тихий контур и фон. Подсвечивается только в активном состоянии сортировки.
 */
@Composable
private fun QuietChip(text: String, active: Boolean, onClick: () -> Unit) {
    val contentColor = if (active) ArenaDesign.Accent else ArenaDesign.TextMuted
    val borderColor = if (active) ArenaDesign.Accent.copy(alpha = 0.55f) else ArenaDesign.Border
    val background = if (active) ArenaDesign.Accent.copy(alpha = 0.10f) else ArenaDesign.SurfaceTranslucent
    Box(
        modifier = Modifier
            .height(26.dp)
            .clip(ArenaDesign.Shape)
            .background(background)
            .border(BorderStroke(1.dp, borderColor), ArenaDesign.Shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = contentColor,
            fontSize = 10.sp,
            fontFamily = ArenaDesign.Mono,
            maxLines = 1
        )
    }
}

@Composable
private fun DiscountBadge(percent: Int) {
    if (percent <= 0) return
    Text(
        text = "-$percent%",
        color = ArenaDesign.Danger,
        fontSize = 10.sp,
        fontFamily = ArenaDesign.Mono,
        modifier = Modifier
            .background(ArenaDesign.Danger.copy(alpha = 0.12f), ArenaDesign.Shape)
            .padding(horizontal = 3.dp, vertical = 1.dp)
    )
    Spacer(Modifier.width(4.dp))
}

@Composable
private fun GroupHeader(
    title: String,
    positionCount: Int,
    subGroupCount: Int,
    collapsed: Boolean,
    archiveMode: Boolean,
    onToggle: () -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .height(34.dp)
            .clip(ArenaDesign.Shape)
            // Фон заголовка — акцентная подложка текущей темы, не фиксированный
            // синий: при смене палитры заголовок перекрашивается вместе со всем.
            .background(ArenaDesign.palette.accentContainer)
            .border(
                BorderStroke(1.dp, ArenaDesign.Accent.copy(alpha = 0.35f)),
                ArenaDesign.Shape
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Маркер-полоса слева: заголовки верхнего уровня читаются как якоря.
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(18.dp)
                .background(ArenaDesign.Accent, ArenaDesign.Shape)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (collapsed) "▸" else "▼",
            color = ArenaDesign.Accent,
            fontSize = 12.sp,
            fontFamily = ArenaDesign.Mono,
            modifier = Modifier.width(16.dp)
        )
        Text(
            text = title,
            color = ArenaDesign.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "$positionCount поз. / $subGroupCount подгр.",
            color = ArenaDesign.TextMuted,
            fontSize = 9.sp,
            fontFamily = ArenaDesign.Mono
        )
        Spacer(Modifier.width(8.dp))
        if (archiveMode) {
            Text(
                text = "Восстановить",
                color = ArenaDesign.Success,
                fontSize = 9.sp,
                fontFamily = ArenaDesign.Mono,
                modifier = Modifier.clickable(onClick = onRestore)
            )
        } else {
            Text(
                text = "▣",
                color = ArenaDesign.TextMuted,
                fontSize = 14.sp,
                modifier = Modifier.clickable(onClick = onArchive)
            )
        }
    }
}

@Composable
private fun SubGroupRow(
    name: String,
    count: Int,
    expanded: Boolean,
    discountRange: String,
    maxPrice: String,
    fullOpen: Boolean,
    archiveMode: Boolean,
    newMode: Boolean,
    onToggle: () -> Unit,
    onShowFull: () -> Unit,
    onDismissFull: () -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit,
    onDismissNew: () -> Unit
) {
    LaunchedEffect(fullOpen) {
        if (fullOpen) {
            delay(5000L)
            onDismissFull()
        }
    }
    val cardShape = ArenaDesign.Shape
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .animateContentSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .arenaCard()
                .clickable(onClick = onToggle)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (expanded) "▼" else "▸",
                color = ArenaDesign.Accent,
                fontSize = 12.sp,
                fontFamily = ArenaDesign.Mono,
                modifier = Modifier.width(16.dp)
            )
            FadingText(
                text = name,
                color = ArenaDesign.TextPrimary,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "($count)",
                color = ArenaDesign.TextMuted,
                fontSize = 10.sp,
                fontFamily = ArenaDesign.Mono
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = discountRange,
                color = if (discountRange == "—") ArenaDesign.TextMuted else ArenaDesign.Danger,
                fontSize = 10.sp,
                fontFamily = ArenaDesign.Mono
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = maxPrice,
                color = ArenaDesign.Accent,
                fontSize = 11.sp,
                fontFamily = ArenaDesign.Mono,
                maxLines = 1
            )
            ExpandArrow(onClick = onShowFull)
            if (archiveMode) {
                Text(
                    text = "Восстановить",
                    color = ArenaDesign.Success,
                    fontSize = 9.sp,
                    fontFamily = ArenaDesign.Mono,
                    modifier = Modifier.clickable(onClick = onRestore)
                )
            } else if (newMode) {
                Box(
                    modifier = Modifier
                        .width(26.dp)
                        .height(30.dp)
                        .clickable(onClick = onDismissNew),
                    contentAlignment = Alignment.Center
                ) {
                    TrashIcon()
                }
            } else {
                Box(
                    modifier = Modifier
                        .width(26.dp)
                        .height(30.dp)
                        .clickable(onClick = onArchive),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "▣",
                        color = ArenaDesign.TextMuted,
                        fontSize = 14.sp,
                        fontFamily = ArenaDesign.Mono
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = fullOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart)
        ) {
            FullTextPlate(
                title = name,
                summary = "Подгруппа: $count поз. · скидка $discountRange · максимум $maxPrice",
                meta = if (archiveMode) "В архиве" else "",
                alpha = 1f,
                onDismiss = onDismissFull
            )
        }
    }
    Spacer(Modifier.height(0.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactProductRow(product: Product, archiveMode: Boolean, actions: RowActions) {
    // Отсутствующий товар остаётся в списке, но строка приглушается.
    val contentAlpha = if (product.inStock) 1f else 0.48f
    val metaLine = when {
        actions.newMode -> "Найдено: ${formatSeenAt(product.firstSeenAt)}"
        actions.tag == RowTag.PRICE_DROP -> "Цена снизилась"
        else -> ""
    }

    LaunchedEffect(actions.fullOpen) {
        if (actions.fullOpen) {
            delay(5000L)
            actions.onDismissFull()
        }
    }

    Box(
        modifier = Modifier
            .padding(start = actions.indent)
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .animateContentSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .arenaCard()
                .combinedClickable(
                    onClick = { actions.onTap(product) },
                    onLongClick = { actions.onSelectGroup(product) }
                )
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (product.isFavorite) "★" else "☆",
                color = if (product.isFavorite) ArenaDesign.Gold
                else ArenaDesign.TextMuted.copy(alpha = contentAlpha),
                fontSize = 14.sp,
                modifier = Modifier
                    .alpha(contentAlpha)
                    .clickable { actions.onFavorite(product) }
                    .padding(end = 6.dp)
            )
            // Метка «новинка»/«снижение цены» — перед названием, чтобы не съедать заголовок.
            if (actions.tag == RowTag.NEW) {
                CompactTag(
                    text = "NEW",
                    color = ArenaDesign.Success,
                    onClick = { actions.onLongPress(product) }
                )
            } else if (actions.tag == RowTag.PRICE_DROP) {
                CompactTag(
                    text = "↓ ЦЕНА",
                    color = ArenaDesign.Danger,
                    onClick = { actions.onLongPress(product) }
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                FadingText(
                    text = product.title,
                    color = ArenaDesign.TextPrimary.copy(alpha = contentAlpha),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                if (product.aliasesAndSummary.isNotBlank()) {
                    FadingText(
                        text = product.aliasesAndSummary,
                        color = ArenaDesign.TextMuted.copy(alpha = contentAlpha),
                        fontSize = 10.sp
                    )
                }
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        color = ArenaDesign.TextMuted.copy(alpha = contentAlpha),
                        fontSize = 9.sp,
                        fontFamily = ArenaDesign.Mono,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                }
            }
            ExpandArrow(onClick = { actions.onShowFull(product) })
            DiscountBadge(product.discountPercent)
            // Метка статуса — рядом с ценой: архив, «нет в наличии», иначе ничего.
            if (actions.tag == RowTag.ARCHIVED) {
                CompactTag(
                    text = "В АРХИВЕ",
                    color = ArenaDesign.TextMuted,
                    onClick = { actions.onRestore(product) }
                )
            } else if (actions.tag == RowTag.OUT_OF_STOCK) {
                CompactTag(
                    text = "НЕТ В НАЛИЧИИ",
                    color = ArenaDesign.TextMuted,
                    onClick = { actions.onLongPress(product) }
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = formatPrice(product.currentPrice),
                color = ArenaDesign.Accent.copy(alpha = contentAlpha),
                fontSize = 11.sp,
                fontFamily = ArenaDesign.Mono,
                maxLines = 1
            )
            Spacer(Modifier.width(6.dp))
            when {
                actions.newMode -> Box(
                    modifier = Modifier
                        .width(26.dp)
                        .height(30.dp)
                        .clickable { actions.onDismissNew(product) },
                    contentAlignment = Alignment.Center
                ) {
                    TrashIcon()
                }
                archiveMode -> Text(
                    text = "Восстановить",
                    color = ArenaDesign.Success,
                    fontSize = 9.sp,
                    fontFamily = ArenaDesign.Mono,
                    modifier = Modifier.clickable { actions.onRestore(product) }
                )
                else -> Box(
                    modifier = Modifier
                        .width(26.dp)
                        .height(30.dp)
                        .clickable { actions.onArchive(product) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "▣",
                        color = ArenaDesign.TextMuted,
                        fontSize = 14.sp,
                        fontFamily = ArenaDesign.Mono
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = actions.fullOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart)
        ) {
            FullTextPlate(
                title = product.title,
                summary = product.aliasesAndSummary,
                meta = listOfNotNull(
                    if (actions.newMode) "Найдено: ${formatSeenAt(product.firstSeenAt)}" else null,
                    if (!product.inStock) "Нет в наличии" else null,
                    if (product.isArchived) "В архиве" else null,
                    "Цена: ${formatPrice(product.currentPrice)}"
                ).joinToString(separator = " · "),
                alpha = contentAlpha,
                onDismiss = actions.onDismissFull
            )
        }
    }
}

/** Компактный бейдж-метка в строке товара; нажатие — быстрое действие. */
@Composable
private fun CompactTag(text: String, color: Color, onClick: () -> Unit) {
    Text(
        text = text,
        color = color,
        fontSize = 9.sp,
        fontFamily = ArenaDesign.Mono,
        maxLines = 1,
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(color.copy(alpha = 0.14f), ArenaDesign.Shape)
            .padding(horizontal = 4.dp, vertical = 1.dp)
    )
    Spacer(Modifier.width(4.dp))
}

/** Открытие карточки товара на сайте. */
private fun openUrl(context: Context, url: String) {
    if (url.isBlank()) return
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show()
    }
}

/**
 * Экспорт CSV в Downloads. API 29+ — MediaStore.Downloads с IS_PENDING;
 * API 26–28 — попытка MediaStore.Files и безопасный откат на каталог приложения.
 * Возвращает имя файла, чтобы экран записал событие в консоль, или null при ошибке.
 */
private fun exportCatalogCsv(context: Context, products: List<Product>): String? {
    val content = "\uFEFF" + buildCsv(products)
    val fileName = "genimport_catalog_" +
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()) + ".csv"
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore не вернул Uri")
            resolver.openOutputStream(uri)?.use { stream ->
                stream.write(content.toByteArray(Charsets.UTF_8))
            } ?: throw IllegalStateException("Не удалось открыть поток записи")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            Toast.makeText(context, "CSV сохранён: $fileName", Toast.LENGTH_LONG).show()
            return fileName
        } else {
            val directory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: context.filesDir
            val file = File(directory, fileName)
            file.writeText(content, Charsets.UTF_8)
            val values = ContentValues().apply {
                put(MediaStore.Files.FileColumns.DISPLAY_NAME, fileName)
                put(MediaStore.Files.FileColumns.MIME_TYPE, "text/csv")
                put(MediaStore.Files.FileColumns.DATA, file.absolutePath)
            }
            try {
                context.contentResolver.insert(MediaStore.Files.getContentUri("external"), values)
            } catch (ignored: Exception) {
            }
            Toast.makeText(context, "CSV сохранён: ${file.absolutePath}", Toast.LENGTH_LONG).show()
            return fileName
        }
    } catch (e: Exception) {
        Toast.makeText(context, "Ошибка экспорта: ${e.message.orEmpty()}", Toast.LENGTH_LONG).show()
        return null
    }
}
