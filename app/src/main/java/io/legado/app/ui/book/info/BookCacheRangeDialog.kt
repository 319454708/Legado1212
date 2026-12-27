package io.legado.app.ui.book.info

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.legado.app.R
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.help.book.BookHelp
import io.legado.app.lib.theme.eInkGrayscale
import io.legado.app.ui.widget.components.dialog.BaseComposeDialogFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 简介页「离线缓存」范围弹窗（Compose）。
 *
 * 点简介页「离线缓存」先弹这个框选起止章节；点「确定」后立即关闭弹窗并交给调用方开始缓存
 * （未加入书架的书由调用方判定为不缓存，见于 BookInfoActivity.startCacheBook）。
 * 点「取消」、弹窗外或返回键都只关闭弹窗，不影响已经在跑的缓存任务。
 *
 * @param book 当前书籍
 * @param pageChapters 页面内存里的目录（未加入书架、库里还没章节表时用它）
 * @param onStartCache 点「确定」开始缓存，参数为 0 基的起止章节索引（闭区间）
 */
class BookCacheRangeDialog(
    private val book: Book,
    private val pageChapters: List<BookChapter>,
    private val onStartCache: (start: Int, end: Int) -> Unit,
) : BaseComposeDialogFragment() {

    @Composable
    override fun DialogContent() {
        val focusManager = LocalFocusManager.current
        var loading by remember { mutableStateOf(true) }
        var chapters by remember { mutableStateOf<List<BookChapter>>(emptyList()) }
        var total by remember { mutableStateOf(0) }
        var cachedFlags by remember { mutableStateOf(BooleanArray(0)) }
        var startText by remember { mutableStateOf("") }
        var endText by remember { mutableStateOf("") }

        // 目录与已缓存统计都在 IO 线程读：优先用真实的章节表，没有则用页面内存里的目录
        LaunchedEffect(Unit) {
            val (list, flags) = withContext(Dispatchers.IO) {
                val dbChapters = appDb.bookChapterDao.getChapterList(book.bookUrl)
                val data = if (dbChapters.isNotEmpty()) dbChapters else pageChapters
                data to scanCachedFlags(book, data)
            }
            chapters = list
            cachedFlags = flags
            total = if (list.isNotEmpty()) list.size else book.totalChapterNum.coerceAtLeast(0)
            startText = "1"
            endText = total.coerceAtLeast(1).toString()
            loading = false
        }

        // 输入的 1 基章号 → 0 基的索引范围；不合法时 rangeEnd < rangeStart
        val startNum = startText.toIntOrNull()
        val endNum = endText.toIntOrNull()
        var rangeStart = 0
        var rangeEnd = -1
        if (startNum != null && endNum != null && total > 0 &&
            startNum in 1..total && endNum in startNum..total
        ) {
            rangeStart = startNum - 1
            rangeEnd = endNum - 1
        }
        val rangeValid = rangeEnd >= rangeStart
        val rangeCount = if (rangeValid) rangeEnd - rangeStart + 1 else 0
        var cachedCount = 0
        if (rangeValid && cachedFlags.size > rangeEnd) {
            for (i in rangeStart..rangeEnd) {
                if (cachedFlags[i]) cachedCount++
            }
        }
        val progress = if (rangeCount > 0) cachedCount.toFloat() / rangeCount else 0f
        // 分卷刻度：只在书本身有分卷时按分卷边界画刻度（位置按当前起止范围换算成 0..1）；
        // 没有分卷就返回空列表，进度条只画浅红底 + 深红填充，不再均分小格。
        val volumeTicks = remember(chapters, rangeStart, rangeEnd, rangeValid) {
            if (!rangeValid || rangeCount <= 0) {
                emptyList()
            } else {
                buildList {
                    for (i in (rangeStart + 1)..rangeEnd) {
                        val chapter = chapters.getOrNull(i) ?: continue
                        if (chapter.isVolume) {
                            add((i - rangeStart).toFloat() / rangeCount)
                        }
                    }
                }
            }
        }

        Dialog(
            onDismissRequest = { dismiss() },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            // 阅读pp 风格弹窗：几乎撑满屏宽（左右各留 9dp，实测 355dp / 375dp 屏宽），直角面板，
            // 标题 21sp 粗体、输入框直角 59×32dp、统计 12sp、进度条 13dp 粗并撑到距框 15dp。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 9.dp)
                    // 弹层是独立窗口，页面那层灰阶罩不到，这里再贴一次
                    .eInkGrayscale(),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight(),
                    shape = RectangleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.offline_cache),
                            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = 21.sp,
                                lineHeight = 28.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(16.dp))
                        if (loading) {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(96.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 3.dp,
                                )
                            }
                        } else if (total <= 0) {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(96.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.toc_empty_cannot_cache),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.chapter),
                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.width(6.dp))
                                ChapterNumberField(
                                    value = startText,
                                    onValueChange = { startText = it },
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.to),
                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(Modifier.width(6.dp))
                                ChapterNumberField(
                                    value = endText,
                                    onValueChange = { endText = it },
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = stringResource(
                                    R.string.offline_cache_stat,
                                    cachedCount,
                                    rangeCount - cachedCount,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(8.dp))
                            CacheProgressBar(
                                progress = progress,
                                volumeTicks = volumeTicks,
                                modifier = Modifier.padding(horizontal = 15.dp),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                onClick = { dismiss() },
                            ) {
                                Text(stringResource(R.string.cancel))
                            }
                            TextButton(
                                onClick = {
                                    if (rangeValid) {
                                        // 收起输入法，开始缓存后立即关闭弹窗（未入架的书由调用方忽略）
                                        focusManager.clearFocus()
                                        onStartCache(rangeStart, rangeEnd)
                                        dismiss()
                                    }
                                },
                                enabled = rangeValid,
                            ) {
                                Text(stringResource(R.string.dialog_confirm))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChapterNumberField(
    value: String,
    onValueChange: (String) -> Unit,
) {
    val borderColor = MaterialTheme.colorScheme.outlineVariant
    BasicTextField(
        value = value,
        onValueChange = { input ->
            onValueChange(input.filter(Char::isDigit).take(5))
        },
        modifier = Modifier
            .width(59.dp)
            .height(32.dp),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = 1.dp,
                        color = borderColor,
                        shape = RectangleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                innerTextField()
            }
        },
    )
}

