package com.genimport.parser.ui.backgrounds

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import com.genimport.parser.ui.theme.ArenaDesign
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * ЛАБОРАТОРИЯ ФОНОВ — ПАК 3 (8 CPU-движков на общей симуляции).
 *
 * [LivingSliceEngine] — живой срез ткани: клетки, деление, поток под наклоном.
 * [FractureEngine] — излом: расклинивание фронта трещины от касания.
 * [FilterEngine] — фильтр: зернистая среда с просачиванием и осадком.
 * [SpecimenEngine] — препарат под микроскопом: ядра, орбиты, дрейф.
 * [PlatesEngine] — пластинки: тектонические блоки с трением по границам.
 * [SedimentEngine] — осадок: слои оседают и перемываются наклоном.
 * [PressureMemoryEngine] — память давления: следы касаний медленно рассасываются.
 * [ReactiveLayerEngine] — реактивный слой: диффузия двух веществ и импульсы.
 *
 * Восемь движков используют одну симуляцию [Pack03Engine] с полем 48×96,
 * которая рисуется в Bitmap и растягивается на весь экран. Реактивный слой
 * дополнительно прогоняет reaction-diffusion. Шаг симуляции адаптируется
 * к измеренному времени кадра, поэтому на слабых телефонах разрешение
 * падает само, а картинка не рвётся.
 */

/*
 * CPU prototypes of the eight backgrounds. One bitmap per engine; no AGSL/API 33
 * requirement. Render resolution adapts to measured CPU time. Measurements on
 * target devices are still required. Instantiate an engine once with remember.
 */
private const val PACK_W = 48
private const val PACK_H = 96
private const val PACK_COUNT = 32
private const val PACK_SIZE = PACK_W * PACK_H
private const val PACK_SLICE = 0
private const val PACK_FRACTURE = 1
private const val PACK_FILTER = 2
private const val PACK_SPECIMEN = 3
private const val PACK_PLATES = 4
private const val PACK_SEDIMENT = 5
private const val PACK_MEMORY = 6
private const val PACK_REACTIVE = 7

internal class LivingSliceEngine(private val motion: BackgroundMotion) : BackgroundEngine by Pack03Engine(motion, PACK_SLICE)
internal class FractureEngine(private val motion: BackgroundMotion) : BackgroundEngine by Pack03Engine(motion, PACK_FRACTURE)
internal class FilterEngine(private val motion: BackgroundMotion) : BackgroundEngine by Pack03Engine(motion, PACK_FILTER)
internal class SpecimenEngine(private val motion: BackgroundMotion) : BackgroundEngine by Pack03Engine(motion, PACK_SPECIMEN)
internal class PlatesEngine(private val motion: BackgroundMotion) : BackgroundEngine by Pack03Engine(motion, PACK_PLATES)
internal class SedimentEngine(private val motion: BackgroundMotion) : BackgroundEngine by Pack03Engine(motion, PACK_SEDIMENT)
internal class PressureMemoryEngine(private val motion: BackgroundMotion) : BackgroundEngine by Pack03Engine(motion, PACK_MEMORY)
internal class ReactiveLayerEngine(private val motion: BackgroundMotion) : BackgroundEngine by Pack03Engine(motion, PACK_REACTIVE)

private fun packClamp(x: Float, lo: Float = 0f, hi: Float = 1f): Float = max(lo, min(hi, x))
private fun packSmooth(a: Float, b: Float, x: Float): Float {
    val t = packClamp((x - a) / (b - a))
    return t * t * (3f - 2f * t)
}
private fun packHash(i: Int): Float {
    val v = sin(i * 127.1f + 13.4f) * 43758.5453f
    return v - kotlin.math.floor(v)
}

