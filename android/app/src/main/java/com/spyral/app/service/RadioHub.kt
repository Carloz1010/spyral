package com.spyral.app.service

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.spyral.app.radio.Snapshot
import java.util.concurrent.CopyOnWriteArraySet

/** What a screen can ask the radio to do. */
sealed interface Order {
    data class Tune(val station: Int) : Order
    data object Off : Order
    data class Refresh(val force: Boolean) : Order
    data object Like : Order
    data object Quit : Order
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

    /** Called on the main thread with every new snapshot. */
    val listeners: MutableSet<(Snapshot) -> Unit> = CopyOnWriteArraySet()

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
        }
        ctx.startService(intent)
    }

    /** Lets the service check again whether it may show the edge bar (after the permission screen). */
    fun poke(ctx: Context) {
        if (running) ctx.startService(Intent(ctx, RadioService::class.java))
    }

    internal fun publish(s: Snapshot) {
        snapshot = s
        // No secrets here: station, mode and song only, to measure the radio on the phone.
        Log.i("Spyral", "${s.mode} station=${s.current} song=${s.playing?.name} at=${s.playing?.positionMs} problem=${s.problem}")
        main.post { listeners.forEach { it(s) } }
    }
}
