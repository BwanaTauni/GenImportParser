package com.genimport.parser.ui.backgrounds

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.genimport.parser.ui.theme.ArenaDesign
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt

/**
 * ЛАБОРАТОРИЯ ФОНОВ — ПАК 1 (5 движков).
 *
 * [BuildTraceEngine] — трасса сборки: направляющие, модули, бегущие головки.
 * [GaussianFlowEngine] — гауссовы ядра и адвекция плотности, изолинии marching squares.
 * [WaterWaveEngine] — волновая поверхность на устойчивом волновом уравнении.
 * [SyntaxTreeEngine] — синтаксическое дерево: токены, ветви, подсветка узлов.
 * [PhaseFieldEngine] — фазовое поле: изолинии уровня и зародыши фаз.
 *
 * Код перенесён из дизайн-лаборатории без изменения геометрии: ноль аллокаций
 * в draw(), цвета только из [ArenaDesign], масштаб от [DEMO_BASE_WIDTH].
 * fsin/fcos берутся из [BackgroundHost] (internal, общие для пакета);
 * fexp/fsqrt/clamp01/smoothStep объявлены здесь как private — видимость
 * файла, поэтому с одноимёнными хелперами других паков не пересекаются.
 */

private const val TWO_PI_F = 6.2831855f

private fun fexp(value: Float): Float = exp(value.toDouble()).toFloat()
private fun fsqrt(value: Float): Float = sqrt(value.coerceAtLeast(0f).toDouble()).toFloat()
private fun clamp01(value: Float): Float = value.coerceIn(0f, 1f)
private fun smoothStep(edge0: Float, edge1: Float, value: Float): Float {
    val t = clamp01((value - edge0) / (edge1 - edge0))
    return t * t * (3f - 2f * t)
}

/** Builds batched marching-squares paths. The field and Path array are owned by the engine. */
private fun appendIsoContours(
    field: FloatArray,
    columns: Int,
    rows: Int,
    width: Float,
    height: Float,
    levels: FloatArray,
    paths: Array<Path>
) {
    var levelIndex = 0
    while (levelIndex < levels.size) {
        val level = levels[levelIndex]
        val path = paths[levelIndex]
        path.reset()
        var gy = 0
        while (gy < rows) {
            val y0 = gy.toFloat() / rows * height
            val y1 = (gy + 1).toFloat() / rows * height
            var gx = 0
            while (gx < columns) {
                val x0 = gx.toFloat() / columns * width
                val x1 = (gx + 1).toFloat() / columns * width
                val index = gy * (columns + 1) + gx
                val v00 = field[index]
                val v10 = field[index + 1]
                val v01 = field[index + columns + 1]
                val v11 = field[index + columns + 2]
                var count = 0
                var hx0 = 0f
                var hy0 = 0f
                var hx1 = 0f
                var hy1 = 0f
                var hx2 = 0f
                var hy2 = 0f
                var hx3 = 0f
                var hy3 = 0f

                if ((v00 < level) != (v10 < level)) {
                    val t = (level - v00) / (v10 - v00)
                    when (count) {
                        0 -> { hx0 = x0 + (x1 - x0) * t; hy0 = y0 }
                        1 -> { hx1 = x0 + (x1 - x0) * t; hy1 = y0 }
                        2 -> { hx2 = x0 + (x1 - x0) * t; hy2 = y0 }
                        else -> { hx3 = x0 + (x1 - x0) * t; hy3 = y0 }
                    }
                    count++
                }
                if ((v10 < level) != (v11 < level)) {
                    val t = (level - v10) / (v11 - v10)
                    when (count) {
                        0 -> { hx0 = x1; hy0 = y0 + (y1 - y0) * t }
                        1 -> { hx1 = x1; hy1 = y0 + (y1 - y0) * t }
                        2 -> { hx2 = x1; hy2 = y0 + (y1 - y0) * t }
                        else -> { hx3 = x1; hy3 = y0 + (y1 - y0) * t }
                    }
                    count++
                }
                if ((v01 < level) != (v11 < level)) {
                    val t = (level - v01) / (v11 - v01)
                    when (count) {
                        0 -> { hx0 = x0 + (x1 - x0) * t; hy0 = y1 }
                        1 -> { hx1 = x0 + (x1 - x0) * t; hy1 = y1 }
                        2 -> { hx2 = x0 + (x1 - x0) * t; hy2 = y1 }
                        else -> { hx3 = x0 + (x1 - x0) * t; hy3 = y1 }
                    }
                    count++
                }
                if ((v00 < level) != (v01 < level)) {
                    val t = (level - v00) / (v01 - v00)
                    when (count) {
                        0 -> { hx0 = x0; hy0 = y0 + (y1 - y0) * t }
                        1 -> { hx1 = x0; hy1 = y0 + (y1 - y0) * t }
                        2 -> { hx2 = x0; hy2 = y0 + (y1 - y0) * t }
                        else -> { hx3 = x0; hy3 = y0 + (y1 - y0) * t }
                    }
                    count++
                }

                if (count == 2) {
                    path.moveTo(hx0, hy0)
                    path.lineTo(hx1, hy1)
                } else if (count == 4) {
                    val centerHigh = (v00 + v10 + v01 + v11) * .25f >= level
                    val cornerHigh = v00 >= level
                    if (centerHigh == cornerHigh) {
                        path.moveTo(hx0, hy0)
                        path.lineTo(hx1, hy1)
                        path.moveTo(hx2, hy2)
                        path.lineTo(hx3, hy3)
                    } else {
                        path.moveTo(hx0, hy0)
                        path.lineTo(hx3, hy3)
                        path.moveTo(hx1, hy1)
                        path.lineTo(hx2, hy2)
                    }
                }
                gx++
            }
            gy++
        }
        levelIndex++
    }
}

