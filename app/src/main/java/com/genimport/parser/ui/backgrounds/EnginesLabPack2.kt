package com.genimport.parser.ui.backgrounds

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.genimport.parser.ui.theme.ArenaDesign
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * ЛАБОРАТОРИЯ ФОНОВ — ПАК 2 (8 движков).
 *
 * [AuroraEngine] — шёлковые магнитные завесы, сдвигаемые наклоном.
 * [GaussianVortexEngine] — перетекающие гауссовы ядра и трассы адвекции.
 * [VolumetricMistEngine] — глубинные ленты тумана с вихрем под касанием.
 * [DistributedNetworkEngine] — топология с бегущими импульсами по рёбрам.
 * [RippleSurfaceEngine] — неглубокая вода: волновое уравнение и рябь от касания.
 * [BuildFieldEngine] — сборочная среда: ортогональные трассы и модульные узлы.
 * [MercuryMembraneEngine] — жидкая ртуть с натяжением, бликами и кольцами.
 * [TopographicContourEngine] — топографические изолинии поля высот.
 *
 * [GaussianVortexEngine] и [RippleSurfaceEngine] переименованы при переносе:
 * в паке 1 уже есть [GaussianFlowEngine] и [WaterWaveEngine] с той же
 * сигнатурой, и два класса с одним именем в пакете не уживутся.
 */

private const val PACK_PI = 3.1415927f
private const val PACK_TAU = 6.2831855f

private fun packSin(value: Float): Float = sin(value.toDouble()).toFloat()
private fun packCos(value: Float): Float = cos(value.toDouble()).toFloat()
private fun packExp(value: Float): Float = exp(value.toDouble()).toFloat()
private fun packSqrt(value: Float): Float = sqrt(max(value, 0f).toDouble()).toFloat()
private fun packClamp(value: Float, low: Float, high: Float): Float = max(low, min(high, value))
private fun packAlpha(value: Float): Float = packClamp(value, 0f, 1f)

private fun DrawScope.drawPackBase() {
    drawRect(ArenaDesign.Surface)
    drawRect(ArenaDesign.palette.accentContainer.atAlpha(0.16f))
}

private fun glowAlpha(glow: Float, base: Float): Float = packAlpha(base * glow.coerceAtLeast(0f))

/** 01 — Шёлковые магнитные завесы, сдвигаемые наклоном и возмущаемые касанием. */
internal class AuroraEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private var width = 0f
    private var height = 0f
    private var k = 1f
    private var phase = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var touchPower = 0f

    private val ribbons = Array(3) { Path() }
    private val threadsPath = Path()
    private val horizonPath = Path()
    private val touchPath = Path()
    private var fineStroke = Stroke(width = 0.7f)
    private var mainStroke = Stroke(width = 1f)
    private var glowStroke = Stroke(width = 3f)

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        val nextK = width / DEMO_BASE_WIDTH
        if (nextK != k) {
            k = nextK
            fineStroke = Stroke(width = 0.7f * k)
            mainStroke = Stroke(width = 1f * k)
            glowStroke = Stroke(width = 3.2f * k)
        }
    }

    override fun update(motion: BackgroundMotion) {
        val frame = motion.frameFactor
        phase = (phase + 0.0065f * frame) % PACK_TAU
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        touchX = motion.touchX
        touchY = motion.touchY
        val target = if (motion.hasTouch) 1f else motion.impulse.coerceIn(0f, 1f)
        touchPower = max(target, touchPower * (1f - 0.075f * frame).coerceIn(0f, 1f))
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val soft = ArenaDesign.palette.accentContainer
        val glow = ArenaDesign.Glow.coerceIn(0f, 1f)
        scope.drawPackBase()

        var layer = 0
        while (layer < ribbons.size) {
            val path = ribbons[layer]
            path.reset()
            val baseY = height * (0.13f + layer * 0.13f) + tiltY * height * 0.035f
            val thickness = height * (0.28f - layer * 0.018f)
            val amplitude = height * (0.07f + layer * 0.012f)
            var step = 0
            while (step <= 48) {
                val u = step / 48f
                val x = -width * 0.035f + u * width * 1.07f
                val wave = packSin(u * PACK_TAU * (1.1f + layer * 0.13f) + phase + layer * 1.55f) * 0.58f +
                    packSin(u * PACK_TAU * 2.45f - phase * 0.62f + layer) * 0.27f +
                    packCos(u * PACK_TAU * 0.55f + phase * 0.48f) * 0.15f
                val dx = (x - touchX) / (width * 0.24f)
                val local = packExp(-dx * dx) * touchPower
                val y = baseY + wave * amplitude + tiltX * (u - 0.5f) * height * 0.07f +
                    local * packSin(phase * 3f + u * 8f) * height * 0.06f
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
                step += 1
            }
            step = 48
            while (step >= 0) {
                val u = step / 48f
                val x = -width * 0.035f + u * width * 1.07f
                val wave = packSin(u * PACK_TAU * (0.92f + layer * 0.12f) + phase - 0.72f) * 0.52f +
                    packCos(u * PACK_TAU * 1.9f + phase * 0.5f) * 0.22f
                val dx = (x - touchX) / (width * 0.25f)
                val local = packExp(-dx * dx) * touchPower
                val y = baseY + thickness + wave * amplitude * 0.62f + tiltX * (u - 0.5f) * height * 0.055f +
                    local * packCos(phase * 2.7f + u * 7f) * height * 0.035f
                path.lineTo(x, y)
                step -= 1
            }
            path.close()
            val tint = if (layer == 1) secondary else accent
            val alpha = 0.095f + layer * 0.018f
            scope.drawPath(path, tint.atAlpha(alpha))
            if (glow > 0f) scope.drawPath(path, tint.atAlpha(glowAlpha(glow, 0.075f)), style = glowStroke)
            layer += 1
        }

        threadsPath.reset()
        var strand = 0
        while (strand < 27) {
            val u = (strand + 0.5f) / 27f
            val x0 = u * width
            var point = 0
            while (point <= 7) {
                val v = point / 7f
                val x = x0 + packSin(v * 4.7f + strand * 1.71f + phase) * (2.8f + packSin(u * 7f) * 1.4f) * k + tiltX * v * 5f * k
                val y = height * (0.2f + v * 0.46f) + packSin(u * 8f + phase + v * 2.2f) * height * 0.04f + tiltY * height * v * 0.045f
                if (point == 0) threadsPath.moveTo(x, y) else threadsPath.lineTo(x, y)
                point += 1
            }
            strand += 1
        }
        if (glow > 0f) scope.drawPath(threadsPath, accent.atAlpha(glowAlpha(glow, 0.12f)), style = glowStroke)
        scope.drawPath(threadsPath, secondary.atAlpha(0.13f), style = fineStroke)

        horizonPath.reset()
        var i = 0
        while (i <= 54) {
            val u = i / 54f
            val x = width * u
            val y = height * (0.72f + 0.022f * packSin(u * 7.5f + phase * 0.35f) + 0.012f * packSin(u * 18f - phase * 0.24f)) + tiltY * height * 0.05f
            if (i == 0) horizonPath.moveTo(x, y) else horizonPath.lineTo(x, y)
            i += 1
        }
        scope.drawPath(horizonPath, soft.atAlpha(0.28f), style = fineStroke)

        if (touchPower > 0.025f) {
            touchPath.reset()
            val radius = min(width, height) * (0.035f + (1f - touchPower) * 0.15f)
            touchPath.addOval(Rect(touchX - radius * 1.25f, touchY - radius * 0.65f, touchX + radius * 1.25f, touchY + radius * 0.65f))
            touchPath.addOval(Rect(touchX - radius * 1.72f, touchY - radius * 0.91f, touchX + radius * 1.72f, touchY + radius * 0.91f))
            scope.drawPath(touchPath, secondary.atAlpha(0.17f * touchPower), style = fineStroke)
        }
    }
}

