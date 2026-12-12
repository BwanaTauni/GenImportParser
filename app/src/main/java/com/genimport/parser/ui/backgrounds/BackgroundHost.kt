package com.genimport.parser.ui.backgrounds

import android.content.Context
import android.content.ContextWrapper
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.genimport.parser.core.settings.AppSettings
import com.genimport.parser.core.settings.BackgroundStyle
import com.genimport.parser.ui.theme.ArenaDesign
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Хост живого фона: калибровка сенсора «телефон в руке», шина движения,
 * состояние касаний, общий цикл кадров и витрина превью для настроек.
 *
 * В v2.0 осталось три фона — «Созвездия», «Поток» и «Квантовая решётка».
 * Движки лежат в соседних файлах (EnginesClassic / EnginesAdvanced) и
 * подключены к одному `when`: смена стиля не пересоздаёт сенсор и цикл
 * кадров, а лишь подменяет движок.
 */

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
internal class SensorDrift {

    /** Наклон в пределах ±[maxTilt]: больше физически бессмысленно. */
    companion object {
        const val calibrationSamples = 15
        const val deadzone = 0.35f
        const val maxTilt = 6f
        const val lowPassBase = 0.985f
        const val lowPassNew = 0.015f

        /** Доля догона за кадр для уже отфильтрованного наклона. */
        const val tiltResponse = 0.16f

        /**
         * Порог встряски: насколько модуль ускорения должен превысить
         * земное g, чтобы это считалось тряской, а не жестом. 6.5 м/с²
         * отсекает ходьбу и лёгкие покачивания, но ловит резкий рывок.
         */
        private const val SHAKE_THRESHOLD = 6.5f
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
internal class ParticleField(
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

internal fun fsin(value: Float): Float = sin(value.toDouble()).toFloat()

internal fun fcos(value: Float): Float = cos(value.toDouble()).toFloat()


internal fun fhypot(x: Float, y: Float): Float = sqrt(x * x + y * y)

/** Эталонная ширина макета: все движки масштабируются от неё. */
internal const val DEMO_BASE_WIDTH = 390f

/**
 * Частиц в «Потоке»: 400 — проверенный на телефоне запас 60 FPS.
 * Больше даёт более плотное поле, но кадр начинает проседать на слабых GPU.
 */
internal const val FLOW_PARTICLES = 400

/**
 * Ближайший [LifecycleOwner] для контекста: Activity или ContextWrapper.
 *
 * Нужен, чтобы сенсор регистрировался и снимался вместе с экраном, а не
 * висел в фоне. Если владельца нет (например, контекст приложения в превью),
 * возвращается null — вызывающий код в этом случае регистрирует сенсор
 * безусловно, как раньше.
 */
internal fun Context.findLifecycleOwner(): LifecycleOwner? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is LifecycleOwner) return current
        current = current.baseContext
    }
    return if (current is LifecycleOwner) current else null
}

/** Цвет с гарантированно допустимой альфой 0..1. */
internal fun Color.atAlpha(alpha: Float): Color = copy(alpha = alpha.coerceIn(0f, 1f))

/** Мягкая точка-свечение радиальным градиентом: общий приём всех движков. */
internal fun DrawScope.drawGlowDot(x: Float, y: Float, radius: Float, color: Color, alpha: Float) {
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
internal class BackgroundMotion {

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
internal interface BackgroundEngine {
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

/**
 * Общий цикл трёх фонов: один пакет кадров, одна шина движения,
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
            // --- Базовая тройка -------------------------------------------
            BackgroundStyle.CONSTELLATIONS -> constellations()

            BackgroundStyle.FLOW -> FlowEngine(motion, flowParticleCount)

            BackgroundStyle.QUANTUM_GRID -> QuantumGridEngine(motion)

            // --- Лаборатория: пак 1 (5 движков) -----------------------------
            BackgroundStyle.BUILD_TRACE -> BuildTraceEngine(motion)

            BackgroundStyle.GAUSSIAN_FLOW -> GaussianFlowEngine(motion)

            BackgroundStyle.WAVE_SOLVER -> WaterWaveEngine(motion)

            BackgroundStyle.SYNTAX_TREE -> SyntaxTreeEngine(motion)

            BackgroundStyle.PHASE_FIELD -> PhaseFieldEngine(motion)

            // --- Лаборатория: пак 2 (8 движков) -----------------------------
            BackgroundStyle.AURORA -> AuroraEngine(motion)

            BackgroundStyle.GAUSSIAN_VORTEX -> GaussianVortexEngine(motion)

            BackgroundStyle.VOLUMETRIC_MIST -> VolumetricMistEngine(motion)

            BackgroundStyle.DISTRIBUTED_NETWORK -> DistributedNetworkEngine(motion)

            BackgroundStyle.RIPPLE_SURFACE -> RippleSurfaceEngine(motion)

            BackgroundStyle.BUILD_FIELD -> BuildFieldEngine(motion)

            BackgroundStyle.MERCURY_MEMBRANE -> MercuryMembraneEngine(motion)

            BackgroundStyle.TOPOGRAPHIC_CONTOUR -> TopographicContourEngine(motion)

            // --- Лаборатория: пак 3 (8 CPU-движков на общей симуляции) -----
            BackgroundStyle.LIVING_SLICE -> LivingSliceEngine(motion)

            BackgroundStyle.FRACTURE -> FractureEngine(motion)

            BackgroundStyle.FILTER -> FilterEngine(motion)

            BackgroundStyle.SPECIMEN -> SpecimenEngine(motion)

            BackgroundStyle.PLATES -> PlatesEngine(motion)

            BackgroundStyle.SEDIMENT -> SedimentEngine(motion)

            BackgroundStyle.PRESSURE_MEMORY -> PressureMemoryEngine(motion)

            BackgroundStyle.REACTIVE_LAYER -> ReactiveLayerEngine(motion)

            // --- Лаборатория: AGSL-шейдеры (API 33+, CPU-фолбэк ниже) ------
            BackgroundStyle.EXPOSURE -> ExposureEngine(motion)

            BackgroundStyle.PHASE_SHIFT -> PhaseShiftEngine(motion)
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
internal fun DrawScope.thumbGlow(x: Float, y: Float, radius: Float, color: Color, alpha: Float) {
    if (radius <= 0f || alpha <= 0f) return
    val brush = Brush.radialGradient(
        colors = listOf(color.atAlpha(alpha), color.atAlpha(0f)),
        center = Offset(x, y),
        radius = radius
    )
    drawCircle(brush = brush, radius = radius, center = Offset(x, y))
}