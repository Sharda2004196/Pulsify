package com.pulsify.app.island

import androidx.annotation.StringRes
import com.pulsify.app.R

/**
 * Island-only colour themes. Kept separate from the app-wide theme/accent settings: those
 * colour the screens, these colour the island itself. All presets are dark so the island's
 * hardcoded white text and icons stay readable.
 */
enum class IslandTheme(
    val key: String,
    val base: Int,
    val border: Int,
    @StringRes val label: Int,
) {
    Obsidian("obsidian", 0xFF000000.toInt(), 0xFF1F1F21.toInt(), R.string.isl_obsidian),
    Evergreen("evergreen", 0xFF0B1712.toInt(), 0xFF1D3A2E.toInt(), R.string.isl_evergreen),
    Graphite("graphite", 0xFF16181A.toInt(), 0xFF34383C.toInt(), R.string.isl_graphite),
    Slate("slate", 0xFF121820.toInt(), 0xFF2B3B50.toInt(), R.string.isl_slate),
    Espresso("espresso", 0xFF1B1410.toInt(), 0xFF3D2C22.toInt(), R.string.isl_espresso),
    Custom("custom", 0xFF000000.toInt(), 0xFF3A3A3A.toInt(), R.string.cust_custom);

    companion object {
        fun from(key: String?): IslandTheme = entries.firstOrNull { it.key == key } ?: Obsidian
    }
}

/**
 * Background finish for the island itself, layered on top of the theme colour and opacity.
 * A real backdrop blur is not possible for an overlay window (it cannot sample what is
 * behind it), so Glass / Acrylic / Blur are simulated with translucency and gradients.
 */
enum class IslandDesign(
    val key: String,
    @StringRes val label: Int,
) {
    Default("default", R.string.design_default),
    Glass("glass", R.string.design_glass),
    Acrylic("acrylic", R.string.design_acrylic),
    Blur("blur", R.string.design_blur);

    companion object {
        fun from(key: String?): IslandDesign = entries.firstOrNull { it.key == key } ?: Default
    }
}
