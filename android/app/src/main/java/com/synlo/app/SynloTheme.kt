package com.synlo.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.abs

@Immutable
data class SynloPalette(
    val id: String,
    val name: String,
    val tagline: String,
    val isDark: Boolean,
    val bgVoid: Color,
    val bgGlass: Color,
    val bgCard: Color,
    val bgElevated: Color,
    val borderGlass: Color,
    val borderGlow: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val accentTertiary: Color,
    val onAccent: Color,
    val bubbleSentStart: Color,
    val bubbleSentEnd: Color,
    val onBubbleSent: Color,
    val bubbleReceived: Color,
    val onBubbleReceived: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val emeraldLive: Color,
    val seenTick: Color,
    val deliveredTick: Color,
    val dangerRed: Color,
    val dangerSoft: Color,
    val avatarPalettes: List<List<Color>>
) {
    val brandGradient: Brush
        get() = Brush.linearGradient(listOf(accentPrimary, accentSecondary, accentTertiary))

    val bubbleSentBrush: Brush
        get() = Brush.linearGradient(listOf(bubbleSentStart, bubbleSentEnd))

    val lightCatcherBorder: Brush
        get() = Brush.linearGradient(
            listOf(
                if (isDark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.85f),
                accentTertiary.copy(alpha = if (isDark) 0.24f else 0.34f),
                if (isDark) Color.White.copy(alpha = 0.05f) else borderGlass
            )
        )

    fun avatarBrushFor(seed: String): Brush {
        val idx = abs(seed.hashCode()) % avatarPalettes.size
        return Brush.linearGradient(avatarPalettes[idx])
    }
}

