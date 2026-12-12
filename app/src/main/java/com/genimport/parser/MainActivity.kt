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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
        setContent {
            MaterialTheme(
                colorScheme = ArenaDarkColors.copy(
                    secondaryContainer = ArenaDesign.Accent.copy(alpha = 0.16f),
                    onSecondaryContainer = ArenaDesign.Accent,
                    surface = ArenaDesign.Surface,
                    surfaceVariant = ArenaDesign.Surface,
                    outline = ArenaDesign.Border
                )
            ) {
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

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { CatalogStorage.load(context) }
        products = loaded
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
            val previousUrls = products.map { it.url }.toSet()
            try {
                val result = ParserEngine.refreshCatalog(context) { }
                products = result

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
    val groupOrder = AutoCategorizer.ALL_GROUPS +
        grouped.keys.filterNot { it in AutoCategorizer.ALL_GROUPS }.sorted()
    val visibleGroupNames = groupOrder.filter { grouped[it].orEmpty().isNotEmpty() }
    val allSubKeys = grouped.flatMap { (group, list) ->
        list.groupBy { it.subGroupName.ifBlank { AutoCategorizer.GROUP_OTHER } }
            .filter { it.value.size > 1 }
            .map { "$group|${it.key}" }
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
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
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
                        text = "GENIMPORT // CATALOG",
                        color = ArenaDesign.Accent,
                        fontSize = 11.sp,
                        fontFamily = ArenaDesign.Mono,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Всего: ${products.size} · Скидки: $discountCount · Новые: $newCount",
                        color = ArenaDesign.TextMuted,
                        fontSize = 8.5.sp,
                        fontFamily = ArenaDesign.Mono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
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
                            .width(84.dp)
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

            groupOrder.forEach { group ->
                val groupProducts = grouped[group].orEmpty()
                if (groupProducts.isEmpty()) return@forEach

                val subGroups = groupProducts.groupBy {
                    it.subGroupName.ifBlank { AutoCategorizer.GROUP_OTHER }
                }
                val collapsed = group in collapsedGroups
                val archiveMode = filter == CatalogFilter.ARCHIVE

                item(key = "group-$group") {
                    GroupHeader(
                        title = group,
                        positionCount = groupProducts.size,
                        subGroupCount = subGroups.size,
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
                    subGroups.forEach { (subName, subProducts) ->
                        val sortedSub = sortProducts(subProducts, sortMode)
                        val subKey = "$group|$subName"
                        val subFullKey = "sub|$subKey"

                        if (sortedSub.size == 1) {
                            val singleItem = sortedSub.first()
                            item(key = "single-$subKey") {
                                CompactProductRow(
                                    product = singleItem,
                                    archiveMode = archiveMode,
                                    actions = rowActionsFor(singleItem, archiveMode)
                                )
                            }
                        } else {
                            val expanded = subKey in expandedSubGroups
                            item(key = "sub-$subKey") {
                                SubGroupRow(
                                    name = subName,
                                    count = sortedSub.size,
                                    expanded = expanded,
                                    discountRange = discountRange(sortedSub),
                                    maxPrice = formatPrice(sortedSub.maxOf { it.currentPrice }),
                                    fullOpen = fullKey == subFullKey,
                                    archiveMode = archiveMode,
                                    newMode = filter == CatalogFilter.NEW,
                                    onToggle = {
                                        expandedSubGroups = if (expanded) {
                                            expandedSubGroups - subKey
                                        } else {
                                            expandedSubGroups + subKey
                                        }
                                    },
                                    onShowFull = { fullKey = subFullKey },
                                    onDismissFull = { fullKey = null },
                                    onArchive = {
                                        EventLog.log(
                                            LogKind.ARCHIVE,
                                            "[АРХИВ]",
                                            subName,
                                            "подгруппа (${sortedSub.size} поз.)"
                                        )
                                        applyStorage {
                                            CatalogStorage.setSubGroupArchived(context, group, subName, true)
                                        }
                                    },
                                    onRestore = {
                                        EventLog.log(
                                            LogKind.RESTORE,
                                            "[ВОССТ]",
                                            subName,
                                            "возвращено из архива"
                                        )
                                        applyStorage {
                                            CatalogStorage.setSubGroupArchived(context, group, subName, false)
                                        }
                                    },
                                    onDismissNew = {
                                        EventLog.log(
                                            LogKind.ARCHIVE,
                                            "[НОВИНКИ]",
                                            subName,
                                            "убрано из списка новых"
                                        )
                                        applyStorage {
                                            CatalogStorage.dismissSubGroupNew(context, group, subName)
                                        }
                                    }
                                )
                            }
                            if (expanded) {
                                items(
                                    items = sortedSub,
                                    key = { "nested-${it.url}-$subKey" }
                                ) { product ->
                                    CompactProductRow(
                                        product = product,
                                        archiveMode = archiveMode,
                                        actions = rowActionsFor(product, archiveMode, indent = 18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Компактный диалог ручной категории: открывается долгим нажатием на товар.
        GroupPickerDialog(
            product = groupDialogFor,
            onDismiss = { groupDialogFor = null },
            onPick = { item, group ->
                EventLog.log(
                    LogKind.MOVE,
                    "[КАТЕГ]",
                    item.subGroupName,
                    "-> " + (group ?: "Авто (сброс ручной)")
                )
                groupDialogFor = null
                applyStorage { CatalogStorage.setCustomGroup(context, item.url, group) }
            }
        )
    }
}

/**
 * Диалог ручной смены категории: все группы автокаталогизатора плюс
 * сброс на автоматическую раскладку. Оформление в стиле ArenaDesign:
 * непрозрачный фон, тонкая рамка, моноширинный шрифт.
 */
@Composable
private fun GroupPickerDialog(
    product: Product?,
    onDismiss: () -> Unit,
    onPick: (Product, String?) -> Unit
) {
    val current = product ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ArenaDesign.Surface,
        modifier = Modifier.border(ArenaDesign.Hairline, ArenaDesign.Shape),
        title = {
            Text(
                text = "Категория для: ${current.subGroupName}",
                color = ArenaDesign.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                AutoCategorizer.ALL_GROUPS.forEach { group ->
                    val active = group == current.groupName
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
                            .clickable { onPick(current, group) }
                            .padding(horizontal = 8.dp, vertical = 9.dp)
                    )
                }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = { onPick(current, null) }) {
                    Text(
                        text = "Авто (сбросить ручную)",
                        color = ArenaDesign.Gold,
                        fontSize = 12.sp,
                        fontFamily = ArenaDesign.Mono
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Отмена",
                    color = ArenaDesign.TextMuted,
                    fontSize = 12.sp,
                    fontFamily = ArenaDesign.Mono
                )
            }
        }
    )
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

@Composable
private fun CompactChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    mono: Boolean = false
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = text,
                fontSize = 11.sp,
                fontFamily = if (mono) ArenaDesign.Mono else FontFamily.Default,
                maxLines = 1
            )
        },
        shape = ArenaDesign.Shape,
        colors = FilterChipDefaults.filterChipColors(),
        modifier = Modifier.height(32.dp)
    )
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
            .arenaCard()
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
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
