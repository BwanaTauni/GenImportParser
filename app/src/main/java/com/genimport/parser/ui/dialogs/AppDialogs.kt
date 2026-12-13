package com.genimport.parser.ui.dialogs

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.genimport.parser.BuildConfig
import com.genimport.parser.core.model.CustomGroupTree
import com.genimport.parser.core.model.Product
import com.genimport.parser.core.ota.UpdateInfo
import com.genimport.parser.core.settings.AppSettings
import com.genimport.parser.core.settings.AppThemeStyle
import com.genimport.parser.core.settings.BackgroundStyle
import com.genimport.parser.core.settings.ScrubberStyle
import com.genimport.parser.core.settings.ScrubberVisibility
import com.genimport.parser.site.genimport.AutoCategorizer
import com.genimport.parser.ui.backgrounds.BackgroundPreviewThumb
import com.genimport.parser.ui.theme.ArenaDesign
import com.genimport.parser.ui.theme.QuietChip

/**
 * Все диалоги приложения в одном месте: общая рамка, настройки с единым
 * скользящим лотком, окно обновлений и менеджеры пользовательских групп.
 *
 * Каждый диалог читает и пишет только через core/-слой, поэтому экран
 * остаётся тонким координатором экрана.
 */

/**
 * Каркас любого окна на экране: компактная карточка ArenaDesign
 * в `androidx.compose.ui.window.Dialog` вместо системного AlertDialog.
 *
 * Устройство (v2.1):
 *  1. внешний слой — затемнение на весь экран, закрывает окно по тапу;
 *  2. карточка — перехватывает клик, поэтому касание внутри не закрывает;
 *  3. шапка [header] — **вне** скроллящейся области: при прокрутке
 *     настроек она остаётся на месте и не слипается с первым разделом;
 *  4. тело [content] — с внутренними полями 12/10.
 *
 * Закрытие: тап по фону вне окна, системная «назад» и крестик в шапке.
 */
@Composable
private fun ArenaDialogFrame(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = true,
            dismissOnBackPress = true
        )
    ) {
        // Внешний слой: затемнение и закрытие по тапу. indication = null —
        // без волны Material: фон не кнопка.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) { onDismiss() }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ArenaDesign.Background.copy(alpha = 0.55f))
            )
            // Поля — на контейнере, а не на карточке: так она растягивается
            // по ширине уже ужатой области и держит отступы 18.dp.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = modifier
                        .fillMaxWidth()
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) { /* внутри окна — не закрываем */ }
                        .clip(ArenaDesign.Shape)
                        .background(ArenaDesign.Surface)
                        .border(
                            BorderStroke(1.dp, ArenaDesign.Border),
                            ArenaDesign.Shape
                        )
                ) {
                    header()
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        content = content
                    )
                }
            }
        }
    }
}

/**
 * Рельефная шапка окна: заголовок, необязательная строка версии и кнопка
 * `[ × ]`. Живёт **над** скроллящейся областью, поэтому при прокрутке
 * настроек не уезжает и не слипается с первым разделом.
 *
 * Техно-рельеф — три штриха, без «выпуклых кнопок»:
 *  - вертикальный градиент поверхности: осветлённый верх → базовый [Surface];
 *  - световой блик 1.dp по верхней кромке (`White` 8 %);
 *  - нижняя фаска: волосяная [ArenaDesign.Divider] + 1.dp тени под ней.
 */
