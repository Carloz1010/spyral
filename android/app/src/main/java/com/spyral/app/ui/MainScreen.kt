package com.spyral.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.drawable.toDrawable
import com.spyral.app.R
import com.spyral.app.radio.Mode
import com.spyral.app.radio.Snapshot
import com.spyral.app.radio.Track
import com.spyral.app.service.RadioHub
import com.spyral.app.store.StationConfig
import kotlin.math.cos
import kotlin.math.sin

/** What the main screen asks the radio to do. */
interface ScreenActions {
    fun tune(station: Int)
    fun off()
    fun refresh()
    fun like()
    fun powerOn()
    fun openSettings()
    fun openEditor()
}

/**
 * Spyral's main screen, «Estela» like the PC window (mockup B, chosen by the user): the song with its
 * cover next to it, the progress bar, and every station's cover in a grid of four. Main thread only.
 */
class MainScreen(private val ctx: Context, private val actions: ScreenActions) {
    private val main = Handler(Looper.getMainLooper())
    private var last: Snapshot? = null

    /** Song covers already shown, so going back and forth does not ask Spotify again. */
    private val songImages = LruCache<String, Bitmap>(SONG_IMAGES)
    private val coverGate = ImageGate()
    private val previewGate = ImageGate()

    /** The grid's pictures were drawn before the service could give the real covers. */
    private var picturesWithoutLink = false

    private lateinit var cover: ImageView
    private lateinit var onAir: OnAirView
    private lateinit var label: TextView
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var likeRow: LinearLayout
    private lateinit var heart: ImageView
    private lateinit var powerOn: TextView
    private lateinit var notice: TextView
    private lateinit var progress: ProgressLine
    private lateinit var preview: LinearLayout
    private lateinit var previewCover: ImageView
    private lateinit var previewSong: TextView
    private lateinit var previewArtist: TextView
    private lateinit var previewLogo: ImageView
    private lateinit var grid: LinearLayout
    private lateinit var offButton: TextView
    private lateinit var refreshButton: TextView

    private var gridStations: List<StationConfig> = emptyList()
    private val cells = mutableListOf<Cell>()
    private var previewing: Int? = null

    private val tick = object : Runnable {
        override fun run() {
            last?.playing?.let { progress.fraction = Estela.progress(it, SystemClock.elapsedRealtime()) }
            main.postDelayed(this, TICK_MS)
        }
    }

    val view: View = build()

    /** False while another page (Configuración, the editor…) or nothing is on screen: no timer, no spin. */
    private var active = true

    /** This page came on screen (true) or left it (false). */
    fun onScreen(on: Boolean) {
        active = on
        // Coming back, the radio may have moved on meanwhile: the latest snapshot, not the one left behind.
        if (on) show(RadioHub.snapshot) else stop()
    }

    fun show(s: Snapshot?) {
        last = s
        label.text = Estela.label(s)
        title.text = Estela.title(s)
        val sub = Estela.subtitle(s)
        subtitle.text = sub ?: ""
        subtitle.visibility = if (sub == null) View.INVISIBLE else View.VISIBLE
        val note = Estela.notice(s)
        notice.text = note ?: ""
        notice.visibility = if (note == null) View.INVISIBLE else View.VISIBLE
        onAir.playing = active && s?.mode == Mode.PLAYING

        val playing = s?.mode == Mode.PLAYING && s.playing != null
        likeRow.visibility = if (playing) View.VISIBLE else View.GONE
        powerOn.visibility = if (s?.mode == Mode.OFF) View.VISIBLE else View.GONE
        heart.setImageResource(if (s?.liked == true) R.drawable.heart_full else R.drawable.heart_empty)
        heart.contentDescription = if (s?.liked == true) "Ya está en tus Me gusta" else "Guardar en Me gusta"
        progress.visibility = if (playing) View.VISIBLE else View.INVISIBLE
        main.removeCallbacks(tick)
        if (playing && active) main.post(tick)

        drawCover(s)
        if (picturesWithoutLink && RadioHub.link != null) coversChanged()
        if (s != null) {
            drawGrid(s)
            offButton.visibility = if (s.mode == Mode.OFF) View.INVISIBLE else View.VISIBLE
            refreshButton.text = Texts.refreshLabel(s)
            refreshButton.alpha = if (s.refreshing) 0.6f else 1f
        }
    }

