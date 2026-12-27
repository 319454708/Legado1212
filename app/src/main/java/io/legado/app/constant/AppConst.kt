package io.legado.app.constant

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.annotation.Keep
import cn.hutool.crypto.digest.DigestUtil
import io.legado.app.BuildConfig
import io.legado.app.help.update.AppVariant
import org.apache.commons.lang3.time.FastDateFormat
import splitties.init.appCtx
import java.io.File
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

    /**
     * 作者本人这台魅族 20 保留的固定用户 ID。
     * 真值不入库：编译时由本机 local.properties 的 legado.fixedUserId 注入（见 app/build.gradle）；
     * 为空表示未配置 → 不启用固定 ID，全部走按设备生成的稳定 ID。
     * 书源 JS 通过 java.androidId()、默认临时用户、deviceId、AES 密钥、Web 服务 token 读到的都是 [androidId]。
     */
    val FIXED_USER_ID: String = BuildConfig.FIXED_USER_ID.trim()

    /** 设备原始 ANDROID_ID，仅用于兼容旧版用真实 ID 加密的历史数据解密，不对外暴露 */
    val realAndroidId: String by lazy {
        Settings.System.getString(appCtx.contentResolver, Settings.Secure.ANDROID_ID) ?: "null"
    }

    private const val OWNER_PREF = "legado_owner_device"
    private const val OWNER_PREF_HASH = "owner_android_id_hash"
    private const val OWNER_PREF_STATE = "owner_state"
    private const val OWNER_MARKER_PATH = "/sdcard/Documents/.legado_q_owner"

    /** 取本应用能看到的原始 ANDROID_ID（同一签名下所有包一致，如主体版与共存版） */
    private fun rawAndroidId(): String? = runCatching {
        Settings.Secure.getString(appCtx.contentResolver, Settings.Secure.ANDROID_ID)
    }.getOrNull()?.takeIf { it.isNotBlank() && it != "null" }

    private fun ownerHash(raw: String): String =
        DigestUtil.sha256Hex("legado-q-owner:$raw").take(32)

    private fun readOwnerMarker(): String? = runCatching {
        val f = File(OWNER_MARKER_PATH)
        if (f.isFile) f.readText().trim().takeIf { it.length == 32 } else null
    }.getOrNull()

    private fun writeOwnerMarker(hash: String) {
        runCatching {
            val f = File(OWNER_MARKER_PATH)
            f.parentFile?.mkdirs()
            f.writeText(hash)
        }
    }

    /** 是否是覆盖安装（升级）而来：旧版固定 ID 时期就装在机器上的，firstInstallTime 会早于 lastUpdateTime */
    private fun isUpgradedInstall(): Boolean = runCatching {
        @Suppress("DEPRECATION")
        val pi = appCtx.packageManager.getPackageInfo(appCtx.packageName, 0)
        pi.firstInstallTime > 0L && pi.lastUpdateTime - pi.firstInstallTime > 60_000L
    }.getOrDefault(false)

    private fun isMeizu20Cn(): Boolean {
        return Build.MANUFACTURER.equals("meizu", ignoreCase = true) &&
            Build.DEVICE.equals("meizu20", ignoreCase = true) &&
            Build.PRODUCT.equals("meizu_20_cn", ignoreCase = true)
    }

    /**
     * 是否作者本人这一台手机：严格按本机 ANDROID_ID 的哈希比对，型号不再单独放行。
     * - 已认领：仅当当前 ANDROID_ID 哈希 == 已绑定的哈希 才认；
     * - 共存版/主体版共享认领：读到同一 ANDROID_ID 的哈希标记即认领；
     * - 第一次判定只给“魅族 20 国行 且 覆盖升级安装（旧版固定 ID 时期就装着）”的那一台认领。
     * 其他任何设备（包括同型号国行）都认领不了，走按设备生成的稳定 ID。
     */
    private fun isOwnerDevice(): Boolean {
        val raw = rawAndroidId() ?: return false
        val hash = ownerHash(raw)
        val sp = appCtx.getSharedPreferences(OWNER_PREF, Context.MODE_PRIVATE)
        sp.getString(OWNER_PREF_HASH, null)?.let { return it == hash }
        if (readOwnerMarker() == hash) {
            sp.edit().putString(OWNER_PREF_HASH, hash).apply()
            return true
        }
        if (sp.getInt(OWNER_PREF_STATE, 0) != 0) return false
        val owner = isMeizu20Cn() && isUpgradedInstall()
        if (owner) {
            sp.edit().putString(OWNER_PREF_HASH, hash).putInt(OWNER_PREF_STATE, 1).apply()
            writeOwnerMarker(hash)
        } else {
            sp.edit().putInt(OWNER_PREF_STATE, 2).apply()
        }
        return owner
    }

    /**
     * 其他设备各自的稳定用户 ID：由该设备自己的 ANDROID_ID 做哈希派生（不可逆，不暴露真实值）。
     * - 同一设备卸载重装/升级（同一签名）不变；
     * - 不同设备不同；
     * - 永远不会等于 [FIXED_USER_ID]。
     * 极端情况下取不到 ANDROID_ID 时，退回本地生成并持久化的随机 ID（卸载重装会变）。
     */
    private fun buildDeviceUserId(): String {
        val raw = runCatching {
            Settings.Secure.getString(appCtx.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()
        if (!raw.isNullOrBlank() && raw != "null") {
            var id = DigestUtil.sha256Hex("legado-q:$raw").take(16)
            if (id == FIXED_USER_ID) {
                id = DigestUtil.sha256Hex("legado-q2:$raw").take(16)
            }
            return id
        }
        val sp = appCtx.getSharedPreferences("legado_device_id", Context.MODE_PRIVATE)
        sp.getString("user_id", null)?.takeIf { it.length == 16 }?.let { return it }
        val generated = UUID.randomUUID().toString().replace("-", "").take(16)
        sp.edit().putString("user_id", generated).apply()
        return generated
    }

    /**
     * 当前用户 ID：
     * - 作者的魅族 20 → 固定 [FIXED_USER_ID]（和之前版本一致，原有数据、书源临时用户照常对上）；
     * - 其他任何设备 → 各自按设备生成的稳定 ID。
     */
    val androidId: String by lazy {
        if (FIXED_USER_ID.isNotEmpty() && isOwnerDevice()) FIXED_USER_ID else buildDeviceUserId()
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
