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
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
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

/* ==========================================================================
   ЖИВЫЕ ФОНЫ v1.6 — общая шина движения
   --------------------------------------------------------------------------
   Все семь процедурных фонов перенесены из прототипа backgrounds_demo.html.
   Единый ввод для всех: наклон и встряска из SensorDrift + координаты пальца
   из ParticleTouchState. Прототип рисовал в «демо-пространстве» шириной
   390 px, поэтому каждый движок держит коэффициент k = width / 390 и
   масштабирует им пиксельные константы: на телефоне 1080 px узор выглядит
   так же, как в прототипе, а число объектов остаётся постоянным.
   ========================================================================== */

/** Ширина «демо-пространства» прототипа: база для коэффициента масштаба. */
private const val DEMO_BASE_WIDTH = 390f

/** Полный круг: 2π. */
private const val TAU = 6.2831855f

/** Радианы → градусы для DrawScope.rotate(). */
private const val RAD_TO_DEG = 57.29578f

/** Сколько частиц ведёт «Поток» на телефоне: 400 — 60 FPS с запасом. */
const val FLOW_PARTICLES = 400

private fun fsin(value: Float): Float = sin(value.toDouble()).toFloat()

private fun fcos(value: Float): Float = cos(value.toDouble()).toFloat()

private fun fexp(value: Float): Float = exp(value.toDouble()).toFloat()

private fun fhypot(x: Float, y: Float): Float = sqrt(x * x + y * y)

/** Цвет с гарантированно допустимой альфой 0..1. */
private fun Color.atAlpha(alpha: Float): Color = copy(alpha = alpha.coerceIn(0f, 1f))

/** Мягкая точка-свечение радиальным градиентом: общий приём всех движков. */
private fun DrawScope.drawGlowDot(x: Float, y: Float, radius: Float, color: Color, alpha: Float) {
    if (radius <= 0f || alpha <= 0f) return
    val brush = Brush.radialGradient(
        colors = listOf(
            color.atAlpha(alpha),
            color.atAlpha(alpha * 0.45f),
            color.atAlpha(0f)
        ),
        center = Offset(x, y),
        radius = radius
    )
    drawCircle(brush = brush, radius = radius, center = Offset(x, y))
}

/**
 * Кадровая шина: то, что каждый движок получает раз в кадр.
 * [tiltX]/[tiltY] приведены к −1..1, как в прототипе (там наклон задавался
 * ползунками), а [driftX]/[driftY] — сырое отклонение акселерометра от базы,
 * его напрямую использует «Планктон» с прежней откалиброванной физикой.
 */
@Stable
private class BackgroundMotion {

    var dt = 0f

    var time = 0f

    var driftX = 0f

    var driftY = 0f

    var impulse = 0f

    var touchX = 0f

    var touchY = 0f

    var touchDown = false

    /** Палец сейчас на экране и координаты валидны. */
    val hasTouch: Boolean get() = touchDown

    /** Наклон, приведённый к −1..1. */
    val tiltX: Float get() = (driftX * 2.2f).coerceIn(-1f, 1f)

    val tiltY: Float get() = (driftY * 2.2f).coerceIn(-1f, 1f)

    /** Множитель «сколько кадров прошло при 60 Гц»: для пер-кадровых скоростей. */
    val frameFactor: Float get() = (dt * 60f).coerceIn(0f, 2.5f)

    fun pump(
        dtIn: Float,
        timeIn: Float,
        driftXIn: Float,
        driftYIn: Float,
        impulseIn: Float,
        touch: Offset?
    ) {
        dt = dtIn
        time = timeIn
        driftX = driftXIn
        driftY = driftYIn
        impulse = impulseIn
        if (touch != null) {
            touchX = touch.x
            touchY = touch.y
            touchDown = true
        } else {
            touchDown = false
        }
    }
}

/** Общий контракт движка: размер приходит из Canvas, движение — из шины. */
private interface BackgroundEngine {
    fun resize(width: Float, height: Float)
    fun update(motion: BackgroundMotion)
    fun draw(scope: DrawScope)
}

/* ==========================================================================
   1 · AURORA — «Сияние»: дрейфующие градиентные поля и занавеси лучей
   ========================================================================== */

private class AuroraEngine(private val motion: BackgroundMotion) : BackgroundEngine {

    private class Band(
        val phase: Float,
        val speed: Float,
        val amp: Float,
        val y: Float,
        val r: Float,
        val hueMix: Float,
        val sway: Float
    )

