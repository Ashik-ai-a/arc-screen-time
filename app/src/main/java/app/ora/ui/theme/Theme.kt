package app.ora.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.ora.R
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.ora.core.Category
import app.ora.data.ThemeMode

@Immutable
data class OraColors(
    val bg: Color,
    val raised: Color,
    val ink: Color,
    val muted: Color,
    val faint: Color,
    val line: Color,
    val accent: Color,
    val onAccent: Color,
    val warm: Color,
    val dark: Boolean,
    private val categories: Map<Category, Color>,
) {
    fun of(c: Category): Color = categories.getValue(c)
}

private val Light = OraColors(
    bg = Color(0xFFF4F1EA),
    raised = Color(0xFFFBFAF6),
    ink = Color(0xFF1E1D1A),
    muted = Color(0xFF6B675F),
    faint = Color(0xFF9C978C),
    line = Color(0xFFE2DED4),
    accent = Color(0xFF2F5D50),
    onAccent = Color(0xFFF4F1EA),
    warm = Color(0xFFB4593A),
    dark = false,
    categories = mapOf(
        Category.SOCIAL to Color(0xFFC0694A),
        Category.VIDEO to Color(0xFFC49A45),
        Category.LEARNING to Color(0xFF3F6E8C),
        Category.WORK to Color(0xFF2F5D50),
        Category.COMMUNICATION to Color(0xFF7C72A3),
        Category.GAMES to Color(0xFF94607F),
        Category.OTHER to Color(0xFFB3AEA3),
    ),
)

private val Dark = OraColors(
    bg = Color(0xFF141412),
    raised = Color(0xFF1C1B19),
    ink = Color(0xFFECE8E0),
    muted = Color(0xFFA29D93),
    faint = Color(0xFF6E6A62),
    line = Color(0xFF2C2A26),
    accent = Color(0xFF8CC2AE),
    onAccent = Color(0xFF10201B),
    warm = Color(0xFFE08B6B),
    dark = true,
    categories = mapOf(
        Category.SOCIAL to Color(0xFFDA8466),
        Category.VIDEO to Color(0xFFD9B266),
        Category.LEARNING to Color(0xFF7BA6C4),
        Category.WORK to Color(0xFF8CC2AE),
        Category.COMMUNICATION to Color(0xFFA79DCB),
        Category.GAMES to Color(0xFFC291AF),
        Category.OTHER to Color(0xFF6E6A62),
    ),
)

val LocalOra = staticCompositionLocalOf { Light }

object Ora {
    val colors: OraColors @Composable get() = LocalOra.current
}

@OptIn(ExperimentalTextApi::class)
private fun inter(weight: Int) = Font(
    R.font.inter,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Inter for reading and UI. Variable font, so every weight comes from one file. */
val Inter = FontFamily(inter(300), inter(400), inter(500), inter(600))

/** Instrument Serif for headlines and the big numbers — the part of the screen you glance at. */
val Serif = FontFamily(
    Font(R.font.instrument_serif, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.instrument_serif_italic, FontWeight.Normal, FontStyle.Italic),
)

object Type {
    // Tabular figures so numbers don't jiggle as they update.
    private const val TNUM = "tnum"

    val display = TextStyle(fontFamily = Serif, fontSize = 72.sp, lineHeight = 76.sp, letterSpacing = 0.02.em)
    val hero = TextStyle(fontFamily = Serif, fontSize = 60.sp, lineHeight = 64.sp, letterSpacing = (-0.01).em, fontFeatureSettings = TNUM)
    val heroUnit = TextStyle(fontFamily = Inter, fontSize = 20.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.em)
    val title = TextStyle(fontFamily = Serif, fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-0.005).em)
    val heading = TextStyle(fontFamily = Serif, fontSize = 26.sp, lineHeight = 32.sp)
    // Letter spacing in sp, not em: Material text fields animate between this and its own sp-based styles.
    val body = TextStyle(fontFamily = Inter, fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 23.sp, letterSpacing = (-0.08).sp)
    val bodyStrong = body.copy(fontWeight = FontWeight.Medium)
    val number = TextStyle(fontFamily = Inter, fontSize = 15.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = TNUM)
    val numberLarge = TextStyle(fontFamily = Serif, fontSize = 30.sp, lineHeight = 34.sp, fontFeatureSettings = TNUM)
    val small = TextStyle(fontFamily = Inter, fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 19.sp)
    val eyebrow = TextStyle(fontFamily = Inter, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.14.em)
}

private fun Typography.withInter(): Typography {
    fun TextStyle.i() = copy(fontFamily = Inter)
    return copy(
        displayLarge = displayLarge.i(), displayMedium = displayMedium.i(), displaySmall = displaySmall.i(),
        headlineLarge = headlineLarge.i(), headlineMedium = headlineMedium.i(), headlineSmall = headlineSmall.i(),
        titleLarge = titleLarge.i(), titleMedium = titleMedium.i(), titleSmall = titleSmall.i(),
        bodyLarge = Type.body, bodyMedium = Type.small, bodySmall = bodySmall.i(),
        labelLarge = labelLarge.i(), labelMedium = labelMedium.i(), labelSmall = labelSmall.i(),
    )
}

@Composable
fun OraTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val c = if (dark) Dark else Light
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.accent, onPrimary = c.onAccent, background = c.bg, onBackground = c.ink,
            surface = c.raised, onSurface = c.ink, surfaceVariant = c.line, onSurfaceVariant = c.muted,
            outline = c.line, surfaceContainerHigh = c.raised, surfaceContainerHighest = c.raised, surfaceContainer = c.raised,
        )
    } else {
        lightColorScheme(
            primary = c.accent, onPrimary = c.onAccent, background = c.bg, onBackground = c.ink,
            surface = c.raised, onSurface = c.ink, surfaceVariant = c.line, onSurfaceVariant = c.muted,
            outline = c.line, surfaceContainerHigh = c.raised, surfaceContainerHighest = c.raised, surfaceContainer = c.raised,
        )
    }
    MaterialTheme(colorScheme = scheme, typography = Typography().withInter()) {
        CompositionLocalProvider(LocalOra provides c, content = content)
    }
}
