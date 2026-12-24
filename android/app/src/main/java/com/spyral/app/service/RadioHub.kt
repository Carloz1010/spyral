package com.spyral.app.service

import android.content.Context
import android.graphics.Bitmap
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.spyral.app.radio.Snapshot
import com.spyral.app.radio.Track
import java.util.concurrent.CopyOnWriteArraySet

/** What a screen can ask the radio to do. */
sealed interface Order {
    data class Tune(val station: Int) : Order
    data object Off : Order
    data class Refresh(val force: Boolean) : Order
    data object Like : Order
    data object Quit : Order
    /** The editor saved new stations (already in stations.json). */
    data object Stations : Order
    /** Configuración moved the edge bar to the other side. */
    data object BarSide : Order
}

/** What Spyral's screen asks the running service for: things only the service can reach. Main thread. */
interface ScreenLink {
    /** A song cover from Spotify; `done` runs on the main thread, with null if Spotify could not give it. */
    fun songImage(imageId: String, done: (Bitmap?) -> Unit)

    /** What the station's clock says plays now; `done` runs on the main thread. */
    fun nowOn(station: Int, done: (Track?) -> Unit)

    /** The station's cover saved on the phone, or null while there is none. */
    fun stationPicture(uri: String): Bitmap?
}

/**
 * Meeting point between screens and the background service: the Spotify pass (kept only in memory,
 * never written or logged), the latest snapshot, and the orders.
 */
object RadioHub {
    /** The Web API pass from Spotify's sign-in. It lasts about an hour. */
    @Volatile var token: String? = null

    /** elapsedRealtime when `token` stops working. */
    @Volatile var tokenUntilMs: Long = 0

    @Volatile var snapshot: Snapshot? = null
        private set

    @Volatile var running = false
        internal set

    /** Set by the running service, null when it is not running. */
    @Volatile var link: ScreenLink? = null
        internal set

    /** Called on the main thread when station covers changed on the phone. */
    val coverListeners: MutableSet<() -> Unit> = CopyOnWriteArraySet()

    /** Called on the main thread with every new snapshot. */
    val listeners: MutableSet<(Snapshot) -> Unit> = CopyOnWriteArraySet()

    /** Called on the main thread when Spyral closes («Salir»): an open screen closes with it. */
    val quitListeners: MutableSet<() -> Unit> = CopyOnWriteArraySet()

    private val main = Handler(Looper.getMainLooper())

    /** The pass, if it still has more than a minute left. */
    fun validToken(): String? = token?.takeIf { SystemClock.elapsedRealtime() < tokenUntilMs - 60_000 }

    /** Starts the service. `playLast` plays the last station heard (when the person opens Spyral). */
    fun start(ctx: Context, playLast: Boolean) {
        ctx.startForegroundService(Intent(ctx, RadioService::class.java).putExtra(RadioService.EXTRA_PLAY_LAST, playLast))
    }

    fun send(ctx: Context, order: Order) {
        if (!running) return
        val intent = Intent(ctx, RadioService::class.java)
        when (order) {
            is Order.Tune -> intent.putExtra(RadioService.EXTRA_ORDER, "tune").putExtra(RadioService.EXTRA_STATION, order.station)
            Order.Off -> intent.putExtra(RadioService.EXTRA_ORDER, "off")
            is Order.Refresh -> intent.putExtra(RadioService.EXTRA_ORDER, "refresh").putExtra(RadioService.EXTRA_FORCE, order.force)
            Order.Like -> intent.putExtra(RadioService.EXTRA_ORDER, "like")
            Order.Quit -> intent.putExtra(RadioService.EXTRA_ORDER, "quit")
            Order.Stations -> intent.putExtra(RadioService.EXTRA_ORDER, "stations")
            Order.BarSide -> intent.putExtra(RadioService.EXTRA_ORDER, "barside")
        }
        ctx.startService(intent)
    }

    /** Lets the service check again whether it may show the edge bar (after the permission screen). */
    fun poke(ctx: Context) {
        if (running) ctx.startService(Intent(ctx, RadioService::class.java))
    }

    /** The service closed («Salir»): an old snapshot must not be shown as if the radio were still on. */
    internal fun forget() {
        snapshot = null
    }

    private var lastLine = ""

    internal fun publish(s: Snapshot) {
        snapshot = s
        // No secrets here: station, mode and song only, to measure the radio on the phone. «Actualizar»
        // publishes once per station with nothing new for the log: a line is written only when it changes.
        val line = "${s.mode} station=${s.current} song=${s.playing?.name} at=${s.playing?.positionMs} problem=${s.problem}"
        if (line != lastLine) Log.i("Spyral", line)
        lastLine = line
        main.post { listeners.forEach { it(s) } }
    }
}