    private val bands = ArrayList<Band>(5)
    private val random = Random(0xA17A5EED)
    private var width = 0f
    private var height = 0f
    private var k = 1f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (bands.isNotEmpty() &&
            abs(width - this.width) < 1f && abs(height - this.height) < 1f
        ) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        bands.clear()
        repeat(5) {
            bands.add(
                Band(
                    phase = random.nextFloat() * TAU,
                    speed = 0.06f + random.nextFloat() * 0.08f,
                    amp = (0.09f + random.nextFloat() * 0.16f) * height,
                    y = (-0.07f + random.nextFloat() * 1.14f) * height,
                    r = (0.21f + random.nextFloat() * 0.19f) * height,
                    hueMix = 0.15f + random.nextFloat() * 0.7f,
                    sway = 0.4f + random.nextFloat() * 0.7f
                )
            )
        }
    }

    override fun update(motion: BackgroundMotion) = Unit

    /** Энергия касания: пятна «загораются» рядом с пальцем. */
    private fun energyAt(x: Float, y: Float): Float {
        if (!motion.hasTouch) return 0f
        val d = fhypot(x - motion.touchX, y - motion.touchY)
        val sigma = 140f * k
        val e = fexp(-(d * d) / (2f * sigma * sigma))
        return (e + motion.impulse * 0.04f).coerceAtMost(1.4f)
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val t = motion.time
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val glowBoost = if (ArenaDesign.Glow > 0f) 0.07f else 0f

        // Пять мягких пятен аддитивно («lighter» в прототипе).
        for (i in bands.indices) {
            val b = bands[i]
            val drift = fsin(t * b.speed + b.phase) * b.amp * b.sway
            val x = width * 0.5f + drift +
                motion.tiltX * (40f + i * 26f) * k
            val y = b.y + fsin(t * b.speed * 1.7f + b.phase * 2f) * 90f * k +
                motion.tiltY * (34f + i * 18f) * k
            val rr = b.r * (1f + 0.12f * fsin(t * 0.4f + b.phase))
            val energy = energyAt(x, y)
            val a0 = 0.26f + 0.14f * energy + glowBoost
            val col = lerp(accent, secondary, b.hueMix)
            val brush = Brush.radialGradient(
                colors = listOf(
                    col.atAlpha(a0),
                    col.atAlpha(a0 * 0.35f),
                    col.atAlpha(0f)
                ),
                center = Offset(x, y),
                radius = rr
            )
            scope.drawCircle(
                brush = brush,
                radius = rr,
                center = Offset(x, y),
                blendMode = BlendMode.Plus
            )
        }

        // Двенадцать вертикальных «занавесей» — техно-силуэт сияния.
        for (i in 0 until 12) {
            val gx = (i + 0.5f) / 12f * width + fsin(t * 0.5f + i) * 14f * k +
                motion.tiltX * 20f * k
            val alpha = 0.10f + 0.06f * fsin(t * 0.9f + i * 1.7f)
            val y0 = height * 0.05f + fsin(t * 0.4f + i) * 30f * k
            val y1 = height * 0.9f + fcos(t * 0.3f + i) * 40f * k
            val path = Path()
            path.moveTo(gx, y0)
            path.cubicTo(
                gx + fsin(t + i) * 30f * k, height * 0.35f,
                gx - 30f * k, height * 0.6f,
                gx, y1
            )
            scope.drawPath(
                path = path,
                color = accent.atAlpha(alpha),
                style = Stroke(width = 1f * k)
            )
        }

        // Неоновая тема: мягкая фиолетовая вуаль к краям.
        val glow = ArenaDesign.Glow
        if (glow > 0f) {
            val brush = Brush.radialGradient(
                colors = listOf(
                    Color.Transparent,
                    accent.atAlpha(0.10f * glow)
                ),
                center = Offset(width / 2f, height / 2f),
                radius = height * 0.75f
            )
            scope.drawRect(brush = brush)
        }
    }
}

/* ==========================================================================
   2 · FLOW — «Поток»: частицы, ведомые синус-полем
   400 частиц, у каждой — хвост-история из TRAIL точек: Composic Canvas не
   копит кадры, поэтому длинный след «Потока» собирается из последних
   позиций частицы, а не из вековой вуали, как в HTML-прототипе.
   ========================================================================== */

