package io.github.mangi.eta.data.update

import io.github.mangi.eta.BuildConfig
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    @Test
    fun fetchesAndParsesReleaseFromConfiguredEndpoint() {
        val repository = BuildConfig.FORK_LATEST_RELEASE_URL
            .removePrefix("https://api.github.com/repos/")
            .removeSuffix("/releases/latest")
        val url = "https://github.com/$repository/releases/tag/v4.1.0"
        val client = releaseClient(200, """{"tag_name":"v4.1.0","html_url":"$url"}""")

        assertEquals(AppLatestRelease("4.1.0", url), AppUpdateChecker.fetchLatest(client))
    }

    @Test
    fun notFoundMeansNoRelease() {
        assertNull(AppUpdateChecker.fetchLatest(releaseClient(404)))
    }

    @Test
    fun otherHttpErrorsStillFail() {
        for (code in listOf(301, 403, 500)) {
            val failure = assertThrows(IOException::class.java) {
                AppUpdateChecker.fetchLatest(releaseClient(code))
            }
            assertTrue(failure.message.orEmpty().contains("HTTP $code"))
        }
    }

    @Test
    fun networkIoFailureIsNotTreatedAsNoRelease() {
        val failure = IOException("offline")
        val client = OkHttpClient.Builder().addInterceptor { throw failure }.build()

        assertSame(failure, assertThrows(IOException::class.java) { AppUpdateChecker.fetchLatest(client) })
    }

    private fun releaseClient(code: Int, body: String = ""): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            assertEquals(BuildConfig.FORK_LATEST_RELEASE_URL, request.url.toString())
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("Test response")
                .body(body.toResponseBody())
                .build()
        }
        .build()

    @Test
    fun newerPatchVersionIsNewer() {
        assertTrue(AppUpdateChecker.isNewer("3.0.7", "3.0.6"))
    }

    @Test
    fun sameVersionIsNotNewer() {
        assertFalse(AppUpdateChecker.isNewer("3.0.6", "3.0.6"))
    }

    @Test
    fun olderVersionIsNotNewer() {
        assertFalse(AppUpdateChecker.isNewer("3.0.5", "3.0.6"))
    }

    @Test
    fun missingSegmentsCountAsZero() {
        assertTrue(AppUpdateChecker.isNewer("3.1", "3.0.9"))
        assertFalse(AppUpdateChecker.isNewer("3.0", "3.0.1"))
    }

    @Test
    fun vPrefixIsIgnored() {
        assertTrue(AppUpdateChecker.isNewer("v3.1.0", "3.0.6"))
        assertFalse(AppUpdateChecker.isNewer("v3.0.6", "3.0.6"))
    }

    @Test
    fun debugSuffixIsIgnored() {
        assertFalse(AppUpdateChecker.isNewer("3.0.6", "3.0.6-debug"))
        assertTrue(AppUpdateChecker.isNewer("3.0.10", "3.0.9-debug"))
    }

    @Test
    fun buildMetadataIsIgnored() {
        assertFalse(AppUpdateChecker.isNewer("3.0.6", "3.0.6+a1b2c3d"))
        assertFalse(AppUpdateChecker.isNewer("3.0.6", "3.0.6-debug+a1b2c3d"))
        assertTrue(AppUpdateChecker.isNewer("3.0.7", "3.0.6+a1b2c3d"))
    }
}
