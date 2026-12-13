package com.genimport.parser.ui.components

import android.graphics.Color as AndroidColor
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genimport.parser.core.log.EventLog
import com.genimport.parser.core.settings.AppSettings
import com.genimport.parser.core.settings.ScrubberStyle
import com.genimport.parser.core.settings.ScrubberVisibility
import com.genimport.parser.ui.theme.ArenaDesign
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Один сегмент карты категорий: имя группы, число товаров и Lazy-индекс
 * первого элемента этой группы в каталоге (по нему идёт прокрутка).
 * [shortName] — компактная подпись для шкалы (пусто — берётся [name]).
 */
data class CategorySegment(
    val name: String,
    val itemCount: Int,
    val firstLazyIndex: Int,
    val shortName: String = ""
) {
    /** Подпись для шкалы: короткое имя, если оно задано, иначе полное. */
    val railLabel: String get() = shortName.ifBlank { name }
}

/**
 * Полоса справа, которую скроллер-карта резервирует у себя. Экран должен
 * оставить её свободной (end-padding списка), чтобы подписи шкалы не
 * наезжали на цены товаров и кнопки архива.
 */
val CategoryScrubberLaneWidth = 88.dp

/**
 * Вертикальные границы дорожки: шкала начинается ПОСЛЕ шапки и консоли
 * событий. Невидимый триггер, лежащий на самой полосе, больше не накрывает
 * правый нижний угол консоли (стрелку сворачивания `▾`), поэтому она
 * срабатывает с первого нажатия. Высота не фиксированная (85%): дорожка
 * тянется до нижнего отступа, а не свисает по центру экрана.
 */
private val RailTopInset = 185.dp
private val RailBottomInset = 24.dp

/**
 * Верхний отступ, пока развёрнутая консоль событий видна на экране:
 * 12 строк консоли опускают кнопку `▴` ниже 185.dp, и шкала с триггером
 * отступают до 345.dp, чтобы стрелка сворачивания оставалась кликабельной.
 */
private val RailTopInsetConsoleOpen = 345.dp

/** Толщина сегментов: база у края и пик «волны» у линзы (вариант А). */
private val SegmentBaseWidth = 4.dp
private val SegmentPeakWidth = 10.dp

/** Габариты линзы видимости (вариант А). */
private val LensWidth = 13.dp

/** Радиус «волны расширения» (dock-эффект). */
private val WaveRadius = 75.dp

/** Разлёт подписей в «веере» (варианты Б и Г). */
private val FanSpread = 26.dp

/**
 * Единая линия фокуса: доля высоты окна просмотра от его верха.
 * 0.5 — ровно середина экрана. И чтение позиции списка, и запись при
 * перетаскивании шкалы считают от этой линии, поэтому категория под
 * пальцем и категория «в фокусе» — всегда одна и та же.
 */
private const val FOCUS = 0.5f

/**
 * Ширина зоны захвата у правого края дорожки. Жест слушается только здесь:
 * левее идут подписи стилей, и тап по ним не должен перехватываться шкалой.
 */
private val HIT_ZONE_WIDTH = 22.dp

/**
 * Сколько кадров подряд список может стоять ровно на цели, прежде чем цикл
 * ведения уснёт до следующего движения пальца. ~10 кадров — это треть
 * секунды: ловит инерцию измерения Lazy-строк, но не жжёт кадры в простое.
 */
private const val IDLE_FRAMES_BEFORE_SLEEP = 10

/** Геометрия стеклянных панелей (варианты В, Г, Ж). */
private val CapsuleWidth = 62.dp

/** Высота горизонтального трека (вариант Е). */
private val TrackStripHeight = 30.dp

/**
 * Высота зоны захвата вокруг горизонтального трека: палец должен попадать
 * в него комфортно, но полоса не должна перекрывать нижние карточки списка.
 * Сам трек нарисован на 12.dp от низа полосы, толщиной 3.dp.
 */
private val TRACK_HIT_HEIGHT = 18.dp

/**
 * Тактильный скроллер-карта категорий: семь визуальных стилей из
 * прототипа `scrubber_demo.html`, переключаемых в настройках.
 *
 * Общая физика для всех стилей:
 *  - непрерывная позиция один-к-одному со скроллом списка;
 *  - перетаскивание шкалы ведёт каталог по товарам, а не по заголовкам;
 *  - виброотклик и щелчок на пересечении границ категорий — и при прокрутке,
 *    и при ведении пальцем (если включены в [AppSettings]);
 *  - выноска с полным названием живёт строго пока палец зажат.
 *
 * Единая линия фокуса (v2.1). И чтение позиции, и запись при перетаскивании
 * считают от одной и той же линии `FOCUS = 0.5f` — середины окна просмотра.
 * Позиция читается в draw-фазе через лямбду [lensFraction], поэтому флинг
 * не перезапускает твин и не даёт задержки в 1–2 кадра.
 *
 * Видимость: в режиме «Всегда» полоса закреплена; в режиме «При прокрутке»
 * она проявляется на скролле или драге и плавно гаснет через секунду после
 * остановки. Про появление и исчезновение сообщается в [onActiveChange] —
 * экран по этому сигналу плавно возвращает списку end-отступ [CategoryScrubberLaneWidth],
 * чтобы цены товаров не оказывались под подписями шкалы.
 *
 * Краевых триггеров нет: пока шкала погашена, над списком не висит ни одного
 * слоя с pointerInput, поэтому тапы по карточкам и по кнопке `▴` консоли
 * доходят без задержек. Шкала возвращается собственной прокруткой списка.
 */
