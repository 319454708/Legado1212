package io.legado.app.help.update

import androidx.annotation.Keep
import io.legado.app.constant.AppConst
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.http.newCallResponse
import io.legado.app.help.http.okHttpClient
import io.legado.app.help.http.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import splitties.init.appCtx
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * 阅读·Q 应用内更新检测。
 *
 * 只访问自有仓库 319454708/Legado1212 的 GitHub Releases，不访问上游/官方仓库：
 * - 主体版「阅读·Q」（包名 io.legado.app.yuedu.q / .q.release）只匹配 LegadoQ_v<版本>_public_arm64-v8a.apk；
 * - 共存版「阅读·Q1」（包名 io.legado.app.yuedu.q1 / .q1.release）只匹配 LegadoQ1_v<版本>_public_arm64-v8a.apk。
 * 源码 zip、私发包（文件名带 _id_ 等）、通用包、armv7 包一律跳过，草稿 Release 也跳过。
 * 下载完成后由 [UpdateApkVerifier] 再核对包名与签名，一致才打开安装。
 */
@Keep
@Suppress("unused")
object AppUpdateGitHub : AppUpdate.AppUpdateInterface {

    private const val RELEASES_API =
        "https://api.github.com/repos/${UpdateApkVerifier.OWNER_REPO}/releases?per_page=30"
    private const val REQUEST_TIMEOUT_MS = 15000L

    private val updateClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(13, TimeUnit.SECONDS)
            .build()
    }

    private val manualHint: String
        get() = "请稍后重试，或到发布页手动下载：${UpdateApkVerifier.RELEASES_PAGE}"

    /** 当前安装包对应的文件名规则（严格匹配 + 取版本号）；非阅读·Q 包抛出带提示的异常 */
    private fun currentApkRules(): Pair<Regex, Regex> {
        return UpdateApkVerifier.currentApkRules(appCtx.packageName)
            ?: throw NoStackTraceException("当前应用包名不支持应用内更新，$manualHint")
    }

    private data class Candidate(
        val versionName: String,
        val note: String,
        val downloadUrl: String,
        val fileName: String,
    )

    private suspend fun getReleasesJson(): String {
        val result: String? = try {
            withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
                val res = updateClient.newCallResponse {
                    url(RELEASES_API)
                    header("Accept", "application/vnd.github+json")
                    header("X-GitHub-Api-Version", "2022-11-28")
                }
                val code = res.code
                if (!res.isSuccessful) {
                    runCatching { res.close() }
                    throw NoStackTraceException(
                        when (code) {
                            403, 429 -> "请求过于频繁或被限制访问（HTTP $code），$manualHint"
                            404 -> "找不到发布页面（HTTP 404），$manualHint"
                            else -> "服务器返回异常（HTTP $code），$manualHint"
                        }
                    )
                }
                val body = res.body.text()
                res.close()
                body
            }
        } catch (e: NoStackTraceException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw NoStackTraceException("网络连接超时，$manualHint")
        } catch (e: IOException) {
            throw NoStackTraceException("网络连接失败（${e.localizedMessage ?: "无法访问 GitHub"}），$manualHint")
        }
        if (result == null) {
            throw NoStackTraceException("网络请求超时，$manualHint")
        }
        if (result.isBlank()) {
            throw NoStackTraceException("获取新版本失败：服务器返回空数据，$manualHint")
        }
        return result
    }

    private fun parseCandidates(body: String, apkRegex: Regex, nameRegex: Regex): List<Candidate> {
        val releases: JSONArray = try {
            JSONArray(body)
        } catch (e: Exception) {
            throw NoStackTraceException("获取新版本失败：数据格式异常，$manualHint")
        }
        val candidates = ArrayList<Candidate>()
        for (i in 0 until releases.length()) {
            val release = releases.optJSONObject(i) ?: continue
            if (release.optBoolean("draft", false)) continue
            val note = release.optString("body").takeIf { it != "null" }.orEmpty()
            val assets = release.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val asset = assets.optJSONObject(j) ?: continue
                val name = asset.optString("name").takeIf { it != "null" }.orEmpty()
                val url = asset.optString("browser_download_url").takeIf { it != "null" }.orEmpty()
                val state = asset.optString("state")
                val contentType = asset.optString("content_type")
                if (state != "uploaded") continue
                if (!contentType.equals("application/vnd.android.package-archive", ignoreCase = true)) continue
                if (!url.startsWith(UpdateApkVerifier.DOWNLOAD_PREFIX)) continue
                if (url.substringAfterLast('/') != name) continue
                val match = nameRegex.matchEntire(name) ?: continue
                if (!apkRegex.matches(name)) continue
                candidates.add(Candidate(match.groupValues[1], note, url, name))
            }
        }
        return candidates
    }

    private fun matchingCandidates(body: String): List<Candidate> {
        val (apkRegex, versionRegex) = currentApkRules()
        return parseCandidates(body, apkRegex, versionRegex)
    }

    override fun check(scope: CoroutineScope): Coroutine<AppUpdate.UpdateInfo> {
        return Coroutine.async(scope) {
            val candidates = matchingCandidates(getReleasesJson())
            val currentVersion = AppConst.appInfo.versionName
            val latest = candidates
                .fold(null as Candidate?) { best, item ->
                    when {
                        best == null -> item
                        compareVersion(item.versionName, best.versionName) > 0 -> item
                        else -> best
                    }
                }
            if (latest == null || compareVersion(latest.versionName, currentVersion) <= 0) {
                throw NoStackTraceException("已是最新版本（当前 $currentVersion）")
            }
            AppUpdate.UpdateInfo(
                latest.versionName,
                latest.note,
                latest.downloadUrl,
                latest.fileName
            )
        }
    }

    override fun getAllVariants(scope: CoroutineScope): Coroutine<List<AppUpdate.UpdateInfo>> {
        return Coroutine.async(scope) {
            matchingCandidates(getReleasesJson())
                .sortedWith { a, b -> compareVersion(b.versionName, a.versionName) }
                .distinctBy { it.fileName }
                .take(10)
                .map {
                    AppUpdate.UpdateInfo(
                        it.versionName,
                        it.note,
                        it.downloadUrl,
                        it.fileName
                    )
                }
        }
    }

    /** 按 . 分段做数字比较，形如 3.26.122807；不同段数缺失部分按 0 处理 */
    private fun compareVersion(a: String, b: String): Int {
        val partsA = a.split(".")
        val partsB = b.split(".")
        val size = maxOf(partsA.size, partsB.size)
        for (i in 0 until size) {
            val pa = partsA.getOrElse(i) { "0" }
            val pb = partsB.getOrElse(i) { "0" }
            val na = pa.toLongOrNull()
            val nb = pb.toLongOrNull()
            val cmp = if (na != null && nb != null) na.compareTo(nb) else pa.compareTo(pb)
            if (cmp != 0) return cmp
        }
        return 0
    }
}
