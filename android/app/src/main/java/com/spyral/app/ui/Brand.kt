package com.spyral.app.ui

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.spyral.app.R

/** Spyral's look, the same as the PC: the "Pulso" colors and the Barlow fonts. */
object Brand {
    const val RED = 0xFFFF3B5C.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val GRAPHITE = 0xFF16161A.toInt()
    const val GRAY = 0xFF3A3A44.toInt()

    /** Secondary text, as in the PC strip. */
    const val MUTED = 0xFFA8A8B3.toInt()

    /** Thin dividers inside graphite panels. */
    const val LINE = 0xFF2C2C33.toInt()

    /** Barlow, for everything that is not a station or song name. `weight`: 400, 500 or 600. */
    fun body(ctx: Context, weight: Int): Typeface = font(
        ctx,
        when {
            weight >= 600 -> R.font.barlow_semibold
            weight >= 500 -> R.font.barlow_medium
            else -> R.font.barlow_regular
        },
    )

    /** Barlow Condensed, for station and song names (Bahnschrift's narrow look on the PC). `weight`: 500 or 600. */
    fun names(ctx: Context, weight: Int): Typeface =
        font(ctx, if (weight >= 600) R.font.barlow_condensed_semibold else R.font.barlow_condensed_medium)

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    private fun font(ctx: Context, id: Int): Typeface = ResourcesCompat.getFont(ctx, id) ?: Typeface.DEFAULT
}
