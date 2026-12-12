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
import kotlin.math.floor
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
 * Дизайн-система GenImport Tech-Minimalism: графитово-синий фон,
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

    /** Строгий графитово-серый стиль: холодная платина и янтарь. */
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

private fun Context.findLifecycleOwner(): LifecycleOwner? {
    var current: Context? = this
    while (current != null) {
        if (current is LifecycleOwner) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}

private const val SHAKE_THRESHOLD = 6.5f

/**
 * Калибровка «телефон в руке».
 *
 * Сырой акселерометр всегда содержит постоянную g, а поза руки у каждого
 * своя. Если принять первый отсчёт за ноль, то телефон, взятый в руку,
 * качает фон резкими рывками. Поэтому:
 *
 *  - 15 стартовых отсчётов ([calibrationSamples]) усредняются как
 *    естественная поза смартфона в руке; процесс повторяется на каждом
 *    `ON_RESUME`, потому что после возврата из кармана поза всегда другая;
 *  - пока идёт усреднение, наклоны молчат (tilt = 0), чтобы первый же
 *    отсчёт не дёрнул картинку;
 *  - отклонение проходит мягкую мёртвую зону [deadzone]: микротремор руки
 *    и вибрация на столе не трогают фон;
 *  - база догоняет позу фильтром 0.985 / 0.015, поэтому медленный наклон
 *    телефона ощущается как вес, а не как ступенька;
 *  - наклон ограничен [maxTilt] и сглажен по времени [tiltResponse]:
 *    движение весомое, инерционное и плавное.
 */
private class SensorDrift {

    /** Наклон в пределах ±[maxTilt]: больше физически бессмысленно. */
    companion object {
        const val calibrationSamples = 15
        const val deadzone = 0.35f
        const val maxTilt = 6f
        const val lowPassBase = 0.985f
        const val lowPassNew = 0.015f

        /** Доля догона за кадр для уже отфильтрованного наклона. */
        const val tiltResponse = 0.16f
    }

    @Volatile
    var baseX = 0f

    @Volatile
    var baseY = 0f

    /** Сколько отсчётов осталось осреднить до начала работы. */
    @Volatile
    var samplesLeft = 0

    @Volatile
    var calibrated = false

    @Volatile
    var tiltX = 0f

    @Volatile
    var tiltY = 0f

    /** Сглаженный наклон, который читает фон. */
    @Volatile
    var smoothX = 0f

    @Volatile
    var smoothY = 0f

    @Volatile
    var impulse = 0f

    private var sumX = 0f
    private var sumY = 0f

    /**
     * Вызывается на старте и на ON_RESUME: начинается усреднение новой позы.
     * Пока идут 15 отсчётов, фон получает нулевой наклон — никаких рывков.
     */
    fun resetCalibration() {
        calibrated = false
        samplesLeft = calibrationSamples
        sumX = 0f
        sumY = 0f
        baseX = 0f
        baseY = 0f
        tiltX = 0f
        tiltY = 0f
        smoothX = 0f
        smoothY = 0f
        impulse = 0f
    }

    fun onAcceleration(x: Float, y: Float, z: Float) {
        if (!calibrated) {
            sumX += x
            sumY += y
            samplesLeft--
            if (samplesLeft <= 0) {
                baseX = sumX / calibrationSamples
                baseY = sumY / calibrationSamples
                calibrated = true
            }
            // Встряску ловим даже во время калибровки: она не зависит от нуля.
            updateImpulse(x, y, z)
            return
        }

        baseX = baseX * lowPassBase + x * lowPassNew
        baseY = baseY * lowPassBase + y * lowPassNew

        tiltX = withDeadzone(x - baseX)
        tiltY = withDeadzone(y - baseY)
        updateImpulse(x, y, z)
    }

    /** Мёртвая зона: под [deadzone] наклон ровно ноль, выше — линейно. */
    private fun withDeadzone(value: Float): Float {
        val magnitude = abs(value)
        if (magnitude <= deadzone) return 0f
        val beyond = (magnitude - deadzone).coerceAtMost(maxTilt)
        return if (value < 0f) -beyond else beyond
    }

    private fun updateImpulse(x: Float, y: Float, z: Float) {
        val magnitude = sqrt(x * x + y * y + z * z)
        val delta = abs(magnitude - SensorManager.GRAVITY_EARTH)
        if (delta > SHAKE_THRESHOLD) {
            impulse = (delta - SHAKE_THRESHOLD).coerceAtMost(14f)
        }
    }

    /**
     * Временное сглаживание наклона и затухание встряски. Вызывается раз в
     * кадр до отрисовки фона: даже если сенсор прислал резкий скачок,
     * картинка идёт к новой позе плавно, по [tiltResponse].
     */
    fun smooth(dt: Float) {
        val k = (tiltResponse * dt * 60f).coerceIn(0f, 1f)
        smoothX += (tiltX - smoothX) * k
        smoothY += (tiltY - smoothY) * k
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
   CONSTELLATIONS — «Созвездия»: фон по умолчанию (бывший «Планктон»)
   --------------------------------------------------------------------------
   Наш проверенный звёздный планктон: 38 частиц на трёх глубинах, параллакс,
   плавный дрейф без скачков и линии-созвездия между соседями. Физика —
   ParticleField из v1.5.1 без изменений: крейсерское плавание, мягкое
   возвращение к базовой скорости, тороидальный перенос через края.
   Наклон и встряска приходят из SensorDrift, палец отталкивает частицы
   волной и притягивает их, когда прижат.
   ========================================================================== */

private class ConstellationsEngine(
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
   FROSTED_GLASS — «Стекло»: матовые пластины, скошенные грани, блик по краю
   --------------------------------------------------------------------------
   Нейтральный абстрактный эффект без кричащих цветов: 14 крупных
   полупрозрачных пластин на трёх слоях глубины медленно дрейфуют.
   У каждой пластины есть:
     • заливка — очень спокойная, в цвете панели темы (surface/border);
     • скос — светлая грань толщиной 1–2 px по верхней и левой кромке;
     • specular-блик — короткий яркий штрих на кромке, который переливается
       вдоль грани в зависимости от наклона телефона: тилт задаёт «угол
       освещения», и блик скользит по пластине, как по стеклу на свету;
     • преломление при касании — пластины рядом с пальцем слегка
       раздвигаются в стороны и получают более яркую кромку.
   ========================================================================== */

private class FrostedGlassEngine(private val motion: BackgroundMotion) : BackgroundEngine {

    private companion object {
        /** Всего пластин: 12–16 по ТЗ, берём середину. */
        const val PLATES = 14
        /** Радиус влияния пальца в «демо-пространстве» прототипа. */
        const val TOUCH_REACH = 150f
    }

    /**
     * Пластина: позиция, размер, угол, глубина. [tiltX]/[tiltY] — наклон
     * гранёного стекла относительно экрана, он даёт перекос проекции.
     */
    private class Plate(
        var x: Float,
        var y: Float,
        val w: Float,
        val h: Float,
        val angle: Float,
        val depth: Float,
        val speed: Float,
        val phase: Float,
        /** Смещение блика вдоль кромки, 0..1. */
        val glossPhase: Float,
        /** Слой: 0 — дальний, 2 — ближний. */
        val layer: Int
    ) {
        var vx = 0f
        var vy = 0f
    }

    /** Пластины, отсортированные по глубине один раз: в кадре нет аллокаций. */
    private var drawOrder: List<Plate> = emptyList()

    private val plates = ArrayList<Plate>(PLATES)
    private val random = Random(0x6FA57EED)
    private var width = 0f
    private var height = 0f
    private var k = 1f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (plates.isNotEmpty() &&
            abs(width - this.width) < 1f && abs(height - this.height) < 1f
        ) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        if (plates.isEmpty()) {
            repeat(PLATES) { index ->
                val layer = index % 3
                // Чем ближе слой, тем крупнее и контрастнее пластина.
                val scale = 0.55f + layer * 0.25f
                plates.add(
                    Plate(
                        x = random.nextFloat() * width,
                        y = random.nextFloat() * height,
                        w = (74f + random.nextFloat() * 86f) * scale * k,
                        h = (96f + random.nextFloat() * 140f) * scale * k,
                        angle = (-14f + random.nextFloat() * 28f) * (1f + layer * 0.3f),
                        depth = 0.3f + layer * 0.3f + random.nextFloat() * 0.1f,
                        speed = (2.2f + random.nextFloat() * 3.4f) * (0.4f + layer * 0.35f),
                        phase = random.nextFloat() * TAU,
                        glossPhase = random.nextFloat(),
                        layer = layer
                    )
                )
            }
        } else {
            for (plate in plates) {
                plate.x = plate.x.coerceIn(0f, width)
                plate.y = plate.y.coerceIn(0f, height)
            }
        }
        drawOrder = plates.sortedBy { it.depth }
    }

    override fun update(motion: BackgroundMotion) {
        if (width <= 0f || height <= 0f || plates.isEmpty()) return
        val ff = motion.frameFactor
        if (ff <= 0f) return
        val t = motion.time
        for (plate in plates) {
            val parallax = 0.35f + plate.depth * 0.9f
            // Медленный дрейф по замкнутой синусоиде — без выхода за экран.
            var dx = fsin(t * 0.12f + plate.phase) * plate.speed * k * ff
            var dy = fcos(t * 0.09f + plate.phase * 1.3f) * plate.speed * k * ff
            // Наклон телефона сдвигает слои с параллаксом: ближние сильнее.
            dx += motion.tiltX * 0.55f * parallax * k * ff
            dy += motion.tiltY * 0.55f * parallax * k * ff

            if (motion.hasTouch) {
                val tx = plate.x - motion.touchX
                val ty = plate.y - motion.touchY
                val d = fhypot(tx, ty).coerceAtLeast(1f)
                val reach = TOUCH_REACH * k
                if (d < reach) {
                    // Раздвижение: пластины «расступаются» перед пальцем.
                    val force = (1f - d / reach) * 2.6f * plate.depth
                    plate.vx += (tx / d) * force * 0.22f * ff
                    plate.vy += (ty / d) * force * 0.22f * ff
                }
            }
            plate.vx = plate.vx * 0.9f + dx
            plate.vy = plate.vy * 0.9f + dy
            plate.x += plate.vx * 0.16f
            plate.y += plate.vy * 0.16f

            // Мягкий тороидальный перенос: пластина уходит за край и
            // возвращается с противоположной стороны, не «телепортируясь»
            // в поле зрения (перенос с запасом на половину размера).
            val padX = plate.w * 0.8f
            val padY = plate.h * 0.8f
            if (plate.x < -padX) plate.x = width + padX
            if (plate.x > width + padX) plate.x = -padX
            if (plate.y < -padY) plate.y = height + padY
            if (plate.y > height + padY) plate.y = -padY
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f || plates.isEmpty()) return
        val palette = ArenaDesign.palette
        val border = palette.border
        val surface = palette.surface
        val accent = ArenaDesign.Accent
        val t = motion.time
        // Наклон задаёт «угол света»: блик скользит вдоль кромки.
        val lightAngle = motion.tiltX * 0.9f + motion.tiltY * 0.45f

        // Дальние слои рисуем первыми: они бледнее и лежат под ближними.
        for (plate in drawOrder) {
            val layerAlpha = 0.045f + plate.depth * 0.075f
            val halfW = plate.w / 2f
            val halfH = plate.h / 2f

            scope.withTransform(
                transformBlock = {
                    translate(plate.x, plate.y)
                    rotate(degrees = plate.angle, pivot = Offset.Zero)
                },
                drawBlock = {
                    // Тело пластины: спокойная заливка в цвете панели темы.
                    drawRect(
                        color = surface.copy(alpha = layerAlpha * 1.25f),
                        topLeft = Offset(-halfW, -halfH),
                        size = Size(plate.w, plate.h)
                    )
                    // Внутренняя тонкая рамка — «матовое стекло в оправе».
                    drawRect(
                        color = border.copy(alpha = 0.20f + plate.depth * 0.18f),
                        topLeft = Offset(-halfW, -halfH),
                        size = Size(plate.w, plate.h),
                        style = Stroke(width = 1f * k)
                    )
                    // Скос: светлая грань по верхней и левой кромке.
                    val bevel = accent.copy(alpha = 0.06f + plate.depth * 0.07f)
                    drawLine(
                        color = bevel,
                        start = Offset(-halfW, -halfH),
                        end = Offset(halfW, -halfH),
                        strokeWidth = 1.6f * k
                    )
                    drawLine(
                        color = bevel,
                        start = Offset(-halfW, -halfH),
                        end = Offset(-halfW, halfH),
                        strokeWidth = 1.6f * k
                    )
                    // Тёмная нижняя грань: объём без цветных акцентов.
                    drawLine(
                        color = Color.Black.copy(alpha = 0.18f + plate.depth * 0.12f),
                        start = Offset(-halfW, halfH),
                        end = Offset(halfW, halfH),
                        strokeWidth = 1.4f * k
                    )

                    // Specular-блик: короткий штрих, скользящий по верхней
                    // кромке в зависимости от наклона телефона.
                    val glossRaw = plate.glossPhase +
                        lightAngle * (0.35f + plate.depth * 0.25f) +
                        fsin(t * 0.5f + plate.phase) * 0.12f
                    // Нормализация в 0..1: lightAngle бывает отрицательным,
                    // а Float.mod() вернул бы отрицательную фазу блика.
                    val glossCenter = glossRaw - floor(glossRaw)
                    val glossLength = plate.w * (0.18f + plate.depth * 0.14f)
                    val glossStart = -halfW + glossCenter * plate.w - glossLength / 2f
                    val glossEnd = glossStart + glossLength
                    val x0 = glossStart.coerceIn(-halfW, halfW)
                    val x1 = glossEnd.coerceIn(-halfW, halfW)
                    if (x1 > x0) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.10f + plate.depth * 0.16f),
                            start = Offset(x0, -halfH),
                            end = Offset(x1, -halfH),
                            strokeWidth = 2.2f * k,
                            cap = StrokeCap.Round
                        )
                        // Мягкое продолжение блика на боковую грань.
                        val sideRaw = glossCenter + 0.18f
                        val side = sideRaw - floor(sideRaw)
                        val sideY = -halfH + side * plate.h
                        val sideLen = plate.h * (0.10f + plate.depth * 0.10f)
                        drawLine(
                            color = Color.White.copy(alpha = 0.06f + plate.depth * 0.10f),
                            start = Offset(-halfW, sideY),
                            end = Offset(-halfW, (sideY + sideLen).coerceAtMost(halfH)),
                            strokeWidth = 1.8f * k,
                            cap = StrokeCap.Round
                        )
                    }
                }
            )

            // Кромка у пальца светится ярче: «палец прижимается к стеклу».
            if (motion.hasTouch) {
                val d = fhypot(plate.x - motion.touchX, plate.y - motion.touchY)
                val reach = TOUCH_REACH * k
                if (d < reach) {
                    val glow = (1f - d / reach) * 0.16f
                    scope.drawGlowDot(
                        x = plate.x,
                        y = plate.y,
                        radius = (plate.w * 0.55f).coerceAtLeast(24f * k),
                        color = accent,
                        alpha = glow
                    )
                }
            }
        }
    }
}

