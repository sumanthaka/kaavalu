package app.homecctv

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Colours taken from the app icon: deep navy house, lens blue, record red. */
object Brand {
    val Background = Color(0xFF0E1116)
    val Surface = Color(0xFF171B22)
    val SurfaceHigh = Color(0xFF1F2530)
    val Navy = Color(0xFF1E3A5F)
    val Lens = Color(0xFF4FC3F7)
    val Live = Color(0xFFE53935)
    val Person = Color(0xFFFFA726)
    val Vehicle = Color(0xFF42A5F5)
    val Animal = Color(0xFF66BB6A)
    val TextMuted = Color(0xFF9AA4B2)
}

private val scheme = darkColorScheme(
    primary = Brand.Lens,
    onPrimary = Color(0xFF00141F),
    primaryContainer = Brand.Navy,
    onPrimaryContainer = Color.White,
    secondaryContainer = Brand.Navy,
    onSecondaryContainer = Color.White,
    background = Brand.Background,
    onBackground = Color.White,
    surface = Brand.Background,
    onSurface = Color.White,
    surfaceVariant = Brand.SurfaceHigh,
    onSurfaceVariant = Brand.TextMuted,
    surfaceContainer = Brand.Surface,
    surfaceContainerHigh = Brand.SurfaceHigh,
    outline = Color(0xFF3A4352),
    outlineVariant = Color(0xFF2A313C),
    error = Color(0xFFFF6B6B),
)

private val type = Typography(
    headlineSmall = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 17.sp),
    bodyMedium = TextStyle(fontSize = 15.sp),
    labelLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun HomeCctvTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
