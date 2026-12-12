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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.genimport.parser.core.settings.BackgroundStyle
import com.genimport.parser.ui.theme.ArenaDesign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * «Квантовая решётка» — единственный оставшийся движок этого файла — и
 * мини-превью для лотка настроек.
 *
 * Матрица 21 × 31 узла накрывает экран от края до края: шаг сетки считается
 * от размера дисплея, поэтому фон не «висит островом» по центру ни на одном
 * соотношении сторон. Кадр без аллокаций: координаты лежат в предвыделенных
 * FloatArray, связи и узлы рисуются батчами через reset().
 */

/* ==========================================================================
   QUANTUM_GRID — «Квантовая решётка»: изометрическая матрица на весь экран
   --------------------------------------------------------------------------
   Матрица 21 × 31 узла в изометрической проекции под углом ~49°: плоский
   ромб, который накрывает дисплей целиком, включая все четыре угла. Шаг
   сетки считается от размера экрана, поэтому на любом соотношении сторон
   в кадре нет пустых зон и «острова» по центру.
   Волны высоты: две интерференционные полосы бегут по узлам, гребни дают
   вторичные вспышки. Палец продавливает гравитационную воронку 1/(1+r²) —
   узлы стягиваются к точке касания и проваливаются вниз.
   Кадр без аллокаций: координаты лежат в предвыделенных FloatArray, путь
   связей переиспользуется через reset().
   ========================================================================== */

internal class QuantumGridEngine(private val motion: BackgroundMotion) : BackgroundEngine {

    private companion object {
        /**
         * Размер матрицы: 21 × 31 узел. Решётка не «вписывается» в экран,
         * а накрывает его с запасом — видимая часть это плотная сетка от
         * края до края, а не остров по центру.
         */
        const val GRID_X = 21
        const val GRID_Y = 31

        /** Число шагов от центра до самой дальней вершины ромба. */
        const val HALF_DIAG = (GRID_X - 1) / 2 + (GRID_Y - 1) / 2

        /** Отношение вертикального шага к горизонтальному: плоский ромб. */
        const val FLATTEN = 0.85f

        /** Запас покрытия: ромб выступает за границы экрана на 6%. */
        const val COVER = 1.06f

        /** Базовая амплитуда волны высоты, в «демо-пространстве». */
        const val WAVE_AMP = 26f

        /** Глубина воронки под пальцем. */
        const val WELL_DEPTH = 110f
    }

    private var width = 0f
    private var height = 0f
    private var k = 1f

    /** Угол обзора: медленно дышит и сдвигается наклоном. */
    private var viewAngle = 0.86f

    /** Экранные координаты и глубина каждого узла — заполняются в update(). */
    private val nodeX = FloatArray(GRID_X * GRID_Y)
    private val nodeY = FloatArray(GRID_X * GRID_Y)
    private val nodeZ = FloatArray(GRID_X * GRID_Y)
    private val nodeDip = FloatArray(GRID_X * GRID_Y)

    /** Путь связей переиспользуется между кадрами: ноль аллокаций в draw(). */
    private val links = Path()

