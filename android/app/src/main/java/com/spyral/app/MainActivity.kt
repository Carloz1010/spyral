package com.spyral.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import com.spotify.sdk.android.auth.AuthorizationClient
import com.spotify.sdk.android.auth.AuthorizationRequest
import com.spotify.sdk.android.auth.AuthorizationResponse
import com.spyral.app.radio.Mode
import com.spyral.app.radio.Snapshot
import com.spyral.app.service.Order
import com.spyral.app.service.RadioHub
import com.spyral.app.spotify.Connector
import com.spyral.app.spotify.Problem
import com.spyral.app.spotify.REDIRECT_URI
import com.spyral.app.store.Store
import com.spyral.app.ui.Texts

/** Phase 1 test screen: Client ID, Spotify permission, one button per station and the radio's state. */
class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var clientId: EditText
    private lateinit var status: TextView
    private lateinit var stationList: LinearLayout
    private lateinit var likeButton: Button
    private lateinit var overlayButton: Button
    private lateinit var refreshButton: Button
    private var permissionAsked = false
    private val listener: (Snapshot) -> Unit = { show(it) }

    private val signIn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val res = AuthorizationClient.getResponse(result.resultCode, result.data)
        if (res.type == AuthorizationResponse.Type.TOKEN) {
            RadioHub.token = res.accessToken
            RadioHub.tokenUntilMs = SystemClock.elapsedRealtime() + res.expiresIn * 1000L
            if (RadioHub.running) RadioHub.send(this, Order.Refresh(force = false)) else RadioHub.start(this, playLast = true)
        } else {
            Log.i("Spyral", "Spotify sign-in answered ${res.type}: ${res.error}")
            status.text = Texts.problem(Connector.signInProblem(res.error))
            // Without the Web API pass the radio still plays the saved stations.
            RadioHub.start(this, playLast = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(filesDir) { assets.open("stations.json").bufferedReader().use { it.readText() } }
        setContentView(layout())
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (store.settings().clientId.isNotBlank()) askSpotify()
    }

    override fun onStart() {
        super.onStart()
        RadioHub.listeners += listener
        RadioHub.snapshot?.let { show(it) }
    }

    override fun onResume() {
        super.onResume()
        overlayButton.visibility = if (Settings.canDrawOverlays(this)) View.GONE else View.VISIBLE
        RadioHub.poke(this)
    }

    override fun onStop() {
        RadioHub.listeners -= listener
        super.onStop()
    }

    /** Spotify's sign-in: quick and silent once allowed. It gives App Remote's permission and the 60-minute pass. */
    private fun askSpotify() {
        val id = store.settings().clientId
        if (id.isBlank()) {
            status.text = Texts.problem(Problem.NO_CLIENT_ID)
            return
        }
        permissionAsked = true
        val request = AuthorizationRequest.Builder(id, AuthorizationResponse.Type.TOKEN, REDIRECT_URI)
            .setScopes(arrayOf("app-remote-control", "user-library-read", "user-library-modify"))
            .build()
        signIn.launch(AuthorizationClient.createLoginActivityIntent(this, request))
    }

    private fun layout(): View {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        root += TextView(this).apply { text = "Spyral · prueba del motor"; textSize = 20f; setTextColor(RED) }
        clientId = EditText(this).apply {
            hint = "Client ID de tu app de Spotify"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(store.settings().clientId)
        }
        root += clientId
        root += button("Guardar y pedir permiso a Spotify") {
            store.saveSettings(store.settings().copy(clientId = clientId.text.toString().trim()))
            askSpotify()
        }
        status = TextView(this).apply { textSize = 16f; setPadding(0, pad, 0, pad) }
        root += status
        stationList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root += stationList
        root += button("Apagar") { RadioHub.send(this, Order.Off) }
        refreshButton = button("Actualizar") { RadioHub.send(this, Order.Refresh(force = true)) }
        root += refreshButton
        likeButton = button("♡ Me gusta") { RadioHub.send(this, Order.Like) }
        root += likeButton
        overlayButton = button("Permitir mostrar sobre otras apps (barra lateral)") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
        }
        root += overlayButton
        root += Switch(this).apply {
            text = "Sonar mientras recorres las estaciones"
            isChecked = store.settings().liveTuning
            setOnCheckedChangeListener { _: CompoundButton, on: Boolean ->
                store.saveSettings(store.settings().copy(liveTuning = on))
            }
        }
        root += button("Salir") {
            RadioHub.send(this, Order.Quit)
            finish()
        }
        return ScrollView(this).apply { addView(root) }
    }

    private fun show(s: Snapshot) {
        val station = s.current?.let { s.stations.getOrNull(it)?.name }
        val song = s.playing?.let { "${it.name} — ${it.artist}" }
        status.text = listOfNotNull(
            when (s.mode) {
                Mode.OFF -> "Apagada"
                Mode.TUNING -> "Sintonizando $station…"
                Mode.PLAYING -> "Sonando: $station"
            },
            song.takeIf { s.mode == Mode.PLAYING },
            s.problem?.let { Texts.problem(it) },
        ).joinToString("\n")
        refreshButton.text = Texts.refreshLabel(s)
        refreshButton.isEnabled = !s.refreshing
        likeButton.text = if (s.liked == true) "♥ En Me gusta" else "♡ Me gusta"
        stationList.removeAllViews()
        s.stations.forEachIndexed { i, st ->
            val label = when {
                i == s.current && s.mode == Mode.PLAYING -> "${st.name} · Sonando"
                i == s.current && s.mode == Mode.TUNING -> "${st.name} · Sintonizando…"
                else -> st.name
            }
            stationList += button(label) { RadioHub.send(this, Order.Tune(i)) }.apply {
                isEnabled = s.available.getOrElse(i) { false }
            }
        }
    }


    private fun button(label: String, click: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { click() }
    }

    private operator fun LinearLayout.plusAssign(v: View) = addView(v)

    private companion object {
        const val RED = 0xFFFF3B5C.toInt()
    }
}