/**
 * 离线缓存进度条（阅读pp 风格）：直角细条，浅红底 + 深红已缓存填充（填充始终按章节进度）。
 * 书有分卷时在分卷边界处画细竖刻度线；没有分卷时就是一条普通进度条，不画任何刻度。
 * @param progress 0..1 的已缓存章节比例（已缓存章数 / 起止范围内总章数）
 * @param volumeTicks 分卷边界在进度条上的位置（0..1），为空表示不分段
 */
@Composable
private fun CacheProgressBar(
    progress: Float,
    volumeTicks: List<Float>,
    modifier: Modifier = Modifier,
) {
    val barColor = MaterialTheme.colorScheme.primary
    val fraction = progress.coerceIn(0f, 1f)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(13.dp),
    ) {
        drawBar(barColor, fraction, volumeTicks)
    }
}

private fun DrawScope.drawBar(color: Color, fraction: Float, volumeTicks: List<Float>) {
    // 底色：浅红（主色约 22% 透明）
    drawRect(color = color.copy(alpha = 0.22f), size = size)
    // 已缓存部分：深红（主色实色），自左向右
    if (fraction > 0f) {
        drawRect(color = color, size = Size(size.width * fraction, size.height))
    }
    // 分卷刻度线：只在分卷边界处画 1dp 竖线（数量按实际分卷数，不做上限合并）
    if (volumeTicks.isNotEmpty()) {
        val tickWidth = 1.dp.toPx()
        val tickColor = color.copy(alpha = 0.45f)
        for (tick in volumeTicks) {
            if (tick <= 0f || tick >= 1f) continue
            val x = size.width * tick
            drawRect(
                color = tickColor,
                topLeft = Offset(x - tickWidth / 2f, 0f),
                size = Size(tickWidth, size.height),
            )
        }
    }
}

/**
 * 逐章判断是否已缓存（卷章节按已缓存算，与缓存页统计口径一致）。
 * 会读缓存目录/清单，必须在 IO 线程调用。
 */
private fun scanCachedFlags(book: Book, chapters: List<BookChapter>): BooleanArray {
    return BooleanArray(chapters.size) { i ->
        val chapter = chapters[i]
        chapter.isVolume || BookHelp.hasContent(book, chapter)
    }
}