/** 02 — Перетекающие гауссовы ядра и трассы адвекции в полном поле. */
internal class GaussianVortexEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private var width = 0f
    private var height = 0f
    private var k = 1f
    private var phase = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var touchPower = 0f

    private val baseX = floatArrayOf(0.18f, 0.76f, 0.31f, 0.84f)
    private val baseY = floatArrayOf(0.20f, 0.28f, 0.72f, 0.77f)
    private val sigma = floatArrayOf(0.19f, 0.22f, 0.24f, 0.20f)
    private val spin = floatArrayOf(1f, -1f, -1f, 1f)
    private val sourceX = FloatArray(4)
    private val sourceY = FloatArray(4)
    private val outerKernels = Path()
    private val middleKernels = Path()
    private val innerKernels = Path()
    private val streamPath = Path()
    private val counterFlowPath = Path()
    private val touchPath = Path()
    private var fineStroke = Stroke(width = 0.65f)
    private var mainStroke = Stroke(width = 0.9f)
    private var glowStroke = Stroke(width = 3f)

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        val nextK = width / DEMO_BASE_WIDTH
        if (nextK != k) {
            k = nextK
            fineStroke = Stroke(width = 0.65f * k)
            mainStroke = Stroke(width = 0.9f * k)
            glowStroke = Stroke(width = 3f * k)
        }
    }

    override fun update(motion: BackgroundMotion) {
        val frame = motion.frameFactor
        phase = (phase + 0.0055f * frame) % PACK_TAU
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        touchX = motion.touchX
        touchY = motion.touchY
        val target = if (motion.hasTouch) 1f else motion.impulse.coerceIn(0f, 1f)
        touchPower = max(target, touchPower * (1f - 0.065f * frame).coerceIn(0f, 1f))
        var i = 0
        while (i < 4) {
            sourceX[i] = width * (baseX[i] + packSin(phase * 0.7f + i * 1.63f) * 0.028f + tiltX * 0.045f)
            sourceY[i] = height * (baseY[i] + packCos(phase * 0.58f + i * 1.31f) * 0.024f + tiltY * 0.045f)
            i += 1
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val soft = ArenaDesign.palette.accentContainer
        val glow = ArenaDesign.Glow.coerceIn(0f, 1f)
        scope.drawPackBase()

        outerKernels.reset()
        middleKernels.reset()
        innerKernels.reset()
        var source = 0
        while (source < 4) {
            val radius = min(width, height) * (0.22f + sigma[source] * 0.16f)
            outerKernels.addOval(Rect(sourceX[source] - radius, sourceY[source] - radius, sourceX[source] + radius, sourceY[source] + radius))
            val mid = radius * 0.67f
            middleKernels.addOval(Rect(sourceX[source] - mid, sourceY[source] - mid, sourceX[source] + mid, sourceY[source] + mid))
            val inner = radius * 0.34f
            innerKernels.addOval(Rect(sourceX[source] - inner, sourceY[source] - inner, sourceX[source] + inner, sourceY[source] + inner))
            source += 1
        }
        if (touchPower > 0.02f) {
            val radius = min(width, height) * (0.16f + (1f - touchPower) * 0.12f)
            outerKernels.addOval(Rect(touchX - radius, touchY - radius, touchX + radius, touchY + radius))
            middleKernels.addOval(Rect(touchX - radius * 0.66f, touchY - radius * 0.66f, touchX + radius * 0.66f, touchY + radius * 0.66f))
            innerKernels.addOval(Rect(touchX - radius * 0.32f, touchY - radius * 0.32f, touchX + radius * 0.32f, touchY + radius * 0.32f))
        }
        scope.drawPath(outerKernels, soft.atAlpha(0.20f))
        scope.drawPath(middleKernels, accent.atAlpha(0.075f))
        scope.drawPath(innerKernels, secondary.atAlpha(0.045f))

        streamPath.reset()
        var line = 0
        while (line < 24) {
            var x = 0.012f
            var y = 0.035f + line / 23f * 0.93f
            var step = 0
            while (step <= 42) {
                if (step == 0) streamPath.moveTo(x * width, y * height) else streamPath.lineTo(x * width, y * height)
                var vx = 0.042f + tiltX * 0.05f + packSin(phase + y * 5f) * 0.007f
                var vy = 0.012f + tiltY * 0.045f + packCos(phase * 0.8f + x * 4f) * 0.007f
                var j = 0
                while (j < 4) {
                    val dx = x - sourceX[j] / width
                    val dy = y - sourceY[j] / height
                    val g = packExp(-(dx * dx + dy * dy) / (sigma[j] * sigma[j]))
                    vx += (-dy * spin[j] * 0.24f + dx * 0.055f) * g
                    vy += (dx * spin[j] * 0.24f + dy * 0.055f) * g
                    j += 1
                }
                if (touchPower > 0.01f) {
                    val dx = x - touchX / width
                    val dy = y - touchY / height
                    val g = packExp(-(dx * dx + dy * dy) / 0.035f) * touchPower
                    vx -= dy * 0.34f * g
                    vy += dx * 0.34f * g
                }
                x += vx * 0.018f
                y += vy * 0.018f
                if (x < -0.06f || x > 1.06f || y < -0.06f || y > 1.06f) break
                step += 1
            }
            line += 1
        }
        if (glow > 0f) scope.drawPath(streamPath, accent.atAlpha(glowAlpha(glow, 0.10f)), style = glowStroke)
        scope.drawPath(streamPath, secondary.atAlpha(0.19f), style = mainStroke)

        counterFlowPath.reset()
        line = 0
        while (line < 17) {
            var x = 0.045f + line / 16f * 0.91f
            var y = 0.985f
            var step = 0
            while (step <= 38) {
                if (step == 0) counterFlowPath.moveTo(x * width, y * height) else counterFlowPath.lineTo(x * width, y * height)
                var vx = 0.026f - tiltX * 0.04f
                var vy = -0.026f + tiltY * 0.04f
                var j = 0
                while (j < 4) {
                    val dx = x - sourceX[j] / width
                    val dy = y - sourceY[j] / height
                    val g = packExp(-(dx * dx + dy * dy) / (sigma[j] * sigma[j]))
                    vx += (-dy * spin[j] * 0.18f + dx * 0.04f) * g
                    vy += (dx * spin[j] * 0.18f + dy * 0.04f) * g
                    j += 1
                }
                if (touchPower > 0.01f) {
                    val dx = x - touchX / width
                    val dy = y - touchY / height
                    val g = packExp(-(dx * dx + dy * dy) / 0.035f) * touchPower
                    vx -= dy * 0.25f * g
                    vy += dx * 0.25f * g
                }
                x += vx * 0.018f
                y += vy * 0.018f
                if (x < -0.06f || x > 1.06f || y < -0.06f || y > 1.06f) break
                step += 1
            }
            line += 1
        }
        scope.drawPath(counterFlowPath, accent.atAlpha(0.13f), style = fineStroke)

        if (touchPower > 0.025f) {
            touchPath.reset()
            val radius = min(width, height) * (0.045f + (1f - touchPower) * 0.13f)
            touchPath.addOval(Rect(touchX - radius * 1.3f, touchY - radius * 0.76f, touchX + radius * 1.3f, touchY + radius * 0.76f))
            touchPath.addOval(Rect(touchX - radius * 1.85f, touchY - radius * 1.05f, touchX + radius * 1.85f, touchY + radius * 1.05f))
            scope.drawPath(touchPath, secondary.atAlpha(0.16f * touchPower), style = fineStroke)
        }
    }
}

