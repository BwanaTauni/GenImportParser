package com.genimport.parser

import android.content.Context
import android.content.ContextWrapper
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Одна цветовая палитра темы. Все поля — цвета и готовые кисти:
 * палитра вычисляется из [AppSettings.themeStyle] и перекрашивает всё
 * приложение мгновенно, потому что чтение идёт в композиции.
 */
data class ArenaPalette(
    val background: Color,
    val surface: Color,
    val border: Color,
    val divider: Color,
    val accent: Color,
    val accentSecondary: Color,
    val accentContainer: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val gold: Color,
    /**
     * Сила неонового свечения: 0 — обычный режим, >0 — мягкий ореол вокруг
     * рамок карточек и частиц (тема NEON_VIOLET).
     */
    val glow: Float
)

/**
 * Дизайн-система Arena.ai Tech-Minimalism: графитово-синий фон,
 * полупрозрачные карточки, техническая рамка 1.dp, строгие углы 4.dp.
 *
 * Все цвета — `get() = palette.…`, где [palette] читает реактивную
 * [AppSettings.themeStyle]. Благодаря этому достаточно поменять тему в
 * настройках, и Compose сам перерисует фон, карточки, рамки и акценты.
 */
object ArenaDesign {

    val Background: Color get() = palette.background
    val Surface: Color get() = palette.surface
    const val SurfaceAlpha = 0.88f
    val SurfaceTranslucent: Color get() = Surface.copy(alpha = SurfaceAlpha)
    val Border: Color get() = palette.border
    val Divider: Color get() = palette.divider
    val Accent: Color get() = palette.accent
    val AccentSecondary: Color get() = palette.accentSecondary
    val Success = Color(0xFF10B981)
    val Danger = Color(0xFFEF4444)
    val Gold: Color get() = palette.gold
    val TextPrimary: Color get() = palette.textPrimary
    val TextMuted: Color get() = palette.textMuted

    /** Непрозрачность свечения текущей темы: 0 — без ореола. */
    val Glow: Float get() = palette.glow

    /** Цены, проценты скидок и счётчики — строго моноширинным. */
    val Mono = FontFamily.Monospace
    val Shape = RoundedCornerShape(4.dp)
    val Hairline: BorderStroke get() = BorderStroke(1.dp, Border)

    /**
     * Палитра текущей темы. Читает `AppSettings.themeStyle`, значит любая
     * композиция, вызвавшая это свойство, подписывается на смену темы.
     */
    val palette: ArenaPalette
        get() = paletteFor(AppSettings.themeStyle)

    /**
     * Палитра произвольной темы, не меняя текущую: нужна плиткам-превью
     * в настройках, где рядом показываются образцы всех четырёх схем.
     */
    fun paletteFor(style: AppThemeStyle): ArenaPalette = when (style) {
        AppThemeStyle.CYBER_BLUE -> CyberBluePalette
        AppThemeStyle.ARENA_GRAY -> ArenaGrayPalette
        AppThemeStyle.OBSIDIAN_DARK -> ObsidianDarkPalette
        AppThemeStyle.NEON_VIOLET -> NeonVioletPalette
    }

    /** Классическая тёмно-синяя палитра GenImport. */
    private val CyberBluePalette = ArenaPalette(
        background = Color(0xFF0B0E14),
        surface = Color(0xFF131822),
        border = Color(0xFF1E293B),
        divider = Color(0xFF1B2431),
        accent = Color(0xFF38BDF8),
        accentSecondary = Color(0xFF7DD3FC),
        accentContainer = Color(0xFF123044),
        textPrimary = Color(0xFFE2E8F0),
        textMuted = Color(0xFF94A3B8),
        gold = Color(0xFFFBBF24),
        glow = 0f
    )

    /** Строгий графитово-серый стиль как на Arena.ai: платина и янтарь. */
    private val ArenaGrayPalette = ArenaPalette(
        background = Color(0xFF121316),
        surface = Color(0xFF1B1D22),
        border = Color(0xFF2A2D34),
        divider = Color(0xFF24272E),
        accent = Color(0xFFE2E8F0),
        accentSecondary = Color(0xFFF59E0B),
        accentContainer = Color(0xFF2B2E36),
        textPrimary = Color(0xFFF1F5F9),
        textMuted = Color(0xFF9CA3AF),
        gold = Color(0xFFF59E0B),
        glow = 0f
    )