internal class BuildTraceEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private val moduleX = floatArrayOf(.075f, .51f, .13f, .64f, .25f, .055f)
    private val moduleY = floatArrayOf(.235f, .17f, .425f, .415f, .665f, .82f)
    private val moduleW = floatArrayOf(.34f, .405f, .43f, .28f, .58f, .31f)
    private val moduleH = floatArrayOf(.13f, .17f, .12f, .19f, .13f, .095f)
    private val routeX0 = floatArrayOf(.24f, .51f, .56f, .34f, .78f, .21f)
    private val routeY0 = floatArrayOf(.365f, .30f, .485f, .545f, .605f, .795f)
    private val routeX1 = floatArrayOf(.24f, .76f, .64f, .47f, .77f, .22f)
    private val routeY1 = floatArrayOf(.425f, .415f, .485f, .665f, .665f, .82f)

    private val guidePath = Path()
    private val railPath = Path()
    private val moduleFillPath = Path()
    private val moduleLinePath = Path()
    private val routePath = Path()
    private val headPath = Path()
    private val touchPath = Path()
    private var guideStroke = Stroke(width = 1f)
    private var thinStroke = Stroke(width = 1f)
    private var routeStroke = Stroke(width = 1f)
    private var brightStroke = Stroke(width = 1f)
    private var touchStroke = Stroke(width = 1f)

    private var width = 0f
    private var height = 0f
    private var k = 1f
    private var time = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = .5f
    private var touchY = .5f
    private var touchEnergy = 0f
    private var buildEpoch = 0f
    private var previousImpulse = motion.impulse

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (this.width == width && this.height == height) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        guideStroke = Stroke(width = .55f * k)
        thinStroke = Stroke(width = .78f * k)
        routeStroke = Stroke(width = 1.05f * k)
        brightStroke = Stroke(width = 1.35f * k)
        touchStroke = Stroke(width = .9f * k)
    }

    override fun update(motion: BackgroundMotion) {
        time = motion.time
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        touchX = if (width > 0f) (motion.touchX / width).coerceIn(0f, 1f) else .5f
        touchY = if (height > 0f) (motion.touchY / height).coerceIn(0f, 1f) else .5f
        touchEnergy = max(motion.impulse, if (motion.hasTouch) .78f else 0f)
        if (motion.impulse > previousImpulse + .2f) buildEpoch += 1f
        previousImpulse = motion.impulse
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val surface = ArenaDesign.Surface
        val border = ArenaDesign.Border
        val soft = ArenaDesign.palette.accentContainer
        val glow = ArenaDesign.Glow
        scope.drawRect(color = soft.atAlpha(.035f), size = Size(width, height))

        guidePath.reset()
        var i = 0
        while (i < 9) {
            val x = width * (.08f + i * .108f) + tiltX * 4f * k
            guidePath.moveTo(x, height * .13f)
            guidePath.lineTo(x + fsin(time * .12f + i) * 3f * k, height * .9f)
            i++
        }
        i = 0
        while (i < 7) {
            val y = height * (.19f + i * .105f) + tiltY * 3f * k
            guidePath.moveTo(width * .06f, y)
            guidePath.lineTo(width * .92f, y + fsin(time * .1f + i) * 2f * k)
            i++
        }
        scope.drawPath(guidePath, border.atAlpha(.24f), style = guideStroke)

        railPath.reset()
        i = 0
        while (i < 7) {
            val y = height * (.23f + i * .095f)
            railPath.moveTo(width * .035f, y)
            railPath.lineTo(width * .055f, y)
            railPath.moveTo(width * .945f, y)
            railPath.lineTo(width * .965f, y)
            i++
        }
        i = 0
        while (i < 5) {
            val x = width * (.18f + i * .145f)
            railPath.moveTo(x, height * .115f)
            railPath.lineTo(x, height * .132f)
            i++
        }
        scope.drawPath(railPath, border.atAlpha(.42f), style = thinStroke)

        moduleFillPath.reset()
        moduleLinePath.reset()
        routePath.reset()
        headPath.reset()
        i = 0
        while (i < moduleX.size) {
            val parallax = (3 + (i * 3) % 5) * k
            var x = moduleX[i] * width + tiltX * parallax
            var y = moduleY[i] * height + tiltY * parallax
            val dx = x / width - touchX
            val dy = y / height - touchY
            val attraction = touchEnergy * fexp(-(dx * dx + dy * dy) * 12f) * .075f
            x += (touchX * width - x) * attraction
            y += (touchY * height - y) * attraction
            val w = moduleW[i] * width
            val h = moduleH[i] * height
            val phase = (time * .085f + i * .21f + buildEpoch * .19f) % 1f
            val reveal = smoothStep(.08f, .96f, phase)

            moduleFillPath.moveTo(x, y)
            moduleFillPath.lineTo(x + w, y)
            moduleFillPath.lineTo(x + w, y + h)
            moduleFillPath.lineTo(x, y + h)
            moduleFillPath.close()

            val corner = 9f * k
            moduleLinePath.moveTo(x + corner, y)
            moduleLinePath.lineTo(x + w, y)
            moduleLinePath.lineTo(x + w, y + h)
            moduleLinePath.lineTo(x, y + h)
            moduleLinePath.lineTo(x, y + corner)
            moduleLinePath.moveTo(x, y + corner)
            moduleLinePath.lineTo(x, y)
            moduleLinePath.lineTo(x + corner, y)
            moduleLinePath.moveTo(x + 10f * k, y + 8f * k)
            moduleLinePath.lineTo(x + w * (.3f + .16f * reveal), y + 8f * k)
            moduleLinePath.moveTo(x + 10f * k, y + 15f * k)
            moduleLinePath.lineTo(x + w * (.52f + .12f * fsin(time * .2f + i)), y + 15f * k)
            moduleLinePath.moveTo(x + 10f * k, y + 22f * k)
            moduleLinePath.lineTo(x + w * (.42f + .12f * reveal), y + 22f * k)
            val notchX = x + w * (.72f + .1f * fsin(i + time * .14f))
            moduleLinePath.moveTo(notchX, y + h)
            moduleLinePath.lineTo(notchX, y + h + 5f * k)

            val routePhase = (time * .095f + i * .177f + buildEpoch * .23f) % 1f
            val routeT = .18f + routePhase * .78f
            val x0 = routeX0[i] * width
            val y0 = routeY0[i] * height
            val x1 = routeX1[i] * width
            val y1 = routeY1[i] * height
            val px = x0 + (x1 - x0) * routeT
            val py = y0 + (y1 - y0) * routeT
            routePath.moveTo(x0, y0)
            routePath.lineTo(px, py)
            val r = 2.1f * k
            headPath.addOval(Rect(px - r, py - r, px + r, py + r))
            i++
        }
        scope.drawPath(moduleFillPath, surface.atAlpha(.13f))
        scope.drawPath(moduleLinePath, border.atAlpha(.78f), style = thinStroke)
        scope.drawPath(routePath, accent.atAlpha(.23f + glow * .07f), style = routeStroke)
        scope.drawPath(headPath, secondary.atAlpha(.78f))

        touchPath.reset()
        if (touchEnergy > .025f) {
            val radius = (12f + touchEnergy * 12f) * k
            val cx = touchX * width
            val cy = touchY * height
            touchPath.addOval(Rect(cx - radius * 1.1f, cy - radius * .72f, cx + radius * 1.1f, cy + radius * .72f))
            scope.drawPath(touchPath, secondary.atAlpha(touchEnergy * .32f), style = touchStroke)
        }
    }
}

