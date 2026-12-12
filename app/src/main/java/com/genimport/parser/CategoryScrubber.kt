package com.genimport.parser

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.PI
import kotlin.math.max

/**
 * Один сегмент карты категорий: имя группы, число товаров и Lazy-индекс
 * первого элемента этой группы в каталоге (по нему идёт прокрутка).
 */
data class CategorySegment(
    val name: String,
    val itemCount: Int,
    val firstLazyIndex: Int
)

/** Пауза после остановки прокрутки, через которую скраббер прячется. */
private const val HIDE_DELAY_MS = 1_200L

/** Ширина сегмента вдали от линзы и на пике «волны». */
private val SegmentBaseWidth = 4.dp
private val SegmentPeakWidth = 11.dp

/** Ширина сплошной подложки видимости: покрывает расширенные сегменты. */
private val LensWidth = 13.dp

/** Радиус «волны расширения» (Dock-эффект). */
private val WaveRadius = 75.dp

/** Насколько выноска уходит влево от правого края шкалы. */
private val CalloutShift = 168.dp

/** Подпись категории: не шире этого значения и не мельче этого сегмента. */
private val LabelMaxWidth = 72.dp
private val LabelMinSegmentHeight = 11.dp

/**
 * Тактильный секторизованный скроллер-карта категорий.
 *
 * Шкала прижата к правому краю и занимает 85% высоты экрана. Сегменты
 * пропорциональны количеству товаров; линза едет непрерывно, один-к-одному
 * со скроллом списка, а перетаскивание пальцем ведёт каталог по каждому
 * товару, а не только по заголовкам групп.
 * При смене сектора — виброотклик и/или синтезированный микро-щелчок,
 * если они включены в [AppSettings].
 */
@Composable
fun CategoryScrubber(
    listState: LazyListState,
    segments: List<CategorySegment>,
    modifier: Modifier = Modifier
) {
    if (segments.isEmpty()) return

    var dragActive by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }

    // Появление во время прокрутки и скрытие через 1200 мс после остановки.
    LaunchedEffect(listState.isScrollInProgress, dragActive) {
        if (listState.isScrollInProgress || dragActive) {
            visible = true
        } else {
            delay(HIDE_DELAY_MS)
            visible = false
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInHorizontally(initialOffsetX = { it }),
        exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it }),
        modifier = modifier
    ) {
        ScrubberTrack(
            listState = listState,
            segments = segments,
            onDragActiveChange = { dragActive = it }
        )
    }
}

/**
 * Шкала: непрерывная позиция, жест, волна расширения, подписи, выноска.
 * Canvas прижат к правому краю, выноска лежит поверх со своим offset —
 * поэтому при касании и перетаскивании дорожка остаётся на месте.
 */