private class FlowEngine(
    private val motion: BackgroundMotion,
    private val particleCount: Int
) : BackgroundEngine {

    private companion object {
        const val TRAIL = 10
    }

    private class FlowParticle(
        var x: Float,
        var y: Float,
        var life: Float,
        val speed: Float,
        val hue: Float,
        val wob: Float
    ) {
        val histX = FloatArray(TRAIL)
        val histY = FloatArray(TRAIL)
        var histHead = 0
        var histCount = 0

        fun pushHistory() {
            histHead = (histHead + 1) % TRAIL
            histX[histHead] = x
            histY[histHead] = y
            if (histCount < TRAIL) histCount++
        }

        fun historyIndex(step: Int): Int {
            // step: 0 — свежая точка, histCount-1 — самая старая.
            var index = histHead - step
            while (index < 0) index += TRAIL
            return index
        }
    }

    private val particles = ArrayList<FlowParticle>(particleCount)
    private val random = Random(0xF10A7EED)
    private var width = 0f
    private var height = 0f
    private var k = 1f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (particles.isNotEmpty() &&
            abs(width - this.width) < 1f && abs(height - this.height) < 1f
        ) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        if (particles.isEmpty()) {
            repeat(particleCount) {
                val p = FlowParticle(
                    x = random.nextFloat() * width,
                    y = random.nextFloat() * height,
                    life = random.nextFloat(),
                    speed = 0.7f + random.nextFloat() * 1.2f,
                    hue = random.nextFloat(),
                    wob = random.nextFloat() * TAU
                )
                repeat(TRAIL) {
                    p.histX[it] = p.x
                    p.histY[it] = p.y
                }
                particles.add(p)
            }
        } else {
            // Поворот экрана: частицы возвращаются в новые границы.
            for (p in particles) {
                p.x = p.x.coerceIn(0f, width)
                p.y = p.y.coerceIn(0f, height)
            }
        }
    }

    /** Синус-поле прототипа, вычисленное в «демо-пространстве» 390 px. */
    private fun fieldX(x: Float, y: Float): Float {
        val t = motion.time * 0.35f
        var fx = fsin(y / k * 0.012f + t) + 0.6f * fcos(x / k * 0.008f - t * 0.7f)
        fx += motion.tiltX * 1.1f
        if (motion.hasTouch) {
            val dx = x - motion.touchX
            val dy = y - motion.touchY
            val d = fhypot(dx, dy).coerceAtLeast(0.001f)
            val reach = 170f * k
            if (d < reach) {
                fx += (dx / d) * (1f - d / reach) * 2.2f
            }
        }
        return fx
    }

    private fun fieldY(x: Float, y: Float): Float {
        val t = motion.time * 0.35f
        var fy = fcos(x / k * 0.014f - t * 0.9f) + 0.6f * fsin(y / k * 0.010f + t * 0.6f)
        fy += motion.tiltY * 1.1f
        if (motion.hasTouch) {
            val dx = x - motion.touchX
            val dy = y - motion.touchY
            val d = fhypot(dx, dy).coerceAtLeast(0.001f)
            val reach = 170f * k
            if (d < reach) {
                fy += (dy / d) * (1f - d / reach) * 2.2f
            }
        }
        return fy
    }

    override fun update(motion: BackgroundMotion) {
        if (width <= 0f || height <= 0f || particles.isEmpty()) return
        val ff = motion.frameFactor
        if (ff <= 0f) return
        for (p in particles) {
            val fx = fieldX(p.x, p.y)
            val fy = fieldY(p.x, p.y)
            val length = fhypot(fx, fy).coerceAtLeast(0.001f)
            val wiggle = 0.8f + 0.5f * fsin(motion.time + p.wob)
            // k переводит «пиксели демо-пространства» в пиксели экрана,
            // иначе на 1080 px поток полз бы втрое медленнее прототипа.
            p.x += (fx / length) * p.speed * wiggle * 2.1f * ff * k
            p.y += (fy / length) * p.speed * 2.1f * ff * k
            p.life -= 0.004f * ff
            val out = p.x < -10f * k || p.x > width + 10f * k ||
                p.y < -10f * k || p.y > height + 10f * k
            if (out || p.life <= 0f) {
                p.x = -10f * k + random.nextFloat() * (width + 20f * k)
                p.y = if (random.nextFloat() < 0.5f) -10f * k else height + 10f * k
                p.life = 0.4f + random.nextFloat() * 0.6f
                // Историю обнуляем: иначе от старой позиции к новой
                // протянулся бы след через весь экран.
                for (j in 0 until TRAIL) {
                    p.histX[j] = p.x
                    p.histY[j] = p.y
                }
                p.histHead = 0
                p.histCount = 1
            }
            p.pushHistory()
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f || particles.isEmpty()) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val time = motion.time

        // Три «яркостных» корзины на каждый цвет: шесть путей на кадр,
        // вместо 400 отдельных drawPath — так кадр остаётся лёгким.
        val pathsA = Array(3) { Path() }
        val pathsB = Array(3) { Path() }
        for (p in particles) {
            val twinkle = 0.4f + 0.6f * abs(fsin(time * 1.3f + p.wob))
            val brightness = p.life * twinkle
            val bucket = when {
                brightness > 0.66f -> 2
                brightness > 0.33f -> 1
                else -> 0
            }
            val target = if (p.hue < 0.72f) pathsA[bucket] else pathsB[bucket]
            if (p.histCount < 2) continue
            val oldest = p.histCount - 1
            target.moveTo(p.histX[p.historyIndex(oldest)], p.histY[p.historyIndex(oldest)])
            var step = oldest - 1
            while (step >= 0) {
                val index = p.historyIndex(step)
                target.lineTo(p.histX[index], p.histY[index])
                step--
            }
        }
        val alphas = floatArrayOf(0.10f, 0.20f, 0.34f)
        val strokeWidth = 1.1f * k
        for (i in 0 until 3) {
            scope.drawPath(
                path = pathsA[i],
                color = accent.atAlpha(alphas[i]),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            scope.drawPath(
                path = pathsB[i],
                color = secondary.atAlpha(alphas[i]),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
    }
}

/* ==========================================================================
   3 · TOPO — «Топография»: контурные уровни рельефа
   26 волнистых линий; касание поднимает локальный горб, волны огибают его.
   ========================================================================== */

private class TopoEngine(private val motion: BackgroundMotion) : BackgroundEngine {

    private companion object {
        const val LINES = 26
        const val STEP_PX = 7f
        const val GRID_PX = 26f
    }

    private var width = 0f
    private var height = 0f
    private var k = 1f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
    }

    override fun update(motion: BackgroundMotion) = Unit

    /** Высота рельефа в точке (x, y) — медленное дыхание трёх волн. */
    private fun contourY(baseY: Float, x: Float, index: Int): Float {
        val t = motion.time
        var y = baseY +
            fsin(x / k * 0.014f + t * 0.6f + index * 0.35f) * 26f * k +
            fsin(x / k * 0.033f - t * 0.4f + index * 0.2f) * 12f * k +
            fsin(x / k * 0.006f + t * 0.15f + index * 0.7f) * 34f * k +
            motion.tiltY * 26f * k
        if (motion.hasTouch) {
            val dx = x - motion.touchX
            val sigmaX = 90f * k
            val gauss = fexp(-(dx * dx) / (2f * sigmaX * sigmaX))
            val dy = (y - motion.touchY) / (220f * k)
            y -= gauss * 34f * k * fexp(-(dy * dy))
        }
        y += fsin(t * 0.3f + index * 6.28f) * 6f * k
        return y
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val step = STEP_PX * k
        for (i in 0 until LINES) {
            val position = i / (LINES - 1).toFloat()
            val baseY = position * (height + 80f * k) - 40f * k
            val bell = fsin(position * 3.1415927f)
            val alpha = 0.18f + 0.36f * bell
            val color = if (position > 0.55f) secondary else accent
            val path = Path()
            var x = -10f * k
            var first = true
            while (x <= width + 10f * k) {
                val y = contourY(baseY, x, i)
                if (first) {
                    path.moveTo(x, y)
                    first = false
                } else {
                    path.lineTo(x, y)
                }
                x += step
            }
            scope.drawPath(
                path = path,
                color = color.atAlpha(alpha),
                style = Stroke(width = 1f * k)
            )
        }

        // Вертикальные нити координатной сетки — техно-фактура, один путь.
        val grid = Path()
        var gx = 0f
        while (gx <= width) {
            grid.moveTo(gx, 0f)
            grid.lineTo(gx, height)
            gx += GRID_PX * k
        }
        scope.drawPath(
            path = grid,
            color = accent.atAlpha(0.085f),
            style = Stroke(width = 1f * k)
        )

        if (motion.hasTouch) {
            scope.drawGlowDot(
                x = motion.touchX,
                y = motion.touchY,
                radius = 34f * k,
                color = accent,
                alpha = 0.16f
            )
        }
    }
}

/* ==========================================================================
   4 · NEURAL — «Нейросеть»: гексагональная решётка с электрическими импульсами
   ========================================================================== */

private class NeuralEngine(private val motion: BackgroundMotion) : BackgroundEngine {

    private companion object {
        /** Шаг решётки в «демо-пространстве» прототипа. */
        const val STEP = 62f
        const val PULSE_LIMIT = 40
    }

    private class Node(val ox: Float, val oy: Float, val ph: Float) {
        var x = ox
        var y = oy
    }

    private class Pulse(var edge: Int, var progress: Float, val speed: Float)

    private val nodes = ArrayList<Node>(160)
    private val edges = ArrayList<IntArray>(320)
    private val pulses = ArrayList<Pulse>(PULSE_LIMIT)
    private val random = Random(0x4EE0A1CE)
    private var width = 0f
    private var height = 0f
    private var k = 1f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (nodes.isNotEmpty() &&
            abs(width - this.width) < 1f && abs(height - this.height) < 1f
        ) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        nodes.clear()
        edges.clear()
        pulses.clear()
        val step = STEP * k
        val rowHeight = step * 0.87f
        // Колонки и ряды нумеруем сами: индексы рёбер считаются по (row, col),
        // а не по округлённым координатам — никаких коллизий и лишних хешей.
        val gridIndex = HashMap<Int, Int>(512)
        var row = 0
        var y = -rowHeight
        while (y < height + rowHeight) {
            val offset = (row % 2) * step / 2f
            var col = 0
            var x = -step
            while (x < width + step) {
                gridIndex[row * 1000 + col] = nodes.size
                nodes.add(
                    Node(
                        ox = x + offset,
                        oy = y,
                        ph = random.nextFloat() * TAU
                    )
                )
                x += step
                col++
            }
            y += rowHeight
            row++
        }
        // Соседи в гекс-решётке: вправо, вниз, вниз-вправо, вниз-влево.
        val dirs = intArrayOf(
            1, 0,
            0, 1,
            1, 1,
            -1, 1
        )
        var d = 0
        while (d < dirs.size) {
            val dRow = dirs[d]
            val dCol = dirs[d + 1]
            for (i in nodes.indices) {
                val rowOfNode = i / 1000
                val colOfNode = i % 1000
                val j = gridIndex[(rowOfNode + dRow) * 1000 + (colOfNode + dCol)]
                if (j != null && j > i) {
                    edges.add(intArrayOf(i, j))
                }
            }
            d += 2
        }
    }

    override fun update(motion: BackgroundMotion) {
        if (width <= 0f || height <= 0f || nodes.isEmpty()) return
        val t = motion.time
        val tx = motion.touchX
        val ty = motion.touchY
        val hasTouch = motion.hasTouch
        val reach = 150f * k
        for (n in nodes) {
            var pullX = motion.tiltX * 7f * k * ((n.ox - width / 2f) / width) +
                fsin(t * 0.4f + n.ph) * 1.6f - 1.6f
            var pullY = motion.tiltY * 7f * k * ((n.oy - height / 2f) / height) +
                fcos(t * 0.35f + n.ph) * 1.6f - 1.6f
            if (hasTouch) {
                val d = fhypot(n.ox - tx, n.oy - ty)
                if (d < reach) {
                    val force = (1f - d / reach) * 9f * k
                    pullX += ((tx - n.ox) / (d + 0.01f)) * force
                    pullY += ((ty - n.oy) / (d + 0.01f)) * force
                }
            }
            n.x = n.ox + pullX
            n.y = n.oy + pullY
        }

        // Импульсы: рождаются случайно, на развилке узел выбирает новую связь.
        val spawn = 0.05f + motion.impulse * 0.22f
        if (random.nextFloat() < spawn && edges.isNotEmpty()) {
            pulses.add(
                Pulse(
                    edge = (random.nextFloat() * edges.size).toInt()
                        .coerceIn(0, edges.size - 1),
                    progress = 0f,
                    speed = 0.9f + random.nextFloat() * 0.8f
                )
            )
        }
        val dt = motion.dt
        var index = pulses.size - 1
        while (index >= 0) {
            val pulse = pulses[index]
            pulse.progress += dt * pulse.speed
            if (pulse.progress >= 1f) {
                val edge = edges[pulse.edge]
                val node = edge[1]
                var moved = false
                if (random.nextFloat() < 0.65f) {
                    // Из развилки вперёд — по любой связи этого узла.
                    var best = -1
                    for (e in edges.indices) {
                        if (edges[e][0] == node || edges[e][1] == node) {
                            if (random.nextInt(4) == 0) {
                                best = e
                                break
                            }
                        }
                    }
                    if (best >= 0) {
                        pulse.edge = best
                        pulse.progress = 0f
                        moved = true
                    }
                }
                if (moved) {
                    index--
                    continue
                }
                pulses.removeAt(index)
            }
            index--
        }
        while (pulses.size > PULSE_LIMIT) {
            pulses.removeAt(0)
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f || nodes.isEmpty()) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val t = motion.time
        val tx = motion.touchX
        val ty = motion.touchY
        val hasTouch = motion.hasTouch
        val near = 110f * k
        val nodeStroke = 1f * k

        // Все «обычные» связи — один путь; связи у пальца — вторым, ярче.
        val links = Path()
        val linksNear = Path()
        for (edge in edges) {
            val a = nodes[edge[0]]
            val b = nodes[edge[1]]
            if (hasTouch) {
                val midX = (a.x + b.x) / 2f
                val midY = (a.y + b.y) / 2f
                val path = if (fhypot(midX - tx, midY - ty) < near) linksNear else links
                path.moveTo(a.x, a.y)
                path.lineTo(b.x, b.y)
            } else {
                links.moveTo(a.x, a.y)
                links.lineTo(b.x, b.y)
            }
        }
        scope.drawPath(links, accent.atAlpha(0.19f), style = Stroke(nodeStroke))
        if (hasTouch) {
            scope.drawPath(linksNear, accent.atAlpha(0.42f), style = Stroke(nodeStroke))
        }

        // Узлы — окружности, сгруппированные в один путь.
        val nodePath = Path()
        val nodeNear = Path()
        for (n in nodes) {
            val brightness = abs(fsin(t * 0.8f + n.ph))
            val radius = (1.2f + 0.9f * brightness) * k
            val target = if (hasTouch && fhypot(n.x - tx, n.y - ty) < 130f * k) {
                nodeNear
            } else {
                nodePath
            }
            target.moveTo(n.x + radius, n.y)
            target.addOval(
                Rect(n.x - radius, n.y - radius, n.x + radius, n.y + radius)
            )
        }
        scope.drawPath(nodePath, accent.atAlpha(0.62f))
        if (hasTouch) {
            scope.drawPath(nodeNear, secondary.atAlpha(0.85f))
        }

        // Импульсы: точка бежит по связи от узла к узлу.
        for (pulse in pulses) {
            val edge = edges.getOrNull(pulse.edge) ?: continue
            val a = nodes[edge[0]]
            val b = nodes[edge[1]]
            val px = a.x + (b.x - a.x) * pulse.progress
            val py = a.y + (b.y - a.y) * pulse.progress
            val tailX = px - (b.x - a.x) * 0.06f
            val tailY = py - (b.y - a.y) * 0.06f
            scope.drawLine(
                color = secondary.atAlpha(0.75f),
                start = Offset(tailX, tailY),
                end = Offset(px, py),
                strokeWidth = 1.5f * k
            )
            scope.drawCircle(
                color = accent.atAlpha(0.95f),
                radius = 1.9f * k,
                center = Offset(px, py)
            )
        }
    }
}

