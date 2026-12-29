package io.legado.app.help.storage

import android.content.SharedPreferences
import io.legado.app.R
import io.legado.app.constant.AppConst
import io.legado.app.constant.PreferKey
import io.legado.app.utils.FileUtils
import io.legado.app.utils.GSON
import io.legado.app.utils.defaultSharedPreferences
import io.legado.app.utils.fromJsonObject
import splitties.init.appCtx

/**
 * 备份配置管理类
 * 
 * 管理备份和恢复时的配置忽略规则，用于：
 * - 控制哪些配置项不参与备份/恢复
 * - 用户可自定义忽略特定配置
 * 
 * 配置忽略分为两类：
 * 1. 自动忽略：固定不备份的配置（如备份路径、设备名等）
 * 2. 用户忽略：用户可选择忽略的配置（如阅读配置、主题配置等）
 * 
 * 忽略配置存储在 restoreIgnore.json 文件中
 */
@Suppress("ConstPropertyName")
object BackupConfig {

    /** 忽略配置文件路径 */
    private val ignoreConfigPath = FileUtils.getPath(appCtx.filesDir, "restoreIgnore.json")

    /** 忽略配置映射表，key为配置项，value为是否忽略 */
    val ignoreConfig: HashMap<String, Boolean> by lazy {
        val file = FileUtils.createFileIfNotExist(ignoreConfigPath)
        val json = file.readText()
        val map = GSON.fromJsonObject<HashMap<String, Boolean>>(json).getOrNull() ?: hashMapOf()
        // 旧版只有一项「是否忽略线程数」(threadCount)：同步展开为三项（已单独设过的不覆盖）
        map.remove(PreferKey.threadCount)?.let { ignored ->
            if (!map.containsKey(PreferKey.updateThreadCount)) {
                map[PreferKey.updateThreadCount] = ignored
            }
            if (!map.containsKey(PreferKey.searchThreadCount)) {
                map[PreferKey.searchThreadCount] = ignored
            }
            if (!map.containsKey(PreferKey.downloadThreadCount)) {
                map[PreferKey.downloadThreadCount] = ignored
            }
        }
        map
    }

    // ==================== 配置项Key常量 ====================

    /** 阅读配置忽略Key */
    private const val readConfigKey = "readConfig"

    /** 主题模式忽略Key */
    private const val themeConfigKey = "themeConfig"

    /** 封面配置忽略Key */
    private const val coverConfigKey = "coverConfig"

    /** 本地书籍忽略Key */
    private const val localBookKey = "localBook"

    /** 书籍缓存备份Key */
    private const val bookCacheKey = "bookCache"

    // ==================== 用户可配置忽略项 ====================

    /** 用户可配置忽略的配置Key列表 */
    val ignoreKeys = arrayOf(
        readConfigKey,
        PreferKey.themeMode,
        themeConfigKey,
        coverConfigKey,
        PreferKey.bookshelfLayout,
        PreferKey.showRss,
        PreferKey.updateThreadCount,
        PreferKey.searchThreadCount,
        PreferKey.downloadThreadCount,
        localBookKey,
        bookCacheKey
    )

    /** 用户可配置忽略的配置标题列表（用于UI显示） */
    val ignoreTitle = arrayOf(
        appCtx.getString(R.string.read_config),
        appCtx.getString(R.string.theme_mode),
        appCtx.getString(R.string.theme_config),
        appCtx.getString(R.string.cover_config),
        appCtx.getString(R.string.bookshelf_layout),
        appCtx.getString(R.string.show_rss),
        appCtx.getString(R.string.update_thread_count),
        appCtx.getString(R.string.search_thread_count),
        appCtx.getString(R.string.download_thread_count),
        appCtx.getString(R.string.local_book),
        appCtx.getString(R.string.book_cache)
    )

    // ==================== 自动忽略项 ====================

    /**
     * 自动忽略的SharedPreferences Key列表
     * 这些配置项固定不参与备份/恢复
     */
    private val ignorePrefKeys = arrayOf(
        PreferKey.defaultCover,
        PreferKey.defaultCoverDark,
        PreferKey.backupPath,
        PreferKey.defaultBookTreeUri,
        PreferKey.webDavDeviceName,
        PreferKey.launcherIcon,
        PreferKey.bitmapCacheSize,
        PreferKey.webServiceWakeLock,
        PreferKey.readAloudWakeLock,
        PreferKey.audioPlayWakeLock,
        PreferKey.backupPassword,
    )

    /**
     * 高亮规则相关的 SharedPreferences Key 列表。
     *
     * 新版备份通过 highlightRule.json 独立备份恢复高亮规则，
     * 默认不让 config.xml 处理这些键以避免覆盖。
     * 但恢复旧备份（没有 highlightRule.json）时，需要允许 config.xml 恢复这些键。
     */
    val highlightRulePrefKeys = arrayOf(
        PreferKey.highlightRuleDialog,
        PreferKey.highlightRuleBookTitle,
        PreferKey.highlightRuleBracketNote,
        PreferKey.highlightRuleItems,
        PreferKey.highlightRuleGroups,
        PreferKey.highlightRuleCurrentGroup
    )

    // ==================== 分类配置Key ====================

    /** 阅读相关配置Key列表 */
    private val readPrefKeys = arrayOf(
        PreferKey.readStyleSelect,
        PreferKey.comicStyleSelect,
        PreferKey.shareLayout,
        PreferKey.hideStatusBar,
        PreferKey.hideNavigationBar,
        PreferKey.autoReadSpeed,
        PreferKey.clickActionTL,
        PreferKey.clickActionTC,
        PreferKey.clickActionTR,
        PreferKey.clickActionML,
        PreferKey.clickActionMC,
        PreferKey.clickActionMR,
        PreferKey.clickActionBL,
        PreferKey.clickActionBC,
        PreferKey.clickActionBR
    )