object SynloThemes {
    val ObsidianNeon = SynloPalette(
        id = "obsidian_neon",
        name = "Obsidian Neon",
        tagline = "Signature deep indigo & cyber cyan",
        isDark = true,
        bgVoid = Color(0xFF05070D),
        bgGlass = Color(0xCC101626),
        bgCard = Color(0xE6141C30),
        bgElevated = Color(0xFF1B253E),
        borderGlass = Color(0x476378A8),
        borderGlow = Color(0x8838BDF8),
        accentPrimary = Color(0xFF4F46E5),
        accentSecondary = Color(0xFF7C3AED),
        accentTertiary = Color(0xFF38BDF8),
        onAccent = Color(0xFFFFFFFF),
        bubbleSentStart = Color(0xFF4F46E5),
        bubbleSentEnd = Color(0xFF6366F1),
        onBubbleSent = Color(0xFFFFFFFF),
        bubbleReceived = Color(0xFF1B253E),
        onBubbleReceived = Color(0xFFF8FAFC),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFFCBD5E1),
        textMuted = Color(0xFF8A99B8),
        emeraldLive = Color(0xFF22C55E),
        seenTick = Color(0xFFC084FC),
        deliveredTick = Color(0xFFCBD5E1),
        dangerRed = Color(0xFFDC2626),
        dangerSoft = Color(0xFFF87171),
        avatarPalettes = listOf(
            listOf(Color(0xFF4F46E5), Color(0xFF38BDF8)),
            listOf(Color(0xFF7C3AED), Color(0xFFEC4899)),
            listOf(Color(0xFF0284C7), Color(0xFF2DD4BF)),
            listOf(Color(0xFF6366F1), Color(0xFFA855F7)),
            listOf(Color(0xFF0EA5E9), Color(0xFF818CF8))
        )
    )

    val CyberEmerald = SynloPalette(
        id = "cyber_emerald",
        name = "Cyber Emerald",
        tagline = "Stealth carbon & bio-mint glow",
        isDark = true,
        bgVoid = Color(0xFF040A08),
        bgGlass = Color(0xCC0B1A15),
        bgCard = Color(0xE60E221B),
        bgElevated = Color(0xFF153128),
        borderGlass = Color(0x4D34D399),
        borderGlow = Color(0x882DD4BF),
        accentPrimary = Color(0xFF059669),
        accentSecondary = Color(0xFF0D9488),
        accentTertiary = Color(0xFF34D399),
        onAccent = Color(0xFFFFFFFF),
        bubbleSentStart = Color(0xFF059669),
        bubbleSentEnd = Color(0xFF0D9488),
        onBubbleSent = Color(0xFFFFFFFF),
        bubbleReceived = Color(0xFF153128),
        onBubbleReceived = Color(0xFFECFDF5),
        textPrimary = Color(0xFFECFDF5),
        textSecondary = Color(0xFFA7F3D0),
        textMuted = Color(0xFF6EE7B7),
        emeraldLive = Color(0xFF4ADE80),
        seenTick = Color(0xFF2DD4BF),
        deliveredTick = Color(0xFFD1FAE5),
        dangerRed = Color(0xFFDC2626),
        dangerSoft = Color(0xFFF87171),
        avatarPalettes = listOf(
            listOf(Color(0xFF059669), Color(0xFF2DD4BF)),
            listOf(Color(0xFF0D9488), Color(0xFF38BDF8)),
            listOf(Color(0xFF10B981), Color(0xFF84CC16)),
            listOf(Color(0xFF047857), Color(0xFF34D399))
        )
    )

    val CrimsonNova = SynloPalette(
        id = "crimson_nova",
        name = "Crimson Nova",
        tagline = "Volcanic obsidian & neon rose",
        isDark = true,
        bgVoid = Color(0xFF0A0508),
        bgGlass = Color(0xCC1B0D14),
        bgCard = Color(0xE6221019),
        bgElevated = Color(0xFF301725),
        borderGlass = Color(0x4DF43F5E),
        borderGlow = Color(0x88FB7185),
        accentPrimary = Color(0xFFE11D48),
        accentSecondary = Color(0xFF9333EA),
        accentTertiary = Color(0xFFFB7185),
        onAccent = Color(0xFFFFFFFF),
        bubbleSentStart = Color(0xFFE11D48),
        bubbleSentEnd = Color(0xFFBE185D),
        onBubbleSent = Color(0xFFFFFFFF),
        bubbleReceived = Color(0xFF301725),
        onBubbleReceived = Color(0xFFFFF1F2),
        textPrimary = Color(0xFFFFF1F2),
        textSecondary = Color(0xFFFECDD3),
        textMuted = Color(0xFFC08A9B),
        emeraldLive = Color(0xFF22C55E),
        seenTick = Color(0xFFFDA4AF),
        deliveredTick = Color(0xFFFECDD3),
        dangerRed = Color(0xFFDC2626),
        dangerSoft = Color(0xFFF87171),
        avatarPalettes = listOf(
            listOf(Color(0xFFE11D48), Color(0xFFFB7185)),
            listOf(Color(0xFF9333EA), Color(0xFFF43F5E)),
            listOf(Color(0xFFBE123C), Color(0xFFF97316)),
            listOf(Color(0xFFDB2777), Color(0xFFA855F7))
        )
    )

    val SolarisOnyx = SynloPalette(
        id = "solaris_onyx",
        name = "Solaris Onyx",
        tagline = "Midnight carbon & liquid gold",
        isDark = true,
        bgVoid = Color(0xFF080705),
        bgGlass = Color(0xCC18140E),
        bgCard = Color(0xE6201A11),
        bgElevated = Color(0xFF2C2316),
        borderGlass = Color(0x4DF59E0B),
        borderGlow = Color(0x88FBBF24),
        accentPrimary = Color(0xFFD97706),
        accentSecondary = Color(0xFFB45309),
        accentTertiary = Color(0xFFFBBF24),
        onAccent = Color(0xFF140D02),
        bubbleSentStart = Color(0xFFD97706),
        bubbleSentEnd = Color(0xFFB45309),
        onBubbleSent = Color(0xFFFFFBEB),
        bubbleReceived = Color(0xFF2C2316),
        onBubbleReceived = Color(0xFFFFFBEB),
        textPrimary = Color(0xFFFFFBEB),
        textSecondary = Color(0xFFFDE68A),
        textMuted = Color(0xFFB9A684),
        emeraldLive = Color(0xFF22C55E),
        seenTick = Color(0xFFFDE047),
        deliveredTick = Color(0xFFE5D5B5),
        dangerRed = Color(0xFFDC2626),
        dangerSoft = Color(0xFFF87171),
        avatarPalettes = listOf(
            listOf(Color(0xFFD97706), Color(0xFFFBBF24)),
            listOf(Color(0xFFB45309), Color(0xFFF59E0B)),
            listOf(Color(0xFFEA580C), Color(0xFFFACC15)),
            listOf(Color(0xFFCA8A04), Color(0xFFFDE047))
        )
    )

    val ArcticTitanium = SynloPalette(
        id = "arctic_titanium",
        name = "Arctic Titanium",
        tagline = "Frosted daylight & sapphire optics",
        isDark = false,
        bgVoid = Color(0xFFEEF3FA),
        bgGlass = Color(0xEBFFFFFF),
        bgCard = Color(0xF5FFFFFF),
        bgElevated = Color(0xFFE2E8F0),
        borderGlass = Color(0x5594A3B8),
        borderGlow = Color(0xAA2563EB),
        accentPrimary = Color(0xFF2563EB),
        accentSecondary = Color(0xFF4F46E5),
        accentTertiary = Color(0xFF0284C7),
        onAccent = Color(0xFFFFFFFF),
        bubbleSentStart = Color(0xFF2563EB),
        bubbleSentEnd = Color(0xFF4F46E5),
        onBubbleSent = Color(0xFFFFFFFF),
        bubbleReceived = Color(0xFFFFFFFF),
        onBubbleReceived = Color(0xFF0F172A),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF334155),
        textMuted = Color(0xFF64748B),
        emeraldLive = Color(0xFF16A34A),
        seenTick = Color(0xFF38BDF8),
        deliveredTick = Color(0xFFE2E8F0),
        dangerRed = Color(0xFFDC2626),
        dangerSoft = Color(0xFFE11D48),
        avatarPalettes = listOf(
            listOf(Color(0xFF2563EB), Color(0xFF0EA5E9)),
            listOf(Color(0xFF4F46E5), Color(0xFF7C3AED)),
            listOf(Color(0xFF0284C7), Color(0xFF14B8A6)),
            listOf(Color(0xFF3B82F6), Color(0xFF6366F1))
        )
    )

    val all: List<SynloPalette> = listOf(
        ObsidianNeon,
        CyberEmerald,
        CrimsonNova,
        SolarisOnyx,
        ArcticTitanium
    )

    fun byId(id: String?): SynloPalette =
        all.firstOrNull { it.id == id } ?: ObsidianNeon
}

val LocalSynloPalette = staticCompositionLocalOf { SynloThemes.ObsidianNeon }

object SynloTheme {
    val colors: SynloPalette
        @Composable
        get() = LocalSynloPalette.current
}

@Composable
fun ProvideSynloTheme(
    palette: SynloPalette,
    content: @Composable () -> Unit
) {
    val m3Scheme = if (palette.isDark) {
        darkColorScheme(
            primary = palette.accentPrimary,
            onPrimary = palette.onAccent,
            secondary = palette.accentTertiary,
            background = palette.bgVoid,
            onBackground = palette.textPrimary,
            surface = palette.bgCard,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.bgElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.borderGlass,
            error = palette.dangerSoft
        )
    } else {
        lightColorScheme(
            primary = palette.accentPrimary,
            onPrimary = palette.onAccent,
            secondary = palette.accentTertiary,
            background = palette.bgVoid,
            onBackground = palette.textPrimary,
            surface = palette.bgCard,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.bgElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.borderGlass,
            error = palette.dangerSoft
        )
    }
    CompositionLocalProvider(LocalSynloPalette provides palette) {
        MaterialTheme(
            colorScheme = m3Scheme,
            content = content
        )
    }
}
