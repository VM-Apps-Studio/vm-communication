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
    val onPrimaryDark: Color,
    val containerLight: Color,
    val containerDark: Color,
    val darkBg: Color,
    val darkSurface: Color,
    val darkLow: Color,
    val darkMid: Color,
    val darkHigh: Color,
    val darkHighest: Color,
    val darkOutline: Color,
    val darkOutlineVariant: Color
)

val VmAccentOptions = listOf(
    VmAccentOption(
        id = "teal",
        primaryLight = Color(0xFF0B6E5C),
        primaryDark = Color(0xFF66C9B4),
        onPrimaryDark = Color(0xFF07251F),
        containerLight = Color(0xFFD5F1EA),
        containerDark = Color(0xFF143C34),
        darkBg = Color(0xFF0E1312),
        darkSurface = Color(0xFF141B19),
        darkLow = Color(0xFF18201E),
        darkMid = Color(0xFF1C2523),
        darkHigh = Color(0xFF232E2B),
        darkHighest = Color(0xFF2B3835),
        darkOutline = Color(0xFF3E4D49),
        darkOutlineVariant = Color(0xFF293431)
    ),
    VmAccentOption(
        id = "blue",
        primaryLight = Color(0xFF1D5FB8),
        primaryDark = Color(0xFF82B4F5),
        onPrimaryDark = Color(0xFF08203E),
        containerLight = Color(0xFFDCEAFE),
        containerDark = Color(0xFF153054),
        darkBg = Color(0xFF0E1218),
        darkSurface = Color(0xFF141921),
        darkLow = Color(0xFF181E27),
        darkMid = Color(0xFF1C232E),
        darkHigh = Color(0xFF232C39),
        darkHighest = Color(0xFF2B3646),
        darkOutline = Color(0xFF3E4C5E),
        darkOutlineVariant = Color(0xFF293342)
    ),
    VmAccentOption(
        id = "green",
        primaryLight = Color(0xFF2D7635),
        primaryDark = Color(0xFF86C98B),
        onPrimaryDark = Color(0xFF0A260D),
        containerLight = Color(0xFFDDF1DF),
        containerDark = Color(0xFF1A3A1E),
        darkBg = Color(0xFF0E130F),
        darkSurface = Color(0xFF141B15),
        darkLow = Color(0xFF182019),
        darkMid = Color(0xFF1C251D),
        darkHigh = Color(0xFF232E25),
        darkHighest = Color(0xFF2B382D),
        darkOutline = Color(0xFF3F4E41),
        darkOutlineVariant = Color(0xFF2A352C)
    ),
    VmAccentOption(
        id = "purple",
        primaryLight = Color(0xFF6747B5),
        primaryDark = Color(0xFFBBA2F0),
        onPrimaryDark = Color(0xFF211145),
        containerLight = Color(0xFFECE4FD),
        containerDark = Color(0xFF312257),
        darkBg = Color(0xFF100E16),
        darkSurface = Color(0xFF17141F),
        darkLow = Color(0xFF1B1824),
        darkMid = Color(0xFF201C2A),
        darkHigh = Color(0xFF272234),
        darkHighest = Color(0xFF312B40),
        darkOutline = Color(0xFF473F5A),
        darkOutlineVariant = Color(0xFF302A3E)
    ),
    VmAccentOption(
        id = "saffron",
        primaryLight = Color(0xFFC96210),
        primaryDark = Color(0xFFF2B179),
        onPrimaryDark = Color(0xFF381902),
        containerLight = Color(0xFFFCE6D2),
        containerDark = Color(0xFF45270D),
        darkBg = Color(0xFF14110E),
        darkSurface = Color(0xFF1B1713),
        darkLow = Color(0xFF201B16),
        darkMid = Color(0xFF251F19),
        darkHigh = Color(0xFF2E271F),
        darkHighest = Color(0xFF382F26),
        darkOutline = Color(0xFF504438),
        darkOutlineVariant = Color(0xFF362E25)
    ),
    VmAccentOption(
        id = "rose",
        primaryLight = Color(0xFFB6245B),
        primaryDark = Color(0xFFEC96B6),
        onPrimaryDark = Color(0xFF3D0A1E),
        containerLight = Color(0xFFFCE0EB),
        containerDark = Color(0xFF46192C),
        darkBg = Color(0xFF150F12),
        darkSurface = Color(0xFF1C1418),
        darkLow = Color(0xFF21181D),
        darkMid = Color(0xFF261C22),
        darkHigh = Color(0xFF2F232A),
        darkHighest = Color(0xFF3A2B34),
        darkOutline = Color(0xFF523E49),
        darkOutlineVariant = Color(0xFF382A32)
    )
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
            background = Color(0xFFF4F6F6),
            onBackground = Color(0xFF161B1A),
            surface = Color(0xFFFFFFFF),
            onSurface = Color(0xFF161B1A),
            surfaceVariant = Color(0xFFE9EDED),
            onSurfaceVariant = Color(0xFF525E5B),
            surfaceDim = Color(0xFFE5E9E9),
            surfaceBright = Color(0xFFFFFFFF),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainerLow = Color(0xFFF8FAFA),
            surfaceContainer = Color(0xFFF0F3F3),
            surfaceContainerHigh = Color(0xFFE9EDED),
            surfaceContainerHighest = Color(0xFFDFE5E5),
            outline = Color(0xFFBFC8C6),
            outlineVariant = Color(0xFFDDE3E2),
            error = Color(0xFFBC3535),
            onError = Color.White,
            errorContainer = Color(0xFFFCE8E8),
            onErrorContainer = Color(0xFF8C1D1D)
        )
    } else {
        val bg = if (amoledBlack) Color.Black else opt.darkBg
        val surf = if (amoledBlack) Color(0xFF0A0A0A) else opt.darkSurface
        val low = if (amoledBlack) Color(0xFF101010) else opt.darkLow
        val mid = if (amoledBlack) Color(0xFF161616) else opt.darkMid
        val high = if (amoledBlack) Color(0xFF1E1E1E) else opt.darkHigh
        val highest = if (amoledBlack) Color(0xFF262626) else opt.darkHighest
        val outline = if (amoledBlack) Color(0xFF3A3A3A) else opt.darkOutline
        val outlineVar = if (amoledBlack) Color(0xFF262626) else opt.darkOutlineVariant

        darkColorScheme(
            primary = opt.primaryDark,
            onPrimary = opt.onPrimaryDark,
            primaryContainer = opt.containerDark,
            onPrimaryContainer = opt.primaryDark,
            secondary = opt.primaryDark.copy(alpha = 0.85f),
            onSecondary = opt.onPrimaryDark,
            secondaryContainer = opt.containerDark,
            onSecondaryContainer = opt.primaryDark,
            tertiary = opt.primaryDark,
            onTertiary = opt.onPrimaryDark,
            tertiaryContainer = opt.containerDark,
            onTertiaryContainer = opt.primaryDark,
            background = bg,
            onBackground = Color(0xFFECEAF2),
            surface = surf,
            onSurface = Color(0xFFECEAF2),
            surfaceVariant = high,
            onSurfaceVariant = Color(0xFFAFAAB8),
            surfaceDim = bg,
            surfaceBright = highest,
            surfaceContainerLowest = bg,
            surfaceContainerLow = low,
            surfaceContainer = mid,
            surfaceContainerHigh = high,
            surfaceContainerHighest = highest,
            outline = outline,
            outlineVariant = outlineVar,
            error = Color(0xFFEF8A8A),
            onError = Color(0xFF3D0C0C),
            errorContainer = Color(0xFF421C22),
            onErrorContainer = Color(0xFFF6B5BC)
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