internal class GaussianFlowEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private val columns = 28
    private val rows = 52
    private val sourceBaseX = floatArrayOf(.18f, .69f, .36f, .78f)
    private val sourceBaseY = floatArrayOf(.28f, .32f, .62f, .74f)
    private val sigmaX = floatArrayOf(.16f, .23f, .19f, .16f)
    private val sigmaY = floatArrayOf(.075f, .07f, .085f, .09f)
    private val sourceAmp = floatArrayOf(.88f, .82f, .9f, .76f)
    private val sourcePhase = floatArrayOf(.2f, 1.7f, 3.3f, 4.4f)
    private val sourceRotation = floatArrayOf(-.5f, .35f, .62f, -.38f)
    private val sourceX = FloatArray(sourceBaseX.size)
    private val sourceY = FloatArray(sourceBaseY.size)
    private val sourceCos = FloatArray(sourceBaseX.size)
    private val sourceSin = FloatArray(sourceBaseX.size)
    private val field = FloatArray((columns + 1) * (rows + 1))
    private val blurX = FloatArray(field.size)
    private val levels = floatArrayOf(.11f, .18f, .28f, .43f, .64f, .92f, 1.28f)
    private val contours = Array(levels.size) { Path() }
    private var contourStroke = Stroke(width = 1f)
    private var haloStroke = Stroke(width = 2f)

    private var width = 0f
    private var height = 0f
    private var aspect = .5f
    private var k = 1f
    private var time = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = .5f
    private var touchY = .5f
    private var touchEnergy = 0f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (this.width == width && this.height == height) return
        this.width = width
        this.height = height
        aspect = width / height
        k = width / DEMO_BASE_WIDTH
        contourStroke = Stroke(width = .72f * k)
        haloStroke = Stroke(width = 2.5f * k)
    }

    override fun update(motion: BackgroundMotion) {
        time = motion.time
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        touchX = if (width > 0f) (motion.touchX / width).coerceIn(0f, 1f) else .5f
        touchY = if (height > 0f) (motion.touchY / height).coerceIn(0f, 1f) else .5f
        touchEnergy = max(motion.impulse, if (motion.hasTouch) .8f else 0f)
        var s = 0
        while (s < sourceBaseX.size) {
            val angle = sourceRotation[s] + fsin(time * .08f + sourcePhase[s]) * .16f + tiltX * .12f
            sourceX[s] = sourceBaseX[s] + fsin(time * .14f + sourcePhase[s]) * .055f + tiltX * (.04f + (s % 2) * .018f)
            sourceY[s] = sourceBaseY[s] + fcos(time * .12f + sourcePhase[s]) * .035f + tiltY * .045f
            sourceCos[s] = fcos(angle)
            sourceSin[s] = fsin(angle)
            s++
        }

        var gy = 0
        while (gy <= rows) {
            val v = gy.toFloat() / rows
            var gx = 0
            while (gx <= columns) {
                val u = gx.toFloat() / columns
                var density = 0f
                s = 0
                while (s < sourceBaseX.size) {
                    val dx = (u - sourceX[s]) * aspect
                    val dy = v - sourceY[s]
                    val rx = dx * sourceCos[s] + dy * sourceSin[s]
                    val ry = -dx * sourceSin[s] + dy * sourceCos[s]
                    val q = .5f * (rx * rx / (sigmaX[s] * sigmaX[s]) + ry * ry / (sigmaY[s] * sigmaY[s]))
                    if (q < 6.5f) density += sourceAmp[s] * fexp(-q)
                    s++
                }
                if (touchEnergy > .002f) {
                    val dx = (u - touchX) * aspect
                    val dy = v - touchY
                    val core = .5f * (dx * dx / .012f + dy * dy / .0045f)
                    val rim = .5f * (dx * dx / .002f + dy * dy / .0008f)
                    density += .96f * touchEnergy * fexp(-core) - .26f * touchEnergy * fexp(-rim)
                }
                field[gy * (columns + 1) + gx] = density
                gx++
            }
            gy++
        }

        gy = 0
        while (gy <= rows) {
            val row = gy * (columns + 1)
            var gx = 0
            while (gx <= columns) {
                val left2 = if (gx > 1) gx - 2 else 0
                val left1 = if (gx > 0) gx - 1 else 0
                val right1 = if (gx < columns) gx + 1 else columns
                val right2 = if (gx < columns - 1) gx + 2 else columns
                blurX[row + gx] = (field[row + left2] + 4f * field[row + left1] + 6f * field[row + gx] + 4f * field[row + right1] + field[row + right2]) * .0625f
                gx++
            }
            gy++
        }
        gy = 0
        while (gy <= rows) {
            val top2 = if (gy > 1) gy - 2 else 0
            val top1 = if (gy > 0) gy - 1 else 0
            val bottom1 = if (gy < rows) gy + 1 else rows
            val bottom2 = if (gy < rows - 1) gy + 2 else rows
            var gx = 0
            while (gx <= columns) {
                val index = gy * (columns + 1) + gx
                field[index] = (blurX[top2 * (columns + 1) + gx] + 4f * blurX[top1 * (columns + 1) + gx] + 6f * blurX[index] + 4f * blurX[bottom1 * (columns + 1) + gx] + blurX[bottom2 * (columns + 1) + gx]) * .0625f
                gx++
            }
            gy++
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val surface = ArenaDesign.Surface
        val border = ArenaDesign.Border
        val soft = ArenaDesign.palette.accentContainer
        val glow = ArenaDesign.Glow
        scope.drawRect(color = soft.atAlpha(.035f), size = Size(width, height))
        appendIsoContours(field, columns, rows, width, height, levels, contours)
        var i = 0
        while (i < contours.size) {
            val color = if ((i and 1) == 0) accent else secondary
            val alpha = .2f + i * .025f
            if (glow > 0f && (i == 2 || i == 4 || i == 6)) {
                scope.drawPath(contours[i], color = surface.atAlpha(glow * .045f), style = haloStroke)
            }
            scope.drawPath(contours[i], color = color.atAlpha(alpha + glow * .035f), style = contourStroke)
            i++
        }
        if (touchEnergy > .025f) {
            val radius = (10f + touchEnergy * 12f) * k
            scope.drawCircle(color = soft.atAlpha(touchEnergy * .12f), radius = radius, center = Offset(touchX * width, touchY * height))
        }
    }
}

