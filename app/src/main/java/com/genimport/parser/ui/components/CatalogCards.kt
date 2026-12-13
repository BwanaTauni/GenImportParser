package com.genimport.parser.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genimport.parser.RowActions
import com.genimport.parser.RowTag
import com.genimport.parser.core.model.Product
import com.genimport.parser.core.model.formatPrice
import com.genimport.parser.discountRange
import com.genimport.parser.formatSeenAt
import com.genimport.parser.ui.theme.ArenaDesign
import com.genimport.parser.ui.theme.ExpandArrow
import com.genimport.parser.ui.theme.FadingText
import com.genimport.parser.ui.theme.TrashIcon
import com.genimport.parser.ui.theme.arenaCard
import kotlinx.coroutines.delay

/**
 * Карточки каталога: заголовок группы, подзаголовок подгруппы, техническая
 * строка вещества и компактная строка товара.
 *
 * Компоненты получают всё через параметры и не читают глобальное состояние,
 * поэтому список не перерисовывается при не связанных с ним изменениях.
 */

@Composable
internal fun GroupHeader(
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

/**
 * Заголовок пользовательской подкатегории 2-го уровня: «└ ▼ Энергия».
 * Скидка, количество и цена — те же, что у технической подгруппы,
 * поэтому строка читается как естественное продолжение дерева.
 */
@Composable
internal fun SubCategoryHeader(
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
 * Компактная строка технической подгруппы с локальным раскрытием:
 * своё состояние на каждый экземпляр, чтобы не держать ключи в экране.
 */
@Composable
internal fun TechnicalSubGroupRow(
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CompactProductRow(product: Product, archiveMode: Boolean, actions: RowActions) {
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
        /*
         * Порядок элементов слева направо (v2.1):
         *   [Звезда]  [Заголовок + подпись]  [▣ Архив]  [Цена]
         * Кнопка архива переехала левее цены и встала по центру высоты
         * плашки: справа у строки живёт дорожка скроллера-карты шириной
         * 88.dp, и кнопка, стоящая последней, оказывалась под ней.
         */
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .arenaCard()
                .combinedClickable(
                    onClick = { actions.onTap(product) },
                    onLongClick = { actions.onSelectGroup(product) }
                )
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Звезда избранного: иконка 18.dp в зоне нажатия 28.dp,
            // строго по вертикальному центру строки.
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .alpha(contentAlpha)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { actions.onFavorite(product) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (product.isFavorite) "★" else "☆",
                    color = if (product.isFavorite) {
                        ArenaDesign.Gold
                    } else {
                        ArenaDesign.TextMuted.copy(alpha = contentAlpha)
                    },
                    fontSize = 18.sp,
                    fontFamily = ArenaDesign.Mono,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(4.dp))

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

            // Заголовок и подстрочник: плотный зазор 1.dp, без воздушных полей.
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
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

            // Метка статуса — левее цены: архив, «нет в наличии», иначе ничего.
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

            /*
             * Действие строки — ЛЕВЕЕ цены (v2.1). Раньше блок стоял
             * последним и уезжал под дорожку скроллер-карты справа.
             * Высота плашки 54.dp, внутренние поля 5.dp => зона 28.dp
             * встаёт ровно по центру благодаря Row(verticalAlignment).
             */
            Spacer(Modifier.width(4.dp))
            when {
                actions.newMode -> Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) { actions.onDismissNew(product) },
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
                        .size(28.dp)
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) { actions.onArchive(product) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "▣",
                        color = ArenaDesign.TextMuted,
                        fontSize = 17.sp,
                        fontFamily = ArenaDesign.Mono,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.width(6.dp))

            // Цена — самая правая текстовая колонка.
            Text(
                text = formatPrice(product.currentPrice),
                color = ArenaDesign.Accent.copy(alpha = contentAlpha),
                fontSize = 11.sp,
                fontFamily = ArenaDesign.Mono,
                maxLines = 1
            )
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

@Composable
internal fun SubGroupRow(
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
internal fun openUrl(context: Context, url: String) {
    if (url.isBlank()) return
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show()
    }
}
