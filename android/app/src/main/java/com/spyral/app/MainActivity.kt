package com.spyral.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.spotify.sdk.android.auth.AuthorizationClient
import com.spotify.sdk.android.auth.AuthorizationRequest
import com.spotify.sdk.android.auth.AuthorizationResponse
import com.spyral.app.radio.Snapshot
import com.spyral.app.service.Order
import com.spyral.app.service.RadioHub
import com.spyral.app.spotify.Connector
import com.spyral.app.spotify.Problem
import com.spyral.app.spotify.REDIRECT_URI
import com.spyral.app.spotify.httpGet
import com.spyral.app.store.StationConfig
import com.spyral.app.store.Store
import com.spyral.app.ui.Brand
import com.spyral.app.ui.EditorActions
import com.spyral.app.ui.Estela
import com.spyral.app.ui.MainScreen
import com.spyral.app.ui.ScreenActions
import com.spyral.app.ui.SettingsActions
import com.spyral.app.ui.SettingsScreen
import com.spyral.app.ui.SetupState
import com.spyral.app.ui.StationEditor
import com.spyral.app.ui.Texts
import com.spyral.app.ui.WelcomeActions
import com.spyral.app.ui.WelcomeInfo
import com.spyral.app.ui.WelcomeScreen
import com.spyral.app.ui.fingerprint
import com.spyral.app.ui.firstRequired
import com.spyral.app.ui.oembedTitle
import com.spyral.app.ui.ready
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.Executors

/** Spyral's screen: the radio («Estela»), the station editor, Configuración and the welcome. */
class MainActivity : ComponentActivity() {
    private enum class Page { RADIO, EDITOR, SETTINGS, WELCOME }

    private lateinit var store: Store
    private lateinit var host: FrameLayout
    private lateinit var screen: MainScreen
    private lateinit var editor: StationEditor
    private lateinit var settings: SettingsScreen
    private lateinit var welcome: WelcomeScreen
    private var page = Page.RADIO

    /** The last refusal from Spotify's sign-in; the welcome shows it in step 2. */
    private var signInProblem: Problem? = null

    /** The welcome was opened by «Cambiar Client ID»: it goes back to Configuración. */
    private var welcomeFromSettings = false

    private val main = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadExecutor()
    private val listener: (Snapshot) -> Unit = { screen.show(it) }
    private val coversListener: () -> Unit = { screen.coversChanged() }

