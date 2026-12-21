package com.spyral.app.ui

import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.spyral.app.store.Store

/** What the temporary settings view asks Spyral to do. */
interface SettingsActions {
    fun saveClientId(id: String)
    fun allowOverlay()
    fun quit()
    fun back()
}

/**
 * The phase 1 controls, kept as they were until phase 4 brings the real Configuración: Client ID and
 * Spotify's permission, the edge bar permission, «Sonar mientras recorres» and «Salir».
 */
class TestSettings(private val ctx: Context, private val store: Store, private val actions: SettingsActions) {
    private lateinit var overlayButton: Button

    val view: View = build()

    /** Back on screen: the overlay button shows only while the permission is missing. */
    fun resume(canDrawOverlays: Boolean) {
        overlayButton.visibility = if (canDrawOverlays) View.GONE else View.VISIBLE
    }

    private fun build(): View {
        val pad = Brand.dp(ctx, 18)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Brand.dp(ctx, 6), pad, pad)
        }
        root.addView(TextView(ctx).apply {
            text = "← Volver"
            typeface = Brand.body(ctx, 500)
            textSize = 15f
            setTextColor(Brand.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            minHeight = Brand.dp(ctx, 48)
            setOnClickListener { actions.back() }
        })
        root.addView(TextView(ctx).apply {
            text = "Configuración"
            typeface = Brand.body(ctx, 600)
            textSize = 20f
            setTextColor(Brand.WHITE)
            setPadding(0, Brand.dp(ctx, 8), 0, Brand.dp(ctx, 12))
        })
        val clientId = EditText(ctx).apply {
            hint = "Client ID de tu app de Spotify"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(store.settings().clientId)
        }
        root.addView(clientId)
        root.addView(button("Guardar y pedir permiso a Spotify") { actions.saveClientId(clientId.text.toString().trim()) })
        overlayButton = button("Permitir mostrar sobre otras apps (barra lateral)") { actions.allowOverlay() }
        root.addView(overlayButton)
        root.addView(Switch(ctx).apply {
            text = "Sonar mientras recorres las estaciones"
            typeface = Brand.body(ctx, 400)
            setTextColor(Brand.WHITE)
            isChecked = store.settings().liveTuning
            setPadding(0, Brand.dp(ctx, 12), 0, Brand.dp(ctx, 12))
            setOnCheckedChangeListener { _: CompoundButton, on: Boolean ->
                store.saveSettings(store.settings().copy(liveTuning = on))
            }
        })
        root.addView(button("Salir de Spyral") { actions.quit() })
        return ScrollView(ctx).apply {
            addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun button(label: String, click: () -> Unit) = Button(ctx).apply {
        text = label
        isAllCaps = false
        typeface = Brand.body(ctx, 500)
        setOnClickListener { click() }
    }
}