@Composable
fun CategoryScrubber(
    listState: LazyListState,
    segments: List<CategorySegment>,
    modifier: Modifier = Modifier,
    onActiveChange: (Boolean) -> Unit = {}
) {
    if (segments.isEmpty()) return

    val style = AppSettings.scrubberStyle
    val visibilityMode = AppSettings.scrubberVisibility
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val clicker = rememberClickPlayer()
    val density = LocalDensity.current

    // Кэш на 64 результата: семь стилей держат не больше 20 подписей на кадр,
    // но при переключении стиля и темы кэш успевает остыть — 64 покрывает
    // прокрутку без единого пересчёта раскладки текста.
    // 256 записей: подписи 7 стилей + мини-превью + ленты категорий.
    // На 64 кэш переполнялся на длинных названиях и мерил текст заново.
    val textMeasurer = rememberTextMeasurer(cacheSize = 256)

    // Свежая версия списка категорий для жестов и эффектов. Общее число
    // элементов здесь намеренно НЕ кэшируется: чтение layoutInfo в теле
    // композиции подписало бы скроллер на каждый кадр флинга. Жест читает
    // его сам, в момент нажатия.
    val segsState = rememberUpdatedState(segments)

    var laneHeightPx by remember { mutableIntStateOf(0) }
    var laneWidthPx by remember { mutableIntStateOf(0) }
    var dragActive by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    // Активная задача ведения списка: держим её в состоянии, чтобы новый
    // жест или отпускание пальца отменяли старую. Иначе при быстром движении
    // в очереди копились бы десятки «догоняющих» прокруток.
    var seekJob by remember { mutableStateOf<Job?>(null) }
    var calloutHeightPx by remember { mutableIntStateOf(0) }

    // --- Видимость полосы: скролл или палец держат её на экране ----------
    // Эффект и твин объявлены ДО любых ранних выходов: шкала обязана
    // появиться на прокрутке, даже если сейчас она полностью погашена.
    var scrollActive by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            scrollActive = true
        } else {
            // Пауза после остановки: шкала не мигает на каждом микро-сдвиге.
            delay(1100)
            scrollActive = false
        }
    }
    // Развёрнутая консоль на экране (список в самом верху): дорожку и триггер
    // опускаем ниже её кнопки `▴`, иначе нажатие перехватывает триггер шкалы.
    //
    // ВАЖНО: отступ «замораживается» на время жеста. `firstVisibleItemIndex`
    // меняется прямо во время перетаскивания, и без заморозки шкала уезжала
    // из-под пальца на 160.dp посреди жеста: палец оставался в прежней точке
    // экрана, а дорожка под ним уже была другая — отсюда «попап показывал
    // не ту категорию». Пока палец на шкале, геометрия неподвижна.
    val consoleExpandedNearTop = EventLog.isConsoleExpanded &&
        listState.firstVisibleItemIndex <= 2
    val railTopInsetNow =
        if (consoleExpandedNearTop) RailTopInsetConsoleOpen else RailTopInset
    // Пока палец на шкале — держим отступ, который был на момент нажатия.
    var railInsetAtGesture by remember { mutableStateOf<Dp?>(null) }
    val railTopInset = railInsetAtGesture ?: railTopInsetNow

    val laneVisible = visibilityMode == ScrubberVisibility.ALWAYS ||
        dragActive || scrollActive
    val laneAlpha by animateFloatAsState(
        targetValue = if (laneVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "scrubberLaneAlpha"
    )
    // Экран плавно меняет end-отступ списка по этому сигналу.
    LaunchedEffect(laneVisible) { onActiveChange(laneVisible) }
    // Экран вышел из композиции посреди показа — отступ возвращается сразу.
    DisposableEffect(Unit) {
        onDispose { onActiveChange(false) }
    }

    // --- Геометрия окна: всё чтение layoutInfo ушло из тела композиции ----
    // Раньше viewportStart/End, totalItemsCount, canScrollForward и размер
    // visibleItemsInfo читались прямо здесь. Каждое такое чтение — подписка
    // на layoutInfo, а layoutInfo меняется на КАЖДОМ кадре флинга. Из-за
    // этого композиция скроллера перезапускалась каждый кадр — отсюда лаг
    // в 1–2 кадра и рывки линзы.
    //
    // Теперь окно читается только в snapshotFlow (геометрия рисуется через
    // него) и в жесте — через seekTargetFor/seekLoop на кадрах цикла.
    // Единственные значения, которые остаются состоянием композиции, —
    // производные величины, обновляемые редко: число видимых элементов
    // и позиция конца списка.

    /**
     * Позиция списка на линии фокуса в единицах Lazy-индекса, непрерывно
     * внутри элемента. Читает layoutInfo напрямую — вызывается из
     * `snapshotFlow`, где снимок уже сделан, а не из тела композиции.
     *
     * Если центр экрана попал в зазор между карточками (3.dp — обычное
     * дело), он относится к концу предыдущего элемента
     * (`lastOrNull { it.offset <= y }`), а не прыгает на первый видимый:
     * иначе линза дёргалась бы назад на каждом зазоре.
     */
    fun readFocusPosition(): Float {
        val info = listState.layoutInfo
        val infos = info.visibleItemsInfo
        if (infos.isEmpty() || info.viewportEndOffset <= info.viewportStartOffset) {
            return listState.firstVisibleItemIndex.toFloat()
        }
        val y = (info.viewportStartOffset + info.viewportEndOffset) * FOCUS
        val base = infos.lastOrNull { it.offset <= y } ?: infos.first()
        val inside = ((y - base.offset).toFloat() / base.size.coerceAtLeast(1))
            .coerceIn(0f, 1f)
        return base.index + inside
    }

    /**
     * Текущая доля шкалы 0f..1f как снимок-состояние. Значение обновляется
     * в snapshotFlow при каждом реальном изменении позиции списка — это
     * единственная подписка на layoutInfo, и она нужна сразу трём
     * потребителям: линзе, вибро и выноске.
     */
    val listFraction = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(listState, segments) {
        snapshotFlow {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val atEnd = !listState.canScrollForward && total > 0
            if (atEnd) {
                1f
            } else {
                fractionForListPosition(readFocusPosition(), segments, total)
            }
        }.collect { value -> listFraction.floatValue = value }
    }

    /**
     * Доля видимого окна и число видимых элементов — меняются только при
     * реальной смене набора элементов, а не на каждом кадре. `derivedStateOf`
     * гасит промежуточные значения layoutInfo, поэтому композиция от них
     * не перезапускается во время флинга.
     */
    val visibleCountState = remember(listState) {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.size }
    }
    val totalItemsState = remember(listState) {
        derivedStateOf { listState.layoutInfo.totalItemsCount }
    }
    val visibleCount = visibleCountState.value
    val totalLazyItems = totalItemsState.value

    // Пока палец на шкале — ведём по drag-доле, иначе по позиции списка.
    val lensFraction: () -> Float = {
        if (dragActive) dragFraction else listFraction.floatValue
    }

    // Для вибро/выноски нужен сектор, а не доля: derivedStateOf пересчитывает
    // его только при реальной смене границы категории. dragActive читается
    // в лямбде — состояние видит только этот пересчёт.
    val sectorState = remember(segments) {
        derivedStateOf {
            sectorForFraction(
                if (dragActive) dragFraction else listFraction.floatValue,
                segments
            )
        }
    }
    val sector = sectorState.value

    // Доля видимого окна списка: высота линзы и заливка окна. Оба входа
    // приходят из derivedStateOf выше, поэтому пересчёт идёт только при
    // реальной смене набора элементов.
    val viewportFraction = remember(visibleCount, totalLazyItems) {
        if (totalLazyItems <= 0) {
            0.1f
        } else {
            (visibleCount.toFloat() / totalLazyItems).coerceIn(0.03f, 0.5f)
        }
    }

    /*
     * Ключ — САМ список, а не только его размеры.
     *
     * Раньше здесь стояли `segments.size`, сумма `itemCount` и последний
     * `firstLazyIndex`. Переименование пользовательской группы (например
     * «Сармы» -> «Пептиды») или перестановка групп с теми же счётчиками
     * ключ не меняли, и подписи на шкале оставались прежними до
     * перезапуска экрана. Data-класс [CategorySegment] сравнивается по
     * значению, поэтому список целиком — точный и дешёвый ключ.
     */
    val geometry = remember(segments) {
        buildGeometry(segments)
    }

    // Вибро и щелчок — на любой смене сектора: прокрутка, флинг, палец.
    var lastSector by remember { mutableIntStateOf(-1) }
    LaunchedEffect(sector, segments.size) {
        if (sector < 0 || sector >= segments.size) return@LaunchedEffect
        if (lastSector == -1) {
            lastSector = sector
            return@LaunchedEffect
        }
        if (sector == lastSector) return@LaunchedEffect
        lastSector = sector
        if (AppSettings.hapticEnabled) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        if (AppSettings.soundEnabled) {
            clicker.play()
        }
    }

    val laneHeightPxState = rememberUpdatedState(laneHeightPx)

    /**
     * Куда должен «приехать» список при доле шкалы [fraction].
     *
     * Возвращает пару «целевой Lazy-индекс + желаемое положение его ВЕРХА
     * в пикселях от начала окна». Верх, а не центр: `scrollBy` двигает
     * контент, и именно верх элемента проще всего сопоставить с линией
     * фокуса — это `focusOffset - withinItem * itemHeight`.
     *
     * Пара нужна потому, что далёкий элемент ещё не имеет измеренной
     * высоты: сначала прыгаем к нему `scrollToItem(index, 0)`, а уже
     * следующим кадром точно доводим `scrollBy` по фактической высоте.
     * Так длинный перелёт не «ползёт» по одному пункту в кадр.
     */
    fun seekTargetFor(fraction: Float): Pair<Int, Float>? {
        val segs = segsState.value
        val info = listState.layoutInfo
        val total = info.totalItemsCount
        if (segs.isEmpty() || total <= 0) return null
        val viewHeight = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        if (viewHeight <= 0f) return null
        val focusOffset = viewHeight * FOCUS
        val clamped = fraction.coerceIn(0f, 0.9999f)
        segs.indices.forEach { index ->
            val range = segmentRange(segs, index)
            if (clamped < range.start || clamped >= range.endInclusive) return@forEach
            val span = segmentSpan(segs, index, total)
            val share = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
            val inside = ((clamped - range.start) / share).coerceIn(0f, 1f)
            val position = segs[index].firstLazyIndex + inside * span
            val targetIndex = position.toInt().coerceIn(0, (total - 1).coerceAtLeast(0))
            val withinItem = (position - targetIndex).coerceIn(0f, 1f)

            val infos = info.visibleItemsInfo
            val itemHeight = infos.firstOrNull { it.index == targetIndex }
                ?.size
                ?.toFloat()
                ?: if (infos.isNotEmpty()) {
                    infos.sumOf { it.size }.toFloat() / infos.size
                } else {
                    viewHeight
                }
            return targetIndex to (focusOffset - withinItem * itemHeight)
        }
        return null
    }

    /**
     * Ведение списка под пальцем — один цикл на весь жест.
     *
     * Почему не «один прыжок на каждое событие движения»: `scrollToItem`
     * принимает offset только в диапазоне [-itemSize, 0], а нам нужно
     * положительное смещение до середины экрана. LazyColumn молча прижимал
     * его к нулю — элемент вставал к верхнему краю, и после отпускания
     * экран «доезжал» вверх. Отсюда прежний рывок.
     *
     * Теперь:
     *  1. если проблема только в пределах текущего окна — считаем честную
     *     разницу и отдаём её в `scrollBy` (он принимает оба знака);
     *  2. если цель далеко — прыгаем к ней `scrollToItem(index, 0)`, чтобы
     *     LazyList её измерил, и на следующем кадре доводим точно;
     *  3. выход по `contentInView` и по нулевому съеденному расстоянию:
     *     у края списка цикл не крутится бесконечно.
     *
     * Доля пальца читается на каждом кадре, поэтому выноска и содержимое
     * экрана всегда описывают одну и ту же строку.
     */
    fun seekLoop(fractionAt: () -> Float) {
        seekJob?.cancel()
        val densityCache = density
        seekJob = scope.launch {
            try {
                // Какой индекс уже «прыгали» scrollToItem, чтобы не долбить
                // список одним и тем же прыжком каждый кадр.
                var jumpedTo = -1
                // Подряд идущие кадры «список стоит точно на цели».
                var idleFrames = 0
                while (isActive) {
                    val target = seekTargetFor(fractionAt()) ?: break
                    val (index, desiredTop) = target
                    val info = listState.layoutInfo
                    val current = info.visibleItemsInfo.firstOrNull { it.index == index }
                    if (current == null) {
                        /*
                         * Если этот же индекс уже прыгали и он всё ещё не
                         * измерился — не выходим из цикла (выход убил бы
                         * реакцию на дальнейшее движение пальца), а просто
                         * ждём кадр. При уходе пальца на другую категорию
                         * индекс сменится и прыжок произойдёт снова.
                         */
                        if (index == jumpedTo) {
                            withFrameNanos { }
                            continue
                        }
                        jumpedTo = index
                        // Далеко от окна: ставим его к верхней кромке, чтобы
                        // LazyList измерил реальную высоту, и доводим следом.
                        listState.scrollToItem(index, 0)
                        withFrameNanos { }
                        continue
                    }
                    jumpedTo = -1
                    /*
                     * Знак: scrollBy(+d) прокручивает вперёд — контент едет
                     * вверх, и offset каждого элемента УМЕНЬШАЕТСЯ на d,
                     * то есть offset' = offset − d. Нам нужно offset' =
                     * desiredTop, поэтому d = offset − desiredTop. Обратный
                     * порядок уводил бы список от цели на каждом кадре.
                     */
                    val step = (current.offset - desiredTop).roundToInt()
                    if (step == 0) {
                        /*
                         * Цель достигнута. Ждём кадр и пересчитываем заново —
                         * палец может двинуться дальше уже через кадр. Но
                         * считаем ПОДРЯД идущие «пустые» кадры: если список
                         * стоит на цели и палец не двигается, крутить цикл
                         * вечно незачем — выходим и просыпаемся от нового
                         * движения. Раньше здесь стоял break сразу, из-за
                         * этого жест умирал на первом же совпадении и список
                         * «замирал» до следующего нажатия.
                         */
                        idleFrames += 1
                        if (idleFrames > IDLE_FRAMES_BEFORE_SLEEP) {
                            /*
                             * Долгий простой: палец стоит, список на цели.
                             * Крутить layoutInfo каждый кадр незачем — ждём
                             * именно ИЗМЕНЕНИЯ доли пальца через snapshotFlow,
                             * а не кадры. draggable-ветка пишет dragFraction
                             * в состоянии, поэтому подписка просыпается сразу
                             * на движении, без опроса.
                             */
                            val startFraction = fractionAt()
                            snapshotFlow { fractionAt() }
                                .first { it != startFraction }
                            idleFrames = 0
                            continue
                        }
                        withFrameNanos { }
                        continue
                    }
                    idleFrames = 0
                    // Шаг ограничен разумным «экраном»: длинная добивка не
                    // проскакивает цель между двумя далёкими группами.
                    val limit = with(densityCache) { 480.dp.toPx() }.toInt()
                    listState.scrollBy(step.coerceIn(-limit, limit).toFloat())
                    /*
                     * Возвращённое scrollBy расстояние здесь не проверяем:
                     * у края списка оно равно нулю, но жест продолжается —
                     * палец может увести цель в обратную сторону, и следующий
                     * кадр это увидит. Единственный выход из цикла — отмена
                     * корутины при отпускании пальца.
                     */
                    withFrameNanos { }
                }
            } finally {
                if (seekJob === coroutineContext[Job]) seekJob = null
            }
        }
    }

    // Дорожка дороже всего в покое: Box с подписями держит композицию даже
    // при нулевой альфе. Поэтому при полностью погашенной шкале узел не
    // участвует в композиции вовсе — но только после того, как отработали
    // LaunchedEffect и твин выше: иначе шкала не появилась бы никогда.
    val laneAttached = laneVisible || laneAlpha > 0.01f
    val listScrollable = listState.canScrollForward || listState.canScrollBackward
    val laneInteractive = laneAttached && listScrollable

    Box(modifier = modifier.fillMaxSize()) {

        if (style == ScrubberStyle.MINIMAL_TRACK) {
            // --- Е: горизонтальный трек у нижнего края, над кнопкой «Наверх».
            if (laneAttached) {
                /*
                 * Трек занимает всю ширину — но только для отрисовки.
                 * pointerInput здесь больше не висит: полоса высотой
                 * [TrackStripHeight] (30.dp) по низу экрана перекрывала
                 * нижние карточки, и касание по ним уходило в скроллер.
                 * Жест переехал на полосу [TRACK_HIT_HEIGHT] (18.dp),
                 * посаженную прямо на линию трека.
                 */
                val trackModifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(TrackStripHeight)
                    .graphicsLayer { alpha = laneAlpha }
                    .onSizeChanged { laneWidthPx = it.width }
                Box(trackModifier) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawMinimalTrack(
                            geometry = geometry,
                            lensFraction = lensFraction(),
                            viewportFraction = viewportFraction,
                            measurer = textMeasurer
                        )
                    }
                    /*
                     * --- Зона жеста: узкая полоса ВОКРУГ САМОГО ТРЕКА ---
                     *
                     * Трек горизонтальный и тянется от 6.dp до w-6.dp на
                     * высоте TrackStripHeight - 12.dp. Вести по нему надо
                     * всей рукой, а не только справа, поэтому зона захвата
                     * повторяет его форму: во всю ширину, но высотой
                     * [TRACK_HIT_HEIGHT], посаженная на ту же линию.
                     *
                     * Раньше pointerInput висел на всём Box высотой
                     * [TrackStripHeight] (30.dp), то есть перекрывал нижние
                     * карточки списка: касание по ним уходило в скроллер
                     * вместо открытия товара.
                     */
                    if (laneInteractive) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(TRACK_HIT_HEIGHT)
                                .pointerInput(style, laneInteractive) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        down.consume()
                                        dragActive = true
                                        // Геометрия шкалы фиксируется на весь жест:
                                        // иначе дорожка уедет из-под пальца, если
                                        // посреди перетаскивания изменится высота.
                                        railInsetAtGesture = railTopInsetNow
                                        // Зона захвата совпадает по ширине с треком,
                                        // поэтому координата пальца в ней — уже
                                        // координата трека.
                                        val width = size.width.toFloat()
                                        fun fractionAt(x: Float): Float =
                                            (x / width.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                        dragFraction = fractionAt(down.position.x)
                                        // Цикл читает dragFraction напрямую из состояния:
                                        // каждый кадр берётся самая свежая доля пальца.
                                        seekLoop { dragFraction }
                                        try {
                                            drag(down.id) { change ->
                                                change.consume()
                                                dragFraction = fractionAt(change.position.x)
                                            }
                                        } finally {
                                            // Отпустили палец: ведение останавливается на
                                            // достигнутой позиции, догоняющих прокруток нет.
                                            seekJob?.cancel()
                                            seekJob = null
                                            dragActive = false
                                        }
                                    }
                                }
                        )
                    }
                }
            }
        } else {
            // --- А, Б, В, Г, Д, Ж: вертикальная полоса у правого края.
            if (laneAttached) {
                /*
                 * Полоса шириной 88.dp — только для ОТРИСОВКИ.
                 *
                 * pointerInput здесь больше не висит: раньше он стоял на
                 * всём этом Box, и при видимой шкале касания по карточкам
                 * в левых 66.dp (из 88) попадали в скроллер, а не в список.
                 * Жест переехал на узкий дочерний Box шириной [HIT_ZONE_WIDTH]
                 * у правого края — ровно туда, где нарисована дорожка.
                 */
                val laneModifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = railTopInset, bottom = RailBottomInset)
                    .fillMaxHeight()
                    .width(CategoryScrubberLaneWidth)
                    .graphicsLayer { alpha = laneAlpha }
                    .onSizeChanged {
                        laneHeightPx = it.height
                        laneWidthPx = it.width
                    }
                Box(laneModifier) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawScrubberStyle(
                            style = style,
                            geometry = geometry,
                            lensFraction = lensFraction(),
                            viewportFraction = viewportFraction,
                            measurer = textMeasurer
                        )
                    }
                    // --- Зона жеста: только узкая полоса справа ---
                    if (laneInteractive) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .width(HIT_ZONE_WIDTH)
                                .pointerInput(style, laneInteractive) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        down.consume()
                                        dragActive = true
                                        railInsetAtGesture = railTopInsetNow
                                        // Высота читается на КАЖДОМ движении пальца, а не
                                        // захватывается при нажатии: если во время ведения
                                        // раскроется консоль и шкала переедет вниз, привязка
                                        // к старой высоте дала бы неверную категорию.
                                        dragFraction = yToFraction(
                                            down.position.y,
                                            laneHeightPxState.value
                                        )
                                        seekLoop { dragFraction }
                                        var traveled = 0f
                                        try {
                                            drag(down.id) { change ->
                                                change.consume()
                                                traveled = max(
                                                    traveled,
                                                    abs(change.position.y - down.position.y)
                                                )
                                                dragFraction = yToFraction(
                                                    change.position.y,
                                                    laneHeightPxState.value
                                                )
                                            }
                                        } finally {
                                            seekJob?.cancel()
                                            seekJob = null
                                            railInsetAtGesture = null
                                            val wasTap = traveled < with(density) { 6.dp.toPx() }
                                            val tappedStyle = segsStyleTapJump(style)
                                            if (wasTap && tappedStyle) {
                                                // Ж: короткий тап переносит к центру категории строки.
                                                val padPx = with(density) { 13.dp.toPx() }
                                                val rows = rowCenters(
                                                    count = segsState.value.size,
                                                    heightPx = laneHeightPxState.value.toFloat()
                                                        .coerceAtLeast(1f),
                                                    padPx = padPx
                                                )
                                                val tapped = rows.indices.minByOrNull {
                                                    abs(rows[it] - down.position.y)
                                                } ?: 0
                                                val seg = segsState.value.getOrNull(tapped)
                                                if (seg != null) {
                                                    val info = listState.layoutInfo
                                                    val total = info.totalItemsCount
                                                    val span = segmentSpan(
                                                        segsState.value,
                                                        tapped,
                                                        total
                                                    )
                                                    // Середина категории едет на линию фокуса,
                                                    // а не к верхнему краю: тап и перетаскивание
                                                    // в итоге дают одну и ту же картину.
                                                    val targetIndex = (seg.firstLazyIndex + span / 2)
                                                        .coerceIn(0, (total - 1).coerceAtLeast(0))
                                                    val viewH =
                                                        (info.viewportEndOffset - info.viewportStartOffset)
                                                            .toFloat()
                                                    val focusPx = viewH * FOCUS
                                                    val current = info.visibleItemsInfo
                                                        .firstOrNull { it.index == targetIndex }
                                                    // Тот же закон, что в seekLoop:
                                                    // d = текущий верх − желаемый верх.
                                                    val delta = if (current != null) {
                                                        (current.offset - focusPx).roundToInt()
                                                    } else {
                                                        0
                                                    }
                                                    scope.launch {
                                                        if (current != null) {
                                                            listState.scrollBy(delta.toFloat())
                                                        } else {
                                                            listState.scrollToItem(targetIndex)
                                                        }
                                                    }
                                                }
                                            }
                                            dragActive = false
                                            railInsetAtGesture = null
                                        }
                                    }
                                }
                        )
                    }
                }
            }
        }

        // --- Выноска: строго пока палец зажат, исчезает мгновенно.
        if (dragActive) {
            val calloutSegment = segments.getOrNull(sector)
            if (calloutSegment != null) {
                // Выноска живёт в той же зоне, что и дорожка; её смещение
                // читается в фазе размещения через лямбду offset — без
                // рекомпозиции на каждый кадр перетаскивания.
                val calloutH = calloutHeightPx
                val railTopPx = with(density) { railTopInset.toPx() }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = CategoryScrubberLaneWidth + 10.dp),
                    contentAlignment = Alignment.TopEnd
                ) {
                    ScrubberCallout(
                        current = calloutSegment,
                        next = segments.getOrNull(sector + 1),
                        percent = (dragFraction * 100f).roundToInt(),
                        modifier = Modifier
                            .offset {
                                val laneH = laneHeightPx.toFloat().coerceAtLeast(1f)
                                val topPx = (
                                    railTopPx +
                                        dragFraction.coerceIn(0f, 1f) * laneH -
                                        calloutH * 0.5f
                                    ).coerceIn(
                                    railTopPx,
                                    (railTopPx + laneH - calloutH).coerceAtLeast(railTopPx)
                                )
                                IntOffset(0, topPx.roundToInt())
                            }
                            .onSizeChanged { calloutHeightPx = it.height }
                    )
                }
            }
        }
    }
}

