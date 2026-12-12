package com.genimport.parser.core.log

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genimport.parser.ui.theme.arenaCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Тип события консоли: задаёт цвет префикса строки. */
enum class LogKind {
    INFO,
    ARCHIVE,
    RESTORE,
    FAVORITE,
    NEW_ITEM,
    PRICE_DROP,
    MOVE,
    EXPORT
}

/** Одна запись журнала событий. */
data class LogEntry(
    val id: Long,
    val timestamp: String,
    val prefix: String,
    val subject: String,
    val detail: String,
    val kind: LogKind
)

/**
 * Реактивный журнал событий приложения: кольцевой буфер на 50 записей.
 * Свежие записи добавляются в конец списка — в консоли они снизу,
 * поэтому последние три события всегда видны в свёрнутом виде.
 */
object EventLog {

    const val MAX_ENTRIES = 50

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale("ru", "RU"))

    private var nextId = 0L

    /** Единственный источник правды: Compose перерисовывается сам. */
    val entries = mutableStateListOf<LogEntry>()

    /**
     * Живая строка прогресса парсера. Пока значение не null, консоль
     * показывает его последней технической строкой; парсер выставляет
     * значение перед каждой страницей и обязан сбросить в null в finally.
     */
    var liveStatus by mutableStateOf<String?>(null)

    /**
     * Развёрнута ли консоль событий. Скроллер-карта читает этот флаг:
     * у развёрнутой консоли нижний край с кнопкой `▴` уходит ниже 185.dp,
     * и невидимый правый триггер шкалы обязан отступить вниз, иначе он
     * перехватывает нажатие вместо кнопки сворачивания.
     */
    var isConsoleExpanded by mutableStateOf(false)

    /** Добавляет событие и подрезает список до [MAX_ENTRIES] записей. */
    fun log(kind: LogKind, prefix: String, subject: String, detail: String = ""): LogEntry {
        val entry = LogEntry(
            id = ++nextId,
            timestamp = timeFormat.format(Date()),
            prefix = prefix,
            subject = subject,
            detail = detail,
            kind = kind
        )
        entries.add(entry)
        while (entries.size > MAX_ENTRIES) {
            entries.removeAt(0)
        }
        return entry
    }

    /** Полная очистка журнала вместе с живой строкой прогресса. */
    fun clear() {
        entries.clear()
        liveStatus = null
    }

    /** Сколько записей хранится сейчас (для диагностики). */
    val size: Int get() = entries.size
}

/** Палитра консоли: ядро не знает о дизайн-системе, цвета приходят из UI. */
data class ConsoleColors(
    val muted: Color,
    val success: Color,
    val accent: Color,
    val gold: Color,
    val danger: Color,
    val textPrimary: Color,
    val mono: FontFamily
)

/** Палитра по умолчанию (нейтральная), если UI не передал свою. */
private val defaultConsoleColors = ConsoleColors(
    muted = Color(0xFF8A8A93),
    success = Color(0xFF10B981),
    accent = Color(0xFF4C8DFF),
    gold = Color(0xFFD9A441),
    danger = Color(0xFFEF4444),
    textPrimary = Color(0xFFEDEDF2),
    mono = FontFamily.Monospace
)

/** Цвет префикса по типу события. */
private fun LogKind.color(colors: ConsoleColors): Color = when (this) {
    LogKind.INFO -> colors.muted
    LogKind.ARCHIVE -> colors.success
    LogKind.RESTORE -> colors.accent
    LogKind.FAVORITE -> colors.gold
    LogKind.NEW_ITEM -> colors.success
    LogKind.PRICE_DROP -> colors.danger
    LogKind.MOVE -> colors.accent
    LogKind.EXPORT -> colors.gold
}

/**
 * Общий стиль всех строк консоли: системный шрифтовой паддинг выключен,
 * иначе нижние хвостики кириллицы («у», «р», «ц») обрезаются в 18.dp строке.
 */
private val consoleTextStyle = TextStyle(
    platformStyle = PlatformTextStyle(includeFontPadding = false)
)

/**
 * Терминальная консоль событий.
 * Свёрнуто — 3 строки по 18.dp (54.dp) с затуханием старых записей вверх,
 * развёрнуто — 202.dp с прокруткой и автоскроллом к свежему.
 */