@Composable
private fun ArenaDialogHeader(
    title: String,
    onClose: () -> Unit,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // Тело шапки с градиентом поверхности.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            // Верх шапки на 5 % светлее поверхности темы.
                            lerp(ArenaDesign.Surface, Color.White, 0.05f),
                            ArenaDesign.Surface
                        )
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            ) {
                /*
                 * heightIn(min), а не height(28.dp). В строке два текста:
                 * заголовок 13.sp и подзаголовок 9.sp — при системном шрифте
                 * крупнее 100 % они вместе занимают 30–40.dp, и жёсткая
                 * высота 28.dp сжимала подзаголовок почти в ноль: вместо
                 * строки версии оставалась пустая полоса, из-за которой
                 * шапка выглядела «съехавшей». Минимум сохраняет прежнюю
                 * высоту для окон без подзаголовка.
                 */
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = ArenaDesign.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (subtitle != null) {
                            Text(
                                text = subtitle,
                                color = ArenaDesign.TextMuted,
                                fontSize = 9.sp,
                                fontFamily = ArenaDesign.Mono,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (trailing != null) {
                        trailing()
                        Spacer(Modifier.width(6.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(ArenaDesign.Shape)
                            .border(BorderStroke(1.dp, ArenaDesign.Border), ArenaDesign.Shape)
                            .clickable(
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() }
                            ) { onClose() },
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
            // Световой блик по верхней кромке шапки.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.08f))
                    .align(Alignment.TopStart)
            )
        }
        // Нижняя фаска: волосяная линия и 1.dp мягкой тени под ней.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(ArenaDesign.Divider)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(ArenaDesign.Background.copy(alpha = 0.35f))
        )
    }
}

/**
 * Плоский диалог настроек на каркасе [ArenaDialogFrame]: компактная шапка
 * с крестиком вместо нижней полосы кнопок.
 *
 * Четыре блока в стиле ArenaDesign, все тексты — только по-русски:
 *  1. «ОБНОВЛЕНИЯ» — автопроверка при парсинге и кнопка «Проверить сейчас»;
 *  2. «ЦВЕТОВАЯ СХЕМА» — лоток [AppThemeStyle.entries] со скользящей
 *     плашкой и мини-превью палитры у каждой строки;
 *  3. «СКРОЛЛЕР-КАРТА» — лоток [ScrubberStyle.entries] с чистыми русскими
 *     названиями, «Показ шкалы» сегментами и тактильные переключатели;
 *  4. «ЖИВОЙ ФОН» — переключатель «Анимация фона» и лоток
 *     [BackgroundStyle.entries] с живой миниатюрой у каждой строки.
 *
 * Каждый элемент сразу пишет в [AppSettings]; диалог лишь отражает
 * состояние, поэтому всё применяется без кнопки «Сохранить» и без
 * закрытия окна: фон и цвета меняются прямо за стенками диалога.
 */
