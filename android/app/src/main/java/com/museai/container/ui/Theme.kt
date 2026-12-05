package com.museai.container.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Bahasa desain neo-brutalist ringan: latar langit pucat / navy
 * tinta saat gelap, outline 2dp, bayangan keras offset, radius
 * besar, warna solid jenuh. Token bersifat dinamis mengikuti
 * [ThemeMode]; MuseVaultTheme menerapkan palet lalu me-recompose
 * konten dengan key(dark) agar semua layar ikut berubah.
 * Isi WebView muse.ai tidak diubah.
 */
object MuseColors {
    var CanvasBg = Color(0xFFE9F5F9)
    var SurfaceWhite = Color.White
    var SurfaceSand = Color(0xFFD8EEF2)
    var Ink = Color(0xFF102A33)
    var Paper = Color.White
    var HillBlue = Color(0xFFD8EEF2)
    var HillCream = Color(0xFFF3EAD2)
    var Shadow = Color(0xFF102A33)

    /** Teks/ikon di atas aksen terang (kuning/sky/mint): selalu navy. */
    val OnAccent = Color(0xFF102A33)
    /** Kartu gelap tetap (aktivitas Monitor) di kedua mode. */
    val DarkCard = Color(0xFF102A33)

    var TextPrimary = Color(0xFF102A33)
    var TextSecondary = Color(0xFF4A6572)
    var TextMuted = Color(0xFF6E8794)

    var Blue = Color(0xFF1D7FB8)
    var Teal = Color(0xFF2BB3A3)
    var Sky = Color(0xFFA8D8EA)
    var Orange = Color(0xFFF2542D)
    var Yellow = Color(0xFFFFC531)
    var Mint = Color(0xFF5ED6C5)

    var TealDeep = Color(0xFF147A6E)
    var TealSoft = Color(0xFFB9EAE2)
    var TealBg = Color(0xFFE2F5F1)
    var TealInk = Color(0xFF0B4F45)

    var YellowSoft = Color(0xFFFFE3A3)
    var YellowBg = Color(0xFFFFF3D6)
    var YellowInk = Color(0xFF102A33)

    var Pink = Color(0xFFF2542D)
    var PinkSoft = Color(0xFFFFC9B8)
    var PinkBg = Color(0xFFFFE9E2)
    var PinkDeep = Color(0xFF9C2B0E)

    var Lavender = Color(0xFFA8D8EA)
    var LavenderSoft = Color(0xFFD6EEF7)
    var LavenderBg = Color(0xFFEAF6FB)
    var LavenderDeep = Color(0xFF14506E)

    var OrangeSoft = Color(0xFFFFC9B8)
    var OrangeBg = Color(0xFFFFE9E2)
    var OrangeInk = Color(0xFF9C2B0E)

    var BorderSubtle = Color(0xFF102A33)
    var BorderStrong = Color(0xFF102A33)

    var ObsidianBg = Color(0xFF0C2029)
    var SurfaceGlass = Color(0xF2102A33)
    var SurfaceElevated = Color(0xFF173845)
    var MintPrimary = Color(0xFFFFC531)
    var MintBright = Color(0xFF5ED6C5)
    var InkOnMint = Color(0xFF102A33)
    var WorkspaceTextPrimary = Color.White
    var WorkspaceTextSecondary = Color(0xFFC7DEE8)
    var WorkspaceTextMuted = Color(0xFF93B2BF)
    var WorkspaceBorder = Color(0xFF102A33)

    var StatusActive = Color(0xFF2BB3A3)
    var StatusNew = Color(0xFFFFC531)
    var DangerRed = Color(0xFFD92D20)
    var DangerInk = Color(0xFF8F1D14)

