package io.legado.app.help.book

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.constant.EventBus
import io.legado.app.constant.PreferKey
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.BookSource
import io.legado.app.exception.ContentUnavailableException
import io.legado.app.help.LifecycleHelp
import io.legado.app.help.config.AppConfig
import io.legado.app.model.ReadBook
import io.legado.app.ui.book.read.ReadBookActivity
import io.legado.app.ui.widget.dialog.ContentCompareData
import io.legado.app.ui.widget.dialog.ContentCompareDialogFragment
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.legado.app.utils.getPrefBoolean
import io.legado.app.utils.getPrefInt
import io.legado.app.utils.getPrefString
import io.legado.app.utils.postEvent
import io.legado.app.utils.runOnUI
import io.legado.app.utils.putPrefBoolean
import io.legado.app.utils.putPrefInt
import io.legado.app.utils.putPrefString
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import splitties.init.appCtx
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * 正文缓存防覆盖保护。
 *
 * 规则：
 * 1. 已缓存的正文只有在阅读页主动「刷新」（手动刷新）或手动编辑时才允许被替换；
 *    书架刷新、简介页刷新、更新目录、自动更新等自动路径一律不允许覆盖已有正文。
 * 2. 手动刷新时不提前删除旧缓存：新正文先留在内存里校验，通过后才原子替换写入；
 *    校验不通过则丢弃新内容，旧正文原样保留，刷新失败不影响正常阅读。
 * 3. 校验项：新正文为空/过短、字数异常缩水、包含收费/订阅/会员解锁等提示、
 *    与当前章节对不上。可通过设置开关整体关闭校验（关闭后手动刷新直接替换）。
 * 4. 跳过规则（可多条，纯文本关键词或正则）：新正文命中任意一条时把本章当作「跳过」处理，
 *    不计为校验失败；已缓存章节保留旧正文，未缓存章节不写缓存、继续后续章节；
 *    适用于需登录书源返回「请登录」「VIP章节」等提示的情况。
 *    例外（看过即缓存）：阅读页点开的这一章本来没有缓存（非手动刷新）时，不管取到的是什么
 *    （命中跳过规则的提示文本、占位正文等）都直接写入缓存（开关 AppConfig.contentGuardCacheOnRead，默认开），
 *    免得每次点开都提示；预下载、离线缓存照旧不写。已有缓存永不在此路径被覆盖。
 *    跳过规则为空时行为与未加该功能前一致。
 */
object ContentCacheGuard {

    /** 手动刷新标记有效期（毫秒）。覆盖「刷新后续章节」「刷新全部」后再逐章打开的间隔 */
    private const val PENDING_TTL_MS = 24 * 60 * 60 * 1000L

    /** 待刷新的章节 key -> 过期时间戳 */
    private val pendingRefresh = ConcurrentHashMap<String, Long>()

    /** 离线缓存/批量缓存命中跳过规则（没写缓存）的章节：key -> 标记时间，由 CacheBook 取走计为「跳过」 */
    private val silentSkipped = ConcurrentHashMap<String, Long>()

    /** 跳过标记有效期（毫秒）：只跨 saveWithGuard → CacheBook 回调这一小段，防止异常路径残留误判 */
    private const val SILENT_SKIP_TTL_MS = 60 * 1000L

    /** 内置规则类型：用户自定义跳过规则为 ""；内置校验规则用下列常量区分，统一保存在同一个规则列表里 */
    const val BUILTIN_PAYWALL = "paywall"
    const val BUILTIN_ABNORMAL = "abnormal"
    const val BUILTIN_SHORT = "short"
    const val BUILTIN_SHRINK = "shrink"
    const val BUILTIN_CHAPTER = "chapter"

    /** 内置规则「已写入列表」标记（旧版布尔标记，保留兼容；现在以规则版本号为准） */
    private const val KEY_BUILTIN_SEEDED = "contentGuardBuiltinSeeded"

    /**
     * 规则列表存储版本：0/1 为旧版（GSON 反射写 JSON，正式包字段名被混淆，重启后读不出来）；
     * 2 为手工按固定字段名读写；3 为「异常占位」内置规则补充「正在转码中/请稍后重试」等占位提示
     */
    private const val KEY_RULES_VERSION = "contentGuardRulesVersion"
    private const val RULES_VERSION = 3

    /**
     * 内置：收费 / 订阅 / 会员解锁提示（只匹配明确的收费提示句式）。
     * 注意不要退化成单个词（如「充值」「书币」「购买」）——正常正文里出现这些词会被误判。
     * 该正则保存在规则列表里，用户可在「正文校验跳过规则」页查看、修改、停用或删除。
     */
    const val PAYWALL_REGEX =
        "请(先)?充值" +
            "|充值(后|即可|解锁|才能|方可|本章)" +
            "|(余额|书币)不足" +
            "|(本章|该章|此章)[^。！？\\n]{0,8}(付费|VIP|vip|会员|订阅|收费|购买)" +
            "|VIP(章节|会员|专享|内容)" +
            "|vip(章节|会员|专享|内容)" +
            "|付费(章节|阅读|解锁|内容|才能)" +
            "|(请|请先|请登录后)?订阅(本章|章节|后|解锁|即可)" +
            "|开通(会员|VIP|vip)" +
            "|成为(会员|VIP|vip)" +
            "|会员(解锁|专享|章节|才能)" +
            "|解锁(本章|章节|后续|全文)" +
            "|购买(本章|章节|后阅读|后继续|后可)" +
            "|章节(内容)?已加密|内容已加密|章节已下架|章节已屏蔽" +
            "|试读结束|付费才能阅读"

    /** 内置：明显的异常占位 / 错误提示文本（视为「无法获取正文」，而非校验失败） */
    const val ABNORMAL_REGEX =
        "获取正文失败|加载正文失败|目录已失效|章节不存在|内容加载失败|" +
            "请稍后再试|请稍后重试|正在转码中|正在手打中|请刷新重试|该章节暂不可读|无法获取正文"

    /** 规则版本 2 时的旧「异常占位」默认正则，2→3 升级时用来判断用户是否还保留默认内容 */
    private const val ABNORMAL_REGEX_V2 =
        "获取正文失败|加载正文失败|目录已失效|章节不存在|内容加载失败|" +
            "请稍后再试|正在手打中|请刷新重试|该章节暂不可读|无法获取正文"

    /**
     * 未缓存章节的占位兜底：短内容（<=300 字）命中这些词一律当作「没取到正文」，
     * 不写入缓存。不依赖规则页里的内置规则是否被停用/删除，也不受校验开关影响，
     * 避免书源返回的「正在转码中，请稍后再试」之类假正文被当成正文缓存下来。
     */
    private const val PLACEHOLDER_MAX_LEN = 300

    /** 判定占位脏缓存时允许读取的最大文件字节数（300 个汉字约 900 字节，留点余量） */
    private const val PLACEHOLDER_CACHE_MAX_BYTES = 2048L
    private val PLACEHOLDER_FALLBACK_REGEX = Regex(
        "正在转码中|转码中|正在手打中|请稍后再试|请稍后重试|请刷新重试|正在处理中|" +
            "内容加载失败|加载正文失败|获取正文失败|该章节暂不可读|无法获取正文|章节不存在|目录已失效"
    )

    /** 章节标题里的章节序号，如 第123章 / 第十二章 */
    private val CHAPTER_NO_REGEX = Regex("第\\s*([0-9]+|[零一二两三四五六七八九十百千万]+)\\s*[章节回卷]")

