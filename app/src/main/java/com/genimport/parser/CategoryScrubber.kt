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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Random
import kotlin.math.exp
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

/** Ширина зоны захвата и ширина самого сегмента. */
private val ScrubberWidth = 26.dp
private val SegmentWidth = 6.dp
private val SegmentGap = 2.dp
private val SegmentCorner = 2.dp

/** Высота шкалы: 260.dp хватает на 12–15 категорий с запасом на палец. */
private val ScrubberHeight = 260.dp

/** Доля высоты шкалы, которую занимает окно видимости (линза). */
private const val LENS_SHARE = 0.14f

/**
 * Тактильный секторизованный скроллер-карта категорий.
 *
 * Появляется справа только во время прокрутки каталога и плавно уезжает
 * через [HIDE_DELAY_MS] после её остановки. Сегменты пропорциональны
 * количеству товаров, линза едет с пружинной физикой, а перетаскивание
 * пальцем мгновенно прокручивает список к нужной категории.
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
 * Сама шкала: сегменты, линза, жест и выноска.
 * Отдельный composable, чтобы анимация появления не пересоздавала
 * состояние жеста во время прокрутки.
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

    val totalItems = remember(segments) { max(1, segments.sumOf { it.itemCount }) }
    val bounds = remember(segments, totalItems) { segmentBounds(segments, totalItems) }

    var trackHeightPx by remember { mutableIntStateOf(0) }
    var dragSector by remember { mutableIntStateOf(-1) }
    var lastEmittedSector by remember { mutableIntStateOf(-1) }

    // Во время перетаскивания линза встаёт на сектор пальца, иначе —
    // плавно следует за первым видимым элементом списка.
    val idleCenter = visibleCenterFraction(listState, segments, totalItems)
    val targetCenter = if (dragSector in bounds.indices) {
        (bounds[dragSector].start + bounds[dragSector].endInclusive) / 2f
    } else {
        idleCenter
    }
    val animatedCenter by animateFloatAsState(
        targetValue = targetCenter,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "scrubber-lens"
    )

    val currentSector = sectorForFraction(animatedCenter, bounds)
    val currentSegment = segments.getOrNull(currentSector)
    val nextSegment = segments.getOrNull(currentSector + 1)

    // Виброотклик и щелчок — строго на смене сектора, а не каждый кадр.
    LaunchedEffect(currentSector, dragSector) {
        if (dragSector < 0 || currentSector < 0) return@LaunchedEffect
        if (currentSector == lastEmittedSector) return@LaunchedEffect
        lastEmittedSector = currentSector
        if (AppSettings.hapticEnabled) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        if (AppSettings.soundEnabled) {
            clicker.play()
        }
    }

    Box {
        Canvas(
            modifier = Modifier
                .width(ScrubberWidth)
                .height(ScrubberHeight)
                .onSizeChanged { trackHeightPx = it.height }
                .pointerInput(segments, bounds) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()

                        // Касание = мгновенный переход к категории под пальцем.
                        val initial = sectorForFraction(
                            yToFraction(down.position.y, trackHeightPx),
                            bounds
                        )
                        dragSector = initial
                        lastEmittedSector = -1
                        onDragActiveChange(true)
                        scope.launch {
                            jumpToSegment(listState, segments, initial)
                        }

                        drag(down.id) { change ->
                            change.consume()
                            val sector = sectorForFraction(
                                yToFraction(change.position.y, trackHeightPx),
                                bounds
                            )
                            if (sector != dragSector) {
                                dragSector = sector
                                scope.launch {
                                    jumpToSegment(listState, segments, sector)
                                }
                            }
                        }

                        dragSector = -1
                        lastEmittedSector = -1
                        onDragActiveChange(false)
                    }
                }
        ) {
            drawScrubberSegments(bounds, animatedCenter, currentSector)
        }

        // Выноска: крупно текущая категория, мелко — следующая.
        val calloutSegment = currentSegment
        AnimatedVisibility(
            visible = dragSector >= 0 && calloutSegment != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart)
        ) {
            if (calloutSegment != null) {
                val shift = (animatedCenter.coerceIn(0f, 1f) * 0.62f * ScrubberHeight.value).dp
                ScrubberCallout(
                    current = calloutSegment,
                    next = nextSegment,
                    modifier = Modifier.offset(x = (-160).dp, y = shift)
                )
            }
        }
    }
}

/**
 * Выноска в стиле ArenaDesign: акцентная текущая категория, счётчик
 * и следующая категория моноширинным мелким текстом.
 */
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

