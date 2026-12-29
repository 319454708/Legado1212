package io.legado.app.ui.config

import androidx.compose.runtime.Composable
import io.legado.app.base.BaseComposeActivity

/**
 * 线程设置页（入口：我的 - 设置 - 线程设置）。
 *
 * 页面两张卡片：更新线程、搜索线程、下载线程；向后预下载、向前预下载。
 * 点击每一项弹出滚轮数字选择弹窗（[io.legado.app.ui.widget.number.NumberPickerDialog]），
 * 上下滑动选值，点中间数字可直接删掉重输；点取消不保存，点确认才保存。
 */
class ThreadSettingsActivity : BaseComposeActivity() {

    @Composable
    override fun ComposeContent() {
        ThreadSettingsScreen(onBackClick = { finish() })
    }
}