internal class WaterWaveEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private val columns = 30
    private val rows = 56
    private val count = (columns + 1) * (rows + 1)
    private var previous = FloatArray(count)
    private var current = FloatArray(count)
    private var next = FloatArray(count)
    private val renderField = FloatArray(count)
    private val levels = floatArrayOf(-.24f, -.14f, -.07f, .07f, .14f, .24f)
    private val contours = Array(levels.size) { Path() }
    private val reflectionPath = Path()
    private var contourStroke = Stroke(width = 1f)
    private var reflectionStroke = Stroke(width = 1f)
    private var haloStroke = Stroke(width = 2f)

    private var width = 0f
    private var height = 0f
    private var k = 1f
    private var timeRemainder = 0f
    private var time = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = .5f
    private var touchY = .5f
    private var hasTouch = false
    private var previousImpulse = motion.impulse
    private var touchAccumulator = 0f
    private var ambientAccumulator = 1.45f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (this.width == width && this.height == height) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        contourStroke = Stroke(width = .72f * k)
        reflectionStroke = Stroke(width = .82f * k)
        haloStroke = Stroke(width = 2.2f * k)
    }

    override fun update(motion: BackgroundMotion) {
        time = motion.time
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        hasTouch = motion.hasTouch
        touchX = if (width > 0f) (motion.touchX / width).coerceIn(0f, 1f) else .5f
        touchY = if (height > 0f) (motion.touchY / height).coerceIn(0f, 1f) else .5f
        val risingImpulse = motion.impulse - previousImpulse
        if (risingImpulse > .12f) addImpulse(touchX, touchY, .28f + risingImpulse * .34f)
        previousImpulse = motion.impulse

        val frameSeconds = motion.frameFactor / 60f
        timeRemainder += frameSeconds
        touchAccumulator += frameSeconds
        ambientAccumulator += frameSeconds
        if (hasTouch && touchAccumulator >= .075f) {
            addImpulse(touchX, touchY, .075f)
            touchAccumulator = 0f
        }
        if (ambientAccumulator >= 1.55f) {
            addImpulse(.5f + tiltX * .18f + fsin(time * .27f) * .1f, .18f + tiltY * .05f, .13f)
            ambientAccumulator = 0f
        }

        var steps = 0
        while (timeRemainder >= (1f / 60f) && steps < 3) {
            stepWave()
            timeRemainder -= 1f / 60f
            steps++
        }
        var gy = 0
        while (gy <= rows) {
            val v = gy.toFloat() / rows
            var gx = 0
            while (gx <= columns) {
                val u = gx.toFloat() / columns
                val index = gy * (columns + 1) + gx
                val tiltPlane = (tiltX * (u - .5f) + tiltY * (v - .5f)) * .14f
                renderField[index] = current[index] * 5.2f + tiltPlane
                gx++
            }
            gy++
        }
    }

    private fun addImpulse(u: Float, v: Float, amplitude: Float) {
        if (width <= 0f || height <= 0f) return
        val centerX = (u * columns).toInt().coerceIn(0, columns)
        val centerY = (v * rows).toInt().coerceIn(0, rows)
        val radius = 7
        var oy = -radius
        while (oy <= radius) {
            val y = centerY + oy
            if (y > 0 && y < rows) {
                var ox = -radius
                while (ox <= radius) {
                    val x = centerX + ox
                    if (x > 0 && x < columns) {
                        val q = (ox * ox + oy * oy).toFloat() / (radius * radius)
                        if (q <= 1f) {
                            val index = y * (columns + 1) + x
                            val delta = amplitude * fexp(-q * 4.2f)
                            current[index] += delta
                            previous[index] -= delta * .18f
                        }
                    }
                    ox++
                }
            }
            oy++
        }
    }

    private fun stepWave() {
        val c2 = .205f
        val damping = .994f
        var y = 1
        while (y < rows) {
            val row = y * (columns + 1)
            var x = 1
            while (x < columns) {
                val index = row + x
                val laplacian = current[index - 1] + current[index + 1] + current[index - columns - 1] + current[index + columns + 1] - 4f * current[index]
                next[index] = (2f * current[index] - previous[index] + c2 * laplacian) * damping
                x++
            }
            y++
        }
        var x = 0
        while (x <= columns) {
            next[x] = current[x] * .88f
            next[rows * (columns + 1) + x] = current[rows * (columns + 1) + x] * .88f
            x++
        }
        y = 0
        while (y <= rows) {
            next[y * (columns + 1)] = current[y * (columns + 1)] * .88f
            next[y * (columns + 1) + columns] = current[y * (columns + 1) + columns] * .88f
            y++
        }
        val oldPrevious = previous
        previous = current
        current = next
        next = oldPrevious
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val surface = ArenaDesign.Surface
        val border = ArenaDesign.Border
        val soft = ArenaDesign.palette.accentContainer
        val glow = ArenaDesign.Glow
        scope.drawRect(color = soft.atAlpha(.025f), size = Size(width, height))
        appendIsoContours(renderField, columns, rows, width, height, levels, contours)
        var i = 0
        while (i < contours.size) {
            val color = if ((i and 1) == 0) accent else secondary
            if (glow > 0f && (i == 1 || i == 4)) scope.drawPath(contours[i], color = surface.atAlpha(glow * .05f), style = haloStroke)
            scope.drawPath(contours[i], color = color.atAlpha(.24f + (i % 3) * .035f + glow * .03f), style = contourStroke)
            i++
        }
        reflectionPath.reset()
        var line = 0
        while (line < 5) {
            val gy = (rows * (.28f + line * .105f)).toInt().coerceIn(0, rows)
            var gx = 0
            while (gx <= columns) {
                val index = gy * (columns + 1) + gx
                val x = gx.toFloat() / columns * width
                val y = gy.toFloat() / rows * height + renderField[index] * 18f * k
                if (gx == 0) reflectionPath.moveTo(x, y) else reflectionPath.lineTo(x, y)
                gx += 2
            }
            line++
        }
        scope.drawPath(reflectionPath, color = secondary.atAlpha(.11f + glow * .035f), style = reflectionStroke)
        if (hasTouch) {
            val radius = 3.2f * k
            scope.drawCircle(color = secondary.atAlpha(.56f), radius = radius, center = Offset(touchX * width, touchY * height))
        }
    }
}

