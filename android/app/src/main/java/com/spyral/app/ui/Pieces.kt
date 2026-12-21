package com.spyral.app.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Small pieces shared by the editor, Configuración and the welcome, in the «Pulso» look. */
internal class Pieces(private val ctx: Context) {
    fun dp(v: Int) = Brand.dp(ctx, v)

    fun text(face: Typeface, sp: Float, color: Int, lines: Int = 1) = TextView(ctx).apply {
        typeface = face
        textSize = sp
        setTextColor(color)
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
    }

    /** Wrapping text for explanations. */
    fun help(s: CharSequence) = TextView(ctx).apply {
        typeface = Brand.body(ctx, 400)
        textSize = 14f
        setTextColor(Brand.MUTED)
        setLineSpacing(0f, 1.2f)
        text = s
    }

    fun back(tap: () -> Unit) = text(Brand.body(ctx, 500), 15f, Brand.WHITE).apply {
        text = "← Volver"
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(48)
        setPadding(0, 0, dp(16), 0)
        setOnClickListener { tap() }
    }

    fun title(s: String) = text(Brand.body(ctx, 600), 22f, Brand.WHITE).apply {
        text = s
        setPadding(0, dp(4), 0, dp(10))
    }

    fun section(s: String) = text(Brand.body(ctx, 600), 15f, Brand.WHITE).apply {
        text = s
        setPadding(0, dp(18), 0, dp(6))
    }

    /** A rounded button: red for the main action, gray for the others. */
    fun pill(s: String, main: Boolean = false, tap: () -> Unit) = text(Brand.body(ctx, 600), 14f, Brand.WHITE).apply {
        text = s
        gravity = Gravity.CENTER
        includeFontPadding = false
        minHeight = dp(40)
        background = GradientDrawable().apply {
            cornerRadius = dp(99).toFloat()
            setColor(if (main) Brand.RED else Brand.GRAY)
        }
        setPadding(dp(16), dp(10), dp(16), dp(10))
        setOnClickListener { if (isEnabled) tap() }
    }

    /** A small text button, like the links under a station's name. */
    fun link(s: String, tap: () -> Unit) = text(Brand.body(ctx, 500), 14f, Brand.WHITE).apply {
        text = s
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(36)
        setPadding(0, 0, dp(18), 0)
        setOnClickListener { if (isEnabled) tap() }
    }

    fun field(hint: String) = EditText(ctx).apply {
        this.hint = hint
        typeface = Brand.body(ctx, 400)
        textSize = 15f
        setTextColor(Brand.WHITE)
        setHintTextColor(Brand.MUTED)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_URI
        background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(0xFF202026.toInt())
            setStroke(dp(1), Brand.LINE)
        }
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }

    fun problem() = TextView(ctx).apply {
        typeface = Brand.body(ctx, 500)
        textSize = 13f
        setTextColor(Brand.RED)
        visibility = View.GONE
    }

    fun line() = View(ctx).apply { setBackgroundColor(Brand.LINE) }

    fun wide() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    fun wrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
}

/** Shows `t` as a problem line, or hides it with null. */
internal fun TextView.say(t: String?) {
    text = t ?: ""
    visibility = if (t == null) View.GONE else View.VISIBLE
}

/** Greyed out and not tappable while `on` is false. */
internal fun View.usable(on: Boolean) {
    isEnabled = on
    alpha = if (on) 1f else 0.35f
}