private class Pack03Engine(private val motion: BackgroundMotion, private val mode: Int) : BackgroundEngine {
    private var width = 390f
    private var height = 780f
    private var k = 1f
    private var aspect = .5f
    private val baseX = FloatArray(PACK_COUNT)
    private val baseY = FloatArray(PACK_COUNT)
    private val x = FloatArray(PACK_COUNT)
    private val y = FloatArray(PACK_COUNT)
    private val vx = FloatArray(PACK_COUNT)
    private val vy = FloatArray(PACK_COUNT)
    private var a = FloatArray(PACK_SIZE) { 1f }
    private var b = FloatArray(PACK_SIZE)
    private var nextA = FloatArray(PACK_SIZE)
    private var nextB = FloatArray(PACK_SIZE)
    private val pixels = IntArray(PACK_SIZE)
    private val bitmap = Bitmap.createBitmap(PACK_W, PACK_H, Bitmap.Config.ARGB_8888)
    private val target = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var time = 0f
    private var reactionAccumulator = 0f
    private var flowX = 0f
    private var flowY = 0f
    private var lastImpulse = 0f
    private var nextEvent = 28f
    private var stride = 1
    private var slowFrames = 0
    private var fastFrames = 0

    init {
        for (i in 0 until PACK_COUNT) {
            baseX[i] = ((i % 4) + .25f + .5f * packHash(i * 2)) / 4f
            baseY[i] = ((i / 4) + .2f + .6f * packHash(i * 2 + 1)) / 8f
            x[i] = baseX[i]
            y[i] = baseY[i]
        }
        if (mode == PACK_REACTIVE) {
            for (i in 0 until 8) {
                val px = .12f + .76f * packHash(i + 71)
                val py = .08f + .84f * packHash(i + 93)
                inject(px, py, .38f, 3)
            }
        }
    }

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f || (width == this.width && height == this.height)) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        aspect = width / height
        target.set(0f, 0f, width, height)
    }

    override fun update(motion: BackgroundMotion) {
        val f = motion.frameFactor
        if (f <= 0f) return
        time += f / 60f
        val touchX = packClamp(motion.touchX / width)
        val touchY = packClamp(motion.touchY / height)
        val shock = motion.impulse > .5f && lastImpulse <= .5f
        lastImpulse = motion.impulse
        if (mode == PACK_REACTIVE) {
            flowX = packClamp(flowX * .97f + motion.tiltX * .004f * f, -.18f, .18f)
            flowY = packClamp(flowY * .97f + motion.tiltY * .004f * f, -.18f, .18f)
            if (motion.hasTouch) inject(touchX, touchY, .035f * f, 4)
            if (shock) {
                for (i in 0 until 12) inject(packHash(i + time.toInt() + 3), packHash(i + time.toInt() + 201), .3f, 2)
                flowX = packClamp(flowX + .12f, -.18f, .18f)
            }
            if (time >= nextEvent) {
                inject(.15f + .7f * packHash(time.toInt()), .15f + .7f * packHash(time.toInt() + 23), .28f, 3)
                nextEvent = time + 28f
            }
            reactionAccumulator += f
            var steps = 0
            while (reactionAccumulator >= 1f && steps < 3) {
                reactionStep()
                reactionAccumulator -= 1f
                steps++
            }
            return
        }
        val damp = 1f / (1f + .10f * f)
        for (i in 0 until PACK_COUNT) {
            var ax = (baseX[i] - x[i]) * .012f + motion.tiltX * .00022f
            var ay = (baseY[i] - y[i]) * .012f + motion.tiltY * .00022f
            ax += sin(time * .38f + i * 2.4f) * .000015f
            ay += cos(time * .4f + i * 2.4f) * .000015f
            if (motion.hasTouch) {
                val dx = (x[i] - touchX) * aspect
                val dy = y[i] - touchY
                val d2 = dx * dx + dy * dy + .001f
                val force = exp(-d2 / .014f) * .00065f / d2
                ax += dx * force / max(.1f, aspect)
                ay += dy * force
            }
            if (shock) {
                val dx = (x[i] - .5f) * aspect
                val dy = y[i] - .5f
                val d = sqrt(dx * dx + dy * dy) + .1f
                vx[i] += dx / d * .004f / max(.1f, aspect)
                vy[i] += dy / d * .004f
            }
            vx[i] = (vx[i] + ax * f) * damp
            vy[i] = (vy[i] + ay * f) * damp
            x[i] += vx[i] * f
            y[i] += vy[i] * f
        }
        if (time >= nextEvent) {
            for (i in 0 until PACK_COUNT) {
                vx[i] += (x[i] - .5f) * .002f
                vy[i] += (y[i] - .5f) * .002f
            }
            nextEvent = time + 28f
        }
    }

    private fun inject(px: Float, py: Float, amount: Float, radius: Int) {
        val cx = (px * (PACK_W - 1)).toInt()
        val cy = (py * (PACK_H - 1)).toInt()
        for (dy in -radius..radius) for (dx in -radius..radius) {
            val xx = cx + dx
            val yy = cy + dy
            if (xx !in 0 until PACK_W || yy !in 0 until PACK_H) continue
            val q = exp(-(dx * dx + dy * dy).toFloat() / (radius * radius * .55f))
            val i = yy * PACK_W + xx
            b[i] = min(.65f, b[i] + q * amount)
            a[i] = max(.05f, a[i] - q * amount * .65f)
        }
    }

    private fun reactionStep() {
        for (yy in 0 until PACK_H) for (xx in 0 until PACK_W) {
            val i = yy * PACK_W + xx
            val l = yy * PACK_W + (xx + PACK_W - 1) % PACK_W
            val r = yy * PACK_W + (xx + 1) % PACK_W
            val u = ((yy + PACK_H - 1) % PACK_H) * PACK_W + xx
            val d = ((yy + 1) % PACK_H) * PACK_W + xx
            val aa = a[i]; val bb = b[i]
            val lapA = a[l] + a[r] + a[u] + a[d] - 4f * aa
            val lapB = b[l] + b[r] + b[u] + b[d] - 4f * bb
            val advA = -flowX * (if (flowX > 0f) aa - a[l] else a[r] - aa) - flowY * (if (flowY > 0f) aa - a[u] else a[d] - aa)
            val advB = -flowX * (if (flowX > 0f) bb - b[l] else b[r] - bb) - flowY * (if (flowY > 0f) bb - b[u] else b[d] - bb)
            val reaction = aa * bb * bb
            nextA[i] = packClamp(aa + .16f * lapA - reaction + .035f * (1f - aa) + advA)
            nextB[i] = packClamp(bb + .08f * lapB + reaction - .097f * bb + advB)
        }
        var tmp = a; a = nextA; nextA = tmp
        tmp = b; b = nextB; nextB = tmp
    }

    override fun draw(scope: DrawScope) {
        val start = System.nanoTime()
        val palette = ArenaDesign.palette
        val bg = palette.background
        val base = palette.accentContainer
        val accent = palette.accent
        val secondary = palette.accentSecondary
        val peak = palette.textPrimary
        val glow = palette.glow
        var yy = 0
        while (yy < PACK_H) {
            var xx = 0
            while (xx < PACK_W) {
                val ux = (xx + .5f) / PACK_W
                val uy = (yy + .5f) / PACK_H
                val zone = .20f + .8f * packSmooth(.05f, .50f, abs(ux - .5f)) + .15f * packSmooth(.78f, 1f, 1f - uy)
                var material: Float
                var highlight: Float
                var bright: Float
                if (mode == PACK_REACTIVE) {
                    val i = yy * PACK_W + xx
                    val h = packClamp(b[i] * 2.2f)
                    val l = b[yy * PACK_W + max(0, xx - 1)]
                    val r = b[yy * PACK_W + min(PACK_W - 1, xx + 1)]
                    val u = b[max(0, yy - 1) * PACK_W + xx]
                    val d = b[min(PACK_H - 1, yy + 1) * PACK_W + xx]
                    val slope = packClamp(.45f - (r - l) * 5f - (d - u) * 6f)
                    val edge = packClamp((abs(r - l) + abs(d - u)) * 5f)
                    material = packSmooth(.07f, .52f, h) * (.18f + .65f * slope)
                    highlight = edge * (.06f + .16f * slope)
                    bright = edge * slope * .05f
                } else {
                    var d1 = 100f; var d2 = 100f; var id = 0
                    for (i in 0 until PACK_COUNT) {
                        val dx = (ux - x[i]) * aspect
                        val dy = uy - y[i]
                        val dist = dx * dx + dy * dy
                        if (dist < d1) { d2 = d1; d1 = dist; id = i } else if (dist < d2) d2 = dist
                    }
                    val dist = sqrt(d1)
                    val edge = sqrt(d2) - dist
                    val h = packHash(id)
                    val dx = (ux - x[id]) * aspect
                    val dy = uy - y[id]
                    val seam = 1f - packSmooth(.001f, .012f, edge)
                    val halo = 1f - packSmooth(.005f, .07f, edge)
                    val angle = h * 6.283185f
                    val qx = cos(angle) * dx - sin(angle) * dy
                    val qy = sin(angle) * dx + cos(angle) * dy
                    val light = packClamp(.5f - qx * 5f - qy * 7f)
                    material = 0f; highlight = 0f; bright = 0f
                    when (mode) {
                        PACK_SLICE -> {
                            material = (1f - packSmooth(.04f, .27f, dist)) * (.18f + .30f * h) * .23f + halo * .12f
                            highlight = seam * .12f + halo * .025f
                            bright = seam * h * .035f
                        }
                        PACK_FRACTURE -> {
                            val facet = abs(qx) * .85f + abs(qy) * 1.3f
                            material = (1f - packSmooth(.035f, .14f, facet)) * .48f + halo * .12f
                            highlight = (seam * .16f + halo * .045f) * light
                            bright = seam * light * h * .05f
                        }
                        PACK_FILTER -> {
                            val rad = sqrt(dx * dx * (1f + h) * (1f + h) + dy * dy)
                            val rim = exp(-abs(rad - (.043f + h * .025f)) * 90f)
                            val wall = packSmooth(.005f, .035f, edge)
                            material = (.16f + .2f * h) * wall
                            highlight = rim * wall * .20f
                            bright = rim * wall * h * .05f
                        }
                        PACK_SPECIMEN -> {
                            val rad = sqrt(qx * qx + qy * qy * 1.35f * 1.35f)
                            val outer = 1f - packSmooth(.065f, .073f, rad)
                            val inner = 1f - packSmooth(.043f, .052f, rad)
                            val shell = max(0f, outer - inner)
                            material = outer * .3f + inner * .14f
                            highlight = shell * .23f * light
                            bright = shell * light * light * .10f
                        }
                        PACK_PLATES -> {
                            val box = max(abs(qx) / (.048f + .025f * h), abs(qy) / .023f)
                            val plate = 1f - packSmooth(.90f, 1.02f, box)
                            val bevel = (packSmooth(.65f, .85f, box) - packSmooth(.90f, 1.02f, box)) * plate
                            material = plate * .42f
                            highlight = bevel * (.4f + .6f * light) * .20f
                            bright = bevel * h * .04f
                        }
                        PACK_SEDIMENT -> {
                            val radius = .035f + .033f * h
                            val ball = 1f - packSmooth(radius - .004f, radius + .003f, dist)
                            val z = sqrt(max(0f, 1f - dist * dist / (radius * radius)))
                            val lit = packClamp(z * .55f - dx * 5f - dy * 7f)
                            material = ball * (.18f + .5f * lit)
                            highlight = ball * lit * lit * lit * .13f
                            bright = ball * lit * lit * lit * lit * .06f
                        }
                        else -> {
                            val inner = 1f - packSmooth(.018f, .025f, abs(dist - .055f))
                            val scratch = inner * (1f - packSmooth(.008f, .025f, abs(dy)))
                            material = (1f - packSmooth(.03f, .13f, dist)) * .26f
                            highlight = seam * light * .20f + halo * .04f
                            bright = scratch * .08f
                        }
                    }
                }
                val breathing = .96f + .04f * sin(time * .5f)
                val m = material * zone
                val h = highlight * zone * breathing * (1f + glow * .35f)
                val s = bright * zone
                val p = s * .18f
                val red = packClamp(bg.red + base.red * m + accent.red * h + secondary.red * s + peak.red * p)
                val green = packClamp(bg.green + base.green * m + accent.green * h + secondary.green * s + peak.green * p)
                val blue = packClamp(bg.blue + base.blue * m + accent.blue * h + secondary.blue * s + peak.blue * p)
                val color = (0xff shl 24) or ((red * 255f).toInt() shl 16) or ((green * 255f).toInt() shl 8) or (blue * 255f).toInt()
                for (by in yy until min(PACK_H, yy + stride)) for (bx in xx until min(PACK_W, xx + stride)) pixels[by * PACK_W + bx] = color
                xx += stride
            }
            yy += stride
        }
        bitmap.setPixels(pixels, 0, PACK_W, 0, 0, PACK_W, PACK_H)
        target.set(0f, 0f, width, height)
        scope.drawContext.canvas.nativeCanvas.drawBitmap(bitmap, null, target, paint)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000f
        if (elapsedMs > 8f) { slowFrames++; fastFrames = 0 } else if (elapsedMs < 3f) { fastFrames++; slowFrames = 0 } else { slowFrames = 0; fastFrames = 0 }
        if (slowFrames >= 12 && stride < 4) { stride *= 2; slowFrames = 0 }
        if (fastFrames >= 180 && stride > 1) { stride /= 2; fastFrames = 0 }
    }
}