/** 03 — Глубинные ленты тумана с воздушным вихрем под касанием. */
internal class VolumetricMistEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private var width = 0f
    private var height = 0f
    private var k = 1f
    private var phase = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var touchPower = 0f

    private val layers = Array(4) { Path() }
    private val filaments = Path()
    private val vortexPath = Path()
    private var fineStroke = Stroke(width = 0.65f)
    private var mainStroke = Stroke(width = 0.9f)
    private var glowStroke = Stroke(width = 3f)

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        val nextK = width / DEMO_BASE_WIDTH
        if (nextK != k) {
            k = nextK
            fineStroke = Stroke(width = 0.65f * k)
            mainStroke = Stroke(width = 0.9f * k)
            glowStroke = Stroke(width = 3f * k)
        }
    }

    override fun update(motion: BackgroundMotion) {
        val frame = motion.frameFactor
        phase = (phase + 0.0045f * frame) % PACK_TAU
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        touchX = motion.touchX
        touchY = motion.touchY
        val target = if (motion.hasTouch) 1f else motion.impulse.coerceIn(0f, 1f)
        touchPower = max(target, touchPower * (1f - 0.06f * frame).coerceIn(0f, 1f))
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val soft = ArenaDesign.palette.accentContainer
        val glow = ArenaDesign.Glow.coerceIn(0f, 1f)
        scope.drawPackBase()

        var layer = 0
        while (layer < 4) {
            val path = layers[layer]
            path.reset()
            val baseY = height * (0.1f + layer * 0.16f) + tiltY * height * 0.035f
            val thickness = height * (0.20f + (layer % 2) * 0.035f)
            val localPhase = phase * (0.65f + layer * 0.13f) + layer * 1.42f + tiltX * 0.8f
            var i = 0
            while (i <= 56) {
                val u = i / 56f
                val x = -width * 0.04f + u * width * 1.08f
                val noise = packSin(u * 8.2f + localPhase) * 0.46f + packSin(u * 17.3f - localPhase * 0.62f + layer) * 0.28f + packCos(u * 3.7f + localPhase * 0.4f) * 0.22f
                val dx = (x - touchX) / (width * (0.22f + layer * 0.015f))
                val local = packExp(-dx * dx) * touchPower
                val y = baseY + noise * thickness * 0.46f + tiltX * (u - 0.5f) * height * 0.05f +
                    local * packSin(phase * 2.1f + u * 7f + layer) * height * 0.055f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                i += 1
            }
            i = 56
            while (i >= 0) {
                val u = i / 56f
                val x = -width * 0.04f + u * width * 1.08f
                val noise = packCos(u * 6.9f - localPhase * 0.75f + layer) * 0.35f + packSin(u * 14.2f + localPhase * 0.55f) * 0.23f
                val dx = (x - touchX) / (width * (0.24f + layer * 0.015f))
                val local = packExp(-dx * dx) * touchPower
                val y = baseY + thickness + noise * thickness * 0.42f + tiltX * (u - 0.5f) * height * 0.04f +
                    local * packCos(phase * 1.7f + u * 6f + layer) * height * 0.032f
                path.lineTo(x, y)
                i -= 1
            }
            path.close()
            val tint = if (layer % 2 == 0) secondary else accent
            scope.drawPath(path, tint.atAlpha(0.09f + layer * 0.018f))
            if (glow > 0f) scope.drawPath(path, tint.atAlpha(glowAlpha(glow, 0.055f)), style = glowStroke)
            layer += 1
        }

        filaments.reset()
        var strand = 0
        while (strand < 7) {
            var i = 0
            while (i <= 36) {
                val u = i / 36f
                val x = u * width
                val y = height * (0.34f + strand * 0.047f) + packSin(u * 7f + phase * 0.35f + strand) * height * 0.034f +
                    packSin(u * 15f - phase * 0.22f + strand * 1.7f) * height * 0.012f + tiltY * height * 0.04f
                if (i == 0) filaments.moveTo(x, y) else filaments.lineTo(x, y)
                i += 1
            }
            strand += 1
        }
        scope.drawPath(filaments, secondary.atAlpha(0.09f), style = fineStroke)

        if (touchPower > 0.025f) {
            vortexPath.reset()
            val radius = min(width, height) * (0.10f + (1f - touchPower) * 0.18f)
            var i = 0
            while (i <= 52) {
                val u = i / 52f
                val angle = u * PACK_TAU * 2.15f + phase * 0.4f
                val r = radius * (0.035f + u * 0.84f)
                val x = touchX + packCos(angle) * r * (1f + tiltX * 0.12f)
                val y = touchY + packSin(angle) * r * 0.58f
                if (i == 0) vortexPath.moveTo(x, y) else vortexPath.lineTo(x, y)
                i += 1
            }
            scope.drawPath(vortexPath, secondary.atAlpha(0.22f * touchPower), style = mainStroke)
            if (glow > 0f) scope.drawPath(vortexPath, accent.atAlpha(glowAlpha(glow, 0.1f)), style = glowStroke)
        }
    }
}

/** 04 — Полноэкранная распределённая топология с бегущими импульсами по рёбрам. */
internal class DistributedNetworkEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private companion object {
        const val COLS = 8
        const val ROWS = 12
        const val NODE_COUNT = COLS * ROWS
        const val MAX_EDGES = 230
    }

    private var width = 0f
    private var height = 0f
    private var k = 1f
    private var phase = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var touchPower = 0f

    private val nodeX = FloatArray(NODE_COUNT)
    private val nodeY = FloatArray(NODE_COUNT)
    private val nodeCharge = FloatArray(NODE_COUNT)
    private val edgeA = IntArray(MAX_EDGES)
    private val edgeB = IntArray(MAX_EDGES)
    private val edgePhase = FloatArray(MAX_EDGES)
    private var edgeCount = 0
    private val rearEdges = Path()
    private val edges = Path()
    private val packets = Path()
    private val nodeHalos = Path()
    private val nodeCores = Path()
    private val touchPath = Path()
    private var fineStroke = Stroke(width = 0.65f)
    private var mainStroke = Stroke(width = 0.9f)
    private var glowStroke = Stroke(width = 2.8f)

    init {
        var row = 0
        while (row < ROWS) {
            var col = 0
            while (col < COLS) {
                val index = row * COLS + col
                if (col < COLS - 1) addEdge(index, index + 1)
                if (row < ROWS - 1) addEdge(index, index + COLS)
                if (row < ROWS - 1 && col < COLS - 1 && (row + col) % 2 == 0) addEdge(index, index + COLS + 1)
                col += 1
            }
            row += 1
        }
    }

    private fun addEdge(a: Int, b: Int) {
        if (edgeCount >= MAX_EDGES) return
        edgeA[edgeCount] = a
        edgeB[edgeCount] = b
        edgePhase[edgeCount] = ((a * 13 + b * 7) % 37) / 37f
        edgeCount += 1
    }

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        val nextK = width / DEMO_BASE_WIDTH
        if (nextK != k) {
            k = nextK
            fineStroke = Stroke(width = 0.65f * k)
            mainStroke = Stroke(width = 0.9f * k)
            glowStroke = Stroke(width = 2.8f * k)
        }
    }

    override fun update(motion: BackgroundMotion) {
        val frame = motion.frameFactor
        phase = (phase + 0.012f * frame) % 1f
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        touchX = motion.touchX
        touchY = motion.touchY
        val target = if (motion.hasTouch) 1f else motion.impulse.coerceIn(0f, 1f)
        touchPower = max(target, touchPower * (1f - 0.085f * frame).coerceIn(0f, 1f))
        val radius = width * 0.22f
        val radius2 = radius * radius
        var row = 0
        while (row < ROWS) {
            var col = 0
            while (col < COLS) {
                val index = row * COLS + col
                val u = col / (COLS - 1f)
                val v = row / (ROWS - 1f)
                val nx = packClamp(u + packSin(row * 1.37f + col * 0.76f) * 0.012f, 0.005f, 0.995f)
                val ny = packClamp(v + packSin(col * 1.19f + row * 0.61f) * 0.009f, 0.005f, 0.995f)
                val x = nx * width + tiltX * (8f + v * 16f) * k + packSin(phase * PACK_TAU + index * 0.31f) * 1.6f * k
                val y = ny * height + tiltY * (11f + u * 13f) * k + packCos(phase * PACK_TAU * 0.72f + index * 0.27f) * 1.8f * k
                val dx = x - touchX
                val dy = y - touchY
                nodeX[index] = x
                nodeY[index] = y
                nodeCharge[index] = packExp(-(dx * dx + dy * dy) / radius2) * touchPower
                col += 1
            }
            row += 1
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val soft = ArenaDesign.palette.accentContainer
        val glow = ArenaDesign.Glow.coerceIn(0f, 1f)
        scope.drawPackBase()

        rearEdges.reset()
        edges.reset()
        var edge = 0
        while (edge < edgeCount) {
            val a = edgeA[edge]
            val b = edgeB[edge]
            val x0 = nodeX[a]
            val y0 = nodeY[a]
            val x1 = nodeX[b]
            val y1 = nodeY[b]
            val mx = (x0 + x1) * 0.5f
            val my = (y0 + y1) * 0.5f
            val bend = (if ((a + b) % 2 == 0) 2.2f else -2.2f) * k
            rearEdges.moveTo(x0 - tiltX * 4f * k, y0 + 7f * k + tiltY * 3f * k)
            rearEdges.lineTo(mx - tiltX * 4f * k + bend, my + 7f * k + tiltY * 3f * k)
            rearEdges.lineTo(x1 - tiltX * 4f * k, y1 + 7f * k + tiltY * 3f * k)
            edges.moveTo(x0, y0)
            edges.lineTo(mx + bend, my)
            edges.lineTo(x1, y1)
            edge += 1
        }
        scope.drawPath(rearEdges, soft.atAlpha(0.40f), style = fineStroke)
        if (glow > 0f) scope.drawPath(edges, accent.atAlpha(glowAlpha(glow, 0.07f)), style = glowStroke)
        scope.drawPath(edges, secondary.atAlpha(0.19f), style = fineStroke)

        packets.reset()
        edge = 0
        while (edge < edgeCount) {
            val a = edgeA[edge]
            val b = edgeB[edge]
            val pulse = (phase * 0.42f + edgePhase[edge]) % 1f
            val charge = max(nodeCharge[a], nodeCharge[b])
            val rhythmic = 0.5f + 0.5f * packSin((pulse + phase) * PACK_TAU)
            if (rhythmic > 0.72f || charge > 0.17f) {
                val x0 = nodeX[a]
                val y0 = nodeY[a]
                val x1 = nodeX[b]
                val y1 = nodeY[b]
                val u = pulse
                val bow = packSin(u * PACK_PI) * (if ((a + b) % 2 == 0) 2.2f else -2.2f) * k
                val px = x0 + (x1 - x0) * u + bow
                val py = y0 + (y1 - y0) * u - bow * 0.55f
                val radius = (1.15f + charge * 1.1f) * k
                packets.addOval(Rect(px - radius, py - radius, px + radius, py + radius))
            }
            edge += 1
        }
        scope.drawPath(packets, accent.atAlpha(0.78f))

        nodeHalos.reset()
        nodeCores.reset()
        var i = 0
        while (i < NODE_COUNT) {
            val halo = (2.8f + nodeCharge[i] * 3.5f) * k
            val core = (1.1f + nodeCharge[i] * 0.9f) * k
            nodeHalos.addOval(Rect(nodeX[i] - halo, nodeY[i] - halo, nodeX[i] + halo, nodeY[i] + halo))
            nodeCores.addOval(Rect(nodeX[i] - core, nodeY[i] - core, nodeX[i] + core, nodeY[i] + core))
            i += 1
        }
        scope.drawPath(nodeHalos, accent.atAlpha(0.095f))
        scope.drawPath(nodeCores, secondary.atAlpha(0.78f))

        if (touchPower > 0.025f) {
            touchPath.reset()
            val radius = width * (0.035f + (1f - touchPower) * 0.10f)
            touchPath.addOval(Rect(touchX - radius, touchY - radius * 0.62f, touchX + radius, touchY + radius * 0.62f))
            touchPath.addOval(Rect(touchX - radius * 1.55f, touchY - radius, touchX + radius * 1.55f, touchY + radius))
            scope.drawPath(touchPath, secondary.atAlpha(0.18f * touchPower), style = fineStroke)
        }
    }
}

