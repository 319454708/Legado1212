package io.legado.app.help.book

import io.legado.app.constant.AppPattern
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.model.ImageProvider
import io.legado.app.model.ParagraphBubbleRenderer
import io.legado.app.model.analyzeRule.AnalyzeUrl
import io.legado.app.utils.FileUtils
import io.legado.app.utils.GSON
import io.legado.app.utils.NetworkUtils
import io.legado.app.utils.fromJsonObject
import splitties.init.appCtx
import java.io.File

/**
 * 段评缓存控制。
 *
 * 段评入口是书源正文里的特殊图片（bubble://paragraph、dp:、带段评 option 的图片/内联 SVG）。
 * 这些数据不属于正文缓存：缓存下载章节时跳过它们，阅读页临时使用后放在应用 cacheDir 的
 * 临时目录里，退出/切后台自动清理，书库缓存目录不保留段评图片。
 *
 * 旧版本可能已把段评图片存进 book_cache/<书>/images，这里负责按缓存正文里出现的段评 src
 * 找回这些图片文件，供扫描与一键清空；全程只读正文文件，绝不改动正文与缓存清单。
 */
object SegmentCommentCache {

    private const val TEMP_ROOT_NAME = "segment_comment_cache"
    private const val LEGACY_IMAGE_FOLDER = "images"

    private val FORCED_BUBBLE_TYPES = setOf(
        "qd",
        "fqpl",
        "fanqie",
        "cmt",
        "comment",
        "comments",
        "review",
        "paragraph",
        "paragraphcomment",
    )

    fun tempRootDir(): File = File(appCtx.cacheDir, TEMP_ROOT_NAME)

    fun bookTempDir(book: Book): File = File(tempRootDir(), book.getFolderName())

    fun imageFile(book: Book, src: String): File =
        File(bookTempDir(book), BookHelp.imageFileName(src))

    /**
     * 判断图片源是否属于段评数据。
     *
     * 与阅读页强制气泡解析保持同一套判断：气泡协议、dp: 协议、option 里的段评类型/点击/JS，
     * 以及文本样式的内联 SVG。
     */
    fun isSegmentCommentSrc(src: String): Boolean {
        val raw = src.trim()
        if (raw.isEmpty()) return false
        if (ParagraphBubbleRenderer.isBubbleSrc(raw)) return true
        if (raw.startsWith("dp:", ignoreCase = true)) return true
        val matcher = AnalyzeUrl.paramPattern.matcher(raw)
        if (!matcher.find()) return false
        val optionStr = raw.substring(matcher.end())
        val option = parseOption(optionStr) ?: return false
        val style = option.valueIgnoreCase("style")
        val styleText = style.equals("TEXT", ignoreCase = true)
        val styleFull = style.equals("FULL", ignoreCase = true)
        val dataSvg = raw.startsWith("data:image/svg+xml", ignoreCase = true)
        // TEXT 保持原逻辑；FULL 只放行内联 SVG（神评论横幅/本章说卡片），普通铺满配图照旧不认
        if (!style.isNullOrBlank() && !styleText && !(styleFull && dataSvg)) return false
        val type = option.valueIgnoreCase("type").orEmpty().lowercase()
        val knownType = type in FORCED_BUBBLE_TYPES
        val script = listOfNotNull(
            option.valueIgnoreCase("click"),
            option.valueIgnoreCase("pclick"),
        ).joinToString(separator = "\n").lowercase()
        val clickLike = script.contains("showcmt(") ||
            script.contains("showcomment(") ||
            script.contains("showreview(") ||
            script.contains("paragraph")
        val js = option.valueIgnoreCase("js").orEmpty().lowercase()
        val jsLike = js.contains("showcmt(") ||
            js.contains("showcomment(") ||
            js.contains("showreview(") ||
            js.contains("createsvg") ||
            js.contains("paragraph")
        return knownType || clickLike || (styleText && dataSvg) || (styleFull && dataSvg) ||
            (js.isNotBlank() && (styleText || knownType || clickLike || jsLike))
    }