internal class SyntaxTreeEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private val lineCount = 10
    private val indentation = intArrayOf(0, 1, 1, 2, 2, 3, 2, 1, 1, 0)
    private val lineSpan = floatArrayOf(.77f, .58f, .82f, .69f, .72f, .54f, .76f, .32f, .7f, .18f)
    private val tokenSpan = floatArrayOf(.24f, .2f, .18f, .35f, .16f, .27f, .2f, .16f, .28f, .12f)
    private val guidePath = Path()
    private val lineNumberPath = Path()
    private val baseTokenPath = Path()
    private val accentTokenPath = Path()
    private val secondaryTokenPath = Path()
    private val bracePath = Path()
    private val focusPath = Path()
    private val scanPath = Path()
    private var guideStroke = Stroke(width = 1f)
    private var baseStroke = Stroke(width = 1f)
    private var tokenStroke = Stroke(width = 1f)
    private var brightStroke = Stroke(width = 1f)
    private var scanStroke = Stroke(width = 1f)

    private var width = 0f
    private var height = 0f
    private var k = 1f
    private var time = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = .5f
    private var touchY = .5f
    private var touchEnergy = 0f
    private var focusSeed = 0f
    private var previousImpulse = motion.impulse

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (this.width == width && this.height == height) return
        this.width = width
        this.height = height
        k = width / DEMO_BASE_WIDTH
        guideStroke = Stroke(width = .65f * k)
        baseStroke = Stroke(width = 1.0f * k)
        tokenStroke = Stroke(width = 2.1f * k)
        brightStroke = Stroke(width = 2.6f * k)
        scanStroke = Stroke(width = .8f * k)
    }

    override fun update(motion: BackgroundMotion) {
        time = motion.time
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        touchX = if (width > 0f) (motion.touchX / width).coerceIn(0f, 1f) else .5f
        touchY = if (height > 0f) (motion.touchY / height).coerceIn(0f, 1f) else .5f
        touchEnergy = max(motion.impulse, if (motion.hasTouch) .76f else 0f)
        if (motion.impulse > previousImpulse + .18f) focusSeed += 1.35f + touchY * lineCount
        previousImpulse = motion.impulse
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val surface = ArenaDesign.Surface
        val border = ArenaDesign.Border
        val soft = ArenaDesign.palette.accentContainer
        val glow = ArenaDesign.Glow
        val left = width * .075f + tiltX * 4f * k
        val top = height * .205f + tiltY * 6f * k
        val panelWidth = width * .84f
        val panelHeight = height * .575f
        scope.drawRect(color = surface.atAlpha(.13f), topLeft = Offset(left, top), size = Size(panelWidth, panelHeight))

        guidePath.reset()
        guidePath.moveTo(left, top)
        guidePath.lineTo(left + panelWidth, top)
        guidePath.lineTo(left + panelWidth, top + panelHeight)
        guidePath.lineTo(left, top + panelHeight)
        guidePath.close()
        guidePath.moveTo(left, top + 19f * k)
        guidePath.lineTo(left + panelWidth, top + 19f * k)
        scope.drawPath(guidePath, border.atAlpha(.6f), style = guideStroke)

        lineNumberPath.reset()
        baseTokenPath.reset()
        accentTokenPath.reset()
        secondaryTokenPath.reset()
        bracePath.reset()
        focusPath.reset()
        val rowHeight = (panelHeight - 27f * k) / lineCount
        var row = 0
        while (row < lineCount) {
            val y = top + 29f * k + rowHeight * row
            val depth = indentation[row]
            val indentX = left + (35f + depth * 13f) * k
            val progress = (time * .66f + focusSeed) % lineCount
            val activeRow = progress.toInt().coerceIn(0, lineCount - 1)
            val activeFraction = progress - activeRow
            val reveal = when {
                row < activeRow -> 1f
                row == activeRow -> activeFraction
                else -> .08f
            }
            val lineEnd = indentX + panelWidth * lineSpan[row] * reveal
            lineNumberPath.moveTo(left + 9f * k, y)
            lineNumberPath.lineTo(left + 21f * k, y)
            baseTokenPath.moveTo(indentX, y)
            baseTokenPath.lineTo(lineEnd, y)
            val accentLength = panelWidth * tokenSpan[row] * reveal
            if (accentLength > 1f * k) {
                accentTokenPath.moveTo(indentX, y)
                accentTokenPath.lineTo(minOf(lineEnd, indentX + accentLength), y)
            }
            val secondaryStart = indentX + accentLength + 4f * k
            if (lineEnd > secondaryStart) {
                secondaryTokenPath.moveTo(secondaryStart, y)
                secondaryTokenPath.lineTo(lineEnd, y)
            }
            if (row == 0 || row == 4 || row == 7 || row == 9) {
                val braceX = left + (31f + depth * 13f) * k
                bracePath.moveTo(braceX, y - 4f * k)
                bracePath.lineTo(braceX - 3f * k, y)
                bracePath.lineTo(braceX, y + 4f * k)
            }
            if (row == activeRow) {
                focusPath.moveTo(left + 3f * k, y - rowHeight * .43f)
                focusPath.lineTo(left + panelWidth - 3f * k, y - rowHeight * .43f)
                focusPath.lineTo(left + panelWidth - 3f * k, y + rowHeight * .43f)
                focusPath.lineTo(left + 3f * k, y + rowHeight * .43f)
                focusPath.close()
            }
            row++
        }
        scope.drawPath(focusPath, accent.atAlpha(.055f + touchEnergy * .025f))
        scope.drawPath(lineNumberPath, border.atAlpha(.56f), style = guideStroke)
        scope.drawPath(baseTokenPath, soft.atAlpha(.54f), style = baseStroke)
        scope.drawPath(accentTokenPath, accent.atAlpha(.68f + glow * .08f), style = tokenStroke)
        scope.drawPath(secondaryTokenPath, secondary.atAlpha(.52f), style = tokenStroke)
        scope.drawPath(bracePath, border.atAlpha(.8f), style = brightStroke)

        scanPath.reset()
        val scanX = left + 7f * k + (panelWidth - 14f * k) * ((time * .12f + focusSeed * .17f) % 1f)
        scanPath.moveTo(scanX, top + 22f * k)
        scanPath.lineTo(scanX, top + panelHeight - 7f * k)
        scope.drawPath(scanPath, secondary.atAlpha(.14f + glow * .07f), style = scanStroke)
        if (touchEnergy > .025f) {
            val focusY = top + 29f * k + rowHeight * (touchY * lineCount)
            scope.drawLine(color = secondary.atAlpha(touchEnergy * .34f), start = Offset(left, focusY), end = Offset(left + panelWidth, focusY), strokeWidth = .8f * k)
        }
    }
}