/* ==========================================================================
   5 · MAGNETIC — «Интерференция»: кольца трёх источников и магнитные стрелки
   ========================================================================== */

private class MagneticEngine(private val motion: BackgroundMotion) : BackgroundEngine {

    private companion object {
        const val COLS = 11
        const val ROWS = 22
    }

    private class Source(val x: Float, val y: Float, val w: Float)

    private val sources = ArrayList<Source>(3)
    private var width = 0f
    private var height = 0f
    private var k = 1f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        sources.clear()
        sources.add(Source(width * 0.2f, height * 0.25f, 1.0f))
        sources.add(Source(width * 0.85f, height * 0.55f, -0.8f))
        sources.add(Source(width * 0.35f, height * 0.85f, 0.7f))
    }

    override fun update(motion: BackgroundMotion) = Unit

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val t = motion.time
        val maxRadius = 560f * k

        // Интерференционные кольца источников — аддитивно.
        for (s in sources.indices) {
            val src = sources[s]
            val cx = src.x + fsin(t * 0.25f + s) * 30f * k + motion.tiltX * 26f * k
            val cy = src.y + fcos(t * 0.2f + s * 2f) * 36f * k + motion.tiltY * 26f * k
            for (ring in 0 until 9) {
                var radius = (t * 42f * src.w * k + ring * 62f * k) % maxRadius
                if (radius < 0f) radius += maxRadius
                val alpha = (1f - radius / maxRadius) * 0.34f
                scope.drawCircle(
                    color = (if (s % 2 == 1) secondary else accent).atAlpha(alpha),
                    radius = radius,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1f * k),
                    blendMode = BlendMode.Plus
                )
            }
        }

        // Поле «магнитных стрелок»: разреженная сетка, все штрихи одним путём.
        val arrows = Path()
        val cellW = width / COLS
        val cellH = height / ROWS
        val hasTouch = motion.hasTouch
        for (i in 0 until COLS) {
            for (j in 0 until ROWS) {
                val x = (i + 0.5f) * cellW
                val y = (j + 0.5f) * cellH
                var vx = fsin(y / k * 0.02f + t * 0.3f) * 0.6f
                var vy = fcos(x / k * 0.02f - t * 0.25f) * 0.6f
                if (hasTouch) {
                    val dx = x - motion.touchX
                    val dy = y - motion.touchY
                    val d = fhypot(dx, dy).coerceAtLeast(1f)
                    val force = fexp(-d / (150f * k)) * 2.4f
                    vx += (dx / d) * force
                    vy += (dy / d) * force
                }
                val angle = atan2(vy, vx)
                val length = (3.2f + minOf(2.2f, fhypot(vx, vy))) * k
                val cosA = fcos(angle) * length
                val sinA = fsin(angle) * length
                arrows.moveTo(x - cosA, y - sinA)
                arrows.lineTo(x + cosA, y + sinA)
            }
        }
        scope.drawPath(
            path = arrows,
            color = accent.atAlpha(0.46f),
            style = Stroke(width = 1f * k)
        )

        // «Ударная волна» касания: расходящееся кольцо.
        if (hasTouch) {
            val radius = 24f * k
            scope.drawGlowDot(motion.touchX, motion.touchY, radius * 2.4f, secondary, 0.22f)
            scope.drawCircle(
                color = secondary.atAlpha(0.35f),
                radius = radius,
                center = Offset(motion.touchX, motion.touchY),
                style = Stroke(width = 2f * k)
            )
        }
    }
}