    private fun parseOption(optionStr: String): Map<String, String>? {
        return GSON.fromJsonObject<Map<String, String>>(optionStr).getOrNull()
            ?: GSON.fromJsonObject<Map<String, Any?>>(optionStr).getOrNull()
                ?.mapValues { it.value?.toString().orEmpty() }
    }

    private fun Map<String, String>.valueIgnoreCase(key: String): String? =
        entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value

    fun scanAll(): SegmentCommentScanResult {
        val entries = LinkedHashMap<String, MutableBookEntry>()

        fun entryOf(folderName: String, name: String): MutableBookEntry {
            return entries.getOrPut(folderName) { MutableBookEntry(folderName, name) }
        }

        val knownBooks = appDb.bookDao.all
        val bookByFolder = LinkedHashMap<String, Book>()
        knownBooks.forEach { book ->
            val folder = book.getFolderName()
            bookByFolder[folder] = book
            entryOf(folder, book.name)
        }

        val manifests = CacheManifestHelper.listManifests()
        val manifestByFolder = LinkedHashMap<String, CacheBookManifest>()
        manifests.forEach { manifest ->
            val folder = manifest.folderName.takeIf { it.isNotBlank() }
                ?: CacheManifestHelper.toBook(manifest).getFolderName()
            manifestByFolder[folder] = manifest
            val name = manifest.name.takeIf { it.isNotBlank() } ?: folder
            entryOf(folder, name)
        }

        val tempRoot = tempRootDir()
        tempRoot.listFiles()?.forEach { dir ->
            if (dir.isDirectory) {
                val folder = dir.name
                if (!entries.containsKey(folder)) {
                    entryOf(folder, folder)
                }
            }
        }

        val result = entries.map { (folder, entry) ->
            val book = bookByFolder[folder]
            val manifest = manifestByFolder[folder]
            val tempDir = File(tempRoot, folder)
            val tempFiles = tempDir.listFiles()?.filter { it.isFile }.orEmpty()
            val legacyFiles = scanLegacySegmentFiles(folder, book, manifest)
            SegmentCommentBookCache(
                name = entry.name,
                folderName = folder,
                tempFiles = tempFiles,
                legacyFiles = legacyFiles,
            )
        }.filter { it.hasCache }
            .sortedBy { it.name }

        return SegmentCommentScanResult(result)
    }

    private fun scanLegacySegmentFiles(
        folderName: String,
        book: Book?,
        manifest: CacheBookManifest?,
    ): List<File> {
        val cacheDir = File(BookHelp.cachePath, folderName)
        val imagesDir = File(cacheDir, LEGACY_IMAGE_FOLDER)
        if (!imagesDir.isDirectory) return emptyList()
        val imageFiles = imagesDir.listFiles()?.filter { it.isFile }.orEmpty()
        if (imageFiles.isEmpty()) return emptyList()

        val chapters = if (book != null) {
            appDb.bookChapterDao.getChapterList(book.bookUrl).ifEmpty {
                manifest?.let { CacheManifestHelper.toChapters(it) }.orEmpty()
            }
        } else {
            manifest?.let { CacheManifestHelper.toChapters(it) }.orEmpty()
        }
        val contentFiles = collectCachedContentFiles(cacheDir, chapters, manifest)

        val candidateNames = HashSet<String>()
        contentFiles.forEach { (file, chapterList) ->
            val content = runCatching { file.readText() }.getOrNull() ?: return@forEach
            chapterList.forEach { chapter ->
                val urls = linkedSetOf<String>()
                if (chapter.url.isNotBlank()) urls.add(chapter.url)
                if (chapter.baseUrl.isNotBlank()) {
                    NetworkUtils.getAbsoluteURL(chapter.baseUrl, chapter.url)
                        .takeIf { it.isNotBlank() }
                        ?.let { urls.add(it) }
                }
                runCatching { chapter.getAbsoluteURL() }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { urls.add(it) }
                urls.forEach { baseUrl ->
                    collectSegmentImageNames(content, baseUrl, candidateNames)
                }
            }
        }
        chapters.forEach { chapter ->
            val imgUrl = chapter.imgUrl?.takeIf { it.isNotBlank() } ?: return@forEach
            val mSrc = NetworkUtils.getAbsoluteURL(chapter.url, imgUrl)
            if (isSegmentCommentSrc(imgUrl) || isSegmentCommentSrc(mSrc)) {
                candidateNames.add(BookHelp.imageFileName(mSrc))
                if (imgUrl != mSrc) candidateNames.add(BookHelp.imageFileName(imgUrl))
            }
        }
        if (candidateNames.isEmpty()) return emptyList()
        return imageFiles.filter { it.name in candidateNames }
    }

