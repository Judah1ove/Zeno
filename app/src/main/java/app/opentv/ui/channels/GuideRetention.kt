/*
 * This file is part of OpenTV.
 * Copyright (C) 2026 The OpenTV Contributors
 * Licensed under the GNU General Public License v3.0 or later.
 */
package app.opentv.ui.channels

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics

/**
 * False while the Guide stays composed underneath fullscreen live playback. Readers must not
 * request focus, tune, or restore selection while it is false.
 */
val LocalGuideVisible = compositionLocalOf { true }

/**
 * Keeps Home/Guide composed while the fullscreen player is on top, so Back is a visibility
 * flip instead of a full rebuild of the Guide, its lazy rows, logos and accessibility tree.
 *
 * While hidden the subtree draws nothing, exposes no semantics (so accessibility services do
 * not walk an invisible Guide during playback), cannot take focus and swallows stray touches.
 */
@Composable
fun RetainedGuideHost(visible: Boolean, content: @Composable () -> Unit) {
    val dormant = if (visible) Modifier else Modifier
        .clearAndSetSemantics { }
        .focusProperties { canFocus = false }
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }
        .drawWithContent { }
    CompositionLocalProvider(LocalGuideVisible provides visible) {
        Box(Modifier.fillMaxSize().then(dormant)) { content() }
    }
}
