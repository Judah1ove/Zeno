/*
 * This file is part of OpenTV.
 * Copyright (C) 2026 The OpenTV Contributors
 * Licensed under the GNU General Public License v3.0 or later.
 */
package app.opentv.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * A deliberately dark, low-chroma palette.
 *
 * This is a living-room app: it is looked at in a dark room, from three metres away, often
 * for hours. Bright surfaces and saturated accents that read well on a phone in daylight are
 * actively unpleasant on a 55" panel at night, so everything here is anchored near-black with
 * a single restrained accent used only for focus and selection.
 */
private val Accent = Color(0xFF39CEFF)
private val AccentDim = Color(0xFF07559A)

private val DarkScheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF0A0C14),
    primaryContainer = AccentDim,
    onPrimaryContainer = Color(0xFFE6EAFF),
    secondary = Color(0xFF9AA3C0),
    background = Color(0xFF020D16),
    onBackground = Color(0xFFE8EAF0),
    surface = Color(0xFF081D30),
    onSurface = Color(0xFFE8EAF0),
    surfaceVariant = Color(0xFF10273B),
    onSurfaceVariant = Color(0xFFB8C9E4),
    outline = Color(0xFF2B465E),
    outlineVariant = Color(0xFF203B52),
    surfaceDim = Color(0xFF020D16), surfaceBright = Color(0xFF17344B),
    surfaceContainerLowest = Color(0xFF03101D), surfaceContainerLow = Color(0xFF071B2C),
    surfaceContainer = Color(0xFF0A2033), surfaceContainerHigh = Color(0xFF0D263C),
    surfaceContainerHighest = Color(0xFF123149),
    secondaryContainer = Color(0xFF103653), onSecondaryContainer = Color(0xFFDCEBFA),
    tertiary = Color(0xFF77BFF8), tertiaryContainer = Color(0xFF0E3658), onTertiaryContainer = Color.White,
    inverseSurface = Color(0xFF0D263C), inverseOnSurface = Color.White,
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF1A0505),
)

/**
 * Light mode for anyone who wants it. By default TV boxes stay dark (a white living-room
 * screen at night is nobody's friend) — that default lives at the call site, so a user who
 * explicitly picks Light in settings gets it on any device.
 */
private val LightScheme = lightColorScheme(
    primary = Color(0xFF3B4FCC),
    onPrimary = Color.White,
    background = Color(0xFFFBFBFE),
    onBackground = Color(0xFF13141A),
    surface = Color.White,
    onSurface = Color(0xFF13141A),
    surfaceVariant = Color(0xFFEEF0F6),
    onSurfaceVariant = Color(0xFF4A4F60),
    outline = Color(0xFFD3D7E2),
)

/** Scaled up from the Material defaults: ten-foot viewing needs bigger text than a phone. */
private val OpenTvTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun OpenTvTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    uiSize: app.opentv.core.AppSettings.UiSize = app.opentv.core.AppSettings.UiSize.REGULAR,
    content: @Composable () -> Unit,
) {
    ZenoUiDensity(uiSize) { MaterialTheme(
        colorScheme = appColorScheme(),
        typography = OpenTvTypography,
        content = content,
    ) }
}

/** Material controls, dialogs, onboarding, VOD, recordings and Settings use this same palette. */
@Composable
internal fun appColorScheme(): androidx.compose.material3.ColorScheme {
    val p=ThemeRuntime.palette
    if(p.midnight) return DarkScheme
    val base=if(p.light) lightColorScheme() else darkColorScheme()
    return base.copy(primary=p.accent,onPrimary=if(p.light) Color(0xFF001345) else Color.Black,
        primaryContainer=p.selection,onPrimaryContainer=p.selectionText,
        secondary=p.accent,onSecondary=p.selectionText,secondaryContainer=p.panel,onSecondaryContainer=p.text,
        tertiary=p.accent,onTertiary=p.selectionText,tertiaryContainer=p.panel,onTertiaryContainer=p.text,
        background=p.background,onBackground=p.text,surface=p.panel,onSurface=p.text,
        surfaceVariant=androidx.compose.ui.graphics.lerp(p.panel,p.accent,.06f),onSurfaceVariant=p.muted,
        outline=p.line,outlineVariant=p.line,surfaceDim=p.background,surfaceBright=p.panel,
        surfaceContainerLowest=p.background,surfaceContainerLow=p.panel,surfaceContainer=p.panel,
        surfaceContainerHigh=p.panel,surfaceContainerHighest=p.panel,inverseSurface=p.selection,inverseOnSurface=p.selectionText)
}
