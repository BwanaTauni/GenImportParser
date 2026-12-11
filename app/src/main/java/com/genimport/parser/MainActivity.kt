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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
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
    val onFavorite: (Product) -> Unit,
    val onArchive: (Product) -> Unit,
    val onRestore: (Product) -> Unit,
    val onDismissNew: (Product) -> Unit = onArchive
)

private enum class SortMode(val label: String) {
    DISCOUNT_DESC("Скидка % ↓"),
    PRICE_ASC("Цена ↑"),
    PRICE_DESC("Цена ↓"),
    TITLE("А-Я")
}

private fun sortProducts(products: List<Product>, mode: SortMode): List<Product> = when (mode) {
    SortMode.DISCOUNT_DESC -> products.sortedByDescending { it.discountPercent }
    SortMode.PRICE_ASC -> products.sortedBy { it.currentPrice }
    SortMode.PRICE_DESC -> products.sortedByDescending { it.currentPrice }
    SortMode.TITLE -> products.sortedBy { it.title.lowercase(Locale.ROOT) }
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
 * Плоская плашка поверх строки: полный заголовок и описание без обрезки.
 * Живёт в той же карточке, без теней и затемнения остального экрана.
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
            .arenaCard()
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
    var progress by remember { mutableStateOf(ParseProgress()) }
    var status by remember { mutableStateOf("База загружается…") }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { CatalogStorage.load(context) }
        products = loaded
        status = if (loaded.isEmpty()) {
            "База пуста — нажмите «Обновить»"
        } else {
            "Товаров в базе: ${loaded.size}"
        }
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

    fun refreshCatalog() {
        if (isRefreshing) return
        scope.launch {
            isRefreshing = true
            status = "Обновление каталога…"
            progress = ParseProgress(message = status)
            try {
                val result = ParserEngine.refreshCatalog(context) { state ->
                    scope.launch(Dispatchers.Main.immediate) { progress = state }
                }
                products = result
                status = progress.message.ifBlank { "Готово: товаров ${result.size}" }
            } catch (e: Exception) {
                status = "Ошибка обновления: ${e.message.orEmpty()}"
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
                        .arenaCard()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "GENIMPORT // CATALOG",
                        color = ArenaDesign.Accent,
                        fontSize = 12.sp,
                        fontFamily = ArenaDesign.Mono,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.weight(1f))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HeaderStat("Всего", products.size)
                        HeaderStat("Скидки", discountCount)
                        HeaderStat("Снижения", dropCount)
                        HeaderStat("В нал.", inStockCount, ArenaDesign.Success)
                        HeaderStat("Новые", newCount)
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
                            .width(84.dp)
                            .height(36.dp)
                            .arenaCard()
                            .clickable { exportCatalogCsv(context, products) },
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

            item(key = "status") {
                Text(
                    text = if (isRefreshing) {
                        progress.message.ifBlank { "Обновление…" }
                    } else {
                        status
                    },
                    color = ArenaDesign.TextMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp)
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
                            text = "Скидки",
                            selected = filter == CatalogFilter.DISCOUNTS,
                            onClick = { filter = CatalogFilter.DISCOUNTS }
                        )
                    }
                    item {
                        CompactChip(
                            text = "В наличии ($inStockCount)",
                            selected = filter == CatalogFilter.IN_STOCK,
                            onClick = { filter = CatalogFilter.IN_STOCK },
                            mono = true
                        )
                    }
                    item {
                        CompactChip(
                            text = "Новые ($newCount)",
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
                    item {
                        Text(
                            text = "СОРТ",
                            color = ArenaDesign.TextMuted,
                            fontSize = 9.sp,
                            fontFamily = ArenaDesign.Mono,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }
                    items(SortMode.values().toList()) { mode ->
                        CompactChip(
                            text = mode.label,
                            selected = sortMode == mode,
                            onClick = { sortMode = mode },
                            mono = true
                        )
                    }
                    item {
                        CompactChip(
                            text = "Свернуть все",
                            selected = false,
                            onClick = {
                                collapsedGroups = visibleGroupNames.toSet()
                                expandedSubGroups = emptySet()
                            }
                        )
                    }
                    item {
                        CompactChip(
                            text = "Развернуть все",
                            selected = false,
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
                        actions = RowActions(
                            tag = rowTagFor(product, false),
                            fullOpen = fullKey == product.url,
                            newMode = filter == CatalogFilter.NEW,
                            onTap = { openUrl(context, it.url) },
                            onShowFull = { item -> fullKey = item.url },
                            onDismissFull = { fullKey = null },
                            onLongPress = { item ->
                                applyStorage { CatalogStorage.dismissNew(context, item.url) }
                            },
                            onFavorite = { item ->
                                applyStorage { CatalogStorage.toggleFavorite(context, item.url) }
                            },
                            onArchive = { item ->
                                applyStorage { CatalogStorage.setArchived(context, item.url, true) }
                            },
                            onRestore = { },
                            onDismissNew = { item ->
                                applyStorage { CatalogStorage.dismissNew(context, item.url) }
                                status = "Убрано из «Новых»: ${item.subGroupName}"
                            }
                        )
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
                            applyStorage { CatalogStorage.setGroupArchived(context, group, true) }
                            status = "Группа «$group» отправлена в архив"
                        },
                        onRestore = {
                            applyStorage { CatalogStorage.setGroupArchived(context, group, false) }
                            status = "Группа «$group» восстановлена"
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
                                    actions = RowActions(
                                        tag = rowTagFor(singleItem, archiveMode),
                                        fullOpen = fullKey == singleItem.url,
                                        newMode = filter == CatalogFilter.NEW,
                                        onTap = { openUrl(context, it.url) },
                                        onShowFull = { item -> fullKey = item.url },
                                        onDismissFull = { fullKey = null },
                                        onLongPress = { item ->
                                            applyStorage { CatalogStorage.dismissNew(context, item.url) }
                                        },
                                        onFavorite = { item ->
                                            applyStorage { CatalogStorage.toggleFavorite(context, item.url) }
                                        },
                                        onArchive = { item ->
                                            applyStorage { CatalogStorage.setArchived(context, item.url, true) }
                                        },
                                        onRestore = { item ->
                                            applyStorage { CatalogStorage.setArchived(context, item.url, false) }
                                        },
                                        onDismissNew = { item ->
                                            applyStorage { CatalogStorage.dismissNew(context, item.url) }
                                            status = "Убрано из «Новых»: ${item.subGroupName}"
                                        }
                                    )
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
                                        applyStorage {
                                            CatalogStorage.setSubGroupArchived(context, group, subName, true)
                                        }
                                        status = "Подгруппа «$subName» отправлена в архив"
                                    },
                                    onRestore = {
                                        applyStorage {
                                            CatalogStorage.setSubGroupArchived(context, group, subName, false)
                                        }
                                        status = "Подгруппа «$subName» восстановлена"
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
                                        actions = RowActions(
                                            indent = 18.dp,
                                            tag = rowTagFor(product, archiveMode),
                                            fullOpen = fullKey == product.url,
                                            newMode = filter == CatalogFilter.NEW,
                                            onTap = { openUrl(context, it.url) },
                                            onShowFull = { item -> fullKey = item.url },
                                            onDismissFull = { fullKey = null },
                                            onLongPress = { item ->
                                                applyStorage { CatalogStorage.dismissNew(context, item.url) }
                                            },
                                            onFavorite = { item ->
                                                applyStorage { CatalogStorage.toggleFavorite(context, item.url) }
                                            },
                                            onArchive = { item ->
                                                applyStorage { CatalogStorage.setArchived(context, item.url, true) }
                                            },
                                            onRestore = { item ->
                                                applyStorage { CatalogStorage.setArchived(context, item.url, false) }
                                            },
                                            onDismissNew = { item ->
                                                applyStorage { CatalogStorage.dismissNew(context, item.url) }
                                                status = "Убрано из «Новых»: ${item.subGroupName}"
                                            }
                                        )
                                    )
                                }
                            }
                        }
                    }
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
    onToggle: () -> Unit,
    onShowFull: () -> Unit,
    onDismissFull: () -> Unit,
    onArchive: () -> Unit,
    onRestore: () -> Unit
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
                .clickable { actions.onTap(product) }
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
                    Text(
                        text = "🗑",
                        color = ArenaDesign.TextMuted,
                        fontSize = 13.sp
                    )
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
 */
private fun exportCatalogCsv(context: Context, products: List<Product>) {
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
        }
    } catch (e: Exception) {
        Toast.makeText(context, "Ошибка экспорта: ${e.message.orEmpty()}", Toast.LENGTH_LONG).show()
    }
}
