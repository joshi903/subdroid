package io.github.joshi903.subdroid.ui

import android.app.UiModeManager
import android.os.Build
import android.provider.Settings
import android.util.LruCache
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.materialkolor.PaletteStyle
import com.materialkolor.ktx.animateColorScheme
import com.materialkolor.ktx.themeColorOrNull
import com.materialkolor.rememberDynamicColorScheme
import io.github.joshi903.subdroid.R
import io.github.joshi903.subdroid.app
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Submarine yellow, used when the system has no wallpaper colors to offer. */
private val Brand = Color(0xFFFFD23F)

val LocalReduceMotion = staticCompositionLocalOf { false }

private fun flex(weight: Int, width: Float) = Font(
    R.font.google_sans_flex,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width)),
)

private val Body = FontFamily(flex(400, 100f), flex(500, 100f), flex(600, 100f), flex(700, 100f))
private val Wide = FontFamily(flex(800, 122f))

fun TextStyle.loud() = copy(fontFamily = Wide, fontWeight = FontWeight(800))

private fun typography(): Typography {
    val t = Typography()
    fun TextStyle.body() = copy(fontFamily = Body)
    return Typography(
        displayLarge = t.displayLarge.body(), displayMedium = t.displayMedium.body(), displaySmall = t.displaySmall.body(),
        headlineLarge = t.headlineLarge.body(), headlineMedium = t.headlineMedium.body(), headlineSmall = t.headlineSmall.body(),
        titleLarge = t.titleLarge.body(), titleMedium = t.titleMedium.body(), titleSmall = t.titleSmall.body(),
        bodyLarge = t.bodyLarge.body(), bodyMedium = t.bodyMedium.body(), bodySmall = t.bodySmall.body(),
        labelLarge = t.labelLarge.body(), labelMedium = t.labelMedium.body(), labelSmall = t.labelSmall.body(),
        displayLargeEmphasized = t.displayLargeEmphasized.loud(), displayMediumEmphasized = t.displayMediumEmphasized.loud(),
        displaySmallEmphasized = t.displaySmallEmphasized.loud(), headlineLargeEmphasized = t.headlineLargeEmphasized.loud(),
        headlineMediumEmphasized = t.headlineMediumEmphasized.loud(), headlineSmallEmphasized = t.headlineSmallEmphasized.loud(),
        titleLargeEmphasized = t.titleLargeEmphasized.loud(),
        titleMediumEmphasized = t.titleMediumEmphasized.body(), titleSmallEmphasized = t.titleSmallEmphasized.body(),
        bodyLargeEmphasized = t.bodyLargeEmphasized.body(), bodyMediumEmphasized = t.bodyMediumEmphasized.body(),
        bodySmallEmphasized = t.bodySmallEmphasized.body(), labelLargeEmphasized = t.labelLargeEmphasized.body(),
        labelMediumEmphasized = t.labelMediumEmphasized.body(), labelSmallEmphasized = t.labelSmallEmphasized.body(),
    )
}

private val AppTypography = typography()

@Composable
fun SubdroidTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> remember(dark, LocalConfiguration.current) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        else -> rememberDynamicColorScheme(Brand, dark, style = PaletteStyle.Vibrant)
    }
    CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = if (reduceMotion) MotionScheme.standard() else MotionScheme.expressive(),
            shapes = Shapes(extraLarge = RoundedCornerShape(32.dp)),
            typography = AppTypography,
        ) {
            Surface(color = MaterialTheme.colorScheme.surface, content = content)
        }
    }
}

/** Cover id to color, so the player opens in the colors the mini player already has. */
private val seeds = LruCache<String, Color>(200)

/** An album page or the player, dressed in the colors of its cover. */
@Composable
fun CoverTheme(coverId: String?, content: @Composable () -> Unit) = CoverThemeColors(coverId) {
    Surface(color = MaterialTheme.colorScheme.surface, content = content)
}

@Composable
fun CoverThemeColors(coverId: String?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    // Keeps the last song's colors until the next cover is in, instead of flashing the default theme.
    var seed by remember { mutableStateOf(coverId?.let(seeds::get)) }
    LaunchedEffect(coverId) {
        seeds[coverId ?: return@LaunchedEffect]?.let { seed = it; return@LaunchedEffect }
        val source: Any = app.downloads.cover(coverId) ?: app.api?.session?.cover(coverId, COVER_SMALL) ?: return@LaunchedEffect
        val request = ImageRequest.Builder(context).data(source).size(96).allowHardware(false).build()
        val image = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image ?: return@LaunchedEffect
        seed = withContext(Dispatchers.Default) { image.toBitmap().asImageBitmap().themeColorOrNull() }
        seed?.let { seeds.put(coverId, it) }
    }
    val contrast = remember {
        if (Build.VERSION.SDK_INT >= 34) context.getSystemService(UiModeManager::class.java).contrast.toDouble() else 0.0
    }
    val target: ColorScheme = seed?.let {
        rememberDynamicColorScheme(it, isSystemInDarkTheme(), style = PaletteStyle.Content, contrastLevel = contrast)
    } ?: MaterialTheme.colorScheme
    val spec = MaterialTheme.motionScheme.slowEffectsSpec<Color>()
    MaterialTheme(colorScheme = animateColorScheme(target, animationSpec = { spec }), content = content)
}