    /** Глубокий угольно-чёрный OLED: холодная сталь на почти чёрном. */
    private val ObsidianDarkPalette = ArenaPalette(
        background = Color(0xFF050507),
        surface = Color(0xFF0E1015),
        border = Color(0xFF1C2028),
        divider = Color(0xFF171A21),
        accent = Color(0xFF94A3B8),
        accentSecondary = Color(0xFFCBD5E1),
        accentContainer = Color(0xFF1A2029),
        textPrimary = Color(0xFFE5E7EB),
        textMuted = Color(0xFF7A8598),
        gold = Color(0xFFEAB308),
        glow = 0f
    )

    /** Тёмный киберпанк: фиолетовый неон и мягкий ореол на рамках частиц. */
    private val NeonVioletPalette = ArenaPalette(
        background = Color(0xFF090612),
        surface = Color(0xFF130D24),
        border = Color(0xFF2E2148),
        divider = Color(0xFF241A3A),
        accent = Color(0xFFC084FC),
        accentSecondary = Color(0xFFA855F7),
        accentContainer = Color(0xFF2B1B4A),
        textPrimary = Color(0xFFEDE9FE),
        textMuted = Color(0xFFA99BC7),
        gold = Color(0xFFFBBF24),
        glow = 1f
    )
}

/**
 * Цветовая схема Material 3, посчитанная от текущей палитры.
 * Использовать в композиции как значение, а не как константу:
 * `MaterialTheme(colorScheme = ArenaDesign.materialColors())`.
 */
fun ArenaMaterialColors() = darkColorScheme(
    primary = ArenaDesign.Accent,
    onPrimary = ArenaDesign.Background,
    primaryContainer = ArenaDesign.palette.accentContainer,
    onPrimaryContainer = ArenaDesign.TextPrimary,
    secondary = ArenaDesign.AccentSecondary,
    onSecondary = ArenaDesign.Background,
    background = ArenaDesign.Background,
    onBackground = ArenaDesign.TextPrimary,
    surface = ArenaDesign.Surface,
    onSurface = ArenaDesign.TextPrimary,
    surfaceVariant = ArenaDesign.Surface,
    onSurfaceVariant = ArenaDesign.TextMuted,
    outline = ArenaDesign.Border,
    error = ArenaDesign.Danger,
    onError = Color.White
)

/**
 * @deprecated Статичная схема эпохи v1.3 — в новом коде используйте
 * [ArenaMaterialColors]: она следует за выбранной темой.
 */
@Deprecated("Используйте ArenaMaterialColors(): схема следует за темой")
val ArenaDarkColors = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF0B0E14),
    primaryContainer = Color(0xFF123044),
    onPrimaryContainer = Color(0xFFBDE9FF),
    secondary = Color(0xFF7DD3FC),
    onSecondary = Color(0xFF0B0E14),
    background = Color(0xFF0B0E14),
    onBackground = Color(0xFFE2E8F0),
    surface = Color(0xFF131822),
    onSurface = Color(0xFFE2E8F0),
    surfaceVariant = Color(0xFF18202C),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF1E293B),
    error = Color(0xFFEF4444),
    onError = Color.White
)

/**
 * Полупрозрачная карточка: частицы фона мягко просвечивают сквозь неё.
 * В темах со свечением к контуру добавляется мягкий неоновый ореол.
 */
fun Modifier.arenaCard(): Modifier {
    val glow = ArenaDesign.Glow
    val cardModifier = this
        .clip(ArenaDesign.Shape)
        .background(ArenaDesign.SurfaceTranslucent)
    return if (glow > 0f) {
        // Двойная рамка: внешняя — полупрозрачный акцент, внутренняя — обычная.
        cardModifier
            .border(
                BorderStroke(1.dp, ArenaDesign.Accent.copy(alpha = 0.45f * glow)),
                ArenaDesign.Shape
            )
            .border(ArenaDesign.Hairline, ArenaDesign.Shape)
    } else {
        cardModifier.border(ArenaDesign.Hairline, ArenaDesign.Shape)
    }
}

/**
 * Координаты касания/скролла, передаваемые фону из корневого контейнера.
 * Обновляется из Initial-прохода, поэтому клики по списку не блокируются.
 */
@Stable
class ParticleTouchState {
    var offset: Offset? by mutableStateOf(null)
        internal set

    internal fun onPointer(position: Offset, pressed: Boolean) {
        offset = if (pressed) position else null
    }
}

@Composable
fun rememberParticleTouchState(): ParticleTouchState = remember { ParticleTouchState() }

/**
 * Вешается на корневой контейнер экрана. Наблюдает за PointerEventPass.Initial
 * и ничего не потребляет: жесты и тапы доходят до LazyColumn без изменений.
 */
