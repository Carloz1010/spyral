package com.spyral.app.spotify

import com.spotify.android.appremote.api.error.CouldNotFindSpotifyApp
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectorTest {
    @Test
    fun anyConnectFailureWithoutInternetIsOffline() {
        // Offline, Spotify waits 60 s and then says it could not authenticate.
        assertEquals(Problem.OFFLINE, Connector.problemOf(RuntimeException("Could not authenticate"), online = false))
    }

    @Test
    fun withInternetTheErrorKeepsItsMeaning() {
        assertEquals(Problem.LOST, Connector.problemOf(RuntimeException("x"), online = true))
        assertEquals(Problem.NOT_INSTALLED, Connector.problemOf(CouldNotFindSpotifyApp(), online = false))
    }

    @Test
    fun signInWithoutInternetIsOfflineNotMissingPermission() {
        assertEquals(Problem.OFFLINE, Connector.signInProblem("NO_INTERNET_CONNECTION"))
        assertEquals(Problem.NO_PERMISSION, Connector.signInProblem("AUTHENTICATION_SERVICE_UNKNOWN_ERROR"))
    }
}
