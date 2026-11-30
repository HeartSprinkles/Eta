package io.github.mangi.eta.data.update

import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AppStrings
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** GitHub 最新 Release 信息，[version] 已去掉 tag 的 v 前缀。 */
internal data class AppLatestRelease(
    val version: String,
    val url: String,
)

/** A null URL selects the in-app release check. Package suffixes (including CI's empty one) are irrelevant. */
internal fun independentReleasePageForBuild(isDebug: Boolean = BuildConfig.DEBUG): String? =
    if (isDebug) BuildConfig.FORK_RELEASES_URL else null

/**
 * 正式版应用更新检查：读取配置的 fork 最新公开 Release 并与当前版本比较。
 * 最新 Release 接口返回 404 时视为没有可用发布版；其他网络与响应错误抛 [IOException]。
 */
internal object AppUpdateChecker {

    fun fetchLatest(httpClient: OkHttpClient = client): AppLatestRelease? {
        val request = Request.Builder()
            .url(BuildConfig.FORK_LATEST_RELEASE_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (!response.isSuccessful) {
                throw IOException(
                    AppStrings.get(
                        R.string.update_err_github_release_http,
                        "GitHub Release 请求失败（HTTP %1\$d）",
                        response.code,
                    ),
                )
            }
            val json = runCatching { JSONObject(response.body.string()) }
                .getOrElse {
                    throw IOException(
                        AppStrings.get(
                            R.string.update_err_github_release_invalid_json,
                            "GitHub Release 响应不是有效 JSON",
                        ),
                        it,
                    )
                }
            val tag = json.opt("tag_name") as? String
            val url = json.optString("html_url").trim()
            if (tag.isNullOrBlank() || url.isEmpty()) {
                throw IOException(
                    AppStrings.get(
                        R.string.update_err_github_release_missing_fields,
                        "GitHub Release 响应缺少 tag_name/html_url",
                    ),
                )
            }
            // Validate the raw tag before dropping the optional v for display (e.g. vv4.1.0 is invalid).
            if (AppUpdateVersion.parse(tag) == null) {
                throw ProtocolException("tag_name")
            }
            return AppLatestRelease(version = tag.removePrefix("v"), url = url)
        }
    }

    fun isNewer(latest: String, current: String): Boolean {
        val latestVersion = AppUpdateVersion.parse(latest) ?: return false
        val currentVersion = AppUpdateVersion.parse(current) ?: return false
        return latestVersion > currentVersion
    }

    private val client = OkHttpClient.Builder()
        // Keep the update source pinned to the configured fork.
        .followRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private const val USER_AGENT = "Eta-Update-Checker"
}