internal class PhaseFieldEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private val columns = 40
    private val rows = 78
    private val sourceX = floatArrayOf(.18f, .77f, .42f, .83f)
    private val sourceY = floatArrayOf(.31f, .29f, .74f, .75f)
    private val sourceFrequency = floatArrayOf(29f, 27f, 25f, 32f)
    private val sourceAmplitude = floatArrayOf(.78f, .73f, .69f, .56f)
    private val sourcePhase = floatArrayOf(.2f, 2.1f, 4.2f, 5.3f)
    private val sourceCurrentX = FloatArray(sourceX.size)
    private val sourceCurrentY = FloatArray(sourceY.size)
    private val field = FloatArray((columns + 1) * (rows + 1))
    private val levels = floatArrayOf(-.72f, -.48f, -.24f, .24f, .48f, .72f)
    private val contours = Array(levels.size) { Path() }
    private val scanPath = Path()
    private var contourStroke = Stroke(width = 1f)
    private var haloStroke = Stroke(width = 2f)
    private var scanStroke = Stroke(width = 1f)

    private var width = 0f
    private var height = 0f
    private var aspect = .5f
    private var k = 1f
    private var time = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = .5f
    private var touchY = .5f
    private var touchEnergy = 0f

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (this.width == width && this.height == height) return
        this.width = width
        this.height = height
        aspect = width / height
        k = width / DEMO_BASE_WIDTH
        contourStroke = Stroke(width = .72f * k)
        haloStroke = Stroke(width = 2.15f * k)
        scanStroke = Stroke(width = .65f * k)
    }

    override fun update(motion: BackgroundMotion) {
        time = motion.time
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        touchX = if (width > 0f) (motion.touchX / width).coerceIn(0f, 1f) else .5f
        touchY = if (height > 0f) (motion.touchY / height).coerceIn(0f, 1f) else .5f
        touchEnergy = max(motion.impulse, if (motion.hasTouch) .82f else 0f)
        var s = 0
        while (s < sourceX.size) {
            sourceCurrentX[s] = sourceX[s] + fsin(time * .1f + sourcePhase[s]) * .035f + tiltX * .035f
            sourceCurrentY[s] = sourceY[s] + fcos(time * .12f + sourcePhase[s]) * .026f + tiltY * .035f
            s++
        }
        var gy = 0
        while (gy <= rows) {
            val v = gy.toFloat() / rows
            var gx = 0
            while (gx <= columns) {
                val u = gx.toFloat() / columns
                var sum = 0f
                var weight = 0f
                s = 0
                while (s < sourceX.size) {
                    val dx = (u - sourceCurrentX[s]) * aspect
                    val dy = v - sourceCurrentY[s]
                    val distance = fsqrt(dx * dx + dy * dy)
                    val envelope = fexp(-distance * distance * 3.8f)
                    val phase = distance * sourceFrequency[s] - time * (.88f + s * .055f) + sourcePhase[s] + tiltX * (u - .5f) * 1.4f + tiltY * (v - .5f) * 1.4f
                    val weightedAmplitude = sourceAmplitude[s] * envelope
                    sum += fsin(phase) * weightedAmplitude
                    weight += weightedAmplitude
                    s++
                }
                if (touchEnergy > .002f) {
                    val dx = (u - touchX) * aspect
                    val dy = v - touchY
                    val distance = fsqrt(dx * dx + dy * dy)
                    val envelope = fexp(-distance * 4.6f)
                    sum += fsin(distance * 46f - time * 2.8f) * touchEnergy * .78f * envelope
                    weight += touchEnergy * .42f * envelope
                }
                field[gy * (columns + 1) + gx] = (sum / max(.25f, weight)).coerceIn(-1f, 1f)
                gx++
            }
            gy++
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val surface = ArenaDesign.Surface
        val soft = ArenaDesign.palette.accentContainer
        val glow = ArenaDesign.Glow
        scope.drawRect(color = soft.atAlpha(.03f), size = Size(width, height))
        appendIsoContours(field, columns, rows, width, height, levels, contours)
        var i = 0
        while (i < contours.size) {
            val mainColor = if ((i and 1) == 0) accent else secondary
            if (glow > 0f && (i == 1 || i == 4)) scope.drawPath(contours[i], color = surface.atAlpha(glow * .045f), style = haloStroke)
            scope.drawPath(contours[i], color = mainColor.atAlpha(.23f + (i % 3) * .035f + glow * .035f), style = contourStroke)
            i++
        }
        scanPath.reset()
        val scanY = height * (.2f + ((time * .065f + .17f) % .62f)) + tiltY * 4f * k
        scanPath.moveTo(width * .055f, scanY)
        scanPath.lineTo(width * .945f, scanY + tiltX * 3f * k)
        scope.drawPath(scanPath, color = secondary.atAlpha(.13f + glow * .04f), style = scanStroke)
        if (touchEnergy > .025f) {
            val radius = 2.8f * k
            scope.drawCircle(color = accent.atAlpha(touchEnergy * .5f), radius = radius, center = Offset(touchX * width, touchY * height))
        }
    }
}