fun Modifier.trackParticleTouches(state: ParticleTouchState): Modifier =
    pointerInput(state) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull() ?: continue
                state.onPointer(change.position, change.pressed)
            }
        }
    }

private const val SHAKE_THRESHOLD = 6.5f

/**
 * Калибровка «антигравитации»: сырой акселерометр содержит постоянные 9.8 м/с²,
 * поэтому базовый вектор (baseX, baseY) запоминается при первом событии и при
 * каждом ON_RESUME. Для дрейфа используется только отклонение raw - base,
 * а база мягко догоняет сырые показания low-pass фильтром 0.992 / 0.008.
 * Более медленный фильтр держит наклон дольше, поэтому поток частиц
 * от наклона телефона ощущается заметнее.
 */
private class SensorDrift {
    @Volatile
    var baseX = 0f

    @Volatile
    var baseY = 0f

    @Volatile
    var calibrated = false

    @Volatile
    var tiltX = 0f

    @Volatile
    var tiltY = 0f

    @Volatile
    var impulse = 0f

    /** Вызывается на ON_RESUME: следующий отсчёт сенсора станет новой точкой покоя. */
    fun resetCalibration() {
        calibrated = false
        baseX = 0f
        baseY = 0f
        tiltX = 0f
        tiltY = 0f
        impulse = 0f
    }

    fun onAcceleration(x: Float, y: Float, z: Float) {
        if (!calibrated) {
            baseX = x
            baseY = y
            calibrated = true
        } else {
            baseX = baseX * 0.992f + x * 0.008f
            baseY = baseY * 0.992f + y * 0.008f
        }
        tiltX = x - baseX
        tiltY = y - baseY

        val magnitude = sqrt(x * x + y * y + z * z)
        val delta = abs(magnitude - SensorManager.GRAVITY_EARTH)
        if (delta > SHAKE_THRESHOLD) {
            impulse = (delta - SHAKE_THRESHOLD).coerceAtMost(14f)
        }
    }

    fun decay(dt: Float) {
        impulse *= 1f - (2.4f * dt).coerceAtMost(0.9f)
        if (impulse < 0.01f) impulse = 0f
    }
}

/**
 * Замкнутое поле из 38 микрочастиц: параллакс-слои, крейсерское плавание
 * в невесомости, плавное искривление траектории и тороидальный перенос
 * через края экрана (без отскоков), плюс линии связи между соседями.
 */