    /**
     * 一条校验规则。
     * - [builtin] 为空：用户自定义的「跳过规则」，新正文命中即跳过本章刷新（保留旧正文）；
     * - [builtin] 非空：内置校验规则，按类型（收费提示/异常占位/过短/缩水/章节不符）参与校验，
     *   同样可以在规则页查看、编辑、停用或删除，删掉后对应的内置判断就不再生效。
     */
    data class SkipRule(
        var pattern: String = "",
        var isRegex: Boolean = false,
        var builtin: String = "",
        var enabled: Boolean = true,
    )

    /** 首次使用（或旧版本升级）时写入列表的内置校验规则 */
    fun defaultBuiltinRules(): List<SkipRule> = listOf(
        SkipRule(pattern = PAYWALL_REGEX, isRegex = true, builtin = BUILTIN_PAYWALL),
        SkipRule(pattern = ABNORMAL_REGEX, isRegex = true, builtin = BUILTIN_ABNORMAL),
        SkipRule(
            pattern = "新正文过短/空白页（少于 100 字，或不足原正文一半）",
            builtin = BUILTIN_SHORT,
        ),
        SkipRule(
            pattern = "正文字数异常缩水（少于原正文 60%）",
            builtin = BUILTIN_SHRINK,
        ),
        SkipRule(
            pattern = "新正文声明的章节号与当前章节不一致",
            builtin = BUILTIN_CHAPTER,
        ),
    )

    /** 内置规则是否只做开关（模式由程序逻辑判断，不能编辑正则） */
    fun isToggleOnlyRule(rule: SkipRule): Boolean {
        return rule.builtin == BUILTIN_SHORT ||
            rule.builtin == BUILTIN_SHRINK ||
            rule.builtin == BUILTIN_CHAPTER
    }

    /** 校验结论：通过 / 命中跳过规则 / 无法获取正文 / 校验失败 */
    sealed class ValidateResult {
        object Pass : ValidateResult()
        data class Skip(val rule: String) : ValidateResult()
        data class Unavailable(val reason: String) : ValidateResult()
        data class Reject(val reason: String) : ValidateResult()
    }

    private fun key(book: Book, chapter: BookChapter): String = "${book.bookUrl}##${chapter.url}"

    /**
     * 手动编辑标记的辅助索引：书籍 + 章节序号 + 章节标题。
     * 书源更新目录换掉章节链接时，靠它仍能认出同一章曾被手动编辑过。
     */
    private fun titleKey(book: Book, chapter: BookChapter): String =
        "${book.bookUrl}##idx#${chapter.index}#${chapter.title}"

    // ---------------- 跳过规则（SharedPreferences 持久化，JSON 数组） ----------------

    /**
     * 读取全部规则（内置校验规则 + 用户自定义跳过规则，已去掉空白规则）。
     * 内置规则在首次读取时写入列表，之后一律以列表里的内容（含用户的编辑/开关/删除）为准。
     */
    fun getSkipRules(): List<SkipRule> {
        ensureBuiltinRulesSeeded()
        return parseRules(appCtx.getPrefString(PreferKey.contentGuardSkipRules))
    }

    /**
     * 规则列表 -> JSON 字符串。手工拼字段名（不走 GSON 反射）：
     * 正式包 R8 会改掉 SkipRule 的字段名，反射写出来的键名和读的时候对不上，重启后规则就全丢了。
     */
    private fun serializeRules(rules: List<SkipRule>): String {
        val arr = JsonArray()
        rules.filter { it.pattern.isNotBlank() }.forEach { r ->
            val o = JsonObject()
            o.addProperty("pattern", r.pattern)
            o.addProperty("isRegex", r.isRegex)
            o.addProperty("builtin", r.builtin)
            o.addProperty("enabled", r.enabled)
            arr.add(o)
        }
        return arr.toString()
    }