@Composable
internal fun SettingsDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    onCheckNow: () -> Unit
) {
    if (!visible) return
    ArenaDialogFrame(
        onDismiss = onDismiss,
        header = {
            // Шапка вне скролла: заголовок, строка версии и `[ × ]`.
            ArenaDialogHeader(
                title = "Настройки",
                onClose = onDismiss,
                subtitle = "Версия ${BuildConfig.VERSION_NAME} · сборка #${BuildConfig.VERSION_CODE}"
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 460.dp тела + ~46.dp шапки — вписывается в окно
                // с полями 32.dp даже на невысоких экранах.
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {

                // --- 1. Обновления -----------------------------------------
                SettingsSection(title = "ОБНОВЛЕНИЯ") {
                    SettingsToggleRow(
                        title = "Автопроверка при парсинге",
                        subtitle = "сверять сборку с сервером при «Обновить»",
                        checked = AppSettings.otaEnabled,
                        onCheckedChange = { AppSettings.enableOta(it) }
                    )
                    SettingsActionRow(
                        title = "Проверить сейчас",
                        subtitle = "ручной поиск новой сборки",
                        onClick = onCheckNow
                    )
                }

                // --- 2. Цветовая схема -------------------------------------
                SettingsSection(title = "ЦВЕТОВАЯ СХЕМА") {
                    ThemeStyleTray(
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
                    ScrubberStyleTray(
                        current = AppSettings.scrubberStyle,
                        onPick = { AppSettings.applyScrubberStyle(it) }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Показ шкалы",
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
                    Spacer(Modifier.height(6.dp))
                    SettingsToggleRow(
                        title = "Виброотклик",
                        subtitle = "лёгкий импульс на смене категории",
                        checked = AppSettings.hapticEnabled,
                        onCheckedChange = { AppSettings.enableHaptic(it) }
                    )
                    SettingsToggleRow(
                        title = "Звук щелчков",
                        subtitle = "тихий механический клац",
                        checked = AppSettings.soundEnabled,
                        onCheckedChange = { AppSettings.enableSound(it) }
                    )
                }

                // --- 4. Живой фон -------------------------------------------
                SettingsSection(title = "ЖИВОЙ ФОН") {
                    SettingsToggleRow(
                        title = "Анимация фона",
                        subtitle = "наклон и касания; выкл — статичная заливка",
                        checked = AppSettings.particlesEnabled,
                        onCheckedChange = { AppSettings.applyParticlesEnabled(it) }
                    )
                    Spacer(Modifier.height(8.dp))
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
    Column(modifier = Modifier.padding(top = 6.dp)) {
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
        Spacer(Modifier.height(6.dp))
        content()
    }
}

/**
 * Универсальный утопленный лоток со скользящей линзой — единый механизм
 * выбора для трёх настроек: темы, стиля скроллера и живого фона.
 *
 * Устройство (v2.1):
 *  - фон [ArenaDesign.Background], внутренняя рамка 1.dp [ArenaDesign.Border],
 *    угол [ArenaDesign.Shape], симметричный внутренний отступ 5.dp;
 *  - под выбранной строкой едет **полупрозрачная стеклянная линза**: тело
 *    на 8 % акцента, вертикальный блик белого сверху к тени снизу, тонкий
 *    акцентный контур и световая кромка 0.5.dp;
 *  - внутренней прокрутки нет: в v2.1 тем четыре и фонов четыре, всё
 *    помещается целиком, без обрезки строк на полслова.
 *
 * @param rowCount число строк: определяет высоту содержимого.
 * @param rowHeight высота одной строки, разная для разных селекторов.
 * @param selectedIndex индекс активной строки (0, если не найдено).
 * @param rowContent отрисовка строки; получает индекс и флаг активности.
 */
@Composable
private fun SlidingSelectorTray(
    rowCount: Int,
    rowHeight: Dp,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    rowContent: @Composable (index: Int, active: Boolean) -> Unit
) {
    val safeIndex = selectedIndex.coerceIn(0, (rowCount - 1).coerceAtLeast(0))
    // Пружина с демпфированием 0.78 и жёсткостью 420: линза долетает
    // быстро, но без телепорта и без дрожи на финише.
    val offsetY by animateDpAsState(
        targetValue = rowHeight * safeIndex,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "slidingSelectorIndicator"
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(ArenaDesign.Shape)
            .background(ArenaDesign.Background)
            .border(BorderStroke(1.dp, ArenaDesign.Border), ArenaDesign.Shape)
            .padding(5.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // --- Линза: полупрозрачное стекло, а не плоская заливка ---
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .offset(y = offsetY)
                    .clip(ArenaDesign.Shape)
                    // Тело линзы: акцент на 8 %.
                    .background(ArenaDesign.Accent.copy(alpha = 0.08f))
                    // Блик сверху к тени снизу — объём без «стеклянной кнопки».
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.07f),
                                Color.Black.copy(alpha = 0.14f)
                            )
                        )
                    )
                    .border(
                        BorderStroke(1.dp, ArenaDesign.Accent.copy(alpha = 0.55f)),
                        ArenaDesign.Shape
                    )
            ) {
                // Внутренняя верхняя световая кромка 0.5.dp.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.5f.dp)
                        .background(Color.White.copy(alpha = 0.16f))
                        .align(Alignment.TopCenter)
                )
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                for (index in 0 until rowCount) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(rowHeight),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        rowContent(index, index == safeIndex)
                    }
                }
            }
        }
    }
}

/**
 * Строка лотка с одним названием: слева необязательное превью, справа
 * название строго по вертикальному центру. Общая часть всех трёх лотков.
 */