/** Прокрутка к сектору: мгновенная, чтобы палец ощущался как ручка. */
private suspend fun jumpToSegment(
    listState: LazyListState,
    segments: List<CategorySegment>,
    sector: Int
) {
    val segment = segments.getOrNull(sector) ?: return
    val target = segment.firstLazyIndex.coerceAtLeast(0)
    if (listState.layoutInfo.totalItemsCount > target) {
        listState.scrollToItem(target)
    }
}

/**
 * Границы сегментов в долях 0f..1f: высота каждого пропорциональна
 * количеству товаров, последний всегда заканчивается на 1f.
 */
private fun segmentBounds(
    segments: List<CategorySegment>,
    totalItems: Int
): List<ClosedFloatingPointRange<Float>> {
    val result = ArrayList<ClosedFloatingPointRange<Float>>(segments.size)
    var cursor = 0f
    segments.forEach { segment ->
        val end = (cursor + segment.itemCount.toFloat() / totalItems).coerceAtMost(1f)
        result.add(cursor..end)
        cursor = end
    }
    if (result.isNotEmpty()) {
        result[result.lastIndex] = result.last().start..1f
    }
    return result
}

/** Индекс сектора, в чьи границы попало значение доли 0f..1f. */
private fun sectorForFraction(
    fraction: Float,
    bounds: List<ClosedFloatingPointRange<Float>>
): Int {
    if (bounds.isEmpty()) return -1
    val clamped = fraction.coerceIn(0f, 0.9999f)
    bounds.forEachIndexed { index, range ->
        if (clamped >= range.start && clamped < range.endInclusive) return index
    }
    return bounds.lastIndex
}

/** Координата пальца переводится в долю высоты шкалы. */
private fun yToFraction(y: Float, trackHeightPx: Int): Float {
    if (trackHeightPx <= 0) return 0f
    return (y / trackHeightPx.toFloat()).coerceIn(0f, 1f)
}

/**
 * Центр окна видимости в долях шкалы — по первому видимому элементу,
 * чтобы линза не дёргалась на каждом пикселе прокрутки.
 */
private fun visibleCenterFraction(
    listState: LazyListState,
    segments: List<CategorySegment>,
    totalItems: Int
): Float {
    if (segments.isEmpty()) return 0f
    val firstVisible = listState.firstVisibleItemIndex
    var sector = 0
    segments.forEachIndexed { index, segment ->
        if (segment.firstLazyIndex <= firstVisible) sector = index
    }
    val before = segments.take(sector).sumOf { it.itemCount }.toFloat()
    val share = segments[sector].itemCount.toFloat()
    return ((before + share / 2f) / totalItems.toFloat()).coerceIn(0f, 1f)
}

/** Сегменты шкалы и рамка-линза текущего окна видимости. */
private fun DrawScope.drawScrubberSegments(
    bounds: List<ClosedFloatingPointRange<Float>>,
    centerFraction: Float,
    currentSector: Int
) {
    val trackWidth = SegmentWidth.toPx()
    val gap = SegmentGap.toPx()
    val corner = SegmentCorner.toPx()
    val height = size.height

    bounds.forEachIndexed { index, range ->
        val top = range.start * height
        val bottom = range.endInclusive * height - gap
        if (bottom <= top) return@forEachIndexed
        val color = if (index == currentSector) {
            ArenaDesign.Accent
        } else {
            ArenaDesign.Accent.copy(alpha = 0.28f)
        }
        drawRoundRect(
            color = color,
            topLeft = Offset(0f, top),
            size = Size(trackWidth, bottom - top),
            cornerRadius = CornerRadius(corner, corner)
        )
    }

    val lensHeight = (height * LENS_SHARE).coerceAtLeast(10.dp.toPx())
    val lensTop = (centerFraction * height - lensHeight / 2f)
        .coerceIn(0f, (height - lensHeight).coerceAtLeast(0f))
    drawRoundRect(
        color = ArenaDesign.Accent.copy(alpha = 0.85f),
        topLeft = Offset(-1.5.dp.toPx(), lensTop),
        size = Size(trackWidth + 3.dp.toPx(), lensHeight),
        cornerRadius = CornerRadius(corner, corner),
        style = Stroke(width = 1.dp.toPx())
    )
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
