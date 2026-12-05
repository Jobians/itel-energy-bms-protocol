package dev.jt.bmsmonitor.ui

import android.graphics.Typeface

/** Colours and typefaces shared by every screen. Change the look here. */
object Theme {
    // Surfaces: deep navy, with each layer a step lighter.
    val BACKGROUND: Int = 0xFF0A101C.toInt()
    val SURFACE: Int = 0xFF121A2B.toInt()
    val SURFACE_HIGH: Int = 0xFF1A2438.toInt()
    val STROKE: Int = 0xFF222D45.toInt()
    val TRACK: Int = 0xFF263350.toInt()

    // Content
    val TEXT: Int = 0xFFEAF0FA.toInt()
    val MUTED: Int = 0xFF8593AD.toInt()

    // Brand accent (actions, identity) and semantic status colours.
    val ACCENT: Int = 0xFF4CC9F0.toInt()
    val GREEN: Int = 0xFF3DDC97.toInt()
    val AMBER: Int = 0xFFFFB84D.toInt()
    val RED: Int = 0xFFFF6B81.toInt()

    val REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val LIGHT: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
}
