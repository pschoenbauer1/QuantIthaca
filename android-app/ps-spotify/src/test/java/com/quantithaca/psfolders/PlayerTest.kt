package com.quantithaca.psfolders

import com.quantithaca.spotify.SpotifyError
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.client.ResultUtils
import com.spotify.protocol.types.Types
import java.io.IOException
import java.net.UnknownHostException
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PlayerTest {
    /** As on the phone, where Spotify's answers arrive on the main thread, which also waits for them. */
    @Test(timeout = 5_000)
    fun waitsWithoutBlockingTheThread() = runBlocking {
        val call = CallResult<String>(Types.RequestId.from(1))
        launch { call.deliverResult(ResultUtils.createSuccessfulResult("done")) }
        assertEquals("done", call.result())
    }

    /** Only without any active device may playback move to the phone. */
    @Test
    fun tellsMissingDeviceFromOtherFailures() = runBlocking {
        assertEquals(Online.PLAYING, tryOnline {})
        assertEquals(Online.NO_DEVICE, tryOnline { throw SpotifyError(404) })
        assertEquals(Online.FAILED, tryOnline { throw SpotifyError(403) })
        assertEquals(Online.FAILED, tryOnline { throw IOException("timeout") })
        assertEquals(Online.NO_INTERNET, tryOnline { throw IOException("no internet", UnknownHostException()) })
    }

    @Test(timeout = 5_000)
    fun reportsErrors() {
        val call = CallResult<String>(Types.RequestId.from(1))
        assertThrows(IOException::class.java) {
            runBlocking {
                launch { call.deliverError(IllegalStateException("no")) }
                call.result()
            }
        }
    }
}
