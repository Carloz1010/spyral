package com.spyral.app.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.Log
import android.util.LruCache
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.isVisible
import com.spyral.app.R
import com.spyral.app.radio.Mode
import com.spyral.app.radio.Snapshot
import com.spyral.app.store.Store
import kotlin.math.abs
import kotlin.math.sign

/** What the edge bar asks of the radio. `songImage` answers on the main thread. */
interface BarActions {
    fun tune(station: Int)
    fun off()
    fun refresh()
    fun like()

    /** «Salir»: the radio off and Spyral closed. */
    fun quit()

    /** The menu opened: the radio needs Spotify at hand. */
    fun opened()

    /** The bar was dropped on the X. */
    fun removed()
    fun songImage(imageId: String, done: (Bitmap?) -> Unit)
}

/**
 * The thin red bar on the right (or, from Configuración, left) edge, over any app, and the menu it opens: the same radio as Spyral's
 * screen, drawn like the PC strip. Lives inside the radio's service; every call is on the main thread.
 */
@SuppressLint("ClickableViewAccessibility")
class EdgeBar(
    private val ctx: Context,
    private val store: Store,
    private val pictures: StationPictures<Bitmap>,
    private val actions: BarActions,
) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val ease = PathInterpolator(0.22f, 0.8f, 0.3f, 1f)

    private var handle: View? = null

    /** The side chosen in Configuración, read each time the bar is shown. */
    private var onLeft = false
    private var handleLp: WindowManager.LayoutParams? = null
    private var menu: Menu? = null

    /** The X at the bottom, only while the bar is being dragged. */
    private var target: ImageView? = null
    private var onX = false
    private var last: Snapshot? = null

    /** Song covers, by Spotify's image id: each one is asked once, as soon as its song starts. */
    private val songImages = LruCache<String, Bitmap>(20)
    private val asking = mutableSetOf<String>()

    /** Station pictures read from the phone, kept with the file's date so each is decoded once. */

    private val hideMenu = Runnable { closeMenu() }

    /** When the menu last closed: a tap on the bar that just closed it (by touching outside) must not reopen it. */
    private var closedAt = 0L

    fun show() {
        // A bar whose removal failed (the permission was taken away meanwhile) may still be Android's:
        // it comes back by itself when the permission does, so a second one is never added.
        handle?.let { h ->
            if (h.isAttachedToWindow) return
            handle = null
        }
        onLeft = store.settings().barLeft
        val line = View(ctx).apply {
            background = GradientDrawable().apply {
                setColor(0xB3FF3B5C.toInt())
                cornerRadius = dp(3).toFloat()
            }
        }
        // The window is 22 dp wide so it is easy to grab; the visible line is 5 dp at the very edge.
        val box = LinearLayout(ctx).apply {
            gravity = if (onLeft) Gravity.START else Gravity.END
            addView(line, LinearLayout.LayoutParams(dp(5), dp(HANDLE_DP)))
        }
        val lp = overlayParams(dp(22), dp(HANDLE_DP), WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN).apply {
            y = clampBarY(store.barY(), screenHeight(), dp(HANDLE_DP))
        }
        var downX = 0f
        var downY = 0f
        var startY = 0
        var gesture = 0 // 0 undecided, 1 moving the bar, 2 opened the menu
        box.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startY = lp.y
                    gesture = 0
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = inward(downX, e.rawX, onLeft)
                    val dy = e.rawY - downY
                    if (gesture == 0 && dx > dp(18) && dx > abs(dy)) {
                        gesture = 2
                        openMenu()
                    } else if (gesture == 0 && abs(dy) > dp(12)) {
                        gesture = 1
                    }
                    if (gesture == 1) {
                        showTarget()
                        aim(e.rawX, e.rawY)
                        lp.x = dragOut(dx, dp(12))
                        lp.y = clampBarY(startY + dy.toInt(), screenHeight(), dp(HANDLE_DP))
                        safely("move") { wm.updateViewLayout(box, lp) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (gesture == 1) dropped(box, lp, close = onX)
                    if (gesture == 0 && SystemClock.uptimeMillis() - closedAt > REOPEN_GUARD_MS) openMenu()
                }
                MotionEvent.ACTION_CANCEL -> if (gesture == 1) dropped(box, lp, close = false)
            }
            true
        }
        if (safely("show") { wm.addView(box, lp) }) {
            handle = box
            handleLp = lp
        }
    }

    /** The finger let go of the bar: on the X it goes away, anywhere else it returns to its edge at that height. */
    private fun dropped(box: View, lp: WindowManager.LayoutParams, close: Boolean) {
        hideTarget()
        if (close) {
            hide()
            actions.removed()
            return
        }
        store.saveBarY(lp.y)
        lp.x = 0
        safely("move") { wm.updateViewLayout(box, lp) }
    }

    private fun showTarget() {
        if (target != null) return
        onX = false
        val x = ImageView(ctx).apply {
            setImageResource(R.drawable.close)
            val pad = dp(20)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Brand.GRAPHITE)
                setStroke(dp(2), Brand.WHITE)
            }
        }
        // Room around the circle, so it can grow without being cut.
        val box = FrameLayout(ctx).apply { addView(x, FrameLayout.LayoutParams(dp(X_DP), dp(X_DP), Gravity.CENTER)) }
        val lp = overlayParams(dp(X_DP + 32), dp(X_DP + 32), WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(40)
        }
        if (safely("target") { wm.addView(box, lp) }) target = x
    }

    /** The X turns red, grows and gives a small buzz while letting go would remove the bar. */
    private fun aim(fingerX: Float, fingerY: Float) {
        val x = target?.takeIf { it.width > 0 } ?: return
        val box = x.parent as View
        val at = IntArray(2)
        box.getLocationOnScreen(at)
        val now = onTarget(fingerX, fingerY, at[0] + box.width / 2f, at[1] + box.height / 2f, dp(X_REACH_DP).toFloat())
        if (now == onX) return
        onX = now
        (x.background as GradientDrawable).setColor(if (now) Brand.RED else Brand.GRAPHITE)
        val size = if (now) 1.3f else 1f
        if (animationsOn()) x.animate().scaleX(size).scaleY(size).setDuration(120).start() else { x.scaleX = size; x.scaleY = size }
        if (now) x.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun hideTarget() {
        val x = target ?: return
        target = null
        onX = false
        safely("close") { wm.removeView(x.parent as View) }
    }

    fun hide() {
        hideTarget()
        closeMenu(animate = false)
        val h = handle ?: return
        // Kept when Android refused the removal: `show` then knows that bar is still there.
        if (safely("hide") { wm.removeView(h) } || !h.isAttachedToWindow) {
            handle = null
            handleLp = null
        }
    }

    /** The phone turned or the screen changed size: keep the bar on screen. */
    fun screenChanged() {
        val h = handle ?: return
        val lp = handleLp ?: return
        hideTarget()
        lp.x = 0
        lp.y = clampBarY(store.barY(), screenHeight(), dp(HANDLE_DP))
        safely("rotate") { wm.updateViewLayout(h, lp) }
        closeMenu(animate = false)
    }

    /** Every new state of the radio, also while the menu is closed, so it opens already up to date. */
    fun update(s: Snapshot) {
        last = s
        s.playing?.imageId?.let { fetchSongImage(it) }
        menu?.draw(s)
    }

    val menuOpen get() = menu != null

    fun coversChanged() {
        menu?.let { m -> last?.let { m.drawReel(it, animateFrom = null) } }
    }

    private fun fetchSongImage(id: String) {
        if (songImages.get(id) != null || !asking.add(id)) return
        actions.songImage(id) { bmp ->
            asking.remove(id)
            if (bmp != null) {
                songImages.put(id, bmp)
                // Only if that song is still the one shown; an answer for an older song is dropped.
                menu?.songImageArrived(id, bmp)
            }
        }
    }

    private fun openMenu() {
        val s = last ?: return
        if (menu != null) {
            restartHide()
            return
        }
        val m = Menu(s)
        val width = minOf(dp(320), ctx.resources.displayMetrics.widthPixels - dp(24))
        m.root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val lp = overlayParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        ).apply {
            x = dp(12)
            val top = (handleLp?.y ?: 0) - dp(40)
            val max = (screenHeight() - m.root.measuredHeight - dp(24)).coerceAtLeast(dp(24))
            y = top.coerceIn(dp(24), max)
        }
        if (!safely("menu") { wm.addView(m.root, lp) }) return
        menu = m
        actions.opened()
        if (animationsOn()) {
            m.root.alpha = 0f
            m.root.translationX = slideFrom(dp(SLIDE_DP).toFloat(), onLeft)
            m.root.animate().alpha(1f).translationX(0f).setDuration(220).setInterpolator(ease).withLayer().start()
        }
        restartHide()
    }

    private fun closeMenu(animate: Boolean = true) {
        val m = menu ?: return
        menu = null
        closedAt = SystemClock.uptimeMillis()
        main.removeCallbacks(hideMenu)
        m.browse.open(null, null) // cancels a tune still waiting
        val remove = {
            m.root.visibility = View.INVISIBLE
            safely("close") { wm.removeView(m.root) }
        }
        if (animate && animationsOn()) {
            // A fade with a short slide: sliding the whole width was cut by the window's own edge and flickered.
            m.root.animate().cancel()
            m.root.animate().alpha(0f).translationX(slideFrom(dp(SLIDE_DP).toFloat(), onLeft)).setDuration(200)
                .setInterpolator(android.view.animation.AccelerateInterpolator()).withLayer().withEndAction { remove() }.start()
        } else {
            remove()
        }
    }

    private fun restartHide() {
        main.removeCallbacks(hideMenu)
        main.postDelayed(hideMenu, HIDE_MS)
    }

    /** The open menu. Built each time it opens, from the latest state and the saved pictures. */
    private inner class Menu(first: Snapshot) {
        val browse = Browse(
            count = first.stations.size,
            schedule = { delay, action ->
                val r = Runnable(action)
                main.postDelayed(r, delay)
                ({ main.removeCallbacks(r) })
            },
            tune = { actions.tune(it) },
        )
        private val live = store.settings().liveTuning
        private val slots = List(SLOTS) { ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }
        private val stationName = text(Brand.names(ctx, 600), 18f, Brand.WHITE)
        private val stateLine = text(Brand.body(ctx, 500), 13f, Brand.RED)
        private val songCover = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = GradientDrawable().apply { setColor(Brand.GRAY) }
        }
        private val songName = text(Brand.names(ctx, 500), 15f, Brand.WHITE)
        private val artist = text(Brand.body(ctx, 400), 12f, Brand.MUTED)
        private val heart = ImageView(ctx).apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            contentDescription = "Me gusta"
            setOnClickListener { actions.like() }
        }
        private val logo = ImageView(ctx).apply {
            setImageResource(R.drawable.spotify_logo_white)
            contentDescription = "Spotify"
        }
        private val songTexts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        private val songMark = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        private val offButton = button("Apagar", R.drawable.power) { actions.off() }
        private val refreshButton = button("Actualizar", R.drawable.refresh) { if (last?.refreshing != true) actions.refresh() }
        private val quitButton = button("Salir", R.drawable.close) { actions.quit() }
        private var shownImage: String? = null
        private var reelView: FrameLayout? = null

        /** Where the covers fit in the reel as it is now (before layout, the widest menu is assumed). */
        private fun spots(): ReelSpots {
            val w = reelView?.width?.takeIf { it > 0 } ?: dp(320 - 28 - 40)
            return reelSpots(w / 2f, dp(BIG_DP).toFloat(), dp(48).toFloat(), dp(36).toFloat(), dp(GAP_DP).toFloat(), dp(2).toFloat())
        }

        val root: LinearLayout = object : LinearLayout(ctx) {
            override fun dispatchTouchEvent(e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    closeMenu()
                    return true
                }
                restartHide()
                return super.dispatchTouchEvent(e)
            }
        }

        init {
            browse.open(first.current, first.stations.indexOfFirst { it.uri == store.lastStation() }.takeIf { it >= 0 })
            root.orientation = LinearLayout.VERTICAL
            root.setPadding(dp(14), dp(12), dp(14), dp(8))
            root.background = GradientDrawable().apply {
                setColor(Brand.GRAPHITE)
                cornerRadius = dp(18).toFloat()
            }
            root.addView(reel(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(84)))
            stationName.gravity = Gravity.CENTER
            stateLine.gravity = Gravity.CENTER
            root.addView(stationName, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
            root.addView(stateLine)
            root.addView(songRow(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(SONG_ROW_DP)).apply { topMargin = dp(12) })
            root.addView(View(ctx).apply { setBackgroundColor(Brand.LINE) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { topMargin = dp(10) })
            // The three buttons the same: drawn icon, same text, centered on one line.
            root.addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER
                isBaselineAligned = false
                addView(offButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_VERTICAL })
                addView(refreshButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_VERTICAL })
                addView(quitButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_VERTICAL })
            })
            drawReel(first, animateFrom = null)
            draw(first)
        }

        fun draw(s: Snapshot) {
            drawNames(s, fade = false)
            val instead = Texts.insteadOfSong(s)
            val song = s.playing
            // INVISIBLE, never GONE: the menu keeps the same size while a station loads (the user disliked it jumping).
            if (instead != null || song == null) {
                songName.text = instead ?: Texts.OFF
                artist.text = ""
                songCover.visibility = View.INVISIBLE
                songMark.visibility = View.INVISIBLE
            } else {
                songName.text = song.name
                artist.text = song.artist
                songCover.visibility = View.VISIBLE
                songMark.visibility = View.VISIBLE
                heart.setImageResource(if (s.liked == true) R.drawable.heart_full else R.drawable.heart_empty)
                if (song.imageId != shownImage) {
                    shownImage = song.imageId
                    songCover.setImageBitmap(song.imageId?.let { songImages.get(it) })
                }
            }
            offButton.visibility = if (s.mode == Mode.OFF) View.INVISIBLE else View.VISIBLE
            refreshButton.text = Texts.refreshLabel(s)
            refreshButton.alpha = if (s.refreshing) 0.6f else 1f
        }

        fun songImageArrived(id: String, bmp: Bitmap) {
            if (id == shownImage) songCover.setImageBitmap(bmp)
        }

        private fun drawNames(s: Snapshot, fade: Boolean) {
            val c = browse.center
            stationName.text = s.stations.getOrNull(c)?.name ?: ""
            stateLine.text = Texts.stateLine(s, c, live)
            if (fade && animationsOn()) {
                for (v in listOf(stationName, stateLine)) {
                    v.alpha = 0f
                    v.animate().alpha(1f).setDuration(ANIM_MS).start()
                }
            }
        }

        private fun step(delta: Int) {
            val s = last ?: return
            val from = browse.center
            browse.step(delta, s.current, live)
            moved(s, from)
        }

        private fun choose(index: Int) {
            val s = last ?: return
            val from = browse.center
            browse.choose(index, s.current)
            moved(s, from)
        }

        private fun moved(s: Snapshot, from: Int) {
            if (browse.center == from) return
            drawReel(s, animateFrom = from)
            drawNames(s, fade = true)
        }

        /** Places the covers around the center; with `animateFrom`, they slide there and the new center grows (240 ms). */
        fun drawReel(s: Snapshot, animateFrom: Int?) {
            val n = s.stations.size
            if (n == 0) return
            val c = browse.center
            val spots = spots()
            val delta = animateFrom?.let { shortest(it, c, n) } ?: 0
            val animate = animateFrom != null && delta != 0 && animationsOn()
            slots.forEachIndexed { i, v ->
                val offset = i - SLOTS / 2
                val station = Math.floorMod(c + offset, n)
                val shown = visible(offset, n) && place(offset, spots) != null
                v.visibility = if (shown) View.VISIBLE else View.INVISIBLE
                if (shown) v.setImageDrawable(picture(s, station))
                v.tag = station
                val to = place(offset, spots) ?: hidden(offset)
                v.animate().cancel()
                if (animate) {
                    val back = (offset + delta).coerceIn(-SLOTS / 2, SLOTS / 2)
                    val from = place(back, spots) ?: hidden(back)
                    from.applyTo(v)
                    v.animate().translationX(to.x).scaleX(to.scale).scaleY(to.scale).alpha(if (shown) to.alpha else 0f)
                        .setDuration(ANIM_MS).setInterpolator(ease).start()
                } else {
                    to.applyTo(v)
                    if (!shown) v.alpha = 0f
                }
            }
        }

        private fun picture(s: Snapshot, station: Int): Drawable {
            val uri = s.stations[station].uri
            val bmp = stationBitmap(uri)
            return if (bmp != null) {
                bmp.toDrawable(ctx.resources)
            } else {
                LookDrawable(lookFor(station))
            }
        }

        private fun reel(): View {
            val covers = FrameLayout(ctx).apply { clipChildren = true }
            reelView = covers
            // The places depend on the reel's real width, known only after layout.
            covers.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ ->
                if (r - l != or - ol) last?.let { s -> covers.post { drawReel(s, animateFrom = null) } }
            }
            val ring = View(ctx).apply {
                background = GradientDrawable().apply {
                    setColor(0)
                    setStroke(dp(2), Brand.RED)
                    cornerRadius = dp(6).toFloat()
                }
            }
            for (v in slots) covers.addView(v, FrameLayout.LayoutParams(dp(BIG_DP), dp(BIG_DP), Gravity.CENTER))
            covers.addView(ring, FrameLayout.LayoutParams(dp(BIG_DP + 8), dp(BIG_DP + 8), Gravity.CENTER))
            var downX = 0f
            var downY = 0f
            var stepped = 0
            covers.setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.x
                        downY = e.y
                        stepped = 0
                    }
                    MotionEvent.ACTION_MOVE -> {
                        // One station per 48 dp of swipe: to the left shows the next ones.
                        val steps = ((downX - e.x) / dp(48)).toInt()
                        while (stepped < steps) { step(+1); stepped++ }
                        while (stepped > steps) { step(-1); stepped-- }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (stepped == 0 && abs(e.x - downX) < dp(10) && abs(e.y - downY) < dp(10)) tapAt(covers, e.x, e.y)
                    }
                }
                true
            }
            val row = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
            row.addView(arrow("‹") { step(-1) })
            row.addView(covers, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            row.addView(arrow("›") { step(+1) })
            return row
        }

        /** The tapped cover: the one nearest to the touch, among those on screen. */
        private fun tapAt(covers: FrameLayout, x: Float, y: Float) {
            val half = covers.width / 2f
            val hit = slots.filter { it.isVisible }.minByOrNull { abs(half + it.translationX - x) } ?: return
            val size = dp(BIG_DP) * hit.scaleX
            if (abs(half + hit.translationX - x) > size / 2 + dp(6) || abs(covers.height / 2f - y) > size / 2 + dp(6)) return
            (hit.tag as? Int)?.let { choose(it) }
        }

        private fun songRow(): View {
            songTexts.addView(songName)
            songTexts.addView(artist)
            songMark.addView(heart, LinearLayout.LayoutParams(dp(32), dp(32)))
            songMark.addView(logo, LinearLayout.LayoutParams(dp(70), dp(20)).apply { topMargin = dp(2) })
            return LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(SONG_ROW_DP)
                addView(songCover, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(10) })
                addView(songTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(songMark, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })
            }
        }

        private fun arrow(label: String, tap: () -> Unit) = text(Brand.body(ctx, 500), 22f, Brand.MUTED).apply {
            text = label
            gravity = Gravity.CENTER
            setPadding(dp(6), 0, dp(6), 0)
            setOnClickListener { tap() }
        }

        private fun button(label: String, icon: Int? = null, tap: () -> Unit) = text(Brand.body(ctx, 500), 13f, Brand.WHITE).apply {
            text = label
            if (icon != null) {
                setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
                compoundDrawablePadding = dp(6)
            }
            // Without the font's extra top and bottom space, the text sits level with the icon.
            includeFontPadding = false
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnClickListener { tap() }
        }
    }

    private fun text(face: android.graphics.Typeface, sp: Float, color: Int) = TextView(ctx).apply {
        typeface = face
        textSize = sp
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    /** A cover's place in the reel: center 72 dp, neighbors 48 dp, the outer ones 36 dp and faded. */
    private class Place(val x: Float, val scale: Float, val alpha: Float) {
        fun applyTo(v: View) {
            v.translationX = x
            v.scaleX = scale
            v.scaleY = scale
            v.alpha = alpha
        }
    }

    private fun place(offset: Int, spots: ReelSpots): Place? {
        val a = abs(offset)
        val x = when (a) {
            0 -> 0f
            1 -> spots.neighbor ?: return null
            2 -> spots.outer ?: return null
            else -> return null
        }
        val size = when (a) { 0 -> BIG_DP; 1 -> 48; else -> 36 }
        return Place(sign(offset.toFloat()) * x, size / BIG_DP.toFloat(), if (a >= 2) 0.6f else 1f)
    }

    /** Off the reel, beyond the outer covers, for the ones that slide out. */
    private fun hidden(offset: Int) = Place(sign(offset.toFloat()) * dp(200), 36f / BIG_DP, 0f)

    /** Which places show a station: never the same station twice on screen. */
    private fun visible(offset: Int, count: Int): Boolean {
        val a = abs(offset)
        if (a > 2) return false
        return a <= (count - 1) / 2 || (count % 2 == 0 && offset == count / 2)
    }

    /** The shortest way around the reel from `from` to `to` (negative = backwards). */
    private fun shortest(from: Int, to: Int, n: Int): Int {
        val forward = Math.floorMod(to - from, n)
        return if (forward <= n / 2) forward else forward - n
    }

    private fun stationBitmap(uri: String): Bitmap? = pictures.get(uri)

    private fun overlayParams(w: Int, h: Int, extraFlags: Int) = WindowManager.LayoutParams(
        w,
        h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or extraFlags,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or if (onLeft) Gravity.START else Gravity.END }

    /** Android's "remove animations" (animator scale 0) turns every movement off, like Windows' "reduce motion". */
    private fun animationsOn() = ValueAnimator.areAnimatorsEnabled()

    private fun screenHeight() = ctx.resources.displayMetrics.heightPixels

    private fun dp(v: Int) = Brand.dp(ctx, v)

    /** WindowManager throws when the "show over other apps" permission was taken away: then the bar just hides. */
    private fun safely(what: String, block: () -> Unit): Boolean = try {
        block()
        true
    } catch (e: RuntimeException) {
        Log.w("Spyral", "edge bar $what failed: ${e.javaClass.simpleName}")
        if (what != "hide" && what != "close" && what != "target") {
            handle = null
            handleLp = null
            menu = null
        }
        false
    }


    private companion object {
        const val HANDLE_DP = 64
        const val BIG_DP = 72
        const val GAP_DP = 8
        const val X_DP = 60

        /** How near the middle of the X the finger must be. */
        const val X_REACH_DP = 56
        const val SLOTS = 7
        const val ANIM_MS = 240L
        const val SONG_ROW_DP = 58
        /** The menu closes by itself this long after the last touch (chosen by the user). */
        const val HIDE_MS = 8_000L
        const val REOPEN_GUARD_MS = 400L
        const val SLIDE_DP = 24
    }
}