    /**
     * 解析规则列表 JSON。逐字段读取并给缺省值（旧版本存的只有 pattern/isRegex），
     * 避免 Gson 绕过构造器导致 enabled 变成 false、builtin 变成 null。
     */
    private fun parseRules(json: String?): List<SkipRule> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JsonParser.parseString(json).asJsonArray
            arr.mapNotNull { el ->
                runCatching {
                    val o = el.asJsonObject
                    fun str(name: String): String =
                        o.get(name)?.takeIf { !it.isJsonNull }?.asString ?: ""
                    fun bool(name: String, def: Boolean): Boolean =
                        o.get(name)?.takeIf { !it.isJsonNull }?.asBoolean ?: def
                    val pattern = str("pattern")
                    if (pattern.isBlank()) null
                    else SkipRule(
                        pattern = pattern,
                        isRegex = bool("isRegex", false),
                        builtin = str("builtin"),
                        enabled = bool("enabled", true),
                    )
                }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    /**
     * 首次使用（或从旧版本升级）把内置校验规则写入规则列表；写过一次后不再覆盖用户的修改。
     * 用版本号而不是布尔标记：旧正式包的反射 JSON 读不出来、却已经把「已写入」标记置上了，
     * 升到版本 2 时会重新补回内置规则并改写成固定字段名的 JSON。
     */
    private fun ensureBuiltinRulesSeeded() {
        runCatching {
            val version = appCtx.getPrefInt(KEY_RULES_VERSION, 0)
            if (version >= RULES_VERSION) return
            val stored = parseRules(appCtx.getPrefString(PreferKey.contentGuardSkipRules))
            // 2 -> 3：只把仍是旧默认内容的「异常占位」内置规则升级成新默认；用户删掉/改过的规则保持原样
            if (version >= 2) {
                var changed = false
                val upgraded = stored.map { rule ->
                    if (rule.builtin == BUILTIN_ABNORMAL && rule.pattern == ABNORMAL_REGEX_V2) {
                        changed = true
                        rule.copy(pattern = ABNORMAL_REGEX)
                    } else rule
                }
                if (changed) {
                    appCtx.putPrefString(
                        PreferKey.contentGuardSkipRules,
                        serializeRules(upgraded)
                    )
                }
                appCtx.putPrefInt(KEY_RULES_VERSION, RULES_VERSION)
                return
            }
            val merged = LinkedHashMap<String, SkipRule>()
            defaultBuiltinRules().forEach { merged[it.builtin] = it }
            // 旧版本里已存过的内置规则以存储的为准（旧默认「异常占位」正则顺带升级）
            stored.filter { it.builtin.isNotEmpty() }.forEach { rule ->
                merged[rule.builtin] =
                    if (rule.builtin == BUILTIN_ABNORMAL && rule.pattern == ABNORMAL_REGEX_V2) {
                        rule.copy(pattern = ABNORMAL_REGEX)
                    } else rule
            }
            // 用户自定义规则排在后面，保持原有顺序
            var userIdx = 0
            stored.filter { it.builtin.isEmpty() && it.pattern.isNotBlank() }.forEach {
                merged["user_${userIdx++}"] = it
            }
            appCtx.putPrefString(
                PreferKey.contentGuardSkipRules,
                serializeRules(merged.values.toList())
            )
            appCtx.putPrefBoolean(KEY_BUILTIN_SEEDED, true)
            appCtx.putPrefInt(KEY_RULES_VERSION, RULES_VERSION)
        }
    }

    /** 保存规则（内置与用户规则一起保存在同一个列表里） */
    fun saveSkipRules(rules: List<SkipRule>) {
        appCtx.putPrefString(
            PreferKey.contentGuardSkipRules,
            serializeRules(rules)
        )
        // 用户已手动保存过规则列表，之后不再自动补回内置规则（删掉的内置规则不会复活）
        runCatching {
            appCtx.putPrefBoolean(KEY_BUILTIN_SEEDED, true)
            appCtx.putPrefInt(KEY_RULES_VERSION, RULES_VERSION)
        }
    }

    /** 按规则匹配内容，返回命中的片段/关键词；未命中或不合法返回 null（非法正则忽略） */
    private fun SkipRule.match(content: String): String? {
        val p = pattern.trim()
        if (p.isEmpty()) return null
        return if (isRegex) {
            runCatching { Regex(p).find(content)?.value }.getOrNull()
        } else {
            if (content.contains(p)) p else null
        }
    }

    /** 新正文是否命中某条用户自定义的跳过规则（纯文本为包含匹配，正则为包含匹配；非法正则忽略） */
    fun matchSkipRule(content: String): SkipRule? {
        if (content.isEmpty()) return null
        for (rule in getSkipRules()) {
            if (rule.builtin.isNotEmpty() || !rule.enabled) continue
            if (rule.match(content) != null) return rule
        }
        return null
    }

    /** 「刷新全部」范围外扫描命中的一章：章节 + 命中的跳过规则（规则内容） */
    data class SkipScanHit(val chapter: BookChapter, val rule: String)

    /**
     * 「刷新全部章节」范围外扫描：不联网、不动任何缓存，只读各章已有缓存正文，
     * 用跳过规则（与未缓存章节判定跳过的是同一套规则）过一遍，找出会触发跳过规则的章节。
     * 不算卷、本地书（没有书源返回的缓存）和手动编辑过的章节（正文是用户自己的内容）。
     * @return Pair(实际扫到的已缓存章节数, 命中列表)
     */
    suspend fun scanSkipRuleHits(
        book: Book,
        chapters: List<BookChapter>,
    ): Pair<Int, List<SkipScanHit>> {
        val hits = ArrayList<SkipScanHit>()
        if (book.isLocal) return 0 to hits
        var scanned = 0
        for (chapter in chapters) {
            currentCoroutineContext().ensureActive()
            if (chapter.isVolume) continue
            if (isUserEdited(book, chapter)) continue
            val content = try {
                if (!BookHelp.hasContent(book, chapter)) continue
                BookHelp.getContent(book, chapter)
            } catch (e: Exception) {
                AppLog.put("扫描跳过规则：读取缓存失败 ${book.name} - ${chapter.title}", e)
                null
            } ?: continue
            if (content.isBlank()) continue
            scanned++
            matchSkipRule(content)?.let { rule ->
                hits.add(SkipScanHit(chapter, rule.pattern))
            }
        }
        return scanned to hits
    }

    /**
     * 判断取到的内容是不是根本不能当正文用（空白 / 占位提示，如「正在转码中，请稍后再试」）。
     * 返回非空原因即表示「未取到正文」：未缓存章节不写缓存、按取正文失败处理；已缓存章节保留旧正文。
     * 占位只看是否命中占位提示句式，不按字数少判断；且只对短内容（<=300 字）匹配，
     * 避免正常长正文里出现「请稍后再试」之类词被误判。
     */
    fun detectUnavailableContent(content: String): String? {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return "正文为空"
        // 按正文文字数判断长短（段评 img 内嵌数据不算），避免带大量段评标记的占位内容漏判
        if (ContentWordCount.count(content) > PLACEHOLDER_MAX_LEN) return null
        return matchPlaceholderHint(trimmed)
    }

    /** 按占位提示句式匹配（不涉及字数判断）；命中返回原因，未命中返回 null */
    private fun matchPlaceholderHint(text: String): String? {
        // 内置「异常占位」规则启用中时优先按它的匹配结果给原因
        getSkipRules().firstOrNull {
            it.builtin == BUILTIN_ABNORMAL && it.enabled
        }?.match(text)?.let { return "包含异常提示: $it" }
        // 兜底：规则被停用/删除或旧规则版本没覆盖到的占位提示
        PLACEHOLDER_FALLBACK_REGEX.find(text)?.let { return "包含异常提示: ${it.value}" }
        return null
    }

    /**
     * 判断已缓存的正文是否只是「占位正文」（文本命中「正在转码中/请稍后再试」等占位句式）。
     * 仅用于用户手动刷新时判断旧缓存是否有效；不按字数少判断，正常短章节（如 10 字的「开篇」）不算占位。
     * 只对短文本匹配，避免正常长正文里出现这些词被误判。
     */
    fun isPlaceholderContent(content: String?): Boolean {
        if (content.isNullOrBlank()) return false
        val trimmed = content.trim()
        if (ContentWordCount.count(content) > PLACEHOLDER_MAX_LEN) return false
        return matchPlaceholderHint(trimmed) != null
    }

    /**
     * 判断一个正文缓存文件是不是「占位正文」缓存（只在用户手动刷新时用）。
     * 只读小文件（占位提示最多 300 字），真实正文文件不会为了判定被整份读进来。
     */
    fun isPlaceholderCacheFile(file: File?): Boolean {
        if (file == null || !file.isFile) return false
        if (file.length() > PLACEHOLDER_CACHE_MAX_BYTES) return false
        val text = runCatching { file.readText() }.getOrNull() ?: return false
        return isPlaceholderContent(text)
    }

    /** 清空目录里该章的字数（占位脏缓存不算已下载，不应显示字数） */
    private fun clearCachedWordCount(book: Book, chapter: BookChapter) {
        if (chapter.wordCount.isNullOrEmpty()) return
        runCatching {
            appDb.bookChapterDao.upWordCount(book.bookUrl, chapter.url, "")
            chapter.wordCount = ""
        }
    }

    /**
     * 清掉该章的占位正文缓存文件（只在手动刷新确认旧缓存是占位正文时调用，绝不动正常正文）。
     * [verified] 为 true 表示调用方已确认该章旧内容就是占位正文（跳过读文件判定）。
     */
    private fun deletePlaceholderFile(book: Book, chapter: BookChapter, verified: Boolean): Boolean {
        val file = runCatching { BookHelp.getContentFile(book, chapter) }.getOrNull() ?: return false
        if (!verified && !isPlaceholderCacheFile(file)) return false
        val deleted = runCatching { file.delete() }.getOrDefault(false)
        if (deleted) {
            clearCachedWordCount(book, chapter)
            AppLog.put("手动刷新：已清理占位正文缓存: ${book.name} - ${chapter.title}")
        }
        return deleted
    }

    /**
     * 手动刷新时：该章旧缓存若是占位正文，删除文件、清空目录字数并刷新缓存清单，返回 true（按无旧正文处理）。
     * 本地书不参与（本地正文不是缓存）。只允许在用户手动刷新路径调用。
     */
    fun dropPlaceholderCacheIfNeeded(book: Book, chapter: BookChapter, verified: Boolean = false): Boolean {
        if (book.isLocal) return false
        val deleted = deletePlaceholderFile(book, chapter, verified)
        if (deleted) {
            CacheManifestHelper.refreshAsync(book)
        }
        return deleted
    }

    /**
     * 「刷新之后章节」专用：把指定章节的正文缓存整章清掉，让它们回到未缓存。
     * 手动编辑过的章节也照清（编辑版本、编辑标记、手动刷新标记一并清除，之后不会再被迁移/补回），
     * 同步清空目录里的缓存字数；最后刷新缓存清单。只删这些章节的正文缓存文件，不动其它章节的缓存，
     * 也不动目录与章节记录。本地书不参与。返回实际删掉缓存的章节数。
     */
    fun clearChapterCaches(book: Book, chapters: Collection<BookChapter>): Int {
        if (book.isLocal || chapters.isEmpty()) return 0
        val dir = runCatching { BookHelp.getCacheDir(book) }.getOrNull() ?: return 0
        val targetUrls = HashSet<String>().apply { chapters.forEach { add(it.url) } }
        // 不在清理范围内的章节对应的缓存文件名（当前名 + 清单里记的旧名）：清理时绝不碰
        val keepNames = HashSet<String>()
        runCatching {
            appDb.bookChapterDao.getChapterList(book.bookUrl).forEach {
                if (it.url !in targetUrls) keepNames.add(it.getFileName())
            }
        }
        val manifest = runCatching { CacheManifestHelper.read(book) }.getOrNull()
        val manifestByUrl = manifest?.chapters?.associateBy { it.url }.orEmpty()
        manifest?.chapters?.forEach { recorded ->
            if (recorded.url !in targetUrls) {
                runCatching {
                    keepNames.add(CacheManifestHelper.toChapter(recorded, book.bookUrl).getFileName())
                }
            }
        }
        var cleared = 0
        for (chapter in chapters) {
            runCatching {
                val names = HashSet<String>()
                names.add(chapter.getFileName())
                // 标题/序号被目录刷新改过：清单里记着缓存当时的文件名，那份也算这一章的缓存
                manifestByUrl[chapter.url]?.let { recorded ->
                    names.add(CacheManifestHelper.toChapter(recorded, book.bookUrl).getFileName())
                }
                names.removeAll(keepNames)
                var deleted = false
                names.forEach { name ->
                    val file = File(dir, name)
                    if (file.isFile && file.delete()) deleted = true
                    // 原子写入残留的临时文件一并清掉
                    val tmp = File(dir, "$name.tmp")
                    if (tmp.isFile && tmp.delete()) deleted = true
                }
                // 同序号、旧标题遗留的缓存文件（文件名以「序号-」开头）：只要不是其它章节在用的就一并清掉
                val prefix = "%05d-".format(chapter.index)
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && file.name.startsWith(prefix) && file.name !in keepNames) {
                        if (file.delete()) deleted = true
                    }
                }
                // 编辑标记、手动刷新标记、目录字数一并清掉：这一章回到未缓存，编辑版本不再保留
                clearUserEdited(book, chapter)
                cancelManualRefresh(book, chapter)
                clearCachedWordCount(book, chapter)
                if (deleted) cleared++
            }.onFailure {
                AppLog.put("清理章节缓存失败 ${book.name} ${chapter.title}", it)
            }
        }
        CacheManifestHelper.refreshAsync(book)
        return cleared
    }

    /** 是否已有缓存正文（只读判断，不清理任何缓存：看过的/已缓存的一律保留；手动编辑过的空白内容也算有） */
    fun hasUsableContent(book: Book, chapter: BookChapter): Boolean {
        if (isUserEdited(book, chapter) && readEditedContent(book, chapter) != null) {
            return true
        }
        return BookHelp.hasContent(book, chapter)
    }

    /**
     * 读取正文用于阅读加载：有缓存就原样返回（哪怕很短、哪怕内容像是占位提示，也不在这里删除），
     * 返回 null 表示本来就没有缓存。占位缓存的判定与清理只放在手动刷新路径。
     * 手动编辑过的章节返回编辑版本（内容为空也返回 ""，按编辑版本展示，不再去拉网络正文）。
     */
    fun readUsableContent(book: Book, chapter: BookChapter): String? {
        if (isUserEdited(book, chapter)) {
            val edited = readEditedContent(book, chapter)
            if (edited != null) return edited
            // 编辑标记还在但缓存文件已不存在（如手动清过单章缓存）：清掉残留标记按普通章节处理
            clearUserEdited(book, chapter)
        }
        return BookHelp.getContent(book, chapter)
    }

    // ---------------- 手动刷新标记 ----------------

    /** 标记某章为「手动刷新」：重新拉取正文并校验通过后才替换缓存 */
    fun markManualRefresh(book: Book, chapter: BookChapter) {
        pendingRefresh[key(book, chapter)] = System.currentTimeMillis() + PENDING_TTL_MS
    }

    fun markManualRefresh(book: Book, chapters: Collection<BookChapter>) {
        val expireAt = System.currentTimeMillis() + PENDING_TTL_MS
        chapters.forEach { pendingRefresh[key(book, it)] = expireAt }
    }

    /** 该章是否处于手动刷新待替换状态（过期自动失效） */
    fun isManualRefresh(book: Book, chapter: BookChapter): Boolean {
        val k = key(book, chapter)
        val expireAt = pendingRefresh[k] ?: return false
        if (expireAt < System.currentTimeMillis()) {
            pendingRefresh.remove(k)
            return false
        }
        return true
    }

    /** 放弃某章的手动刷新标记（如取正文失败已回退旧正文） */
    fun cancelManualRefresh(book: Book, chapter: BookChapter) {
        pendingRefresh.remove(key(book, chapter))
    }

    private fun consumeManualRefresh(book: Book, chapter: BookChapter) {
        pendingRefresh.remove(key(book, chapter))
    }

    // ---------------- 手动编辑过的章节（编辑版本优先于网络刷新） ----------------

    /** 手动编辑过的章节 key（进程内缓存）；持久化在独立 SharedPreferences 里，重启后仍有效 */
    private val editedChapters = ConcurrentHashMap<String, Boolean>()

    private fun editedPrefs() = appCtx.getSharedPreferences("content_guard_edited", Context.MODE_PRIVATE)

    /** 标记某章正文被用户手动编辑过（编辑/替换内容后调用；链接与 序号+标题 双索引） */
    fun markUserEdited(book: Book, chapter: BookChapter) {
        val primary = key(book, chapter)
        val secondary = titleKey(book, chapter)
        editedChapters[primary] = true
        editedChapters[secondary] = true
        runCatching {
            val set = HashSet(editedPrefs().getStringSet("edited", emptySet()) ?: emptySet())
            if (set.add(primary) or set.add(secondary)) {
                editedPrefs().edit().putStringSet("edited", set).apply()
            }
        }
    }

    /**
     * 该章是否被用户手动编辑过（编辑过的版本优先展示，不被刷新覆盖）。
     * 链接命中或「章节序号+标题」命中任一即算编辑过；后者命中时顺手把新链接写进标记（目录换链接后的迁移）。
     */
    fun isUserEdited(book: Book, chapter: BookChapter): Boolean {
        val primary = key(book, chapter)
        val secondary = titleKey(book, chapter)
        if (editedChapters[primary] == true || editedChapters[secondary] == true) {
            migrateEditedKeys(primary, secondary)
            return true
        }
        val hit = runCatching {
            val set = editedPrefs().getStringSet("edited", emptySet()) ?: emptySet()
            if (set.contains(primary)) {
                1
            } else if (set.contains(secondary)) {
                2
            } else {
                0
            }
        }.getOrDefault(0)
        if (hit == 0) return false
        editedChapters[primary] = true
        editedChapters[secondary] = true
        migrateEditedKeys(primary, secondary)
        return true
    }

    /** 确认命中后把两个索引都补进持久化集合（旧链接的标记随目录更新迁移到新链接） */
    private fun migrateEditedKeys(primary: String, secondary: String) {
        editedChapters[primary] = true
        editedChapters[secondary] = true
        runCatching {
            val set = HashSet(editedPrefs().getStringSet("edited", emptySet()) ?: emptySet())
            if (set.add(primary) or set.add(secondary)) {
                editedPrefs().edit().putStringSet("edited", set).apply()
            }
        }
    }

    /** 清除某章的手动编辑标记（用户确认用新正文覆盖，或缓存文件已不存在时） */
    fun clearUserEdited(book: Book, chapter: BookChapter) {
        val primary = key(book, chapter)
        val secondary = titleKey(book, chapter)
        editedChapters.remove(primary)
        editedChapters.remove(secondary)
        runCatching {
            val set = HashSet(editedPrefs().getStringSet("edited", emptySet()) ?: emptySet())
            if (set.remove(primary) or set.remove(secondary)) {
                editedPrefs().edit().putStringSet("edited", set).apply()
            }
        }
    }

    /** 某本书的缓存被整体清掉时，一并清掉这本书的编辑标记 */
    fun clearBookEdited(book: Book) {
        val prefix = "${book.bookUrl}##"
        editedChapters.keys.removeAll { it.startsWith(prefix) }
        runCatching {
            val set = HashSet(editedPrefs().getStringSet("edited", emptySet()) ?: emptySet())
            if (set.removeAll { it.startsWith(prefix) }) {
                editedPrefs().edit().putStringSet("edited", set).apply()
            }
        }
    }

    /** 全部缓存被清掉时，清掉所有编辑标记 */
    fun clearAllEdited() {
        editedChapters.clear()
        runCatching {
            editedPrefs().edit().remove("edited").apply()
        }
    }

    /** 读取手动编辑章节的原文：即使内容为空也返回 ""；缓存文件不存在返回 null */
    fun readEditedContent(book: Book, chapter: BookChapter): String? {
        return try {
            BookHelp.getContentRaw(book, chapter)
        } catch (e: Exception) {
            AppLog.put("读取手动编辑正文失败 ${book.name} ${chapter.title}", e)
            null
        }
    }

    /** 清掉某本书残留的手动刷新标记（如换源/删除书籍/退出阅读时） */
    fun clearBook(book: Book) {
        val prefix = "${book.bookUrl}##"
        pendingRefresh.keys.removeAll { it.startsWith(prefix) }
        silentSkipped.keys.removeAll { it.startsWith(prefix) }
    }

    /** 记下「这一章本轮命中跳过规则、没写缓存」（非阅读页路径用：不弹提示，交给 CacheBook 计为跳过） */
    private fun markSkipped(book: Book, chapter: BookChapter) {
        silentSkipped[key(book, chapter)] = System.currentTimeMillis()
    }

    /** 取走并清除某章的「跳过」标记；只有短时间内标记过的才算，避免异常路径残留误判为跳过 */
    fun consumeSkipped(book: Book, chapter: BookChapter): Boolean {
        val stamp = silentSkipped.remove(key(book, chapter)) ?: return false
        return System.currentTimeMillis() - stamp <= SILENT_SKIP_TTL_MS
    }

    /**
     * 正文拉取完成后的统一入口：
     * 返回最终应当用于展示的正文（校验通过为新正文；跳过/无法获取/校验失败/写入失败时返回旧缓存正文）。
     */
    suspend fun saveWithGuard(
        bookSource: BookSource,
        book: Book,
        bookChapter: BookChapter,
        newContent: String,
    ): String {
        val manual = isManualRefresh(book, bookChapter)
        if (manual) consumeManualRefresh(book, bookChapter)
        val oldFile = try {
            BookHelp.getContentFile(book, bookChapter)
        } catch (e: Exception) {
            null
        }
        // 用户手动编辑过的章节：编辑版本（含空白编辑）优先，不参与占位清理与正文校验。
        // 自动路径一律不覆盖、不弹窗；手动刷新时新正文非空且与编辑版本不同才弹对比窗由用户决定
        if (isUserEdited(book, bookChapter)) {
            val editedContent = readEditedContent(book, bookChapter)
            if (editedContent != null) {
                return handleEditedChapter(bookSource, book, bookChapter, newContent, editedContent, manual, oldFile)
            }
            // 编辑标记还在但缓存文件已不存在（如手动清过单章缓存）：清掉残留标记，按普通章节处理
            clearUserEdited(book, bookChapter)
        }
        var oldContent = try {
            BookHelp.getContent(book, bookChapter)
        } catch (e: Exception) {
            AppLog.put("读取旧正文缓存失败 ${book.name} ${bookChapter.title}", e)
            null
        }
        // 只有用户手动刷新时才判定旧缓存是不是占位正文（「正在转码中，请稍后再试…」等）：
        // 是占位正文则视作无有效旧正文，清掉这条脏缓存；其他自动路径一律原样保留，不删任何缓存
        if (manual && !book.isLocal && !oldContent.isNullOrBlank() && isPlaceholderContent(oldContent)) {
            AppLog.put("手动刷新：旧缓存为占位正文，按无有效旧正文处理: ${book.name} - ${bookChapter.title}")
            val dropped = dropPlaceholderCacheIfNeeded(book, bookChapter, verified = true)
            if (!dropped) {
                // 兜底：按 getContentFile 没删掉时也把这份占位文件清掉
                runCatching { oldFile?.delete() }
                clearCachedWordCount(book, bookChapter)
                CacheManifestHelper.refreshAsync(book)
            }
            oldContent = null
        }
        // 没有旧缓存：首次缓存。
        // 看过即缓存：正在阅读页点开的这一章本来就还没缓存（非手动刷新）时，不管取到的是什么——
        // 命中跳过规则的提示文本（「请登录」「VIP章节」等）、占位正文（「正在转码中…」等）——
        // 都直接写入缓存，免得每次点进这章都重新提示/失败（开关 AppConfig.contentGuardCacheOnRead，默认开）。
        // 预下载、离线缓存等其它路径仍按原规则：命中跳过规则不写，占位/空白按取正文失败处理。
        if (oldContent.isNullOrBlank()) {
            if (!manual && AppConfig.contentGuardCacheOnRead &&
                currentReadActivity(book, bookChapter) != null
            ) {
                // 这条路走得太频繁（每次点开未缓存章节都会命中），不写日志也不弹提示，安静写入即可
                if (!writeCache(bookSource, book, bookChapter, newContent)) {
                    AppLog.put("保存正文失败（无旧缓存可保留）: ${book.name} - ${bookChapter.title}")
                } else {
                    // 缓存清单平时只在缓存完成/删除等时机刷新，这里补一次，缓存管理页才能马上数到这一章
                    CacheManifestHelper.refreshAsync(book)
                }
                return newContent
            }
            // 命中跳过规则时按「跳过」处理——不写缓存、不报失败，继续后面的章节
            if (AppConfig.contentCacheGuard) {
                matchSkipRule(newContent)?.let { rule ->
                    AppLog.put("正文校验跳过（未缓存章节）: ${book.name} - ${bookChapter.title}，命中跳过规则: ${rule.pattern}")
                    if (currentReadActivity(book, bookChapter) != null) {
                        // 阅读页取当前章（关了「看过即缓存」时）：照旧提示
                        appCtx.toastOnUi("已跳过本章（命中跳过规则：${rule.pattern}），未写入缓存")
                    } else {
                        // 离线缓存/批量缓存/预下载：静默跳过，不写缓存也不弹提示；
                        // 记个标记，拉取完成后由 CacheBook 计为「跳过」而不是「成功」
                        markSkipped(book, bookChapter)
                    }
                    return newContent
                }
            }
            // 取到的是空白/占位正文（如「正在转码中，请稍后再试」）：不能写进缓存冒充正文，
            // 按取正文失败抛出去，由上层走失败回调结束加载态（页面显示「获取正文失败：<原因>」）；
            // 该章保持未下载，下次进入/刷新会重新拉取
            detectUnavailableContent(newContent)?.let { reason ->
                AppLog.put("未取到正常正文，不写缓存: ${book.name} - ${bookChapter.title}，原因: $reason")
                throw ContentUnavailableException("取正文失败：$reason")
            }
            if (!writeCache(bookSource, book, bookChapter, newContent)) {
                AppLog.put("保存正文失败（无旧缓存可保留）: ${book.name} - ${bookChapter.title}")
            }
            return newContent
        }
        // 非手动刷新：一律不覆盖已有正文，直接继续使用旧缓存正文
        if (!manual) {
            AppLog.put("已阻止自动更新覆盖缓存正文: ${book.name} - ${bookChapter.title}")
            alignOldFileIfTitleChanged(book, bookChapter, oldFile)
            return oldContent
        }
        // 手动刷新：校验开关关闭时直接接受；开启时按校验结果处理
        val validationEnabled = AppConfig.contentCacheGuard
        if (!validationEnabled) {
            return commitOrKeepOld(bookSource, book, bookChapter, newContent, oldContent, oldFile)
        }
        return when (val result = validate(oldContent, newContent, bookChapter.title)) {
            is ValidateResult.Pass -> {
                commitOrKeepOld(bookSource, book, bookChapter, newContent, oldContent, oldFile)
            }
            is ValidateResult.Skip -> {
                // 命中跳过规则：不算校验失败，跳过本章刷新，旧正文原样保留
                AppLog.put("正文校验跳过: ${book.name} - ${bookChapter.title}，命中跳过规则: ${result.rule}")
                appCtx.toastOnUi("已跳过本章刷新（命中跳过规则：${result.rule}），保留原正文")
                alignOldFileIfTitleChanged(book, bookChapter, oldFile)
                oldContent
            }
            is ValidateResult.Unavailable -> {
                // 无法获取正文（空白/异常占位）：同样跳过本章，旧正文原样保留；
                // 当前阅读页手动刷新时弹出对比窗口照实显示「未获取到正文」及原因（不允许用它覆盖）
                AppLog.put("正文无法获取，已跳过并保留原缓存: ${book.name} - ${bookChapter.title}，原因: ${result.reason}")
                val shown = showCompareIfCurrent(
                    book,
                    bookChapter,
                    oldContent,
                    newContent.takeIf { it.isNotBlank() },
                    result.reason,
                    allowOverwrite = false,
                )
                if (shown == null) {
                    appCtx.toastOnUi("本章无法获取正文（${result.reason}），已跳过并保留原正文")
                }
                alignOldFileIfTitleChanged(book, bookChapter, oldFile)
                oldContent
            }
            is ValidateResult.Reject -> {
                AppLog.put("正文校验未通过: ${book.name} - ${bookChapter.title}，原因: ${result.reason}")
                // 校验不通过不直接封死：阅读页当前章节的手动刷新弹出对比窗口（新旧正文都能看），
                // 由用户看完再决定「保留原正文」还是「仍然覆盖」
                val choice = showCompareIfCurrent(
                    book, bookChapter, oldContent, newContent, result.reason, allowOverwrite = true
                )
                if (choice == true) {
                    AppLog.put("用户确认覆盖缓存正文: ${book.name} - ${bookChapter.title}")
                    commitOrKeepOld(bookSource, book, bookChapter, newContent, oldContent, oldFile)
                } else {
                    AppLog.put("正文校验未通过，已保留原缓存: ${book.name} - ${bookChapter.title}")
                    if (choice == null) {
                        // 没弹窗（非当前阅读页）：轻提示，不改 ReadBook.msg，避免阅读页把整页正文替换成提示文字
                        appCtx.toastOnUi("刷新校验未通过，已保留原正文（${result.reason}）")
                    }
                    alignOldFileIfTitleChanged(book, bookChapter, oldFile)
                    oldContent
                }
            }
        }
    }

    /**
     * 校验未通过时弹出对比窗口，把新正文与旧正文一起摆出来让用户自己决定。
     * 只在「当前正在阅读的这本书的这一章」手动刷新时弹窗；其它情况（批量刷新后续章节、
     * 后台下载、界面已不在阅读页等）一律不弹窗。
     * @return null 表示没弹窗（非当前阅读页）；true 用户选了「仍然覆盖」；false 选了「保留原正文」
     */
    private suspend fun showCompareIfCurrent(
        book: Book,
        chapter: BookChapter,
        oldContent: String,
        newContent: String?,
        reason: String,
        allowOverwrite: Boolean,
        title: String? = null,
        newLabel: String? = null,
        oldLabel: String? = null,
        keepLabel: String? = null,
        overwriteLabel: String? = null,
    ): Boolean? {
        val activity = currentReadActivity(book, chapter) ?: return null
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Boolean?> { cont ->
                val data = ContentCompareData(
                    reason = reason,
                    newContent = newContent,
                    oldContent = oldContent,
                    allowOverwrite = allowOverwrite,
                    onResult = { overwrite ->
                        if (cont.isActive) cont.resume(overwrite)
                    },
                    title = title,
                    newLabel = newLabel,
                    oldLabel = oldLabel,
                    keepLabel = keepLabel,
                    overwriteLabel = overwriteLabel,
                )
                ContentCompareDialogFragment.show(activity, data)
            }
        }
    }

    /**
     * 手动编辑过的章节再次拉取到正文后的处理：
     * - 自动路径（书架刷新、简介页刷新、更新目录等）：不弹窗、不覆盖，继续用编辑版本；
     * - 手动刷新：新正文为空取不到 / 与编辑版本一致 → 不弹窗，继续用编辑版本；
     *   新正文非空且不同 → 当前阅读页弹「正文校验未通过」样式的对比窗（原因写「该章已被手动编辑」，
     *   预览与字数只算正文、不带段评），默认「保留原正文」，
     *   只有用户点了「仍然覆盖」且原子写入成功才替换并清掉编辑标记。
     */
    private suspend fun handleEditedChapter(
        bookSource: BookSource,
        book: Book,
        bookChapter: BookChapter,
        newContent: String,
        editedContent: String,
        manual: Boolean,
        oldFile: File?,
    ): String {
        if (!manual) {
            AppLog.put("章节为手动编辑内容，已保留编辑版本: ${book.name} - ${bookChapter.title}")
            alignOldFileIfTitleChanged(book, bookChapter, oldFile)
            return editedContent
        }
        if (newContent.isBlank() || newContent.trim() == editedContent.trim()) {
            AppLog.put("手动刷新：编辑章节未取到不同的新正文，已保留编辑版本: ${book.name} - ${bookChapter.title}")
            alignOldFileIfTitleChanged(book, bookChapter, oldFile)
            return editedContent
        }
        val reason = appCtx.getString(R.string.content_compare_edited_reason)
        val choice = showCompareIfCurrent(
            book = book,
            chapter = bookChapter,
            oldContent = editedContent,
            newContent = newContent,
            reason = reason,
            allowOverwrite = true,
        )
        if (choice == true) {
            if (writeCache(bookSource, book, bookChapter, newContent)) {
                clearUserEdited(book, bookChapter)
                removeOldTitleFile(book, bookChapter, oldFile)
                // 缓存清单平时只在缓存完成/删除等时机刷新，这里补一次，缓存管理页才能马上数到这一章
                CacheManifestHelper.refreshAsync(book)
                AppLog.put("用户确认用新正文覆盖手动编辑版本: ${book.name} - ${bookChapter.title}")
                return newContent
            }
            AppLog.put("写入新正文失败，已保留手动编辑版本: ${book.name} - ${bookChapter.title}")
            appCtx.toastOnUi("写入缓存失败，已保留你的编辑版本")
            alignOldFileIfTitleChanged(book, bookChapter, oldFile)
            return editedContent
        }
        AppLog.put("已保留手动编辑版本: ${book.name} - ${bookChapter.title}")
        alignOldFileIfTitleChanged(book, bookChapter, oldFile)
        return editedContent
    }

    /** 当前界面是否正在阅读这本书的这一章；是则返回宿主 Activity，否则 null */
    private fun currentReadActivity(book: Book, chapter: BookChapter): AppCompatActivity? {
        val activity = LifecycleHelp.getCurrentActivity() as? AppCompatActivity ?: return null
        if (activity.isFinishing || activity.isDestroyed) return null
        if (activity !is ReadBookActivity) return null
        if (ReadBook.book?.bookUrl != book.bookUrl || ReadBook.durChapterIndex != chapter.index) {
            return null
        }
        return activity
    }

    /**
     * 取正文失败（脚本报错/需登录/内容为空等）且没有弹出对比窗口时的提示；
     * 正在阅读当前章节手动刷新时用对比窗口显示「未获取到正文」及原因，否则仅 toast。
     */
    private fun showNoContentCompareIfCurrent(
        book: Book,
        chapter: BookChapter,
        oldContent: String,
        reason: String,
    ): Boolean {
        if (currentReadActivity(book, chapter) == null) return false
        runOnUI {
            val activity = currentReadActivity(book, chapter) ?: return@runOnUI
            ContentCompareDialogFragment.show(
                activity,
                ContentCompareData(
                    reason = reason,
                    newContent = null,
                    oldContent = oldContent,
                    allowOverwrite = false,
                    onResult = {},
                )
            )
        }
        return true
    }

    /**
     * 校验通过后原子写入缓存（临时文件 + 原子替换）；写入失败时旧正文一个字节都不动。
     * @return 最终用于展示的正文：写入成功为新正文，写入失败保留并返回旧正文
     */
    private fun commitOrKeepOld(
        bookSource: BookSource,
        book: Book,
        bookChapter: BookChapter,
        newContent: String,
        oldContent: String,
        oldFile: File?,
    ): String {
        if (writeCache(bookSource, book, bookChapter, newContent)) {
            removeOldTitleFile(book, bookChapter, oldFile)
            // 缓存清单平时只在缓存完成/删除等时机刷新，这里补一次，缓存管理页才能马上数到这一章
            CacheManifestHelper.refreshAsync(book)
            return newContent
        }
        // 写入失败（saveText 内部为临时文件 + 原子替换，失败时旧文件未被破坏、临时文件已清理）
        AppLog.put("写入正文缓存失败，已保留原正文: ${book.name} - ${bookChapter.title}")
        appCtx.toastOnUi("写入缓存失败，已保留原正文")
        alignOldFileIfTitleChanged(book, bookChapter, oldFile)
        return oldContent
    }

    /** 标题变动后新正文写在新文件名下：清掉旧标题留下的那份旧缓存，避免目录里同章残留两份 */
    private fun removeOldTitleFile(book: Book, bookChapter: BookChapter, oldFile: File?) {
        val newFile = File(BookHelp.getCacheDir(book), bookChapter.getFileName())
        if (oldFile != null && oldFile.absolutePath != newFile.absolutePath && oldFile.exists()) {
            runCatching { oldFile.delete() }
                .onFailure { AppLog.put("清理旧标题缓存文件失败 ${book.name} ${bookChapter.title}", it) }
        }
    }

    /** 原子写入正文缓存：BookHelp.saveText 先写同目录 .tmp 再原子 rename，失败清理临时文件且不动旧文件 */
    private fun writeCache(
        bookSource: BookSource,
        book: Book,
        bookChapter: BookChapter,
        content: String,
    ): Boolean {
        return try {
            BookHelp.saveText(book, bookChapter, content)
            postEvent(EventBus.SAVE_CONTENT, Pair(book, bookChapter))
            true
        } catch (e: Exception) {
            AppLog.put("保存正文失败 ${book.name} ${bookChapter.title}", e)
            false
        }
    }

    /**
     * 标题变动但保留旧正文时，把旧缓存文件改到当前章节对应的文件名下（正文内容不动），
     * 避免缓存清单刷新后按新标题找不到这份旧正文。
     */
    private fun alignOldFileIfTitleChanged(book: Book, bookChapter: BookChapter, oldFile: File?) {
        if (oldFile == null || !oldFile.exists()) return
        val target = File(oldFile.parentFile, bookChapter.getFileName())
        if (oldFile.absolutePath == target.absolutePath) return
        runCatching {
            if (!target.exists() && oldFile.renameTo(target)) {
                AppLog.put("章节标题变动，旧正文缓存随标题改名: ${book.name} - ${bookChapter.title}")
            }
        }.onFailure { AppLog.put("旧正文缓存改名失败 ${book.name} ${bookChapter.title}", it) }
    }

    /**
     * 取正文抛异常或返回空时的兜底（书源脚本报错、需要登录、内容为空等）：
     * 该章记为「跳过」，分类提示且不整本中断；有旧正文时原样保留、继续能看。
     * @return 旧正文；没有旧缓存时返回 null（由调用方沿用原有失败显示）
     */
    fun fallbackOnFetchError(book: Book, chapter: BookChapter, error: Throwable?): String? {
        val manual = isManualRefresh(book, chapter)
        if (manual) cancelManualRefresh(book, chapter)
        // 手动编辑过的章节：取正文失败（含新正文为空）不弹窗、不替换，继续用编辑版本
        if (isUserEdited(book, chapter)) {
            val editedContent = readEditedContent(book, chapter)
            if (editedContent != null) {
                AppLog.put(
                    "手动编辑章节取正文失败，已保留编辑版本: ${book.name} - ${chapter.title}，原因: ${describeFetchError(error)}"
                )
                alignOldFileIfTitleChanged(book, chapter, try {
                    BookHelp.getContentFile(book, chapter)
                } catch (e: Exception) {
                    null
                })
                return editedContent
            }
            clearUserEdited(book, chapter)
        }
        var oldContent = try {
            BookHelp.getContent(book, chapter)
        } catch (e: Exception) {
            null
        }
        // 只在手动刷新时：旧缓存是占位正文则清掉这条脏缓存，按无有效旧正文处理；
        // 正常旧正文（哪怕只有 10 字）一律保留，绝不因为取正文失败/为空/字数少而删除
        if (manual && !book.isLocal && !oldContent.isNullOrBlank() && isPlaceholderContent(oldContent)) {
            dropPlaceholderCacheIfNeeded(book, chapter, verified = true)
            oldContent = null
        }
        if (oldContent.isNullOrBlank()) return null
        val raw = describeFetchError(error)
        val hint = classifyFetchError(raw)
        val hintText = if (hint != null) "（$hint）" else ""
        AppLog.put("正文校验跳过（获取正文失败$hintText）: ${book.name} - ${chapter.title}，原因: $raw")
        if (manual) {
            // 与参考提示一致：刷新失败：<错误信息>，已保留原正文；
            // 正在阅读当前章节时用对比窗口显示「未获取到正文」及原因
            val shown = showNoContentCompareIfCurrent(
                book,
                chapter,
                oldContent,
                "取正文失败$hintText：$raw",
            )
            if (!shown) {
                appCtx.toastOnUi("刷新失败$hintText：$raw，已保留原正文")
            }
        }
        return oldContent
    }

    private fun describeFetchError(error: Throwable?): String {
        if (error == null) return "内容为空"
        val msg = error.localizedMessage?.trim().orEmpty()
        return msg.ifEmpty { error.javaClass.simpleName }
    }

    /** 把取正文失败原因归类成一句中文提示（无法归类时返回 null） */
    private fun classifyFetchError(raw: String): String? {
        val lower = raw.lowercase()
        return when {
            raw.contains("登录") || lower.contains("login") || lower.contains("unauthorized") ||
                lower.contains("401") -> "需要登录"
            lower.contains("403") || lower.contains("forbidden") -> "访问被拒绝，可能需要登录"
            lower.contains("timeout") || lower.contains("timed out") || raw.contains("超时") -> "网络超时"
            lower.contains("unknownhost") || lower.contains("unable to resolve") ||
                lower.contains("connect") || lower.contains("network") ||
                lower.contains("ssl") || lower.contains("socket") -> "网络异常"
            raw.contains("内容为空") || lower.contains("content is empty") ->
                "正文为空，可能需要登录或书源失效"
            lower.contains("syntaxerror") || lower.contains("typeerror") ||
                lower.contains("referenceerror") || lower.contains("ecmaerror") ||
                lower.contains("script") || lower.contains("undefined") ||
                lower.contains("is not a function") || lower.contains("null") ||
                lower.contains("cannot read") -> "书源脚本出错，可能需要登录"
            else -> null
        }
    }

    /**
     * 校验新正文是否可以替换旧正文。
     * 返回 [ValidateResult.Pass] 表示通过；[ValidateResult.Skip] 表示命中跳过规则；
     * [ValidateResult.Unavailable] 表示取到的内容无法当正文用（空白/异常占位）；
     * [ValidateResult.Reject] 表示校验失败（收费提示、字数异常缩水、章节对不上等）。
     */
    fun validate(oldContent: String, newContent: String, chapterTitle: String): ValidateResult {
        // 校验开关关闭：完全不做校验，直接放行（关闭后手动刷新直接替换缓存）
        if (!AppConfig.contentCacheGuard) return ValidateResult.Pass
        val rules = getSkipRules()
        // 1) 用户自定义跳过规则优先：命中即按「跳过」处理，不计为校验失败
        for (rule in rules) {
            if (rule.builtin.isNotEmpty() || !rule.enabled) continue
            rule.match(newContent)?.let { return ValidateResult.Skip(rule.pattern) }
        }
        // 内置规则统一从这份可编辑列表读取：停用或删除某条内置规则，对应判断立即失效
        val builtin = HashMap<String, SkipRule>()
        for (rule in rules) {
            if (rule.builtin.isNotEmpty() && rule.enabled) builtin.putIfAbsent(rule.builtin, rule)
        }
        val newTrim = newContent.trim()
        // 新正文为空永远不接受（空内容没有覆盖价值，属于「无法获取正文」）
        if (newTrim.isEmpty()) return ValidateResult.Unavailable("新正文为空")
        // 字数只统计真正正文文字：旧/新正文里的段评 img、内嵌 SVG/JSON/脚本、HTML 标签都不计入，
        // 避免旧缓存因带段评数据显得很大，把正常新正文误判成「字数异常缩水」
        val oldLen = ContentWordCount.count(oldContent)
        val newLen = ContentWordCount.count(newContent)
        // 异常占位/错误提示：属于「无法获取正文」，与校验失败区分开
        builtin[BUILTIN_ABNORMAL]?.match(newTrim)?.let {
            return ValidateResult.Unavailable("包含异常提示: $it")
        }
        // 收费/订阅/会员解锁提示（只匹配明确的收费提示句式，正则可在规则页修改）
        builtin[BUILTIN_PAYWALL]?.match(newTrim)?.let {
            return ValidateResult.Reject("包含收费提示: $it")
        }
        // 过短 / 空白页
        if (builtin[BUILTIN_SHORT] != null) {
            if (oldLen >= 300) {
                if (newLen < 100) return ValidateResult.Reject("新正文过短")
            } else if (oldLen >= 50 && newLen * 2 < oldLen) {
                return ValidateResult.Reject("正文字数异常缩水（原 $oldLen 字，新 $newLen 字）")
            }
        }
        // 字数异常缩水
        if (builtin[BUILTIN_SHRINK] != null) {
            if (oldLen >= 300 && newLen < oldLen * 0.6) {
                return ValidateResult.Reject("正文字数异常缩水（原 $oldLen 字，新 $newLen 字）")
            }
        }
        // 对不上当前章节：只在正文开头一行「明确声明」为另一个章节号时才判不匹配
        // （正文里没写章节号、或只是句子里顺带提到「第X章」一律视为通过，避免误杀正常正文）
        if (builtin[BUILTIN_CHAPTER] != null) {
            val titleNo = parseChapterNo(chapterTitle)
            if (titleNo != null) {
                val contentNo = parseDeclaredChapterNo(newTrim)
                if (contentNo != null && contentNo != titleNo) {
                    return ValidateResult.Reject("新正文与当前章节不匹配（章节 $titleNo，正文 $contentNo）")
                }
            }
        }
        return ValidateResult.Pass
    }

    /** 正文行首的章节标题声明，如「第12章 xxx」「第十二回」 */
    private val DECLARED_CHAPTER_REGEX =
        Regex("^第\\s*([0-9]+|[零一二两三四五六七八九十百千万]+)\\s*[章节回](?:[\\s:：、.．,，\\-—]|$)")

    /**
     * 识别正文开头（前两行非空内容）是否以章节标题行开头，是则返回声明的章节号，否则返回 null。
     * 只有整行以「第N章/节/回」起头才认定是正文自带的章节号；句中出现的「第N章」不算。
     */
    private fun parseDeclaredChapterNo(content: String): Int? {
        val headLines = content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(2)
            .toList()
        for (line in headLines) {
            val match = DECLARED_CHAPTER_REGEX.find(line) ?: continue
            return parseNo(match.groupValues[1])
        }
        return null
    }

    private fun parseChapterNo(title: String): Int? {
        val match = CHAPTER_NO_REGEX.find(title) ?: return null
        return parseNo(match.groupValues[1])
    }

    private fun parseNo(text: String): Int? {
        if (text.isEmpty()) return null
        if (text.all { it.isDigit() }) return text.toIntOrNull()
        val digits = mapOf(
            '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
            '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9,
        )
        var total = 0
        var section = 0
        var number = 0
        for (c in text) {
            when (c) {
                '十' -> {
                    section += (if (number == 0) 1 else number) * 10
                    number = 0
                }
                '百' -> {
                    section += (if (number == 0) 1 else number) * 100
                    number = 0
                }
                '千' -> {
                    section += (if (number == 0) 1 else number) * 1000
                    number = 0
                }
                '万' -> {
                    total += (section + number) * 10000
                    section = 0
                    number = 0
                }
                else -> number = digits[c] ?: return null
            }
        }
        return total + section + number
    }
}