/** Стили, где короткий тап по шкале переносит к категории строки. */
private fun segsStyleTapJump(style: ScrubberStyle): Boolean =
    style == ScrubberStyle.INDEX_PANEL

// ============================================================================
//  Геометрия
// ============================================================================

/**
 * Предвычисленная раскладка категорий в долях 0f..1f: границы сегментов,
 * центры и доли каждого товара (для полосок вариантов В и Г).
 */
private class ScrubberGeometry(
    val segments: List<CategorySegment>,
    val totalItems: Int,
    val sF: FloatArray,
    val eF: FloatArray,
    val cF: FloatArray,
    val itemF: FloatArray,
    val itemCat: IntArray
) {
    val count: Int get() = segments.size
}

private fun buildGeometry(segments: List<CategorySegment>): ScrubberGeometry {
    val totalItems = max(1, segments.sumOf { it.itemCount })
    val n = segments.size
    val sF = FloatArray(n)
    val eF = FloatArray(n)
    val cF = FloatArray(n)
    var consumed = 0
    segments.forEachIndexed { index, segment ->
        val start = consumed.toFloat() / totalItems
        val end = (consumed + segment.itemCount).toFloat() / totalItems
        sF[index] = start
        eF[index] = end
        cF[index] = (start + end) / 2f
        consumed += segment.itemCount
    }
    val itemCount = segments.sumOf { it.itemCount }
    val itemF = FloatArray(itemCount)
    val itemCat = IntArray(itemCount)
    var itemIndex = 0
    var base = 0
    segments.forEachIndexed { catIndex, segment ->
        for (i in 0 until segment.itemCount) {
            itemF[itemIndex] = (base + i).toFloat() / totalItems
            itemCat[itemIndex] = catIndex
            itemIndex++
        }
        base += segment.itemCount
    }
    return ScrubberGeometry(segments, totalItems, sF, eF, cF, itemF, itemCat)
}

