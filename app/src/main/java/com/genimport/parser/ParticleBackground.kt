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
 * Дизайн-система Arena.ai Tech-Minimalism: графитово-синий фон,
 * полупрозрачные карточки, техническая рамка 1.dp, строгие углы 4.dp.
 */
object ArenaDesign {
    val Background = Color(0xFF0B0E14)
    val Surface = Color(0xFF131822)
    const val SurfaceAlpha = 0.88f
    val SurfaceTranslucent: Color get() = Surface.copy(alpha = SurfaceAlpha)
    val Border = Color(0xFF1E293B)
    val Divider = Color(0xFF1B2431)
    val Accent = Color(0xFF38BDF8)
    val Success = Color(0xFF10B981)
    val Danger = Color(0xFFEF4444)
    val Gold = Color(0xFFFBBF24)
    val TextPrimary = Color(0xFFE2E8F0)
    val TextMuted = Color(0xFF94A3B8)

    /** Цены, проценты скидок и счётчики — строго моноширинным. */
    val Mono = FontFamily.Monospace
    val Shape = RoundedCornerShape(4.dp)
    val Hairline = BorderStroke(1.dp, Border)
}

val ArenaDarkColors = darkColorScheme(
    primary = ArenaDesign.Accent,
    onPrimary = ArenaDesign.Background,
    primaryContainer = Color(0xFF123044),
    onPrimaryContainer = Color(0xFFBDE9FF),
    secondary = Color(0xFF7DD3FC),
    onSecondary = ArenaDesign.Background,
    background = ArenaDesign.Background,
    onBackground = ArenaDesign.TextPrimary,
    surface = ArenaDesign.Surface,
    onSurface = ArenaDesign.TextPrimary,
    surfaceVariant = Color(0xFF18202C),
    onSurfaceVariant = ArenaDesign.TextMuted,
    outline = ArenaDesign.Border,
    error = ArenaDesign.Danger,
    onError = Color.White
)

/** Полупрозрачная карточка: частицы фона мягко просвечивают сквозь неё. */
fun Modifier.arenaCard(): Modifier = this
    .clip(ArenaDesign.Shape)
    .background(ArenaDesign.SurfaceTranslucent)
    .border(ArenaDesign.Hairline, ArenaDesign.Shape)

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
 * Замкнутое поле из 38 микрочастиц: параллакс-слои, броуновский дрейф,
 * упругие границы экрана без телепортации и линии связи между соседями.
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

            // Упругое отражение от стенок: частица всегда остаётся внутри экрана.
            val maxX = (width - dot.radius).coerceAtLeast(dot.radius)
            val maxY = (height - dot.radius).coerceAtLeast(dot.radius)
            if (dot.x < dot.radius) {
                dot.x = dot.radius
                dot.vx = -dot.vx * 0.9f
            } else if (dot.x > maxX) {
                dot.x = maxX
                dot.vx = -dot.vx * 0.9f
            }
            if (dot.y < dot.radius) {
                dot.y = dot.radius
                dot.vy = -dot.vy * 0.9f
            } else if (dot.y > maxY) {
                dot.y = maxY
                dot.vy = -dot.vy * 0.9f
            }

            // Если граница уехала вверх (появилась клавиатура) и частица осталась
            // за пределами полотна — возвращаем её внутрь мягко, за ~0.3 сек.
            if (dot.y > height + dot.radius) {
                dot.y += (maxY - dot.y) * (9f * dt).coerceAtMost(1f)
                dot.vy -= abs(dot.vy) * (1.6f * dt).coerceAtMost(0.5f)
            }
            if (dot.x > width + dot.radius) {
                dot.x += (maxX - dot.x) * (9f * dt).coerceAtMost(1f)
            }
        }
    }

    fun draw(scope: DrawScope, linkDistance: Float, lineStroke: Float, phase: Double) {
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
                        color = ArenaDesign.Accent.copy(alpha = alpha),
                        start = Offset(a.x, a.y),
                        end = Offset(b.x, b.y),
                        strokeWidth = lineStroke
                    )
                }
            }
        }
        for (dot in dots) {
            val twinkle = 0.86f + 0.14f * sin(phase * 0.9 + dot.x.toDouble() * 0.013).toFloat()
            scope.drawCircle(
                color = ArenaDesign.Accent.copy(alpha = (dot.alpha * twinkle).coerceIn(0f, 1f)),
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
 * упругие границы, параллакс и реакция на касание. Подписка на
 * TYPE_ACCELEROMETER через DisposableEffect + LifecycleEventObserver:
 * ON_RESUME — перекалибровка и register, ON_PAUSE — unregister.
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