internal fun DrawScope.drawPreviewBuild(glow: Float) {
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val surface = ArenaDesign.Surface
    val border = ArenaDesign.Border
    val soft = ArenaDesign.palette.accentContainer
    val unit = minOf(size.width, size.height)
    drawRect(color = soft.atAlpha(.12f))
    drawRect(color = surface.atAlpha(.23f), topLeft = Offset(size.width * .12f, size.height * .2f), size = Size(size.width * .48f, size.height * .34f))
    drawRect(color = surface.atAlpha(.19f), topLeft = Offset(size.width * .53f, size.height * .42f), size = Size(size.width * .36f, size.height * .4f))
    drawLine(color = border.atAlpha(.85f), start = Offset(size.width * .12f, size.height * .2f), end = Offset(size.width * .6f, size.height * .2f), strokeWidth = unit * .035f)
    drawLine(color = accent.atAlpha(.8f + glow * .1f), start = Offset(size.width * .34f, size.height * .54f), end = Offset(size.width * .55f, size.height * .55f), strokeWidth = unit * .055f)
    drawCircle(color = secondary.atAlpha(.85f), radius = unit * .09f, center = Offset(size.width * .55f, size.height * .55f))
}

internal fun DrawScope.drawPreviewGaussian(glow: Float) {
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val soft = ArenaDesign.palette.accentContainer
    val u = minOf(size.width, size.height)
    drawOval(color = soft.atAlpha(.16f), topLeft = Offset(size.width * .04f, size.height * .22f), size = Size(size.width * .52f, size.height * .56f))
    drawOval(color = accent.atAlpha(.42f + glow * .08f), topLeft = Offset(size.width * .16f, size.height * .26f), size = Size(size.width * .47f, size.height * .48f), style = Stroke(width = u * .045f))
    drawOval(color = secondary.atAlpha(.5f), topLeft = Offset(size.width * .39f, size.height * .16f), size = Size(size.width * .53f, size.height * .54f), style = Stroke(width = u * .04f))
    drawOval(color = accent.atAlpha(.62f), topLeft = Offset(size.width * .43f, size.height * .33f), size = Size(size.width * .4f, size.height * .35f), style = Stroke(width = u * .035f))
}

