package com.spyral.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.withTranslation
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Points of one arm of Spyral's double spiral (Archimedean, as in the PC's Swirl.tsx). */
fun spiralArm(turns: Double, start: Double, growth: Double, phase: Double, step: Double = 0.08): List<Pair<Float, Float>> {
    val points = mutableListOf<Pair<Float, Float>>()
    var angle = 0.0
    while (angle <= turns * 2 * PI) {
        val r = start + growth * angle
        points += (r * cos(angle + phase)).toFloat() to (r * sin(angle + phase)).toFloat()
        angle += step
    }
    return points
}

/** How far from the center an arm goes: the box it is drawn in must be at least twice this. */
fun spiralReach(points: List<Pair<Float, Float>>): Float =
    points.maxOfOrNull { kotlin.math.hypot(it.first, it.second) } ?: 0f

private fun pathOf(points: List<Pair<Float, Float>>) = Path().apply {
    points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x, y) else lineTo(x, y) }
}

/**
 * The faint double spiral behind the radio (PC values: a 200×200 box, gray #24242B and red #2E1A22
 * arms, stroke 5). Drawn in its bounds; it goes behind the content, never over a picture.
 */
class SwirlDrawable : Drawable() {
    private val gray = pathOf(spiralArm(3.2, 4.0, 4.6, 0.0))
    private val red = pathOf(spiralArm(3.2, 4.0, 4.6, PI))
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val scale = minOf(b.width(), b.height()) / 200f
        canvas.withTranslation(b.exactCenterX(), b.exactCenterY()) {
            scale(scale, scale)
            paint.color = GRAY
            drawPath(gray, paint)
            paint.color = RED
            drawPath(red, paint)
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val GRAY = 0xFF24242B.toInt()
        const val RED = 0xFF2E1A22.toInt()
    }
}

/** The small red spiral next to «Sonando»: it turns while music plays, and stays still with animations off. */
class OnAirView(ctx: Context) : View(ctx) {
    private val points = spiralArm(2.0, 0.5, 1.1, 0.0)
    private val arm = pathOf(points)
    private val reach = spiralReach(points)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        strokeCap = Paint.Cap.ROUND
        color = Brand.RED
    }
    private var spin: ValueAnimator? = null

    var playing = false
        set(value) {
            if (field == value) return
            field = value
            if (value && ValueAnimator.areAnimatorsEnabled()) {
                spin = ValueAnimator.ofFloat(0f, 360f).apply {
                    duration = TURN_MS
                    interpolator = LinearInterpolator()
                    repeatCount = ValueAnimator.INFINITE
                    addUpdateListener { rotation = it.animatedValue as Float }
                    start()
                }
            } else {
                spin?.cancel()
                spin = null
                rotation = 0f
            }
        }

    override fun onDraw(canvas: Canvas) {
        // The whole spiral and its line fit the box, so nothing is cut at the edges.
        val stroke = Brand.dp(context, 2).toFloat()
        val scale = (minOf(width, height) / 2f - stroke) / reach
        paint.strokeWidth = stroke / scale
        canvas.withTranslation(width / 2f, height / 2f) {
            scale(scale, scale)
            drawPath(arm, paint)
        }
    }

    override fun onDetachedFromWindow() {
        playing = false
        super.onDetachedFromWindow()
    }

    private companion object {
        const val TURN_MS = 2_400L
    }
}
