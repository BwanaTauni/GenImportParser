package com.genimport.parser.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toPx
import com.genimport.parser.core.settings.AppSettings
import com.genimport.parser.core.settings.AppThemeStyle

/**
 * Дизайн-система: палитры, метрики (`ArenaDesign`), карточные примитивы и
 * мелкие общие элементы интерфейса.
 *
 * Файл не знает ни о каком экране: сюда переезжают только вещи, которые
 * нужны более чем одному месту приложения. Палитры — единственный источник
 * цвета для всех движков фона и всех диалогов.
 */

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
 * Горизонтальная маска плавного затухания правого края текста:
 * последние [fade] dp уходят в прозрачность без троеточия.
 */
@Composable
internal fun FadingText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
    fade: Dp = 18.dp
) {
    val fadePx = with(LocalDensity.current) { fade.toPx() }
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        maxLines = 1,
        overflow = TextOverflow.Clip,
        modifier = modifier
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                val width = size.width.coerceAtLeast(1f)
                val solidStop = ((width - fadePx) / width).coerceIn(0f, 1f)
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Black,
                        solidStop to Color.Black,
                        1f to Color.Transparent
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
    )
}

/** Кнопка раскрытия полного текста: компактная стрелка с увеличенной зоной нажатия. */
@Composable
internal fun ExpandArrow(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(28.dp)
            .height(40.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "→",
            color = ArenaDesign.TextMuted,
            fontSize = 14.sp,
            fontFamily = ArenaDesign.Mono
        )
    }
}

/**
 * Схематичная векторная урна: тонкая крышка с ручкой, трапеция корзины
 * и две вертикальные штрих-линии внутри. Без эмодзи и внешних ресурсов.
 */
@Composable
internal fun TrashIcon(tint: Color = ArenaDesign.TextMuted) {
    Canvas(
        modifier = Modifier
            .width(14.dp)
            .height(14.dp)
    ) {
        val stroke = 1.3.dp.toPx()
        val w = size.width
        val h = size.height
        val strokeStyle = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Крышка.
        drawLine(
            color = tint,
            start = Offset(w * 0.12f, h * 0.24f),
            end = Offset(w * 0.88f, h * 0.24f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        // Ручка сверху.
        drawLine(
            color = tint,
            start = Offset(w * 0.38f, h * 0.24f),
            end = Offset(w * 0.38f, h * 0.12f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.62f, h * 0.24f),
            end = Offset(w * 0.62f, h * 0.12f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.38f, h * 0.12f),
            end = Offset(w * 0.62f, h * 0.12f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        // Трапеция корзины.
        val body = Path().apply {
            moveTo(w * 0.20f, h * 0.24f)
            lineTo(w * 0.28f, h * 0.92f)
            lineTo(w * 0.72f, h * 0.92f)
            lineTo(w * 0.80f, h * 0.24f)
        }
        drawPath(path = body, color = tint, style = strokeStyle)
        // Два вертикальных штриха внутри.
        drawLine(
            color = tint,
            start = Offset(w * 0.42f, h * 0.38f),
            end = Offset(w * 0.45f, h * 0.78f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.58f, h * 0.38f),
            end = Offset(w * 0.55f, h * 0.78f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

/**
 * Компактная кнопка-фильтр каталога: «Все», «%», «NEW», «Архив».
 *
 * Своя рамка вместо Material `FilterChip`: тот подмешивает в активное
 * состояние `secondaryContainer` из M3, и по экрану расползался
 * розово-лиловый оттенок. Здесь только цвета ArenaDesign — акцентная
 * рамка и лёгкая акцентная подложка у выбранного, тихий контур у прочих.
 */
@Composable
internal fun CompactChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    mono: Boolean = false
) {
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(ArenaDesign.Shape)
            .background(
                if (selected) ArenaDesign.Accent.copy(alpha = 0.16f)
                else ArenaDesign.SurfaceTranslucent
            )
            .border(
                BorderStroke(
                    1.dp,
                    if (selected) ArenaDesign.Accent else ArenaDesign.Border
                ),
                ArenaDesign.Shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) ArenaDesign.Accent else ArenaDesign.TextPrimary,
            fontSize = 11.sp,
            fontFamily = if (mono) ArenaDesign.Mono else FontFamily.Default,
            maxLines = 1
        )
    }
}

/**
 * Приглушённая компактная кнопка второй строки: высота 26.dp, шрифт 10.sp,
 * тихий контур и фон. Подсвечивается только в активном состоянии сортировки.
 */
@Composable
internal fun QuietChip(text: String, active: Boolean, onClick: () -> Unit) {
    val contentColor = if (active) ArenaDesign.Accent else ArenaDesign.TextMuted
    val borderColor = if (active) ArenaDesign.Accent.copy(alpha = 0.55f) else ArenaDesign.Border
    val background = if (active) ArenaDesign.Accent.copy(alpha = 0.10f) else ArenaDesign.SurfaceTranslucent
    Box(
        modifier = Modifier
            .height(26.dp)
            .clip(ArenaDesign.Shape)
            .background(background)
            .border(BorderStroke(1.dp, borderColor), ArenaDesign.Shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = contentColor,
            fontSize = 10.sp,
            fontFamily = ArenaDesign.Mono,
            maxLines = 1
        )
    }
}