    /** Station covers changed on the phone: draw the grid's pictures again. */
    fun coversChanged() {
        picturesWithoutLink = RadioHub.link == null
        last?.let { s -> cells.forEachIndexed { i, c -> c.picture.setImageDrawable(stationPicture(s.stations[i].uri, i)) } }
        drawCover(last)
    }

    /** The screen is going away: nothing may run for it any more. */
    fun stop() {
        main.removeCallbacksAndMessages(null)
        onAir.playing = false
        // That also cancelled a TalkBack preview's closing: close it now.
        previewing?.let(::hidePreview)
    }

    private fun drawCover(s: Snapshot?) {
        val p = s?.playing
        when {
            s?.mode == Mode.PLAYING && p != null -> {
                val id = p.imageId
                coverGate.want(id)
                val have = id?.let { songImages.get(it) }
                if (have != null) {
                    cover.setImageBitmap(have)
                } else {
                    // Spyral's logo until this song's cover arrives.
                    cover.setImageResource(R.drawable.spyral_logo)
                    id?.let { askSongImage(it, coverGate) { bmp -> cover.setImageBitmap(bmp) } }
                }
                cover.contentDescription = "Portada de ${p.name}"
            }
            s?.mode == Mode.TUNING && s.current != null -> {
                coverGate.want(null)
                val i = s.current
                cover.setImageDrawable(stationPicture(s.stations[i].uri, i))
                cover.contentDescription = null
            }
            else -> {
                coverGate.want(null)
                cover.setImageResource(R.drawable.spyral_logo)
                cover.contentDescription = null
            }
        }
    }

    /** Asks Spotify once for a song cover; a slow answer for a song no longer shown is kept but not drawn. */
    private fun askSongImage(id: String, gate: ImageGate, draw: (Bitmap) -> Unit) {
        val link = RadioHub.link ?: return
        if (!gate.shouldAsk(id)) return
        link.songImage(id) { bmp ->
            gate.answered(id, got = bmp != null)
            if (bmp == null) return@songImage
            songImages.put(id, bmp)
            // The answer can come after the screen went away: kept, drawn next time.
            if (active && gate.accept(id)) draw(bmp)
        }
    }

    private fun stationPicture(uri: String, index: Int): Drawable {
        val bmp = RadioHub.link?.stationPicture(uri)
        return bmp?.toDrawable(ctx.resources) ?: LookDrawable(lookFor(index))
    }

    // ---- Building the views ----

