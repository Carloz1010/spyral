package com.spyral.app.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** What the agreement screen asks Spyral to do. */
interface TermsActions {
    fun accept()
    fun decline()
    /** Only while reading it again from Configuración. */
    fun back()
}

/**
 * The user agreement and privacy policy, the same text the PC installer shows. Spotify asks that people
 * accept it; on Android there is no installer screen, so Spyral shows it the first time (and when it changes).
 */
class TermsScreen(private val ctx: Context, text: String, private val actions: TermsActions) {
    private val p = Pieces(ctx)

    private val backLink = p.back { actions.back() }
    private val heading = p.title("Antes de empezar")
    private val intro = p.help("Para usar Spyral, lee y acepta este acuerdo de uso y privacidad. Spotify pide que lo aceptes.")
    private val buttons = LinearLayout(ctx)

    /** `reading`: opened again from Configuración, already accepted: «← Volver» instead of the two buttons. */
    fun show(reading: Boolean) {
        backLink.visibility = if (reading) View.VISIBLE else View.GONE
        buttons.visibility = if (reading) View.GONE else View.VISIBLE
        intro.visibility = if (reading) View.GONE else View.VISIBLE
        heading.text = if (reading) "Acuerdo de uso y privacidad" else "Antes de empezar"
    }

    val view: View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(p.dp(18), p.dp(14), p.dp(18), p.dp(14))
        addView(backLink, p.wrap())
        addView(heading)
        addView(intro)
        addView(ScrollView(ctx).apply {
            addView(TextView(ctx).apply {
                this.text = shownTerms(text)
                typeface = Brand.body(ctx, 400)
                textSize = 13f
                setTextColor(Brand.WHITE)
                setLineSpacing(0f, 1.25f)
                setTextIsSelectable(true)
            })
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = p.dp(12)
            bottomMargin = p.dp(12)
        })
        addView(buttons.apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(p.pill("Acepto", main = true) { actions.accept() }, p.wrap())
            addView(p.pill("No acepto") { actions.decline() }, p.wrap().apply { marginStart = p.dp(10) })
        }, p.wide())
    }
}
