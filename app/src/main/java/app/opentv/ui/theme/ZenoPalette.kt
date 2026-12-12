package app.opentv.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.opentv.core.ThemePreset

/** Shared semantic colors for every app screen, including the guide's distinct color regions. */
internal data class ZenoPalette(
    val preset: ThemePreset,
    val background: Color, val panel: Color, val text: Color, val muted: Color,
    val accent: Color, val line: Color, val selection: Color, val selectionText: Color,
    val grid: Color, val gridText: Color, val channel: Color, val channelText: Color,
    val timeline: List<Color>, val header: List<Color>, val logo: List<Color>,
) {
    val light get() = preset == ThemePreset.LIGHT_BLUE
    val midnight get() = preset == ThemePreset.MIDNIGHT_NAVY
}

internal fun paletteFor(preset: ThemePreset): ZenoPalette {
    val white=Color.White;val black=Color(0xFF101010)
    val originalLogo=listOf(Color(0xFF0055FF),Color(0xFF00C8F4),Color(0xFF9EF8FF))
    val classicLogo=listOf(Color(0xFF0055E8),Color(0xFF58ADF0),Color(0xFFE7F0FF))
    return when(preset) {
        ThemePreset.BLACK_PURPLE,ThemePreset.BLACK_RED -> {
            val accent=if(preset==ThemePreset.BLACK_PURPLE) Color(0xFFC12BFF) else Color(0xFFF02058)
            ZenoPalette(preset,black,Color(0xFF1B1B1F),white,Color(0xFFBCBAC5),accent,Color(0xFF3C3B41),
                lerp(black,accent,.38f),white,Color(0xFF101010),Color(0xFFCDCAD5),black,white,
                listOf(Color(0xFF19191D),black),listOf(black,Color(0xFF161619),black),
                if(preset==ThemePreset.BLACK_PURPLE) listOf(Color(0xFF5200BC),Color(0xFFA321FF),Color(0xFFE6B8FF)) else listOf(Color(0xFFA60020),Color(0xFFF02058),Color(0xFFFFA6AD)))
        }
        ThemePreset.RETRO_BLUE -> ZenoPalette(preset,Color(0xFF052565),Color(0xFF073D91),white,Color(0xFFD2DEEF),Color(0xFF20BFFF),Color(0xFF1478CE),
            Color(0xFF0758FF),white,Color(0xFFCED8E0),Color(0xFF06112B),Color(0xFF073579),white,
            listOf(Color(0xFF0863EF),Color(0xFF00338E)),listOf(Color(0xFF0053D6),Color(0xFF142642),Color(0xFF16222F)),classicLogo)
        ThemePreset.GLOSSY_BLUE -> ZenoPalette(preset,Color(0xFF010A1E),Color(0xFF051C41),white,Color(0xFFBCCFE9),Color(0xFF24D7FF),Color(0xFF3C4659),
            Color(0xFF0056D9),white,Color(0xFF080A0E),Color(0xFFE0E5EF),Color(0xFF080A0E),white,
            listOf(Color(0xFF0A4AA4),Color(0xFF00102F)),listOf(Color(0xFF000B27),Color(0xFF0049DA),Color(0xFF00091F)),originalLogo)
        ThemePreset.LIGHT_BLUE -> ZenoPalette(preset,Color(0xFFE8F7FF),Color(0xFFF7FCFF),Color(0xFF001345),Color(0xFF123879),Color(0xFF00A8F4),Color(0xFF38B8EC),
            Color(0xFFFFD332),Color(0xFF071A3D),Color(0xFF0038B7),white,Color(0xFF002C76),white,
            listOf(Color(0xFF0967F3),Color(0xFF002D96)),listOf(Color(0xFF9CD7FF),Color(0xFFF4FCFF),Color(0xFF52D1F8)),classicLogo)
        ThemePreset.MIDNIGHT_NAVY -> ZenoPalette(preset,Color(0xFF020D16),Color(0xFF081D30),white,Color(0xFFB8C9E4),Color(0xFF45DFFF),Color(0xFF2B4051),
            Color(0xFF07599B),white,Color(0xFF061626),white,Color(0xFF081D30),white,
            listOf(Color(0x660F314A),Color(0x660F314A)),listOf(Color(0xFF020D16),Color(0xFF031323),Color(0xFF03172B),Color(0xFF020D16)),
            originalLogo)
    }
}

/** One application-wide appearance state, initialized from preferences before app composition.
 * Snapshot reads also invalidate cached Canvas paints and modifier draw caches on theme changes. */
internal object ThemeRuntime {
    var palette by mutableStateOf(paletteFor(ThemePreset.BLACK_PURPLE))
        private set
    fun select(preset: ThemePreset) { if(palette.preset!=preset) palette=paletteFor(preset) }

    /** Legacy navy paint tokens on secondary screens inherit the same palette, preserving alpha.
     * Semantic reds/greens/yellows, artwork pixels and video/QR backgrounds are never remapped. */
    fun adapt(color: Color): Color {
        val p=palette
        if(p.midnight || color.alpha==0f) return color
        val r=color.red;val g=color.green;val b=color.blue
        val replacement=when {
            r>.65f && g>.65f && b>.65f -> if(r>.93f && g>.93f && b>.93f) p.text else p.muted
            b>r*1.25f && b>g*.95f -> if(b>.52f) p.accent else p.panel
            r<.15f && g<.2f && b<.25f -> p.background
            else -> return color
        }
        return replacement.copy(alpha=color.alpha)
    }
}
