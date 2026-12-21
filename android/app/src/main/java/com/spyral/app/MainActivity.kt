package com.spyral.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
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
import com.spyral.app.store.Store
import com.spyral.app.ui.Brand
import com.spyral.app.ui.Estela
import com.spyral.app.ui.MainScreen
import com.spyral.app.ui.ScreenActions
import com.spyral.app.ui.SettingsActions
import com.spyral.app.ui.TestSettings
import com.spyral.app.ui.Texts

/** Spyral's screen: the radio («Estela»), and the settings view behind the gear. */
class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var host: FrameLayout
    private lateinit var screen: MainScreen
    private lateinit var settings: TestSettings
    private val listener: (Snapshot) -> Unit = { screen.show(it) }
    private val coversListener: () -> Unit = { screen.coversChanged() }

    private val leaveSettings = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = showRadio()
    }

    private val signIn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val res = AuthorizationClient.getResponse(result.resultCode, result.data)
        if (res.type == AuthorizationResponse.Type.TOKEN) {
            RadioHub.token = res.accessToken
            RadioHub.tokenUntilMs = SystemClock.elapsedRealtime() + res.expiresIn * 1000L
            if (RadioHub.running) RadioHub.send(this, Order.Refresh(force = false)) else RadioHub.start(this, playLast = true)
        } else {
            Log.i("Spyral", "Spotify sign-in answered ${res.type}: ${res.error}")
            say(Texts.problem(Connector.signInProblem(res.error)))
            // Without the Web API pass the radio still plays the saved stations.
            RadioHub.start(this, playLast = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Graphite under the status and navigation bars too, with light icons on it, on every Android version.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        store = Store(filesDir) { assets.open("stations.json").bufferedReader().use { it.readText() } }
        screen = MainScreen(this, screenActions())
        settings = TestSettings(this, store, settingsActions())
        host = FrameLayout(this).apply { setBackgroundColor(Brand.GRAPHITE) }
        // Android draws Spyral under the status and navigation bars: keep the content clear of them.
        ViewCompat.setOnApplyWindowInsetsListener(host) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(host)
        onBackPressedDispatcher.addCallback(this, leaveSettings)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        // Without a Client ID there is nothing to play yet: start where it is typed.
        if (store.settings().clientId.isBlank()) showSettings() else showRadio()
        // Only on a real start: turning the phone builds the screen again and must not ask Spotify again.
        if (savedInstanceState == null && store.settings().clientId.isNotBlank()) askSpotify()
    }

    override fun onStart() {
        super.onStart()
        RadioHub.listeners += listener
        RadioHub.coverListeners += coversListener
        screen.show(RadioHub.snapshot)
    }

    override fun onResume() {
        super.onResume()
        settings.resume(Settings.canDrawOverlays(this))
        RadioHub.poke(this)
    }

    override fun onStop() {
        RadioHub.listeners -= listener
        RadioHub.coverListeners -= coversListener
        screen.stop()
        super.onStop()
    }

    private fun showRadio() {
        leaveSettings.isEnabled = false
        swap(screen.view)
        screen.show(RadioHub.snapshot)
    }

    private fun showSettings() {
        leaveSettings.isEnabled = true
        settings.resume(Settings.canDrawOverlays(this))
        swap(settings.view)
    }

    private fun swap(v: View) {
        if (v.parent === host) return
        host.removeAllViews()
        host.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    /** Spotify's sign-in: quick and silent once allowed. It gives App Remote's permission and the 60-minute pass. */
    private fun askSpotify() {
        val id = store.settings().clientId
        if (id.isBlank()) {
            say(Texts.problem(Problem.NO_CLIENT_ID))
            return
        }
        val request = AuthorizationRequest.Builder(id, AuthorizationResponse.Type.TOKEN, REDIRECT_URI)
            .setScopes(arrayOf("app-remote-control", "user-library-read", "user-library-modify"))
            .build()
        signIn.launch(AuthorizationClient.createLoginActivityIntent(this, request))
    }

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
    }

    private fun settingsActions() = object : SettingsActions {
        override fun saveClientId(id: String) {
            store.saveSettings(store.settings().copy(clientId = id))
            askSpotify()
        }

        override fun allowOverlay() {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
        }

        override fun quit() {
            RadioHub.send(this@MainActivity, Order.Quit)
            finish()
        }

        override fun back() = showRadio()
    }
}
