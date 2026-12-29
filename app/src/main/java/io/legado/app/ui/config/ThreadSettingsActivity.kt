package io.legado.app.ui.config

import androidx.compose.runtime.Composable
import io.legado.app.base.BaseComposeActivity

/**
 * 线程设置页（入口：我的 - 设置 - 线程设置）。
 *
 * 页面内是三个线程数设置：更新线程、搜索线程、下载线程；
 * 点击每一项弹出「− 数字输入框 ＋」弹窗（[io.legado.app.ui.widget.number.InputNumberDialog]），
 * 可直接点数字删除重输，也能用加减按钮微调，点确定保存。
 */
class ThreadSettingsActivity : BaseComposeActivity() {

    @Composable
    override fun ComposeContent() {
        ThreadSettingsScreen(onBackClick = { finish() })
    }
}
