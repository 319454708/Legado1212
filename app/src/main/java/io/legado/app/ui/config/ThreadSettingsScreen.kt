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
import io.legado.app.ui.widget.number.NumberPickerDialog
import io.legado.app.utils.postEvent

/**
 * 线程设置页（入口：我的 - 设置 - 线程设置），两张卡片：
 *
 * 卡片一：三个线程数（样式与「我的」页设置卡片一致）
 * - 更新线程：范围 1–[AppConst.MAX_UPDATE_THREAD]；
 * - 搜索线程：范围 1–[AppConst.MAX_SEARCH_THREAD]；
 * - 下载线程：范围 1–[AppConst.MAX_DOWNLOAD_THREAD]。
 *
 * 卡片二：预下载章节数（从「其它设置」挪来，键与默认值不变）
 * - 向后预下载：范围 0–[AppConst.MAX_PRE_DOWNLOAD_NUM]；
 * - 向前预下载：范围 0–[AppConst.MAX_PRE_DOWNLOAD_NUM]。
 *
 * 点击一行弹出滚轮数字选择弹窗（[NumberPickerDialog]）：上下滑动选数值，
 * 点中间数字可直接删掉重输；点「取消」不保存，点「确认」才写入。
 * 超出范围的输入由滚轮自身夹到范围内。保存后写入对应偏好键；线程数再发事件，
 * 让后台线程池按新值重建。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadSettingsScreen(onBackClick: () -> Unit) {
    val context = LocalContext.current
    var updateCount by remember { mutableIntStateOf(AppConfig.updateThreadCount) }
    var searchCount by remember { mutableIntStateOf(AppConfig.searchThreadCount) }
    var downloadCount by remember { mutableIntStateOf(AppConfig.downloadThreadCount) }
    var preDownloadCount by remember { mutableIntStateOf(AppConfig.preDownloadNum) }
    var backwardPreDownloadCount by remember { mutableIntStateOf(AppConfig.backwardPreDownloadNum) }

    fun showNumberPicker(
        titleRes: Int,
        current: Int,
        minValue: Int,
        maxValue: Int,
        onConfirmed: (Int) -> Unit,
    ) {
        NumberPickerDialog(context)
            .setTitle(context.getString(titleRes))
            .setMaxValue(maxValue)
            .setMinValue(minValue)
            // 滚到 1 / 上限即停，手输越界数字夹回范围内（不首尾循环）
            .setWrapSelectorWheel(false)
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
                            showNumberPicker(
                                titleRes = R.string.update_thread_count,
                                current = updateCount,
                                minValue = 1,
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
                            showNumberPicker(
                                titleRes = R.string.search_thread_count,
                                current = searchCount,
                                minValue = 1,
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
                            showNumberPicker(
                                titleRes = R.string.download_thread_count,
                                current = downloadCount,
                                minValue = 1,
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
            item {
                AppSettingsPanel(
                    modifier = Modifier.padding(
                        start = AppDimens.panelHorizontalPadding,
                        top = AppDimens.panelSpacing,
                        end = AppDimens.panelHorizontalPadding,
                    )
                ) {
                    AppSettingsActionRow(
                        title = stringResource(R.string.pre_download),
                        summary = stringResource(R.string.pre_download_s, preDownloadCount.toString()),
                        leadingIconRes = R.drawable.ic_skip_next,
                        showDivider = true,
                        onClick = {
                            showNumberPicker(
                                titleRes = R.string.pre_download,
                                current = preDownloadCount,
                                minValue = 0,
                                maxValue = AppConst.MAX_PRE_DOWNLOAD_NUM,
                            ) { value ->
                                preDownloadCount = value
                                AppConfig.preDownloadNum = value
                            }
                        }
                    )
                    AppSettingsActionRow(
                        title = stringResource(R.string.backward_pre_download),
                        summary = stringResource(
                            R.string.backward_pre_download_s,
                            backwardPreDownloadCount.toString()
                        ),
                        leadingIconRes = R.drawable.ic_skip_previous,
                        showDivider = false,
                        onClick = {
                            showNumberPicker(
                                titleRes = R.string.backward_pre_download,
                                current = backwardPreDownloadCount,
                                minValue = 0,
                                maxValue = AppConst.MAX_PRE_DOWNLOAD_NUM,
                            ) { value ->
                                backwardPreDownloadCount = value
                                AppConfig.backwardPreDownloadNum = value
                            }
                        }
                    )
                }
            }
        }
    }
}