/**
 * Расстановка подписей без наложений: прямые якоря раздвигаются на [gap],
 * прижимаются к нижней границе, затем при необходимости сдвигаются вниз.
 */
private fun resolveAnchors(
    anchors: FloatArray,
    gap: Float,
    top: Float,
    bottom: Float
): FloatArray {
    val n = anchors.size
    if (n == 0) return FloatArray(0)
    val order = anchors.indices.sortedBy { anchors[it] }
    val ys = FloatArray(n)
    for (pos in order.indices) {
        val idx = order[pos]
        ys[idx] = if (pos == 0) {
            anchors[idx]
        } else {
            max(anchors[idx], ys[order[pos - 1]] + gap)
        }
    }
    var limit = bottom
    for (pos in order.indices.reversed()) {
        val idx = order[pos]
        ys[idx] = min(ys[idx], limit)
        limit = ys[idx] - gap
    }
    var minY = Float.MAX_VALUE
    for (y in ys) if (y < minY) minY = y
    val over = top - minY
    if (over > 0f) {
        for (i in ys.indices) ys[i] += over
    }
    return ys
}

/** Центры строк панели-индекса (вариант Ж): равномерно по высоте. */
private fun rowCenters(count: Int, heightPx: Float, padPx: Float): FloatArray {
    if (count <= 0) return FloatArray(0)
    val top = padPx
    val bottom = heightPx - padPx
    return FloatArray(count) { index ->
        if (count == 1) (top + bottom) / 2f
        else top + (bottom - top) * index / (count - 1).toFloat()
    }
}

// ============================================================================
//  Общая физика: доля ↔ позиция списка
// ============================================================================

/** Границы группы в единицах Lazy-индекса: от её заголовка до следующей. */
private fun segmentSpan(
    segments: List<CategorySegment>,
    index: Int,
    totalLazyItems: Int
): Int {
    val start = segments[index].firstLazyIndex
    val nextFirst = if (index + 1 < segments.size) {
        segments[index + 1].firstLazyIndex
    } else {
        if (totalLazyItems > start) totalLazyItems else start + 1
    }
    return max(1, nextFirst - start)
}

/** Доля шкалы, где начинается сегмент, и его высота в долях 0f..1f. */
private fun segmentRange(
    segments: List<CategorySegment>,
    index: Int
): ClosedFloatingPointRange<Float> {
    val totalItems = max(1, segments.sumOf { it.itemCount })
    var consumed = 0
    segments.forEachIndexed { i, segment ->
        if (i == index) {
            val start = consumed / totalItems.toFloat()
            return start..(start + segment.itemCount.toFloat() / totalItems.toFloat())
        }
        consumed += segment.itemCount
    }
    return 0f..0f
}

/**
 * Непрерывная доля 0f..1f шкалы для позиции списка: доля внутри группы
 * считается по её реальному диапазону Lazy-индексов и маппится в высоту
 * сегмента, поэтому линза движется без прыжков на границах.
 */
private fun fractionForListPosition(
    listPosition: Float,
    segments: List<CategorySegment>,
    totalLazyItems: Int
): Float {
    if (segments.isEmpty()) return 0f
    segments.indices.forEach { index ->
        val span = segmentSpan(segments, index, totalLazyItems)
        val range = segmentRange(segments, index)
        val startIndex = segments[index].firstLazyIndex
        val endIndex = startIndex + span
        val isLast = index == segments.lastIndex
        if (listPosition < endIndex || isLast) {
            val inside = ((listPosition - startIndex) / span.toFloat()).coerceIn(0f, 1f)
            return (range.start + (range.endInclusive - range.start) * inside)
                .coerceIn(0f, 1f)
        }
    }
    return 0f
}

/** Доля 0f..1f → коэффициент волны: 1 на пике, 0 за радиусом действия. */
private fun waveForFraction(
    segmentCenter: Float,
    lensCenter: Float,
    trackHeightPx: Int,
    wavePx: Float
): Float {
    if (trackHeightPx <= 0 || wavePx <= 0f) return 0f
    val distancePx = abs(segmentCenter - lensCenter) * trackHeightPx
    if (distancePx >= wavePx) return 0f
    val phase = PI * (distancePx / wavePx).toDouble()
    return (0.5 * (1.0 + cos(phase))).toFloat().coerceIn(0f, 1f)
}

/** Индекс сектора под долей 0f..1f. */
private fun sectorForFraction(
    fraction: Float,
    segments: List<CategorySegment>
): Int {
    if (segments.isEmpty()) return -1
    val clamped = fraction.coerceIn(0f, 0.9999f)
    segments.indices.forEach { index ->
        val range = segmentRange(segments, index)
        if (clamped >= range.start && clamped < range.endInclusive) return index
    }
    return segments.lastIndex
}

/** Координата пальца переводится в долю высоты шкалы. */
private fun yToFraction(y: Float, trackHeightPx: Int): Float {
    if (trackHeightPx <= 0) return 0f
    return (y / trackHeightPx.toFloat()).coerceIn(0f, 1f)
}


// ============================================================================
//  Цвета категорий
// ============================================================================

/**
 * Цвет категории: оттенок акцента темы, повёрнутый на ±35° по кругу.
 * Полосатики и шипы получают различимые, но родственные цвета.
 */
private fun categoryColor(index: Int, count: Int): Color {
    val base = ArenaDesign.Accent
    if (count <= 1) return base
    val shift = (index.toFloat() / (count - 1) - 0.5f) * 70f
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(base.toArgb(), hsv)
    hsv[0] = (hsv[0] + shift + 360f) % 360f
    val argb = AndroidColor.HSVToColor(hsv)
    return Color(argb).copy(alpha = base.alpha)
}

// ============================================================================
//  Отрисовка: диспетчер и общие хелперы
// ============================================================================

