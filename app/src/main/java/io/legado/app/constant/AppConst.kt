package io.legado.app.constant

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.annotation.Keep
import cn.hutool.crypto.digest.DigestUtil
import io.legado.app.BuildConfig
import io.legado.app.help.update.AppVariant
import org.apache.commons.lang3.time.FastDateFormat
import splitties.init.appCtx
import java.util.UUID

@Suppress("ConstPropertyName")
@SuppressLint("SimpleDateFormat")
object AppConst {

    const val APP_TAG = "Legado"

    const val channelIdDownload = "channel_download"
    const val channelIdReadAloud = "channel_read_aloud"
    const val channelIdWeb = "channel_web"

    const val UA_NAME = "User-Agent"

    const val MAX_THREAD = 9

    /** 更新线程数上限（设置项范围 1–999） */
    const val MAX_UPDATE_THREAD = 999
    /** 搜索线程数上限（设置项范围 1–999） */
    const val MAX_SEARCH_THREAD = 999
    /** 下载线程数上限（设置项范围 1–8） */
    const val MAX_DOWNLOAD_THREAD = 8
    /** 向后/向前预下载章节数上限（设置项范围 0–9999） */
    const val MAX_PRE_DOWNLOAD_NUM = 9999

    const val DEFAULT_WEBDAV_ID = -1L

    private const val OFFICIAL_SIGNATURE =
        "8DACBF25EC667C9B1374DB1450C1A866C2AAA1173016E80BF6AD2F06FABDDC08"
    private const val BETA_SIGNATURE =
        "93A28468B0F69E8D14C8A99AB45841CEF902BBBA3761BBFEE02E67CBA801563E"

    val timeFormat: FastDateFormat by lazy {
        FastDateFormat.getInstance("HH:mm")
    }

    val dateFormat: FastDateFormat by lazy {
        FastDateFormat.getInstance("yyyy/MM/dd HH:mm")
    }

    val fileNameFormat: FastDateFormat by lazy {
        FastDateFormat.getInstance("yy-MM-dd-HH-mm-ss")
    }

    const val imagePathKey = "imagePath"

    val menuViewNames = arrayOf(
        "com.android.internal.view.menu.ListMenuItemView",
        "androidx.appcompat.view.menu.ListMenuItemView"
    )

    @SuppressLint("PrivateResource")
    val sysElevation = appCtx.resources
        .getDimension(com.google.android.material.R.dimen.design_appbar_elevation)
        .toInt()

    /** 设备原始 ANDROID_ID，仅用于兼容旧版用真实 ID 加密的历史数据解密，不对外暴露 */
    val realAndroidId: String by lazy {
        Settings.Secure.getString(appCtx.contentResolver, Settings.Secure.ANDROID_ID) ?: "null"
    }

    /**
     * 其他设备各自的稳定用户 ID：由该设备自己的 ANDROID_ID 做哈希派生（不可逆，不暴露真实值）。
     * - 同一设备卸载重装/升级（同一签名）不变；
     * - 不同设备不同；
     * - 不暴露真实 ANDROID_ID。
     * 极端情况下取不到 ANDROID_ID 时，退回本地生成并持久化的随机 ID（卸载重装会变）。
     */
    private fun buildDeviceUserId(): String {
        val raw = runCatching {
            Settings.Secure.getString(appCtx.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()
        if (!raw.isNullOrBlank() && raw != "null") {
            return DigestUtil.sha256Hex("legado-q:$raw").take(16)
        }
        val sp = appCtx.getSharedPreferences("legado_device_id", Context.MODE_PRIVATE)
        sp.getString("user_id", null)?.takeIf { it.length == 16 }?.let { return it }
        val generated = UUID.randomUUID().toString().replace("-", "").take(16)
        sp.edit().putString("user_id", generated).apply()
        return generated
    }

    /**
     * 当前用户 ID：每台设备按各自的 ANDROID_ID 派生稳定 ID（由本机计算，同一设备主体版与共存版一致）。
     * 书源 JS 通过 java.androidId()、默认临时用户、deviceId、AES 密钥、Web 服务 token 读到的都是它。
     */
    val androidId: String by lazy {
        buildDeviceUserId()
    }

    val appInfo: AppInfo by lazy {
        val appInfo = AppInfo()
        @Suppress("DEPRECATION")
        appCtx.packageManager.getPackageInfo(appCtx.packageName, PackageManager.GET_ACTIVITIES)
            ?.let {
                appInfo.versionName = it.versionName!!
                val packageName = it.packageName
                    .removeSuffix(".release")
                    .removeSuffix(".debug")
                appInfo.appVariant = when {
                    packageName == "io.legado.app.yuedu.a" || packageName == "io.legado.app.yuedu.q1" -> AppVariant.BETA_COEXIST
                    packageName == "io.legado.app" -> AppVariant.BETA_LEGACY
                    packageName == "io.legado.app.yuedu" || packageName == "io.legado.app.yuedu.q" -> AppVariant.BETA_RELEASE
                    isBeta -> AppVariant.BETA_RELEASE
                    isOfficial -> AppVariant.OFFICIAL
                    else -> AppVariant.UNKNOWN
                }

                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    appInfo.versionCode = it.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    appInfo.versionCode = it.versionCode.toLong()
                }
            }
        appInfo
    }

    @Suppress("DEPRECATION")
    private val sha256Signature: String by lazy {
        val packageInfo =
            appCtx.packageManager.getPackageInfo(appCtx.packageName, PackageManager.GET_SIGNATURES)
        DigestUtil.sha256Hex(packageInfo.signatures!![0].toByteArray()).uppercase()
    }

    private val isOfficial = sha256Signature == OFFICIAL_SIGNATURE

    private val isBeta = sha256Signature == BETA_SIGNATURE || BuildConfig.DEBUG

    val charsets =
        arrayListOf("UTF-8", "GB2312", "GB18030", "GBK", "Unicode", "UTF-16", "UTF-16LE", "ASCII")

    @Keep
    data class AppInfo(
        var versionCode: Long = 0L,
        var versionName: String = "",
        var appVariant: AppVariant = AppVariant.UNKNOWN
    )

    /**
     * The authority of a FileProvider defined in a <provider> element in your app's manifest.
     */
    const val authority = BuildConfig.APPLICATION_ID + ".fileProvider"

}