    fun applyPalette(dark: Boolean) {
        if (!dark) {
            CanvasBg = Color(0xFFE9F5F9); SurfaceWhite = Color.White
            SurfaceSand = Color(0xFFD8EEF2); Ink = Color(0xFF102A33)
            Paper = Color.White; HillBlue = Color(0xFFD8EEF2)
            HillCream = Color(0xFFF3EAD2); Shadow = Color(0xFF102A33)
            TextPrimary = Ink; TextSecondary = Color(0xFF4A6572)
            TextMuted = Color(0xFF6E8794)
            Blue = Color(0xFF1D7FB8); Teal = Color(0xFF2BB3A3)
            Sky = Color(0xFFA8D8EA); Orange = Color(0xFFF2542D)
            Yellow = Color(0xFFFFC531); Mint = Color(0xFF5ED6C5)
            TealDeep = Color(0xFF147A6E); TealSoft = Color(0xFFB9EAE2)
            TealBg = Color(0xFFE2F5F1); TealInk = Color(0xFF0B4F45)
            YellowSoft = Color(0xFFFFE3A3); YellowBg = Color(0xFFFFF3D6)
            YellowInk = Ink
            Pink = Orange; PinkSoft = Color(0xFFFFC9B8)
            PinkBg = Color(0xFFFFE9E2); PinkDeep = Color(0xFF9C2B0E)
            Lavender = Sky; LavenderSoft = Color(0xFFD6EEF7)
            LavenderBg = Color(0xFFEAF6FB); LavenderDeep = Color(0xFF14506E)
            OrangeSoft = Color(0xFFFFC9B8); OrangeBg = Color(0xFFFFE9E2)
            OrangeInk = Color(0xFF9C2B0E)
            BorderSubtle = Ink; BorderStrong = Ink
            ObsidianBg = Color(0xFF0C2029)
            SurfaceGlass = Color(0xF2102A33)
            SurfaceElevated = Color(0xFF173845)
            MintPrimary = Yellow; MintBright = Mint; InkOnMint = Ink
            WorkspaceBorder = Ink
            StatusActive = Teal; StatusNew = Yellow
            DangerRed = Color(0xFFD92D20); DangerInk = Color(0xFF8F1D14)
        } else {
            // Gelap: latar navy tinta, kartu lebih gelap dari latar
            // aksen, tile warna akun & kuning tetap jenuh.
            CanvasBg = Color(0xFF0C2029); SurfaceWhite = Color(0xFF173845)
            SurfaceSand = Color(0xFF21485C); Ink = Color(0xFFEAF6FB)
            Paper = Color(0xFF173845); HillBlue = Color(0xFF173845)
            HillCream = Color(0xFF24382E); Shadow = Color(0xFF04141B)
            TextPrimary = Ink; TextSecondary = Color(0xFFC7DEE8)
            TextMuted = Color(0xFF93B2BF)
            Blue = Color(0xFF1D7FB8); Teal = Color(0xFF2BB3A3)
            Sky = Color(0xFF7FB8CC); Orange = Color(0xFFF2542D)
            Yellow = Color(0xFFFFC531); Mint = Color(0xFF5ED6C5)
            TealDeep = Color(0xFF5ED6C5); TealSoft = Color(0xFF1E5A52)
            TealBg = Color(0xFF123B3A); TealInk = Color(0xFFB9EAE2)
            YellowSoft = Color(0xFF6B5518); YellowBg = Color(0xFF4A3A0E)
            YellowInk = Color(0xFFFFE3A3)
            Pink = Orange; PinkSoft = Color(0xFF6E2A18)
            PinkBg = Color(0xFF4A2115); PinkDeep = Color(0xFFFFC9B8)
            Lavender = Sky; LavenderSoft = Color(0xFF21485C)
            LavenderBg = Color(0xFF14303F); LavenderDeep = Color(0xFFA8D8EA)
            OrangeSoft = Color(0xFF6E2A18); OrangeBg = Color(0xFF4A2115)
            OrangeInk = Color(0xFFFFC9B8)
            BorderSubtle = Ink; BorderStrong = Ink
            ObsidianBg = Color(0xFF0C2029)
            SurfaceGlass = Color(0xF2173845)
            SurfaceElevated = Color(0xFF21485C)
            MintPrimary = Yellow; MintBright = Mint; InkOnMint = OnAccent
            WorkspaceBorder = Ink
            StatusActive = Teal; StatusNew = Yellow
            DangerRed = Color(0xFFFF6B5E); DangerInk = Color(0xFFFFC9B8)
        }
    }
}