    private fun build(): View {
        val root = FrameLayout(ctx).apply { setBackgroundColor(Brand.GRAPHITE) }
        // The faint double spiral from the top-right corner, behind everything (never over a picture).
        root.addView(
            View(ctx).apply { background = SwirlDrawable() },
            FrameLayout.LayoutParams(dp(SWIRL_DP), dp(SWIRL_DP), Gravity.TOP or Gravity.END).apply {
                topMargin = -dp(SWIRL_DP / 3)
                marginEnd = -dp(SWIRL_DP / 3)
            },
        )
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), dp(18))
        }
        column.addView(titleBar())
        column.addView(hero(), wide().apply { topMargin = dp(14) })
        notice = text(Brand.body(ctx, 500), 13f, Brand.MUTED).apply { visibility = View.INVISIBLE }
        column.addView(notice, wide().apply { topMargin = dp(8) })
        progress = ProgressLine()
        column.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)).apply { topMargin = dp(10) })
        column.addView(stationsHeader(), wide().apply { topMargin = dp(22) })
        grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        column.addView(grid, wide().apply { topMargin = dp(10) })
        column.addView(bottomRow(), wide().apply { topMargin = dp(18) })
        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            addView(column)
        }
        root.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return root
    }

    private fun titleBar(): View = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48)
        addView(ImageView(ctx).apply { setImageResource(R.drawable.spyral_logo) }, LinearLayout.LayoutParams(dp(24), dp(24)))
        addView(text(Brand.body(ctx, 600), 17f, Brand.WHITE).apply { text = "Spyral" }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        addView(text(Brand.body(ctx, 600), 11f, Brand.RED).apply {
            text = "Beta"
            background = GradientDrawable().apply {
                cornerRadius = dp(99).toFloat()
                setStroke(dp(1), Brand.RED)
            }
            setPadding(dp(7), dp(1), dp(7), dp(1))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        addView(ImageView(ctx).apply {
            setImageDrawable(GearDrawable(Brand.MUTED))
            contentDescription = "Configuración"
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { actions.openSettings() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
    }

    private fun hero(): View = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        cover = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(R.drawable.spyral_logo)
        }
        addView(cover, LinearLayout.LayoutParams(dp(COVER_DP), dp(COVER_DP)))
        val info = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        onAir = OnAirView(ctx)
        label = text(Brand.body(ctx, 600), 12f, Brand.RED).apply {
            isAllCaps = true
            letterSpacing = 0.06f
        }
        info.addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(onAir, LinearLayout.LayoutParams(dp(14), dp(14)))
            addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        })
        title = text(Brand.names(ctx, 600), 26f, Brand.WHITE).apply {
            maxLines = 2
            setLineSpacing(0f, 0.92f)
        }
        info.addView(title, wide().apply { topMargin = dp(4) })
        subtitle = text(Brand.body(ctx, 400), 15f, Brand.MUTED)
        info.addView(subtitle, wide().apply { topMargin = dp(2) })
        likeRow = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            heart = ImageView(ctx).apply {
                setImageResource(R.drawable.heart_empty)
                setPadding(dp(6), dp(6), dp(6), dp(6))
                setOnClickListener { actions.like() }
            }
            addView(heart, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = -dp(6) })
            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.spotify_logo_white)
                adjustViewBounds = true
                contentDescription = "Spotify"
            }, LinearLayout.LayoutParams(dp(LOGO_DP), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        }
        info.addView(likeRow, wide().apply { topMargin = dp(6) })
        powerOn = text(Brand.body(ctx, 600), 14f, Brand.WHITE).apply {
            text = "Encender · última estación"
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(99).toFloat()
                setColor(Brand.RED)
            }
            setPadding(dp(16), dp(9), dp(16), dp(9))
            setOnClickListener { actions.powerOn() }
            visibility = View.GONE
        }
        info.addView(powerOn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
    }

    private fun stationsHeader(): View = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(PREVIEW_DP)
        addView(text(Brand.body(ctx, 600), 15f, Brand.WHITE).apply { text = "Estaciones" })
        // «Editar» next to the title, as in the PC.
        addView(text(Brand.body(ctx, 500), 14f, Brand.MUTED).apply {
            text = "Editar"
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(44)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { actions.openEditor() }
        })
        // What plays on a station while a finger rests on it: next to the title, never over the covers.
        preview = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.INVISIBLE
            previewCover = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            addView(previewCover, LinearLayout.LayoutParams(dp(PREVIEW_DP), dp(PREVIEW_DP)))
            val words = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            previewSong = text(Brand.names(ctx, 600), 15f, Brand.WHITE)
            previewArtist = text(Brand.body(ctx, 400), 12f, Brand.MUTED)
            words.addView(previewSong)
            words.addView(previewArtist)
            addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
            previewLogo = ImageView(ctx).apply {
                setImageResource(R.drawable.spotify_logo_white)
                adjustViewBounds = true
            }
            addView(previewLogo, LinearLayout.LayoutParams(dp(LOGO_DP), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        }
        addView(preview, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
    }

    private fun bottomRow(): View = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER
        offButton = iconButton("Apagar", R.drawable.power) { actions.off() }
        refreshButton = iconButton("Actualizar", R.drawable.refresh) { if (last?.refreshing != true) actions.refresh() }
        addView(offButton)
        addView(refreshButton)
    }

    // ---- The grid ----

    private inner class Cell(val picture: ImageView, val frame: FrameLayout, val name: TextView, val note: TextView)

    private fun drawGrid(s: Snapshot) {
        if (s.stations != gridStations) buildGrid(s)
        cells.forEachIndexed { i, c ->
            val on = i == s.current && s.mode != Mode.OFF
            c.frame.background = if (on) ringDrawable() else null
            val available = s.available.getOrElse(i) { false }
            c.note.visibility = if (available) View.GONE else View.VISIBLE
            c.picture.alpha = if (available) 1f else 0.45f
        }
    }

    private fun buildGrid(s: Snapshot) {
        gridStations = s.stations
        picturesWithoutLink = RadioHub.link == null
        grid.removeAllViews()
        cells.clear()
        var row: LinearLayout? = null
        s.stations.forEachIndexed { i, st ->
            if (i % COLUMNS == 0) {
                row = LinearLayout(ctx).also { grid.addView(it, wide().apply { if (i > 0) topMargin = dp(12) }) }
            }
            row?.addView(cell(s, i, st), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = if (i % COLUMNS == 0) 0 else dp(5)
                marginEnd = if (i % COLUMNS == COLUMNS - 1) 0 else dp(5)
            })
        }
        // Empty places keep the last row's covers the same size as the others.
        val rest = (COLUMNS - s.stations.size % COLUMNS) % COLUMNS
        repeat(rest) { k ->
            row?.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(5); marginEnd = if (k == rest - 1) 0 else dp(5) })
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun cell(s: Snapshot, i: Int, st: StationConfig): View {
        val picture = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(stationPicture(st.uri, i))
        }
        val frame = SquareFrame(ctx).apply {
            setPadding(dp(3), dp(3), dp(3), dp(3))
            addView(picture, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val name = text(Brand.names(ctx, 500), 13f, Brand.WHITE).apply {
            text = st.name
            gravity = Gravity.CENTER
        }
        val note = text(Brand.body(ctx, 400), 11f, Brand.MUTED).apply {
            text = "No disponible"
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        cells += Cell(picture, frame, name, note)
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            contentDescription = st.name
            addView(frame, wide())
            addView(name, wide().apply { topMargin = dp(4) })
            addView(note, wide())
            setOnClickListener { if (last?.available?.getOrElse(i) { false } == true) actions.tune(i) }
            var touching = false
            setOnLongClickListener {
                parent?.requestDisallowInterceptTouchEvent(true)
                showPreview(i)
                // TalkBack's long press has no finger to lift: the preview closes by itself and is read aloud.
                if (!touching) {
                    main.postDelayed({ hidePreview(i) }, SPOKEN_PREVIEW_MS)
                    main.postDelayed({ if (previewing == i) announceForAccessibility("${previewSong.text}, ${previewArtist.text}") }, 600)
                }
                true
            }
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> touching = true
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        touching = false
                        hidePreview(i)
                    }
                }
                false
            }
        }
    }

    private fun showPreview(i: Int) {
        previewing = i
        val s = last ?: return
        // Right away the station itself, so the box never shows another station's song meanwhile.
        val station = s.stations.getOrNull(i) ?: return
        previewGate.want(null)
        previewCover.setImageDrawable(stationPicture(station.uri, i))
        previewSong.text = station.name
        previewArtist.text = "…"
        previewLogo.visibility = View.INVISIBLE
        preview.visibility = View.VISIBLE
        if (!s.available.getOrElse(i) { false }) {
            fillPreview(i, null)
            return
        }
        val link = RadioHub.link
        if (link == null) {
            fillPreview(i, null)
            return
        }
        link.nowOn(i) { t -> if (active && previewing == i) fillPreview(i, t) }
    }

    private fun fillPreview(i: Int, t: Track?) {
        val station = last?.stations?.getOrNull(i) ?: return
        if (t == null) {
            previewCover.setImageDrawable(stationPicture(station.uri, i))
            previewSong.text = station.name
            previewArtist.text = "No disponible"
            previewLogo.visibility = View.INVISIBLE
            return
        }
        previewSong.text = t.name
        previewArtist.text = t.artist
        previewLogo.visibility = View.VISIBLE
        val id = t.imageId
        previewGate.want(id)
        val have = id?.let { songImages.get(it) }
        if (have != null) {
            previewCover.setImageBitmap(have)
        } else {
            previewCover.setImageDrawable(stationPicture(station.uri, i))
            id?.let { askSongImage(it, previewGate) { bmp -> previewCover.setImageBitmap(bmp) } }
        }
    }

    private fun hidePreview(i: Int) {
        if (previewing != i) return
        previewing = null
        previewGate.want(null)
        preview.visibility = View.INVISIBLE
    }

    // ---- Small pieces ----

    private fun ringDrawable() = GradientDrawable().apply {
        cornerRadius = dp(4).toFloat()
        setStroke(dp(2), Brand.RED)
    }

    private fun iconButton(label: String, icon: Int, tap: () -> Unit) = text(Brand.body(ctx, 500), 14f, Brand.WHITE).apply {
        text = label
        setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
        compoundDrawablePadding = dp(6)
        includeFontPadding = false
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(12), dp(16), dp(12))
        setOnClickListener { tap() }
    }

    private fun text(face: android.graphics.Typeface, sp: Float, color: Int) = TextView(ctx).apply {
        typeface = face
        textSize = sp
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun wide() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun dp(v: Int) = Brand.dp(ctx, v)

    /** A square box: as tall as it is wide, so every station cover gets the same place. */
    private class SquareFrame(ctx: Context) : FrameLayout(ctx) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(widthMeasureSpec, widthMeasureSpec)
    }

    /** The thin bar of how far the song is: only to look at, it cannot be dragged. */
    private inner class ProgressLine : View(ctx) {
        private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Brand.GRAY }
        private val front = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Brand.WHITE }
        private val box = RectF()

        var fraction = 0f
            set(value) {
                if (field == value) return
                field = value
                invalidate()
            }

        override fun onDraw(canvas: Canvas) {
            val r = height / 2f
            box.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.drawRoundRect(box, r, r, back)
            box.right = width * fraction
            canvas.drawRoundRect(box, r, r, front)
        }
    }

    /** The settings gear of the title bar, drawn (Barlow has no gear sign). */
    private class GearDrawable(color: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val unit = b.width() / 24f
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            paint.strokeWidth = 2f * unit
            canvas.drawCircle(cx, cy, 3.2f * unit, paint)
            canvas.drawCircle(cx, cy, 7f * unit, paint)
            for (k in 0 until TEETH) {
                val a = k * 2 * Math.PI / TEETH
                val c = cos(a).toFloat()
                val s = sin(a).toFloat()
                canvas.drawLine(cx + c * 7f * unit, cy + s * 7f * unit, cx + c * 10f * unit, cy + s * 10f * unit, paint)
            }
        }

        override fun getIntrinsicWidth() = 24
        override fun getIntrinsicHeight() = 24

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Android")
        override fun getOpacity() = PixelFormat.TRANSLUCENT

        private companion object {
            const val TEETH = 8
        }
    }

    private companion object {
        const val COVER_DP = 120
        const val LOGO_DP = 70
        const val PREVIEW_DP = 44
        const val SWIRL_DP = 360
        const val COLUMNS = 4
        const val SONG_IMAGES = 12
        const val TICK_MS = 500L
        /** How long a preview opened by TalkBack stays (no finger is lifted to close it). */
        const val SPOKEN_PREVIEW_MS = 5_000L
    }
}
