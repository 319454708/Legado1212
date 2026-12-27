package io.legado.app.ui.widget.dialog

import android.content.DialogInterface
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.legado.app.R
import io.legado.app.help.book.ContentWordCount
import io.legado.app.help.config.AppConfig
import io.legado.app.ui.widget.components.dialog.BaseComposeDialogFragment
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 正文校验未通过时的对比窗口：把「新拉取的正文（被拦下的内容）」和「旧正文（当前缓存）」
 * 一起摆出来，由用户看完再决定「保留原正文」还是「仍然覆盖」。
 *
 * - 新正文为空 / 取正文失败时，新正文区照实显示「未获取到正文」及原因，此时不允许覆盖；
 * - 内容较长时中间区域可上下滚动，底部按钮固定不动；
 * - 点按钮以外的方式关闭（返回键、点外部）一律按「保留原正文」处理。
 */
data class ContentCompareData(
    val reason: String,
    val newContent: String?,
    val oldContent: String,
    val allowOverwrite: Boolean,
    val onResult: (Boolean) -> Unit,
    /** 以下为可选文案覆盖（如「该章已被手动编辑」场景），为空时沿用正文校验的默认文案 */
    val title: String? = null,
    val newLabel: String? = null,
    val oldLabel: String? = null,
    val keepLabel: String? = null,
    val overwriteLabel: String? = null,
)

/** 弹窗数据暂存：正文可能很长，不走 Bundle（避免超 TransactionTooLarge），用 token 在内存里取 */
private object ContentCompareStore {
    private val map = ConcurrentHashMap<String, ContentCompareData>()

    fun put(data: ContentCompareData): String {
        val token = UUID.randomUUID().toString()
        map[token] = data
        return token
    }

    /**
     * 只读查看，不把数据取走：弹窗里展示内容要用它。
     * （以前展示时就用 take 取走了，按钮点击时再 take 拿到的是 null，
     *  onResult 永远不回调，点「仍然覆盖」/「保留原正文」都不生效）
     */
    fun peek(token: String): ContentCompareData? = map[token]

    /** 真正用掉（按钮点击 / 弹窗关闭）时再取走，调用方只能拿到一次 */
    fun take(token: String): ContentCompareData? = map.remove(token)
}

class ContentCompareDialogFragment : BaseComposeDialogFragment() {

    private var resolved = false

    private val token: String
        get() = requireArguments().getString(ARG_TOKEN).orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 配置变更重建时沿用已有数据；只有正常展示时才需要
        isCancelable = true
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (!AppConfig.isEInkMode) {
            view.setBackgroundColor(AndroidColor.TRANSPARENT)
        }
    }

    override fun onStart() {
        super.onStart()
        if (!AppConfig.isEInkMode) {
            dialog?.window?.apply {
                setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT
                )
            }
        }
    }

    /** 用户的选择；只生效一次 */
    private fun submit(overwrite: Boolean) {
        if (resolved) return
        resolved = true
        val data = ContentCompareStore.take(token)
        dismissAllowingStateLoss()
        data?.onResult?.invoke(overwrite)
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        // 返回键 / 点外部关闭：按「保留原正文」处理，避免调用方一直等着没有结果
        if (!resolved) {
            resolved = true
            val data = ContentCompareStore.take(token)
            data?.onResult?.invoke(false)
        }
    }

    @Composable
    override fun DialogContent() {
        val data = remember(token) {
            // 这里只读不取走：数据要留到按钮点击/弹窗关闭时由 submit/onDismiss 取走并回调 onResult。
            // 重建后内存里可能已经没有数据：直接关闭，按保留原正文处理
            ContentCompareStore.peek(token)
        }
        if (data == null) {
            LaunchedEffect(Unit) { dismissAllowingStateLoss() }
            return
        }
        ContentCompareDialog(
            data = data,
            onKeepOld = { submit(false) },
            onOverwrite = { submit(true) },
        )
    }

    companion object {
        private const val TAG = "ContentCompareDialog"
        private const val ARG_TOKEN = "token"

        /**
         * 显示对比窗口。只能在主线程调用；拿不到可用的 Activity / FragmentManager 时
         * 直接以「保留原正文」回调，不打扰用户。
         */
        fun show(activity: AppCompatActivity, data: ContentCompareData) {
            if (activity.isFinishing || activity.isDestroyed ||
                activity.supportFragmentManager.isStateSaved
            ) {
                data.onResult(false)
                return
            }
            try {
                val token = ContentCompareStore.put(data)
                val fragment = ContentCompareDialogFragment().apply {
                    arguments = Bundle().apply { putString(ARG_TOKEN, token) }
                }
                fragment.show(activity.supportFragmentManager, TAG)
            } catch (e: Throwable) {
                data.onResult(false)
            }
        }
    }
}

@Composable
private fun ContentCompareDialog(
    data: ContentCompareData,
    onKeepOld: () -> Unit,
    onOverwrite: () -> Unit,
) {
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.86f
    val rawNew = data.newContent?.trim().orEmpty()
    val rawOld = data.oldContent
    // 预览只显示真正正文：段评/章评气泡 img、内嵌 svg/json/脚本、HTML 标签一律剥掉再显示（不在这里拉段评）
    val newText = ContentWordCount.plainText(rawNew).trim()
    val oldText = ContentWordCount.plainText(rawOld).trim()
    val title = data.title ?: stringResource(R.string.content_compare_title)
    val newLabel = data.newLabel
        ?: stringResource(R.string.content_compare_new_label, ContentWordCount.count(rawNew))
    val oldLabel = data.oldLabel
        ?: stringResource(R.string.content_compare_old_label, ContentWordCount.count(rawOld))
    val keepLabel = data.keepLabel ?: stringResource(R.string.content_compare_keep_old)
    val overwriteLabel = data.overwriteLabel ?: stringResource(R.string.content_compare_overwrite)

    Dialog(
        onDismissRequest = onKeepOld,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .heightIn(max = maxHeight),
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 3.dp,
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.content_compare_reason, data.reason),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(12.dp))
                // 新正文在上、旧正文在下：两块各占一半可用高度、各自独立滚动，
                // 一屏里两块都能看到；内容再长也只在各自那一块里滚，不会把另一块挤出屏幕
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                ) {
                    CompareSectionLabel(newLabel)
                    Spacer(Modifier.height(4.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                text = if (newText.isEmpty()) {
                                    stringResource(R.string.content_compare_new_empty)
                                } else {
                                    newText
                                },
                                fontSize = 15.sp,
                                lineHeight = 22.sp,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    CompareSectionLabel(oldLabel)
                    Spacer(Modifier.height(4.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                text = oldText,
                                fontSize = 15.sp,
                                lineHeight = 22.sp,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onKeepOld) {
                        Text(
                            text = keepLabel,
                            fontSize = 16.sp,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick = onOverwrite,
                        enabled = data.allowOverwrite,
                    ) {
                        Text(
                            text = overwriteLabel,
                            fontSize = 16.sp,
                            color = if (data.allowOverwrite) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompareSectionLabel(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.primary,
    )
}
