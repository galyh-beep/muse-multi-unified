package com.museai.container.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Bahasa desain cerah neo-brutalist ringan (v2.3.0), terinspirasi
 * aplikasi layanan berwarna: latar langit pucat, outline navy 2dp,
 * bayangan keras offset tanpa blur, radius besar, warna solid jenuh.
 * Nama token lama dipertahankan dan dipetakan ke palet baru agar semua
 * layar konsisten tanpa mengubah logika.
 */
object MuseColors {
    val CanvasBg = Color(0xFFE9F5F9)
    val SurfaceWhite = Color.White
    val SurfaceSand = Color(0xFFD8EEF2)
    val Ink = Color(0xFF102A33)
    val Paper = Color.White
    val HillBlue = Color(0xFFD8EEF2)
    val HillCream = Color(0xFFF3EAD2)

    val TextPrimary = Ink
    val TextSecondary = Color(0xFF4A6572)
    val TextMuted = Color(0xFF6E8794)

    // Warna solid jenuh
    val Blue = Color(0xFF1D7FB8)
    val Teal = Color(0xFF2BB3A3)
    val Sky = Color(0xFFA8D8EA)
    val Orange = Color(0xFFF2542D)
    val Yellow = Color(0xFFFFC531)
    val Mint = Color(0xFF5ED6C5)

    val TealDeep = Color(0xFF147A6E)
    val TealSoft = Color(0xFFB9EAE2)
    val TealBg = Color(0xFFE2F5F1)
    val TealInk = Color(0xFF0B4F45)

    val YellowSoft = Color(0xFFFFE3A3)
    val YellowBg = Color(0xFFFFF3D6)
    val YellowInk = Ink

    val Pink = Orange
    val PinkSoft = Color(0xFFFFC9B8)
    val PinkBg = Color(0xFFFFE9E2)
    val PinkDeep = Color(0xFF9C2B0E)

    val Lavender = Sky
    val LavenderSoft = Color(0xFFD6EEF7)
    val LavenderBg = Color(0xFFEAF6FB)
    val LavenderDeep = Color(0xFF14506E)

    val OrangeSoft = Color(0xFFFFC9B8)
    val OrangeBg = Color(0xFFFFE9E2)
    val OrangeInk = Color(0xFF9C2B0E)

    val BorderSubtle = Ink
    val BorderStrong = Ink

    // Workspace WebView: navy gelap selaras outline, aksen kuning/teal
    val ObsidianBg = Color(0xFF0C2029)
    val SurfaceGlass = Color(0xF2102A33)
    val SurfaceElevated = Color(0xFF173845)
    val MintPrimary = Yellow
    val MintBright = Mint
    val InkOnMint = Ink
    val WorkspaceTextPrimary = Color.White
    val WorkspaceTextSecondary = Color(0xFFC7DEE8)
    val WorkspaceTextMuted = Color(0xFF93B2BF)
    val WorkspaceBorder = Ink

    val StatusActive = Teal
    val StatusNew = Yellow
    val DangerRed = Color(0xFFD92D20)
    val DangerInk = Color(0xFF8F1D14)
}

private val MuseLightColorScheme = lightColorScheme(
    primary = MuseColors.Blue,
    onPrimary = Color.White,
    primaryContainer = MuseColors.Yellow,
    onPrimaryContainer = MuseColors.Ink,
    secondary = MuseColors.Orange,
    onSecondary = Color.White,
    background = MuseColors.CanvasBg,
    onBackground = MuseColors.Ink,
    surface = MuseColors.SurfaceWhite,
    onSurface = MuseColors.Ink,
    surfaceVariant = MuseColors.SurfaceSand,
    onSurfaceVariant = MuseColors.TextSecondary,
    outline = MuseColors.Ink,
    outlineVariant = MuseColors.Ink,
    error = MuseColors.DangerRed,
    onError = Color.White
)

val MuseShapes = Shapes(
    extraSmall = RoundedCornerShape(14.dp),
    small = RoundedCornerShape(20.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

val MuseTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 32.sp,
        lineHeight = 37.sp,
        letterSpacing = (-0.6).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 24.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.4).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontFeatureSettings = "tnum"
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = "tnum"
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum"
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.6.sp,
        fontFeatureSettings = "tnum"
    )
)

@Composable
fun MuseVaultTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MuseLightColorScheme,
        typography = MuseTypography,
        shapes = MuseShapes,
        content = content
    )
}

/** Bayangan keras offset tinta 3dp ke kanan-bawah, tanpa blur. */
fun Modifier.hardShadow(
    cornerRadius: Dp = 20.dp,
    offset: Dp = 3.dp,
    color: Color = MuseColors.Ink
): Modifier = drawBehind {
    val o = offset.toPx()
    val r = cornerRadius.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(o, o),
        size = size,
        cornerRadius = CornerRadius(r, r)
    )
}

@Composable
fun MonitorCanvasBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MuseColors.CanvasBg)
    ) {
        // Bukit/gelombang lembut sangat subtil di area header.
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawOval(
                color = MuseColors.HillCream.copy(alpha = 0.55f),
                topLeft = Offset(-size.width * 0.25f, -size.height * 0.16f),
                size = Size(size.width * 1.1f, size.height * 0.30f)
            )
            drawOval(
                color = MuseColors.HillBlue.copy(alpha = 0.75f),
                topLeft = Offset(size.width * 0.35f, -size.height * 0.10f),
                size = Size(size.width * 1.0f, size.height * 0.26f)
            )
            drawOval(
                color = MuseColors.HillBlue.copy(alpha = 0.45f),
                topLeft = Offset(-size.width * 0.45f, size.height * 0.06f),
                size = Size(size.width * 0.95f, size.height * 0.22f)
            )
        }
        content()
    }
}

@Composable
fun MuseCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    containerColor: Color = MuseColors.SurfaceWhite,
    borderColor: Color = MuseColors.Ink,
    borderWidth: Dp = 2.dp,
    shadowElevation: Dp = 0.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val cardModifier = modifier.hardShadow(cornerRadius = 20.dp)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = cardModifier,
            shape = shape,
            color = containerColor,
            border = BorderStroke(borderWidth, borderColor),
            shadowElevation = 0.dp,
            content = content
        )
    } else {
        Surface(
            modifier = cardModifier,
            shape = shape,
            color = containerColor,
            border = BorderStroke(borderWidth, borderColor),
            shadowElevation = 0.dp,
            content = content
        )
    }
}
