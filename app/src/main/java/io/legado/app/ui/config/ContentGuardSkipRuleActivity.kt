package io.legado.app.ui.config

import androidx.compose.runtime.Composable
import io.legado.app.base.BaseComposeActivity

/**
 * 正文校验页（入口：我的 - 正文校验）：顶部是「正文缓存防覆盖校验」总开关，下面是校验规则列表。
 *
 * 规则含义：手动刷新正文时，取到的新正文命中任意一条规则就按「跳过」处理并保留原正文，
 * 不计为校验失败；用于书源需要登录或返回「请登录」「VIP章节」等提示时减少误判提示。
 */
class ContentGuardSkipRuleActivity : BaseComposeActivity() {

    @Composable
    override fun ComposeContent() {
        ContentGuardSkipRuleScreen(onBackClick = { finish() })
    }
}
