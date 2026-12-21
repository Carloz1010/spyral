package com.spyral.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spyral.app.MainActivity
import com.spyral.app.radio.AndroidDucker
import com.spyral.app.radio.Library
import com.spyral.app.radio.Mode
import com.spyral.app.radio.Radio
import com.spyral.app.spotify.AppRemoteCatalog
import com.spyral.app.spotify.AppRemotePlayer
import com.spyral.app.spotify.Connector
import com.spyral.app.spotify.Problem
import com.spyral.app.spotify.WebApi
import com.spyral.app.spotify.httpGet
import com.spyral.app.store.Store
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Keeps the radio alive in the background: Android lets it run while it shows one minimal, silent
 * notification (without it, the phone closes Spyral when it leaves the recent apps). Owns the link
 * with Spotify and reconnects alone when it drops.
 */
class RadioService : Service() {
    companion object {
        const val EXTRA_PLAY_LAST = "playLast"
        const val EXTRA_ORDER = "order"
        const val EXTRA_STATION = "station"
        const val EXTRA_FORCE = "force"
        private const val CHANNEL = "fondo"
        private const val NOTIFICATION_ID = 8
        private const val TAG = "Spyral"
        private const val TICK_MS = 200L
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val player = AppRemotePlayer()
    private lateinit var store: Store
    private lateinit var radio: Radio
    @Volatile private var remote: SpotifyAppRemote? = null
    private var connecting = false
    private var radioStarted = false
    private var playLast = false
    private var retries = 0

    /** Set in onDestroy: late answers from Spotify after that are ignored. */
    @Volatile private var destroyed = false

    private val tick = object : Runnable {
        override fun run() {
            if (RadioHub.snapshot?.mode == Mode.PLAYING) radio.onTick()
            main.postDelayed(this, TICK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        showNotification()
        store = Store(filesDir) { assets.open("stations.json").bufferedReader().use { it.readText() } }
        val library = Library(store, AppRemoteCatalog { remote }, WebApi(::httpGet)) { System.currentTimeMillis() }
        radio = Radio(
            player,
            AndroidDucker(getSystemService(AudioManager::class.java)),
            library,
            store,
            { SystemClock.elapsedRealtime() },
            { block -> runOnWorker(block) },
            { RadioHub.validToken() },
            online = ::hasInternet,
        )
        radio.onSnapshot = { RadioHub.publish(it) }
        RadioHub.running = true
        main.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        showNotification()
        val order = intent?.getStringExtra(EXTRA_ORDER)
        if (order == "quit") {
            radio.turnOff()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!radioStarted && intent?.getBooleanExtra(EXTRA_PLAY_LAST, false) == true) playLast = true
        if (remote == null && !connecting) connect()
        when (order) {
            "tune" -> radio.tune(intent.getIntExtra(EXTRA_STATION, 0))
            "off" -> radio.turnOff()
            "refresh" -> radio.refresh(intent.getBooleanExtra(EXTRA_FORCE, false))
            "like" -> radio.likeCurrent()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        RadioHub.running = false
        main.removeCallbacksAndMessages(null)
        val r = remote
        // Last in line: steps already queued (like the Off before «Salir») still reach Spotify first.
        worker.execute {
            player.attach(null)
            r?.let { SpotifyAppRemote.disconnect(it) }
        }
        worker.shutdown()
        super.onDestroy()
    }

    private fun connect() {
        connecting = true
        Connector.connect(this, store.settings().clientId, ::hasInternet) { r, problem ->
            if (destroyed) {
                r?.let { SpotifyAppRemote.disconnect(it) }
                return@connect
            }
            connecting = false
            if (r != null) {
                remote = r
                player.attach(r)
                retries = 0
                radio.report(problem)
                if (problem == Problem.NO_PREMIUM) return@connect
                if (!radioStarted) {
                    radioStarted = true
                    radio.start(playLast)
                    radio.refresh(force = false)
                } else {
                    radio.reconnected()
                }
            } else {
                remote = null
                player.attach(null)
                radio.report(problem)
                Log.i(TAG, "Spotify link: $problem")
                if (problem == Problem.LOST || problem == Problem.OFFLINE) reconnectLater()
            }
        }
    }

    /** Every 5 s three times, then every minute. */
    private fun reconnectLater() {
        val delay = if (retries < 3) 5_000L else 60_000L
        retries++
        main.postDelayed({ if (!destroyed && remote == null && !connecting) connect() }, delay)
    }

    /** True when Android says the phone has a working internet connection (airplane mode = false). */
    private fun hasInternet(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Runs a radio step on the worker; after the service closed, late steps are dropped instead of crashing. */
    private fun runOnWorker(block: () -> Unit) {
        if (destroyed || worker.isShutdown) return
        try {
            worker.execute { safely(block) }
        } catch (_: RejectedExecutionException) {
            // The service closed between the check and the call.
        }
    }

    private fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            // One failed step must never close the radio; the next order starts clean.
            Log.w(TAG, "radio step failed: ${e.javaClass.simpleName}")
        }
    }

    private fun showNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        // IMPORTANCE_MIN: no status bar icon and no sound; it sits folded at the bottom of the shade.
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Spyral en segundo plano", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Spyral")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, n, type)
    }
}
