package com.spyral.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.view.WindowManager
import android.view.Display
import android.hardware.display.DisplayManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.ServiceCompat
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spyral.app.MainActivity
import com.spyral.app.radio.AndroidDucker
import com.spyral.app.radio.Library
import com.spyral.app.radio.Mode
import com.spyral.app.radio.Radio
import com.spyral.app.radio.Snapshot
import com.spyral.app.radio.Track
import com.spyral.app.spotify.AppRemoteCatalog
import com.spyral.app.spotify.AppRemotePlayer
import com.spyral.app.spotify.Connector
import com.spyral.app.spotify.Problem
import com.spyral.app.spotify.WebApi
import com.spyral.app.spotify.httpGet
import com.spyral.app.store.Store
import com.spyral.app.ui.BarActions
import com.spyral.app.ui.CoverStore
import com.spyral.app.ui.StationPictures
import com.spyral.app.ui.decodeSampled
import com.spyral.app.ui.EdgeBar
import com.spyral.app.ui.connectingSnapshot
import com.spyral.app.ui.httpBytes
import java.util.concurrent.Executors
import com.spyral.app.ui.namedBySpotify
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

        /** Station pictures: the store itself decides which are due (daily, or every minute without one). */
        private const val COVERS_MS = 60_000L

        /** Station covers are read at this size: the largest place they are shown (screen grid, bar reel). */
        private const val PICTURE_DP = 96
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    /** Pictures (station covers and song covers) wait for the network here, never in the radio's line. */
    private val pictures = Executors.newSingleThreadExecutor()
    private lateinit var covers: CoverStore
    private lateinit var stationPictures: StationPictures<Bitmap>
    private lateinit var bar: EdgeBar
    private val barListener: (Snapshot) -> Unit = { s ->
        bar.update(s)
        // The song-end check runs only while a station plays: switched off, the phone rests.
        main.removeCallbacks(tick)
        if (s.mode == Mode.PLAYING) main.post(tick)
    }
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
            if (RadioHub.snapshot?.mode != Mode.PLAYING) return
            radio.onTick()
            main.postDelayed(this, TICK_MS)
        }
    }

    private val coversTick = object : Runnable {
        override fun run() {
            val uris = (RadioHub.snapshot?.stations ?: store.stations()).map { it.uri }
            // Nobody sees the covers (no bar allowed, no Spyral screen open): Spotify is not asked.
            val seen = android.provider.Settings.canDrawOverlays(this@RadioService) || RadioHub.coverListeners.isNotEmpty()
            if (!seen) {
                main.postDelayed(this, COVERS_MS)
                return
            }
            onPictures {
                val changed = covers.refresh(uris)
                // A station added without internet was saved as «Playlist nueva»: it takes its real name now.
                // Read and saved on the main thread, like the editor's saves, so neither undoes the other.
                val titles = uris.associateWith { covers.title(it) }
                main.post {
                    if (destroyed || !store.ownStations()) return@post
                    val named = namedBySpotify(store.stations()) { titles[it] } ?: return@post
                    store.saveStations(named)
                    radio.useStations(store.stations())
                }
                // New files have a new date: `warmPictures` decodes just those, off the main thread.
                if (changed.isNotEmpty()) main.post { if (!destroyed) warmPictures() }
            }
            main.postDelayed(this, COVERS_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Since Android 11 a window over other apps is added from a context made for it (the phone's screen
     * and the overlay type), not from the service itself; before that, the service is the context.
     */
    private fun barContext(): Context {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return this
        return try {
            val screen = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return this
            createDisplayContext(screen).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } catch (e: RuntimeException) {
            Log.w(TAG, "window context failed: ${e.javaClass.simpleName}")
            this
        }
    }

    /**
     * Decodes the station covers not decoded yet on the pictures thread, then redraws the bar and the
     * screen with them: neither decodes while drawing.
     */
    private fun warmPictures() {
        val jobs = stationPictures.missing((RadioHub.snapshot?.stations ?: store.stations()).map { it.uri })
        if (jobs.isEmpty()) return
        onPictures {
            val done = jobs.map { it to stationPictures.decodeOff(it) }
            main.post {
                if (destroyed) return@post
                done.forEach { (job, picture) -> stationPictures.put(job, picture) }
                bar.coversChanged()
                RadioHub.coverListeners.forEach { it() }
            }
        }
    }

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
            log = { Log.i(TAG, it) },
        )
        radio.onSnapshot = { RadioHub.publish(it) }
        covers = CoverStore(filesDir, { httpGet(it, null) }, ::httpBytes, System::currentTimeMillis)
        stationPictures = StationPictures(covers::file, { decodeSampled(it, (PICTURE_DP * resources.displayMetrics.density).toInt()) })
        bar = EdgeBar(barContext(), store, stationPictures, barActions())
        warmPictures()
        RadioHub.link = screenLink()
        // A screen already open drew drawn looks while there was no service: it can show the real covers now.
        main.post { if (!destroyed) RadioHub.coverListeners.forEach { it() } }
        RadioHub.listeners += barListener
        bar.update(RadioHub.snapshot ?: connectingSnapshot(store.stations(), hasInternet()))
        RadioHub.running = true
        main.post(tick)
        main.post(coversTick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        showNotification()
        val order = intent?.getStringExtra(EXTRA_ORDER)
        if (order == "quit") {
            bar.hide()
            radio.turnOff()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        // The bar shows only with "show over other apps" allowed; checked on every visit to Spyral.
        if (Settings.canDrawOverlays(this)) bar.show() else bar.hide()
        if (!radioStarted && intent?.getBooleanExtra(EXTRA_PLAY_LAST, false) == true) playLast = true
        if (remote == null && !connecting) connect()
        when (order) {
            "tune" -> radio.tune(intent.getIntExtra(EXTRA_STATION, 0))
            "off" -> radio.turnOff()
            "refresh" -> radio.refresh(intent.getBooleanExtra(EXTRA_FORCE, false))
            "like" -> radio.likeCurrent()
            "stations" -> {
                radio.useStations(store.stations())
                // A new station's cover is asked now, not at the next minute's check.
                main.removeCallbacks(coversTick)
                main.post(coversTick)
            }
            "barside" -> if (Settings.canDrawOverlays(this)) {
                bar.hide()
                bar.show()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        RadioHub.running = false
        RadioHub.link = null
        RadioHub.forget()
        RadioHub.listeners -= barListener
        bar.hide()
        main.removeCallbacksAndMessages(null)
        pictures.shutdownNow()
        val r = remote
        // Last in line: steps already queued (like the Off before «Salir») still reach Spotify first.
        worker.execute {
            player.attach(null)
            r?.let { SpotifyAppRemote.disconnect(it) }
        }
        worker.shutdown()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bar.screenChanged()
    }

    private fun barActions() = object : BarActions {
        override fun tune(station: Int) = radio.tune(station)
        override fun off() = radio.turnOff()
        override fun refresh() = radio.refresh(force = true)
        override fun like() = radio.likeCurrent()
        override fun songImage(imageId: String, done: (Bitmap?) -> Unit) {
            onPictures {
                val bmp = player.songImage(imageId)
                main.post { if (!destroyed) done(bmp) }
            }
        }
    }

    private fun screenLink() = object : ScreenLink {
        override fun songImage(imageId: String, done: (Bitmap?) -> Unit) = barActions().songImage(imageId, done)

        override fun nowOn(station: Int, done: (Track?) -> Unit) =
            radio.nowOn(station) { t -> main.post { if (!destroyed) done(t) } }

        override fun stationPicture(uri: String): Bitmap? = stationPictures.get(uri)
    }

    private fun onPictures(block: () -> Unit) {
        if (destroyed || pictures.isShutdown) return
        try {
            pictures.execute { safely(block) }
        } catch (_: RejectedExecutionException) {
            // The service closed between the check and the call.
        }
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
                if (problem == Problem.NO_PREMIUM) {
                    // Let go of Spotify: a later poke (back to Spyral, «Comprobar») asks again, e.g. after upgrading.
                    remote = null
                    player.attach(null)
                    SpotifyAppRemote.disconnect(r)
                    return@connect
                }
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
                // Access removed in the Spotify account, another account, Spotify reinstalled: the next open asks again.
                if (problem == Problem.NO_PERMISSION && store.settings().spotifyAllowed) {
                    store.saveSettings(store.settings().copy(spotifyAllowed = false))
                }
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
