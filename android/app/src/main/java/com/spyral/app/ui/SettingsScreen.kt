package com.spyral.app.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.spyral.app.store.Settings

/** What Configuración asks Spyral to do. */
interface SettingsActions {
    fun liveTuning(on: Boolean)
    fun barLeft(left: Boolean)
    fun allowOverlay()
    fun askSpotifyAgain()
    fun changeClientId()
    fun readTerms()
    fun quit()
    fun back()
}

/** Configuración, as in the PC: «Sonar mientras recorres», the bar's side, the Spotify account, «Salir» and the version. */
class SettingsScreen(private val ctx: Context, private val version: String, private val actions: SettingsActions) {
    private val p = Pieces(ctx)
    private var shown: Settings? = null

    private val live = Switch(ctx).apply {
        text = "Sonar mientras recorres las estaciones"
        typeface = Brand.body(ctx, 500)
        textSize = 15f
        setTextColor(Brand.WHITE)
        minHeight = p.dp(48)
        setOnCheckedChangeListener { _: CompoundButton, on: Boolean ->
            val now = shown ?: return@setOnCheckedChangeListener
            if (now.liveTuning == on) return@setOnCheckedChangeListener
            // Kept in step with what was saved, so turning it back in the same visit saves too.
            shown = now.copy(liveTuning = on)
            actions.liveTuning(on)
        }
    }
    private val rightButton = p.pill("Derecha") { actions.barLeft(false) }
    private val leftButton = p.pill("Izquierda") { actions.barLeft(true) }
    private val overlay = p.pill("Permitir mostrar sobre otras apps", main = true) { actions.allowOverlay() }
    private val account: TextView = p.text(Brand.body(ctx, 500), 15f, Brand.WHITE)

    val view: View = build()

    /** Shows the saved values; the overlay button only while the bar's permission is missing. */
    fun show(settings: Settings, canDrawOverlays: Boolean) {
        shown = settings
        live.isChecked = settings.liveTuning
        paint(rightButton, !settings.barLeft)
        paint(leftButton, settings.barLeft)
        overlay.visibility = if (canDrawOverlays) View.GONE else View.VISIBLE
        account.text = if (settings.clientId.isBlank()) "Sin Client ID" else "Client ID: ${shortId(settings.clientId)}"
    }

    private fun paint(v: TextView, on: Boolean) {
        (v.background as? android.graphics.drawable.GradientDrawable)?.setColor(if (on) Brand.RED else Brand.GRAY)
        v.isSelected = on
    }

    private fun build(): View {
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p.dp(18), p.dp(6), p.dp(18), p.dp(24))
        }
        column.addView(p.back { actions.back() }, p.wrap())
        column.addView(p.title("Configuración"))

        column.addView(p.section("Radio"))
        column.addView(live, p.wide())
        column.addView(p.help("Al quedarte un momento en una estación de la barra, suena sin tener que tocarla."))

        column.addView(p.section("Barra lateral"))
        column.addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(rightButton, p.wrap())
            addView(leftButton, p.wrap().apply { marginStart = p.dp(10) })
        }, p.wide())
        column.addView(p.help("La rayita roja del borde. Arrástrala hacia arriba o abajo para moverla."), p.wide().apply { topMargin = p.dp(8) })
        column.addView(overlay, p.wrap().apply { topMargin = p.dp(10) })

        column.addView(p.section("Cuenta de Spotify"))
        column.addView(account, p.wide())
        column.addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(p.pill("Volver a pedir permiso") { actions.askSpotifyAgain() }, p.wrap())
            addView(p.pill("Cambiar Client ID") { actions.changeClientId() }, p.wrap().apply { marginStart = p.dp(10) })
        }, p.wide().apply { topMargin = p.dp(10) })

        column.addView(p.section("Tus datos"))
        column.addView(dataList("Lo que Spyral usa", Privacy.uses, "✓", Brand.RED), p.wide())
        column.addView(dataList("Lo que nunca toma", Privacy.never, "✕", Brand.MUTED), p.wide().apply { topMargin = p.dp(12) })
        column.addView(p.link("Leer el acuerdo de uso y privacidad completo") { actions.readTerms() }, p.wrap().apply { topMargin = p.dp(12) })

        column.addView(p.line(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, p.dp(1)).apply { topMargin = p.dp(24) })
        column.addView(p.pill("Salir de Spyral") { actions.quit() }, p.wrap().apply { topMargin = p.dp(16) })
        column.addView(p.help("Apaga la radio y quita la barra hasta que vuelvas a abrir Spyral."), p.wide().apply { topMargin = p.dp(8) })
        column.addView(p.help("Spyral $version").apply { textSize = 12f }, p.wide().apply { topMargin = p.dp(24) })
        return ScrollView(ctx).apply { addView(column) }
    }

    /** A small heading and its lines, each marked with `mark` in `markColor`. */
    private fun dataList(heading: String, lines: List<String>, mark: String, markColor: Int) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        addView(p.text(Brand.body(ctx, 600), 14f, Brand.WHITE).apply { text = heading }, p.wide().apply { topMargin = p.dp(4) })
        lines.forEach { line ->
            addView(LinearLayout(ctx).apply {
                addView(p.text(Brand.body(ctx, 700), 14f, markColor).apply { text = mark }, LinearLayout.LayoutParams(p.dp(22), LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(p.help(line), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }, p.wide().apply { topMargin = p.dp(6) })
        }
    }
}
