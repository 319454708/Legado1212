package io.legado.app.ui.widget.dialog

import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.legado.app.R
import io.legado.app.help.book.CommentCacheControl
import io.legado.app.help.book.SegmentCommentCache
import io.legado.app.help.config.AppConfig
import io.legado.app.lib.theme.eInkGrayscale
import io.legado.app.ui.widget.components.dialog.BaseComposeDialogFragment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 段评缓存弹窗（先扫描、扫描完再清理）。
 *
 * 入口：精准管理 → 缓存管理 标题栏右侧气泡图标；书架三点菜单「清理段评缓存」。
 *
 * 行为：
 * - 打开即开始扫描：显示进度圈 + 「正在扫描…」，此时「清空段评缓存」置灰不可点，「取消」可中止扫描；
 * - 扫描完成：显示扫描到的条数与占用，并激活「清空段评缓存」；
 * - 点「清空段评缓存」：只删除段评/章评/书评类缓存与段评图片（临时目录 + 旧版残留），绝不触碰已缓存的正文；
 * - 清理中两个按钮都不可点，清理完显示结果，「取消」只关闭弹窗。
 *
 * @param onDismiss 关闭弹窗（扫描中关闭＝中止扫描，扫描结果直接丢弃）
 */
@Composable
fun CommentCacheDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf(Phase.SCANNING) }
    var message by remember { mutableStateOf("") }
    var scanFailed by remember { mutableStateOf(false) }

    // 打开即扫描；弹窗关闭（取消/点外部/返回键）时本协程随组合一起取消，扫描结果被丢弃
    LaunchedEffect(Unit) {
        phase = Phase.SCANNING
        scanFailed = false
        try {
            // 段评缓存包含两类：书源写入缓存的段评键 + 段评气泡/临时段评图片文件
            val result = withContext(Dispatchers.IO) {
                val keyScan = CommentCacheControl.scan()
                val imageScan = SegmentCommentCache.scanAll()
                Pair(
                    keyScan.count + imageScan.totalCount,
                    keyScan.sizeBytes + imageScan.totalSize
                )
            }
            message = context.getString(
                R.string.clear_comment_cache_scan_result,
                result.first,
                Formatter.formatFileSize(context, result.second)
            )
            phase = Phase.SCANNED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            message = context.getString(
                R.string.comment_cache_scan_failed,
                e.localizedMessage ?: e.javaClass.simpleName
            )
            scanFailed = true
            phase = Phase.SCANNED
        }
    }

    val busy = phase == Phase.SCANNING || phase == Phase.CLEARING
    val canClear = phase == Phase.SCANNED && !scanFailed

    Dialog(
        onDismissRequest = { if (phase != Phase.CLEARING) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = phase != Phase.CLEARING,
            dismissOnClickOutside = phase != Phase.CLEARING
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .eInkGrayscale(),
            color = Color.White,
            shape = RoundedCornerShape(2.dp)
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = stringResource(R.string.comment_cache_title),
                    fontSize = 24.sp,
                    color = TitleColor
                )
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                            color = AccentColor
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(
                        text = when (phase) {
                            Phase.SCANNING -> stringResource(R.string.comment_cache_scanning)
                            Phase.CLEARING -> stringResource(R.string.comment_cache_clearing)
                            else -> message
                        },
                        fontSize = 18.sp,
                        color = BodyColor
                    )
                }
                if (!busy) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.sure_clear_comment_cache),
                        fontSize = 13.sp,
                        color = HintColor
                    )
                }
                Spacer(Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = phase != Phase.CLEARING
                    ) {
                        Text(
                            text = stringResource(R.string.cancel),
                            fontSize = 18.sp,
                            color = if (phase != Phase.CLEARING) AccentColor else DisabledColor
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        enabled = canClear,
                        onClick = {
                            scope.launch {
                                phase = Phase.CLEARING
                                try {
                                    val cleared = withContext(Dispatchers.IO) {
                                        CommentCacheControl.clearAll() + SegmentCommentCache.clearAll()
                                    }
                                    message = context.getString(
                                        R.string.clear_comment_cache_done,
                                        cleared
                                    )
                                    phase = Phase.DONE
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    message = context.getString(
                                        R.string.comment_cache_clear_failed,
                                        e.localizedMessage ?: e.javaClass.simpleName
                                    )
                                    phase = Phase.SCANNED
                                }
                            }
                        }
                    ) {
                        Text(
                            text = stringResource(R.string.comment_cache_clear_action),
                            fontSize = 18.sp,
                            color = if (canClear) AccentColor else DisabledColor
                        )
                    }
                }
            }
        }
    }
}

/** 书架等 XML 界面用：包一层 Fragment 承载同一个弹窗 */
class CommentCacheDialogFragment : BaseComposeDialogFragment() {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (!AppConfig.isEInkMode) {
            // 宿主窗口只负责承载，背景保持透明：页面只被弹窗自带的遮罩压暗一次
            view.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
    }

    override fun onStart() {
        super.onStart()
        if (!AppConfig.isEInkMode) {
            // 宿主窗口铺满全屏且不自带压暗，避免在弹窗四周露出一圈不透明底板、遮罩叠两层
            dialog?.window?.apply {
                setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT
                )
            }
        }
    }

    @Composable
    override fun DialogContent() {
        CommentCacheDialog(onDismiss = { dismiss() })
    }
}

private enum class Phase { SCANNING, SCANNED, CLEARING, DONE }

private val TitleColor = Color(0xFF555555)
private val BodyColor = Color(0xFF757575)
private val HintColor = Color(0xFF9E9E9E)
private val AccentColor = Color(0xFFE53935)
private val DisabledColor = Color(0xFFBDBDBD)
