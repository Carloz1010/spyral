package com.spyral.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.spyral.app.store.StationConfig

/** What the station editor asks Spyral to do. */
interface EditorActions {
    fun save(stations: List<StationConfig>)
    fun reset()
    fun back()

    /** The playlist's name as Spotify gives it, answered on the main thread; null when it cannot be read. */
    fun nameOf(uri: String, done: (String?) -> Unit)

    /** The station's saved picture, or null to draw its own look. */
    fun picture(uri: String): Bitmap?
}

/**
 * «Editar» next to «Estaciones»: the PC's editor. Add by pasting a playlist link, change, order with ↑ ↓
 * (the order is the bar's), remove (at least one stays, at most 40). Nothing changes until «Guardar cambios».
 */
class StationEditor(private val ctx: Context, private val actions: EditorActions) {
    private val p = Pieces(ctx)
    private var draft = StationDraft(emptyList())
    private var own = false
    /** The station whose «Cambiar» box is open (by its playlist, so it stays with it when rows move). */
    private var replacing: String? = null
    /** What is typed in that box, kept when the list is drawn again. */
    private var replaceTyped = ""
    /** True while Spotify is asked a new playlist's name, or while saving: nothing can be touched. */
    private var busy = false
    private var saving = false

    private val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val addBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val addField = p.field("Pega aquí el enlace de una playlist")
    private val addProblem = p.problem()
    private val addButton = p.pill("Agregar") { add() }
    private val saveProblem = p.problem()
    private val saveButton = p.pill("Guardar cambios", main = true) { save() }
    private val resetButton = p.pill("Volver a las originales") { if (!busy) actions.reset() }
    /** «Tienes cambios sin guardar»: shown when leaving with changes. */
    private val leaveBox = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(p.dp(14), p.dp(12), p.dp(14), p.dp(14))
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = p.dp(12).toFloat()
            setColor(Brand.GRAY)
        }
    }

    val view: View = build()

    /** Shows `stations` as saved now; `draftNow` (after turning the phone) is what was being changed. */
    fun open(stations: List<StationConfig>, ownStations: Boolean, draftNow: List<StationConfig>? = null, typed: String = "") {
        draft = StationDraft(stations, draftNow ?: stations)
        own = ownStations
        replacing = null
        busy = false
        saving = false
        leaveBox.visibility = View.GONE
        addField.setText(typed)
        addProblem.say(null)
        saveProblem.say(null)
        render()
    }

    /**
     * True when the editor can close now. With unsaved changes it asks first («Tienes cambios sin
     * guardar») and answers false; «Salir sin guardar» then closes it.
     */
    fun leave(): Boolean {
        if (!draft.changed || saving) return true
        leaveBox.visibility = View.VISIBLE
        (view as ScrollView).smoothScrollTo(0, 0)
        return false
    }

    /** What to keep when the phone turns. */
    fun stations(): List<StationConfig> = draft.stations
    fun typed(): String = addField.text.toString()

    /** Saving failed (the phone could not write the file). */
    fun saveFailed() {
        busy = false
        saving = false
        saveProblem.say("No se pudieron guardar las estaciones. Inténtalo otra vez.")
        render()
    }

    private fun build(): View {
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p.dp(18), p.dp(6), p.dp(18), p.dp(24))
        }
        column.addView(p.back { if (leave()) actions.back() }, p.wrap())
        leaveBox.addView(p.text(Brand.body(ctx, 600), 15f, Brand.WHITE).apply { text = "Tienes cambios sin guardar" })
        leaveBox.addView(p.help("Si sales ahora, se pierden."), p.wide().apply { topMargin = p.dp(2) })
        leaveBox.addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(p.pill("Seguir editando", main = true) { leaveBox.visibility = View.GONE }, p.wrap())
            addView(p.pill("Salir sin guardar") { actions.back() }, p.wrap().apply { marginStart = p.dp(10) })
        }, p.wide().apply { topMargin = p.dp(10) })
        column.addView(leaveBox, p.wide().apply { topMargin = p.dp(8) })
        column.addView(p.title("Estaciones"))
        column.addView(p.help(
            "Cada estación es una playlist de Spotify. Para agregar una, en Spotify usa Compartir → Copiar enlace " +
                "y pégalo abajo. Solo las playlists públicas muestran su portada. Con ↑ ↓ cambias el orden, que es el de la barra.",
        ))
        column.addView(list, p.wide().apply { topMargin = p.dp(12) })
        addBox.addView(p.section("Agregar estación"))
        addField.imeOptions = EditorInfo.IME_ACTION_DONE
        addField.setOnEditorActionListener { _, id, _ -> (id == EditorInfo.IME_ACTION_DONE).also { if (it) add() } }
        addBox.addView(addField, p.wide())
        addBox.addView(addProblem, p.wide().apply { topMargin = p.dp(6) })
        addBox.addView(addButton, p.wrap().apply { topMargin = p.dp(10) })
        column.addView(addBox, p.wide())
        column.addView(p.line(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, p.dp(1)).apply { topMargin = p.dp(22) })
        column.addView(saveProblem, p.wide().apply { topMargin = p.dp(10) })
        val footer = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        footer.addView(saveButton, p.wrap())
        footer.addView(resetButton, p.wrap().apply { marginStart = p.dp(10) })
        column.addView(footer, p.wide().apply { topMargin = p.dp(14) })
        return ScrollView(ctx).apply {
            isFillViewport = true
            addView(column)
        }
    }

    private fun render() {
        list.removeAllViews()
        draft.stations.forEachIndexed { i, s -> list.addView(if (replacing == s.uri) replaceRow(i) else row(i, s), p.wide()) }
        addBox.visibility = if (draft.canAdd) View.VISIBLE else View.GONE
        addButton.usable(!busy)
        addField.isEnabled = !busy
        saveButton.text = if (saving) "Guardando…" else "Guardar cambios"
        saveButton.usable(!busy && draft.changed)
        resetButton.visibility = if (own) View.VISIBLE else View.GONE
        resetButton.usable(!busy)
    }

    private fun row(i: Int, s: StationConfig): View = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = p.dp(68)
        addView(picture(i, s.uri), LinearLayout.LayoutParams(p.dp(48), p.dp(48)))
        val middle = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        middle.addView(p.text(Brand.names(ctx, 600), 18f, Brand.WHITE).apply { text = s.name })
        val links = LinearLayout(ctx)
        links.addView(p.link("Cambiar") {
            if (!busy) {
                replacing = s.uri
                replaceTyped = ""
                render()
            }
        }.apply { usable(!busy) })
        links.addView(p.link("Quitar") { if (!busy) { draft.remove(i); render() } }.apply {
            usable(!busy && draft.canRemove)
            if (!draft.canRemove) contentDescription = "Siempre debe quedar al menos una estación"
        })
        middle.addView(links)
        addView(middle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = p.dp(12) })
        addView(arrow("↑", "Subir ${s.name}", !busy && i > 0) { draft.move(i, -1); render() })
        addView(arrow("↓", "Bajar ${s.name}", !busy && i < draft.stations.size - 1) { draft.move(i, 1); render() })
    }

    private fun replaceRow(i: Int): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, p.dp(8), 0, p.dp(8))
        val field = p.field("Pega el enlace de la nueva playlist")
        field.setText(replaceTyped)
        field.setSelection(replaceTyped.length)
        field.doAfterTextChanged { replaceTyped = it?.toString() ?: "" }
        val problem = p.problem()
        addView(field, p.wide())
        addView(problem, p.wide().apply { topMargin = p.dp(6) })
        val buttons = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        val change = p.pill("Cambiar", main = true) { replace(i, field, problem) }
        buttons.addView(change, p.wrap())
        buttons.addView(p.link("Cancelar") { if (!busy) { replacing = null; render() } }, p.wrap().apply { marginStart = p.dp(16) })
        addView(buttons, p.wide().apply { topMargin = p.dp(8) })
        field.imeOptions = EditorInfo.IME_ACTION_DONE
        field.setOnEditorActionListener { _, id, _ -> (id == EditorInfo.IME_ACTION_DONE).also { if (it) replace(i, field, problem) } }
        change.usable(!busy)
        field.requestFocus()
    }

    private fun picture(i: Int, uri: String) = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        val bmp = actions.picture(uri)
        if (bmp != null) setImageBitmap(bmp) else setImageDrawable(LookDrawable(lookFor(i)))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun arrow(glyph: String, label: String, on: Boolean, tap: () -> Unit) =
        p.text(Brand.body(ctx, 600), 20f, Brand.WHITE).apply {
            text = glyph
            gravity = Gravity.CENTER
            contentDescription = label
            minWidth = p.dp(44)
            minHeight = p.dp(48)
            usable(on)
            setOnClickListener { if (isEnabled) tap() }
        }

    private fun add() {
        if (busy || !draft.canAdd) return
        val uri = playlistUri(addField.text.toString())
        draft.check(uri, null)?.let { return addProblem.say(it) }
        addProblem.say(null)
        lookUp(uri ?: return) { station ->
            draft.add(station)
            addField.setText("")
        }
    }

    private fun replace(i: Int, field: EditText, problem: TextView) {
        if (busy) return
        val uri = playlistUri(field.text.toString())
        draft.check(uri, i)?.let { return problem.say(it) }
        lookUp(uri ?: return) { station ->
            draft.replace(i, station)
            replacing = null
        }
    }

    /** Asks Spotify for the playlist's name; nothing else can be touched meanwhile. */
    private fun lookUp(uri: String, done: (StationConfig) -> Unit) {
        busy = true
        render()
        actions.nameOf(uri) { name ->
            busy = false
            done(StationConfig(name ?: FALLBACK_NAME, uri))
            render()
        }
    }

    private fun save() {
        if (busy || !draft.changed) return
        busy = true
        saving = true
        saveProblem.say(null)
        render()
        actions.save(draft.stations)
    }
}