/** 05 — Неглубокая водная поверхность: устойчивое волновое уравнение и рябь от касания. */
internal class RippleSurfaceEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private companion object {
        const val COLS = 34
        const val ROWS = 52
        const val COUNT = COLS * ROWS
    }

    private var width = 0f
    private var height = 0f
    private var k = 1f
    private var phase = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var touchPower = 0f
    private var accumulator = 0f

    private var previous = FloatArray(COUNT)
    private var current = FloatArray(COUNT)
    private var next = FloatArray(COUNT)
    private val wavePath = Path()
    private val underWavePath = Path()
    private val crestPath = Path()
    private val touchPath = Path()
    private var fineStroke = Stroke(width = 0.65f)
    private var mainStroke = Stroke(width = 0.9f)
    private var glowStroke = Stroke(width = 2.6f)

    init {
        var y = 0
        while (y < ROWS) {
            var x = 0
            while (x < COLS) {
                val i = y * COLS + x
                val seed = packSin(x * 0.24f + y * 0.18f) * packCos(y * 0.14f - x * 0.1f)
                current[i] = seed * 0.018f
                previous[i] = seed * 0.017f
                x += 1
            }
            y += 1
        }
    }

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        val nextK = width / DEMO_BASE_WIDTH
        if (nextK != k) {
            k = nextK
            fineStroke = Stroke(width = 0.65f * k)
            mainStroke = Stroke(width = 0.9f * k)
            glowStroke = Stroke(width = 2.6f * k)
        }
    }

    override fun update(motion: BackgroundMotion) {
        val frame = motion.frameFactor
        phase = (phase + 0.008f * frame) % PACK_TAU
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        touchX = motion.touchX
        touchY = motion.touchY
        val target = if (motion.hasTouch) 1f else motion.impulse.coerceIn(0f, 1f)
        touchPower = max(target, touchPower * (1f - 0.04f * frame).coerceIn(0f, 1f))
        accumulator = min(3f, accumulator + frame)
        var steps = accumulator.toInt().coerceAtMost(3)
        accumulator -= steps
        while (steps > 0 && width > 0f && height > 0f) {
            if (touchPower > 0.015f) {
                val tx = packClamp((touchX / width * (COLS - 1)).toInt().toFloat(), 1f, (COLS - 2).toFloat()).toInt()
                val ty = packClamp((touchY / height * (ROWS - 1)).toInt().toFloat(), 1f, (ROWS - 2).toFloat()).toInt()
                val i = ty * COLS + tx
                val injection = if (motion.hasTouch) 0.085f else 0.046f * touchPower
                current[i] += injection
                current[i - 1] += injection * 0.22f
                current[i + 1] += injection * 0.22f
                current[i - COLS] += injection * 0.22f
                current[i + COLS] += injection * 0.22f
            }
            var y = 1
            while (y < ROWS - 1) {
                val row = y * COLS
                var x = 1
                while (x < COLS - 1) {
                    val i = row + x
                    val value = current[i]
                    val laplace = current[i - 1] + current[i + 1] + current[i - COLS] + current[i + COLS] - 4f * value
                    val drift = tiltX * (current[i + 1] - current[i - 1]) * 0.018f + tiltY * (current[i + COLS] - current[i - COLS]) * 0.018f
                    next[i] = (2f * value - previous[i] + 0.18f * laplace + drift) * 0.995f
                    x += 1
                }
                y += 1
            }
            var x = 0
            while (x < COLS) {
                next[x] = 0f
                next[(ROWS - 1) * COLS + x] = 0f
                x += 1
            }
            y = 0
            while (y < ROWS) {
                next[y * COLS] = 0f
                next[y * COLS + COLS - 1] = 0f
                y += 1
            }
            val oldPrevious = previous
            previous = current
            current = next
            next = oldPrevious
            steps -= 1
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val soft = ArenaDesign.palette.accentContainer
        val glow = ArenaDesign.Glow.coerceIn(0f, 1f)
        scope.drawPackBase()
        scope.drawRect(soft.atAlpha(0.12f))

        wavePath.reset()
        var y = 2
        while (y < ROWS - 1) {
            var x = 0
            while (x < COLS) {
                val u = x / (COLS - 1f)
                val i = y * COLS + x
                val px = u * width
                val py = y / (ROWS - 1f) * height + current[i] * 34f * k + tiltX * (u - 0.5f) * 7f * k + tiltY * 3f * k
                if (x == 0) wavePath.moveTo(px, py) else wavePath.lineTo(px, py)
                x += 1
            }
            y += 3
        }
        if (glow > 0f) scope.drawPath(wavePath, accent.atAlpha(glowAlpha(glow, 0.08f)), style = glowStroke)
        scope.drawPath(wavePath, secondary.atAlpha(0.23f), style = mainStroke)

        underWavePath.reset()
        y = 1
        while (y < ROWS - 1) {
            var x = 0
            while (x < COLS) {
                val u = x / (COLS - 1f)
                val i = y * COLS + x
                val px = u * width
                val py = y / (ROWS - 1f) * height + current[i] * 24f * k + tiltX * (u - 0.5f) * 9f * k
                if (x == 0) underWavePath.moveTo(px, py) else underWavePath.lineTo(px, py)
                x += 1
            }
            y += 4
        }
        scope.drawPath(underWavePath, accent.atAlpha(0.12f), style = fineStroke)

        crestPath.reset()
        y = 2
        while (y < ROWS - 2) {
            var x = 2
            while (x < COLS - 2) {
                val i = y * COLS + x
                val value = current[i]
                val slope = kotlin.math.abs(current[i + 1] - current[i - 1])
                if (value > 0.045f && slope < 0.11f) {
                    val px = x / (COLS - 1f) * width
                    val py = y / (ROWS - 1f) * height + value * 34f * k
                    crestPath.moveTo(px - 1.4f * k, py - 0.8f * k)
                    crestPath.lineTo(px + 1.8f * k, py - 1.4f * k)
                }
                x += 2
            }
            y += 2
        }
        scope.drawPath(crestPath, secondary.atAlpha(0.28f), style = fineStroke)

        if (touchPower > 0.025f) {
            touchPath.reset()
            val radius = min(width, height) * (0.035f + (1f - touchPower) * 0.12f)
            touchPath.addOval(Rect(touchX - radius, touchY - radius * 0.7f, touchX + radius, touchY + radius * 0.7f))
            scope.drawPath(touchPath, accent.atAlpha(0.15f * touchPower), style = fineStroke)
        }
    }
}