@Composable
private fun ScrubberTrack(
    listState: LazyListState,
    segments: List<CategorySegment>,
    onDragActiveChange: (Boolean) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val clicker = rememberClickPlayer()
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    var trackHeightPx by remember { mutableIntStateOf(0) }
    var dragFraction by remember { mutableFloatStateOf(-1f) }
    var lastSector by remember { mutableIntStateOf(-1) }
    var lastScrolledIndex by remember { mutableIntStateOf(-1) }

    // --- Непрерывная позиция списка, один-к-одному со скроллом ----------
    // Позиция = индекс первого видимого элемента + доля его прокрутки,
    // поделённая на среднюю высоту видимых элементов: шкала реагирует
    // даже когда строки товаров высокие и прокрутка идёт рывками по одной.
    val visibleInfos = listState.layoutInfo.visibleItemsInfo
    val averageItemHeight = if (visibleInfos.isEmpty()) {
        1f
    } else {
        visibleInfos.sumOf { it.size }.toFloat() / visibleInfos.size
    }
    val scrollFraction = if (averageItemHeight <= 0f) {
        0f
    } else {
        (listState.firstVisibleItemScrollOffset / averageItemHeight).coerceIn(0f, 1f)
    }
    val listPosition = listState.firstVisibleItemIndex + scrollFraction
    val totalLazyItems = listState.layoutInfo.totalItemsCount

    val idleFraction = fractionForListPosition(listPosition, segments, totalLazyItems)
    // Пока палец на шкале — линза под пальцем, иначе следует за скроллом.
    val targetFraction = if (dragFraction >= 0f) dragFraction else idleFraction
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "scrubber-lens"
    )

    val currentSector = sectorForFraction(animatedFraction, segments)
    val currentSegment = segments.getOrNull(currentSector)
    val nextSegment = segments.getOrNull(currentSector + 1)

    // Виброотклик и щелчок — по факту смены сектора во время жеста.
    LaunchedEffect(currentSector) {
        if (currentSector < 0 || dragFraction < 0f) return@LaunchedEffect
        if (currentSector == lastSector) return@LaunchedEffect
        lastSector = currentSector
        if (AppSettings.hapticEnabled) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        if (AppSettings.soundEnabled) {
            clicker.play()
        }
    }

    val trackHeightDp = with(density) { trackHeightPx.toDp() }
    val calloutY = (trackHeightDp * animatedFraction.coerceIn(0f, 1f))
        .coerceAtMost((trackHeightDp - 40.dp).coerceAtLeast(0.dp))

    Box(
        modifier = Modifier
            .fillMaxHeight(0.85f)
            .width(LensWidth)
    ) {
        Canvas(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(LensWidth)
                .fillMaxHeight()
                .onSizeChanged { trackHeightPx = it.height }
                .pointerInput(segments, totalLazyItems) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()

                        // Касание в любую точку шкалы сразу переводит список туда.
                        val fraction = yToFraction(down.position.y, trackHeightPx)
                        dragFraction = fraction
                        lastSector = -1
                        lastScrolledIndex = -1
                        onDragActiveChange(true)
                        scope.launch {
                            scrollToFraction(
                                listState = listState,
                                segments = segments,
                                fraction = fraction,
                                totalLazyItems = totalLazyItems,
                                lastIndex = { lastScrolledIndex },
                                onIndex = { lastScrolledIndex = it }
                            )
                        }

                        drag(down.id) { change ->
                            change.consume()
                            val next = yToFraction(change.position.y, trackHeightPx)
                            if (next != dragFraction) {
                                dragFraction = next
                                scope.launch {
                                    scrollToFraction(
                                        listState = listState,
                                        segments = segments,
                                        fraction = next,
                                        totalLazyItems = totalLazyItems,
                                        lastIndex = { lastScrolledIndex },
                                        onIndex = { lastScrolledIndex = it }
                                    )
                                }
                            }
                        }

                        dragFraction = -1f
                        lastSector = -1
                        lastScrolledIndex = -1
                        onDragActiveChange(false)
                    }
                }
        ) {
            drawScrubber(
                segments = segments,
                lensFraction = animatedFraction,
                trackHeightPx = trackHeightPx
            )
            drawSegmentLabels(
                segments = segments,
                trackHeightPx = trackHeightPx,
                textMeasurer = textMeasurer
            )
        }

        // Выноска поверх: своё смещение, дорожку не сдвигает.
        val calloutSegment = currentSegment
        AnimatedVisibility(
            visible = dragFraction >= 0f && calloutSegment != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd)
        ) {
            if (calloutSegment != null) {
                ScrubberCallout(
                    current = calloutSegment,
                    next = nextSegment,
                    modifier = Modifier.offset(x = -CalloutShift, y = calloutY)
                )
            }
        }
    }
}

/** Границы группы в единицах Lazy-индекса: от её заголовка до следующей группы. */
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
 * Непрерывная доля 0f..1f шкалы для позиции списка.
 *
 * Доля прокрутки внутри группы считается по её реальному диапазону
 * Lazy-индексов и маппится в высоту сегмента. Так линза движется плавно,
 * без прыжков на границах категорий.
 */
