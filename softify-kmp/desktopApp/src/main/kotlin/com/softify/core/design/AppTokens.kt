package com.softify.core.design

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Exact design tokens mirrored from DESIGN.md (Classic AMOLED & Aurora Glass).
 */
@Immutable
data class AppTokens(
    val isGlass: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceHighlight: Color,
    val card: Color,
    val cardHover: Color,
    val glass: Color,
    val glassSurface: Color,
    val glassBorder: Color,
    val accent: Color,
    val accentViolet: Color,
    val accentCyan: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val divider: Color,
    val error: Color,
) {
    companion object {
        val ClassicAmoled = AppTokens(
            isGlass = false,
            background = Color(0xFF000000),
            surface = Color(0xFF0B0C0E),
            surfaceElevated = Color(0xFF1E2025),
            surfaceHighlight = Color(0xFF25272E),
            card = Color(0xFF16171B),
            cardHover = Color(0xFF22242A),
            glass = Color(0xCC16171B),
            glassSurface = Color(0x1AFFFFFF),
            glassBorder = Color(0x1FFFFFFF),
            accent = Color(0xFFED5564),
            accentViolet = Color(0xFFB388FF),
            accentCyan = Color(0xFF60A5FA),
            textPrimary = Color(0xFFE6E1E5),
            textSecondary = Color(0xFF938F99),
            textMuted = Color(0xFF5F5D66),
            divider = Color(0x1FFFFFFF),
            error = Color(0xFFFF5449),
        )

        val AuroraGlass = AppTokens(
            isGlass = true,
            background = Color(0xFF0E0E11),
            surface = Color(0xFF16161A),
            surfaceElevated = Color(0xFF1C1C22),
            surfaceHighlight = Color(0xFF24242B),
            card = Color(0x6616161C),
            cardHover = Color(0x8022222A),
            glass = Color(0x4016161C),
            glassSurface = Color(0xCC141418),
            glassBorder = Color(0x1FFFFFFF),
            accent = Color(0xFFED5564),
            accentViolet = Color(0xFFB388FF),
            accentCyan = Color(0xFF60A5FA),
            textPrimary = Color(0xFFF4F4F6),
            textSecondary = Color(0xFFA1A1AA),
            textMuted = Color(0xFF71717A),
            divider = Color(0x14FFFFFF),
            error = Color(0xFFF87171),
        )
    }
}
