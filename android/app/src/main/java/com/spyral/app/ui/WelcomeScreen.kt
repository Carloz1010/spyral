package com.spyral.app.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** What the welcome asks Spyral to do. */
interface WelcomeActions {
    fun copy(label: String, value: String)
    fun openDashboard()
    fun share(text: String)
    fun saveClientId(id: String)
    fun askSpotify()
    fun allowOverlay()
    fun allowNotifications()
    fun openBatterySettings()
    fun check()
    fun back()
}

/** What the welcome shows besides the steps: the data for Spotify's dashboard and the last sign-in problem. */
data class WelcomeInfo(val packageName: String, val sha1: String?, val redirect: String, val clientId: String, val spotifyProblem: String?)

/**
 * The first time (or when something is missing): the Client ID with the data Spotify's dashboard asks for,
 * Spotify's permission, «Mostrar sobre otras apps», notifications and, on Xiaomi, the battery. Ends with «Comprobar».
 */
class WelcomeScreen(private val ctx: Context, private val actions: WelcomeActions) {
    private val p = Pieces(ctx)
    private val steps = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val checkProblem = p.problem()
    private val backLink = p.back { actions.back() }
    private val clientField = p.field("Client ID de tu app de Spotify").apply {
        imeOptions = EditorInfo.IME_ACTION_DONE
        setOnEditorActionListener { _, id, _ -> (id == EditorInfo.IME_ACTION_DONE).also { if (it) saveId() } }
    }

    val view: View = build()

    private var filled = false
    private val clientProblem = p.problem()

    /** The Client ID being typed, kept when the phone turns. */
    var typed: String
        get() = clientField.text.toString()
        set(v) {
            clientField.setText(v)
            filled = true
        }

    /**
     * `fromSettings`: opened by «Cambiar Client ID», so step 1 stays open and «← Volver» goes back to
     * Configuración; otherwise there is no way around the welcome until the radio can play.
     */
    fun show(state: SetupState, info: WelcomeInfo, fromSettings: Boolean) {
        backLink.visibility = if (fromSettings) View.VISIBLE else View.GONE
        // Filled once with the saved ID: refilling on every visit mixed it with a pasted new one.
        if (!filled) {
            filled = true
            if (clientField.text.isEmpty()) clientField.setText(info.clientId)
        }
        steps.removeAllViews()
        val todo = missing(state)
        var n = 1
        val open = clientStepOpen(state.clientId, info.spotifyProblem != null, fromSettings)
        steps.addView(step(n++, "Tu app de Spotify", !open) { clientStep(it, info) })
        steps.addView(step(n++, "Permiso de Spotify", Step.SPOTIFY !in todo) { box ->
            box.addView(p.help("Spotify debe estar instalado en este teléfono, con tu cuenta Premium iniciada."))
            info.spotifyProblem?.let {
                box.addView(p.problem().apply { say(it) }, p.wide().apply { topMargin = p.dp(6) })
                box.addView(p.help("Revisa que el Client ID y la huella SHA-1 del paso 1 sean los de tu app en el panel de Spotify."))
            }
            if (Step.SPOTIFY in todo) box.addView(p.pill("Dar permiso a Spotify", main = state.clientId) { actions.askSpotify() }.apply { usable(state.clientId) }, buttonLp())
        })
        steps.addView(step(n++, "Mostrar sobre otras apps", Step.OVERLAY !in todo) { box ->
            box.addView(p.help("Para la barra lateral: la rayita roja del borde que abre el menú de estaciones."))
            if (Step.OVERLAY in todo) box.addView(p.pill("Permitir", main = true) { actions.allowOverlay() }, buttonLp())
        })
        steps.addView(step(n++, "Notificaciones", Step.NOTIFICATIONS !in todo) { box ->
            box.addView(p.help("Spyral muestra una sola notificación, mínima y silenciosa, para que Android no cierre la barra."))
            if (Step.NOTIFICATIONS in todo) box.addView(p.pill("Permitir") { actions.allowNotifications() }, buttonLp())
        })
        if (Step.BATTERY in todo) {
            steps.addView(step(n, "Batería (recomendado en Xiaomi)", done = false) { box ->
                box.addView(p.help("En Ahorro de batería de Spyral elige «Sin restricciones», para que el teléfono no cierre la barra."))
                box.addView(p.pill("Abrir ajustes de Spyral") { actions.openBatterySettings() }, buttonLp())
            })
        }
        checkProblem.say(null)
    }

    /** «Comprobar» found something still missing. */
    fun notReady(step: Step) {
        checkProblem.say(
            when (step) {
                Step.CLIENT_ID -> "Falta pegar el Client ID (paso 1)."
                Step.SPOTIFY -> "Falta el permiso de Spotify (paso 2)."
                Step.OVERLAY -> "Falta permitir «Mostrar sobre otras apps» (paso 3)."
                Step.NOTIFICATIONS, Step.BATTERY -> null
            },
        )
    }