private fun fractionForListPosition(
    listPosition: Float,
    segments: List<CategorySegment>,
    totalLazyItems: Int
): Float {
    if (segments.isEmpty()) return 0f
    val totalItems = max(1, segments.sumOf { it.itemCount })
    var consumed = 0
    segments.forEachIndexed { index, segment ->
        val span = segmentSpan(segments, index, totalLazyItems)
        val range = segmentRange(segments, index)
        val startIndex = segment.firstLazyIndex
        val endIndex = startIndex + span
        val isLast = index == segments.lastIndex
        if (listPosition < endIndex || isLast) {
            val inside = ((listPosition - startIndex) / span.toFloat()).coerceIn(0f, 1f)
            return (range.start + (range.endInclusive - range.start) * inside).coerceIn(0f, 1f)
        }
        consumed += segment.itemCount
    }
    return if (consumed >= totalItems) 1f else 0f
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

/**
 * Доля шкалы → точная позиция списка. Палец внутри сектора ведёт список
 * по товарам этого сектора: firstLazyIndex + offsetInGroup.
 */
private suspend fun scrollToFraction(
    listState: LazyListState,
    segments: List<CategorySegment>,
    fraction: Float,
    totalLazyItems: Int,
    lastIndex: () -> Int,
    onIndex: (Int) -> Unit
) {
    if (segments.isEmpty()) return
    val clamped = fraction.coerceIn(0f, 0.9999f)
    segments.indices.forEach { index ->
        val range = segmentRange(segments, index)
        if (clamped >= range.start && clamped < range.endInclusive) {
            val span = segmentSpan(segments, index, totalLazyItems)
            val share = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
            val inside = ((clamped - range.start) / share).coerceIn(0f, 1f)
            val position = segments[index].firstLazyIndex + inside * span
            val targetIndex = position.toInt().coerceAtLeast(0)
            if (targetIndex != lastIndex() && listState.layoutInfo.totalItemsCount > targetIndex) {
                onIndex(targetIndex)
                listState.scrollToItem(targetIndex)
            }
            return
        }
    }
}

/**
 * Сегменты, «волна расширения» и сплошная подложка видимости.
 * Сегменты — острые прямоугольники у правого края; ширина растёт по
 * косинусной кривой к пику у линзы; линза — прямоугольник без обводки.
 */
private fun DrawScope.drawScrubber(
    segments: List<CategorySegment>,
    lensFraction: Float,
    trackHeightPx: Int
) {
    if (trackHeightPx <= 0 || segments.isEmpty()) return
    val basePx = SegmentBaseWidth.toPx()
    val peakPx = SegmentPeakWidth.toPx()
    val lensPx = LensWidth.toPx()
    val wavePx = WaveRadius.toPx()
    val gap = 1.5.dp.toPx()
    val height = size.height
    val lensCenter = lensFraction.coerceIn(0f, 1f)
    val currentSector = sectorForFraction(lensCenter, segments)

    // Сплошная полупрозрачная подложка видимости — без рамок и скруглений.
    val lensHeight = (height * 0.10f).coerceAtLeast(12.dp.toPx())
    val lensTop = (lensCenter * height - lensHeight / 2f)
        .coerceIn(0f, (height - lensHeight).coerceAtLeast(0f))
    drawRect(
        color = ArenaDesign.Accent.copy(alpha = 0.16f),
        topLeft = Offset(size.width - lensPx, lensTop),
        size = Size(lensPx, lensHeight)
    )

    segments.indices.forEach { index ->
        val range = segmentRange(segments, index)
        val top = range.start * height
        val bottom = range.endInclusive * height - gap
        if (bottom <= top) return@forEach
        val center = ((top + bottom) / 2f) / height
        val wave = waveForFraction(center, lensCenter, trackHeightPx, wavePx)
        val width = basePx + (peakPx - basePx) * wave
        // Базовая прозрачность тише, активный сектор заметнее втрое.
        val alpha = if (index == currentSector) 0.45f else 0.22f
        drawRect(
            color = ArenaDesign.Accent.copy(alpha = alpha),
            topLeft = Offset(size.width - width, top),
            size = Size(width, bottom - top)
        )
    }
}

/**
 * Крохотные подписи категорий слева от сегментов: 7.sp mono на подложке
 * с едва заметной непрозрачностью, по центру своего сегмента.
 * Рисуются только для сегментов не ниже [LabelMinSegmentHeight].
 */
private fun DrawScope.drawSegmentLabels(
    segments: List<CategorySegment>,
    trackHeightPx: Int,
    textMeasurer: TextMeasurer
) {
    if (trackHeightPx <= 0 || segments.isEmpty()) return
    val height = size.height
    val gap = 1.5.dp.toPx()
    val minSegmentPx = LabelMinSegmentHeight.toPx()
    val labelWidthPx = LabelMaxWidth.toPx()
    val platePadH = 3.dp.toPx()
    val platePadV = 1.dp.toPx()
    val textStyle = TextStyle(
        color = ArenaDesign.TextMuted,
        fontSize = 7.sp,
        fontFamily = ArenaDesign.Mono
    )
    val reservedRight = LensWidth.toPx()

    segments.indices.forEach { index ->
        val range = segmentRange(segments, index)
        val top = range.start * height
        val bottom = range.endInclusive * height - gap
        if (bottom - top < minSegmentPx) return@forEach

        val centerY = (top + bottom) / 2f
        val layout = textMeasurer.measure(
            text = segments[index].name,
            style = textStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            constraints = androidx.compose.ui.unit.Constraints(
                maxWidth = labelWidthPx.toInt().coerceAtLeast(1)
            )
        )
        val plateWidth = layout.size.width + platePadH * 2
        val plateHeight = layout.size.height + platePadV * 2
        val plateLeft = size.width - reservedRight - plateWidth
        val plateTop = centerY - plateHeight / 2f

        // Подложка: едва заметная, острые углы, микро-отступы.
        drawRect(
            color = ArenaDesign.Background.copy(alpha = 0.58f),
            topLeft = Offset(plateLeft, plateTop),
            size = Size(plateWidth, plateHeight)
        )
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(plateLeft + platePadH, plateTop + platePadV)
        )
    }
}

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

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 0.8f),
        exit = fadeOut() + scaleOut(targetScale = 0.8f),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(ArenaDesign.Surface)
                .border(1.dp, ArenaDesign.Accent.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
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

/** Выноска: крупно текущая категория, мелко mono — счётчик и следующая. */
@Composable
private fun ScrubberCallout(
    current: CategorySegment,
    next: CategorySegment?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .widthIn(min = 92.dp, max = 156.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(ArenaDesign.Surface)
            .border(1.dp, ArenaDesign.Accent.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Text(
            text = current.name,
            color = ArenaDesign.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${current.itemCount} поз.",
            color = ArenaDesign.Accent,
            fontSize = 9.sp,
            fontFamily = ArenaDesign.Mono,
            maxLines = 1
        )
        if (next != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Далее: ${next.name}",
                color = ArenaDesign.TextMuted,
                fontSize = 9.sp,
                fontFamily = ArenaDesign.Mono,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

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