private fun DrawScope.drawScrubberStyle(
    style: ScrubberStyle,
    geometry: ScrubberGeometry,
    lensFraction: Float,
    viewportFraction: Float,
    measurer: TextMeasurer
) {
    when (style) {
        ScrubberStyle.COMPACT_TAGS -> drawCompactTags(geometry, lensFraction, measurer)
        ScrubberStyle.RADAR_RAIL -> drawRadarRail(geometry, lensFraction, measurer)
        ScrubberStyle.GLASS_CAPSULE ->
            drawGlassCapsule(geometry, lensFraction, viewportFraction, measurer)
        ScrubberStyle.FAN_STRIPS ->
            drawFanStrips(geometry, lensFraction, viewportFraction, measurer)
        ScrubberStyle.BAR_MAP -> drawBarMap(geometry, lensFraction, viewportFraction, measurer)
        ScrubberStyle.INDEX_PANEL -> drawIndexPanel(geometry, lensFraction, measurer)
        ScrubberStyle.MINIMAL_TRACK -> Unit
    }
}

/**
 * Раскладка подписи без цвета и тени.
 *
 * `color` и `shadow` намеренно не входят в стиль: они не влияют ни на
 * геометрию, ни на размеры, зато входят в ключ кэша [rememberTextMeasurer].
 * Если передавать их здесь, каждая смена подсветки фокуса создавала бы новый
 * `TextLayoutResult` и выбивала из кэша все остальные подписи. Вместо этого
 * цвет и тень задаются в момент отрисовки — в [drawText] через `color`/
 * `shadow` параметры или в самом стиле при отрисовке.
 */
private fun TextMeasurer.measureMono(
    text: String,
    size: androidx.compose.ui.unit.TextUnit,
    maxWidthPx: Float,
    weight: FontWeight = FontWeight.Normal
): TextLayoutResult = measure(
    text = text,
    style = TextStyle(
        fontSize = size,
        fontFamily = ArenaDesign.Mono,
        fontWeight = weight
    ),
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    constraints = Constraints(maxWidth = maxWidthPx.toInt().coerceAtLeast(1))
)

/**
 * Подложка под подпись веера: компактная плашка по размеру текста в стиле
 * «Compact Tags» — тёмная заливка [backgroundAlpha] и тонкая рамка. Нужна,
 * чтобы подписи «Пептиды», «Ноотропы» читались поверх белых цифр ценников,
 * которые выезжают из-под правого края карточек при прокрутке.
 *
 * [right] — правый край плашки (подпись прижата к оси/панели справа),
 * [centerY] — вертикальный центр подписи.
 */
private fun DrawScope.drawFanLabelPlate(
    layout: TextLayoutResult,
    right: Float,
    centerY: Float,
    isFocus: Boolean,
    padH: Float = 3.dp.toPx(),
    padV: Float = 1.dp.toPx()
) {
    val plateW = layout.size.width + padH * 2
    val plateH = layout.size.height + padV * 2
    val left = right - plateW
    val top = centerY - plateH / 2f
    drawRect(
        color = ArenaDesign.Background.copy(alpha = 0.84f),
        topLeft = Offset(left, top),
        size = Size(plateW, plateH)
    )
    val borderColor = if (isFocus) {
        ArenaDesign.Accent.copy(alpha = 0.55f)
    } else {
        ArenaDesign.Border.copy(alpha = 0.55f)
    }
    drawRect(
        color = borderColor,
        topLeft = Offset(left, top),
        size = Size(plateW, plateH),
        style = Stroke(width = 1f)
    )
}

/** Вертикальная ось с градиентом и засечками. */
private fun DrawScope.drawAxis(x: Float, top: Float, bottom: Float, strong: Boolean) {
    val border = ArenaDesign.Border
    val accent = ArenaDesign.Accent
    val alpha = if (strong) 0.45f else 0.3f
    drawLine(
        color = border.copy(alpha = alpha),
        start = Offset(x, top),
        end = Offset(x, top + (bottom - top) * 0.08f),
        strokeWidth = 1.dp.toPx()
    )
    drawLine(
        color = border.copy(alpha = alpha + 0.05f),
        start = Offset(x, top + (bottom - top) * 0.08f),
        end = Offset(x, bottom - (bottom - top) * 0.08f),
        strokeWidth = 1.dp.toPx()
    )
    drawLine(
        color = border.copy(alpha = alpha),
        start = Offset(x, bottom - (bottom - top) * 0.08f),
        end = Offset(x, bottom),
        strokeWidth = 1.dp.toPx()
    )
    if (ArenaDesign.Glow > 0f) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.05f), Color.Transparent),
                center = Offset(x, (top + bottom) / 2f),
                radius = (bottom - top) / 2f
            ),
            radius = (bottom - top) / 2f,
            center = Offset(x, (top + bottom) / 2f)
        )
    }
}

/** Мягкий неоновый ореол под точкой/курсором. */
private fun DrawScope.drawHalo(center: Offset, radius: Float, color: Color, alpha: Float) {
    if (alpha <= 0f) return
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(color.copy(alpha = alpha), Color.Transparent),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
}

// ============================================================================
//  Вариант А · Compact Tags: все подписи + волна расширения
// ============================================================================

private fun DrawScope.drawCompactTags(
    geometry: ScrubberGeometry,
    lensFraction: Float,
    measurer: TextMeasurer
) {
    val h = size.height
    val w = size.width
    val accent = ArenaDesign.Accent
    val basePx = SegmentBaseWidth.toPx()
    val peakPx = SegmentPeakWidth.toPx()
    val lensPx = LensWidth.toPx()
    val wavePx = WaveRadius.toPx()
    val gap = 1.5.dp.toPx()

    val lensCenter = lensFraction.coerceIn(0f, 1f)
    val lensTop = lensCenter * h
    val focus = sectorForFraction(lensCenter, geometry.segments)

    // Подложка видимости — без рамки, почти прозрачная.
    val lensHeight = max(12.dp.toPx(), h * 0.10f)
    val lensY = (lensTop - lensHeight / 2f).coerceIn(0f, max(0f, h - lensHeight))
    drawRect(
        color = accent.copy(alpha = 0.09f),
        topLeft = Offset(w - 10.dp.toPx() - lensPx, lensY),
        size = Size(lensPx, lensHeight)
    )

    val segRight = w - 11.dp.toPx()
    for (index in geometry.segments.indices) {
        val top = geometry.sF[index] * h + 0.75.dp.toPx()
        val bottom = geometry.eF[index] * h - 0.75.dp.toPx() - gap
        if (bottom <= top) continue
        val centerF = ((top + bottom) / 2f) / h
        val wave = waveForFraction(centerF, lensCenter, h.toInt(), wavePx)
        val width = basePx + (peakPx - basePx) * wave
        val inLens = top < lensY + lensHeight && bottom > lensY
        val alpha = when {
            index == focus -> 0.52f
            inLens -> 0.30f
            else -> 0.30f
        }
        drawRect(
            color = accent.copy(alpha = alpha),
            topLeft = Offset(segRight - width, top),
            size = Size(width, bottom - top)
        )
    }

    // Все категории подписаны микро-плашками слева от шкалы.
    val anchors = FloatArray(geometry.count) { geometry.cF[it] * h }
    val ys = resolveAnchors(
        anchors = anchors,
        gap = 15.dp.toPx(),
        top = 6.dp.toPx(),
        bottom = h - 6.dp.toPx()
    )
    val platePadH = 4.dp.toPx()
    val platePadV = 2.5.dp.toPx()
    val plateRight = w - 28.dp.toPx()
    val maxText = 62.dp.toPx()
    for (index in geometry.segments.indices) {
        val isFocus = index == focus
        val inLens = anchors[index] in (lensY - 14.dp.toPx())..(lensY + lensHeight + 14.dp.toPx())
        val color = when {
            isFocus -> ArenaDesign.TextPrimary
            inLens -> ArenaDesign.TextMuted
            else -> ArenaDesign.TextMuted.copy(alpha = 0.75f)
        }
        val layout = measurer.measureMono(
            text = geometry.segments[index].railLabel,
            size = 7.3.sp,
            maxWidthPx = maxText
        )
        val plateW = layout.size.width + platePadH * 2
        val plateH = layout.size.height + platePadV * 2
        val left = plateRight - plateW
        val top = ys[index] - plateH / 2f
        drawRect(
            color = ArenaDesign.Background.copy(alpha = 0.78f),
            topLeft = Offset(left, top),
            size = Size(plateW, plateH)
        )
        drawRect(
            color = if (isFocus) accent.copy(alpha = 0.6f) else ArenaDesign.Border.copy(alpha = 0.5f),
            topLeft = Offset(left, top),
            size = Size(plateW, plateH),
            style = Stroke(width = 1f)
        )
        // Тонкая выноска-лучик от плашки к шкале.
        drawLine(
            color = if (isFocus) accent.copy(alpha = 0.7f) else ArenaDesign.Border.copy(alpha = 0.45f),
            start = Offset(left + plateW, ys[index]),
            end = Offset(left + plateW + 5.dp.toPx(), ys[index]),
            strokeWidth = 1f
        )
        drawText(
            textLayoutResult = layout,
            color = color,
            topLeft = Offset(left + platePadH, top + platePadV)
        )
    }
}

// ============================================================================
//  Вариант Б · Radar Rail: ось, засечки, веер из трёх категорий
// ============================================================================

