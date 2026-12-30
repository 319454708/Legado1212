package io.legado.app.ui.book.read

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AlertDialog
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.MutableLiveData
import io.legado.app.R
import io.legado.app.base.BaseViewModel
import io.legado.app.constant.AppLog
import io.legado.app.constant.BookType
import io.legado.app.constant.EventBus
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.BookProgress
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.AppWebDav
import io.legado.app.help.LifecycleHelp
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.ContentCacheGuard
import io.legado.app.help.book.ContentProcessor
import io.legado.app.help.book.isLocal
import io.legado.app.help.book.isLocalModified
import io.legado.app.help.book.removeType
import io.legado.app.help.book.simulatedTotalChapterNum
import io.legado.app.help.config.AppConfig
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.model.ImageProvider
import io.legado.app.model.ReadAloud
import io.legado.app.model.ReadBook
import io.legado.app.model.SourceCallBack
import io.legado.app.model.localBook.LocalBook
import io.legado.app.model.webBook.WebBook
import io.legado.app.service.BaseReadAloudService
import io.legado.app.ui.book.read.page.entities.TextChapter
import io.legado.app.ui.book.searchContent.SearchResult
import io.legado.app.utils.DocumentUtils
import io.legado.app.utils.FileUtils
import io.legado.app.utils.isContentScheme
import io.legado.app.utils.mapParallelSafe
import io.legado.app.utils.postEvent
import io.legado.app.utils.toStringArray
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onEmpty
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.take
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream

/**
 * 阅读界面数据处理
 */
class ReadBookViewModel(application: Application) : BaseViewModel(application) {
    val permissionDenialLiveData = MutableLiveData<Int>()
    var isInitFinish = false
    var searchContentQuery = ""
    var searchResultList: List<SearchResult>? = null
    var searchResultIndex: Int = 0
    private var changeSourceCoroutine: Coroutine<*>? = null

    init {
        AppConfig.detectClickArea()
    }

    fun initReadBookConfig(intent: Intent) {
        val bookUrl = intent.getStringExtra("bookUrl")
        val book = when {
            bookUrl.isNullOrEmpty() -> appDb.bookDao.lastReadBook
            else -> appDb.bookDao.getBook(bookUrl)
        } ?: return
        ReadBook.upReadBookConfig(book)
    }

    /**
     * 初始化
     */
    fun initData(intent: Intent, success: (() -> Unit)? = null) {
        AppLog.putReaderDebug("ReadBookViewModel.initData 开始, bookUrl=${intent.getStringExtra("bookUrl")}")
        execute {
            ReadBook.inBookshelf = intent.getBooleanExtra("inBookshelf", true)
            ReadBook.chapterChanged = intent.getBooleanExtra("chapterChanged", false)
            val bookUrl = intent.getStringExtra("bookUrl")
            val book = when {
                bookUrl.isNullOrEmpty() -> appDb.bookDao.lastReadBook
                else -> appDb.bookDao.getBook(bookUrl)
            } ?: ReadBook.book
            when {
                book != null -> initBook(book)
                else -> {
                    ReadBook.upMsg(context.getString(R.string.no_book))
                    AppLog.put("未找到书籍\nbookUrl:$bookUrl")
                }
            }
            val index = intent.getIntExtra("index", -1)
            val chapterPos = intent.getIntExtra("chapterPos", -1)
            if (index >= 0 && chapterPos >= 0) { // 从书签打开的正文，有进度传递
                ReadBook.saveCurrentBookProgress() // 启用恢复进度提示
                openChapter(index, chapterPos)
            }
        }.onSuccess {
            success?.invoke()
        }.onError {
            val msg = "初始化数据失败\n${it.localizedMessage}"
            ReadBook.upMsg(msg)
            AppLog.put(msg, it)
        }.onFinally {
            ReadBook.saveRead()
        }
    }