/** 06 — Сборочная среда: ортогональные трассы и модульные узлы, возникающие по всему экрану. */
internal class BuildFieldEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private companion object {
        const val COLS = 5
        const val ROWS = 8
        const val COUNT = COLS * ROWS
    }

    private var width = 0f
    private var height = 0f
    private var k = 1f
    private var phase = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var touchPower = 0f

    private val moduleU = FloatArray(COUNT)
    private val moduleV = FloatArray(COUNT)
    private val moduleW = FloatArray(COUNT)
    private val moduleH = FloatArray(COUNT)
    private val modulePhase = FloatArray(COUNT)
    private val moduleX = FloatArray(COUNT)
    private val moduleY = FloatArray(COUNT)
    private val moduleEnergy = FloatArray(COUNT)
    private val railsPath = Path()
    private val modulesPath = Path()
    private val packetsPath = Path()
    private val touchPath = Path()
    private var fineStroke = Stroke(width = 0.65f)
    private var mainStroke = Stroke(width = 0.9f)
    private var glowStroke = Stroke(width = 2.6f)

    init {
        var row = 0
        while (row < ROWS) {
            var col = 0
            while (col < COLS) {
                val index = row * COLS + col
                val a = index + 1f
                val jx = packSin(a * 12.9898f) * 0.5f
                val jy = packCos((a + 17f) * 7.233f) * 0.5f
                moduleU[index] = packClamp((col + 0.5f + jx * 0.22f) / COLS, 0.025f, 0.975f)
                moduleV[index] = packClamp((row + 0.5f + jy * 0.18f) / ROWS, 0.02f, 0.98f)
                moduleW[index] = 0.035f + (packSin(a * 3.71f) * 0.5f + 0.5f) * 0.025f
                moduleH[index] = 0.011f + (packCos(a * 2.97f) * 0.5f + 0.5f) * 0.008f
                modulePhase[index] = (packSin(a * 5.13f) * 0.5f + 0.5f)
                col += 1
            }
            row += 1
        }
    }

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        val nextK = width / DEMO_BASE_WIDTH
        if (nextK != k) {
            k = nextK
            fineStroke = Stroke(width = 0.65f * k)
            mainStroke = Stroke(width = 0.9f * k)
            glowStroke = Stroke(width = 2.6f * k)
        }
    }

    override fun update(motion: BackgroundMotion) {
        val frame = motion.frameFactor
        phase = (phase + 0.007f * frame) % PACK_TAU
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        touchX = motion.touchX
        touchY = motion.touchY
        val target = if (motion.hasTouch) 1f else motion.impulse.coerceIn(0f, 1f)
        touchPower = max(target, touchPower * (1f - 0.07f * frame).coerceIn(0f, 1f))
        var i = 0
        while (i < COUNT) {
            val x = moduleU[i] * width + tiltX * (moduleV[i] - 0.5f) * 16f * k
            val y = moduleV[i] * height + tiltY * (moduleU[i] - 0.5f) * 22f * k
            moduleX[i] = x
            moduleY[i] = y
            val dx = (x - touchX) / width
            val dy = (y - touchY) / height
            moduleEnergy[i] = packExp(-(dx * dx + dy * dy) * 26f) * touchPower
            i += 1
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val border = ArenaDesign.Border
        val glow = ArenaDesign.Glow.coerceIn(0f, 1f)
        scope.drawPackBase()

        railsPath.reset()
        var row = 0
        while (row < ROWS) {
            var col = 0
            while (col < COLS) {
                val index = row * COLS + col
                val x = moduleX[index]
                val y = moduleY[index]
                val halfW = moduleW[index] * width * 0.58f
                val halfH = moduleH[index] * height * 0.6f
                if (col < COLS - 1) {
                    val nextIndex = index + 1
                    val nextX = moduleX[nextIndex]
                    val nextY = moduleY[nextIndex]
                    val startX = x + halfW
                    val endX = nextX - moduleW[nextIndex] * width * 0.58f
                    val elbow = (startX + endX) * 0.5f
                    railsPath.moveTo(startX, y)
                    railsPath.lineTo(elbow, y)
                    railsPath.lineTo(elbow, nextY)
                    railsPath.lineTo(endX, nextY)
                }
                if (row < ROWS - 1 && (row + col) % 2 == 0) {
                    val nextIndex = index + COLS
                    val nextY = moduleY[nextIndex]
                    val elbowY = (y + nextY) * 0.5f
                    val branchX = x + (moduleX[nextIndex] - x) * 0.32f
                    railsPath.moveTo(x, y + halfH)
                    railsPath.lineTo(x, elbowY)
                    railsPath.lineTo(branchX, elbowY)
                    railsPath.lineTo(branchX, nextY - moduleH[nextIndex] * height * 0.6f)
                    railsPath.lineTo(moduleX[nextIndex], nextY - moduleH[nextIndex] * height * 0.6f)
                }
                col += 1
            }
            row += 1
        }
        scope.drawPath(railsPath, border.atAlpha(0.46f), style = fineStroke)

        modulesPath.reset()
        var i = 0
        while (i < COUNT) {
            val oscillation = 0.55f + 0.35f * packSin(phase + modulePhase[i] * PACK_TAU)
            val build = packClamp(oscillation + moduleEnergy[i] * 0.38f, 0.18f, 1f)
            val halfW = moduleW[i] * width * build
            val halfH = moduleH[i] * height * build
            val cornerX = min(halfW * 0.36f, 7f * k)
            val cornerY = min(halfH * 0.45f, 5f * k)
            val left = moduleX[i] - halfW
            val right = moduleX[i] + halfW
            val top = moduleY[i] - halfH
            val bottom = moduleY[i] + halfH
            modulesPath.moveTo(left, top + cornerY); modulesPath.lineTo(left, top); modulesPath.lineTo(left + cornerX, top)
            modulesPath.moveTo(right - cornerX, top); modulesPath.lineTo(right, top); modulesPath.lineTo(right, top + cornerY)
            modulesPath.moveTo(left, bottom - cornerY); modulesPath.lineTo(left, bottom); modulesPath.lineTo(left + cornerX, bottom)
            modulesPath.moveTo(right - cornerX, bottom); modulesPath.lineTo(right, bottom); modulesPath.lineTo(right, bottom - cornerY)
            val progress = ((phase * 0.12f + modulePhase[i]) % 1f) * halfW * 1.4f
            modulesPath.moveTo(moduleX[i] - halfW * 0.65f, moduleY[i])
            modulesPath.lineTo(moduleX[i] - halfW * 0.65f + progress, moduleY[i])
            i += 1
        }
        if (glow > 0f) scope.drawPath(modulesPath, accent.atAlpha(glowAlpha(glow, 0.085f)), style = glowStroke)
        scope.drawPath(modulesPath, secondary.atAlpha(0.3f), style = mainStroke)

        packetsPath.reset()
        i = 0
        while (i < COUNT) {
            val phaseAtNode = (phase * 0.17f + modulePhase[i]) % 1f
            val radius = (1.1f + moduleEnergy[i] * 1.7f) * k
            val x = moduleX[i] + (phaseAtNode - 0.5f) * moduleW[i] * width * 1.2f
            val y = moduleY[i]
            packetsPath.addOval(Rect(x - radius, y - radius, x + radius, y + radius))
            i += 1
        }
        scope.drawPath(packetsPath, accent.atAlpha(0.78f))

        if (touchPower > 0.025f) {
            touchPath.reset()
            val radius = min(width, height) * (0.035f + (1f - touchPower) * 0.12f)
            touchPath.addRect(Rect(touchX - radius * 1.25f, touchY - radius * 0.72f, touchX + radius * 1.25f, touchY + radius * 0.72f))
            touchPath.addRect(Rect(touchX - radius * 1.72f, touchY - radius, touchX + radius * 1.72f, touchY + radius))
            scope.drawPath(touchPath, accent.atAlpha(0.18f * touchPower), style = fineStroke)
        }
    }
}

