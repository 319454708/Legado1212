package io.legado.app.help.book

import android.content.Context
import android.webkit.WebView
import io.legado.app.data.appDb
import io.legado.app.help.CacheManager
import io.legado.app.model.CacheBook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import splitties.init.appCtx
import java.util.Collections

/**
 * 段评 / 章评 / 书评 缓存控制。
 *
 * 说明：
 * - 阅读页面段评正文由书源 JS 在点击气泡时实时拉取展示，缓存正文里只保留气泡/点击入口；
 *   书源 JS 若把段评数据通过 cache.put 写入缓存（Room caches 表），这里统一识别并管控。
 * - 离线缓存下载章节期间，段评类缓存不落盘（只保留点击入口，不占空间）。
 * - 应用退出（返回键退出、从最近任务划掉）时自动清除段评类缓存；若进程被系统直接杀掉，
 *   下次冷启动时按登记的 key 兜底清理。单纯切到后台再回来不清，避免刚拉到的评论又没了。
 * - 书源 showBrowser 弹窗关闭时清掉 WebView 里 key 名带段评/章评/书评特征的
 *   localStorage/sessionStorage/IndexedDB 数据（只按名字匹配，不动站点登录等其它数据）。
 * - 提供扫描统计与一键清理；清理只删除识别为段评类的缓存项，绝不触碰书籍正文缓存。
 */
object CommentCacheControl {

    /** 段评/章评/书评类缓存的 key 特征（小写匹配） */
    private val COMMENT_KEY_HINTS = listOf(
        "review", "comment", "段评", "章评", "书评",
        "pinglun", "dianping", "shuping", "showcmt"
    )

    /** 书源运行变量等系统缓存前缀，绝不视为段评缓存 */
    private val RESERVED_PREFIXES = listOf(
        "v_", "userinfo_", "loginheader_", "sourcevariable_", "infomap_"
    )

    /** cookie / session 等系统内存缓存后缀，即使域名里带 review/comment 也不视为段评缓存 */
    private val RESERVED_SUFFIXES = listOf(
        "_cookie", "_session_cookie", "_cookiejar"
    )

    /** 本次运行期间通过 cache.put / putFile 写入的段评类 key */
    private val commentKeys: MutableSet<String> = Collections.synchronizedSet(HashSet())

    /** 上次运行登记、尚未清理的段评类 key（持久化，进程被杀后下次启动兜底清理） */
    private const val PENDING_PREF_NAME = "comment_cache_pending"
    private const val PENDING_PREF_KEY = "keys"
    private val pendingPrefLock = Any()

    private fun pendingKeys(): Set<String> = runCatching {
        appCtx.getSharedPreferences(PENDING_PREF_NAME, Context.MODE_PRIVATE)
            .getStringSet(PENDING_PREF_KEY, null)?.toSet() ?: emptySet()
    }.getOrDefault(emptySet())

    private fun recordPendingKey(key: String) {
        runCatching {
            synchronized(pendingPrefLock) {
                val prefs = appCtx.getSharedPreferences(PENDING_PREF_NAME, Context.MODE_PRIVATE)
                val old = prefs.getStringSet(PENDING_PREF_KEY, null)?.toHashSet() ?: HashSet()
                if (old.add(key)) {
                    prefs.edit().putStringSet(PENDING_PREF_KEY, old).apply()
                }
            }
        }
    }

    private fun clearPendingKeys() {
        runCatching {
            synchronized(pendingPrefLock) {
                appCtx.getSharedPreferences(PENDING_PREF_NAME, Context.MODE_PRIVATE)
                    .edit().remove(PENDING_PREF_KEY).apply()
            }
        }
    }

    fun isCommentKey(key: String): Boolean {
        if (key.isBlank()) return false
        val lower = key.lowercase()
        if (RESERVED_PREFIXES.any { lower.startsWith(it) }) return false
        if (RESERVED_SUFFIXES.any { lower.endsWith(it) }) return false
        return COMMENT_KEY_HINTS.any { lower.contains(it) }
    }

    /**
     * 是否有章节正文正在下载（离线缓存、书架/阅读页预下载、阅读页取正文、手动缓存）。
     * 此时段评类缓存不落盘、不进内存。
     * 注意不能用 cacheBookMap.isNotEmpty()：阅读页加载章节后模型会留在 map 里，
     * 会导致整个会话都被误判为“正在缓存”，段评缓存被永久拦截；
     * 也不能用 CacheBook.isRun：阅读失败章节留在待重试队列里会让它长期为 true。
     */
    fun isCacheDownloading(): Boolean =
        runCatching { CacheBook.isDownloadingContent() }.getOrDefault(false)

