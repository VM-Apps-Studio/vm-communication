package com.vmapps.communication.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

data class VmAccentOption(
    val id: String,
    val primaryLight: Color,
    val primaryDark: Color,
    val containerLight: Color,
    val containerDark: Color
)

val VmAccentOptions = listOf(
    VmAccentOption("teal", Color(0xFF006D5B), Color(0xFF5ADBC0), Color(0xFFD2F3EA), Color(0xFF0E3D34)),
    VmAccentOption("blue", Color(0xFF1565C0), Color(0xFF7CB8FF), Color(0xFFD8E9FF), Color(0xFF103159)),
    VmAccentOption("green", Color(0xFF2E7D32), Color(0xFF81C784), Color(0xFFD9F2DB), Color(0xFF163B1A)),
    VmAccentOption("purple", Color(0xFF6A3FB5), Color(0xFFCBB0FF), Color(0xFFEDE2FF), Color(0xFF341E5C)),
    VmAccentOption("saffron", Color(0xFFD96400), Color(0xFFFFB26B), Color(0xFFFFE4CC), Color(0xFF4A2506)),
    VmAccentOption("rose", Color(0xFFC2185B), Color(0xFFFF8AB4), Color(0xFFFFD8E6), Color(0xFF4D1128))
)

fun buildVmColorScheme(
    darkTheme: Boolean,
    amoledBlack: Boolean,
    accentId: String,
    dynamicScheme: ColorScheme? = null
): ColorScheme {
    if (accentId == "dynamic" && dynamicScheme != null) {
        return if (darkTheme && amoledBlack) {
            dynamicScheme.copy(
                background = Color.Black,
                surface = Color(0xFF0A0A0A),
                surfaceDim = Color.Black,
                surfaceBright = Color(0xFF1E1E1E),
                surfaceContainerLowest = Color.Black,
                surfaceContainerLow = Color(0xFF111111),
                surfaceContainer = Color(0xFF151515),
                surfaceContainerHigh = Color(0xFF1C1C1C),
                surfaceContainerHighest = Color(0xFF242424)
            )
        } else dynamicScheme
    }

    val opt = VmAccentOptions.find { it.id == accentId } ?: VmAccentOptions.first()

    return if (!darkTheme) {
        lightColorScheme(
            primary = opt.primaryLight,
            onPrimary = Color.White,
            primaryContainer = opt.containerLight,
            onPrimaryContainer = opt.primaryLight,
            secondary = opt.primaryLight.copy(alpha = 0.85f),
            onSecondary = Color.White,
            secondaryContainer = opt.containerLight.copy(alpha = 0.88f),
            onSecondaryContainer = opt.primaryLight,
            tertiary = opt.primaryLight,
            onTertiary = Color.White,
            tertiaryContainer = opt.containerLight,
            onTertiaryContainer = opt.primaryLight,
            background = Color(0xFFF3F6F5),
            onBackground = Color(0xFF131A18),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF131A18),
            surfaceVariant = Color(0xFFE7ECEA),
            onSurfaceVariant = Color(0xFF4D5955),
            surfaceDim = Color(0xFFE4E9E7),
            surfaceBright = Color(0xFFFFFFFF),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF8FBFA),
            surfaceContainer = Color(0xFFEEF3F1),
            surfaceContainerHigh = Color(0xFFE7ECEA),
            surfaceContainerHighest = Color(0xFFDEE5E2),
            outline = Color(0xFFBDC7C3),
            outlineVariant = Color(0xFFDDE4E1),
            error = Color(0xFFC62828),
            onError = Color.White,
            errorContainer = Color(0xFFFFE5E5),
            onErrorContainer = Color(0xFF8E0000)
        )
    } else {
        val bg = if (amoledBlack) Color.Black else Color(0xFF0E1412)
        val surf = if (amoledBlack) Color(0xFF0A0A0A) else Color(0xFF141C1A)
        val low = if (amoledBlack) Color(0xFF101010) else Color(0xFF18221F)
        val mid = if (amoledBlack) Color(0xFF161616) else Color(0xFF1C2724)
        val high = if (amoledBlack) Color(0xFF1E1E1E) else Color(0xFF23302D)
        val highest = if (amoledBlack) Color(0xFF262626) else Color(0xFF2B3A36)

        darkColorScheme(
            primary = opt.primaryDark,
            onPrimary = Color(0xFF06211B),
            primaryContainer = opt.containerDark,
            onPrimaryContainer = opt.primaryDark,
            secondary = opt.primaryDark.copy(alpha = 0.85f),
            onSecondary = Color(0xFF06211B),
            secondaryContainer = opt.containerDark,
            onSecondaryContainer = opt.primaryDark,
            tertiary = opt.primaryDark,
            onTertiary = Color(0xFF06211B),
            tertiaryContainer = opt.containerDark,
            onTertiaryContainer = opt.primaryDark,
            background = bg,
            onBackground = Color(0xFFE8F0ED),
            surface = surf,
            onSurface = Color(0xFFE8F0ED),
            surfaceVariant = high,
            onSurfaceVariant = Color(0xFFA7B5B0),
            surfaceDim = bg,
            surfaceBright = highest,
            surfaceContainerLowest = bg,
            surfaceContainerLow = low,
            surfaceContainer = mid,
            surfaceContainerHigh = high,
            surfaceContainerHighest = highest,
            outline = Color(0xFF3E4C47),
            outlineVariant = Color(0xFF293430),
            error = Color(0xFFFF6B6B),
            onError = Color(0xFF3E0000),
            errorContainer = Color(0xFF5A1616),
            onErrorContainer = Color(0xFFFFD6D6)
        )
    }
}

private val bilingualPlatformStyle = PlatformTextStyle(includeFontPadding = false)
private val bilingualLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None
)

private fun vmTextStyle(size: Int, lineHeight: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(
        fontSize = size.sp,
        lineHeight = lineHeight.sp,
        fontWeight = weight,
        platformStyle = bilingualPlatformStyle,
        lineHeightStyle = bilingualLineHeightStyle
    )

val VmTypography = Typography(
    headlineLarge = vmTextStyle(28, 36, FontWeight.Bold),
    headlineMedium = vmTextStyle(24, 32, FontWeight.Bold),
    headlineSmall = vmTextStyle(20, 28, FontWeight.SemiBold),
    titleLarge = vmTextStyle(20, 26, FontWeight.SemiBold),
    titleMedium = vmTextStyle(16, 22, FontWeight.SemiBold),
    titleSmall = vmTextStyle(14, 20, FontWeight.SemiBold),
    bodyLarge = vmTextStyle(15, 22, FontWeight.Normal),
    bodyMedium = vmTextStyle(14, 20, FontWeight.Normal),
    bodySmall = vmTextStyle(12, 18, FontWeight.Normal),
    labelLarge = vmTextStyle(14, 20, FontWeight.Medium),
    labelMedium = vmTextStyle(12, 16, FontWeight.Medium),
    labelSmall = vmTextStyle(11, 14, FontWeight.Medium)
)

@Composable
fun VMCommunicationTheme(
    darkTheme: Boolean = false,
    amoledBlack: Boolean = false,
    accentTheme: String = "teal",
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val dynamicScheme = if (accentTheme == "dynamic" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else null

    val colorScheme = buildVmColorScheme(
        darkTheme = darkTheme,
        amoledBlack = amoledBlack,
        accentId = accentTheme,
        dynamicScheme = dynamicScheme
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.Transparent.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.Transparent.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = VmTypography,
        content = content
    )
}