@Composable
private fun SelectorRowContent(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    horizontalPadding: Dp = 6.dp
) {
    Row(
        // fillMaxHeight — принципиально: без него Row ужимается по высоте
        // самого текста (~15.dp) и прижимается к ВЕРХНЕМУ краю строки
        // лотка, из-за чего название и мини-превью выглядели «выше центра».
        // С заполнением по высоте CenterVertically ставит всё ровно
        // посередине между краями строки.
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .clip(ArenaDesign.Shape)
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = label,
            color = if (active) ArenaDesign.Accent else ArenaDesign.TextPrimary,
            fontSize = 11.sp,
            fontFamily = ArenaDesign.Mono,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        // Точка-индикатор справа убрана в v2.1: активность строки и так
        // показывает стеклянная линза, а лишняя точка спорила с текстом.
    }
}

/**
 * Мини-превью палитры темы: полоска из четырёх цветов схемы — фон,
 * карточка, акцент и второй акцент. Ровно та геометрия, что и у карточек,
 * только шириной под строку лотка.
 */
@Composable
private fun ThemeSwatchMini(style: AppThemeStyle) {
    // Палитру берём для конкретной темы, не меняя текущую.
    val palette = ArenaDesign.paletteFor(style)
    Canvas(
        modifier = Modifier
            .size(width = 34.dp, height = 20.dp)
            .clip(RoundedCornerShape(2.dp))
            .border(1.dp, palette.border, RoundedCornerShape(2.dp))
            .background(palette.background)
    ) {
        val w = size.width
        val h = size.height
        // Полупрозрачная карточка — «поверхность» темы.
        drawRect(
            color = palette.surface,
            topLeft = Offset(w * 0.14f, h * 0.18f),
            size = Size(w * 0.72f, h * 0.64f)
        )
        // Акцентная полоска и второй акцент.
        drawRect(
            color = palette.accent,
            topLeft = Offset(w * 0.20f, h * 0.30f),
            size = Size(w * 0.34f, h * 0.14f)
        )
        drawRect(
            color = palette.accentSecondary,
            topLeft = Offset(w * 0.20f, h * 0.56f),
            size = Size(w * 0.22f, h * 0.12f)
        )
    }
}

/**
 * Лоток выбора цвета темы: 4 строки по 36.dp, слева мини-превью палитры,
 * рядом русское название строго по центру. Тап применяет тему сразу —
 * диалог не закрывается, все цвета интерфейса меняются на лету.
 */
@Composable
private fun ThemeStyleTray(
    current: AppThemeStyle,
    onPick: (AppThemeStyle) -> Unit
) {
    val entries = AppThemeStyle.entries
    SlidingSelectorTray(
        rowCount = entries.size,
        rowHeight = 36.dp,
        selectedIndex = entries.indexOf(current)
    ) { index, active ->
        val style = entries[index]
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(ArenaDesign.Shape)
                .clickable { onPick(style) },
            contentAlignment = Alignment.CenterStart
        ) {
            SelectorRowContent(
                label = style.label,
                active = active,
                leading = { ThemeSwatchMini(style) }
            )
        }
    }
}

/**
 * Лоток выбора стиля скроллера-карты: 7 строк по 34.dp, только названия
 * строго по центру. Подсказки [ScrubberStyle.hint] сюда не выводятся —
 * названия говорят сами за себя.
 */
@Composable
private fun ScrubberStyleTray(
    current: ScrubberStyle,
    onPick: (ScrubberStyle) -> Unit
) {
    val entries = ScrubberStyle.entries
    SlidingSelectorTray(
        rowCount = entries.size,
        rowHeight = 34.dp,
        selectedIndex = entries.indexOf(current)
    ) { index, active ->
        val style = entries[index]
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(ArenaDesign.Shape)
                .clickable { onPick(style) },
            contentAlignment = Alignment.CenterStart
        ) {
            SelectorRowContent(
                label = style.label,
                active = active
            )
        }
    }
}

/**
 * Лоток выбора живого фона: строки по 38.dp по числу финальных фонов
 * (в v2.1 их четыре), слева живая миниатюра [BackgroundPreviewThumb]
 * 36×24.dp, рядом название строго по центру.
 * Выбор применяется мгновенно: фон за полупрозрачными стенками окна
 * перестраивается в реальном времени, диалог остаётся открытым.
 */