    private suspend fun initBook(book: Book) {
        val isSameBook = ReadBook.book?.bookUrl == book.bookUrl
        if (isSameBook) {
            ReadBook.upData(book)
        } else {
            ReadBook.resetData(book)
        }
        isInitFinish = true
        if (!book.isLocal && book.tocUrl.isEmpty() && !loadBookInfo(book)) {
            return
        }
        if (book.isLocal && !checkLocalBookFileExist(book)) {
            return
        }
        if (ReadBook.chapterSize == 0 || book.isLocalModified()) {
            // 根据设置选择目录加载方式
            if (AppConfig.isTocPartialLoad && !book.isLocal) {
                // 渐进加载：目录边加载边展示，加载到阅读位置即可进入正文
                val (success, contentLoaded) = loadChapterListProgressive(book)
                if (!success) {
                    return
                }
                if (contentLoaded) {
                    // 渐进加载已提前进入正文，跳过后续的loadContent，直接执行进度同步等收尾逻辑
                    if (ReadBook.chapterChanged) {
                        ReadBook.chapterChanged = false
                    } else if (ReadBook.inBookshelf) {
                        if (AppConfig.syncBookProgressPlus) {
                            ReadBook.syncProgress({ progress -> ReadBook.callBack?.sureNewProgress(progress) })
                        } else {
                            syncBookProgress(book)
                        }
                    }
                    if (!book.isLocal && ReadBook.bookSource == null) {
                        autoChangeSource(book.name, book.author)
                        return
                    }
                    return
                }
            } else {
                // 完整加载：等待目录全部加载完再进入正文（原有行为）
                if (!loadChapterListAwait(book)) {
                    return
                }
            }
        }
        ReadBook.upMsg(null)
        if (!isSameBook) {
            ReadBook.loadContent(resetPageOffset = true) {
                ReadBook.bookSource?.let {
                    SourceCallBack.callBackBook(SourceCallBack.START_READ, it, book, ReadBook.curTextChapter?.chapter)
                }
            }
        } else {
            ReadBook.loadOrUpContent {
                ReadBook.bookSource?.let {
                    SourceCallBack.callBackBook(SourceCallBack.START_READ, it, book, ReadBook.curTextChapter?.chapter)
                }
            }
        }
        if (ReadBook.chapterChanged) {
            // 有章节跳转不同步阅读进度
            ReadBook.chapterChanged = false
        } else if (!(isSameBook && BaseReadAloudService.isRun) && ReadBook.inBookshelf) {
            if (AppConfig.syncBookProgressPlus) {
                ReadBook.syncProgress({ progress -> ReadBook.callBack?.sureNewProgress(progress) })
            } else {
                syncBookProgress(book)
            }
        }
        if (!book.isLocal && ReadBook.bookSource == null) {
            autoChangeSource(book.name, book.author)
            return
        }
    }

    private fun checkLocalBookFileExist(book: Book): Boolean {
        try {
            LocalBook.getBookInputStream(book)
            return true
        } catch (e: Throwable) {
            ReadBook.upMsg("打开本地书籍出错: ${e.localizedMessage}")
            if (e is SecurityException || e is FileNotFoundException) {
                permissionDenialLiveData.postValue(0)
            }
            return false
        }
    }

    /**
     * 加载详情页
     */
    private suspend fun loadBookInfo(book: Book): Boolean {
        val source = ReadBook.bookSource ?: return true
        try {
            WebBook.getBookInfoAwait(source, book, canReName = false)
            return true
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            ReadBook.upMsg("详情页出错: ${e.localizedMessage}")
            return false
        }
    }

    /**
     * 加载目录
     */
    fun loadChapterList(book: Book) {
        execute {
            if (loadChapterListAwait(book)) {
                ReadBook.upMsg(null)
            }
        }
    }

