package com.genimport.parser.ui.backgrounds

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.genimport.parser.core.settings.BackgroundStyle
import com.genimport.parser.ui.theme.ArenaDesign
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Два финальных фона v2.1 — «Модульное поле» и «Сеть» — и общий диспетчер
 * мини-превью для лотка настроек.
 *
 * Оба движка перенесены из лаборатории без изменения геометрии и физики:
 * кадр без аллокаций, координаты лежат в предвыделенных `FloatArray`,
 * пути переиспользуются через `reset()`. Приватные хелперы пака
 * (`packSin`, `packClamp`, `PACK_TAU`) тоже переехали сюда: иначе на них
 * ссылались бы удалённые файлы лаборатории.
 */

/* ==========================================================================
   Общие хелперы двух финальных движков
   --------------------------------------------------------------------------
   Раньше жили в `EnginesLabPack2.kt` как приватные помощники восьми движков.
   После чистки коллекции до четырёх фонов нужны только двум, поэтому
   объявлены здесь рядом с ними.
   ========================================================================== */

private const val PACK_PI = 3.1415927f
private const val PACK_TAU = 6.2831855f

private fun packSin(value: Float): Float = sin(value.toDouble()).toFloat()
private fun packCos(value: Float): Float = cos(value.toDouble()).toFloat()
private fun packExp(value: Float): Float = exp(value.toDouble()).toFloat()
private fun packClamp(value: Float, low: Float, high: Float): Float = max(low, min(high, value))
private fun packAlpha(value: Float): Float = packClamp(value, 0f, 1f)

/**
 * Подложка кадра для двух «инженерных» фонов — «Модульного поля» и «Сети».
 *
 * Здесь НЕЛЬЗЯ заливать весь экран. Раньше стояло два сплошных `drawRect`:
 * [ArenaDesign.Surface] во весь кадр и сверху `accentContainer` на 16 %.
 * Поверхность светлее фона (0xFF131822 против 0xFF0B0E14), да ещё и акцент
 * добавлял свою долю — в сумме полотно выходило почти вдвое светлее, чем
 * у «Созвездий» и «Потока», которые подложку не рисуют вовсе. Отсюда
 * ощущение «растянутого на весь экран слоя» на этих двух фонах и только
 * на них.
 *
 * Вместо сплошной заливки — одно мягкое акцентное пятно по центру: даёт
 * глубину, но не поднимает яркость краёв, поэтому фон читается как тёмный,
 * ровно как у остальных двух шаблонов.
 */
private fun DrawScope.drawPackBase() {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return
    val cx = w * 0.5f
    val cy = h * 0.42f
    val radius = max(w, h) * 0.62f
    /*
     * В миниатюре 36×24.dp пятно радиусом 0.62·max(w,h) накрывает почти всё
     * полотно и превращается в ровную заливку. Поэтому в мелком канвасе
     * альфу приглушаем: иначе превью будет светлее, чем живой фон, и снова
     * даст расхождение, которое эта правка и убирает.
     */
    val alpha = if (min(w, h) < 60f) 0.045f else 0.10f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                ArenaDesign.palette.accentContainer.atAlpha(alpha),
                ArenaDesign.palette.accentContainer.atAlpha(0f)
            ),
            center = Offset(cx, cy),
            radius = radius
        ),
        radius = radius,
        center = Offset(cx, cy)
    )
}

/** Альфа неонового слоя от силы свечения темы. */
private fun glowAlpha(glow: Float, base: Float): Float = packAlpha(base * glow.coerceAtLeast(0f))

/* ==========================================================================
   DISTRIBUTED_NETWORK — «Сеть»: топология с бегущими импульсами по рёбрам
   --------------------------------------------------------------------------
   Узлы 8 × 12 узла накрывают экран; рёбра соединяют соседей по решётке с
   небольшим случайным смещением начальной фазы. По рёбрам бегут импульсы,
   узлы дышат зарядом от наклона телефона, касание поджигает ближайшие связи.
   ========================================================================== */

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

/* ==========================================================================
   BUILD_FIELD — «Модульное поле»: ортогональные трассы и модульные узлы
   --------------------------------------------------------------------------
   Модули 5 × 8 встают по сетке; между ними тянутся ортогональные трассы,
   по которым бегут заготовки. Наклон сдвигает поле, касание «включает»
   сборку вокруг пальца — ближайшие модули вспыхивают и обрастают связями.
   ========================================================================== */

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

internal fun DrawScope.drawPreviewDistributedNetwork(glow: Float) {
    val w = size.width
    val h = size.height
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val g = (glow + ArenaDesign.Glow).coerceIn(0f, 1f)
    drawPackBase()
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

internal fun DrawScope.drawPreviewBuildField(glow: Float) {
    val w = size.width
    val h = size.height
    val accent = ArenaDesign.Accent
    val secondary = ArenaDesign.AccentSecondary
    val border = ArenaDesign.Border
    val g = (glow + ArenaDesign.Glow).coerceIn(0f, 1f)
    drawPackBase()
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

        BackgroundStyle.FLOW -> {
            // Поток: три синус-линии и частицы на них.
            for (line in 0 until 3) {
                val base = (0.34f + line * 0.18f) * h
                val path = Path()
                var x = 0f
                var first = true
                while (x <= w) {
                    val y = base +
                        packSin(x / w * 6.2f + line * 1.9f) * h * 0.14f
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

        BackgroundStyle.DISTRIBUTED_NETWORK -> drawPreviewDistributedNetwork(glow)

        BackgroundStyle.BUILD_FIELD -> drawPreviewBuildField(glow)
    }
    // Неоновая тема: лёгкая подсветка краёв миниатюры, как у карточек.
    if (glow > 0f) {
        drawRect(
            color = accent.atAlpha(0.06f * glow)
        )
    }
}