    private fun collectCachedContentFiles(
        cacheDir: File,
        chapters: List<BookChapter>,
        manifest: CacheBookManifest?,
    ): Map<File, MutableList<BookChapter>> {
        val files = LinkedHashMap<File, MutableList<BookChapter>>()
        fun add(name: String, chapter: BookChapter) {
            val file = File(cacheDir, name)
            if (file.isFile) {
                files.getOrPut(file) { arrayListOf() }.add(chapter)
            }
        }
        chapters.forEach { chapter ->
            add(chapter.getFileName(), chapter)
            manifest?.let { m ->
                val recorded = CacheManifestHelper.manifestChapter(m, chapter)
                if (recorded?.cached == true) {
                    add(
                        CacheManifestHelper.toChapter(recorded, chapter.bookUrl).getFileName(),
                        chapter,
                    )
                }
            }
        }
        manifest?.chapters?.forEach { recorded ->
            if (recorded.cached) {
                val chapter = BookChapter(
                    url = recorded.url,
                    title = recorded.title,
                    baseUrl = recorded.baseUrl,
                    bookUrl = manifest.bookUrl,
                    index = recorded.index,
                )
                add(chapter.getFileName(), chapter)
            }
        }
        return files
    }

    private fun collectSegmentImageNames(
        content: String,
        chapterUrl: String,
        out: MutableSet<String>,
    ) {
        val matcher = AppPattern.imgPattern.matcher(content)
        while (matcher.find()) {
            val raw = matcher.group(1) ?: continue
            val mSrc = NetworkUtils.getAbsoluteURL(chapterUrl, raw)
            if (isSegmentCommentSrc(raw) || isSegmentCommentSrc(mSrc)) {
                out.add(BookHelp.imageFileName(mSrc))
                if (raw != mSrc) out.add(BookHelp.imageFileName(raw))
            }
        }
    }

    /**
     * 清空所有段评缓存（临时目录 + 旧版本残留的书库段评图片），不会动正文与缓存清单。
     */
    fun clearAll(): Int {
        val scan = scanAll()
        scan.books.forEach { bookCache ->
            bookCache.legacyFiles.forEach { file ->
                if (file.isFile && file.parentFile?.name == LEGACY_IMAGE_FOLDER) {
                    FileUtils.delete(file.absolutePath)
                }
            }
        }
        clearTempAll()
        return scan.totalCount
    }

    /**
     * 清理临时段评目录并释放内存中的段评位图。
     */
    fun clearTempAll() {
        val root = tempRootDir()
        if (root.exists()) {
            FileUtils.delete(root.absolutePath)
        }
        ImageProvider.clearSegmentCommentCache()
    }

    fun clearBook(book: Book) {
        val dir = bookTempDir(book)
        if (dir.exists()) {
            FileUtils.delete(dir.absolutePath)
        }
        ImageProvider.clearSegmentCommentCache()
    }

    private class MutableBookEntry(
        val folderName: String,
        val name: String,
    )
}

data class SegmentCommentBookCache(
    val name: String,
    val folderName: String,
    val tempFiles: List<File>,
    val legacyFiles: List<File>,
) {
    val files: List<File> get() = tempFiles + legacyFiles
    val count: Int get() = files.size
    val size: Long get() = files.sumOf { it.length() }
    val hasCache: Boolean get() = files.isNotEmpty()
}

data class SegmentCommentScanResult(
    val books: List<SegmentCommentBookCache>,
) {
    val totalCount: Int get() = books.sumOf { it.count }
    val totalSize: Long get() = books.sumOf { it.size }
    val hasCache: Boolean get() = totalCount > 0
}
