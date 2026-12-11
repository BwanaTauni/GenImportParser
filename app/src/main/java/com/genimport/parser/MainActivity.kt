package com.genimport.parser

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class CatalogFilter {
    ALL,
    DISCOUNTS,
    PRICE_DROPS,
    ARCHIVE
}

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

    var products by remember { mutableStateOf(emptyList<Product>()) }
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(CatalogFilter.ALL) }
    var sortMode by remember { mutableStateOf(SortMode.DISCOUNT_DESC) }
    var collapsedGroups by remember { mutableStateOf(emptySet<String>()) }
    var expandedSubGroups by remember { mutableStateOf(emptySet<String>()) }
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

    val query = searchQuery.trim()
    val base = when (filter) {
        CatalogFilter.ARCHIVE -> products.filter { it.isArchived }
        else -> {
            val active = products.filter { !it.isArchived }
            when (filter) {
                CatalogFilter.DISCOUNTS -> active.filter { it.hasDiscount }
                CatalogFilter.PRICE_DROPS -> active.filter { it.priceDropFlag }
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

    LazyColumn(
        modifier = modifier,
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HeaderStat("Всего", products.size)
                    HeaderStat("Скидки", discountCount)
                    HeaderStat("Снижения", dropCount)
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
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .height(46.dp),
                singleLine = true,
                shape = ArenaDesign.Shape,
                textStyle = TextStyle(
                    fontSize = 13.sp,
                    color = ArenaDesign.TextPrimary
                ),
                placeholder = {
                    Text(
                        text = "Поиск: название, группа, подгруппа",
                        fontSize = 12.sp,
                        color = ArenaDesign.TextMuted
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        Text(
                            text = "×",
                            color = ArenaDesign.TextMuted,
                            fontSize = 16.sp,
                            modifier = Modifier
                                .clickable { searchQuery = "" }
                                .padding(horizontal = 6.dp)
                        )
                    }
                }
            )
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
                        text = "Снижение цен",
                        selected = filter == CatalogFilter.PRICE_DROPS,
                        onClick = { filter = CatalogFilter.PRICE_DROPS }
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
                    onOpen = { openUrl(context, it.url) },
                    onToggleFavorite = { item ->
                        applyStorage { CatalogStorage.toggleFavorite(context, item.url) }
                    },
                    onArchive = { item ->
                        applyStorage { CatalogStorage.setArchived(context, item.url, true) }
                    },
                    onRestore = { }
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

                    if (sortedSub.size == 1) {
                        item(key = "single-$subKey") {
                            CompactProductRow(
                                product = sortedSub.first(),
                                archiveMode = archiveMode,
                                onOpen = { openUrl(context, it.url) },
                                onToggleFavorite = { item ->
                                    applyStorage { CatalogStorage.toggleFavorite(context, item.url) }
                                },
                                onArchive = { item ->
                                    applyStorage { CatalogStorage.setArchived(context, item.url, true) }
                                },
                                onRestore = { item ->
                                    applyStorage { CatalogStorage.setArchived(context, item.url, false) }
                                }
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
                                onToggle = {
                                    expandedSubGroups = if (expanded) {
                                        expandedSubGroups - subKey
                                    } else {
                                        expandedSubGroups + subKey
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
                                    indent = 18.dp,
                                    onOpen = { openUrl(context, it.url) },
                                    onToggleFavorite = { item ->
                                        applyStorage { CatalogStorage.toggleFavorite(context, item.url) }
                                    },
                                    onArchive = { item ->
                                        applyStorage { CatalogStorage.setArchived(context, item.url, true) }
                                    },
                                    onRestore = { item ->
                                        applyStorage { CatalogStorage.setArchived(context, item.url, false) }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderStat(label: String, value: Int) {
    Column(horizontalAlignment = Alignment.End) {
        Text(
            text = label.uppercase(Locale.ROOT),
            color = ArenaDesign.TextMuted,
            fontSize = 8.sp
        )
        Text(
            text = value.toString(),
            color = ArenaDesign.Accent,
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
private fun NewBadge() {
    Text(
        text = "NEW",
        color = ArenaDesign.Success,
        fontSize = 9.sp,
        fontFamily = ArenaDesign.Mono,
        modifier = Modifier
            .background(ArenaDesign.Success.copy(alpha = 0.14f), ArenaDesign.Shape)
            .padding(horizontal = 3.dp, vertical = 1.dp)
    )
    Spacer(Modifier.width(4.dp))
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
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .height(46.dp)
            .arenaCard()
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (expanded) "▼" else "▸",
            color = ArenaDesign.Accent,
            fontSize = 12.sp,
            fontFamily = ArenaDesign.Mono,
            modifier = Modifier.width(16.dp)
        )
        Text(
            text = name,
            color = ArenaDesign.TextPrimary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
    }
}

@Composable
private fun CompactProductRow(
    product: Product,
    archiveMode: Boolean,
    indent: Dp = 0.dp,
    onOpen: (Product) -> Unit,
    onToggleFavorite: (Product) -> Unit,
    onArchive: (Product) -> Unit,
    onRestore: (Product) -> Unit
) {
    Row(
        modifier = Modifier
            .padding(start = indent)
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .height(46.dp)
            .arenaCard()
            .clickable { onOpen(product) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (product.isFavorite) "★" else "☆",
            color = if (product.isFavorite) ArenaDesign.Gold else ArenaDesign.TextMuted,
            fontSize = 14.sp,
            modifier = Modifier
                .clickable { onToggleFavorite(product) }
                .padding(end = 6.dp)
        )
        Text(
            text = product.title,
            color = ArenaDesign.TextPrimary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (product.priceDropFlag) NewBadge()
        DiscountBadge(product.discountPercent)
        Spacer(Modifier.width(6.dp))
        Text(
            text = formatPrice(product.currentPrice),
            color = ArenaDesign.Accent,
            fontSize = 11.sp,
            fontFamily = ArenaDesign.Mono,
            maxLines = 1
        )
        Spacer(Modifier.width(6.dp))
        if (archiveMode) {
            Text(
                text = "Восстановить",
                color = ArenaDesign.Success,
                fontSize = 9.sp,
                fontFamily = ArenaDesign.Mono,
                modifier = Modifier.clickable { onRestore(product) }
            )
        } else {
            Text(
                text = "[×]",
                color = ArenaDesign.TextMuted,
                fontSize = 11.sp,
                fontFamily = ArenaDesign.Mono,
                modifier = Modifier.clickable { onArchive(product) }
            )
        }
    }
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