@Composable
fun EventConsole(
    modifier: Modifier = Modifier,
    colors: ConsoleColors = defaultConsoleColors
) {
    // Состояние живёт в EventLog: по нему скроллер-карта отодвигает свой
    // невидимый триггер от кнопки `▴` развёрнутой консоли.
    val expanded = EventLog.isConsoleExpanded
    fun setExpanded(value: Boolean) {
        EventLog.isConsoleExpanded = value
    }
    val listState = rememberLazyListState()
    val entries = EventLog.entries
    val liveStatus = EventLog.liveStatus

    // В свёрнутом виде держим на экране последние три записи.
    val visible = if (entries.size <= 3) entries.toList() else entries.takeLast(3)

    LaunchedEffect(expanded, entries.size) {
        if (expanded && entries.isNotEmpty()) {
            listState.scrollToItem(entries.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .arenaCard()
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        // Живая строка прогресса занимает отдельные 15.dp под логом.
        val liveLines = if (liveStatus != null) 1 else 0
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(
                    if (expanded) {
                        202.dp + 15.dp * liveLines
                    } else {
                        54.dp + 15.dp * liveLines
                    }
                )
        ) {
            if (expanded) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 15.dp * liveLines),
                    contentPadding = PaddingValues(end = 28.dp, top = 2.dp, bottom = 2.dp),
                    verticalArrangement = Arrangement.Bottom
                ) {
                    items(entries, key = { it.id }) { entry ->
                        LogLine(entry = entry, alpha = 1f, expanded = true, colors = colors)
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 15.dp * liveLines),
                    verticalArrangement = Arrangement.Bottom
                ) {
                    val alphas = listOf(0.45f, 0.75f, 1.0f)
                    visible.forEachIndexed { index, entry ->
                        val alpha = if (visible.size == 3) alphas[index] else alphas[alphas.lastIndex - (visible.size - 1 - index)]
                        LogLine(entry = entry, alpha = alpha, colors = colors)
                    }
                }
            }

            // Живой прогресс парсера: техническая строка в самом низу блока.
            if (liveStatus != null) {
                Text(
                    text = liveStatus,
                    color = colors.muted,
                    fontSize = 9.5.sp,
                    fontFamily = colors.mono,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = consoleTextStyle,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(end = 28.dp)
                        .height(15.dp)
                )
            }

            // Стрелка разворота в правом нижнем углу.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .width(26.dp)
                    .height(24.dp)
                    .clickable { setExpanded(!expanded) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (expanded) "▴" else "▾",
                    color = colors.muted,
                    fontSize = 11.sp,
                    fontFamily = colors.mono
                )
            }
        }
    }
}

/**
 * Одна строка консоли: время, цветной префикс, выделенный субъект и хвост.
 * В свёрнутом виде строка ровно 18.dp и текст стоит по центру; в развёрнутом
 * высота растёт по содержимому, а subject/detail переносятся без троеточий.
 */
@Composable
private fun LogLine(
    entry: LogEntry,
    alpha: Float,
    expanded: Boolean = false,
    colors: ConsoleColors = defaultConsoleColors
) {
    Row(
        modifier = if (expanded) {
            Modifier
                .fillMaxWidth()
                .heightIn(min = 18.dp)
        } else {
            Modifier
                .fillMaxWidth()
                .height(18.dp)
        },
        verticalAlignment = if (expanded) Alignment.Top else Alignment.CenterVertically
    ) {
        Text(
            text = entry.timestamp,
            color = colors.muted.copy(alpha = 0.65f * alpha),
            fontSize = 10.sp,
            fontFamily = colors.mono,
            maxLines = 1,
            style = consoleTextStyle
        )
        Text(
            text = " ",
            fontSize = 10.sp,
            fontFamily = colors.mono,
            style = consoleTextStyle
        )
        Text(
            text = entry.prefix,
            color = entry.kind.color(colors).copy(alpha = alpha),
            fontSize = 10.sp,
            fontFamily = colors.mono,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            style = consoleTextStyle
        )
        Text(
            text = " ",
            fontSize = 10.sp,
            fontFamily = colors.mono,
            style = consoleTextStyle
        )
        Text(
            text = entry.subject,
            color = colors.textPrimary.copy(alpha = alpha),
            fontSize = 10.sp,
            fontFamily = colors.mono,
            fontWeight = FontWeight.Medium,
            style = consoleTextStyle,
            maxLines = if (expanded) Int.MAX_VALUE else 1,
            overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
            softWrap = expanded,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (entry.detail.isNotBlank()) {
            Text(
                text = " ",
                fontSize = 10.sp,
                fontFamily = colors.mono,
                style = consoleTextStyle
            )
            Text(
                text = entry.detail,
                color = colors.muted.copy(alpha = alpha),
                fontSize = 10.sp,
                fontFamily = colors.mono,
                style = consoleTextStyle,
                maxLines = if (expanded) Int.MAX_VALUE else 1,
                overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
                softWrap = expanded,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