private class ParticleField(
    private val count: Int,
    private val minRadiusPx: Float,
    private val maxRadiusPx: Float
) {

    private class Dot(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        /** Индивидуальная крейсерская скорость: 8..24 px/сек. */
        val baseVx: Float,
        val baseVy: Float,
        val radius: Float,
        val depth: Float,
        val alpha: Float,
        val seed: Float,
        val freqX: Float,
        val freqY: Float
    )

    private val random = Random(0x5A17C1EL)
    private val dots = ArrayList<Dot>(count)
    private var width = 0f
    private var height = 0f

    /**
     * Размер полотна меняется без масштабирования координат: при выезде
     * клавиатуры высота уменьшается, а частицы остаются на своих местах —
     * никакого прыжка фона. Те, что оказались ниже новой границы, мягко
     * подтягиваются внутрь в update(), без телепортации.
     */
    fun ensureSize(newWidth: Float, newHeight: Float) {
        if (newWidth <= 0f || newHeight <= 0f) return
        if (dots.isEmpty()) {
            width = newWidth
            height = newHeight
            repeat(count) {
                val depth = random.nextFloat()
                val radius = minRadiusPx + depth * (maxRadiusPx - minRadiusPx)
                val spanX = (newWidth - 2f * radius).coerceAtLeast(1f)
                val spanY = (newHeight - 2f * radius).coerceAtLeast(1f)
                // Случайный угол и разная скорость: 8..24 px/сек, глубина даёт параллакс.
                val angle = random.nextFloat() * 6.2831853f
                val speed = 8f + random.nextFloat() * 16f
                val baseVx = cos(angle) * speed * (0.55f + depth * 0.65f)
                val baseVy = sin(angle) * speed * (0.55f + depth * 0.65f)
                dots.add(
                    Dot(
                        x = radius + random.nextFloat() * spanX,
                        y = radius + random.nextFloat() * spanY,
                        vx = baseVx,
                        vy = baseVy,
                        baseVx = baseVx,
                        baseVy = baseVy,
                        radius = radius,
                        depth = depth,
                        alpha = 0.16f + depth * 0.46f,
                        seed = random.nextFloat() * 6.2831853f,
                        freqX = 0.35f + random.nextFloat() * 0.55f,
                        freqY = 0.35f + random.nextFloat() * 0.55f
                    )
                )
            }
            return
        }
        width = newWidth
        height = newHeight
    }

    fun update(
        dt: Float,
        driftX: Float,
        driftY: Float,
        impulse: Float,
        touch: Offset?,
        touchRadius: Float,
        phase: Double
    ) {
        if (dt <= 0f || dots.isEmpty() || width <= 0f || height <= 0f) return
        val centerX = width / 2f
        val centerY = height / 2f
        for (dot in dots) {
            val parallax = 0.35f + dot.depth * 1.15f

            // Крейсерское плавание: скорость мягко возвращается к индивидуальной
            // базовой (baseVx, baseVy) — частица не замирает и не дрожит на месте.
            dot.vx += (dot.baseVx - dot.vx) * (2.4f * dt).coerceAtMost(1f)
            dot.vy += (dot.baseVy - dot.vy) * (2.4f * dt).coerceAtMost(1f)

            // Плавное искривление траектории: медленная синусоида с малым весом,
            // поэтому путь получается дугой, а не пилой.
            val bendX = sin(phase * dot.freqX + dot.seed).toFloat()
            val bendY = cos(phase * dot.freqY + dot.seed * 1.7).toFloat()
            dot.vx += bendX * 5.5f * parallax * dt
            dot.vy += bendY * 5.5f * parallax * dt

            // Только отклонение от откалиброванной базы, без постоянной гравитации.
            // Чувствительность к наклону усилена: 34f вместо 14f.
            dot.vx += driftX * parallax * dt * 34f
            dot.vy += driftY * parallax * dt * 34f

            if (impulse > 0f) {
                val dx = dot.x - centerX
                val dy = dot.y - centerY
                val length = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                dot.vx += (dx / length) * impulse * parallax * dt * 55f
                dot.vy += (dy / length) * impulse * parallax * dt * 55f
            }

            if (touch != null) {
                val dx = dot.x - touch.x
                val dy = dot.y - touch.y
                val distance = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                if (distance < touchRadius) {
                    val force = 1f - distance / touchRadius
                    val wave = 0.85f + 0.15f * sin(phase * 5.0 + distance.toDouble() * 0.04).toFloat()
                    dot.vx += (dx / distance) * force * wave * 420f * dt
                    dot.vy += (dy / distance) * force * wave * 420f * dt
                }
            }

            val damping = 1f - (0.35f * dt).coerceAtMost(0.4f)
            dot.vx *= damping
            dot.vy *= damping
            dot.x += dot.vx * dt
            dot.y += dot.vy * dt

            // Тороидальный перенос: за левым/правым и верхним/нижним краем
            // частица не отскакивает, а выходит с противоположной стороны.
            // Скорость при переносе сохраняется, поэтому у рамок экрана
            // частицы больше не сбиваются в плотные дорожки.
            if (dot.x < -dot.radius) {
                dot.x = width + dot.radius
            } else if (dot.x > width + dot.radius) {
                dot.x = -dot.radius
            }
            if (dot.y < -dot.radius) {
                dot.y = height + dot.radius
            } else if (dot.y > height + dot.radius) {
                dot.y = -dot.radius
            }
        }
    }

    fun draw(scope: DrawScope, linkDistance: Float, lineStroke: Float, phase: Double) {
        val accent = ArenaDesign.Accent
        val glow = ArenaDesign.Glow
        val maxDistanceSquared = linkDistance * linkDistance
        for (i in dots.indices) {
            val a = dots[i]
            for (j in i + 1 until dots.size) {
                val b = dots[j]
                val dx = a.x - b.x
                val dy = a.y - b.y
                val distanceSquared = dx * dx + dy * dy
                if (distanceSquared < maxDistanceSquared) {
                    val strength = 1f - sqrt(distanceSquared) / linkDistance
                    val alpha = (strength * 0.26f * (a.depth + b.depth) / 2f).coerceIn(0f, 0.32f)
                    scope.drawLine(
                        color = accent.copy(alpha = alpha),
                        start = Offset(a.x, a.y),
                        end = Offset(b.x, b.y),
                        strokeWidth = lineStroke
                    )
                }
            }
        }
        for (dot in dots) {
            val twinkle = 0.86f + 0.14f * sin(phase * 0.9 + dot.x.toDouble() * 0.013).toFloat()
            // Неоновая тема: мягкий ореол вокруг частицы (две полупрозрачные окружности).
            if (glow > 0f) {
                scope.drawCircle(
                    color = accent.copy(alpha = (dot.alpha * twinkle * 0.14f * glow).coerceIn(0f, 1f)),
                    radius = dot.radius * 2.8f,
                    center = Offset(dot.x, dot.y)
                )
                scope.drawCircle(
                    color = accent.copy(alpha = (dot.alpha * twinkle * 0.22f * glow).coerceIn(0f, 1f)),
                    radius = dot.radius * 1.7f,
                    center = Offset(dot.x, dot.y)
                )
            }
            scope.drawCircle(
                color = accent.copy(alpha = (dot.alpha * twinkle).coerceIn(0f, 1f)),
                radius = dot.radius,
                center = Offset(dot.x, dot.y)
            )
        }
    }
}