    /**
     * CacheManager.put 入口调用。
     * @return true 正常写入；false 表示当前处于离线缓存下载中，丢弃该段评缓存
     */
    fun onCachePut(key: String): Boolean {
        if (!isCommentKey(key)) return true
        if (isCacheDownloading()) return false
        commentKeys.add(key)
        recordPendingKey(key)
        return true
    }

    data class ScanResult(val count: Int, val sizeBytes: Long)

    /** 扫描当前存在的段评类缓存（数据库 + 本次运行登记） */
    fun scan(): ScanResult {
        val dbItems = runCatching { appDb.cacheDao.getAll() }.getOrDefault(emptyList())
            .filter { isCommentKey(it.key) }
        val keys = LinkedHashSet<String>()
        dbItems.forEach { keys.add(it.key) }
        synchronized(commentKeys) { keys.addAll(commentKeys) }
        keys.addAll(pendingKeys())
        var size = 0L
        dbItems.forEach { size += (it.value ?: "").toByteArray().size }
        return ScanResult(keys.size, size)
    }

    /** 一键清空段评类缓存，返回清理条数；不触碰正文缓存 */
    fun clearAll(): Int {
        val keys = LinkedHashSet<String>()
        synchronized(commentKeys) { keys.addAll(commentKeys) }
        keys.addAll(pendingKeys())
        runCatching {
            appDb.cacheDao.getAll().forEach {
                if (isCommentKey(it.key)) keys.add(it.key)
            }
        }
        keys.forEach { key ->
            runCatching { CacheManager.delete(key) }
        }
        commentKeys.clear()
        clearPendingKeys()
        return keys.size
    }

    /** 应用退出时自动清除段评类缓存（只删识别到的段评 key，不动正文缓存） */
    fun clearOnAppExit() {
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { clearAll() }
            runCatching { SegmentCommentCache.clearTempAll() }
        }
    }

    /**
     * 冷启动时兜底清理：上次进程被系统直接杀掉、没走退出回调时，
     * 把登记过但没清掉的段评类缓存清掉。没有登记记录时不扫描数据库，避免拖慢启动。
     */
    fun clearLeftoverOnStartup() {
        runCatching {
            if (pendingKeys().isNotEmpty()) {
                clearAll()
            }
        }
    }

    /**
     * WebView 弹窗关闭前清掉评论相关的网页本地存储：
     * 只删除名字带段评/章评/书评特征的 localStorage / sessionStorage 条目、
     * 以及同特征的 IndexedDB 库，其它 key（站点登录态等）一律不动。
     */
    const val WEBVIEW_COMMENT_STORAGE_CLEANUP_JS =
        "(function(){try{var re=/review|comment|pinglun|dianping|shuping|showcmt|para_?cmt|paragraph|段评|章评|书评/i;" +
            "var sts=[window.localStorage,window.sessionStorage];" +
            "for(var s=0;s<sts.length;s++){try{var st=sts[s];if(!st){continue;}var ks=[];" +
            "for(var i=0;i<st.length;i++){var k=st.key(i);if(k&&re.test(k)){ks.push(k);}}" +
            "for(var j=0;j<ks.length;j++){st.removeItem(ks[j]);}}catch(e){}}" +
            "try{if(window.indexedDB&&indexedDB.databases){indexedDB.databases().then(function(dbs){" +
            "for(var d=0;d<(dbs||[]).length;d++){var n=dbs[d]&&dbs[d].name;" +
            "if(n&&re.test(n)){try{indexedDB.deleteDatabase(n);}catch(e){}}}}).catch(function(){});}}catch(e){}" +
            "}catch(e){}})();"

    /** 在指定 WebView 当前页面执行评论类本地存储清理（失败静默） */
    fun cleanupWebViewCommentStorage(webView: WebView?) {
        if (webView == null) return
        runCatching { webView.evaluateJavascript(WEBVIEW_COMMENT_STORAGE_CLEANUP_JS, null) }
    }

    /**
     * 离线缓存任务开始 / 结束时调用：清掉此前阅读残留的段评类缓存，
     * 保证缓存任务期间和结束后缓存里都不留段评/章评/书评数据（只删匹配 key，不动正文文件）。
     */
    fun clearForCacheTask() {
        runCatching { clearAll() }
    }
}