/* ==========================================================================
   6 · PRISM — «Призма»: геометрические шарды трёх глубин с параллаксом
   ========================================================================== */

private class PrismEngine(private val motion: BackgroundMotion) : BackgroundEngine {

    private companion object {
        const val SHARDS = 46
    }

    private class Shard(
        var x: Float,
        var y: Float,
        val w: Float,
        val h: Float,
        val depth: Float,
        val speed: Float,
        val rot: Float,
        val hue: Float
    ) {
        var vx = 0f
        var vy = 0f
    }

    private val shards = ArrayList<Shard>(SHARDS)
    private val random = Random(0x9A15EED)

    private var width = 0f
    private var height = 0f
    private var k = 1f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (shards.isNotEmpty() &&
            abs(width - this.width) < 1f && abs(height - this.height) < 1f
        ) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        if (shards.isEmpty()) {
            repeat(SHARDS) {
                shards.add(
                    Shard(
                        x = random.nextFloat() * width,
                        y = random.nextFloat() * height,
                        w = (26f + random.nextFloat() * 48f) * k,
                        h = (4f + random.nextFloat() * 8f) * k,
                        depth = 0.25f + random.nextFloat() * 0.75f,
                        speed = 14f + random.nextFloat() * 32f,
                        rot = -0.5f + random.nextFloat(),
                        hue = random.nextFloat()
                    )
                )
            }
        }
    }

    override fun update(motion: BackgroundMotion) {
        if (width <= 0f || height <= 0f || shards.isEmpty()) return
        val ff = motion.frameFactor
        if (ff <= 0f) return
        val t = motion.time
        // Затухание «на кадр при 60 Гц», пересчитанное на длину этого кадра.
        val damping = (1f - 0.06f * ff).coerceIn(0.55f, 1f)
        for (s in shards) {
            // Вертикальный поток: пиксели/сек демо-пространства × k.
            s.y += s.speed * s.depth * 2.2f * k * motion.dt
            // Боковое покачивание и наклон — пиксели/кадр при 60 Гц.
            s.x += (fsin(t * 0.6f + s.rot * 8f) * 0.35f +
                motion.tiltX * 0.8f * s.depth) * k * ff
            if (motion.hasTouch) {
                val dx = s.x - motion.touchX
                val dy = s.y - motion.touchY
                val d = fhypot(dx, dy).coerceAtLeast(1f)
                val reach = 150f * k
                if (d < reach) {
                    val force = (1f - d / reach) * 3.4f * s.depth
                    s.vx += (dx / d) * force * 0.5f * ff
                    s.vy += (dy / d) * force * 0.5f * ff
                }
            }
            s.vx *= damping
            s.vy *= damping
            s.x += s.vx * k * ff
            s.y += s.vy * k * ff
            if (s.y > height + 40f * k) {
                s.y = -40f * k
                s.x = random.nextFloat() * width
                s.vx = 0f
                s.vy = 0f
            }
            if (s.x < -60f * k) s.x = width + 40f * k
            if (s.x > width + 60f * k) s.x = -40f * k
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val border = ArenaDesign.Border
        val t = motion.time

        // Струны заднего плана — до шардов, одним путём.
        val strings = Path()
        for (st in 0 until 7) {
            val x0 = (st / 6f) * width + fsin(t * 0.3f + st) * 20f * k
            strings.moveTo(x0, 0f)
            strings.lineTo(x0 + 60f * k + motion.tiltX * 40f * k, height)
        }
        scope.drawPath(strings, border.atAlpha(0.5f), style = Stroke(width = 1f * k))

        for (s in shards) {
            val alpha = 0.05f + 0.17f * s.depth
            val color = if (s.hue < 0.7f) accent else secondary
            val angle = (s.rot + fsin(t * 0.4f + s.hue * 6f) * 0.15f +
                motion.tiltX * 0.12f) * RAD_TO_DEG
            scope.withTransform(
                transformBlock = {
                    translate(s.x, s.y)
                    rotate(degrees = angle, pivot = Offset.Zero)
                },
                drawBlock = {
                    drawRect(
                        color = color.atAlpha(alpha),
                        topLeft = Offset(-s.w / 2f, -s.h / 2f),
                        size = Size(s.w, s.h)
                    )
                    drawRect(
                        color = color.atAlpha(alpha * 1.6f),
                        topLeft = Offset(-s.w / 2f, -s.h / 2f),
                        size = Size(s.w * 0.35f, s.h)
                    )
                }
            )
        }

        if (motion.hasTouch) {
            scope.drawGlowDot(motion.touchX, motion.touchY, 30f * k, accent, 0.12f)
        }
    }
}

