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

    private val configuredRepository = BuildConfig.FORK_LATEST_RELEASE_URL
        .removePrefix("https://api.github.com/repos/")
        .removeSuffix("/releases/latest")

    @Test
    fun debugBrowsesTheConfiguredForkAndReleaseKeepsTheInAppCheck() {
        assertEquals(
            "https://github.com/$configuredRepository/releases",
            independentReleasePageForBuild(isDebug = true),
        )
        assertNull(independentReleasePageForBuild(isDebug = false))
    }

    @Test
    fun defaultRouteFollowsBuildTypeIncludingTheProductionIdentityDebugFixture() {
        val expected = if (BuildConfig.BUILD_TYPE == "debug") BuildConfig.FORK_RELEASES_URL else null
        assertEquals(expected, independentReleasePageForBuild())
    }

    @Test
    fun fetchesAndParsesReleaseFromConfiguredEndpoint() {
        val url = "https://github.com/$configuredRepository/releases/tag/v4.1.0"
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
        assertFalse(AppUpdateChecker.isNewer("v3", "3.0.0"))
        assertFalse(AppUpdateChecker.isNewer("3.0.0", "v3"))
        assertFalse(AppUpdateChecker.isNewer("3.1-rc.2+ci.001", "v3.1.0-rc.2"))
    }

    @Test
    fun vPrefixIsIgnored() {
        assertTrue(AppUpdateChecker.isNewer("v3.1.0", "3.0.6"))
        assertFalse(AppUpdateChecker.isNewer("v3.0.6", "3.0.6"))
        assertFalse(AppUpdateChecker.isNewer("3.0.6", "v3.0.6"))
    }

    @Test
    fun debugSuffixIsAPrereleaseInVersionComparison() {
        assertTrue(AppUpdateChecker.isNewer("3.0.6", "3.0.6-debug"))
        assertFalse(AppUpdateChecker.isNewer("3.0.6-debug", "3.0.6"))
        assertTrue(AppUpdateChecker.isNewer("3.0.10", "3.0.9-debug"))
    }

    @Test
    fun buildMetadataIsIgnoredOnBothSides() {
        assertFalse(AppUpdateChecker.isNewer("3.0.6", "3.0.6+a1b2c3d"))
        assertFalse(AppUpdateChecker.isNewer("3.0.6+a1b2c3d", "3.0.6"))
        assertFalse(AppUpdateChecker.isNewer("v3.0.6+CI-1.007", "3.0.6+release.0"))
        assertFalse(AppUpdateChecker.isNewer("3.0.6+release.0", "v3.0.6+CI-1.007"))
        assertTrue(AppUpdateChecker.isNewer("3.0.6", "3.0.6-debug+a1b2c3d"))
        assertTrue(AppUpdateChecker.isNewer("3.0.7", "3.0.6+a1b2c3d"))
        assertTrue(AppUpdateChecker.isNewer("3.0.7+ci.01", "3.0.6+ci.99"))
    }

    @Test
    fun modRevisionRanksOnlyWhenBothSidesCarryIt() {
        assertTrue(AppUpdateChecker.isNewer("4.0.0+mod.2", "4.0.0+mod.1"))
        assertFalse(AppUpdateChecker.isNewer("4.0.0+mod.1", "4.0.0+mod.2"))
        assertFalse(AppUpdateChecker.isNewer("4.0.0+mod.1", "4.0.0+mod.1"))
        // 一方缺 mod 序号时，按 SemVer 忽略元数据，不误报更新。
        assertFalse(AppUpdateChecker.isNewer("4.0.0+mod.1", "4.0.0+ci.9"))
        assertFalse(AppUpdateChecker.isNewer("4.0.0+ci.9", "4.0.0+mod.1"))
        assertFalse(AppUpdateChecker.isNewer("4.0.0+mod.1", "4.0.0"))
        assertFalse(AppUpdateChecker.isNewer("4.0.0", "4.0.0+mod.1"))
        // 核心版本优先于 mod 序号。
        assertTrue(AppUpdateChecker.isNewer("4.0.1+mod.1", "4.0.0+mod.9"))
        assertFalse(AppUpdateChecker.isNewer("4.0.0+mod.9", "4.0.1+mod.1"))
        // 正式版高于同核心预发布，无论 mod 序号。
        assertTrue(AppUpdateChecker.isNewer("4.0.0+mod.1", "4.0.0-rc.10"))
        assertFalse(AppUpdateChecker.isNewer("4.0.0-rc.10", "4.0.0+mod.1"))
        // 非规范 mod 序号（前导零、非数字）忽略，不参与排序。
        assertFalse(AppUpdateChecker.isNewer("4.0.0+mod.01", "4.0.0+mod.1"))
        assertFalse(AppUpdateChecker.isNewer("4.0.0+mod.1", "4.0.0+mod.01"))
        assertFalse(AppUpdateChecker.isNewer("4.0.0+mod.x", "4.0.0+mod.1"))
    }

    @Test
    fun prereleaseOrderFollowsSemVer() {
        val ascending = listOf(
            "1.0.0-0", "1.0.0-A", "1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta",
            "1.0.0-beta", "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0-rc.2",
            "1.0.0-rc.10", "1.0.0",
        )
        for ((older, newer) in ascending.zipWithNext()) {
            assertTrue("$newer > $older", AppUpdateChecker.isNewer(newer, older))
            assertFalse("$older is not newer than $newer", AppUpdateChecker.isNewer(older, newer))
        }
    }

    @Test
    fun metadataDoesNotAlterPrereleaseOrder() {
        assertTrue(AppUpdateChecker.isNewer("v4.1.0-rc.10+ci.01", "4.1.0-rc.2+ci.99"))
        assertFalse(AppUpdateChecker.isNewer("4.1.0-rc.2+ci.99", "v4.1.0-rc.10+ci.01"))
        assertFalse(AppUpdateChecker.isNewer("4.1.0-rc.2+other", "4.1.0-rc.2+ci.99"))
        assertTrue(AppUpdateChecker.isNewer("4.1.0+stable", "v4.1.0-rc.10+ci.01"))
        assertFalse(AppUpdateChecker.isNewer("v4.1.0-rc.10+ci.01", "4.1.0+stable"))
    }

    @Test
    fun numericIdentifiersDoNotOverflow() {
        val smaller = "99999999999999999999"
        val larger = "100000000000000000000"
        assertTrue(AppUpdateChecker.isNewer("$larger.0.0", "$smaller.0.0"))
        assertTrue(AppUpdateChecker.isNewer("1.0.0-rc.$larger", "1.0.0-rc.$smaller"))
    }

    @Test
    fun invalidVersionsOnEitherSideDoNotTriggerAnUpdate() {
        val invalidVersions = listOf(
            "", "nightly", "vv99.0.0", " 99.0.0 ", "099.0.0", "99..0", "999.0.0.1",
            "99.0.0-", "99.0.0-rc.01", "99.0.0-rc..1", "99.0.0+", "99.0.0+ci.",
            "99.0.0+ci..sha", "99.0.0+ci_sha", "99.0.0+ci+sha",
        )
        for (invalid in invalidVersions) {
            assertFalse("Invalid latest: '$invalid'", AppUpdateChecker.isNewer(invalid, "1.0.0"))
            assertFalse("Invalid current: '$invalid'", AppUpdateChecker.isNewer("100.0.0", invalid))
        }
    }

    @Test
    fun malformedReleaseTagIsAResponseErrorNotAnUpdateOrNotFound() {
        val url = "https://github.com/$configuredRepository/releases/tag/bad-tag"
        for (tagJson in listOf("\"vv99.0.0\"", "\"99.0.0+ci..sha\"", "\" 99.0.0 \"", "99")) {
            val client = releaseClient(200, """{"tag_name":$tagJson,"html_url":"$url"}""")
            assertThrows(IOException::class.java) { AppUpdateChecker.fetchLatest(client) }
        }
    }
}
