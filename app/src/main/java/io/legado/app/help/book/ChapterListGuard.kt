package io.legado.app.help.book

import io.legado.app.constant.AppLog
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter

/**
 * 目录坍缩保护。
 *
 * 书源失效时有时会把整本书的目录解析成极少章节（例如只剩一章「正文」）。
 * 更新目录时对比新旧章节数量，若变动幅度明显异常（坍缩），则拒绝使用新目录，
 * 继续沿用数据库里的旧目录与书籍目录信息，避免已缓存正文失去对应章节。
 */
object ChapterListGuard {

    /** 旧目录少于该数量时不做保护（新书/短篇） */
    private const val MIN_OLD_COUNT = 5

    /** 新目录不足旧目录的这个比例，且减少量达到阈值，才判定为异常坍缩 */
    private const val COLLAPSE_RATIO = 0.5

    /** 至少减少这么多章才判定坍缩，避免小幅修正目录被误伤 */
    private const val MIN_DROP_COUNT = 5

    /**
     * 检查新目录是否异常坍缩；若坍缩，返回旧目录（已还原书籍目录信息），否则返回 null。
     *
     * 注意：会先恢复 book 上的 totalChapterNum / latestChapterTitle / durChapterTitle，
     * 防止调用方把被污染的新目录信息写回数据库。
     */
    fun checkAndFallback(book: Book, newList: List<BookChapter>): List<BookChapter>? {
        val oldList = appDb.bookChapterDao.getChapterList(book.bookUrl)
        if (!isCollapsed(oldList, newList)) return null
        AppLog.put(
            "检测到目录异常坍缩（旧 ${oldList.size} 章 -> 新 ${newList.size} 章），已拒绝覆盖，沿用旧目录: ${book.name}"
        )
        restoreBookInfo(book, oldList)
        return oldList
    }

    fun isCollapsed(oldList: List<BookChapter>, newList: List<BookChapter>): Boolean {
        val oldCount = oldList.size
        val newCount = newList.size
        if (oldCount < MIN_OLD_COUNT) return false
        if (newCount <= 1) return true
        val drop = oldCount - newCount
        return drop >= MIN_DROP_COUNT && newCount < oldCount * COLLAPSE_RATIO
    }

    private fun restoreBookInfo(book: Book, oldList: List<BookChapter>) {
        if (oldList.isEmpty()) return
        book.totalChapterNum = oldList.size
        book.latestChapterTitle = oldList.last().title
        book.durChapterTitle = oldList.getOrElse(book.durChapterIndex) { oldList.last() }.title
    }
}