/* ==========================================================================
   7 · PLANKTON — «Планктон»: текущий фон приложения (эпоха v1.0–v1.5.1)
   Физика сохранена дословно: ParticleField из ParticleBackground v1.5.1.
   ========================================================================== */

private class PlanktonEngine(
    private val motion: BackgroundMotion,
    private val count: Int,
    private val minRadiusPx: Float,
    private val maxRadiusPx: Float
) : BackgroundEngine {

    private val field = ParticleField(count, minRadiusPx, maxRadiusPx)
    private var width = 0f
    private var height = 0f
    private var linkDistance = 0f
    private var lineStroke = 1f
    private var touchRadius = 0f

    fun configure(linkDistancePx: Float, lineStrokePx: Float, touchRadiusPx: Float) {
        linkDistance = linkDistancePx
        lineStroke = lineStrokePx
        touchRadius = touchRadiusPx
    }

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        // ParticleField сам решает, когда пересобрать точки и когда просто
        // запомнить новый размер — при выезде клавиатуры частицы не прыгают.
        field.ensureSize(width, height)
        this.width = width
        this.height = height
    }

    override fun update(motion: BackgroundMotion) {
        field.update(
            dt = motion.dt,
            driftX = motion.driftX,
            driftY = motion.driftY,
            impulse = motion.impulse,
            touch = if (motion.hasTouch) Offset(motion.touchX, motion.touchY) else null,
            touchRadius = touchRadius,
            phase = motion.time.toDouble()
        )
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        field.draw(
            scope = scope,
            linkDistance = linkDistance,
            lineStroke = lineStroke,
            phase = motion.time.toDouble()
        )
    }
}

/* ==========================================================================
   ХОСТ: сенсор, цикл кадров и выбор движка
   ========================================================================== */

/**
 * Общий цикл всех семи фонов: один пакет кадров, одна шина движения,
 * один сенсор. Стиль берётся из [AppSettings.backgroundStyle]; его смена
 * не пересоздаёт сенсор и цикл кадров — меняется только движок, поэтому
 * переключение в настройках мгновенное. По умолчанию — «Планктон».
 *
 * @param flowParticleCount частиц «Потока»: 400 — безопасный запас 60 FPS.
 */
