package io.legado.app.help.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import cn.hutool.crypto.digest.DigestUtil
import java.io.File

/**
 * 阅读·Q 自有更新仓库与安装包校验。
 *
 * 应用内更新只认自有仓库 319454708/Legado1212 的 Release；下载完成后、打开安装器之前，
 * 再核对安装包的包名与签名证书是否和当前安装的应用一致，一致才允许安装。
 */
object UpdateApkVerifier {

    const val OWNER_REPO = "319454708/Legado1212"
    const val RELEASES_PAGE = "https://github.com/$OWNER_REPO/releases"
    const val DOWNLOAD_PREFIX = "https://github.com/$OWNER_REPO/releases/download/"

    /** 主体版「阅读·Q」公开包：LegadoQ_v<版本>_public_arm64-v8a.apk */
    private val MAIN_APK_REGEX = Regex("""^LegadoQ_v\d+(?:\.\d+)*_public_arm64-v8a\.apk$""")
    private val MAIN_VERSION_REGEX = Regex("""^LegadoQ_v(\d+(?:\.\d+)*)_public_arm64-v8a\.apk$""")

    /** 共存版「阅读·Q1」公开包：LegadoQ1_v<版本>_public_arm64-v8a.apk */
    private val COEXIST_APK_REGEX = Regex("""^LegadoQ1_v\d+(?:\.\d+)*_public_arm64-v8a\.apk$""")
    private val COEXIST_VERSION_REGEX = Regex("""^LegadoQ1_v(\d+(?:\.\d+)*)_public_arm64-v8a\.apk$""")

    /**
     * 当前安装包对应的文件名规则：first = 严格匹配整个文件名，second = 带版本号分组。
     * 非阅读·Q 包名返回 null。主体只认 LegadoQ_，共存只认 LegadoQ1_。
     */
    fun currentApkRules(packageName: String): Pair<Regex, Regex>? {
        return when {
            packageName == "io.legado.app.yuedu.q" || packageName.startsWith("io.legado.app.yuedu.q.") ->
                MAIN_APK_REGEX to MAIN_VERSION_REGEX
            packageName == "io.legado.app.yuedu.q1" || packageName.startsWith("io.legado.app.yuedu.q1.") ->
                COEXIST_APK_REGEX to COEXIST_VERSION_REGEX
            else -> null
        }
    }

    /**
     * 是否是自有仓库 Release 上传的阅读·Q 公开安装包下载地址。
     * 只认 download 前缀 + 严格的公开包文件名，源码 zip、私发包（带 _id_ 等）、通用包、armv7 包一律返回 false。
     */
    fun isOwnUpdateAsset(url: String?, fileName: String?): Boolean {
        if (url.isNullOrBlank() || fileName.isNullOrBlank()) return false
        if (!url.startsWith(DOWNLOAD_PREFIX)) return false
        if (!MAIN_APK_REGEX.matches(fileName) && !COEXIST_APK_REGEX.matches(fileName)) return false
        // 地址最后一段必须就是该文件名，防止文件名与地址对不上
        return url.substringAfterLast('/') == fileName
    }

    /**
     * 校验下载到的安装包：包名必须等于当前应用包名，签名证书必须与当前应用一致（可覆盖安装）。
     *
     * @return null 表示校验通过，否则返回失败原因（给用户看的提示）
     */
    fun verifyDownloadedApk(context: Context, uri: Uri): String? {
        val tempFile = File(context.cacheDir, "update_apk_verify.apk")
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return "无法读取下载的安装包"
            val pm = context.packageManager
            val archive = archivePackageInfo(pm, tempFile.absolutePath)
                ?: return "安装包无法解析或已损坏"
            val archivePackage = archive.packageName
            if (archivePackage != context.packageName) {
                return "包名不一致（安装包：$archivePackage，当前应用：${context.packageName}）"
            }
            val archiveSig = signerSha256List(archive)
            val selfInfo = installedPackageInfo(pm, context.packageName)
            val selfSig = selfInfo?.let { signerSha256List(it) }
            if (archiveSig.isEmpty() || selfSig.isNullOrEmpty()) {
                return "无法读取签名信息"
            }
            if (archiveSig != selfSig) {
                return "签名与当前应用不一致"
            }
            null
        } catch (e: Throwable) {
            "校验出错（${e.localizedMessage ?: e.javaClass.simpleName}）"
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun archivePackageInfo(pm: PackageManager, path: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        @Suppress("DEPRECATION")
        return pm.getPackageArchiveInfo(path, flags)
    }

    private fun installedPackageInfo(pm: PackageManager, packageName: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        @Suppress("DEPRECATION")
        return runCatching { pm.getPackageInfo(packageName, flags) }.getOrNull()
    }

    private fun signerSha256List(info: PackageInfo): List<String> {
        val signatures: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        if (signatures.isNullOrEmpty()) return emptyList()
        return signatures.map { DigestUtil.sha256Hex(it.toByteArray()).uppercase() }.sorted()
    }
}