private fun DrawScope.drawRadarRail(
    geometry: ScrubberGeometry,
    lensFraction: Float,
    measurer: TextMeasurer
) {
    val h = size.height
    val w = size.width
    val accent = ArenaDesign.Accent
    val axisX = w - 20.dp.toPx()
    val lensY = (lensFraction.coerceIn(0f, 1f) * h).coerceIn(10.dp.toPx(), h - 10.dp.toPx())
    val focus = sectorForFraction(lensFraction, geometry.segments)

    drawAxis(axisX, 2.dp.toPx(), h - 2.dp.toPx(), strong = true)

    // Засечки границ категорий.
    for (index in geometry.segments.indices) {
        val y = geometry.sF[index] * h
        val isFocusBorder = index == focus
        drawLine(
            color = if (isFocusBorder) accent.copy(alpha = 0.65f) else ArenaDesign.Border.copy(alpha = 0.4f),
            start = Offset(axisX - if (isFocusBorder) 7.dp.toPx() else 5.dp.toPx(), y),
            end = Offset(axisX + if (isFocusBorder) 5.dp.toPx() else 4.dp.toPx(), y),
            strokeWidth = if (isFocusBorder) 1.5f else 1f
        )
    }

    // Точки остальных категорий.
    for (index in geometry.segments.indices) {
        if (abs(index - focus) <= 1) continue
        drawCircle(
            color = ArenaDesign.TextMuted.copy(alpha = 0.45f),
            radius = 1.5.dp.toPx(),
            center = Offset(axisX, geometry.cF[index] * h)
        )
    }

    // Веер: активная категория и её соседи разъезжаются от линзы.
    val spread = FanSpread.toPx()
    val fanTargets = fanTargetsFor(focus, geometry, lensY, spread, h, fanEdgePx())
    val maxLabel = 52.dp.toPx()
    for (index in geometry.segments.indices) {
        val target = fanTargets[index]
        if (target == null) continue
        val isFocus = index == focus
        val size = if (isFocus) 10.sp else 8.5.sp
        val alpha = if (isFocus) 1f else 0.62f
        val color = if (isFocus) {
            ArenaDesign.TextPrimary
        } else {
            ArenaDesign.TextMuted.copy(alpha = alpha + 0.2f)
        }
        val shadow = if (isFocus) {
            Shadow(color = accent.copy(alpha = 0.35f), blurRadius = 10f)
        } else {
            null
        }
        val layout = measurer.measureMono(
            text = geometry.segments[index].railLabel,
            size = size,
            maxWidthPx = maxLabel,
            weight = if (isFocus) FontWeight.Bold else FontWeight.Normal
        )
        // Плашка под подписью: веер не сливается с ценами товаров справа.
        val labelRight = axisX - 7.dp.toPx()
        drawFanLabelPlate(
            layout = layout,
            right = labelRight,
            centerY = target,
            isFocus = isFocus
        )
        drawText(
            textLayoutResult = layout,
            color = color,
            shadow = shadow,
            topLeft = Offset(
                labelRight - layout.size.width,
                target - layout.size.height / 2f
            )
        )
        if (!isFocus) {
            drawCircle(
                color = accent.copy(alpha = 0.35f),
                radius = 1.5.dp.toPx(),
                center = Offset(axisX, target)
            )
        }
    }

    // Курсор-точка с ореолом.
    drawHalo(
        center = Offset(axisX, lensY),
        radius = 26.dp.toPx(),
        color = accent,
        alpha = 0.16f + 0.06f * ArenaDesign.Glow
    )
    drawHalo(
        center = Offset(axisX, lensY),
        radius = 12.dp.toPx(),
        color = accent,
        alpha = 0.10f
    )
    drawCircle(color = accent, radius = 3.dp.toPx(), center = Offset(axisX, lensY))
}

/** Отступ сверху/снизу веера в пикселях (12.dp при текущей плотности). */
private fun DrawScope.fanEdgePx(): Float = 12.dp.toPx()

/** Цели веера: активная на линзе, соседи на ±spread, остальные — null. */
private fun fanTargetsFor(
    focus: Int,
    geometry: ScrubberGeometry,
    lensY: Float,
    spread: Float,
    heightPx: Float,
    edgePx: Float
): Array<Float?> {
    val targets = arrayOfNulls<Float>(geometry.count)
    if (focus !in geometry.segments.indices) return targets
    var centerY = lensY
    var top = centerY - spread
    var bottom = centerY + spread
    if (top < edgePx) {
        val shift = edgePx - top
        centerY += shift
        top += shift
        bottom += shift
    }
    if (bottom > heightPx - edgePx) {
        val shift = bottom - (heightPx - edgePx)
        centerY -= shift
        top -= shift
        bottom -= shift
    }
    targets[focus] = centerY
    if (focus - 1 >= 0) targets[focus - 1] = top
    if (focus + 1 < geometry.count) targets[focus + 1] = bottom
    return targets
}

// ============================================================================
//  Вариант В · Glass Capsule Map: стеклянная карта с полосками товаров
// ============================================================================

private fun DrawScope.drawGlassCapsule(
    geometry: ScrubberGeometry,
    lensFraction: Float,
    viewportFraction: Float,
    measurer: TextMeasurer
) {
    val h = size.height
    val w = size.width
    val accent = ArenaDesign.Accent
    val surface = ArenaDesign.Surface
    val background = ArenaDesign.Background

    val capsuleRight = w - 12.dp.toPx()
    val capsuleLeft = capsuleRight - CapsuleWidth.toPx()
    val capsuleH = (CapsuleWidth.toPx() - 2.dp.toPx())
    val capsuleSize = Size(capsuleH, h)
    val corner = CornerRadius(9.dp.toPx())

    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(surface.copy(alpha = 0.55f), background.copy(alpha = 0.6f)),
            start = Offset(capsuleLeft, 0f),
            end = Offset(capsuleRight, h)
        ),
        topLeft = Offset(capsuleLeft, 0f),
        size = capsuleSize,
        cornerRadius = corner
    )
    drawRoundRect(
        color = ArenaDesign.Border.copy(alpha = 0.18f),
        topLeft = Offset(capsuleLeft, 0f),
        size = capsuleSize,
        cornerRadius = corner,
        style = Stroke(width = 1f)
    )
    drawLine(
        color = Color.White.copy(alpha = 0.14f),
        start = Offset(capsuleLeft + 8.dp.toPx(), 1f),
        end = Offset(capsuleRight - 8.dp.toPx(), 1f),
        strokeWidth = 1f
    )

    val pad = 7.dp.toPx()
    val use = max(10f, h - pad * 2)
    val viewH = max(10.dp.toPx(), viewportFraction * use)
    val viewTop = (pad + lensFraction.coerceIn(0f, 1f) * use - viewH / 2f)
        .coerceIn(pad, max(pad, pad + use - viewH))

    // Заливка окна экрана: верх и низ — светлее.
    drawRoundRect(
        color = accent.copy(alpha = 0.13f),
        topLeft = Offset(capsuleLeft + 3.dp.toPx(), viewTop),
        size = Size(capsuleH - 6.dp.toPx(), viewH),
        cornerRadius = CornerRadius(3.dp.toPx())
    )
    drawLine(
        color = accent.copy(alpha = 0.42f),
        start = Offset(capsuleLeft + 3.dp.toPx(), viewTop),
        end = Offset(capsuleRight - 3.dp.toPx(), viewTop),
        strokeWidth = 1.5f
    )
    drawLine(
        color = accent.copy(alpha = 0.42f),
        start = Offset(capsuleLeft + 3.dp.toPx(), viewTop + viewH),
        end = Offset(capsuleRight - 3.dp.toPx(), viewTop + viewH),
        strokeWidth = 1.5f
    )

    // Разделители категорий.
    for (index in geometry.segments.indices) {
        val y = pad + geometry.sF[index] * use
        drawLine(
            color = ArenaDesign.Border.copy(alpha = 0.35f),
            start = Offset(capsuleLeft + 4.dp.toPx(), y),
            end = Offset(capsuleRight - 4.dp.toPx(), y),
            strokeWidth = 1f
        )
    }

    // Микро-полоски товаров в цвете категории.
    val barRight = capsuleRight - 5.dp.toPx()
    val barW = 11.dp.toPx()
    val barH = 1.5.dp.toPx()
    for (i in geometry.itemF.indices) {
        val y = pad + geometry.itemF[i] * use
        val inWindow = y >= viewTop && y <= viewTop + viewH
        val color = categoryColor(geometry.itemCat[i], geometry.count)
        drawRect(
            color = color.copy(alpha = if (inWindow) 0.95f else 0.3f),
            topLeft = Offset(barRight - barW, y),
            size = Size(barW, barH)
        )
    }

    // Ярлыки категорий слева внутри капсулы.
    val anchors = FloatArray(geometry.count) { pad + geometry.cF[it] * use }
    val ys = resolveAnchors(anchors, 13.dp.toPx(), 4.dp.toPx(), h - 4.dp.toPx())
    val focus = sectorForFraction(lensFraction, geometry.segments)
    val tickX = capsuleLeft + 6.dp.toPx()
    val textLeft = capsuleLeft + 10.dp.toPx()
    val maxWidth = barRight - barW - 4.dp.toPx() - textLeft
    for (index in geometry.segments.indices) {
        val inWindow = anchors[index] >= viewTop && anchors[index] <= viewTop + viewH
        val isFocus = index == focus
        val color = when {
            isFocus -> ArenaDesign.TextPrimary
            inWindow -> ArenaDesign.TextPrimary.copy(alpha = 0.85f)
            else -> ArenaDesign.TextMuted.copy(alpha = 0.7f)
        }
        drawRect(
            color = categoryColor(index, geometry.count).copy(
                alpha = if (inWindow) 1f else 0.7f
            ),
            topLeft = Offset(tickX, ys[index] - 4.dp.toPx()),
            size = Size(2.dp.toPx(), 8.dp.toPx())
        )
        val layout = measurer.measureMono(
            text = geometry.segments[index].railLabel,
            size = 6.8.sp,
            maxWidthPx = max(10f, maxWidth)
        )
        drawText(
            textLayoutResult = layout,
            color = color,
            shadow = if (isFocus) {
                Shadow(accent.copy(alpha = 0.4f), blurRadius = 8f)
            } else {
                null
            },
            topLeft = Offset(textLeft, ys[index] - layout.size.height / 2f)
        )
    }
}