private fun DrawScope.packPreview(glow: Float, mode: Int) {
    val w = size.width; val h = size.height
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val base = ArenaDesign.palette.accentContainer
    val radius = min(w, h) * .16f
    for (i in 0 until 6) {
        val px = w * (.14f + (i % 3) * .34f + if (i >= 3) .09f else 0f)
        val py = h * (if (i < 3) .32f else .72f)
        val r = radius * (.75f + .35f * packHash(i + mode * 7))
        val c = Offset(px, py)
        when (mode) {
            PACK_FILTER -> {
                drawCircle(accent.atAlpha(.48f + glow * .12f), r, c)
                drawCircle(ArenaDesign.Background, r * .57f, c)
            }
            PACK_SPECIMEN -> {
                drawCircle(secondary.atAlpha(.42f + glow * .12f), r, c)
                drawCircle(base.atAlpha(.75f), r * .72f, c)
                drawCircle(accent.atAlpha(.48f), r * .18f, Offset(px - r * .22f, py - r * .2f))
            }
            PACK_PLATES -> {
                drawLine(accent.atAlpha(.55f + glow * .12f), Offset(px - r, py + r * .4f), Offset(px + r, py - r * .4f), strokeWidth = r * .6f)
            }
            PACK_REACTIVE -> {
                drawCircle(base.atAlpha(.9f), r, c)
                drawCircle(accent.atAlpha(.45f + glow * .12f), r * .35f, Offset(px + r * .25f, py))
            }
            PACK_FRACTURE -> {
                drawLine(accent.atAlpha(.55f + glow * .12f), Offset(px - r, py - r * .5f), Offset(px, py + r * .55f), strokeWidth = r * .18f)
                drawLine(secondary.atAlpha(.45f), Offset(px, py + r * .55f), Offset(px + r, py - r * .4f), strokeWidth = r * .18f)
            }
            PACK_MEMORY -> {
                drawCircle(base.atAlpha(.8f), r, c)
                drawLine(accent.atAlpha(.65f), Offset(px - r * .6f, py), Offset(px + r * .6f, py), strokeWidth = r * .15f)
            }
            PACK_SEDIMENT -> {
                drawCircle(base.atAlpha(.9f), r, c)
                drawCircle(secondary.atAlpha(.5f + glow * .12f), r * .32f, Offset(px - r * .3f, py - r * .3f))
            }
            else -> {
                drawCircle(accent.atAlpha(.50f + glow * .12f), r, c)
                drawCircle(base.atAlpha(.95f), r * .75f, c)
            }
        }
    }
}
internal fun DrawScope.drawPreviewLivingSlice(glow: Float) = packPreview(glow, PACK_SLICE)
internal fun DrawScope.drawPreviewFracture(glow: Float) = packPreview(glow, PACK_FRACTURE)
internal fun DrawScope.drawPreviewFilter(glow: Float) = packPreview(glow, PACK_FILTER)
internal fun DrawScope.drawPreviewSpecimen(glow: Float) = packPreview(glow, PACK_SPECIMEN)
internal fun DrawScope.drawPreviewPlates(glow: Float) = packPreview(glow, PACK_PLATES)
internal fun DrawScope.drawPreviewSediment(glow: Float) = packPreview(glow, PACK_SEDIMENT)
internal fun DrawScope.drawPreviewPressureMemory(glow: Float) = packPreview(glow, PACK_MEMORY)
internal fun DrawScope.drawPreviewReactiveLayer(glow: Float) = packPreview(glow, PACK_REACTIVE)

/*
 * Add to BackgroundStyle (and connect to engine/preview dispatchers):
 * LIVING_SLICE("Живой срез"),
 * FRACTURE("Излом"),
 * FILTER("Фильтр"),
 * SPECIMEN("Препарат"),
 * PLATES("Пластинки"),
 * SEDIMENT("Осадок"),
 * PRESSURE_MEMORY("Память давления"),
 * REACTIVE_LAYER("Реактивный слой")
 */