/** 07 — Жидкая ртуть: органическая поверхность с натяжением, бликами и расходящимися кольцами. */
internal class MercuryMembraneEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private var width = 0f
    private var height = 0f
    private var k = 1f
    private var phase = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var touchPower = 0f

    private val rearPool = Path()
    private val mainPool = Path()
    private val contours = Path()
    private val highlight = Path()
    private val touchPath = Path()
    private var fineStroke = Stroke(width = 0.7f)
    private var mainStroke = Stroke(width = 1f)
    private var glowStroke = Stroke(width = 3.2f)

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        val nextK = width / DEMO_BASE_WIDTH
        if (nextK != k) {
            k = nextK
            fineStroke = Stroke(width = 0.7f * k)
            mainStroke = Stroke(width = 1f * k)
            glowStroke = Stroke(width = 3.2f * k)
        }
    }

    override fun update(motion: BackgroundMotion) {
        val frame = motion.frameFactor
        phase = (phase + 0.005f * frame) % PACK_TAU
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        touchX = motion.touchX
        touchY = motion.touchY
        val target = if (motion.hasTouch) 1f else motion.impulse.coerceIn(0f, 1f)
        touchPower = max(target, touchPower * (1f - 0.055f * frame).coerceIn(0f, 1f))
    }

    private fun appendBlob(path: Path, cx: Float, cy: Float, rx: Float, ry: Float, seed: Float, scale: Float, steps: Int) {
        val touchAngle = atan2(((touchY - cy) / max(ry, 1f)).toDouble(), ((touchX - cx) / max(rx, 1f)).toDouble()).toFloat()
        var i = 0
        while (i <= steps) {
            val angle = i / steps.toFloat() * PACK_TAU
            val delta = angle - touchAngle
            val wrapped = atan2(packSin(delta).toDouble(), packCos(delta).toDouble()).toFloat()
            val harmonic = 1f + 0.075f * packSin(angle * 3f + seed + phase * 0.32f) +
                0.038f * packCos(angle * 5f - seed * 0.7f - phase * 0.22f) +
                0.02f * packSin(angle * 7f + phase * 0.18f + seed * 2f)
            val bulge = touchPower * packExp(-(wrapped * wrapped) / 0.24f) * 0.16f
            val ripple = touchPower * 0.025f * packSin(wrapped * 9f - phase * 1.7f) * packExp(-kotlin.math.abs(wrapped) * 1.2f)
            val radius = (harmonic + bulge + ripple) * scale
            val x = cx + packCos(angle) * rx * radius
            val y = cy + packSin(angle) * ry * radius + packSin(angle * 2f + phase * 0.25f + seed) * height * 0.007f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            i += 1
        }
        path.close()
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val soft = ArenaDesign.palette.accentContainer
        val glow = ArenaDesign.Glow.coerceIn(0f, 1f)
        scope.drawPackBase()

        val rearX = width * (0.52f + tiltX * 0.035f)
        val rearY = height * (0.34f + tiltY * 0.04f + packSin(phase * 0.25f) * 0.01f)
        rearPool.reset()
        appendBlob(rearPool, rearX, rearY, width * 0.43f, height * 0.18f, 0.7f, 1f, 88)
        scope.drawPath(rearPool, soft.atAlpha(0.34f))

        val cx = width * (0.49f + tiltX * 0.05f + packSin(phase * 0.2f) * 0.012f)
        val cy = height * (0.53f + tiltY * 0.06f)
        mainPool.reset()
        appendBlob(mainPool, cx, cy, width * 0.39f, height * 0.28f, 2.1f, 1f, 104)
        if (glow > 0f) scope.drawPath(mainPool, accent.atAlpha(glowAlpha(glow, 0.08f)), style = glowStroke)
        scope.drawPath(mainPool, secondary.atAlpha(0.20f))

        contours.reset()
        var ring = 0
        while (ring < 4) {
            appendBlob(contours, cx, cy, width * (0.12f + ring * 0.058f), height * (0.075f + ring * 0.04f), 2.2f + ring * 0.41f, 1f, 72)
            ring += 1
        }
        scope.drawPath(contours, accent.atAlpha(0.18f), style = fineStroke)

        highlight.reset()
        var i = 0
        while (i <= 36) {
            val u = i / 36f
            val x = cx - width * 0.26f + u * width * 0.52f
            val y = cy - height * (0.18f + 0.03f * packSin(u * PACK_PI) + 0.012f * packSin(u * 10f + phase * 0.4f)) + tiltY * 3f * k
            if (i == 0) highlight.moveTo(x, y) else highlight.lineTo(x, y)
            i += 1
        }
        scope.drawPath(highlight, secondary.atAlpha(0.30f), style = mainStroke)

        if (touchPower > 0.025f) {
            touchPath.reset()
            val radius = min(width, height) * (0.03f + (1f - touchPower) * 0.14f)
            var i = 0
            while (i < 4) {
                val rx = radius * (1f + i * 0.42f)
                val ry = radius * (0.58f + i * 0.22f)
                touchPath.addOval(Rect(touchX - rx, touchY - ry, touchX + rx, touchY + ry))
                i += 1
            }
            scope.drawPath(touchPath, secondary.atAlpha(0.18f * touchPower), style = fineStroke)
        }
    }
}

/** 08 — Топографические изолинии, формируемые полем высот и локальным холмом. */
internal class TopographicContourEngine(private val motion: BackgroundMotion) : BackgroundEngine {
    private companion object {
        const val COLS = 20
        const val ROWS = 36
        const val COUNT = COLS * ROWS
        const val LEVEL_COUNT = 8
    }

    private var width = 0f
    private var height = 0f
    private var k = 1f
    private var phase = 0f
    private var tiltX = 0f
    private var tiltY = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var touchPower = 0f

    private val field = FloatArray(COUNT)
    private val levels = floatArrayOf(-0.52f, -0.36f, -0.20f, -0.04f, 0.12f, 0.28f, 0.44f, 0.60f)
    private val contourPaths = Array(LEVEL_COUNT) { Path() }
    private val touchPath = Path()
    private var fineStroke = Stroke(width = 0.7f)
    private var mainStroke = Stroke(width = 1f)
    private var glowStroke = Stroke(width = 2.6f)