    private suspend fun loadChapterListAwait(book: Book): Boolean {
        if (book.isLocal) {
            kotlin.runCatching {
                LocalBook.getChapterList(book).let {
                    appDb.bookChapterDao.delByBook(book.bookUrl)
                    appDb.bookChapterDao.insert(*it.toTypedArray())
                    appDb.bookDao.update(book)
                    ReadBook.onChapterListUpdated(book)
                }
                return true
            }.onFailure {
                when (it) {
                    is SecurityException, is FileNotFoundException -> {
                        permissionDenialLiveData.postValue(1)
                    }

                    else -> {
                        AppLog.put("LoadTocError:${it.localizedMessage}", it)
                        ReadBook.upMsg("LoadTocError:${it.localizedMessage}")
                    }
                }
                return false
            }
        } else {
            ReadBook.bookSource?.let {
                val oldBook = book.copy()
                WebBook.getChapterListAwait(it, book, true)
                    .onSuccess { cList ->
                        if (oldBook.bookUrl == book.bookUrl) {
                            appDb.bookDao.update(book)
                        } else {
                            appDb.bookDao.replace(oldBook, book)
                            BookHelp.updateCacheFolder(oldBook, book)
                        }
                        appDb.bookChapterDao.delByBook(oldBook.bookUrl)
                        appDb.bookChapterDao.insert(*cList.toTypedArray())
                        ReadBook.onChapterListUpdated(book)
                        return true
                    }.onFailure {
                        currentCoroutineContext().ensureActive()
                        // 目录加载失败时, 如果数据库中已有旧章节记录, 保留旧目录让用户能阅读已缓存内容
                        val dbCount = appDb.bookChapterDao.getChapterCount(book.bookUrl)
                        if (dbCount > 0) {
                            ReadBook.onChapterListUpdated(book)
                            ReadBook.upMsg(context.getString(R.string.toc_load_failed_using_cache))
                            return true
                        }
                        ReadBook.upMsg(context.getString(R.string.error_load_toc))
                        return false
                    }
            }
        }
        return true
    }

