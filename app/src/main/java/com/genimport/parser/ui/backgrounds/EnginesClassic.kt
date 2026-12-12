package com.genimport.parser.ui.backgrounds

import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.genimport.parser.ui.theme.ArenaDesign
import kotlin.math.abs
import kotlin.random.Random

/**
 * Лёгкие движки фона: «Созвездия» и «Поток».
 *
 * Оба живут в одном пакете с [BackgroundHost]: общий контракт
 * `BackgroundEngine`, шина движения и хелперы видимости `internal`,
 * поэтому файлы компилируются как один слой.
 *
 * «Созвездия» — точечное поле с линиями связи; «Поток» — 400 частиц в
 * синус-поле с предвыделенными путями шлейфов (ноль аллокаций в кадре).
 */

/** Полный оборот в радианах: 2π одной константой, чтобы не считать в кадре. */
private const val TAU = 6.2831855f

internal class ConstellationsEngine(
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
   FLOW — «Поток»: 400 частиц в векторном синус-поле
   Каждая частица помнит историю из TRAIL позиций: Compose Canvas не копит
   кадры, поэтому шлейф «Потока» собирается из последних точек, а не из
   вековой вуали, как в HTML-прототипе. Наклон задаёт течение, палец —
   вихрь: поле у пальца закручивается вокруг точки касания.
   ========================================================================== */

internal class FlowEngine(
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

    /**
     * Предвыделенные пути шлейфов: два цвета × три яркостные корзины.
     * Готовятся один раз при создании движка и очищаются через reset() в
     * каждом кадре — так 60 FPS цикл не создаёт ни одного Path.
     */
    private val pathsA = Array(3) { Path() }
    private val pathsB = Array(3) { Path() }

    /** Пороги яркости и альфы корзин: константы, а не аллокации в кадре. */
    private val bucketAlpha = floatArrayOf(0.10f, 0.20f, 0.34f)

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
        // Пути предвыделены и переиспользуются: reset() дешевле создания Path().
        for (bucket in 0 until 3) {
            pathsA[bucket].reset()
            pathsB[bucket].reset()
        }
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
        val strokeWidth = 1.1f * k
        for (i in 0 until 3) {
            scope.drawPath(
                path = pathsA[i],
                color = accent.atAlpha(bucketAlpha[i]),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            scope.drawPath(
                path = pathsB[i],
                color = secondary.atAlpha(bucketAlpha[i]),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
    }
}