    private val backToRadio = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = if (page == Page.WELCOME) showSettings() else showRadio()
    }

    private val signIn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val res = AuthorizationClient.getResponse(result.resultCode, result.data)
        if (res.type == AuthorizationResponse.Type.TOKEN) {
            signInProblem = null
            RadioHub.token = res.accessToken
            RadioHub.tokenUntilMs = SystemClock.elapsedRealtime() + res.expiresIn * 1000L
            if (RadioHub.running) RadioHub.send(this, Order.Refresh(force = false)) else RadioHub.start(this, playLast = true)
        } else {
            Log.i("Spyral", "Spotify sign-in answered ${res.type}: ${res.error}")
            val problem = Connector.signInProblem(res.error)
            // Without internet nothing is wrong with the setup: the radio plays the saved stations.
            // A refusal asked from Configuración keeps its way back there.
            if (problem != Problem.OFFLINE) {
                signInProblem = problem
                showWelcome()
            }
            RadioHub.start(this, playLast = true)
        }
        if (page == Page.WELCOME) showWelcome()
    }

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Refused for good, Android no longer asks: its settings page is the only way left.
        if (!granted && Build.VERSION.SDK_INT >= 33 && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            openAppSettings(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        }
        if (page == Page.WELCOME) showWelcome()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Graphite under the status and navigation bars too, with light icons on it, on every Android version.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        store = Store(filesDir) { assets.open("stations.json").bufferedReader().use { it.readText() } }
        screen = MainScreen(this, screenActions())
        editor = StationEditor(this, editorActions())
        settings = SettingsScreen(this, versionName(), settingsActions())
        welcome = WelcomeScreen(this, welcomeActions())
        host = FrameLayout(this).apply { setBackgroundColor(Brand.GRAPHITE) }
        // Android draws Spyral under the status and navigation bars: keep the content clear of them.
        ViewCompat.setOnApplyWindowInsetsListener(host) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(host)
        onBackPressedDispatcher.addCallback(this, backToRadio)
        if (savedInstanceState != null) {
            restore(savedInstanceState)
        } else {
            if (ready(setup())) showRadio() else showWelcome()
            // Only on a real start: turning the phone builds the screen again and must not ask Spotify again.
            if (store.settings().clientId.isNotBlank()) askSpotify()
        }
    }

    override fun onStart() {
        super.onStart()
        RadioHub.listeners += listener
        RadioHub.coverListeners += coversListener
        screen.show(RadioHub.snapshot)
    }

    override fun onResume() {
        super.onResume()
        // Back from Android's permission screens: show what changed.
        when (page) {
            Page.SETTINGS -> settings.show(store.settings(), Settings.canDrawOverlays(this))
            Page.WELCOME -> showWelcome()
            else -> Unit
        }
        RadioHub.poke(this)
    }

    override fun onStop() {
        RadioHub.listeners -= listener
        RadioHub.coverListeners -= coversListener
        screen.stop()
        super.onStop()
    }

    override fun onDestroy() {
        network.shutdownNow()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PAGE, page.name)
        outState.putString(KEY_PROBLEM, signInProblem?.name)
        outState.putBoolean(KEY_FROM_SETTINGS, welcomeFromSettings)
        outState.putString(KEY_TYPED_ID, welcome.typed)
        if (page == Page.EDITOR) {
            val list = editor.stations()
            outState.putStringArrayList(KEY_NAMES, ArrayList(list.map { it.name }))
            outState.putStringArrayList(KEY_URIS, ArrayList(list.map { it.uri }))
            outState.putString(KEY_TYPED_LINK, editor.typed())
        }
    }

    private fun restore(b: Bundle) {
        signInProblem = b.getString(KEY_PROBLEM)?.let { n -> Problem.entries.firstOrNull { it.name == n } }
        welcomeFromSettings = b.getBoolean(KEY_FROM_SETTINGS)
        welcome.typed = b.getString(KEY_TYPED_ID) ?: ""
        when (b.getString(KEY_PAGE)) {
            Page.EDITOR.name -> {
                val names = b.getStringArrayList(KEY_NAMES).orEmpty()
                val uris = b.getStringArrayList(KEY_URIS).orEmpty()
                val draft = names.zip(uris) { n, u -> StationConfig(n, u) }.takeIf { it.isNotEmpty() }
                showEditor(draft, b.getString(KEY_TYPED_LINK) ?: "")
            }
            Page.SETTINGS.name -> showSettings()
            Page.WELCOME.name -> showWelcome()
            else -> showRadio()
        }
    }

    // ---- Pages ----

    private fun showRadio() {
        page = Page.RADIO
        backToRadio.isEnabled = false
        swap(screen.view)
        screen.show(RadioHub.snapshot)
    }

    private fun showEditor(draft: List<StationConfig>? = null, typed: String = "") {
        page = Page.EDITOR
        backToRadio.isEnabled = true
        editor.open(store.stations(), store.ownStations(), draft, typed)
        swap(editor.view)
    }

    private fun showSettings() {
        page = Page.SETTINGS
        backToRadio.isEnabled = true
        settings.show(store.settings(), Settings.canDrawOverlays(this))
        swap(settings.view)
    }

    private fun showWelcome() {
        page = Page.WELCOME
        // From Configuración BACK returns there; a first welcome has nowhere to go back to.
        backToRadio.isEnabled = welcomeFromSettings
        welcome.show(setup(), welcomeInfo(), welcomeFromSettings)
        swap(welcome.view)
    }

    private fun swap(v: View) {
        if (v.parent === host) return
        host.removeAllViews()
        host.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    // ---- What the phone says ----

    private fun setup() = SetupState(
        clientId = store.settings().clientId.isNotBlank(),
        spotify = signInProblem == null,
        overlay = Settings.canDrawOverlays(this),
        notifications = NotificationManagerCompat.from(this).areNotificationsEnabled(),
        xiaomi = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true),
    )

    private fun welcomeInfo() = WelcomeInfo(
        packageName = packageName,
        sha1 = signingCertificate()?.let(::fingerprint),
        redirect = REDIRECT_URI,
        clientId = store.settings().clientId,
        spotifyProblem = signInProblem?.let(Texts::problem),
    )

    /** The certificate this copy of Spyral is signed with: Spotify's dashboard asks for its SHA-1. */
    @Suppress("DEPRECATION")
    private fun signingCertificate(): ByteArray? = try {
        if (Build.VERSION.SDK_INT >= 28) {
            packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()?.toByteArray()
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: PackageManager.NameNotFoundException) {
        ""
    }

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    /** Spotify's sign-in: quick and silent once allowed. It gives App Remote's permission and the 60-minute pass. */
    private fun askSpotify() {
        val id = store.settings().clientId
        if (id.isBlank()) return showWelcome()
        val request = AuthorizationRequest.Builder(id, AuthorizationResponse.Type.TOKEN, REDIRECT_URI)
            .setScopes(arrayOf("app-remote-control", "user-library-read", "user-library-modify"))
            .build()
        signIn.launch(AuthorizationClient.createLoginActivityIntent(this, request))
    }

    private fun allowOverlay() {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
    }

    private fun openAppSettings(action: String) {
        val intent = if (action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) {
            Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        } else {
            Intent(action, "package:$packageName".toUri())
        }
        try {
            startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
        }
    }

    // ---- Actions ----

    private fun screenActions() = object : ScreenActions {
        override fun tune(station: Int) = RadioHub.send(this@MainActivity, Order.Tune(station))
        override fun off() = RadioHub.send(this@MainActivity, Order.Off)
        override fun refresh() = RadioHub.send(this@MainActivity, Order.Refresh(force = true))
        override fun like() = RadioHub.send(this@MainActivity, Order.Like)
        override fun powerOn() {
            val s = RadioHub.snapshot ?: return
            Estela.powerOnStation(s, store.lastStation())?.let { tune(it) }
        }
        override fun openSettings() = showSettings()
        override fun openEditor() = showEditor()
    }

    private fun editorActions() = object : EditorActions {
        override fun save(stations: List<StationConfig>) {
            try {
                store.saveStations(stations)
            } catch (_: IOException) {
                return editor.saveFailed()
            }
            RadioHub.send(this@MainActivity, Order.Stations)
            showRadio()
        }

        override fun reset() {
            store.resetStations()
            RadioHub.send(this@MainActivity, Order.Stations)
            showRadio()
        }

        override fun back() = showRadio()

        override fun nameOf(uri: String, done: (String?) -> Unit) {
            val link = "https://open.spotify.com/playlist/" + uri.removePrefix("spotify:playlist:")
            try {
                network.execute {
                    val answer = httpGet(OEMBED + URLEncoder.encode(link, "UTF-8"), null)
                    val name = answer?.takeIf { it.code == 200 }?.let { oembedTitle(it.body) }
                    main.post { if (!isDestroyed) done(name) }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                done(null)
            }
        }

        override fun picture(uri: String): Bitmap? = RadioHub.link?.stationPicture(uri)
    }

    private fun settingsActions() = object : SettingsActions {
        override fun liveTuning(on: Boolean) = store.saveSettings(store.settings().copy(liveTuning = on))

        override fun barLeft(left: Boolean) {
            store.saveSettings(store.settings().copy(barLeft = left))
            RadioHub.send(this@MainActivity, Order.BarSide)
            settings.show(store.settings(), Settings.canDrawOverlays(this@MainActivity))
        }

        override fun allowOverlay() = this@MainActivity.allowOverlay()
        override fun askSpotifyAgain() = askSpotify()

        override fun changeClientId() {
            welcomeFromSettings = true
            showWelcome()
        }

        override fun quit() {
            RadioHub.send(this@MainActivity, Order.Quit)
            finish()
        }

        override fun back() = showRadio()
    }

    private fun welcomeActions() = object : WelcomeActions {
        override fun copy(label: String, value: String) {
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, value))
            // Android 13 and later show their own notice when something is copied.
            if (Build.VERSION.SDK_INT < 33) say("Copiado")
        }

        override fun openDashboard() {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, DASHBOARD.toUri()))
            } catch (_: android.content.ActivityNotFoundException) {
                say(DASHBOARD)
            }
        }

        override fun saveClientId(id: String) {
            store.saveSettings(store.settings().copy(clientId = id))
            signInProblem = null
            welcomeFromSettings = false
            showWelcome()
            askSpotify()
        }

        override fun askSpotify() = this@MainActivity.askSpotify()
        override fun allowOverlay() = this@MainActivity.allowOverlay()

        override fun allowNotifications() {
            if (Build.VERSION.SDK_INT >= 33) {
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                openAppSettings(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            }
        }

        override fun openBatterySettings() = openAppSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)

        override fun check() {
            val s = setup()
            val missing = firstRequired(s)
            if (missing != null) return welcome.notReady(missing)
            welcomeFromSettings = false
            if (!RadioHub.running) RadioHub.start(this@MainActivity, playLast = true) else RadioHub.poke(this@MainActivity)
            showRadio()
        }

        override fun back() = showSettings()
    }

    private companion object {
        const val OEMBED = "https://open.spotify.com/oembed?url="
        const val DASHBOARD = "https://developer.spotify.com/dashboard"
        const val KEY_PAGE = "page"
        const val KEY_PROBLEM = "signInProblem"
        const val KEY_FROM_SETTINGS = "welcomeFromSettings"
        const val KEY_TYPED_ID = "typedClientId"
        const val KEY_NAMES = "draftNames"
        const val KEY_URIS = "draftUris"
        const val KEY_TYPED_LINK = "typedLink"
    }
}