// ============================================================================
//  Вариант Г · Fan + Strips: веер из Б поверх полосок из В
// ============================================================================

private fun DrawScope.drawFanStrips(
    geometry: ScrubberGeometry,
    lensFraction: Float,
    viewportFraction: Float,
    measurer: TextMeasurer
) {
    val h = size.height
    val w = size.width
    val accent = ArenaDesign.Accent
    val panelRight = w - 4.dp.toPx()
    val panelWidth = CapsuleWidth.toPx()
    val panelLeft = panelRight - panelWidth
    val corner = CornerRadius(8.dp.toPx())

    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                ArenaDesign.Surface.copy(alpha = 0.36f),
                ArenaDesign.Background.copy(alpha = 0.42f)
            ),
            start = Offset(panelLeft, 0f),
            end = Offset(panelRight, h)
        ),
        topLeft = Offset(panelLeft, 0f),
        size = Size(panelWidth, h),
        cornerRadius = corner
    )
    drawRoundRect(
        color = ArenaDesign.Border.copy(alpha = 0.12f),
        topLeft = Offset(panelLeft, 0f),
        size = Size(panelWidth, h),
        cornerRadius = corner,
        style = Stroke(width = 1f)
    )

    val pad = 6.dp.toPx()
    val use = max(8f, h - pad * 2)
    val viewTop = pad + (lensFraction.coerceIn(0f, 1f) * use -
        viewportFraction * use / 2f).coerceIn(0f, use * (1f - viewportFraction))
    val viewH = viewportFraction * use

    for (index in geometry.segments.indices) {
        val y = pad + geometry.sF[index] * use
        drawLine(
            color = ArenaDesign.Border.copy(alpha = 0.28f),
            start = Offset(panelLeft + 6.dp.toPx(), y),
            end = Offset(panelRight - 6.dp.toPx(), y),
            strokeWidth = 1f
        )
    }

    val stripRight = panelRight - 7.dp.toPx()
    val stripW = 8.dp.toPx()
    val stripH = 1.5.dp.toPx()
    for (i in geometry.itemF.indices) {
        val y = pad + geometry.itemF[i] * use
        val inWindow = y >= viewTop && y <= viewTop + viewH
        drawRect(
            color = categoryColor(geometry.itemCat[i], geometry.count)
                .copy(alpha = if (inWindow) 0.9f else 0.26f),
            topLeft = Offset(stripRight - stripW, y),
            size = Size(stripW, stripH)
        )
    }

    val focus = sectorForFraction(lensFraction, geometry.segments)
    val lensY = (lensFraction.coerceIn(0f, 1f) * h).coerceIn(10.dp.toPx(), h - 10.dp.toPx())
    val targets = fanTargetsFor(focus, geometry, lensY, (FanSpread - 2.dp).toPx(), h, fanEdgePx())
    val maxLabel = 52.dp.toPx()
    for (index in geometry.segments.indices) {
        val target = targets[index] ?: continue
        val isFocus = index == focus
        val color = if (isFocus) ArenaDesign.TextPrimary else ArenaDesign.TextMuted
        val layout = measurer.measureMono(
            text = geometry.segments[index].railLabel,
            size = if (isFocus) 10.sp else 8.5.sp,
            maxWidthPx = maxLabel,
            weight = if (isFocus) FontWeight.Bold else FontWeight.Normal
        )
        // Та же плашка, что в «Радаре»: подпись поверх полосок товаров
        // и ценников читается без «просвечивания» белых цифр.
        val labelRight = panelLeft - 6.dp.toPx()
        drawFanLabelPlate(
            layout = layout,
            right = labelRight,
            centerY = target,
            isFocus = isFocus
        )
        drawText(
            textLayoutResult = layout,
            color = color.copy(alpha = if (isFocus) 1f else 0.75f),
            shadow = if (isFocus) {
                Shadow(accent.copy(alpha = 0.4f), blurRadius = 10f)
            } else {
                null
            },
            topLeft = Offset(
                labelRight - layout.size.width,
                target - layout.size.height / 2f
            )
        )
    }

    // Курсор у правого края панели.
    drawRect(
        color = accent,
        topLeft = Offset(panelRight - 3.dp.toPx(), lensY - 6.5.dp.toPx()),
        size = Size(3.dp.toPx(), 13.dp.toPx())
    )
    if (ArenaDesign.Glow > 0f) {
        drawRect(
            color = accent.copy(alpha = 0.25f),
            topLeft = Offset(panelRight - 5.dp.toPx(), lensY - 9.dp.toPx()),
            size = Size(7.dp.toPx(), 18.dp.toPx())
        )
    }
}

// ============================================================================
//  Вариант Д · Bar Map: шипы слева от оси, счётчики справа
// ============================================================================

private fun DrawScope.drawBarMap(
    geometry: ScrubberGeometry,
    lensFraction: Float,
    viewportFraction: Float,
    measurer: TextMeasurer
) {
    val h = size.height
    val w = size.width
    val accent = ArenaDesign.Accent
    val axisX = 42.dp.toPx()
    val focus = sectorForFraction(lensFraction, geometry.segments)

    drawAxis(axisX, 4.dp.toPx(), h - 4.dp.toPx(), strong = false)

    val anchors = FloatArray(geometry.count) { geometry.cF[it] * h }
    val ys = resolveAnchors(anchors, 15.dp.toPx(), 10.dp.toPx(), h - 10.dp.toPx())

    val viewTopF = (lensFraction.coerceIn(0f, 1f) - viewportFraction / 2f).coerceIn(
        0f,
        (1f - viewportFraction).coerceAtLeast(0f)
    )
    val viewBottomF = viewTopF + viewportFraction

    var maxCount = 1
    geometry.segments.forEach { if (it.itemCount > maxCount) maxCount = it.itemCount }

    val labelMax = 38.dp.toPx()
    for (index in geometry.segments.indices) {
        val segment = geometry.segments[index]
        val isFocus = index == focus
        val inWindow = geometry.cF[index] in viewTopF..viewBottomF

        if (inWindow) {
            drawRoundRect(
                color = accent.copy(alpha = 0.055f),
                topLeft = Offset(2.dp.toPx(), ys[index] - 7.5.dp.toPx()),
                size = Size(CategoryScrubberLaneWidth.toPx() - 12.dp.toPx(), 15.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx())
            )
        }

        // Шип: длина пропорциональна числу позиций.
        val spikeW = max(3.dp.toPx(), 26.dp.toPx() * segment.itemCount / maxCount.toFloat())
        drawRect(
            color = categoryColor(index, geometry.count).copy(
                alpha = if (isFocus) 0.95f else if (inWindow) 0.62f else 0.3f
            ),
            topLeft = Offset(axisX, ys[index] - 1.5.dp.toPx()),
            size = Size(spikeW, 3.dp.toPx())
        )

        val labelColor = when {
            isFocus -> ArenaDesign.TextPrimary
            inWindow -> ArenaDesign.TextMuted
            else -> ArenaDesign.TextMuted.copy(alpha = 0.72f)
        }
        val layout = measurer.measureMono(
            text = segment.railLabel,
            size = 6.9.sp,
            maxWidthPx = labelMax,
            weight = if (isFocus) FontWeight.Bold else FontWeight.Normal
        )
        drawText(
            textLayoutResult = layout,
            color = labelColor,
            topLeft = Offset(2.dp.toPx(), ys[index] - layout.size.height / 2f)
        )
        val number = measurer.measureMono(
            text = segment.itemCount.toString(),
            size = 6.4.sp,
            maxWidthPx = 14.dp.toPx()
        )
        drawText(
            textLayoutResult = number,
            color = if (isFocus) accent else ArenaDesign.TextMuted.copy(alpha = 0.65f),
            topLeft = Offset(
                w - 30.dp.toPx(),
                ys[index] - number.size.height / 2f
            )
        )
    }
}

// ============================================================================
//  Вариант Ж · Index Panel: панель-индекс, тап по строке
// ============================================================================