    override fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        this.width = width
        this.height = height
        val nextK = width / DEMO_BASE_WIDTH
        if (nextK != k) {
            k = nextK
            fineStroke = Stroke(width = 0.7f * k)
            mainStroke = Stroke(width = 1f * k)
            glowStroke = Stroke(width = 2.6f * k)
        }
    }

    override fun update(motion: BackgroundMotion) {
        val frame = motion.frameFactor
        phase = (phase + 0.004f * frame) % PACK_TAU
        tiltX = motion.tiltX
        tiltY = motion.tiltY
        touchX = motion.touchX
        touchY = motion.touchY
        val target = if (motion.hasTouch) 1f else motion.impulse.coerceIn(0f, 1f)
        touchPower = max(target, touchPower * (1f - 0.07f * frame).coerceIn(0f, 1f))
        var gy = 0
        while (gy < ROWS) {
            val sy = gy / (ROWS - 1f)
            var gx = 0
            while (gx < COLS) {
                val sx = gx / (COLS - 1f)
                val x = sx - 0.5f + tiltX * 0.13f
                val y = sy - 0.5f + tiltY * 0.13f
                var h = packSin(x * 8.2f + phase * 0.55f) * 0.23f +
                    packCos(y * 7.1f - phase * 0.48f) * 0.21f +
                    packSin((x + y) * 5.6f + phase * 0.4f) * 0.18f +
                    packCos((x - y) * 4.4f - phase * 0.32f) * 0.14f +
                    packSin(x * 3.1f + phase * 0.2f) * packCos(y * 3.6f - phase * 0.24f) * 0.16f
                if (touchPower > 0.002f) {
                    val dx = (sx * width - touchX) / width
                    val dy = (sy * height - touchY) / height
                    val d2 = dx * dx + dy * dy
                    val d = packSqrt(d2)
                    h += packExp(-d2 * 24f) * touchPower * 0.78f
                    h += packSin(d * 58f - phase * 2f) * packExp(-d * 8f) * touchPower * 0.09f
                }
                field[gy * COLS + gx] = h
                gx += 1
            }
            gy += 1
        }
    }

    override fun draw(scope: DrawScope) {
        if (width <= 0f || height <= 0f) return
        val accent = ArenaDesign.Accent
        val secondary = ArenaDesign.AccentSecondary
        val glow = ArenaDesign.Glow.coerceIn(0f, 1f)
        scope.drawPackBase()
        val cellW = width / (COLS - 1f)
        val cellH = height / (ROWS - 1f)

        var levelIndex = 0
        while (levelIndex < LEVEL_COUNT) {
            val level = levels[levelIndex]
            val path = contourPaths[levelIndex]
            path.reset()
            var gy = 0
            while (gy < ROWS - 1) {
                val y0 = gy * cellH
                val y1 = y0 + cellH
                var gx = 0
                while (gx < COLS - 1) {
                    val x0 = gx * cellW
                    val x1 = x0 + cellW
                    val h00 = field[gy * COLS + gx]
                    val h10 = field[gy * COLS + gx + 1]
                    val h01 = field[(gy + 1) * COLS + gx]
                    val h11 = field[(gy + 1) * COLS + gx + 1]
                    var count = 0
                    var ax = 0f; var ay = 0f
                    var bx = 0f; var by = 0f
                    var cx = 0f; var cy = 0f
                    var dx = 0f; var dy = 0f
                    if ((h00 < level) != (h10 < level)) {
                        val t = (level - h00) / (h10 - h00)
                        val px = x0 + cellW * t
                        if (count == 0) { ax = px; ay = y0 } else if (count == 1) { bx = px; by = y0 } else if (count == 2) { cx = px; cy = y0 } else { dx = px; dy = y0 }
                        count += 1
                    }
                    if ((h10 < level) != (h11 < level)) {
                        val t = (level - h10) / (h11 - h10)
                        val py = y0 + cellH * t
                        if (count == 0) { ax = x1; ay = py } else if (count == 1) { bx = x1; by = py } else if (count == 2) { cx = x1; cy = py } else { dx = x1; dy = py }
                        count += 1
                    }
                    if ((h11 < level) != (h01 < level)) {
                        val t = (level - h11) / (h01 - h11)
                        val px = x1 - cellW * t
                        if (count == 0) { ax = px; ay = y1 } else if (count == 1) { bx = px; by = y1 } else if (count == 2) { cx = px; cy = y1 } else { dx = px; dy = y1 }
                        count += 1
                    }
                    if ((h01 < level) != (h00 < level)) {
                        val t = (level - h01) / (h00 - h01)
                        val py = y1 - cellH * t
                        if (count == 0) { ax = x0; ay = py } else if (count == 1) { bx = x0; by = py } else if (count == 2) { cx = x0; cy = py } else { dx = x0; dy = py }
                        count += 1
                    }
                    if (count == 2) {
                        path.moveTo(ax, ay)
                        path.lineTo(bx, by)
                    } else if (count == 4) {
                        val centerAbove = (h00 + h10 + h01 + h11) * 0.25f >= level
                        if (centerAbove) {
                            path.moveTo(ax, ay); path.lineTo(bx, by)
                            path.moveTo(cx, cy); path.lineTo(dx, dy)
                        } else {
                            path.moveTo(ax, ay); path.lineTo(dx, dy)
                            path.moveTo(bx, by); path.lineTo(cx, cy)
                        }
                    }
                    gx += 1
                }
                gy += 1
            }
            val major = levelIndex == 1 || levelIndex == 4 || levelIndex == 7
            if (major && glow > 0f) scope.drawPath(path, accent.atAlpha(glowAlpha(glow, 0.075f)), style = glowStroke)
            scope.drawPath(path, if (major) secondary.atAlpha(0.31f) else accent.atAlpha(0.17f), style = if (major) mainStroke else fineStroke)
            levelIndex += 1
        }

        if (touchPower > 0.025f) {
            touchPath.reset()
            val radius = min(width, height) * (0.045f + (1f - touchPower) * 0.16f)
            touchPath.addOval(Rect(touchX - radius, touchY - radius * 0.68f, touchX + radius, touchY + radius * 0.68f))
            touchPath.addOval(Rect(touchX - radius * 1.42f, touchY - radius, touchX + radius * 1.42f, touchY + radius))
            scope.drawPath(touchPath, secondary.atAlpha(0.18f * touchPower), style = fineStroke)
        }
    }
}

/** Статичные мини-превью для меню настроек; размеры берутся только из DrawScope. */
private fun DrawScope.drawPackPreviewBase() {
    drawRect(ArenaDesign.Surface)
    drawRect(ArenaDesign.palette.accentContainer.atAlpha(0.18f))
}

internal fun DrawScope.drawPreviewAurora(glow: Float) {
    val w = size.width
    val h = size.height
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val g = (glow + ArenaDesign.Glow).coerceIn(0f, 1f)
    drawPackPreviewBase()
    val path = Path()
    var layer = 0
    while (layer < 3) {
        val y = h * (0.30f + layer * 0.09f)
        val amp = h * (0.13f + layer * 0.02f)
        path.moveTo(0f, y)
        path.lineTo(w * 0.23f, y - amp * 0.32f)
        path.lineTo(w * 0.47f, y + amp * 0.32f)
        path.lineTo(w * 0.72f, y - amp * 0.22f)
        path.lineTo(w, y + amp * 0.18f)
        path.lineTo(w, y + amp * 0.88f)
        path.lineTo(w * 0.68f, y + amp * 0.56f)
        path.lineTo(w * 0.34f, y + amp * 0.92f)
        path.lineTo(0f, y + amp * 0.62f)
        path.close()
        drawPath(path, if (layer == 1) secondary.atAlpha(0.17f) else accent.atAlpha(0.14f))
        path.reset()
        layer += 1
    }
    thumbGlow(w * 0.55f, h * 0.45f, w * 0.34f, accent, 0.16f + g * 0.12f)
}