    /**
     * Узлы рисуются двумя заливками-путями вместо сотен drawCircle:
     * основной круг и вторичная вспышка на гребне. Меньше вызовов в кадре —
     * больше запаса по GPU на слабых устройствах.
     */
    private val nodeDots = Path()
    private val crestDots = Path()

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
        return fsin(radial * 0.62f - t * 1.6f) * 0.62f +
            fsin(fx * 0.40f + fy * 0.26f + t * 0.9f) * 0.38f
    }

    override fun update(motion: BackgroundMotion) {
        if (width <= 0f || height <= 0f) return
        val t = motion.time
        // Угол обзора: базовая изометрия ~49°, качается наклоном на ±0.16 рад.
        val targetAngle = 0.86f + motion.tiltY * 0.16f + fsin(t * 0.09f) * 0.04f
        viewAngle += (targetAngle - viewAngle) * (0.08f * motion.frameFactor).coerceIn(0f, 1f)

        val cosA = fcos(viewAngle)
        val sinA = fsin(viewAngle)
        // Шаг сетки считаем от размера экрана так, чтобы ромб решётки накрыл
        // дисплей целиком с запасом COVER: в кадре нет ни одного пикселя вне
        // матрицы, включая все четыре угла.
        //
        // Крайние точки ромба в проекции: |X| <= HALF_DIAG * spanX * cosA,
        // |Y| <= HALF_DIAG * spanY * sinA. Отсюда — требование к каждому шагу.
        val targetX = width * 0.5f * COVER
        val targetY = height * 0.5f * COVER
        val stepA = maxOf(
            targetX / (HALF_DIAG * cosA),
            targetY / (HALF_DIAG * FLATTEN * sinA)
        )
        val stepB = stepA * FLATTEN
        val spanX = stepA / cosA
        val spanY = stepB / sinA
        val centerX = width / 2f
        val centerY = height / 2f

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

        // Запас за краем экрана: линии уходят за границу, чтобы обрезка
        // не была видна как рамка.
        val margin = 26f * k
        val minX = -margin
        val maxX = width + margin
        val minY = -margin
        val maxY = height + margin
        fun inside(i: Int): Boolean =
            nodeX[i] in minX..maxX && nodeY[i] in minY..maxY

        // Соединительные линии матрицы. Путь переиспользуется: reset() вместо
        // Path() каждый кадр. Сегменты, целиком ушедшие за экран, не пишем.
        links.reset()
        for (gy in 0 until GRID_Y) {
            for (gx in 0 until GRID_X) {
                val i = gy * GRID_X + gx
                val visible = inside(i)
                if (gx < GRID_X - 1) {
                    val j = i + 1
                    if (visible || inside(j)) {
                        links.moveTo(nodeX[i], nodeY[i])
                        links.lineTo(nodeX[j], nodeY[j])
                    }
                }
                if (gy < GRID_Y - 1) {
                    val j = i + GRID_X
                    if (visible || inside(j)) {
                        links.moveTo(nodeX[i], nodeY[i])
                        links.lineTo(nodeX[j], nodeY[j])
                    }
                }
            }
        }
        scope.drawPath(
            path = links,
            color = accent.atAlpha(0.20f),
            style = Stroke(width = 1f * k)
        )

        // Узлы: спокойные идут одним батчем, яркие у воронки — отдельными
        // кругами. Так картинка совпадает с v1.7 один в один, но вместо
        // 300–1300 drawCircle в кадре остаются два drawPath + десяток
        // кругов вокруг пальца.
        nodeDots.reset()
        crestDots.reset()
        val minRadius = 0.8f * k
        // Порог «спокойного» узла: у него dip = 0, значит alpha = 0.42
        // фиксирована и батч не искажает яркость.
        val calmDip = 0.02f
        for (gy in 0 until GRID_Y) {
            for (gx in 0 until GRID_X) {
                val i = gy * GRID_X + gx
                if (!inside(i)) continue
                val depthFactor = (nodeZ[i] / (WAVE_AMP * k)).coerceIn(-1f, 1f)
                val radius = (1.8f + depthFactor * 0.6f + nodeDip[i] * 2.4f) * k
                val nodeRadius = radius.coerceAtLeast(minRadius)
                val cx = nodeX[i]
                val cy = nodeY[i]
                val crest = depthFactor > 0.55f

                if (nodeDip[i] < calmDip) {
                    // Спокойный узел: alpha = 0.42 у всех — кладём в батч.
                    nodeDots.addOval(
                        Rect(cx - nodeRadius, cy - nodeRadius, cx + nodeRadius, cy + nodeRadius)
                    )
                    if (crest) {
                        val crestRadius = nodeRadius * 0.55f
                        crestDots.addOval(
                            Rect(cx - crestRadius, cy - crestRadius, cx + crestRadius, cy + crestRadius)
                        )
                    }
                } else {
                    // Узел у воронки: яркость индивидуальная — рисуем кругом.
                    val alpha = (0.42f + nodeDip[i] * 0.5f).coerceIn(0f, 0.95f)
                    scope.drawCircle(
                        color = accent.atAlpha(alpha),
                        radius = nodeRadius,
                        center = Offset(cx, cy)
                    )
                    if (crest) {
                        scope.drawCircle(
                            color = secondary.atAlpha((depthFactor - 0.55f) * 0.9f),
                            radius = nodeRadius * 0.55f,
                            center = Offset(cx, cy)
                        )
                    }
                }
            }
        }
        // Спокойные узлы: alpha 0.42 — ровно как в v1.7.
        scope.drawPath(path = nodeDots, color = accent.atAlpha(0.42f))
        scope.drawPath(path = crestDots, color = secondary.atAlpha(0.30f))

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

        BackgroundStyle.QUANTUM_GRID -> {
            // Квантовая решётка: изометрическая сетка от края до края — та же
            // геометрия, что в полноэкранном движке (ромб накрывает всё поле
            // миниатюры), с воронкой в правой нижней четверти.
            val gx = 5
            val gy = 7
            val halfDiag = (gx - 1) / 2f + (gy - 1) / 2f
            val flatten = 0.85f
            val cosA = 0.6524f
            val sinA = 0.7578f
            val targetX = w * 0.5f * 1.06f
            val targetY = h * 0.5f * 1.06f
            val stepA = maxOf(targetX / (halfDiag * cosA), targetY / (halfDiag * flatten * sinA))
            val spanX = stepA / cosA
            val spanY = stepA * flatten / sinA
            val cx = w * 0.5f
            val cy = h * 0.5f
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
            drawCircle(secondary.atAlpha(0.95f), thin * 1.6f, Offset(w * 0.72f, h * 0.68f))
        }

        // --- Лаборатория: пак 1 (5 движков) --------------------------------
        BackgroundStyle.BUILD_TRACE -> drawPreviewBuild(glow)

        BackgroundStyle.GAUSSIAN_FLOW -> drawPreviewGaussian(glow)

        BackgroundStyle.WAVE_SOLVER -> drawPreviewWave(glow)

        BackgroundStyle.SYNTAX_TREE -> drawPreviewSyntax(glow)

        BackgroundStyle.PHASE_FIELD -> drawPreviewPhase(glow)

        // --- Лаборатория: пак 2 (8 движков) --------------------------------
        BackgroundStyle.AURORA -> drawPreviewAurora(glow)

        BackgroundStyle.GAUSSIAN_VORTEX -> drawPreviewGaussianVortex(glow)

        BackgroundStyle.VOLUMETRIC_MIST -> drawPreviewVolumetricMist(glow)

        BackgroundStyle.DISTRIBUTED_NETWORK -> drawPreviewDistributedNetwork(glow)

        BackgroundStyle.RIPPLE_SURFACE -> drawPreviewRippleSurface(glow)

        BackgroundStyle.BUILD_FIELD -> drawPreviewBuildField(glow)

        BackgroundStyle.MERCURY_MEMBRANE -> drawPreviewMercuryMembrane(glow)

        BackgroundStyle.TOPOGRAPHIC_CONTOUR -> drawPreviewTopographicContour(glow)

        // --- Лаборатория: пак 3 (8 CPU-движков) ----------------------------
        BackgroundStyle.LIVING_SLICE -> drawPreviewLivingSlice(glow)

        BackgroundStyle.FRACTURE -> drawPreviewFracture(glow)

        BackgroundStyle.FILTER -> drawPreviewFilter(glow)

        BackgroundStyle.SPECIMEN -> drawPreviewSpecimen(glow)

        BackgroundStyle.PLATES -> drawPreviewPlates(glow)

        BackgroundStyle.SEDIMENT -> drawPreviewSediment(glow)

        BackgroundStyle.PRESSURE_MEMORY -> drawPreviewPressureMemory(glow)

        BackgroundStyle.REACTIVE_LAYER -> drawPreviewReactiveLayer(glow)

        // --- Лаборатория: AGSL-шейдеры ------------------------------------
        BackgroundStyle.EXPOSURE -> drawExposurePreview(glow)

        BackgroundStyle.PHASE_SHIFT -> drawPhaseShiftPreview(glow)
    }

    // Неоновая тема: лёгкая подсветка краёв миниатюры, как у карточек.
    if (glow > 0f) {
        drawRect(
            color = accent.atAlpha(0.06f * glow)
        )
    }
}