@Composable
fun ParticleBackground(
    modifier: Modifier = Modifier,
    particleCount: Int = 38,
    touchState: ParticleTouchState = rememberParticleTouchState(),
    flowParticleCount: Int = FLOW_PARTICLES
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

    val motion = remember { BackgroundMotion() }
    val sensorDrift = remember { SensorDrift() }
    val lifecycleOwner = remember(context) { context.findLifecycleOwner() }
    var frameTick by remember { mutableStateOf(0L) }

    // Движок рождается один раз на стиль и живёт между поворотами экрана.
    val engine = remember(
        AppSettings.backgroundStyle,
        particleCount,
        flowParticleCount,
        minRadiusPx,
        maxRadiusPx
    ) {
        when (AppSettings.backgroundStyle) {
            BackgroundStyle.PARTICLES -> PlanktonEngine(
                motion = motion,
                count = particleCount,
                minRadiusPx = minRadiusPx,
                maxRadiusPx = maxRadiusPx
            ).also { it.configure(linkDistancePx, lineStrokePx, touchRadiusPx) }

            BackgroundStyle.AURORA -> AuroraEngine(motion)
            BackgroundStyle.FLOW -> FlowEngine(motion, flowParticleCount)
            BackgroundStyle.TOPOGRAPHY -> TopoEngine(motion)
            BackgroundStyle.NEURAL -> NeuralEngine(motion)
            BackgroundStyle.INTERFERENCE -> MagneticEngine(motion)
            BackgroundStyle.PRISM -> PrismEngine(motion)
        }
    }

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

    LaunchedEffect(engine, sensorDrift, touchState) {
        var previousFrame = 0L
        // Ноль времени — первый кадр: маленькие float-числа без потери точности.
        var origin = 0L
        while (true) {
            withFrameNanos { now ->
                if (origin == 0L) origin = now
                val dt = if (previousFrame == 0L) {
                    0f
                } else {
                    ((now - previousFrame) / 1_000_000f).coerceIn(0f, 32f) / 1000f
                }
                previousFrame = now
                val phase = (now - origin) / 1_000_000_000.0
                motion.pump(
                    dtIn = dt,
                    timeIn = phase.toFloat(),
                    driftXIn = sensorDrift.tiltX,
                    driftYIn = sensorDrift.tiltY,
                    impulseIn = sensorDrift.impulse,
                    touch = touchState.offset
                )
                engine.update(motion)
                sensorDrift.decay(dt)
                frameTick = now
            }
        }
    }

    Canvas(modifier = modifier) {
        // frameTick читается, чтобы кадр перерисовывался на каждом тике.
        @Suppress("UNUSED_VARIABLE")
        val frame = frameTick
        engine.resize(size.width, size.height)
        engine.draw(this)
    }
}

/* ==========================================================================
   МИНИ-ПРЕВЬЮ ДЛЯ НАСТРОЕК
   Компактная процедурная миниатюра 36×24.dp: характерный узор каждого
   фона в цветах текущей палитры. Рисуется статично (время = 0) — это
   иконка, а не второй живой фон, поэтому в настройках она ничего не стоит.
   ========================================================================== */

/** Мягкое круглое пятно для превью: радиальный градиент без накопления. */
private fun DrawScope.thumbGlow(x: Float, y: Float, radius: Float, color: Color, alpha: Float) {
    if (radius <= 0f || alpha <= 0f) return
    val brush = Brush.radialGradient(
        colors = listOf(color.atAlpha(alpha), color.atAlpha(0f)),
        center = Offset(x, y),
        radius = radius
    )
    drawCircle(brush = brush, radius = radius, center = Offset(x, y))
}

/**
 * Миниатюра выбранного фона: `36.dp × 24.dp` на Canvas.
 * Палитра берётся из [ArenaDesign], поэтому превью мгновенно следует
 * за сменой темы, как и весь интерфейс.
 */