internal fun DrawScope.drawPreviewWave(glow: Float) {
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val u = minOf(size.width, size.height)
    val wave = Path()
    var line = 0
    while (line < 4) {
        var x = 0
        while (x <= 16) {
            val nx = x / 16f
            val y = size.height * (.28f + line * .16f) + fsin(nx * TWO_PI_F + line * .8f) * size.height * .12f
            val px = nx * size.width
            if (x == 0) wave.moveTo(px, y) else wave.lineTo(px, y)
            x++
        }
        line++
    }
    drawPath(wave, secondary.atAlpha(.45f + glow * .08f), style = Stroke(width = u * .045f))
    drawCircle(color = accent.atAlpha(.72f), radius = u * .075f, center = Offset(size.width * .53f, size.height * .48f))
}

internal fun DrawScope.drawPreviewSyntax(glow: Float) {
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val border = ArenaDesign.Border
    val soft = ArenaDesign.palette.accentContainer
    val u = minOf(size.width, size.height)
    drawRect(color = soft.atAlpha(.18f), topLeft = Offset(size.width * .08f, size.height * .12f), size = Size(size.width * .84f, size.height * .76f))
    val guides = Path()
    guides.moveTo(size.width * .24f, size.height * .2f)
    guides.lineTo(size.width * .24f, size.height * .78f)
    guides.moveTo(size.width * .35f, size.height * .34f)
    guides.lineTo(size.width * .35f, size.height * .67f)
    drawPath(guides, border.atAlpha(.8f), style = Stroke(width = u * .035f))
    drawLine(color = accent.atAlpha(.86f), start = Offset(size.width * .29f, size.height * .32f), end = Offset(size.width * .76f, size.height * .32f), strokeWidth = u * .06f)
    drawLine(color = secondary.atAlpha(.74f + glow * .1f), start = Offset(size.width * .39f, size.height * .5f), end = Offset(size.width * .72f, size.height * .5f), strokeWidth = u * .055f)
    drawLine(color = accent.atAlpha(.6f), start = Offset(size.width * .39f, size.height * .68f), end = Offset(size.width * .61f, size.height * .68f), strokeWidth = u * .05f)
}

internal fun DrawScope.drawPreviewPhase(glow: Float) {
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val u = minOf(size.width, size.height)
    val cx = size.width * .52f
    val cy = size.height * .52f
    drawOval(color = accent.atAlpha(.72f), topLeft = Offset(cx - size.width * .43f, cy - size.height * .4f), size = Size(size.width * .86f, size.height * .8f), style = Stroke(width = u * .04f))
    drawOval(color = secondary.atAlpha(.68f + glow * .08f), topLeft = Offset(cx - size.width * .32f, cy - size.height * .29f), size = Size(size.width * .64f, size.height * .58f), style = Stroke(width = u * .04f))
    drawOval(color = accent.atAlpha(.8f), topLeft = Offset(cx - size.width * .2f, cy - size.height * .19f), size = Size(size.width * .4f, size.height * .38f), style = Stroke(width = u * .035f))
    drawCircle(color = secondary.atAlpha(.92f), radius = u * .07f, center = Offset(cx, cy))
}