private fun museLightColorScheme() = lightColorScheme(
    primary = MuseColors.Blue,
    onPrimary = Color.White,
    primaryContainer = MuseColors.Yellow,
    onPrimaryContainer = MuseColors.OnAccent,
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

private fun museDarkColorScheme() = darkColorScheme(
    primary = MuseColors.Blue,
    onPrimary = Color.White,
    primaryContainer = MuseColors.Yellow,
    onPrimaryContainer = MuseColors.OnAccent,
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
    onError = Color(0xFF102A33)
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
    mode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MuseColors.applyPalette(dark)
    key(dark) {
        MaterialTheme(
            colorScheme = if (dark) {
                museDarkColorScheme()
            } else {
                museLightColorScheme()
            },
            typography = MuseTypography,
            shapes = MuseShapes,
            content = content
        )
    }
}

/**
 * Bayangan keras offset tinta 3dp ke kanan-bawah, tanpa blur.
 * Hanya digambar di luar batas komponen (persegi offset dikurangi
 * persegi komponen): persegi penuh akan tembus lewat area transparan
 * seperti celah label melayang OutlinedTextField dan menutup label
 * dengan blok gelap.
 */
fun Modifier.hardShadow(
    cornerRadius: Dp = 20.dp,
    offset: Dp = 3.dp,
    color: Color = MuseColors.Shadow
): Modifier = drawBehind {
    val o = offset.toPx()
    val r = cornerRadius.toPx()
    val shadowPath = Path().apply {
        fillType = PathFillType.EvenOdd
        addRoundRect(
            RoundRect(
                left = o,
                top = o,
                right = size.width + o,
                bottom = size.height + o,
                cornerRadius = CornerRadius(r, r)
            )
        )
        addRoundRect(
            RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = size.height,
                cornerRadius = CornerRadius(r, r)
            )
        )
    }
    drawPath(shadowPath, color)
}

/**
 * Warna OutlinedTextField bersama (tambah akun, cari akun, pemilih
 * akun, edit label/email): container, label, placeholder, kursor,
 * dan error eksplisit dari palet aktif agar terbaca di mode terang
 * maupun gelap, tidak bergantung default Material.
 */
@Composable
fun museOutlinedTextFieldColors(): TextFieldColors =
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MuseColors.SurfaceWhite,
        unfocusedContainerColor = MuseColors.SurfaceWhite,
        disabledContainerColor = MuseColors.SurfaceSand,
        errorContainerColor = MuseColors.SurfaceWhite,
        focusedBorderColor = MuseColors.Ink,
        unfocusedBorderColor = MuseColors.Ink,
        disabledBorderColor = MuseColors.TextMuted,
        errorBorderColor = MuseColors.DangerRed,
        focusedTextColor = MuseColors.Ink,
        unfocusedTextColor = MuseColors.Ink,
        disabledTextColor = MuseColors.TextMuted,
        errorTextColor = MuseColors.Ink,
        focusedLabelColor = MuseColors.Ink,
        unfocusedLabelColor = MuseColors.TextSecondary,
        disabledLabelColor = MuseColors.TextMuted,
        errorLabelColor = MuseColors.DangerInk,
        focusedPlaceholderColor = MuseColors.TextMuted,
        unfocusedPlaceholderColor = MuseColors.TextMuted,
        disabledPlaceholderColor = MuseColors.TextMuted,
        errorPlaceholderColor = MuseColors.TextMuted,
        focusedSupportingTextColor = MuseColors.TextSecondary,
        unfocusedSupportingTextColor = MuseColors.TextSecondary,
        disabledSupportingTextColor = MuseColors.TextMuted,
        errorSupportingTextColor = MuseColors.DangerInk,
        cursorColor = MuseColors.Ink,
        errorCursorColor = MuseColors.DangerRed,
        focusedLeadingIconColor = MuseColors.Ink,
        unfocusedLeadingIconColor = MuseColors.Ink,
        disabledLeadingIconColor = MuseColors.TextMuted,
        errorLeadingIconColor = MuseColors.Ink,
        focusedTrailingIconColor = MuseColors.TextMuted,
        unfocusedTrailingIconColor = MuseColors.TextMuted,
        disabledTrailingIconColor = MuseColors.TextMuted,
        errorTrailingIconColor = MuseColors.TextMuted
    )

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