private fun DrawScope.drawIndexPanel(
    geometry: ScrubberGeometry,
    lensFraction: Float,
    measurer: TextMeasurer
) {
    val h = size.height
    val w = size.width
    val accent = ArenaDesign.Accent
    val panelLeft = 6.dp.toPx()
    val panelRight = w - 6.dp.toPx()
    val panelWidth = max(20f, panelRight - panelLeft)
    val corner = CornerRadius(9.dp.toPx())

    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                ArenaDesign.Surface.copy(alpha = 0.55f),
                ArenaDesign.Background.copy(alpha = 0.62f)
            ),
            start = Offset(panelLeft, 0f),
            end = Offset(panelRight, h)
        ),
        topLeft = Offset(panelLeft, 0f),
        size = Size(panelWidth, h),
        cornerRadius = corner
    )
    drawRoundRect(
        color = ArenaDesign.Border.copy(alpha = 0.16f),
        topLeft = Offset(panelLeft, 0f),
        size = Size(panelWidth, h),
        cornerRadius = corner,
        style = Stroke(width = 1f)
    )

    val focus = sectorForFraction(lensFraction, geometry.segments)
    val rowY = rowCenters(geometry.count, h, 13.dp.toPx())
    val rowH = 22.dp.toPx()
    val maxLabel = panelWidth - 30.dp.toPx()

    for (index in geometry.segments.indices) {
        val isFocus = index == focus
        val centerY = rowY[index]
        if (isFocus) {
            drawRoundRect(
                color = accent.copy(alpha = 0.08f),
                topLeft = Offset(panelLeft + 4.dp.toPx(), centerY - rowH / 2f),
                size = Size(panelWidth - 8.dp.toPx(), rowH),
                cornerRadius = CornerRadius(4.dp.toPx())
            )
        }
        // Маркер категории слева + курсор окна у активной строки.
        drawCircle(
            color = categoryColor(index, geometry.count).copy(
                alpha = if (isFocus) 1f else 0.8f
            ),
            radius = 2.dp.toPx(),
            center = Offset(panelLeft + 9.dp.toPx(), centerY)
        )
        if (isFocus) {
            drawRoundRect(
                color = accent,
                topLeft = Offset(panelLeft - 1.dp.toPx(), centerY - 8.5.dp.toPx()),
                size = Size(3.dp.toPx(), 17.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx())
            )
            if (ArenaDesign.Glow > 0f) {
                drawHalo(
                    center = Offset(panelLeft, centerY),
                    radius = 12.dp.toPx(),
                    color = accent,
                    alpha = 0.35f
                )
            }
        }
        val label = measurer.measureMono(
            text = geometry.segments[index].railLabel,
            size = 7.2.sp,
            maxWidthPx = maxLabel,
            weight = if (isFocus) FontWeight.SemiBold else FontWeight.Normal
        )
        drawText(
            textLayoutResult = label,
            color = if (isFocus) ArenaDesign.TextPrimary else ArenaDesign.TextMuted,
            topLeft = Offset(panelLeft + 15.dp.toPx(), centerY - label.size.height / 2f)
        )
        val number = measurer.measureMono(
            text = geometry.segments[index].itemCount.toString(),
            size = 6.6.sp,
            maxWidthPx = 12.dp.toPx()
        )
        drawText(
            textLayoutResult = number,
            color = if (isFocus) {
                accent.copy(alpha = 0.9f)
            } else {
                ArenaDesign.TextMuted.copy(alpha = 0.6f)
            },
            topLeft = Offset(
                panelRight - 6.dp.toPx() - number.size.width,
                centerY - number.size.height / 2f
            )
        )
    }
}

// ============================================================================
//  Вариант Е · Minimal Track: горизонтальный трек у нижнего края
// ============================================================================

private fun DrawScope.drawMinimalTrack(
    geometry: ScrubberGeometry,
    lensFraction: Float,
    viewportFraction: Float,
    measurer: TextMeasurer
) {
    val w = size.width
    val h = size.height
    val accent = ArenaDesign.Accent
    val left = 6.dp.toPx()
    val right = w - 6.dp.toPx()
    val trackW = max(10f, right - left)
    val trackH = 3.dp.toPx()
    val trackY = h - 12.dp.toPx()

    // Основа трека.
    drawRoundRect(
        color = ArenaDesign.Border.copy(alpha = 0.5f),
        topLeft = Offset(left, trackY - trackH / 2f),
        size = Size(trackW, trackH),
        cornerRadius = CornerRadius(2.dp.toPx())
    )
    val focus = sectorForFraction(lensFraction, geometry.segments)
    for (index in geometry.segments.indices) {
        val x = left + geometry.sF[index] * trackW
        val segW = max(1.5.dp.toPx(), (geometry.eF[index] - geometry.sF[index]) * trackW)
        val isFocus = index == focus
        drawRoundRect(
            color = categoryColor(index, geometry.count).copy(
                alpha = if (isFocus) 0.95f else 0.3f
            ),
            topLeft = Offset(x, trackY - trackH / 2f),
            size = Size(segW, trackH),
            cornerRadius = CornerRadius(1.5.dp.toPx())
        )
    }

    // Видимое окно — тонкая подложка под трек.
    val viewX = left + (lensFraction.coerceIn(0f, 1f) - viewportFraction / 2f)
        .coerceIn(0f, (1f - viewportFraction).coerceAtLeast(0f)) * trackW
    val viewW = max(6.dp.toPx(), viewportFraction * trackW)
    drawRoundRect(
        color = accent.copy(alpha = 0.07f),
        topLeft = Offset(viewX, trackY - 7.dp.toPx()),
        size = Size(viewW, 14.dp.toPx()),
        cornerRadius = CornerRadius(3.dp.toPx())
    )

    // Курсор.
    val cursorX = left + lensFraction.coerceIn(0f, 1f) * trackW
    drawHalo(
        center = Offset(cursorX, trackY),
        radius = 14.dp.toPx(),
        color = accent,
        alpha = 0.3f + 0.1f * ArenaDesign.Glow
    )
    drawRoundRect(
        color = accent,
        topLeft = Offset(cursorX - 2.5.dp.toPx(), trackY - 10.dp.toPx()),
        size = Size(5.dp.toPx(), 20.dp.toPx()),
        cornerRadius = CornerRadius(2.dp.toPx())
    )

    // Подпись активной категории над курсором.
    val segment = geometry.segments.getOrNull(focus) ?: return
    val layout = measurer.measureMono(
        text = segment.railLabel,
        size = 8.sp,
        maxWidthPx = 90.dp.toPx(),
        weight = FontWeight.SemiBold
    )
    val labelX = (cursorX - layout.size.width / 2f)
        .coerceIn(left, max(left, right - layout.size.width))
    drawText(
        textLayoutResult = layout,
        color = ArenaDesign.TextPrimary,
        topLeft = Offset(labelX, trackY - 22.dp.toPx())
    )
}

// ============================================================================
//  Кнопки и выноска
// ============================================================================

/**
 * Кнопка «Наверх»: компактный квадрат 38.dp со стрелкой. Появляется,
 * когда список ушёл дальше трёх элементов, и плавно возвращает в начало.
 */
@Composable
fun ScrollToTopButton(
    listState: LazyListState,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val visible = listState.firstVisibleItemIndex > 3
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(ArenaDesign.Surface)
                .border(
                    1.dp,
                    ArenaDesign.Accent.copy(alpha = 0.5f),
                    RoundedCornerShape(4.dp)
                )
                .clickable { scope.launch { listState.animateScrollToItem(0) } },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "↑",
                color = ArenaDesign.Accent,
                fontSize = 16.sp,
                fontFamily = ArenaDesign.Mono
            )
        }
    }
}

/**
 * Выноска: полное название категории, счётчик позиций, процент шкалы и
 * следующая категория. Показывается только на зажатии шкалы и исчезает
 * мгновенно при отпускании пальца.
 */
@Composable
private fun ScrubberCallout(
    current: CategorySegment,
    next: CategorySegment?,
    percent: Int,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .widthIn(min = 120.dp, max = 196.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(ArenaDesign.Surface.copy(alpha = 0.96f))
            .border(1.dp, ArenaDesign.Border, RoundedCornerShape(4.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp)
    ) {
        androidx.compose.foundation.layout.Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .border(
                        1.dp,
                        ArenaDesign.Accent.copy(alpha = 0.45f),
                        RoundedCornerShape(2.dp)
                    )
                    .background(
                        ArenaDesign.Accent.copy(alpha = 0.10f),
                        RoundedCornerShape(2.dp)
                    )
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text(
                    text = current.railLabel,
                    color = ArenaDesign.Accent,
                    fontSize = 8.sp,
                    fontFamily = ArenaDesign.Mono,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = "${current.itemCount} поз.",
                color = ArenaDesign.TextMuted,
                fontSize = 8.sp,
                fontFamily = ArenaDesign.Mono,
                maxLines = 1
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "$percent%",
                color = ArenaDesign.TextMuted,
                fontSize = 8.sp,
                fontFamily = ArenaDesign.Mono,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = current.name,
            color = ArenaDesign.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(5.dp))
        Text(
            text = if (next != null) "Далее: ${next.name}" else "Далее: конец списка",
            color = ArenaDesign.TextMuted,
            fontSize = 8.5.sp,
            fontFamily = ArenaDesign.Mono,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ============================================================================
//  Звук
// ============================================================================

/**
 * Синтезированный механический щелчок: 10 мс шума с экспоненциальным
 * затуханием в AudioTrack MODE_STATIC. Внешних файлов нет, трек один на
 * экран и освобождается в onDispose.
 */
@Composable
private fun rememberClickPlayer(): ClickPlayer {
    val player = remember { ClickPlayer() }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    return player
}

/** Проигрыватель микро-щелчка. */
private class ClickPlayer {

    private var track: AudioTrack? = null
    private var released = false

    fun play() {
        if (released) return
        val engine = track ?: create().also { track = it }
        try {
            engine.stop()
            engine.reloadStaticData()
            engine.play()
        } catch (ignored: IllegalStateException) {
            // Трек в некорректном состоянии — просто молчим.
        }
    }

    fun release() {
        released = true
        try {
            track?.release()
        } catch (ignored: Exception) {
        }
        track = null
    }

    private fun create(): AudioTrack {
        val sampleRate = 44_100
        val samples = synthesizeClick(sampleRate)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(samples.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
            .also { it.write(samples, 0, samples.size) }
    }

    /** 10 мс шума с быстрым затуханием — короткий «клац». */
    private fun synthesizeClick(sampleRate: Int): ShortArray {
        val length = sampleRate / 100
        val result = ShortArray(length)
        val random = Random(7L)
        for (index in 0 until length) {
            val decay = exp(-9.0 * index / length).toFloat()
            val noise = (random.nextFloat() * 2f - 1f) * decay
            result[index] = (noise * 0.22f * Short.MAX_VALUE).toInt().toShort()
        }
        return result
    }
}