    /**
     * 渐进式加载目录
     *
     * 通过 Flow 逐页收集目录，每收到一批章节就保存到数据库并刷新目录视图。
     * 当已加载的章节覆盖到当前阅读位置时，立即加载正文内容，无需等待目录全部加载完。
     * 剩余目录页继续在后台加载，每页完成后增量更新目录视图。
     *
     * @param book 书籍对象
     * @return Pair<成功与否, 是否已提前加载正文>
     *   - 第一个值：目录加载是否成功（即使中途出错，若已进入正文也返回true）
     *   - 第二个值：是否已在渐进过程中提前加载了正文（若是，initBook应跳过后续loadContent）
     */
    private suspend fun loadChapterListProgressive(book: Book): Pair<Boolean, Boolean> {
        val source = ReadBook.bookSource ?: return Pair(true, false)
        val oldBook = book.copy()
        var hasEnteredContent = false
        try {
            WebBook.getChapterListFlow(source, book, true).collect { partial ->
                if (partial.chapters.isEmpty()) return@collect
                val chapters = partial.chapters
                if (partial.isComplete) {
                    // 目录全部加载完成：完整更新数据库和书籍信息
                    if (oldBook.bookUrl == book.bookUrl) {
                        appDb.bookDao.update(book)
                    } else {
                        appDb.bookDao.replace(oldBook, book)
                        BookHelp.updateCacheFolder(oldBook, book)
                    }
                    appDb.bookChapterDao.delByBook(oldBook.bookUrl)
                    appDb.bookChapterDao.insert(*chapters.toTypedArray())
                    ReadBook.onChapterListUpdated(book, isIncremental = false)
                } else {
                    // 中间过程：增量保存章节到数据库，只刷新目录视图不加载正文
                    appDb.bookChapterDao.delByBook(oldBook.bookUrl)
                    appDb.bookChapterDao.insert(*chapters.toTypedArray())
                    book.totalChapterNum = chapters.size
                    ReadBook.onChapterListUpdated(book, loadContent = false, isIncremental = true)
                    // 已加载章节覆盖到阅读位置时，立即进入正文
                    if (!hasEnteredContent && book.durChapterIndex < chapters.size) {
                        hasEnteredContent = true
                        ReadBook.upMsg(null)
                        ReadBook.loadContent(resetPageOffset = true) {
                            ReadBook.bookSource?.let {
                                SourceCallBack.callBackBook(SourceCallBack.START_READ, it, book, ReadBook.curTextChapter?.chapter)
                            }
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            // 如果还没进入正文就出错了, 若数据库已有旧章节则保留旧目录, 让用户能阅读已缓存内容
            if (!hasEnteredContent) {
                val dbCount = appDb.bookChapterDao.getChapterCount(book.bookUrl)
                if (dbCount > 0) {
                    ReadBook.onChapterListUpdated(book, isIncremental = false)
                    ReadBook.upMsg(context.getString(R.string.toc_load_failed_using_cache))
                    return Pair(true, false)
                }
                ReadBook.upMsg(context.getString(R.string.error_load_toc))
                return Pair(false, false)
            }
        }
        return Pair(true, hasEnteredContent)
    }

    /**
     * 同步进度
     */
    fun syncBookProgress(
        book: Book,
        alertSync: ((progress: BookProgress) -> Unit)? = null,
    ) {
        if (!AppConfig.syncBookProgress) return
        execute {
            AppWebDav.getBookProgress(book)
        }.onError {
            AppLog.put("拉取阅读进度失败《${book.name}》\n${it.localizedMessage}", it)
        }.onSuccess { progress ->
            progress ?: return@onSuccess
            if (progress.durChapterIndex == book.durChapterIndex && progress.durChapterPos == book.durChapterPos) {
                return@onSuccess
            }
            if (progress.durChapterIndex < book.durChapterIndex ||
                (
                    progress.durChapterIndex == book.durChapterIndex &&
                        progress.durChapterPos < book.durChapterPos
                    )
            ) {
                alertSync?.invoke(progress)
            } else if (progress.durChapterIndex < book.simulatedTotalChapterNum()) {
                ReadBook.setProgress(progress)
                AppLog.putReaderDebug("自动同步阅读进度成功《${book.name}》 ${progress.durChapterTitle}")
                context.toastOnUi("已同步最新阅读进度")
            }
        }
    }

    /**
     * 换源
     */
    fun changeTo(book: Book, toc: List<BookChapter>) {
        changeSourceCoroutine?.cancel()
        changeSourceCoroutine = execute {
            ReadBook.upMsg(context.getString(R.string.loading))
            ReadBook.book?.migrateTo(book, toc)
            book.removeType(BookType.updateError)
            ReadBook.book?.delete()
            appDb.bookDao.insert(book)
            appDb.bookChapterDao.insert(*toc.toTypedArray())
            ReadBook.resetData(book)
            ReadBook.upMsg(null)
            ReadBook.loadContent(resetPageOffset = true)
        }.onError {
            AppLog.put("换源失败\n$it", it, true)
            ReadBook.upMsg(null)
        }.onFinally {
            postEvent(EventBus.SOURCE_CHANGED, book.bookUrl)
        }
    }

    /**
     * 自动换源
     */
    private fun autoChangeSource(name: String, author: String) {
        if (!AppConfig.autoChangeSource) return
        execute {
            val sources = appDb.bookSourceDao.allTextEnabledPart
            flow {
                for (source in sources) {
                    source.getBookSource()?.let {
                        emit(it)
                    }
                }
            }.onStart {
                ReadBook.upMsg(context.getString(R.string.source_auto_changing))
            }.mapParallelSafe(AppConfig.safeSearchThreadCount) { source ->
                val book = WebBook.preciseSearchAwait(source, name, author).getOrThrow()
                if (book.tocUrl.isEmpty()) {
                    WebBook.getBookInfoAwait(source, book)
                }
                val toc = WebBook.getChapterListAwait(source, book).getOrThrow()
                val chapter = toc.getOrElse(book.durChapterIndex) {
                    toc.last()
                }
                val nextChapter = toc.getOrElse(chapter.index) {
                    toc.first()
                }
                WebBook.getContentAwait(
                    bookSource = source,
                    book = book,
                    bookChapter = chapter,
                    nextChapterUrl = nextChapter.url,
                )
                book to toc
            }.take(1).onEach { (book, toc) ->
                changeTo(book, toc)
            }.onEmpty {
                throw NoStackTraceException("没有合适书源")
            }.onCompletion {
                ReadBook.upMsg(null)
            }.catch {
                AppLog.put("自动换源失败\n${it.localizedMessage}", it)
                context.toastOnUi("自动换源失败\n${it.localizedMessage}")
            }.collect()
        }
    }

    fun openChapter(index: Int, durChapterPos: Int = 0, success: (() -> Unit)? = null) {
        ReadBook.openChapter(index, durChapterPos, success = success)
    }

    fun removeFromBookshelf(success: (() -> Unit)?) {
        val book = ReadBook.book
        Coroutine.async {
            book?.let {
                it.delete()
                // 移出书架要连缓存一起清，否则清单会让这份缓存一直留在磁盘上
                BookHelp.clearCache(it)
            }
        }.onSuccess {
            success?.invoke()
        }
    }

    fun upBookSource(success: (() -> Unit)?) {
        execute {
            ReadBook.book?.let { book ->
                ReadBook.bookSource = appDb.bookSourceDao.getBookSource(book.origin)
            }
        }.onSuccess {
            success?.invoke()
        }
    }

    fun refreshContentDur(book: Book) {
        execute {
            appDb.bookChapterDao.getChapter(book.bookUrl, ReadBook.durChapterIndex)
                ?.let { chapter ->
                    // 不删除旧缓存：标记手动刷新后重新拉取，新正文在内存校验通过才原子替换，失败保留旧正文
                    ContentCacheGuard.markManualRefresh(book, chapter)
                    ReadBook.loadContent(
                        ReadBook.durChapterIndex,
                        resetPageOffset = false,
                        forceReload = true,
                    )
                }
        }
    }

    /**
     * 阅读页菜单「刷新之后章节」：只管往后（当前章及之前、含向前预下载的章节一律不动）。
     * 范围 = 当前章 + 设置里的「向后预下载」章数（设 0 时只算当前章）。
     * 先把范围之外、当前章之后的全部缓存清掉（手动编辑过的也照删，编辑标记一并清掉），让它们回到未缓存，
     * 翻到再重新下；范围内的章节不删旧缓存，标记手动刷新后立刻拉新正文，校验通过才替换。
     */
    fun refreshContentAfter(book: Book) {
        execute {
            val chapters = appDb.bookChapterDao.getChapterList(book.bookUrl)
            val maxIndex = chapters.maxOfOrNull { it.index } ?: return@execute
            val dur = ReadBook.durChapterIndex
            val forward = AppConfig.preDownloadNum.coerceAtLeast(0)
            val end = minOf(dur + forward, maxIndex)
            // 1) 先清掉范围外（当前章之后）的全部正文缓存，让它们回到未缓存
            val outRange = chapters.filter { !it.isVolume && it.index > end }
            if (outRange.isNotEmpty()) {
                val cleared = ContentCacheGuard.clearChapterCaches(book, outRange)
                AppLog.put("刷新之后章节：已清理第 ${end + 1} 章之后的缓存 ${cleared}/${outRange.size} 章")
                if (ReadBook.book?.bookUrl == book.bookUrl) {
                    ReadBook.onChapterCachesClearedAfter(end)
                }
            }
            // 2) 范围内（当前章 + 向后预下载章数）不删旧缓存：标记手动刷新后拉新正文，校验通过才替换
            val inRange = chapters.filter { !it.isVolume && it.index in dur..end }
            if (inRange.isEmpty()) return@execute
            ContentCacheGuard.markManualRefresh(book, inRange)
            // 当前章先刷（屏上旧正文保留），再逐章拉取范围内其余章节
            inRange.firstOrNull { it.index == dur }?.let {
                ReadBook.loadContent(dur, resetPageOffset = false, forceReload = true)
            }
            inRange.filter { it.index != dur }.forEach { chapter ->
                ReadBook.loadContent(chapter.index, upContent = false, forceReload = true)
            }
        }
    }

    fun refreshContentAll(book: Book) {
        execute {
            // 不提前清空旧缓存：整本标记为手动刷新，读取时逐章校验通过后再替换
            ContentCacheGuard.markManualRefresh(book, appDb.bookChapterDao.getChapterList(book.bookUrl))
            ReadBook.loadContent(false, forceReload = true)
        }
    }

    /**
     * 阅读页菜单「刷新全部章节」：只刷新「当前章 + 设置里的向前/向后预下载章数」这个范围，
     * 范围内不提前清旧缓存，新正文校验通过才原子替换；范围外一律不联网拉取，
     * 只读已有缓存对跳过规则扫描一遍，报告命中了哪些章（只读，不改动任何缓存）。
     */
    fun refreshContentAllWithScan(book: Book) {
        execute<Pair<Int, List<ContentCacheGuard.SkipScanHit>>?> {
            val chapters = appDb.bookChapterDao.getChapterList(book.bookUrl)
            val maxIndex = chapters.maxOfOrNull { it.index } ?: return@execute null
            val dur = ReadBook.durChapterIndex
            val backward = AppConfig.backwardPreDownloadNum.coerceAtLeast(0)
            val forward = AppConfig.preDownloadNum.coerceAtLeast(0)
            val start = (dur - backward).coerceAtLeast(0)
            val end = minOf(dur + forward, maxIndex)
            val scope = chapters.filter { !it.isVolume && it.index in start..end }
            // 不提前清旧缓存：范围内章节标记手动刷新后重新拉取（和「刷新当前章/后续章节」同一套校验）
            if (scope.isNotEmpty()) {
                ContentCacheGuard.markManualRefresh(book, scope)
            }
            // 当前章先刷（屏上旧正文保留），再逐章拉取范围内其余章节；范围外不联网
            scope.firstOrNull { it.index == dur }?.let {
                ReadBook.loadContent(dur, resetPageOffset = false, forceReload = true)
            }
            scope.filter { it.index != dur }.forEach { chapter ->
                ReadBook.loadContent(chapter.index, upContent = false, forceReload = true)
            }
            // 正文校验关闭时跳过规则不生效，范围外也就不必扫描
            if (!AppConfig.contentCacheGuard) return@execute null
            val rest = chapters.filter { it.index < start || it.index > end }
            ContentCacheGuard.scanSkipRuleHits(book, rest)
        }.onSuccess { result ->
            if (result == null) {
                context.toastOnUi("已刷新当前章及预下载范围内章节（正文校验已关闭，范围外未扫描跳过规则）")
            } else {
                reportSkipScanResult(result.first, result.second)
            }
        }
    }

    /** 报告「刷新全部章节」范围外的扫描结果：没命中只轻提示，命中则列出章节（同时写入日志） */
    private fun reportSkipScanResult(scanned: Int, hits: List<ContentCacheGuard.SkipScanHit>) {
        if (hits.isEmpty()) {
            context.toastOnUi("已刷新当前章及预下载范围内章节；范围外已缓存 $scanned 章，未命中跳过规则")
            return
        }
        AppLog.put(
            "刷新全部章节：范围外扫描 $scanned 章，命中跳过规则 ${hits.size} 章："
                + hits.joinToString("；") { "${it.chapter.title}（${it.rule}）" }
        )
        val limit = 20
        val preview = hits.take(limit).joinToString("\n") { "· ${it.chapter.title}（${it.rule}）" }
        val message = buildString {
            append("范围外已缓存 $scanned 章（只读，未改动缓存），${hits.size} 章命中跳过规则：\n\n")
            append(preview)
            if (hits.size > limit) {
                append("\n……其余 ${hits.size - limit} 章见日志")
            }
        }
        // 还在阅读页才弹窗，已经离开阅读页就只发轻提示（详情看日志）
        val activity = LifecycleHelp.getCurrentActivity()
        if (activity is ReadBookActivity && !activity.isFinishing && !activity.isDestroyed) {
            AlertDialog.Builder(activity)
                .setTitle("跳过规则扫描结果")
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        } else {
            context.toastOnUi("范围外 $scanned 章中有 ${hits.size} 章命中跳过规则（详情见日志）")
        }
    }

    /**
     * 保存内容
     */
    fun saveContent(book: Book, content: String) {
        execute {
            appDb.bookChapterDao.getChapter(book.bookUrl, ReadBook.durChapterIndex)
                ?.let { chapter ->
                    ContentCacheGuard.markUserEdited(book, chapter)
                    BookHelp.saveText(book, chapter, content, allowEmpty = true)
                    ReadBook.loadContent(ReadBook.durChapterIndex, resetPageOffset = false)
                }
        }
    }

    /**
     * 反转内容
     */
    fun reverseContent(book: Book) {
        execute {
            val chapter = appDb.bookChapterDao.getChapter(book.bookUrl, ReadBook.durChapterIndex)
                ?: return@execute
            val content = BookHelp.getContent(book, chapter) ?: return@execute
            val stringBuilder = StringBuilder()
            content.toStringArray().forEach {
                stringBuilder.insert(0, it)
            }
            BookHelp.saveText(book, chapter, stringBuilder.toString())
            ReadBook.loadContent(ReadBook.durChapterIndex, resetPageOffset = false)
        }
    }

    /**
     * 内容搜索跳转
     */
    fun searchResultPositions(
        textChapter: TextChapter,
        searchResult: SearchResult,
    ): Array<Int> {
        // calculate search result's pageIndex
        val pages = textChapter.pages
        val content = textChapter.getContent()
        var queryLength = searchContentQuery.length

        var index: Int
        if (searchResult.isRegex) {
            val regex = Regex(searchContentQuery)
            val matches = regex.findAll(content)
            val match = matches.elementAtOrNull(searchResult.resultCountWithinChapter)
            queryLength = match?.value?.length ?: 0
            index = match?.range?.first ?: -1
        } else {
            var count = 0
            index = content.indexOf(searchContentQuery)
            while (count != searchResult.resultCountWithinChapter) {
                index = content.indexOf(searchContentQuery, index + queryLength)
                count += 1
            }
        }
        val contentPosition = index
        var pageIndex = 0
        var length = pages[pageIndex].text.length
        while (length < contentPosition && pageIndex + 1 < pages.size) {
            pageIndex += 1
            length += pages[pageIndex].text.length
        }

        // calculate search result's lineIndex
        val currentPage = pages[pageIndex]
        val curTextLines = currentPage.lines
        var lineIndex = 0
        var curLine = curTextLines[lineIndex]
        length = length - currentPage.text.length + curLine.text.length
        if (curLine.isParagraphEnd) length++
        while (length <= contentPosition && lineIndex + 1 < curTextLines.size) {
            lineIndex += 1
            curLine = curTextLines[lineIndex]
            length += curLine.text.length
            if (curLine.isParagraphEnd) length++
        }

        // charIndex
        val currentLine = currentPage.lines[lineIndex]
        var curLineLength = currentLine.text.length
        if (currentLine.isParagraphEnd) curLineLength++
        length -= curLineLength

        val charIndex = contentPosition - length
        var addLine = 0
        var charIndex2 = 0
        // change line
        if ((charIndex + queryLength) > curLineLength) {
            addLine = 1
            charIndex2 = charIndex + queryLength - curLineLength - 1
        }
        // changePage
        if ((lineIndex + addLine + 1) > currentPage.lines.size) {
            addLine = -1
            charIndex2 = charIndex + queryLength - curLineLength - 1
        }
        return arrayOf(pageIndex, lineIndex, charIndex, addLine, charIndex2, queryLength)
    }

    /**
     * 翻转删除重复标题
     */
    fun reverseRemoveSameTitle() {
        execute {
            val book = ReadBook.book ?: return@execute
            val textChapter = ReadBook.curTextChapter ?: return@execute
            BookHelp.setRemoveSameTitle(
                book,
                textChapter.chapter,
                !textChapter.sameTitleRemoved,
            )
            ReadBook.loadContent(ReadBook.durChapterIndex)
        }
    }

    /**
     * 刷新图片
     */
    fun refreshImage(src: String) {
        execute {
            ReadBook.book?.let { book ->
                val vFile = BookHelp.getImage(book, src)
                ImageProvider.bitmapLruCache.remove(vFile.absolutePath)
                vFile.delete()
            }
        }.onFinally {
            ReadBook.loadContent(false)
        }
    }

    /**
     * 保存图片
     */
    fun saveImage(src: String?, uri: Uri) {
        src ?: return
        val book = ReadBook.book ?: return
        execute {
            val image = BookHelp.getImage(book, src)
            FileInputStream(image).use { input ->
                if (uri.isContentScheme()) {
                    DocumentFile.fromTreeUri(context, uri)?.let { doc ->
                        val imageDoc = DocumentUtils.createFileIfNotExist(doc, image.name)!!
                        context.contentResolver.openOutputStream(imageDoc.uri)!!.use { output ->
                            input.copyTo(output)
                        }
                    }
                } else {
                    val dir = File(uri.path ?: uri.toString())
                    val file = FileUtils.createFileIfNotExist(dir, image.name)
                    FileOutputStream(file).use { output ->
                        input.copyTo(output)
                    }
                }
            }
        }.onError {
            AppLog.put("保存图片出错\n${it.localizedMessage}", it)
            context.toastOnUi("保存图片出错\n${it.localizedMessage}")
        }
    }

    /**
     * 替换规则变化
     */
    fun replaceRuleChanged() {
        execute {
            ReadBook.book?.let {
                ContentProcessor.get(it.name, it.origin).upReplaceRules()
                ReadBook.loadContent(resetPageOffset = false)
            }
        }
    }

    fun disableSource() {
        execute {
            ReadBook.bookSource?.let {
                it.enabled = false
                appDb.bookSourceDao.update(it)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (BaseReadAloudService.isRun && BaseReadAloudService.pause) {
            ReadAloud.stop(context)
        }
    }
}