    private fun clientStep(box: LinearLayout, info: WelcomeInfo) {
        box.addView(p.help(
            "Spyral usa tu propia app gratuita del panel de Spotify para desarrolladores: así el permiso es tuyo y de nadie más. " +
                "Se hace una sola vez, en unos 5 minutos.",
        ))
        val guide = dashboardGuide(info)
        guide.forEachIndexed { i, step ->
            box.addView(guideRow(i + 1, step.text), p.wide().apply { topMargin = p.dp(12) })
            step.copies.forEach { (label, value) -> box.addView(copyRow(label, value), p.wide().apply { marginStart = p.dp(26) }) }
            if (i == 0) {
                box.addView(LinearLayout(ctx).apply {
                    addView(p.pill("Abrir el panel") { actions.openDashboard() }, p.wrap())
                    addView(p.pill("Enviar los datos") { actions.share(setupShareText(info)) }, p.wrap().apply { marginStart = p.dp(8) })
                }, buttonLp().apply { marginStart = p.dp(26) })
            }
        }
        box.addView(clientField.also { (it.parent as? LinearLayout)?.removeView(it) }, p.wide().apply { topMargin = p.dp(6) })
        (clientProblem.parent as? LinearLayout)?.removeView(clientProblem)
        box.addView(clientProblem, p.wide().apply { topMargin = p.dp(6) })
        box.addView(p.pill("Guardar", main = true) { saveId() }, buttonLp())
        box.addView(p.help(
            "¿Ya tienes una app (por ejemplo, la de Spyral en el PC)? Úsala: haz solo los pasos 3 y 5, tocando «Edit» primero, y copia su Client ID.",
        ), p.wide().apply { topMargin = p.dp(14) })
    }

    /** A numbered line of the dashboard guide. */
    private fun guideRow(n: Int, text: String) = LinearLayout(ctx).apply {
        addView(p.text(Brand.body(ctx, 600), 14f, Brand.RED).apply { this.text = "$n." }, LinearLayout.LayoutParams(p.dp(26), LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(p.text(Brand.body(ctx, 400), 14f, Brand.WHITE, lines = 8).apply {
            this.text = text
            setLineSpacing(0f, 1.2f)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun saveId() {
        val id = clientField.text.toString().trim()
        clientProblem.say(clientIdProblem(id))
        if (clientIdProblem(id) == null) actions.saveClientId(id)
    }

    private fun copyRow(label: String, value: String) = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = p.dp(52)
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(p.text(Brand.body(ctx, 400), 12f, Brand.MUTED).apply { text = label })
        texts.addView(p.text(Brand.body(ctx, 500), 14f, Brand.WHITE, lines = 2).apply { text = value; setTextIsSelectable(true) })
        addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(p.link("Copiar") { actions.copy(label, value) }.apply {
            setPadding(p.dp(12), 0, 0, 0)
            contentDescription = "Copiar $label"
        })
    }

    private fun step(n: Int, title: String, done: Boolean, body: (LinearLayout) -> Unit): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, p.dp(18), 0, 0)
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(badge(n, done))
            addView(p.text(Brand.body(ctx, 600), 16f, Brand.WHITE).apply { text = title }, p.wrap().apply { marginStart = p.dp(10) })
        })
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p.dp(36), p.dp(6), 0, 0)
        }
        if (!done) body(box) else box.addView(p.help("Listo."))
        addView(box, p.wide())
    }

    private fun badge(n: Int, done: Boolean) = TextView(ctx).apply {
        text = if (done) "✓" else n.toString()
        typeface = Brand.body(ctx, 600)
        textSize = 13f
        gravity = Gravity.CENTER
        setTextColor(Brand.WHITE)
        background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(if (done) Brand.RED else Brand.GRAY)
        }
        layoutParams = LinearLayout.LayoutParams(p.dp(26), p.dp(26))
    }

    private fun buttonLp() = p.wrap().apply { topMargin = p.dp(10) }

    private fun build(): View {
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p.dp(18), p.dp(6), p.dp(18), p.dp(24))
        }
        column.addView(backLink, p.wrap())
        column.addView(p.title("Te damos la bienvenida").apply { setPadding(0, p.dp(14), 0, p.dp(6)) })
        column.addView(p.help(
            "Una radio con tus playlists de Spotify: cada estación avanza sola, como una radio de verdad. " +
                "La música sale de Spotify. Antes de empezar, Spyral necesita unas cosas:",
        ))
        column.addView(steps, p.wide())
        column.addView(p.line(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, p.dp(1)).apply { topMargin = p.dp(24) })
        column.addView(checkProblem, p.wide().apply { topMargin = p.dp(12) })
        column.addView(p.pill("Comprobar", main = true) { actions.check() }, p.wrap().apply { topMargin = p.dp(12) })
        return ScrollView(ctx).apply { addView(column) }
    }
}
