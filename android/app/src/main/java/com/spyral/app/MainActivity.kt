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
import com.spyral.app.ui.DASHBOARD_URL
import com.spyral.app.ui.shouldAskSpotify
import com.spyral.app.radio.wantsWebPass
import com.spyral.app.ui.TermsActions
import com.spyral.app.ui.TermsScreen
import com.spyral.app.ui.mustAccept
import com.spyral.app.ui.termsVersion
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
    private enum class Page { TERMS, RADIO, EDITOR, SETTINGS, WELCOME, READING }

    private lateinit var store: Store
    private lateinit var host: FrameLayout
    private lateinit var screen: MainScreen
    private lateinit var editor: StationEditor
    private lateinit var settings: SettingsScreen
    private lateinit var welcome: WelcomeScreen
    private lateinit var terms: TermsScreen

    /** The date of the agreement bundled with this copy of Spyral. */
    private var termsDate = ""
    private var page = Page.RADIO

    /** The last refusal from Spotify's sign-in; the welcome shows it in step 2. */
    /** What Spotify's last refused sign-in means for the person; null when nothing was refused. */
    private var signInProblem: String? = null

    /** The welcome was opened by «Cambiar Client ID»: it goes back to Configuración. */
    private var welcomeFromSettings = false

    private val main = Handler(Looper.getMainLooper())
    private val network = Executors.newSingleThreadExecutor()
    private val listener: (Snapshot) -> Unit = { s ->
        screen.show(s)
        // The welcome follows what the radio finds (Spotify missing, no Premium, permission taken away).
        if (page == Page.WELCOME && spotifyProblem() != shownSpotifyProblem) showWelcome()
    }

    /** What step 2 said when the welcome was last drawn. */
    private var shownSpotifyProblem: String? = null

    /**
     * True while Spotify's screen was opened only to renew the one-hour pass for song lengths, for someone
     * whose setup already works: a failure then just plays without it, never sends back to the welcome.
     */
    private var askingForPass = false
    private val coversListener: () -> Unit = { screen.coversChanged() }

    private val backToRadio = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = when (page) {
            Page.WELCOME, Page.READING -> showSettings()
            // Unsaved changes: the editor asks before closing.
            Page.EDITOR -> if (editor.leave()) showRadio() else Unit
            else -> showRadio()
        }
    }

    private val signIn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val res = AuthorizationClient.getResponse(result.resultCode, result.data)
        if (res.type == AuthorizationResponse.Type.TOKEN) {
            signInProblem = null
            if (!store.settings().spotifyAllowed) store.saveSettings(store.settings().copy(spotifyAllowed = true))
            RadioHub.token = res.accessToken
            RadioHub.tokenUntilMs = SystemClock.elapsedRealtime() + res.expiresIn * 1000L
            if (RadioHub.running) RadioHub.send(this, Order.Refresh(force = false)) else RadioHub.start(this, playLast = true)
        } else if (askingForPass) {
            Log.i("Spyral", "Spotify pass not renewed (${res.type}): playing without it")
            if (!RadioHub.running) RadioHub.start(this, playLast = true)
        } else {
            Log.i("Spyral", "Spotify sign-in answered ${res.type}: ${res.error}")
            val problem = Connector.signInProblem(res.error)
            // Without internet nothing is wrong with the setup: the radio plays the saved stations.
            // A refusal asked from Configuración keeps its way back there.
            if (problem != Problem.OFFLINE) {
                signInProblem = Texts.signInMessage(res.type.name, res.error)
                store.saveSettings(store.settings().copy(spotifyAllowed = false))
                showWelcome()
            }
            RadioHub.start(this, playLast = true)
        }
        askingForPass = false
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
        val termsText = assets.open("terms.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
        termsDate = termsVersion(termsText)
        terms = TermsScreen(this, termsText, termsActions())
        host = FrameLayout(this).apply { setBackgroundColor(Brand.GRAPHITE) }
        // Android draws Spyral under the status and navigation bars: keep the content clear of them.
        ViewCompat.setOnApplyWindowInsetsListener(host) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(host)
        onBackPressedDispatcher.addCallback(this, backToRadio)
        when {
            // Nothing happens before the agreement is accepted: no Spotify, no radio.
            mustAccept(store.settings().acceptedTerms, termsDate) -> showTerms()
            savedInstanceState != null -> restore(savedInstanceState)
            else -> begin()
        }
    }

    /** After the agreement: the radio, or the welcome when something is missing. */
    private fun begin() {
        if (ready(setup())) showRadio() else showWelcome()
        // Only on a real start: turning the phone builds the screen again and must not ask Spotify again.
        val s = store.settings()
        val wantsPass = wantsWebPass(store.stations().map { it.uri }, store.cache(), System.currentTimeMillis(), store.webWaitUntil())
        if (shouldAskSpotify(s.clientId, s.spotifyAllowed, RadioHub.validToken() != null, wantsPass)) {
            askSpotify(forPass = s.spotifyAllowed)
        } else if (s.clientId.isNotBlank() && !RadioHub.running) {
            // Spotify said yes before and nothing new needs looking up: straight to the radio, no Spotify screen.
            RadioHub.start(this, playLast = true)
        }
    }

    override fun onStart() {
        super.onStart()
        RadioHub.listeners += listener
        RadioHub.coverListeners += coversListener
        screen.onScreen(screen.view.parent === host)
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
        screen.onScreen(false)
        super.onStop()
    }

    override fun onDestroy() {
        network.shutdownNow()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PAGE, page.name)
        outState.putString(KEY_PROBLEM, signInProblem)
        outState.putBoolean(KEY_FOR_PASS, askingForPass)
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
        signInProblem = b.getString(KEY_PROBLEM)
        askingForPass = b.getBoolean(KEY_FOR_PASS)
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
            Page.READING.name -> showReading()
            else -> showRadio()
        }
    }

    // ---- Pages ----

    private fun showTerms() {
        page = Page.TERMS
        // BACK leaves Spyral, as «No acepto» does.
        backToRadio.isEnabled = false
        terms.show(reading = false)
        swap(terms.view)
    }

    /** The agreement again, from Configuración: only to read it. */
    private fun showReading() {
        page = Page.READING
        backToRadio.isEnabled = true
        terms.show(reading = true)
        swap(terms.view)
    }

    private fun showRadio() {
        // Without a Client ID (or a required permission) the radio never starts: the guide shows what is missing,
        // never a «Conectando con Spotify…» that waits forever.
        if (!ready(setup())) return showWelcome()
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
        shownSpotifyProblem = spotifyProblem()
        welcome.show(setup(), welcomeInfo(), welcomeFromSettings)
        swap(welcome.view)
    }

    private fun swap(v: View) {
        // The radio page's progress bar and spinning spiral run only while it is the page shown.
        screen.onScreen(v === screen.view)
        if (v.parent === host) return
        host.removeAllViews()
        host.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    // ---- What the phone says ----

    /**
     * Why step 2 is not done: Spotify's refused sign-in or, known only once the radio tried, Spotify missing
     * from the phone or an account without Premium.
     */
    private fun spotifyProblem(): String? = signInProblem ?: RadioHub.snapshot?.problem
        ?.takeIf { it == Problem.NOT_INSTALLED || it == Problem.NO_PREMIUM || it == Problem.NO_PERMISSION }?.let(Texts::problem)

    private fun setup() = SetupState(
        clientId = store.settings().clientId.isNotBlank(),
        spotify = spotifyProblem() == null,
        overlay = Settings.canDrawOverlays(this),
        notifications = NotificationManagerCompat.from(this).areNotificationsEnabled(),
        xiaomi = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true),
    )

    private fun welcomeInfo() = WelcomeInfo(
        packageName = packageName,
        sha1 = signingCertificate()?.let(::fingerprint),
        redirect = REDIRECT_URI,
        clientId = store.settings().clientId,
        spotifyProblem = spotifyProblem(),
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
    private fun askSpotify(forPass: Boolean = false) {
        askingForPass = forPass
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

    private fun termsActions() = object : TermsActions {
        override fun accept() {
            // A quick double tap must not open Spotify's sign-in twice.
            if (page != Page.TERMS) return
            store.saveSettings(store.settings().copy(acceptedTerms = termsDate))
            begin()
        }

        override fun decline() {
            // A newer agreement refused while the radio runs: Spyral closes completely.
            RadioHub.send(this@MainActivity, Order.Quit)
            finish()
        }

        override fun back() = showSettings()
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

        override fun readTerms() = showReading()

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

        override fun share(text: String) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            startActivity(Intent.createChooser(send, "Enviar los datos para el panel de Spotify"))
        }

        override fun openDashboard() {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, DASHBOARD.toUri()))
            } catch (_: android.content.ActivityNotFoundException) {
                say(DASHBOARD)
            }
        }

        override fun saveClientId(id: String) {
            store.saveSettings(store.settings().copy(clientId = id, spotifyAllowed = false))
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
            // Spotify may have changed meanwhile (installed, Premium now): the radio asks it again.
            RadioHub.poke(this@MainActivity)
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
        const val DASHBOARD = DASHBOARD_URL
        const val KEY_PAGE = "page"
        const val KEY_PROBLEM = "signInProblem"
        const val KEY_FOR_PASS = "askingForPass"
        const val KEY_FROM_SETTINGS = "welcomeFromSettings"
        const val KEY_TYPED_ID = "typedClientId"
        const val KEY_NAMES = "draftNames"
        const val KEY_URIS = "draftUris"
        const val KEY_TYPED_LINK = "typedLink"
    }
}