private fun Context.findLifecycleOwner(): LifecycleOwner? {
    var current: Context? = this
    while (current != null) {
        if (current is LifecycleOwner) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}

/**
 * Живой фон: 38 частиц, калибровка нуля акселерометра, невесомость,
 * тороидальный перенос через края, параллакс и реакция на касание. Подписка на
 * TYPE_ACCELEROMETER через DisposableEffect + LifecycleEventObserver:
 * ON_RESUME — перекалибровка и register, ON_PAUSE — unregister.
 *
 * При `AppSettings.particlesEnabled == false` композиция не создаёт ни
 * сенсор, ни цикл кадров, ни частицы: рисуется только ровный фон темы,
 * поэтому батарея не тратится совсем.
 */
@Composable
fun ParticleBackground(
    modifier: Modifier = Modifier,
    particleCount: Int = 38,
    touchState: ParticleTouchState = rememberParticleTouchState()
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val linkDistancePx = with(density) { 130.dp.toPx() }
    val lineStrokePx = with(density) { 1.dp.toPx() }
    val touchRadiusPx = with(density) { 140.dp.toPx() }
    val minRadiusPx = with(density) { 2.2.dp.toPx() }
    val maxRadiusPx = with(density) { 5.2.dp.toPx() }

    // Статичный режим: только чистый фон темы, ноль работы в кадре.
    if (!AppSettings.particlesEnabled) {
        Canvas(modifier = modifier) {
            drawRect(color = ArenaDesign.Background)
        }
        return
    }

    val field = remember(particleCount, minRadiusPx, maxRadiusPx) {
        ParticleField(particleCount, minRadiusPx, maxRadiusPx)
    }
    val sensorDrift = remember { SensorDrift() }
    val lifecycleOwner = remember(context) { context.findLifecycleOwner() }
    var frameTick by remember { mutableStateOf(0L) }

    DisposableEffect(context, lifecycleOwner) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val values = event.values
                if (values.size >= 3) {
                    sensorDrift.onAcceleration(values[0], values[1], values[2])
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        fun register() {
            sensorDrift.resetCalibration()
            if (sensorManager != null && accelerometer != null) {
                sensorManager.registerListener(
                    listener,
                    accelerometer,
                    SensorManager.SENSOR_DELAY_GAME
                )
            }
        }

        fun unregister() {
            sensorManager?.unregisterListener(listener)
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> register()
                Lifecycle.Event.ON_PAUSE -> unregister()
                else -> Unit
            }
        }

        val lifecycle = lifecycleOwner?.lifecycle
        if (lifecycle != null) {
            lifecycle.addObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                register()
            }
        } else {
            register()
        }

        onDispose {
            lifecycle?.removeObserver(observer)
            unregister()
        }
    }

    LaunchedEffect(field, sensorDrift, touchState, linkDistancePx, lineStrokePx, touchRadiusPx) {
        var previousFrame = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (previousFrame == 0L) {
                    0f
                } else {
                    ((now - previousFrame) / 1_000_000f).coerceIn(0f, 32f) / 1000f
                }
                previousFrame = now
                val phase = now / 1_000_000_000.0
                field.update(
                    dt = dt,
                    driftX = sensorDrift.tiltX,
                    driftY = sensorDrift.tiltY,
                    impulse = sensorDrift.impulse,
                    touch = touchState.offset,
                    touchRadius = touchRadiusPx,
                    phase = phase
                )
                sensorDrift.decay(dt)
                frameTick = now
            }
        }
    }

    Canvas(modifier = modifier) {
        val frame = frameTick
        val phase = frame / 1_000_000_000.0
        field.ensureSize(size.width, size.height)
        field.draw(
            scope = this,
            linkDistance = linkDistancePx,
            lineStroke = lineStrokePx,
            phase = phase
        )
    }
}
