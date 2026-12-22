package com.zion.physicalkeypro

import android.content.SharedPreferences
import android.graphics.Typeface

/** Color theme for the on-screen bar and panels. */
data class KeyTheme(
    val name: String,
    val bg: Int,        // bar + panel background
    val bgActive: Int,  // selected tab
    val fg: Int,        // main text
    val muted: Int,     // hints (language name, key letters)
    val accent: Int,    // #? button, highlights
)

/** A font choice: label shown in settings + Android font family name. */
data class KeyFont(val label: String, val family: String?)

/**
 * Current look of the keyboard. Loaded from settings; views read it when they're built.
 * Add themes, accents or fonts by extending the lists below.
 */
object Style {
    /** Index of the theme that follows the phone's dark/light mode. */
    const val AUTO = 0

    val THEMES = listOf(
        KeyTheme("Auto (dark/light)", 0, 0, 0, 0, 0), // resolved to Dark or Light at load time
        KeyTheme("Dark", 0xFF1C1C1E.toInt(), 0xFF3A3A3C.toInt(), 0xFFF2F2F7.toInt(), 0xFF8E8E93.toInt(), 0xFF0A84FF.toInt()),
        KeyTheme("Light", 0xFFF2F2F7.toInt(), 0xFFD1D1D6.toInt(), 0xFF1C1C1E.toInt(), 0xFF6E6E73.toInt(), 0xFF007AFF.toInt()),
        KeyTheme("AMOLED black", 0xFF000000.toInt(), 0xFF262626.toInt(), 0xFFFFFFFF.toInt(), 0xFF7A7A7A.toInt(), 0xFF30D158.toInt()),
        KeyTheme("Navy", 0xFF0F1B2D.toInt(), 0xFF1F3550.toInt(), 0xFFE6EEF8.toInt(), 0xFF8094AD.toInt(), 0xFF5AC8FA.toInt()),
        KeyTheme("Titan red", 0xFF161616.toInt(), 0xFF3A1D1B.toInt(), 0xFFF5F5F5.toInt(), 0xFF8E8E93.toInt(), 0xFFD9352B.toInt()),
        KeyTheme("Neon", 0xFF07070F.toInt(), 0xFF2A0F3D.toInt(), 0xFF00F5FF.toInt(), 0xFFB026FF.toInt(), 0xFFFF2BD6.toInt()),
        KeyTheme("Paper", 0xFFFAF6EE.toInt(), 0xFFE8E0D0.toInt(), 0xFF2B2620.toInt(), 0xFF7A6F62.toInt(), 0xFFB4532A.toInt()),
    )
    private val DARK get() = THEMES[1]
    private val LIGHT get() = THEMES[2]

    /** Accent override swatches. 0 = use the theme's own accent. */
    val ACCENTS = listOf(
        0, 0xFF0A84FF.toInt(), 0xFF30D158.toInt(), 0xFFFF9F0A.toInt(), 0xFFFF375F.toInt(),
        0xFFBF5AF2.toInt(), 0xFF64D2FF.toInt(), 0xFFD9352B.toInt(), 0xFFFFD60A.toInt(),
    )

    val FONTS = listOf(
        KeyFont("System default", null),
        KeyFont("Sans", "sans-serif"),
        KeyFont("Sans medium", "sans-serif-medium"),
        KeyFont("Sans light", "sans-serif-light"),
        KeyFont("Condensed", "sans-serif-condensed"),
        KeyFont("Serif", "serif"),
        KeyFont("Monospace", "monospace"),
            )

    val SIZES = listOf("Small" to 0.85f, "Medium" to 1.0f, "Large" to 1.2f)

    // ----- current values -----
    var theme: KeyTheme = THEMES[1]; private set
    var accent: Int = THEMES[1].accent; private set
    /** True for Neon: text gets a soft glow. */
    val glow get() = theme.name == "Neon"
    var typeface: Typeface = Typeface.DEFAULT; private set
    var scale: Float = 1f; private set

    val bg get() = theme.bg
    val bgActive get() = theme.bgActive
    val fg get() = theme.fg
    val muted get() = theme.muted
    val accent get() = theme.accent
    val bold: Typeface get() = Typeface.create(typeface, Typeface.BOLD)

    /** [nightMode]: is the phone currently in dark mode (used by the Auto theme). */
    fun load(prefs: SharedPreferences, nightMode: Boolean) {
        val idx = prefs.getInt(K_THEME, AUTO)
        theme = if (idx == AUTO) (if (nightMode) DARK else LIGHT) else THEMES.getOrElse(idx) { DARK }
        val custom = prefs.getInt(K_ACCENT, 0)
        accent = if (custom != 0) custom else theme.accent
        val font = FONTS.getOrElse(prefs.getInt(K_FONT, 0)) { FONTS[0] }
        typeface = font.family?.let { Typeface.create(it, Typeface.NORMAL) } ?: Typeface.DEFAULT
        scale = SIZES.getOrElse(prefs.getInt(K_SIZE, 1)) { SIZES[1] }.second
    }

    const val K_THEME = "style_theme"
    const val K_ACCENT = "style_accent"
    const val K_FONT = "style_font"
    const val K_SIZE = "style_size"
    /** Bumped on every change so the keyboard knows to rebuild its views. */
    const val K_VERSION = "style_version"

    fun save(prefs: SharedPreferences, key: String, value: Int, nightMode: Boolean) {
        prefs.edit().putInt(key, value).putInt(K_VERSION, prefs.getInt(K_VERSION, 0) + 1).apply()
        load(prefs, nightMode)
    }

    fun isNight(context: android.content.Context) =
        (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    /** Apply font, size and (for Neon) glow to a text view. [sp] is the base size before scaling. */
    fun styleText(tv: android.widget.TextView, sp: Float, color: Int = fg, boldFace: Boolean = false) {
        tv.setTextColor(color)
        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp * scale)
        tv.typeface = if (boldFace) bold else typeface
        if (glow) tv.setShadowLayer(10f, 0f, 0f, color) else tv.setShadowLayer(0f, 0f, 0f, 0)
    }
}
