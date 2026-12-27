package io.legado.app.help.update

import androidx.annotation.Keep
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.coroutine.Coroutine
import kotlinx.coroutines.CoroutineScope

/**
 * 阅读·Q：应用内在线更新检测已关闭。
 *
 * 原实现会去请求上游 Suml-1/Legado_Max 的 GitHub Releases，可能把「阅读·Q / 阅读·Q1」提示更新成
 * 官方版或原版，共存版还有被覆盖或装不上的风险。现在这里不再访问任何网络地址，
 * 升级请手动下载安装包覆盖安装（同签名可直接覆盖，主体版与共存版包名不同，互不影响）。
 */
@Keep
@Suppress("unused")
object AppUpdateGitHub : AppUpdate.AppUpdateInterface {

    override fun check(
        scope: CoroutineScope,
    ): Coroutine<AppUpdate.UpdateInfo> {
        return Coroutine.async(scope) {
            throw NoStackTraceException("应用内更新已关闭，请手动下载新版本安装")
        }
    }

    override fun getAllVariants(scope: CoroutineScope): Coroutine<List<AppUpdate.UpdateInfo>> {
        return Coroutine.async(scope) {
            emptyList()
        }
    }
}