    /** 主题相关配置Key列表 */
    private val themePrefKeys = arrayOf(
        PreferKey.cPrimary,
        PreferKey.cAccent,
        PreferKey.cBackground,
        PreferKey.cBBackground,
        PreferKey.bgImage,
        PreferKey.bgImageBlurring,
        PreferKey.tNavBar,
        PreferKey.cNPrimary,
        PreferKey.cNAccent,
        PreferKey.cNBackground,
        PreferKey.cNBBackground,
        PreferKey.bgImageN,
        PreferKey.bgImageNBlurring,
        PreferKey.tNavBarN
    )

    /** 封面相关配置Key列表 */
    private val coverPrefKeys = arrayOf(
        PreferKey.useDefaultCover,
        PreferKey.loadCoverOnlyWifi,
        PreferKey.loadCoverHighQuality,
        PreferKey.bookCoverShadow,
        PreferKey.coverShowName,
        PreferKey.coverShowAuthor,
        PreferKey.coverShowNameN,
        PreferKey.coverShowAuthorN
    )

    /**
     * 判断配置Key是否不应该被忽略
     *
     * 检查逻辑：
     * 1. 是否在自动忽略列表中（始终忽略）
     * 2. 是否在用户忽略列表中（根据用户配置）
     *
     * @param key SharedPreferences配置Key
     * @return true表示应该备份/恢复，false表示应该忽略
     */
    fun keyIsNotIgnore(key: String, allowHighlightKeys: Boolean = false): Boolean {
        // 高亮规则键：默认忽略（由 highlightRule.json 独立处理），
        // 仅在恢复旧备份（无 highlightRule.json）时允许通过 config.xml 恢复
        if (!allowHighlightKeys && highlightRulePrefKeys.contains(key)) return false
        if (ignorePrefKeys.contains(key)) return false

        return when {
            ignoreReadConfig && readPrefKeys.contains(key) -> false
            ignoreThemeConfig && themePrefKeys.contains(key) -> false
            ignoreCoverConfig && coverPrefKeys.contains(key) -> false
            PreferKey.themeMode == key && ignoreThemeMode -> false
            // 书架布局相关配置统一处理
            (PreferKey.bookshelfLayout == key || PreferKey.folderLayout == key || PreferKey.bookLayout == key) && ignoreBookshelfLayout -> false
            PreferKey.showRss == key && ignoreShowRss -> false
            ignoreUpdateThreadCount && PreferKey.updateThreadCount == key -> false
            ignoreSearchThreadCount && PreferKey.searchThreadCount == key -> false
            ignoreDownloadThreadCount && PreferKey.downloadThreadCount == key -> false
            else -> true
        }
    }

    // ==================== 忽略配置属性 ====================

    /** 是否忽略阅读配置 */
    val ignoreReadConfig: Boolean
        get() = ignoreConfig[readConfigKey] == true

    /** 是否忽略主题模式 */
    private val ignoreThemeMode: Boolean
        get() = ignoreConfig[PreferKey.themeMode] == true

    /** 是否忽略主题配置 */
    private val ignoreThemeConfig: Boolean
        get() = ignoreConfig[themeConfigKey] == true

    /** 是否忽略封面配置 */
    private val ignoreCoverConfig: Boolean
        get() = ignoreConfig[coverConfigKey] == true

    /** 是否忽略书架布局 */
    private val ignoreBookshelfLayout: Boolean
        get() = ignoreConfig[PreferKey.bookshelfLayout] == true

    /** 是否忽略RSS显示 */
    private val ignoreShowRss: Boolean
        get() = ignoreConfig[PreferKey.showRss] == true

    /** 是否忽略更新线程数 */
    private val ignoreUpdateThreadCount: Boolean
        get() = ignoreConfig[PreferKey.updateThreadCount] == true

    /** 是否忽略搜索线程数 */
    private val ignoreSearchThreadCount: Boolean
        get() = ignoreConfig[PreferKey.searchThreadCount] == true

    /** 是否忽略下载线程数 */
    private val ignoreDownloadThreadCount: Boolean
        get() = ignoreConfig[PreferKey.downloadThreadCount] == true

    /**
     * 旧版备份兼容：旧备份里只有 threadCount 一个线程键，
     * 恢复时按旧值回填三个新线程设置（用户单独勾选了忽略的那项不回填，按各自范围夹紧）。
     */
    fun putLegacyThreadCount(edit: SharedPreferences.Editor, legacy: Int) {
        if (!ignoreUpdateThreadCount) {
            edit.putInt(
                PreferKey.updateThreadCount,
                legacy.coerceIn(1, AppConst.MAX_UPDATE_THREAD)
            )
        }
        if (!ignoreSearchThreadCount) {
            edit.putInt(
                PreferKey.searchThreadCount,
                legacy.coerceIn(1, AppConst.MAX_SEARCH_THREAD)
            )
        }
        if (!ignoreDownloadThreadCount) {
            edit.putInt(
                PreferKey.downloadThreadCount,
                legacy.coerceIn(1, AppConst.MAX_DOWNLOAD_THREAD)
            )
        }
    }

    /** 是否忽略本地书籍 */
    val ignoreLocalBook: Boolean
        get() = ignoreConfig[localBookKey] == true

    /** 是否忽略书籍缓存备份 */
    val ignoreBookCache: Boolean
        get() = ignoreConfig[bookCacheKey] == true

    /**
     * 保存忽略配置到文件
     * 将当前的忽略配置序列化为JSON并写入文件
     */
    fun saveIgnoreConfig() {
        val json = GSON.toJson(ignoreConfig)
        FileUtils.createFileIfNotExist(ignoreConfigPath).writeText(json)
    }

}
