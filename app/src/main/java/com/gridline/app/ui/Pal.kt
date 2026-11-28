package com.gridline.app.ui

import android.content.Context
import android.graphics.Typeface

/** Bright course palette: each colour has a darker "lip" for the 3D look. */
object Pal {
    const val GREEN = 0xFF5BC236.toInt()
    const val GREEN_LIP = 0xFF46A020.toInt()
    const val GREEN_BG = 0xFFDDF6CC.toInt()
    const val BLUE = 0xFF2CB2F2.toInt()
    const val BLUE_LIP = 0xFF1F94CC.toInt()
    const val ORANGE = 0xFFFF9F1C.toInt()
    const val ORANGE_LIP = 0xFFE07F00.toInt()
    const val PURPLE = 0xFFA66CFF.toInt()
    const val PURPLE_LIP = 0xFF8247E5.toInt()
    const val RED = 0xFFFF5A5F.toInt()
    const val RED_LIP = 0xFFD93A40.toInt()
    const val RED_BG = 0xFFFFE1E1.toInt()
    const val GOLD = 0xFFFFC93C.toInt()
    const val GOLD_LIP = 0xFFE3A600.toInt()
    const val YELLOW_BG = 0xFFFFF2C4.toInt()
    const val YELLOW_TEXT = 0xFFB98900.toInt()
    const val GREY = 0xFFE5E5E5.toInt()
    const val GREY_LIP = 0xFFCDCDCD.toInt()
    const val TEXT = 0xFF3C3C3C.toInt()
    const val MUTED = 0xFF8F8F8F.toInt()
    const val BORDER = 0xFFE5E5E5.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val INK = 0xFF2B2B2B.toInt()

    fun lip(face: Int) = when (face) {
        GREEN -> GREEN_LIP
        BLUE -> BLUE_LIP
        ORANGE -> ORANGE_LIP
        PURPLE -> PURPLE_LIP
        RED -> RED_LIP
        GOLD -> GOLD_LIP
        WHITE -> BORDER
        else -> GREY_LIP
    }

    val heavy: Typeface by lazy { Typeface.create("sans-serif-black", Typeface.NORMAL) }
    val bold: Typeface by lazy { Typeface.create("sans-serif", Typeface.BOLD) }

    fun dp(c: Context, v: Float) = v * c.resources.displayMetrics.density
}
