package app.opentv.ui.startup

import androidx.compose.ui.graphics.Path

/** Exact geometry from the existing Zeno guide/player mark and ic_opentv_logo vector. */
internal fun zenoCrescentPath(s: Float) = Path().apply {
    moveTo(48*s, 6*s)
    cubicTo(12*s, -8*s, -8*s, 30*s, 6*s, 54*s)
    cubicTo(18*s, 72*s, 45*s, 66*s, 54*s, 48*s)
    cubicTo(25*s, 65*s, 13*s, 32*s, 33*s, 18*s)
    cubicTo(41*s, 12*s, 49*s, 16*s, 54*s, 22*s)
    cubicTo(51*s, 13*s, 50*s, 10*s, 48*s, 6*s)
    close()
}