@Composable
private fun BackgroundStyleTray(
    current: BackgroundStyle,
    onPick: (BackgroundStyle) -> Unit
) {
    val entries = BackgroundStyle.entries
    SlidingSelectorTray(
        rowCount = entries.size,
        rowHeight = 38.dp,
        selectedIndex = entries.indexOf(current)
    ) { index, active ->
        val style = entries[index]
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(ArenaDesign.Shape)
                .clickable { onPick(style) },
            contentAlignment = Alignment.CenterStart
        ) {
            SelectorRowContent(
                label = style.label,
                active = active,
                leading = {
                    BackgroundPreviewThumb(
                        style = style,
                        modifier = Modifier.size(width = 36.dp, height = 24.dp)
                    )
                }
            )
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
internal fun OtaUpdateDialog(
    info: UpdateInfo,
    progress: Float,
    installing: Boolean,
    onUpdate: () -> Unit,
    onSnooze: () -> Unit,
    onDisable: () -> Unit,
    onDismiss: () -> Unit
) {
    ArenaDialogFrame(
        onDismiss = onDismiss,
        header = {
            ArenaDialogHeader(
                title = "Доступно обновление",
                subtitle = "Сборка #${info.buildCode}",
                onClose = onDismiss
            )
        }
    ) {
        val notes = info.releaseNotes
            .lineSequence()
            .filterNot { it.startsWith("BUILD_CODE:") }
            .joinToString("\n")
            .trim()
        Text(
            text = notes.ifBlank { "Новая сборка для Android 8.0+." },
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
 * Диалог ручной смены категории: любые ветки «Группа -> Подгруппа»,
 * встроенные группы, сброс на «Авто» и быстрая кнопка «+ Новая группа».
 * Оформление в стиле ArenaDesign: непрозрачный фон, тонкая рамка, mono.
 */
@Composable
internal fun GroupPickerDialog(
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

    ArenaDialogFrame(
        onDismiss = onDismiss,
        header = {
            ArenaDialogHeader(
                title = "Выбор категории",
                subtitle = current.subGroupName,
                onClose = onDismiss
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Список веток живёт в своей колонке: spacedBy(6.dp) скролл-колонки
            // задаёт воздух между БЛОКАМИ, а не между строками списка.
            Column(modifier = Modifier.fillMaxWidth()) {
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

                // Отбивка между ветками пользователя и встроенными группами.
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
            }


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
internal fun GroupManagerDialog(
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

    ArenaDialogFrame(
        onDismiss = onDismiss,
        header = {
            ArenaDialogHeader(title = "Группы каталога", onClose = onDismiss)
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 430.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
                // ---------- Создание ----------
                Text(
                    text = "НОВАЯ ГРУППА / ПОДГРУППА",
                    color = ArenaDesign.TextMuted,
                    fontSize = 9.sp,
                    fontFamily = ArenaDesign.Mono
                )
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
                Text(
                    text = "Родитель: ${parent ?: "Верхний уровень"}",
                    color = ArenaDesign.TextMuted,
                    fontSize = 10.sp,
                    fontFamily = ArenaDesign.Mono
                )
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
                if (tree.groups.isEmpty()) {
                    Text(
                        text = "Пока пусто",
                        color = ArenaDesign.TextMuted,
                        fontSize = 11.sp,
                        fontFamily = ArenaDesign.Mono,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                // Строки дерева — в своей колонке: spacedBy(6.dp) скролл-колонки
                // даёт воздух между блоками, а не между строками дерева.
                Column(modifier = Modifier.fillMaxWidth()) {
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
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = "ВСТРОЕННЫЕ ГРУППЫ",
                    color = ArenaDesign.TextMuted,
                    fontSize = 9.sp,
                    fontFamily = ArenaDesign.Mono
                )
                Column(modifier = Modifier.fillMaxWidth()) {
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
}