internal fun DrawScope.drawPreviewGaussianVortex(glow: Float) {
    val w = size.width
    val h = size.height
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val soft = ArenaDesign.palette.accentContainer
    val g = (glow + ArenaDesign.Glow).coerceIn(0f, 1f)
    drawPackPreviewBase()
    val halos = Path()
    halos.addOval(Rect(w * 0.04f, h * 0.12f, w * 0.48f, h * 0.82f))
    halos.addOval(Rect(w * 0.42f, h * 0.05f, w * 0.94f, h * 0.75f))
    drawPath(halos, soft.atAlpha(0.26f))
    val flow = Path()
    flow.moveTo(0f, h * 0.25f); flow.lineTo(w * 0.32f, h * 0.18f); flow.lineTo(w * 0.55f, h * 0.50f); flow.lineTo(w, h * 0.32f)
    flow.moveTo(0f, h * 0.72f); flow.lineTo(w * 0.28f, h * 0.52f); flow.lineTo(w * 0.73f, h * 0.78f); flow.lineTo(w, h * 0.58f)
    drawPath(flow, secondary.atAlpha(0.58f), style = Stroke(width = (min(w, h) * 0.035f).coerceAtLeast(0.6f)))
    thumbGlow(w * 0.48f, h * 0.48f, w * 0.30f, accent, 0.18f + g * 0.12f)
}

internal fun DrawScope.drawPreviewVolumetricMist(glow: Float) {
    val w = size.width
    val h = size.height
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val g = (glow + ArenaDesign.Glow).coerceIn(0f, 1f)
    drawPackPreviewBase()
    val path = Path()
    var layer = 0
    while (layer < 4) {
        val y = h * (0.18f + layer * 0.15f)
        path.moveTo(0f, y)
        path.lineTo(w * 0.25f, y - h * 0.08f)
        path.lineTo(w * 0.55f, y + h * 0.05f)
        path.lineTo(w * 0.78f, y - h * 0.04f)
        path.lineTo(w, y + h * 0.035f)
        path.lineTo(w, y + h * 0.21f)
        path.lineTo(w * 0.65f, y + h * 0.15f)
        path.lineTo(w * 0.32f, y + h * 0.22f)
        path.lineTo(0f, y + h * 0.14f)
        path.close()
        drawPath(path, if (layer % 2 == 0) secondary.atAlpha(0.13f) else accent.atAlpha(0.11f))
        path.reset()
        layer += 1
    }
    thumbGlow(w * 0.5f, h * 0.55f, w * 0.36f, secondary, 0.14f + g * 0.1f)
}

internal fun DrawScope.drawPreviewDistributedNetwork(glow: Float) {
    val w = size.width
    val h = size.height
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val g = (glow + ArenaDesign.Glow).coerceIn(0f, 1f)
    drawPackPreviewBase()
    val links = Path()
    val nodePath = Path()
    var row = 0
    while (row < 2) {
        var col = 0
        while (col < 3) {
            val x = w * (0.10f + col * 0.40f)
            val y = h * (0.20f + row * 0.58f)
            if (col < 2) {
                links.moveTo(x, y)
                links.lineTo(x + w * 0.40f, y + h * 0.04f)
            }
            if (row < 1) {
                links.moveTo(x, y)
                links.lineTo(x + w * 0.03f, y + h * 0.58f)
            }
            val r = (min(w, h) * (0.075f + g * 0.025f)).coerceAtLeast(1f)
            nodePath.addOval(Rect(x - r, y - r, x + r, y + r))
            col += 1
        }
        row += 1
    }
    drawPath(links, accent.atAlpha(0.48f), style = Stroke(width = (min(w, h) * 0.03f).coerceAtLeast(0.55f)))
    drawPath(nodePath, secondary.atAlpha(0.82f))
    thumbGlow(w * 0.48f, h * 0.49f, w * 0.24f, accent, 0.16f + g * 0.1f)
}

internal fun DrawScope.drawPreviewRippleSurface(glow: Float) {
    val w = size.width
    val h = size.height
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val g = (glow + ArenaDesign.Glow).coerceIn(0f, 1f)
    drawPackPreviewBase()
    val waves = Path()
    var row = 0
    while (row < 5) {
        val y = h * (0.18f + row * 0.16f)
        waves.moveTo(0f, y)
        waves.lineTo(w * 0.2f, y + h * 0.035f)
        waves.lineTo(w * 0.42f, y - h * 0.035f)
        waves.lineTo(w * 0.68f, y + h * 0.035f)
        waves.lineTo(w, y - h * 0.015f)
        row += 1
    }
    drawPath(waves, secondary.atAlpha(0.55f), style = Stroke(width = (min(w, h) * 0.03f).coerceAtLeast(0.55f)))
    thumbGlow(w * 0.48f, h * 0.55f, w * 0.28f, accent, 0.14f + g * 0.12f)
}

internal fun DrawScope.drawPreviewBuildField(glow: Float) {
    val w = size.width
    val h = size.height
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val border = ArenaDesign.Border
    val g = (glow + ArenaDesign.Glow).coerceIn(0f, 1f)
    drawPackPreviewBase()
    val rails = Path()
    val modules = Path()
    var i = 0
    while (i < 6) {
        val x = w * (0.11f + (i % 3) * 0.38f)
        val y = h * (0.16f + (i / 3) * 0.56f)
        val rw = w * 0.10f
        val rh = h * 0.12f
        rails.moveTo(x, y + rh)
        rails.lineTo(x + w * 0.18f, y + rh)
        rails.lineTo(x + w * 0.18f, y + h * 0.30f)
        modules.moveTo(x, y); modules.lineTo(x + rw, y); modules.lineTo(x + rw, y + rh); modules.lineTo(x, y + rh); modules.close()
        i += 1
    }
    drawPath(rails, border.atAlpha(0.55f), style = Stroke(width = (min(w, h) * 0.028f).coerceAtLeast(0.5f)))
    drawPath(modules, secondary.atAlpha(0.72f), style = Stroke(width = (min(w, h) * 0.035f).coerceAtLeast(0.6f)))
    thumbGlow(w * 0.68f, h * 0.52f, w * 0.22f, accent, 0.16f + g * 0.1f)
}

internal fun DrawScope.drawPreviewMercuryMembrane(glow: Float) {
    val w = size.width
    val h = size.height
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val g = (glow + ArenaDesign.Glow).coerceIn(0f, 1f)
    drawPackPreviewBase()
    val pool = Path()
    pool.addOval(Rect(w * 0.18f, h * 0.12f, w * 0.82f, h * 0.88f))
    drawPath(pool, ArenaDesign.palette.accentContainer.atAlpha(0.65f))
    val rings = Path()
    rings.addOval(Rect(w * 0.28f, h * 0.25f, w * 0.72f, h * 0.75f))
    rings.addOval(Rect(w * 0.36f, h * 0.33f, w * 0.64f, h * 0.67f))
    rings.addOval(Rect(w * 0.43f, h * 0.39f, w * 0.57f, h * 0.61f))
    drawPath(rings, secondary.atAlpha(0.62f), style = Stroke(width = (min(w, h) * 0.03f).coerceAtLeast(0.55f)))
    thumbGlow(w * 0.44f, h * 0.36f, w * 0.24f, accent, 0.15f + g * 0.12f)
}

internal fun DrawScope.drawPreviewTopographicContour(glow: Float) {
    val w = size.width
    val h = size.height
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val g = (glow + ArenaDesign.Glow).coerceIn(0f, 1f)
    drawPackPreviewBase()
    val contours = Path()
    var ring = 0
    while (ring < 5) {
        val rx = w * (0.13f + ring * 0.075f)
        val ry = h * (0.18f + ring * 0.12f)
        contours.addOval(Rect(w * 0.5f - rx, h * 0.5f - ry, w * 0.5f + rx, h * 0.5f + ry))
        ring += 1
    }
    drawPath(contours, if (g > 0f) secondary.atAlpha(0.68f) else accent.atAlpha(0.56f), style = Stroke(width = (min(w, h) * 0.028f).coerceAtLeast(0.5f)))
    thumbGlow(w * 0.5f, h * 0.5f, w * 0.20f, accent, 0.12f + g * 0.12f)
}
