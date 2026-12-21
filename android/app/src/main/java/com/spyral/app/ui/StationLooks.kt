package com.spyral.app.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.core.graphics.PathParser

/** A station's own picture when Spotify has none: a colored square with a 24 x 24 icon drawn as a 2-unit line. */
data class StationLook(val background: Int, val ink: Int, val iconPath: String)

/** The same looks as the PC (`src/stationLooks.ts`), in the same order. */
private val stationLooks = listOf(
    StationLook(0xFFF0997B.toInt(), 0xFF4A1B0C.toInt(), "M12 3c1 3.5 5.5 5.5 5.5 10.5a5.5 5.5 0 0 1-11 0c0-2 1-3.5 2-4.5.3 1.5 1 2.3 2 2.5C10 8.5 10.5 5.5 12 3z"),
    StationLook(0xFFFAC775.toInt(), 0xFF412402.toInt(), "M9 17.5V6l10-2v11.5M9 17.5a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0zM19 15.5a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0z"),
    StationLook(0xFF85B7EB.toInt(), 0xFF042C53.toInt(), "M12 3.5l2.6 5.4 5.9.8-4.3 4.1 1 5.9L12 16.9l-5.2 2.8 1-5.9L3.5 9.7l5.9-.8z"),
    StationLook(0xFFAFA9EC.toInt(), 0xFF26215C.toInt(), "M4 9h16v10H4zM7 9l9-5M11 14a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM14 12.5h3M14 15.5h3"),
)

fun lookFor(index: Int): StationLook = stationLooks[Math.floorMod(index, stationLooks.size)]

/** A station's own picture, drawn: its look's color with the icon in the middle. */
class LookDrawable(look: StationLook) : Drawable() {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.background }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = look.ink
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val icon: Path? = try {
        PathParser.createPathFromPathData(look.iconPath)
    } catch (_: RuntimeException) {
        null
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.drawRect(b, bg)
        val path = icon ?: return
        // The icon is half the square, centered, like the PC tile.
        val side = b.width() / 2f
        val scale = side / 24f
        val m = Matrix().apply {
            setScale(scale, scale)
            postTranslate(b.left + (b.width() - side) / 2f, b.top + (b.height() - side) / 2f)
        }
        val p = Path(path).apply { transform(m) }
        ink.strokeWidth = 2f * scale
        canvas.drawPath(p, ink)
    }

    override fun setAlpha(alpha: Int) {
        bg.alpha = alpha
        ink.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bg.colorFilter = colorFilter
        ink.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
