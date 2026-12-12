package app.opentv.core

/** Stable saved identifiers. No enum ordinal is persisted. */
enum class ThemePreset(val label: String) {
    BLACK_PURPLE("Black/Purple"), BLACK_RED("Black/Red"),
    RETRO_BLUE("Retro Blue/Gray"), GLOSSY_BLUE("Glossy Blue/Black"),
    LIGHT_BLUE("Light Blue/White"), MIDNIGHT_NAVY("Original Midnight Navy")
}
