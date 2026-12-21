package com.spyral.app.spotify

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.CouldNotFindSpotifyApp
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.OfflineModeException
import com.spotify.android.appremote.api.error.UnsupportedFeatureVersionException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.android.appremote.api.Connector as RemoteConnector

const val REDIRECT_URI = "spyral://callback"

private const val CAPABILITIES_TIMEOUT_MS = 10_000L

object Connector {
    /**
     * Connects to the Spotify app without showing its own permission screen (Android 14 blocks it from
     * the background; the permission is asked from our screen instead). `done` runs on the main thread:
     * once with the connection or the problem, and again with (null, LOST) if a working link drops later.
     */
    fun connect(ctx: Context, clientId: String, online: () -> Boolean, done: (SpotifyAppRemote?, Problem?) -> Unit) {
        if (clientId.isBlank()) return done(null, Problem.NO_CLIENT_ID)
        if (!SpotifyAppRemote.isSpotifyInstalled(ctx)) return done(null, Problem.NOT_INSTALLED)
        val params = ConnectionParams.Builder(clientId)
            .setRedirectUri(REDIRECT_URI)
            .showAuthView(false)
            .build()
        SpotifyAppRemote.connect(ctx.applicationContext, params, object : RemoteConnector.ConnectionListener {
            private var connected = false

            override fun onConnected(remote: SpotifyAppRemote) {
                connected = true
                var answered = false
                fun answer(problem: Problem?) {
                    if (answered) return
                    answered = true
                    done(remote, problem)
                }
                remote.userApi.capabilities
                    .setResultCallback { c -> answer(if (c.canPlayOnDemand) null else Problem.NO_PREMIUM) }
                    .setErrorCallback { answer(null) }
                // If Spotify never answers, go on as connected instead of waiting forever.
                Handler(Looper.getMainLooper()).postDelayed({ answer(null) }, CAPABILITIES_TIMEOUT_MS)
            }

            override fun onFailure(error: Throwable) {
                android.util.Log.i("Spyral", "Spotify connect failed: ${error.javaClass.simpleName}: ${error.message}")
                done(null, if (connected) Problem.LOST else problemOf(error, online()))
            }
        })
    }

    /** Without internet Spotify answers with odd errors (it waits 60 s, then "could not authenticate"): they all mean offline. */
    fun problemOf(error: Throwable, online: Boolean): Problem = when {
        error is CouldNotFindSpotifyApp || error is UnsupportedFeatureVersionException -> Problem.NOT_INSTALLED
        !online -> Problem.OFFLINE
        else -> problemOf(error)
    }

    /** The sign-in screen's error, as a problem to show. */
    fun signInProblem(error: String?): Problem =
        if (error == "NO_INTERNET_CONNECTION") Problem.OFFLINE else Problem.NO_PERMISSION

    private fun problemOf(error: Throwable): Problem = when (error) {
        is CouldNotFindSpotifyApp, is UnsupportedFeatureVersionException -> Problem.NOT_INSTALLED
        is UserNotAuthorizedException, is NotLoggedInException, is AuthenticationFailedException -> Problem.NO_PERMISSION
        is OfflineModeException -> Problem.OFFLINE
        else -> Problem.LOST
    }
}
