package io.legado.app.ui.config

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.legado.app.R
import io.legado.app.constant.AppConst
import io.legado.app.constant.PreferKey
import io.legado.app.help.config.AppConfig
import io.legado.app.ui.theme.AppDimens
import io.legado.app.ui.widget.components.AppPageTopBar
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.settings.AppSettingsActionRow
import io.legado.app.ui.widget.components.settings.AppSettingsPanel
import io.legado.app.ui.widget.number.InputNumberDialog
import io.legado.app.utils.postEvent

/**
 * 线程设置页（入口：我的 - 设置 - 线程设置）。
 *
 * 三个独立线程数（样式与「我的」页设置卡片一致）：
 * - 更新线程：范围 1–[AppConst.MAX_UPDATE_THREAD]；
 * - 搜索线程：范围 1–[AppConst.MAX_SEARCH_THREAD]；
 * - 下载线程：范围 1–[AppConst.MAX_DOWNLOAD_THREAD]。
 *
 * 点击一行弹出数字输入弹窗：左边减号、中间数字（可直接删掉重输）、右边加号，点「确认」保存；
 * 超出范围的输入在确认时夹到范围内。保存后写入对应偏好键并发事件，让后台线程池按新值重建。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadSettingsScreen(onBackClick: () -> Unit) {
    val context = LocalContext.current
    var updateCount by remember { mutableIntStateOf(AppConfig.updateThreadCount) }
    var searchCount by remember { mutableIntStateOf(AppConfig.searchThreadCount) }
    var downloadCount by remember { mutableIntStateOf(AppConfig.downloadThreadCount) }

    fun showNumberInput(
        titleRes: Int,
        current: Int,
        maxValue: Int,
        onConfirmed: (Int) -> Unit,
    ) {
        InputNumberDialog(context, maxValue = maxValue, minValue = 1)
            .setTitle(context.getString(titleRes))
            .setValue(current)
            .show { newValue -> onConfirmed(newValue) }
    }

    AppScaffold(
        topBar = {
            AppPageTopBar(
                title = stringResource(R.string.thread_settings),
                onBackClick = onBackClick,
            )
        },
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(
                top = AppDimens.panelTopPadding,
                bottom = AppDimens.panelSpacing,
            ),
        ) {
            item {
                AppSettingsPanel(
                    modifier = Modifier.padding(horizontal = AppDimens.panelHorizontalPadding)
                ) {
                    AppSettingsActionRow(
                        title = stringResource(R.string.update_thread_count),
                        summary = stringResource(R.string.thread_setting_summary, updateCount),
                        leadingIconRes = R.drawable.ic_update,
                        showDivider = true,
                        onClick = {
                            showNumberInput(
                                titleRes = R.string.update_thread_count,
                                current = updateCount,
                                maxValue = AppConst.MAX_UPDATE_THREAD,
                            ) { value ->
                                updateCount = value
                                AppConfig.updateThreadCount = value
                                postEvent(PreferKey.updateThreadCount, "")
                            }
                        }
                    )
                    AppSettingsActionRow(
                        title = stringResource(R.string.search_thread_count),
                        summary = stringResource(R.string.thread_setting_summary, searchCount),
                        leadingIconRes = R.drawable.ic_search,
                        showDivider = true,
                        onClick = {
                            showNumberInput(
                                titleRes = R.string.search_thread_count,
                                current = searchCount,
                                maxValue = AppConst.MAX_SEARCH_THREAD,
                            ) { value ->
                                searchCount = value
                                AppConfig.searchThreadCount = value
                                postEvent(PreferKey.searchThreadCount, "")
                            }
                        }
                    )
                    AppSettingsActionRow(
                        title = stringResource(R.string.download_thread_count),
                        summary = stringResource(R.string.thread_setting_summary, downloadCount),
                        leadingIconRes = R.drawable.ic_download,
                        showDivider = false,
                        onClick = {
                            showNumberInput(
                                titleRes = R.string.download_thread_count,
                                current = downloadCount,
                                maxValue = AppConst.MAX_DOWNLOAD_THREAD,
                            ) { value ->
                                downloadCount = value
                                AppConfig.downloadThreadCount = value
                                postEvent(PreferKey.downloadThreadCount, "")
                            }
                        }
                    )
                }
            }
        }
    }
}