@Composable
fun BackgroundPreviewThumb(
    style: BackgroundStyle,
    modifier: Modifier = Modifier
) {
    val glow = ArenaDesign.Glow
    Canvas(
        modifier = modifier
            .defaultMinSize(minWidth = 36.dp, minHeight = 24.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(ArenaDesign.Background)
            .border(1.dp, ArenaDesign.Border, RoundedCornerShape(3.dp))
    ) {
        drawBackgroundPreview(style, glow)
    }
}

/**
 * Рисует узор миниатюры. Вынесено из Composable в отдельную функцию
 * DrawScope, чтобы превью можно было переиспользовать в любом канвасе
 * и покрыть тестом без композиции.
 */
internal fun DrawScope.drawBackgroundPreview(style: BackgroundStyle, glow: Float) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val muted = ArenaDesign.TextMuted
    val unit = minOf(w, h)
    val thin = (unit * 0.03f).coerceAtLeast(0.6f)

    when (style) {
        BackgroundStyle.PARTICLES -> {
            // Планктон: точки трёх глубин и пара созвездий-линий.
            val px = floatArrayOf(0.18f, 0.36f, 0.55f, 0.74f, 0.88f, 0.30f, 0.62f, 0.47f)
            val py = floatArrayOf(0.30f, 0.68f, 0.26f, 0.62f, 0.38f, 0.45f, 0.78f, 0.86f)
            val links = Path()
            links.moveTo(px[0] * w, py[0] * h)
            links.lineTo(px[1] * w, py[1] * h)
            links.lineTo(px[2] * w, py[2] * h)
            links.lineTo(px[3] * w, py[3] * h)
            links.moveTo(px[1] * w, py[1] * h)
            links.lineTo(px[6] * w, py[6] * h)
            drawPath(links, accent.atAlpha(0.35f), style = Stroke(width = thin))
            for (i in px.indices) {
                val radius = if (i % 3 == 0) thin * 2.2f else thin * 1.5f
                drawCircle(
                    color = if (i % 4 == 0) secondary.atAlpha(0.9f) else accent.atAlpha(0.85f),
                    radius = radius,
                    center = Offset(px[i] * w, py[i] * h)
                )
            }
        }

        BackgroundStyle.AURORA -> {
            // Сияние: два мягких пятна + три луча.
            thumbGlow(w * 0.34f, h * 0.42f, w * 0.55f, accent, 0.5f)
            thumbGlow(w * 0.70f, h * 0.66f, w * 0.50f, secondary, 0.42f)
            val rays = Path()
            for (i in 0 until 3) {
                val x = (0.28f + i * 0.22f) * w
                rays.moveTo(x, h * 0.12f)
                rays.lineTo(x + w * 0.05f, h * 0.92f)
            }
            drawPath(rays, accent.atAlpha(0.30f), style = Stroke(width = thin))
        }

        BackgroundStyle.FLOW -> {
            // Поток: три синус-линии и частицы на них.
            val t = 0f
            for (line in 0 until 3) {
                val base = (0.34f + line * 0.18f) * h
                val path = Path()
                var x = 0f
                var first = true
                while (x <= w) {
                    val y = base +
                        sin((x / w * 6.2f + line * 1.9f + t).toDouble()).toFloat() * h * 0.14f
                    if (first) {
                        path.moveTo(x, y)
                        first = false
                    } else {
                        path.lineTo(x, y)
                    }
                    x += w / 22f
                }
                drawPath(
                    path = path,
                    color = (if (line % 2 == 0) accent else secondary).atAlpha(0.55f),
                    style = Stroke(width = thin)
                )
            }
            drawCircle(secondary.atAlpha(0.9f), thin * 1.8f, Offset(w * 0.62f, h * 0.46f))
            drawCircle(accent.atAlpha(0.9f), thin * 1.5f, Offset(w * 0.30f, h * 0.70f))
        }

        BackgroundStyle.TOPOGRAPHY -> {
            // Топография: пять вложенных контурных линий.
            for (line in 0 until 5) {
                val base = (0.22f + line * 0.15f) * h
                val path = Path()
                var x = 0f
                var first = true
                while (x <= w) {
                    val y = base +
                        sin((x / w * 4.4f + line * 0.8f).toDouble()).toFloat() * h * 0.10f
                    if (first) {
                        path.moveTo(x, y)
                        first = false
                    } else {
                        path.lineTo(x, y)
                    }
                    x += w / 20f
                }
                drawPath(
                    path = path,
                    color = (if (line > 2) secondary else accent).atAlpha(0.42f),
                    style = Stroke(width = thin)
                )
            }
        }

        BackgroundStyle.NEURAL -> {
            // Нейросеть: гекс-точки и связи с импульсом.
            val points = arrayOf(
                floatArrayOf(0.16f, 0.30f), floatArrayOf(0.42f, 0.22f),
                floatArrayOf(0.68f, 0.34f), floatArrayOf(0.86f, 0.20f),
                floatArrayOf(0.26f, 0.62f), floatArrayOf(0.52f, 0.56f),
                floatArrayOf(0.78f, 0.64f), floatArrayOf(0.40f, 0.84f)
            )
            val links = Path()
            val chain = intArrayOf(0, 1, 2, 3, 2, 5, 4, 1, 5, 6, 5, 7)
            var i = 0
            while (i < chain.size - 1) {
                val a = points[chain[i]]
                val b = points[chain[i + 1]]
                links.moveTo(a[0] * w, a[1] * h)
                links.lineTo(b[0] * w, b[1] * h)
                i += 2
            }
            drawPath(links, accent.atAlpha(0.45f), style = Stroke(width = thin))
            for (point in points) {
                drawCircle(accent.atAlpha(0.8f), thin * 1.6f, Offset(point[0] * w, point[1] * h))
            }
            drawCircle(secondary.atAlpha(1f), thin * 2.2f, Offset(0.52f * w, 0.56f * h))
        }

        BackgroundStyle.INTERFERENCE -> {
            // Интерференция: три кольца с общим центром + стрелки поля.
            drawCircle(accent.atAlpha(0.55f), w * 0.44f, Offset(w * 0.40f, h * 0.56f), style = Stroke(thin))
            drawCircle(accent.atAlpha(0.38f), w * 0.30f, Offset(w * 0.40f, h * 0.56f), style = Stroke(thin))
            drawCircle(secondary.atAlpha(0.42f), w * 0.16f, Offset(w * 0.40f, h * 0.56f), style = Stroke(thin))
            val arrows = Path()
            for (i in 0 until 6) {
                val x = (0.10f + i * 0.15f) * w
                val angle = -0.6f + i * 0.25f
                val dx = cos(angle.toDouble()).toFloat() * unit * 0.07f
                val dy = sin(angle.toDouble()).toFloat() * unit * 0.07f
                arrows.moveTo(x - dx, h * 0.16f - dy)
                arrows.lineTo(x + dx, h * 0.16f + dy)
            }
            drawPath(arrows, muted.atAlpha(0.75f), style = Stroke(thin))
        }

        BackgroundStyle.PRISM -> {
            // Призма: три наклонных шарда разных глубин + струны.
            val strings = Path()
            strings.moveTo(w * 0.20f, 0f)
            strings.lineTo(w * 0.28f, h)
            strings.moveTo(w * 0.62f, 0f)
            strings.lineTo(w * 0.54f, h)
            drawPath(strings, muted.atAlpha(0.35f), style = Stroke(thin))
            val shardColors = arrayOf(accent.atAlpha(0.85f), secondary.atAlpha(0.75f), accent.atAlpha(0.45f))
            val sx = floatArrayOf(0.24f, 0.52f, 0.72f)
            val sy = floatArrayOf(0.34f, 0.58f, 0.26f)
            val sw = floatArrayOf(0.34f, 0.28f, 0.20f)
            for (i in 0 until 3) {
                rotate(degrees = -14f + i * 9f, pivot = Offset(sx[i] * w, sy[i] * h)) {
                    drawRect(
                        color = shardColors[i],
                        topLeft = Offset((sx[i] - sw[i] / 2f) * w, sy[i] * h - thin * 1.5f),
                        size = Size(sw[i] * w, thin * 3f)
                    )
                }
            }
        }
    }

    // Неоновая тема: лёгкая подсветка краёв миниатюры, как у карточек.
    if (glow > 0f) {
        drawRect(
            color = accent.atAlpha(0.06f * glow)
        )
    }
}