/* ==========================================================================
   FLOW — «Поток»: 400 частиц в векторном синус-поле
   Каждая частица помнит историю из TRAIL позиций: Compose Canvas не копит
   кадры, поэтому шлейф «Потока» собирается из последних точек, а не из
   вековой вуали, как в HTML-прототипе. Наклон задаёт течение, палец —
   вихрь: поле у пальца закручивается вокруг точки касания.
   ========================================================================== */

private class FlowEngine(
    private val motion: BackgroundMotion,
    private val particleCount: Int
) : BackgroundEngine {

    private companion object {
        const val TRAIL = 12
    }

    private class Speck(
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

    /** Буфер результата [field]: x и y, без аллокаций в кадре. */
    private val fieldOut = FloatArray(2)

    private val particles = ArrayList<Speck>(particleCount)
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
                val p = Speck(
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
    /**
     * Поле в точке: синусовая основа + течение от наклона + вихрь у пальца.
     * Результат пишется в [fieldOut] (x, y), чтобы не аллоцировать пару
     * Float на каждую из 400 частиц в каждом кадре.
     *
     * У пальца поле не просто отталкивает: радиальная составляющая придаёт
     * объём, а тангенциальная закручивает поток вокруг точки касания —
     * частицы обходят палец по дуге и уходят по касательной, как в вихре.
     */
    private fun field(x: Float, y: Float) {
        val t = motion.time * 0.35f
        var fx = fsin(y / k * 0.012f + t) + 0.6f * fcos(x / k * 0.008f - t * 0.7f)
        var fy = fcos(x / k * 0.014f - t * 0.9f) + 0.6f * fsin(y / k * 0.010f + t * 0.6f)
        fx += motion.tiltX * 1.1f
        fy += motion.tiltY * 1.1f
        if (motion.hasTouch) {
            val dx = x - motion.touchX
            val dy = y - motion.touchY
            val d = fhypot(dx, dy).coerceAtLeast(0.001f)
            val reach = 170f * k
            if (d < reach) {
                val falloff = 1f - d / reach
                val nx = dx / d
                val ny = dy / d
                // Радиальное отталкивание: частицы не «прошивают» палец.
                val radial = falloff * 2.2f
                // Тангенциальная закрутка: сила растёт к центру, но не в нём.
                val swirl = falloff * falloff * 3.4f
                fx += nx * radial - ny * swirl
                fy += ny * radial + nx * swirl
            }
        }
        fieldOut[0] = fx
        fieldOut[1] = fy
    }

    override fun update(motion: BackgroundMotion) {
        if (width <= 0f || height <= 0f || particles.isEmpty()) return
        val ff = motion.frameFactor
        if (ff <= 0f) return
        for (p in particles) {
            field(p.x, p.y)
            val fx = fieldOut[0]
            val fy = fieldOut[1]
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
   FRACTAL_NET — «Фрактальная сеть»: многослойные гексагональные кластеры
   --------------------------------------------------------------------------
   Никаких мелких точек: экран держат крупные и средние шестигранные
   кластеры, у каждого — внешний гексагон, вложенный повёрнутый гексагон
   и радиальные рёбра между ними. Кластеры разнесены по трём слоям
   параллакса: дальние мельче и бледнее, ближние крупнее и контрастнее.
   Под кластерами — мягкое переливающееся световое поле, чтобы сеть не
   висела в чёрной пустоте.

   Палец: ближайшие кластеры стягиваются к точке касания, их внутренняя
   геометрия раскрывается (растёт угол вложенного гексагона и контраст
   рёбер), а сами они подсвечиваются акцентным цветом палитры.
   ========================================================================== */

private class FractalNetEngine(private val motion: BackgroundMotion) : BackgroundEngine {

    private companion object {
        /** Полный набор кластеров: 9–13, по 3–4 на слой. */
        const val CLUSTERS = 11
        const val TOUCH_REACH = 210f
        const val INNER_ROTATION_SPEED = 0.10f
    }

    private class Cluster(
        val x0: Float,
        val y0: Float,
        val radius: Float,
        val layer: Int,
        val seed: Float,
        val driftX: Float,
        val driftY: Float,
        val driftPhase: Float
    ) {
        var x = 0f
        var y = 0f
        var radiusNow = 0f

        /** Раскрытие внутренней геометрии: 0 — покой, 1 — полностью раскрыт. */
        var open = 0f
    }

    /** Кластеры по слоям, отсортированные один раз: кадр без аллокаций. */
    private var drawOrder: List<Cluster> = emptyList()

    private val clusters = ArrayList<Cluster>(CLUSTERS)
    private val random = Random(0xF7AC7A1E)
    private var width = 0f
    private var height = 0f
    private var k = 1f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (clusters.isNotEmpty() &&
            abs(width - this.width) < 1f && abs(height - this.height) < 1f
        ) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        if (clusters.isEmpty()) {
            repeat(CLUSTERS) { index ->
                val layer = index % 3
                val depthScale = 0.72f + layer * 0.26f
                val cx = random.nextFloat() * width
                val cy = random.nextFloat() * height
                clusters.add(
                    Cluster(
                        x0 = cx,
                        y0 = cy,
                        radius = (46f + random.nextFloat() * 34f) * depthScale * k,
                        layer = layer,
                        seed = random.nextFloat() * TAU,
                        driftX = (14f + random.nextFloat() * 16f) * depthScale * k,
                        driftY = (10f + random.nextFloat() * 14f) * depthScale * k,
                        driftPhase = random.nextFloat() * TAU
                    )
                )
                clusters.last().x = cx
                clusters.last().y = cy
                clusters.last().radiusNow = clusters.last().radius
            }
        }
        drawOrder = clusters.sortedBy { it.layer }
    }

    override fun update(motion: BackgroundMotion) {
        if (width <= 0f || height <= 0f || clusters.isEmpty()) return
        val ff = motion.frameFactor
        if (ff <= 0f) return
        val t = motion.time
        val reach = TOUCH_REACH * k
        for (cluster in clusters) {
            // Дрейф по эллипсу: у каждого кластера своя фаза и амплитуда.
            var tx = cluster.x0 + fsin(t * 0.10f + cluster.driftPhase) * cluster.driftX
            var ty = cluster.y0 + fcos(t * 0.08f + cluster.driftPhase * 1.4f) * cluster.driftY
            // Наклон плавно сдвигает слои на разную величину.
            tx += motion.tiltX * 2.6f * k * (0.4f + cluster.layer * 0.35f)
            ty += motion.tiltY * 2.6f * k * (0.4f + cluster.layer * 0.35f)

            var targetOpen = 0f
            var targetRadius = cluster.radius

            if (motion.hasTouch) {
                val dx = motion.touchX - tx
                val dy = motion.touchY - ty
                val d = fhypot(dx, dy).coerceAtLeast(1f)
                if (d < reach) {
                    val pull = (1f - d / reach)
                    // Стягивание к пальцу: ближние идут быстрее.
                    val attraction = pull * pull * (0.45f + cluster.layer * 0.22f)
                    tx += dx * attraction * 0.55f
                    ty += dy * attraction * 0.55f
                    targetOpen = pull
                    // Раскрытие и небольшой рост при близком касании.
                    targetRadius = cluster.radius * (1f + pull * 0.18f)
                }
            }

            // Мягкое движение к цели — без рывков и телепортов.
            val follow = (0.10f * ff).coerceIn(0f, 1f)
            cluster.x += (tx - cluster.x) * follow
            cluster.y += (ty - cluster.y) * follow
            cluster.open += (targetOpen - cluster.open) * (0.12f * ff).coerceIn(0f, 1f)
            cluster.radiusNow += (targetRadius - cluster.radiusNow) * (0.10f * ff).coerceIn(0f, 1f)
        }
    }

    /** Вершины правильного шестиугольника со смещением угла. */
    private fun hexPath(cx: Float, cy: Float, radius: Float, rotation: Float): Path {
        val path = Path()
        for (corner in 0 until 6) {
            val angle = rotation + corner * (TAU / 6f)
            val px = cx + fcos(angle) * radius
            val py = cy + fsin(angle) * radius
            if (corner == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        return path
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f || clusters.isEmpty()) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val t = motion.time

        // Мягкое переливающееся световое поле под сетью: два огромных
        // радиальных пятна, которые медленно дышат по фазе.
        val driftA = fsin(t * 0.05f) * 0.10f
        scope.drawGlowDot(
            x = width * (0.30f + driftA),
            y = height * 0.34f,
            radius = width * 0.85f,
            color = accent,
            alpha = 0.055f
        )
        scope.drawGlowDot(
            x = width * (0.72f - driftA),
            y = height * 0.68f,
            radius = width * 0.70f,
            color = secondary,
            alpha = 0.042f
        )

        // Сначала дальние слои, затем ближние: честная глубина сцены.
        for (cluster in drawOrder) {
            val depthAlpha = 0.30f + cluster.layer * 0.20f
            val baseRotation = cluster.seed + t * INNER_ROTATION_SPEED * (1f + cluster.layer * 0.4f)
            // В покое вложенный гексагон повёрнут на 30°, при касании
            // раскрывается до 90° — внутренняя геометрия «раскрывается».
            val innerRotation = baseRotation + (0.52f + cluster.open * 1.05f)
            val innerRadius = cluster.radiusNow * (0.52f + cluster.open * 0.10f)
            val outer = hexPath(cluster.x, cluster.y, cluster.radiusNow, baseRotation)
            val inner = hexPath(cluster.x, cluster.y, innerRadius, innerRotation)

            // Заливка внешнего гексагона — едва заметная стеклянная подложка.
            scope.drawPath(
                path = outer,
                color = ArenaDesign.Surface.copy(alpha = 0.10f + cluster.layer * 0.03f)
            )
            // Внешний контур: ярче и контрастнее к ближним слоям и к пальцу.
            val edgeAlpha = depthAlpha * (0.55f + cluster.open * 0.65f)
            scope.drawPath(
                path = outer,
                color = accent.atAlpha(edgeAlpha),
                style = Stroke(width = (1.4f + cluster.layer * 0.5f) * k)
            )
            // Вложенный гексагон: главный «фрактальный» признак.
            scope.drawPath(
                path = inner,
                color = secondary.atAlpha(edgeAlpha * 0.8f),
                style = Stroke(width = (1.1f + cluster.layer * 0.35f) * k)
            )

            // Радиальные рёбра между внешним и вложенным гексагоном.
            val ribs = Path()
            for (corner in 0 until 6) {
                val angleOuter = baseRotation + corner * (TAU / 6f)
                val angleInner = innerRotation + corner * (TAU / 6f)
                ribs.moveTo(
                    cluster.x + fcos(angleOuter) * cluster.radiusNow,
                    cluster.y + fsin(angleOuter) * cluster.radiusNow
                )
                ribs.lineTo(
                    cluster.x + fcos(angleInner) * innerRadius,
                    cluster.y + fsin(angleInner) * innerRadius
                )
            }
            scope.drawPath(
                path = ribs,
                color = secondary.atAlpha(edgeAlpha * (0.42f + cluster.open * 0.55f)),
                style = Stroke(width = 1f * k)
            )

            // Центр кластера: маленькое ядро, тоже растёт при касании.
            scope.drawCircle(
                color = accent.atAlpha(edgeAlpha * 0.9f),
                radius = (2.2f + cluster.open * 3.4f) * k,
                center = Offset(cluster.x, cluster.y)
            )

            // Подсветка кластера, стянутого к пальцу.
            if (cluster.open > 0.02f) {
                scope.drawGlowDot(
                    x = cluster.x,
                    y = cluster.y,
                    radius = cluster.radiusNow * (1.5f + cluster.open),
                    color = accent,
                    alpha = cluster.open * 0.30f
                )
            }
        }
    }
}

/* ==========================================================================
   LIQUID_WATER — «Жидкая гладь»: волновое уравнение на сетке высот
   --------------------------------------------------------------------------
   Никаких проволочных колец: это настоящая 2D-симуляция поверхности воды
   на сетке cols × rows. В каждом кадре два FloatArray-буфера (prev, curr)
   обмениваются данными по классическому волновому уравнению:
       curr[i] = (prev[i-1] + prev[i+1] + prev[i-cols] + prev[i+cols]) / 2 - curr[i]
   с затуханием 0.982f. Память выделяется один раз в resize: в кадре ни
   одной аллокации.

   Рендер — не линии и не кольца, а свет: по градиенту высоты (nx, ny) в
   каждой ячейке рисуется мягкая световая точка. Гребни волн собирают блик
   от виртуального источника, лучи которого связаны с наклоном телефона:
   наклоняешь телефон — источники света «переезжают», и зыбь переливается.
   Каустики — пересечения гребней двух соседних полос — дают яркие точки.

   Ввод: наклон — постоянная зыбь, встряска — всплеск по всей поверхности,
   палец — расходящиеся круги от точки касания.
   ========================================================================== */

private class LiquidWaterEngine(private val motion: BackgroundMotion) : BackgroundEngine {

    private companion object {
        const val COLS = 34
        const val ROWS = 68
        const val DAMPING = 0.982f
        /** Сколько уровней яркости: 5 batched-путей вместо тысяч drawCircle. */
        const val LEVELS = 5
        /** Сколько энергии даёт нажатие пальца в ячейке. */
        const val TOUCH_IMPULSE = 2.6f
        /** Встряска разливает всплеск по всей сетке. */
        const val SHAKE_IMPULSE = 1.4f
    }

    private var prev = FloatArray(COLS * ROWS)
    private var curr = FloatArray(COLS * ROWS)
    private var next = FloatArray(COLS * ROWS)

    private var width = 0f
    private var height = 0f
    private var k = 1f

    /** Накопленная тряска, чтобы всплеск от встряски не повторялся каждый кадр. */
    private var lastImpulse = 0f

    /** Точка, к которой привязан виртуальный источник света (от наклона). */
    private var lightX = 0.5f
    private var lightY = 0.35f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        // Буферы не обнуляем при простом изменении размера: волны живут.
        if (prev.size != COLS * ROWS) {
            prev = FloatArray(COLS * ROWS)
            curr = FloatArray(COLS * ROWS)
            next = FloatArray(COLS * ROWS)
        }
    }

    /** Всплеск в точке сетки (cx, cy) с радиусом в ячейках. */
    private fun splash(cx: Int, cy: Int, impulse: Float, radiusCells: Int) {
        val radiusSq = radiusCells * radiusCells
        for (dy in -radiusCells..radiusCells) {
            val gy = cy + dy
            if (gy < 1 || gy >= ROWS - 1) continue
            for (dx in -radiusCells..radiusCells) {
                val gx = cx + dx
                if (gx < 1 || gx >= COLS - 1) continue
                val distSq = dx * dx + dy * dy
                if (distSq > radiusSq) continue
                val falloff = 1f - fhypot(dx.toFloat(), dy.toFloat()) / radiusCells
                curr[gy * COLS + gx] = impulse * falloff * falloff
            }
        }
    }

    override fun update(motion: BackgroundMotion) {
        if (width <= 0f || height <= 0f) return
        val ff = motion.frameFactor
        if (ff <= 0f) return

        // 1. Постоянная зыбь от наклона: сдвиг фазы по краям сетки.
        val tiltPushX = motion.tiltX * 0.22f * ff
        val tiltPushY = motion.tiltY * 0.22f * ff
        if (abs(tiltPushX) > 0.01f || abs(tiltPushY) > 0.01f) {
            val edgeX = (colsMiddle() + tiltPushX * 8f).toInt().coerceIn(2, COLS - 3)
            val edgeY = (rowsMiddle() + tiltPushY * 8f).toInt().coerceIn(2, ROWS - 3)
            prev[edgeY * COLS + edgeX] += 0.35f
        }

        // 2. Касание пальцем: расходящиеся круги от точки касания.
        if (motion.hasTouch) {
            val cx = (motion.touchX / width * (COLS - 1)).toInt().coerceIn(1, COLS - 2)
            val cy = (motion.touchY / height * (ROWS - 1)).toInt().coerceIn(1, ROWS - 2)
            splash(cx, cy, TOUCH_IMPULSE, 3)
        }

        // 3. Встряска: один всплеск на событие, а не каждый кадр.
        if (motion.impulse > 0.4f && motion.impulse > lastImpulse + 0.2f) {
            splash(COLS / 2, ROWS / 2, SHAKE_IMPULSE, 7)
        }
        lastImpulse = motion.impulse

        // 4. Волновое уравнение по всей сетке, без аллокаций.
        val cols = COLS
        val rows = ROWS
        for (y in 1 until rows - 1) {
            val rowOffset = y * cols
            for (x in 1 until cols - 1) {
                val i = rowOffset + x
                val neighbours = prev[i - 1] + prev[i + 1] + prev[i - cols] + prev[i + cols]
                var value = neighbours * 0.5f - curr[i]
                value *= DAMPING
                next[i] = value
            }
        }
        // Края гасим: вода не «выплёскивается» за сетку.
        for (x in 0 until cols) {
            next[x] = 0f
            next[(rows - 1) * cols + x] = 0f
        }
        for (y in 0 until rows) {
            next[y * cols] = 0f
            next[y * cols + cols - 1] = 0f
        }
        // Тройная ротация буферов: curr → prev, next → curr, prev → next.
        val recycled = prev
        prev = curr
        curr = next
        next = recycled

        // 5. Позиция виртуального источника света следует за наклоном.
        lightX += ((0.5f + motion.tiltX * 0.42f) - lightX) * 0.06f
        lightY += ((0.34f + motion.tiltY * 0.30f) - lightY) * 0.06f
    }

    private fun colsMiddle(): Float = COLS / 2f

    private fun rowsMiddle(): Float = ROWS / 2f

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val cellW = width / (COLS - 1)
        val cellH = height / (ROWS - 1)
        // Радиус светящейся ячейки больше шага сетки: соседние пятна
        // перекрываются и дают сплошную поверхность без «пикселей».
        val dotRadius = (cellW.coerceAtLeast(cellH) * 1.65f).coerceAtLeast(2f)
        val lightPx = lightX * width
        val lightPy = lightY * height

        // ВАЖНО: 2112 ячеек × drawCircle в кадр — это 6300+ вызовов и
        // гарантированный просад FPS. Поэтому яркость квантуется в 5
        // уровней, и каждый уровень рисуется ОДНИМ путём из овалов.
        // Итого 5 drawPath на кадр вместо тысяч drawCircle.
        val lightPaths = Array(LEVELS) { Path() }
        val shadowPath = Path()

        for (y in 1 until ROWS - 1) {
            val py = y * cellH
            for (x in 1 until COLS - 1) {
                val i = y * COLS + x
                val heightHere = curr[i]
                // Градиент высоты — это наклон поверхности в точке.
                val nx = curr[i + 1] - curr[i - 1]
                val ny = curr[i + COLS] - curr[i - COLS]

                val px = x * cellW
                // Вектор от ячейки к виртуальному источнику света.
                val toLightX = lightPx - px
                val toLightY = lightPy - py
                val toLightLen = fhypot(toLightX, toLightY).coerceAtLeast(1f)
                // Блик: нормаль поверхности смотрит на источник.
                val facing = nx * (toLightX / toLightLen) +
                    ny * (toLightY / toLightLen)
                val specular = facing * 1.9f + heightHere * 0.55f

                if (specular > 0.02f) {
                    val level = ((specular / 0.34f).coerceIn(0f, 1f) * (LEVELS - 1))
                        .toInt()
                    val path = lightPaths[level]
                    path.moveTo(px - dotRadius, py)
                    path.addOval(
                        Rect(px - dotRadius, py - dotRadius, px + dotRadius, py + dotRadius)
                    )
                }
                // Глубинная тень: впадины между гребнями темнеют. Одна
                // полупрозрачная заливка на все впадины — батчем, без
                // градаций: тень и должна быть мягкой и однородной.
                if (heightHere < -0.05f) {
                    shadowPath.moveTo(px - dotRadius, py)
                    shadowPath.addOval(
                        Rect(px - dotRadius, py - dotRadius, px + dotRadius, py + dotRadius)
                    )
                }
            }
        }

        // Тень рисуется первой: она «давит» впадины под светом.
        scope.drawPath(
            path = shadowPath,
            color = Color.Black.atAlpha(0.055f)
        )
        // Светлые гребни: чем выше уровень, тем ярче и чуть теплее.
        for (level in 0 until LEVELS) {
            scope.drawPath(
                path = lightPaths[level],
                color = accent.atAlpha(0.045f + level * 0.030f)
            )
        }
        // Каустики: самые яркие гребни получают вторичный цвет.
        scope.drawPath(
            path = lightPaths[LEVELS - 1],
            color = secondary.atAlpha(0.055f)
        )

        // Финальная вуаль: спокойная гладь держит общий тон поверхности.
        scope.drawRect(color = accent.atAlpha(0.012f))
    }
}
/* ==========================================================================
   QUANTUM_GRID — «Квантовая решётка»: изометрическая 3D-матрица узлов
   --------------------------------------------------------------------------
   Матрица квантовых узлов расположена на горизонтальной плоскости и
   проецируется на экран изометрической проекцией:
       screenX = cx + (gx - gy) * isoX * cos(viewAngle)
       screenY = cy + (gx + gy) * isoY * sin(viewAngle) - z
   где z — волна высоты z(x, y, t), бегущая по решётке интерференционными
   полосами. Угол обзора viewAngle медленно дышит и сдвигается от наклона
   телефона: наклоняешь — смотришь на решётку под другим углом.

   Палец создаёт глубокую гравитационную воронку: узлы в радиусе влияния
   проваливаются вниз по закону 1/(1 + r²), связи вытягиваются к центру,
   а у самого дна горит акцентное ядро. Это не отталкивание, а именно
   прогиб поля — узлы проваливаются и подсвечиваются.
   ========================================================================== */

private class QuantumGridEngine(private val motion: BackgroundMotion) : BackgroundEngine {

    private companion object {
        /** Размер матрицы: 11 × 15 узлов — достаточно для объёма. */
        const val GRID_X = 11
        const val GRID_Y = 15
        /** Базовая амплитуда волны высоты, в «демо-пространстве». */
        const val WAVE_AMP = 26f
        /** Глубина воронки под пальцем. */
        const val WELL_DEPTH = 110f
    }

    private var width = 0f
    private var height = 0f
    private var k = 1f

    /** Угол обзора: медленно дышит и сдвигается наклоном. */
    private var viewAngle = 0f

    /** Экранные координаты и глубина каждого узла — заполняются в update(). */
    private var nodeX = FloatArray(GRID_X * GRID_Y)
    private var nodeY = FloatArray(GRID_X * GRID_Y)
    private var nodeZ = FloatArray(GRID_X * GRID_Y)
    private var nodeDip = FloatArray(GRID_X * GRID_Y)

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
    }

    /** Волна высоты решётки: две интерференционные полосы + время. */
    private fun wave(x: Int, y: Int, t: Float): Float {
        val fx = x - GRID_X / 2f
        val fy = y - GRID_Y / 2f
        val radial = fhypot(fx, fy)
        return fsin(radial * 0.85f - t * 1.6f) * 0.62f +
            fsin(fx * 0.55f + fy * 0.35f + t * 0.9f) * 0.38f
    }

    override fun update(motion: BackgroundMotion) {
        if (width <= 0f || height <= 0f) return
        val t = motion.time
        // Угол обзора: базовый изометрия ~35°, качается наклоном на ±0.35 рад.
        val targetAngle = 0.62f + motion.tiltY * 0.35f + fsin(t * 0.12f) * 0.06f
        viewAngle += (targetAngle - viewAngle) * (0.08f * motion.frameFactor).coerceIn(0f, 1f)

        val cosA = fcos(viewAngle)
        val sinA = fsin(viewAngle)
        // Размер шага решётки: вписываем матрицу в экран.
        val spanX = width / (GRID_X + GRID_Y) * 1.95f
        val spanY = spanX * 0.52f
        val centerX = width / 2f
        val centerY = height * 0.52f

        // Гравитационная воронка под пальцем, в координатах экрана.
        val touchX = motion.touchX
        val touchY = motion.touchY
        val hasTouch = motion.hasTouch
        val wellRadius = 150f * k

        for (gy in 0 until GRID_Y) {
            for (gx in 0 until GRID_X) {
                val i = gy * GRID_X + gx
                val fx = gx - GRID_X / 2f
                val fy = gy - GRID_Y / 2f
                // Изометрическая проекция плоскости.
                var sx = centerX + (fx - fy) * spanX * cosA
                var sy = centerY + (fx + fy) * spanY * sinA

                val waveValue = wave(gx, gy, t)
                var z = waveValue * WAVE_AMP * k
                var dip = 0f

                if (hasTouch) {
                    val dx = sx - touchX
                    val dy = sy - touchY
                    val d = fhypot(dx, dy)
                    if (d < wellRadius) {
                        // Воронка: 1/(1 + r²) — резкое дно и плавные края.
                        val normalized = d / wellRadius
                        val well = 1f / (1f + normalized * normalized * 6f)
                        dip = well
                        z -= well * WELL_DEPTH * k
                        // Узлы чуть втягиваются к центру воронки.
                        sx += (touchX - sx) * well * 0.10f
                        sy += (touchY - sy) * well * 0.10f
                    }
                }

                nodeX[i] = sx
                nodeY[i] = sy - z
                nodeZ[i] = z
                nodeDip[i] = dip
            }
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary

        // Соединительные линии матрицы: горизонтальные и вертикальные.
        val links = Path()
        for (gy in 0 until GRID_Y) {
            for (gx in 0 until GRID_X) {
                val i = gy * GRID_X + gx
                if (gx < GRID_X - 1) {
                    val j = i + 1
                    links.moveTo(nodeX[i], nodeY[i])
                    links.lineTo(nodeX[j], nodeY[j])
                }
                if (gy < GRID_Y - 1) {
                    val j = i + GRID_X
                    links.moveTo(nodeX[i], nodeY[i])
                    links.lineTo(nodeX[j], nodeY[j])
                }
            }
        }
        scope.drawPath(
            path = links,
            color = accent.atAlpha(0.20f),
            style = Stroke(width = 1f * k)
        )

        // Узлы: размер зависит от глубины (дальние мельче) и от прогиба.
        for (gy in 0 until GRID_Y) {
            for (gx in 0 until GRID_X) {
                val i = gy * GRID_X + gx
                val depthFactor = (nodeZ[i] / (WAVE_AMP * k)).coerceIn(-1f, 1f)
                val radius = (1.8f + depthFactor * 0.6f + nodeDip[i] * 2.4f) * k
                val alpha = (0.42f + nodeDip[i] * 0.5f).coerceIn(0f, 0.95f)
                scope.drawCircle(
                    color = accent.atAlpha(alpha),
                    radius = radius.coerceAtLeast(0.8f * k),
                    center = Offset(nodeX[i], nodeY[i])
                )
                // Узлы на гребне вспыхивают вторичным цветом.
                if (depthFactor > 0.55f) {
                    scope.drawCircle(
                        color = secondary.atAlpha((depthFactor - 0.55f) * 0.9f),
                        radius = radius * 0.55f,
                        center = Offset(nodeX[i], nodeY[i])
                    )
                }
            }
        }

        // Дно воронки: яркое акцентное ядро с мягким ореолом.
        if (motion.hasTouch) {
            scope.drawGlowDot(
                x = motion.touchX,
                y = motion.touchY,
                radius = 90f * k,
                color = accent,
                alpha = 0.22f
            )
            scope.drawCircle(
                color = secondary.atAlpha(0.55f),
                radius = 3.2f * k,
                center = Offset(motion.touchX, motion.touchY)
            )
        }
    }
}

/* ==========================================================================
   FERROFLUID — «Феррофлюид»: вязкие капли с поверхностным натяжением
   --------------------------------------------------------------------------
   Восемь органических капель-мембран. Каждая — замкнутый Path из 28 точек
   по полярному углу: радиус в угле θ = base + Σ гармоник sin(kθ + φ + t),
   поэтому контур живой, но не рваный. Поверхностное натяжение считается
   упруго: гармоники затухают, когда капля спокойна, и разгоняются при
   встряске.

   Наклон — «магнитное поле»: капли сближаются друг с другом и сплющиваются
   вдоль оси наклона. Палец — полюс настоящего магнита: ближайшие капли
   вытягиваются в его сторону характерными шипами (радиус по направлению
   к пальцу растёт по гауссу), а к самому пальцу тянутся энергетические
   мостики — тонкие светящиеся линии от капли до точки касания.

   Световой ободок по контуру делает каплю объёмной: сверху блик ярче,
   снизу — тень, как у настоящей ферромагнитной жидкости на свету.
   ========================================================================== */

private class FerrofluidEngine(private val motion: BackgroundMotion) : BackgroundEngine {

    private companion object {
        const val DROPS = 8
        /** Точек на контур: 24–32 по ТЗ. */
        const val POINTS = 28
        const val TOUCH_REACH = 240f
        /** Длина спика в сторону пальца, в долях радиуса. */
        const val SPIKE_LENGTH = 0.85f
    }

    private class Drop(
        var x: Float,
        var y: Float,
        val radius: Float,
        val seed: Float,
        val driftPhase: Float,
        val layer: Float
    ) {
        var vx = 0f
        var vy = 0f

        /** Насколько капля вытянута к пальцу: 0..1. */
        var spike = 0f

        /** Накопленная «встряска» для поверхностных волн. */
        var agitation = 0f
    }

    /** Капли по слоям, отсортированные один раз: кадр без аллокаций. */
    private var drawOrder: List<Drop> = emptyList()

    private val drops = ArrayList<Drop>(DROPS)
    private val random = Random(0xFE77041D)
    private var width = 0f
    private var height = 0f
    private var k = 1f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (drops.isNotEmpty() &&
            abs(width - this.width) < 1f && abs(height - this.height) < 1f
        ) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        if (drops.isEmpty()) {
            repeat(DROPS) { index ->
                val layer = 0.35f + (index % 3) * 0.3f
                drops.add(
                    Drop(
                        x = (0.12f + random.nextFloat() * 0.76f) * width,
                        y = (0.12f + random.nextFloat() * 0.76f) * height,
                        radius = (34f + random.nextFloat() * 30f) * layer * k,
                        seed = random.nextFloat() * TAU,
                        driftPhase = random.nextFloat() * TAU,
                        layer = layer
                    )
                )
            }
        } else {
            for (drop in drops) {
                drop.x = drop.x.coerceIn(0f, width)
                drop.y = drop.y.coerceIn(0f, height)
            }
        }
        drawOrder = drops.sortedBy { it.layer }
    }

    override fun update(motion: BackgroundMotion) {
        if (width <= 0f || height <= 0f || drops.isEmpty()) return
        val ff = motion.frameFactor
        if (ff <= 0f) return
        val t = motion.time
        val reach = TOUCH_REACH * k

        for (drop in drops) {
            // Вязкий дрейф: медленная синусоида плюс течение от наклона.
            var forceX = fsin(t * 0.16f + drop.driftPhase) * 3.2f * k * ff
            var forceY = fcos(t * 0.13f + drop.driftPhase * 1.7f) * 3.0f * k * ff
            forceX += motion.tiltX * 0.85f * drop.layer * k * ff
            forceY += motion.tiltY * 0.85f * drop.layer * k * ff

            // Капли сближаются: поверхностное натяжение тянет к общему центру.
            val centerPullX = (width / 2f - drop.x) * 0.0009f
            val centerPullY = (height / 2f - drop.y) * 0.0009f
            forceX += centerPullX * k * ff
            forceY += centerPullY * k * ff

            // Встряска разгоняет поверхностные волны и подбрасывает капли.
            if (motion.impulse > 0.2f) {
                drop.agitation = (drop.agitation + motion.impulse * 0.12f).coerceAtMost(1f)
                forceX += fsin(drop.seed) * motion.impulse * 1.6f * k
                forceY += fcos(drop.seed) * motion.impulse * 1.6f * k
            }
            drop.agitation *= (1f - 0.9f * ff * 0.016f).coerceIn(0.9f, 1f)

            var targetSpike = 0f
            if (motion.hasTouch) {
                val dx = motion.touchX - drop.x
                val dy = motion.touchY - drop.y
                val d = fhypot(dx, dy).coerceAtLeast(1f)
                if (d < reach) {
                    val pull = 1f - d / reach
                    targetSpike = pull * pull
                    // Магнитная тяга: капля сползает в сторону пальца.
                    forceX += (dx / d) * pull * 22f * k * ff
                    forceY += (dy / d) * pull * 22f * k * ff
                }
            }
            drop.spike += (targetSpike - drop.spike) * (0.14f * ff).coerceIn(0f, 1f)

            // Вязкость: скорость затухает, капля не улетает.
            drop.vx = drop.vx * 0.90f + forceX
            drop.vy = drop.vy * 0.90f + forceY
            drop.x += drop.vx * 0.14f
            drop.y += drop.vy * 0.14f

            // Мягкий тороидальный перенос с запасом на радиус.
            val pad = drop.radius * 1.2f
            if (drop.x < -pad) drop.x = width + pad
            if (drop.x > width + pad) drop.x = -pad
            if (drop.y < -pad) drop.y = height + pad
            if (drop.y > height + pad) drop.y = -pad
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f || drops.isEmpty()) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val surface = ArenaDesign.Surface
        val t = motion.time
        val hasTouch = motion.hasTouch
        val touchX = motion.touchX
        val touchY = motion.touchY

        for (drop in drawOrder) {
            // Направление на палец (если он есть) — вдоль него растут шипы.
            var dirX = 1f
            var dirY = 0f
            var distanceToTouch = Float.MAX_VALUE
            if (hasTouch) {
                val dx = touchX - drop.x
                val dy = touchY - drop.y
                distanceToTouch = fhypot(dx, dy).coerceAtLeast(1f)
                dirX = dx / distanceToTouch
                dirY = dy / distanceToTouch
            }
            val angleToTouch = atan2(dirY, dirX)

            // Контур капли: полярный радиус с гармониками поверхностных волн.
            val path = Path()
            val waveBoost = 0.05f + drop.agitation * 0.14f
            for (point in 0 until POINTS) {
                val theta = point / POINTS.toFloat() * TAU
                // Базовые гармоники «дыхания» мембраны.
                var radiusHere = drop.radius * (
                    1f +
                        fsin(theta * 3f + drop.seed + t * 0.55f) * waveBoost +
                        fsin(theta * 5f - drop.seed * 1.7f + t * 0.37f) * waveBoost * 0.6f
                    )
                // Магнитный шип в сторону пальца: узкий гаусс по углу.
                if (drop.spike > 0.01f) {
                    var delta = theta - angleToTouch
                    while (delta > 3.1415927f) delta -= TAU
                    while (delta < -3.1415927f) delta += TAU
                    val angular = delta / 0.42f
                    val spikeProfile = fexp(-(angular * angular))
                    radiusHere += drop.radius * drop.spike * SPIKE_LENGTH * spikeProfile
                }
                val px = drop.x + fcos(theta) * radiusHere
                val py = drop.y + fsin(theta) * radiusHere
                if (point == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()

            // Тело капли: тёмно-стеклянная заливка.
            scope.drawPath(
                path = path,
                color = surface.copy(alpha = 0.32f + drop.layer * 0.16f)
            )
            // Световой ободок: акцентный контур с толщиной от слоя.
            scope.drawPath(
                path = path,
                color = accent.atAlpha(0.30f + drop.layer * 0.22f + drop.spike * 0.35f),
                style = Stroke(width = (1.2f + drop.layer) * k)
            )
            // Блик сверху: тонкая светлая дуга по верхней части капли.
            val highlightStart = -2.2f
            val highlightEnd = -1.1f
            val highlight = Path()
            var started = false
            var sample = 0
            while (sample <= 10) {
                val theta = highlightStart + (highlightEnd - highlightStart) * (sample / 10f)
                var radiusHere = drop.radius * (
                    1f +
                        fsin(theta * 3f + drop.seed + t * 0.55f) * waveBoost +
                        fsin(theta * 5f - drop.seed * 1.7f + t * 0.37f) * waveBoost * 0.6f
                    )
                if (drop.spike > 0.01f) {
                    var delta = theta - angleToTouch
                    while (delta > 3.1415927f) delta -= TAU
                    while (delta < -3.1415927f) delta += TAU
                    val angular = delta / 0.42f
                    radiusHere += drop.radius * drop.spike * SPIKE_LENGTH * fexp(-(angular * angular))
                }
                val px = drop.x + fcos(theta) * radiusHere
                val py = drop.y + fsin(theta) * radiusHere
                if (!started) {
                    highlight.moveTo(px, py)
                    started = true
                } else {
                    highlight.lineTo(px, py)
                }
                sample++
            }
            scope.drawPath(
                path = highlight,
                color = Color.White.atAlpha(0.10f + drop.layer * 0.10f),
                style = Stroke(width = 1.6f * k, cap = StrokeCap.Round)
            )

            // Энергетический мостик от капли к пальцу.
            if (hasTouch && drop.spike > 0.12f && distanceToTouch > drop.radius) {
                val bridgeStartX = drop.x + dirX * drop.radius * (1f + drop.spike * SPIKE_LENGTH)
                val bridgeStartY = drop.y + dirY * drop.radius * (1f + drop.spike * SPIKE_LENGTH)
                val bridge = Path()
                bridge.moveTo(bridgeStartX, bridgeStartY)
                // Легкая синусоидальная дрожь у мостика, чтобы он был живым.
                val midX = (bridgeStartX + touchX) / 2f + fsin(t * 8f + drop.seed) * 2.4f * k
                val midY = (bridgeStartY + touchY) / 2f + fcos(t * 7f + drop.seed) * 2.4f * k
                bridge.quadraticBezierTo(midX, midY, touchX, touchY)
                scope.drawPath(
                    path = bridge,
                    color = secondary.atAlpha(drop.spike * 0.42f),
                    style = Stroke(width = 1.2f * k, cap = StrokeCap.Round)
                )
                scope.drawGlowDot(
                    x = touchX,
                    y = touchY,
                    radius = 26f * k,
                    color = secondary,
                    alpha = drop.spike * 0.10f
                )
            }
        }
    }
}

/* ==========================================================================
   ХОСТ: сенсор, цикл кадров и выбор движка
   ========================================================================== */

/**
 * Общий цикл всех семи фонов: один пакет кадров, одна шина движения,
 * один сенсор. Стиль берётся из [AppSettings.backgroundStyle]; его смена
 * не пересоздаёт сенсор и цикл кадров — меняется только движок, поэтому
 * переключение в настройках мгновенное. По умолчанию — «Созвездия».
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

    /**
     * «Созвездия» настраиваются размерами плотности: радиус, толщина линии
     * связи и радиус отталкивания берутся из dp, поэтому фабрика одна.
     */
    val constellations = {
        ConstellationsEngine(
            motion = motion,
            count = particleCount,
            minRadiusPx = minRadiusPx,
            maxRadiusPx = maxRadiusPx
        ).also { it.configure(linkDistancePx, lineStrokePx, touchRadiusPx) }
    }

    // Движок рождается один раз на стиль и живёт между поворотами экрана.
    val engine = remember(
        AppSettings.backgroundStyle,
        particleCount,
        flowParticleCount,
        minRadiusPx,
        maxRadiusPx,
        linkDistancePx,
        lineStrokePx,
        touchRadiusPx
    ) {
        when (AppSettings.backgroundStyle) {
            BackgroundStyle.CONSTELLATIONS -> constellations()

            BackgroundStyle.FROSTED_GLASS -> FrostedGlassEngine(motion)

            BackgroundStyle.FLOW -> FlowEngine(motion, flowParticleCount)

            BackgroundStyle.FRACTAL_NET -> FractalNetEngine(motion)

            BackgroundStyle.LIQUID_WATER -> LiquidWaterEngine(motion)

            BackgroundStyle.QUANTUM_GRID -> QuantumGridEngine(motion)

            BackgroundStyle.FERROFLUID -> FerrofluidEngine(motion)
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
                // Сглаживание наклона идёт до чтения: даже резкий скачок
                // сенсора доходит до фона инерционно, через smoothX/smoothY.
                sensorDrift.smooth(dt)
                motion.pump(
                    dtIn = dt,
                    timeIn = phase.toFloat(),
                    driftXIn = sensorDrift.smoothX,
                    driftYIn = sensorDrift.smoothY,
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

/** Шестиугольник для превью «Фрактальной сети»: 6 вершин одного радиуса. */
private fun previewHexagon(cx: Float, cy: Float, radius: Float, rotation: Float): Path {
    val path = Path()
    for (corner in 0 until 6) {
        val angle = rotation + corner * 1.0471976f
        val px = cx + cos(angle.toDouble()).toFloat() * radius
        val py = cy + sin(angle.toDouble()).toFloat() * radius
        if (corner == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
    return path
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
        BackgroundStyle.CONSTELLATIONS -> {
            // Созвездия: точки трёх глубин и пара созвездий-линий.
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

        BackgroundStyle.FROSTED_GLASS -> {
            // Стекло: две наклонные матовые пластины со скосом и бликом сверху.
            val plateA = Path().apply {
                moveTo(w * 0.10f, h * 0.18f)
                lineTo(w * 0.56f, h * 0.10f)
                lineTo(w * 0.52f, h * 0.70f)
                lineTo(w * 0.06f, h * 0.78f)
                close()
            }
            drawPath(plateA, ArenaDesign.Surface.atAlpha(0.55f))
            drawPath(plateA, ArenaDesign.Border.atAlpha(0.65f), style = Stroke(width = thin))
            val plateB = Path().apply {
                moveTo(w * 0.48f, h * 0.34f)
                lineTo(w * 0.92f, h * 0.24f)
                lineTo(w * 0.90f, h * 0.86f)
                lineTo(w * 0.46f, h * 0.92f)
                close()
            }
            drawPath(plateB, ArenaDesign.Surface.atAlpha(0.42f))
            drawPath(plateB, ArenaDesign.Border.atAlpha(0.55f), style = Stroke(width = thin))
            // Блик по верхней кромке пластины — тонкая светлая линия.
            drawLine(
                color = Color.White.atAlpha(0.35f),
                start = Offset(w * 0.18f, h * 0.22f),
                end = Offset(w * 0.44f, h * 0.17f),
                strokeWidth = thin * 1.3f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color.White.atAlpha(0.28f),
                start = Offset(w * 0.56f, h * 0.37f),
                end = Offset(w * 0.82f, h * 0.31f),
                strokeWidth = thin * 1.2f,
                cap = StrokeCap.Round
            )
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

        BackgroundStyle.FRACTAL_NET -> {
            // Фрактальная сеть: внешний гексагон, вложенный повёрнутый
            // гексагон и радиальные рёбра — фрактал виден сразу.
            // Мягкое световое поле под ними.
            thumbGlow(w * 0.50f, h * 0.48f, w * 0.55f, accent, 0.30f)
            val cx = w * 0.50f
            val cy = h * 0.50f
            val outerR = minOf(w, h) * 0.40f
            val innerR = outerR * 0.52f
            val outer = previewHexagon(cx, cy, outerR, 0.26f)
            val inner = previewHexagon(cx, cy, innerR, 0.88f)
            drawPath(outer, ArenaDesign.Surface.atAlpha(0.45f))
            drawPath(outer, accent.atAlpha(0.85f), style = Stroke(width = thin * 1.2f))
            drawPath(inner, secondary.atAlpha(0.80f), style = Stroke(width = thin))
            val ribs = Path()
            for (corner in 0 until 6) {
                val aOut = 0.26f + corner * 1.0471976f
                val aIn = 0.26f + 0.62f + corner * 1.0471976f
                ribs.moveTo(
                    cx + cos(aOut.toDouble()).toFloat() * outerR,
                    cy + sin(aOut.toDouble()).toFloat() * outerR
                )
                ribs.lineTo(
                    cx + cos(aIn.toDouble()).toFloat() * innerR,
                    cy + sin(aIn.toDouble()).toFloat() * innerR
                )
            }
            drawPath(ribs, secondary.atAlpha(0.55f), style = Stroke(width = thin * 0.8f))
            drawCircle(accent.atAlpha(0.95f), thin * 1.8f, Offset(cx, cy))
        }

        BackgroundStyle.LIQUID_WATER -> {
            // Жидкая гладь: плавные световые каустики — переливчатые
            // эллипсы разной яркости, без жёстких колец и линий.
            thumbGlow(w * 0.32f, h * 0.40f, w * 0.42f, accent, 0.34f)
            thumbGlow(w * 0.66f, h * 0.58f, w * 0.38f, secondary, 0.24f)
            thumbGlow(w * 0.52f, h * 0.30f, w * 0.24f, accent, 0.26f)
            // Гребни: три мягких светящихся эллипса со смещением.
            for (crest in 0 until 3) {
                val cxx = (0.22f + crest * 0.24f) * w
                val cyy = (0.34f + (crest % 2) * 0.26f) * h
                drawOval(
                    color = accent.atAlpha(0.16f + crest * 0.05f),
                    topLeft = Offset(cxx - w * 0.16f, cyy - h * 0.09f),
                    size = Size(w * 0.32f, h * 0.18f)
                )
            }
            // Тонкая бликовая полоса по гребню — «свет на воде».
            drawLine(
                color = Color.White.atAlpha(0.28f),
                start = Offset(w * 0.18f, h * 0.52f),
                end = Offset(w * 0.44f, h * 0.46f),
                strokeWidth = thin * 1.1f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color.White.atAlpha(0.20f),
                start = Offset(w * 0.58f, h * 0.64f),
                end = Offset(w * 0.82f, h * 0.58f),
                strokeWidth = thin * 0.9f,
                cap = StrokeCap.Round
            )
        }

        BackgroundStyle.QUANTUM_GRID -> {
            // Квантовая решётка: изометрическая 3D-сетка с воронкой
            // в правой нижней четверти — узлы проваливаются вниз.
            val gx = 6
            val gy = 4
            val spanX = w / (gx + gy) * 1.95f
            val spanY = spanX * 0.52f
            val cx = w * 0.5f
            val cy = h * 0.46f
            val cosA = 0.8139f
            val sinA = 0.5810f
            val nodeX = FloatArray(gx * gy)
            val nodeY = FloatArray(gx * gy)
            for (j in 0 until gy) {
                for (i in 0 until gx) {
                    val fx = i - gx / 2f
                    val fy = j - gy / 2f
                    val idx = j * gx + i
                    nodeX[idx] = cx + (fx - fy) * spanX * cosA
                    nodeY[idx] = cy + (fx + fy) * spanY * sinA
                    // Воронка: смещение вниз к точке (0.72w, 0.68h).
                    val dx = nodeX[idx] - w * 0.72f
                    val dy = nodeY[idx] - h * 0.68f
                    val d = sqrt((dx * dx + dy * dy).toDouble()).toFloat().coerceAtLeast(1f)
                    val well = 1f / (1f + (d / (w * 0.22f)) * (d / (w * 0.22f)) * 5f)
                    nodeY[idx] += well * h * 0.30f
                    nodeX[idx] += (w * 0.72f - nodeX[idx]) * well * 0.10f
                }
            }
            val links = Path()
            for (j in 0 until gy) {
                for (i in 0 until gx) {
                    val idx = j * gx + i
                    if (i < gx - 1) {
                        links.moveTo(nodeX[idx], nodeY[idx])
                        links.lineTo(nodeX[idx + 1], nodeY[idx + 1])
                    }
                    if (j < gy - 1) {
                        links.moveTo(nodeX[idx], nodeY[idx])
                        links.lineTo(nodeX[idx + gx], nodeY[idx + gx])
                    }
                }
            }
            drawPath(links, accent.atAlpha(0.55f), style = Stroke(width = thin * 0.8f))
            for (idx in nodeX.indices) {
                drawCircle(accent.atAlpha(0.85f), thin * 1.2f, Offset(nodeX[idx], nodeY[idx]))
            }
            // Ядро воронки — яркая точка вторичного цвета.
            thumbGlow(w * 0.72f, h * 0.68f, w * 0.20f, secondary, 0.42f)
            drawCircle(secondary.atAlpha(0.95f), thin * 1.6f, Offset(w * 0.72f, h * 0.68f))
        }

        BackgroundStyle.FERROFLUID -> {
            // Феррофлюид: органическая капля с магнитными шипами,
            // тянущимися вправо-вверх к «полюсу».
            val cx = w * 0.42f
            val cy = h * 0.58f
            val baseR = minOf(w, h) * 0.30f
            val spikeAngle = -0.62f
            val path = Path()
            val points = 24
            for (point in 0 until points) {
                val theta = point / points.toFloat() * 6.2831855f
                var radius = baseR * (
                    1f +
                        sin((theta * 3f).toDouble()).toFloat() * 0.06f +
                        sin((theta * 5f).toDouble()).toFloat() * 0.04f
                    )
                var delta = theta - spikeAngle
                while (delta > 3.1415927f) delta -= 6.2831855f
                while (delta < -3.1415927f) delta += 6.2831855f
                val angular = delta / 0.40f
                radius += baseR * 0.80f * exp(-(angular * angular).toDouble()).toFloat()
                val px = cx + cos(theta.toDouble()).toFloat() * radius
                val py = cy + sin(theta.toDouble()).toFloat() * radius
                if (point == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            thumbGlow(cx, cy, baseR * 1.7f, accent, 0.22f)
            drawPath(path, ArenaDesign.Surface.atAlpha(0.55f))
            drawPath(path, accent.atAlpha(0.90f), style = Stroke(width = thin * 1.1f))
            // Энергетический мостик от шипа к «полюсу».
            drawLine(
                color = secondary.atAlpha(0.55f),
                start = Offset(cx + cos(spikeAngle.toDouble()).toFloat() * baseR * 1.7f,
                    cy + sin(spikeAngle.toDouble()).toFloat() * baseR * 1.7f),
                end = Offset(w * 0.90f, h * 0.16f),
                strokeWidth = thin * 0.8f,
                cap = StrokeCap.Round
            )
            drawCircle(secondary.atAlpha(0.85f), thin * 1.4f, Offset(w * 0.90f, h * 0.16f))
        }
    }

    // Неоновая тема: лёгкая подсветка краёв миниатюры, как у карточек.
    if (glow > 0f) {
        drawRect(
            color = accent.atAlpha(0.06f * glow)
        )
    }
}
