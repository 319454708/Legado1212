# 阅读·Q 相对上游改动总清单（截至 2026-12-29 发布版）

- 上游基线：`Suml-1/Legado_Max` commit `f89243f4b1ebb7b6713d22eb8fb18259054e72db`（2026-12-23，`fix(分享导入): 分享规则源时由系统分享面板选择搜索或导入`）；仓库中标签 `upstream-base-f89243f` 指向该提交，可直接 `git diff upstream-base-f89243f..main` 查看全部差异
- 本仓库：`319454708/Legado1212`
- 差异补丁：`docs/upstream-sync/patch/legado-q_vs_upstream-f89243f4b1.patch`（`git diff upstream-base-f89243f..main`，不含补丁文件自身与构建产物）
- 核对方式：逐个文件 `git diff` 对照上游 `f89243f4b1`，并在 2026-12-28、2026-12-29 发布前复核了工作区全部改动
- 同步上游时的底线：按本清单逐项迁移合并，**不得覆盖**下面列出的阅读·Q 既有改动（菜单新增项、段评/评论缓存控制、正文缓存防覆盖保护、目录坍缩保护、只认自有 Release 的更新检测、主体版/共存版差异化逻辑、滑块确认与发现页/简介页布局调整等）

---

## 1. 菜单 / 界面新增或修改项

### 1.1 书架页右上角菜单（`res/menu/main_bookshelf.xml`、`BaseBookshelfFragment.kt`）
- **日志**（`menu_log`）：打开应用日志弹窗 `AppLogDialog`（上游原有，保留）；排在「正文校验」上方。
- **正文校验**（`menu_content_cache_guard`）：可勾选项，点击直接切换 `AppConfig.contentCacheGuard`（不弹确认、不清缓存），并 toast「已开启/已关闭」。与阅读页、简介页、设置页共用同一个开关值；位于菜单最后（「日志」下方）。
- **评论清理入口已移除**：2026-12-28 起书架菜单不再有 `menu_clear_comment_cache`「评论清理」项，`BaseBookshelfFragment.kt` 里的点击处理与 `CommentCacheDialogFragment` import 一并删除。段评/章评/书评缓存的扫描清理入口仍保留在「存储管理 → 缓存管理」右上角段评图标（`CacheManageScreen.kt` → `CommentCacheDialog`），`CommentCacheDialogFragment`、`CommentCacheControl` 等缓存控制逻辑未删。
- **左侧原版 12 个菜单图标（已恢复）**：搜索 `ic_search`、更新目录 `ic_refresh_black_24dp`、添加本地 `ic_add`、网络导入 `ic_add`、添加网址 `ic_add_online`、书架管理 `ic_arrange`、缓存/下载 `ic_download_line`、分组管理 `ic_groups`、标签管理 `ic_bookmark`、布局 `ic_view_quilt`、导出 `ic_export`、导入 `ic_import`；日志 `ic_cfg_about`。右侧「正文校验」保持无图标（可勾选项）。菜单末尾顺序：`… → 导入书籍 → 日志 → 正文校验`。

### 1.2 阅读页（`res/menu/book_read.xml`、`ReadBookActivity.kt`、`ReadBookViewModel.kt`）
- 菜单新增 **正文校验** 开关（同 `contentCacheGuard`），位于菜单末尾「帮助」上方；「日志」与「正文校验」已对调，顺序为 `… → 高亮规则配置 → 日志 → 正文校验 → 帮助`。
- 手动刷新不再清空当前屏幕显示「加载中」，新正文校验通过才替换；原逻辑见第 6 节。
- 状态栏图标深浅修复：按背景图平均色判断深浅，纯白图不再溢出误判；「深色状态栏图标」开关打开时强制深色；换背景图、切换样式弹窗时立即刷新（`BaseReadBookActivity.kt`、`BitmapUtils.kt`）。
- 段评气泡角标数字超过 99 时显示 **99+**（`ParagraphBubbleRenderer.kt`）。

### 1.3 书籍简介页（`BookInfoActivity.kt`、`activity_book_info.xml`、`layout-land/activity_book_info.xml`、`SoftCapsuleTextView.kt`、`BookCacheRangeDialog.kt`、`menu/book_info.xml`）
- 底栏改为三个胶囊按钮 **加入书架 → 离线缓存 → 阅读**（阅读 pp 风格）：加入书架/删除书籍用淡主题色，离线缓存用浅灰，阅读用主题红实心；竖屏横屏两套布局同步改，文字颜色各自适配，删掉旧的统一刷色逻辑。
- 竖屏底栏三按钮间距调整（2026-12-28，仅 `layout/activity_book_info.xml`，横屏 `layout-land` 只有两颗按钮未动）：「离线缓存」不再按固定百分比定位，改为夹在「删除书籍」end 与「阅读」start 之间、`horizontal_bias=0.5`，左右间距天然相等；「删除书籍」贴左（start 16dp、`bias=0`）与右侧 16dp 留白对称；三颗按钮均 `constrainedWidth` + `ellipsize=end`，窄屏/大字号先收缩不重叠；文字、颜色、高度、点击功能不变。
- 点 **离线缓存**：本地书提示无需缓存；网络书弹出 `BookCacheRangeDialog`，可选起止章节、显示已缓存/未缓存统计，确定后才 `CacheBook.start`；未加入书架只关弹窗不下载。
- 菜单 **正文校验** 开关；「日志」与「正文校验」已对调，菜单末尾顺序为 `… → 清理缓存 → 日志 → 正文校验`。
- 「清除缓存」由直接弹窗改为 **滑块确认** 弹窗。
- 封面尺寸（2026-12-29）：竖屏 110×160dp → **140×200dp**，横屏 165×240dp → **210×300dp**（`CoverImageView` 高度恒按宽 4:3 渲染，竖屏实际约 140×187dp、横屏约 210×280dp，不拉伸变形）。窄屏在 `BookInfoActivity.fitCoverSize()` 里按屏宽比例收缩（竖屏上限屏宽 46%、横屏 32%，下限 72dp）；竖屏顶部弧形背景 `arc_view` 的 `layout_marginTop` 由 90dp 调到 130dp（封面底部到弧底保持原版约 15dp 留白），并随封面底部同步对齐，封面变大后不露底；`icon_names` 的 `values-zh` 翻译数组同步在首位补「默认图标」，避免中文环境下条目错位。
- 封面大图查看（2026-12-29）：长按简介页封面打开 `PhotoDialog` 时传 `fitScreen = true`，`PhotoView` 新增 `autoFitUp` 开关（默认 false）：开启后小图也等比放大到刚好适配屏幕，而不是按原尺寸显示；双指缩放、双击缩放上限（2.5×）等原逻辑不变。`activity_image_crop` 和其他 `PhotoDialog` 调用方不传该参数，行为与原来一致。

### 1.4 发现页（`res/menu/main_explore.xml`、`ExploreFragment.kt`、`ExploreShowActivity.kt`）
- **删除排序按钮**：旧版排序图标及对应的排序状态同步逻辑一并去掉。
- **分组按钮不变**。
- 原排序位置换成 **「切换新版发现」**（`action_switch_explore`，图标 `ic_exchange`，仅旧版发现显示），点击切换新版发现。
- 原右上角三点换成 **「书源管理」**（`menu_more`，图标 `ic_settings`），点击直接进书源管理页。
- 新版发现里的书单/详情页切日夜模式改为原地跟随主题，不重建页面、不重拉书单、保留滚动位置（`ExploreShowActivity.kt`、`BaseComposeActivity.kt`、`ComposeActivitySupport.kt`；后台收到的重建事件延后到前台处理）。

### 1.5 「我的」/ 设置（`MySettingsCatalog.kt`、`MyFragment.kt`、`ContentGuardSkipRuleActivity.kt`、`ContentGuardSkipRuleScreen.kt`）
- 「我的」新增 **正文校验** 入口，进入正文校验页：
  - 顶部开关 **正文缓存防覆盖校验**（`contentCacheGuard`，默认开）；
  - 开关 **看过即缓存**（`contentGuardCacheOnRead`，默认开）：阅读页点开本来就未缓存的章节时，命中跳过规则的提示文本/占位正文也直接缓存，免得每次重新请求；
  - **内置规则文件夹**：5 条实际生效的校验（收费提示、异常占位、过短/空白、字数缩水、章节号不符），可开关；后三条只读说明、不可编辑正则；
  - **自定义跳过规则**：支持关键词/正则的添加、编辑、删除、批量删除；命中任意一条按「跳过」处理、保留原正文。
- 「其它设置」：清除缓存改滑块确认；沿用已移除的「更新版本/自动更新」两项偏好项（`pref_config_other.xml`、`AppConfig.kt`、`PreferKey.kt` 中的 `updateToVariant`、`autoUpdateVariant`，不再恢复）。
- 关于页：保留「检查更新」一行及对应逻辑（`about.xml`、`AboutFragment.kt`），点击只查自有仓库 Release，见第 3 节。

### 1.6 清理缓存防误触（滑块确认）
通用控件：`SlideConfirmView.kt`、`SlideConfirmDialog.kt`、`SlideConfirmButton.kt`、`dialog_slide_confirm.xml`、`bg_slide_confirm_dialog.xml`，并给 `AppConfirmDialog.kt` 增加 `slideConfirm` 参数。接入位置：
- 书架管理页「清缓存」（`BookshelfManageActivity.kt`）
- 简介页「清除缓存」（`BookInfoActivity.kt`）
- 离线缓存页单本「清除缓存」和标题栏清空（`CacheActivity.kt`）；标题栏清空只清**当前列表/分组筛选出的书**，不再误清全部，有对应提示文案
- 其它设置「清除缓存」（`OtherConfigFragment.kt`）
- 缓存管理页三个清空项（`CacheManageScreen.kt`，`slideConfirm = true`）
- 确认弹窗的两处清除按钮（`ClearConfirmDialog.kt`）

### 1.7 缓存管理页（`CacheManageScreen.kt`）
- 顶栏新增评论缓存图标入口，打开段评扫描/清理弹窗。
- 清理按钮全部走滑块确认。

### 1.8 切换图标新增「默认图标」（2026-12-29）
- 涉及文件：`res/values/arrays.xml`（`icon_names`）、`res/values/array_values.xml`（`icons`）、`res/values/colors.xml`（`launcher_default_bg`）、`AndroidManifest.xml`、`ui/welcome/WelcomeActivity.kt`（`Launcher14`）、`help/LauncherIconHelp.kt`（`componentNames`）、`res/mipmap-*/launcher14.png`、`res/mipmap-anydpi-v26/launcher14.xml`、`res/drawable-*/ic_launcher_default_foreground.png`。
- 「主题设置 → 切换图标」新增 **默认图标**（值 `launcher14`，紫发少女头像，自适应图标 = 纯色背景 `#FFA9CEED` + 前景图，另带 legacy 圆角方 `launcher14.png`），排在 `icon_names` / `icons` 数组第一位；原有 14 套图标（`ic_launcher`、`launcher1`~`launcher13`）全部保留、顺序不变。
- 新增入口 `Launcher14 : WelcomeActivity()`（`android:enabled="false"`，`android:icon="@mipmap/launcher14"`），已加入 `LauncherIconHelp.componentNames`，切换逻辑与其它图标一致；`PreferKey.launcherIcon` 默认值未改（仍是 `ic_launcher`），需在列表里手动选择「默认图标」。主体版与共存版共用同一份资源，两边都生效。

### 1.9 日志与其它界面细节
- 日志条目样式更紧凑（`item_app_log.xml`：12sp、次级色）。
- 空章节/取正文失败不再卡在「加载数据中」（`TextChapterLayout.kt` 兜底行、`TextPage.kt`/`ScrollPageDelegate.kt` 越界保护、`ReadBook.kt` 错误回退、`ContentEditDialog.kt` 健壮性）。
- `data:` 内联成品图仍执行 `imageDecode` 规则副作用，修复番茄段评类书源点气泡无反应（`ImageUtils.kt`）。

---

## 2. 段评 / 章评 / 书评改造

### 2.1 涉及文件
- 新增 `help/book/SegmentCommentCache.kt`（段评入口识别、临时目录、旧缓存找回与清理）
- 新增 `help/book/CommentCacheControl.kt`（评论类缓存 key 识别、下载期间拦截、退出/冷启动清理、统计）
- 新增 `ui/widget/dialog/CommentCacheDialog.kt`（扫描+清理弹窗 `CommentCacheDialog` / `CommentCacheDialogFragment`）
- 修改 `help/book/BookHelp.kt`、`model/CacheBook.kt`、`help/CacheManager.kt`、`model/ImageProvider.kt`、`model/ParagraphBubbleRenderer.kt`、`service/CacheBookService.kt`、`service/McpService.kt`、`base/BaseService.kt`、`App.kt`、`help/LifecycleHelp.kt`、`data/dao/CacheDao.kt`、`ui/book/storage/CacheManageScreen.kt`、`BaseBookshelfFragment.kt`

### 2.2 缓存/清理逻辑
- **离线缓存下载不抓段评**：`CacheBook` 调 `BookHelp.saveImages(..., includeSegmentComment = false)`；正文里的段评图片（`bubble://paragraph`、`dp:`、带段评 option 的图片/内联 SVG，及 qd/fqpl/fanqie/cmt/comment/review 等类型）不下载、不占空间，只保留点击入口；缓存完整性检查跳过段评图，不会误报图片不全。
- **阅读页照常看评论**：段评图片统一放到应用临时目录 `cacheDir/segment_comment_cache`，不进书库缓存目录；阅读页由书源 JS 点击气泡实时拉取展示，流程不变。
- **自动清理**：切到后台/退出/从最近任务划掉时 `SegmentCommentCache.clearTempAll()` 清临时图片并清 `ImageProvider` 里段评位图/GIF 缓存；书源通过 `cache.put`/`putFile` 写的评论类 key 在退出时由 `CommentCacheControl.clearOnAppExit()` 清除；进程被直接杀掉时，下次冷启动按登记 key 兜底清理（`clearLeftoverOnStartup`）。单纯切后台再回来，不删已拉到的评论缓存。
- **key 识别规则**：key 里带 `review/comment/段评/章评/书评/pinglun/dianping/shuping/showcmt` 才当评论缓存；`v_`、`userinfo_`、`loginheader_`、`sourcevariable_`、`infomap_` 前缀和 `_cookie/_session_cookie/_cookiejar` 后缀属于系统数据，绝不误判。书源 showBrowser 关闭时按名字清 WebView 里评论类 localStorage/sessionStorage/IndexedDB。
- **扫描与一键清空**：弹窗打开自动扫描，列出找到的段评图片/缓存数量与占用，确认后只删识别出的段评类数据；旧版本已存进 `book_cache/<书>/images` 的段评图按缓存正文里的段评 src 找回删除。**全程只读正文，绝不动正文文件和缓存清单。**
- 离线缓存任务开始/结束时 `CommentCacheControl.clearForCacheTask` 清理，下载期间评论类 `cache.put/putMemory/putFile` 直接拦截不落盘。

---

## 3. 更新检测（只认自有发布源）

- 实现：`help/update/AppUpdateGitHub.kt`（实现 `AppUpdate.AppUpdateInterface`），配合新增的 `help/update/UpdateApkVerifier.kt` 与 `service/DownloadService.kt` 的下载完成校验；`AppUpdateGitee.kt` 已删除，`AppUpdate.kt` 去掉 Gitee 分支。
- **只查自己的仓库**：只访问 `https://api.github.com/repos/319454708/Legado1212/releases?per_page=30`，不访问上游 `Suml-1/Legado_Max`、官方仓库或 Gitee。
- **按当前安装包匹配附件**（不靠用户偏好）：
  - 主体版（`io.legado.app.yuedu.q` / `.q.release`）只匹配 `^LegadoQ_v<版本>_public_arm64-v8a\.apk$`
  - 共存版（`io.legado.app.yuedu.q1` / `.q1.release`）只匹配 `^LegadoQ1_v<版本>_public_arm64-v8a\.apk$`
  - 还要求 asset `state=uploaded`、`content_type` 为 `application/vnd.android.package-archive`、下载地址位于 `https://github.com/319454708/Legado1212/releases/download/` 且末段与文件名一致；跳过 draft、源码 zip、universal、armeabi-v7a、文件名带 `_id_` 的私发包。版本号按文件名里的 `<版本>` 分段做数字比较。
- **超时与失败提示**：独立 OkHttpClient（连接 8 秒 / 读取 10 秒 / 调用 13 秒）+ 15 秒协程超时；HTTP 403/429（限流）、404、其它非 2xx、连接超时、网络 IO 异常、空数据、数据格式异常都会抛出明确的中文提示，并附手动下载地址 `https://github.com/319454708/Legado1212/releases`，不会卡住界面。
- **包名/签名校验**：`UpdateApkVerifier.isOwnUpdateAsset` 只认自有仓库公开包下载；更新包下载完成后，`DownloadService.successDownload` 走 `verifyUpdateApkAndOpen`：把安装包复制到 `cacheDir/update_apk_verify.apk`，用 `PackageManager.getPackageArchiveInfo` 读取包名与签名证书 SHA-256，与当前安装应用（`getPackageInfo`）比对，包名、签名都一致才 `openDownload` 打开安装器；不一致则记日志并 toast「更新包校验失败：…，已取消安装」，校验结束无论成败都删除临时文件。其它普通下载（导出、文件等）不走此校验，逻辑不变。
- **入口**：关于页「检查更新」（`AboutFragment.kt`、`about.xml`）+ 启动后 24 小时最多一次自动检查（`MainActivity.upVersion`，用 `LocalConfig.lastCheckUpdate` 节流），检测到更高版本才弹 `UpdateDialog`；`getAllVariants` 只返回当前安装包对应 variant 的历史公开包（最多 10 条），不列另一版本、不列私包。
- 两个包同签名且新版本 versionCode 更高，校验通过后可覆盖安装并保留数据。

---

## 4. 主体版 vs 共存版差异

| 项目 | 主体版「阅读·Q」 | 共存版「阅读·Q1」 |
|---|---|---|
| flavor | `appMax` | `appS` |
| applicationId / 包名 | `io.legado.app.yuedu.q` + `.release` → `io.legado.app.yuedu.q.release` | `io.legado.app.yuedu.q1` + `.release` → `io.legado.app.yuedu.q1.release` |
| 显示名 | 阅读·Q（`app_name`） | 阅读·Q1（`app_name_a`） |
| 渠道标记 `AppVariant` | `BETA_RELEASE` | `BETA_COEXIST` |
| 更新附件前缀 | `LegadoQ_` | `LegadoQ1_` |
| 签名 | 同一签名，SHA-256 `93a28468b0f69e8d14c8a99ab45841cef902bbba3761bbfee02e67cba801563e` | 同左 |
| ABI | 仅 `arm64-v8a` | 仅 `arm64-v8a` |

- 版本号规则（`app/build.gradle`）：versionName = `"3." + releaseTime()`，`releaseTime` 格式 `yy.MMddHH`（GMT+8，精确到**小时**，如 `3.26.122808`）；versionCode = `releaseCode`，格式 `yyDDDHHmm`（GMT+8，精确到**分钟**，如 `263620802`）。所以两个 flavor 在同一小时内先后编译时 versionName 会相同、但 versionCode（提交给系统的升级依据）不同；应用内更新只按各自包名前缀匹配自己的附件（`LegadoQ_` / `LegadoQ1_`），两者互不影响。
- **稳定设备用户 ID**（原注入式写法已移除，commit `9a4de46`）：`AppConst.androidId` 由本机 ANDROID_ID 做不可逆哈希 `sha256("legado-q:<ANDROID_ID>").take(16)`；同一设备主体版和共存版读到**同一个 16 位 ID**（书源 JS `java.androidId()`、默认临时用户、`deviceId`、登录信息 AES 密钥、Web 服务 token、阅读记录、MCP 都读它）；不同设备各不相同；卸载重装不变；取不到 ANDROID_ID 时退回本地持久化的随机 16 位 ID。代码里不写死任何用户 ID；读取 ANDROID_ID 统一用 `Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)`。
- `google-services.json` 补充了 q / q1 两个 release/debug 包名的配置项（同一 Firebase 项目）。

---

## 5. 安全与合规处理

- **无写死用户 ID**：原注入逻辑已清除（commit `9a4de46`）；`BuildConfig.FIXED_USER_ID`、`fixedUserId`、`local.properties` 的 `legado.fixedUserId` 均已移除；当前源码、git 历史、公开的两包与源码 zip 中都不出现写死的用户 ID 字面量。
- **开源许可**：保留 GPL-3.0 `LICENSE`；README 保留「基于阅读 Max（Suml-1/Legado_Max）二次修改」、原作者（gedoor、lyc/Sigma、Suml-1）署名及上游链接；更新日志、帮助文档保留。
- **不上传敏感内容**：`local.properties` 只有 `sdk.dir`，已 gitignore；不上传签名密钥、密码、令牌、私人书源或账号；签名用上游仓库自带的公开测试签名 `.github/workflows/legado.jks`（或本机 Gradle 属性指定）。
- **历史登录信息兼容**：`BaseSource.kt` 读取旧加密登录信息失败时，会用设备原始 ANDROID_ID 解密后按新密钥重新加密迁移；原始 ID 只用于兼容解密，不对外暴露。
- **Release 附件命名**：仅 `LegadoQ_v<版本>_public_arm64-v8a.apk`、`LegadoQ1_v<版本>_public_arm64-v8a.apk`、`LegadoQ_v<版本>_source.zip`，不再出现带 ID 的旧附件名。

---

## 6. 其它功能与代码改动

### 6.1 正文缓存防覆盖保护（核心）
- 新文件：`help/book/ContentCacheGuard.kt`（约 1260 行）、`ContentWordCount.kt`、`exception/ContentUnavailableException.kt`、`ui/widget/dialog/ContentCompareDialog.kt`、`ui/book/info/BookCacheRangeDialog.kt`；`proguard-rules.pro` 保留 `ContentCacheGuard$SkipRule`。
- 改动文件：`BookHelp.kt`（原子写、编辑内容读写、清理范围缓存）、`ReadBook.kt`、`ReadBookViewModel.kt`、`BookContent.kt`、`JsSourceBook.kt`、`LazyContentManager.kt`、`CacheBook.kt`、`ReadBookActivity.kt`、`BookInfoActivity.kt`、`ContentEditDialog.kt`、`TextChapterLayout.kt`、`CacheBookService.kt` 等。
- **行为**：已缓存正文只有阅读页手动「刷新」或手动编辑才会改；书架刷新、简介页刷新、更新目录、自动更新、预下载、离线缓存等自动路径一律不覆盖已有正文。取正文报错/需登录/为空时 `fallbackOnFetchError` 保留旧正文并提示，不写入错误文本。
- **手动刷新流程**：不先删旧缓存；新正文先在内存里校验，通过才原子替换写入（临时文件写完后替换、失败回滚、不留临时文件）；不通过直接丢弃并释放引用，旧正文原样保留、继续可读。章节标题有变可正常更新标题，但异常正文不替换旧正文。写入失败不改旧正文与旧目录。
- **校验规则**：①与当前章节号对不上 ②收费/订阅/会员解锁/VIP 等提示（`PAYWALL_REGEX`）③异常占位/错误页（`ABNORMAL_REGEX`，含「正在转码中/请稍后重试」等兜底）④空白/过短（正文少于 100 字或不足旧正文一半）⑤字数异常缩水（少于旧正文 60%）。命中「跳过规则」（内置或自定义）按跳过处理、保留旧正文且不报校验失败。总开关 `contentCacheGuard` 可关掉整套校验（关掉后手动刷新直接替换），三个菜单和「正文校验」页都能切。
- **字数口径**（`ContentWordCount`）：统计前剔除 HTML/XML 标签（含图片 src 里的段评模板数据）、`script/style/js/svg/usehtml` 整块、残余 `data:` URI、HTML 实体、空白和零宽字符；只用于显示和校验比较，不改正文。
- **占位正文口径**：正文文字不超过 300 字且命中占位提示句式（`PLACEHOLDER_FALLBACK_REGEX` 等）才算占位；只读最多 2048 字节的小文件判定，正常短章节不算占位。只有用户手动刷新时才把旧占位缓存当无效旧正文清掉；其它路径不删任何缓存。
- **缓存读取口径**：`readUsableContent` 有缓存就原样返回（再短、像占位也不在阅读加载时删）；手动编辑过的章节优先显示编辑版本（空白编辑也显示空，不再去拉网络）。
- **手动编辑**：`ContentEditDialog` 保存时标记 `markUserEdited` 并允许空内容；编辑过的章节自动路径不覆盖、不弹窗；手动刷新且新正文非空不同于编辑版时弹**新旧正文对比窗**（`ContentCompareDialog`，用内存 token 传大正文；`peek` 只读展示、`take` 点击时一次取走，修过点按钮无效的问题），由用户选「保留原正文」或「仍然覆盖」。
- **阅读页刷新行为**：`markManualRefresh` 标记带有效期；「刷新之后章节」清理当前章范围外的缓存并标记后续待刷新；「刷新全部章节」范围内强制刷新，范围外只读扫描跳过规则并弹窗/记日志；离开页面有扫描结果 toast。清范围缓存时手动编辑内容与编辑标记一并清理。

### 6.2 目录坍缩保护（`help/book/ChapterListGuard.kt`，接入 `BookChapterList.kt`、`JsSourceBook.kt`）
- 更新目录时对比新旧章节数：旧目录少于 5 章不保护；新目录 ≤1 章直接判坍缩；或新目录比旧目录少 ≥5 章且不足旧目录 50% 也判坍缩。
- 判定坍缩则拒绝新目录，沿用旧目录，并还原 `book.totalChapterNum`、`latestChapterTitle`、`durChapterTitle`，记日志；避免缓存正文失去对应章节。

### 6.3 书源 JS 与规则兼容
- `JsExtensions.kt`：新增 `java.get/post/head(url, headerJson)` 字符串请求头重载；`showBrowser` 空实现，避免正文里含 showBrowser 脚本报错；`WebJsExtensions.kt`、`SourceLoginJsExtensions.kt`、`AnalyzeRule.kt`、`AnalyzeUrl.kt`、`BaseSource.kt` 适配；新增单测 `test/.../JsHttpExtensionsTest.kt`。
- `ImageUtils.kt`：`data:` 内联图仍执行 `imageDecode` 规则副作用（保点击守卫）；`jsHelp.md`、`缓存与导出备份机制.md` 补 `java.get/post/head`、`saveImage()` 与内联图说明。
- `CacheBook`：状态字符串新增「跳过:」计数；命中跳过规则的章节计入 `skippedDownloadSet`、不弹错误；`isDownloadingContent()` 只看真正下载中的章节（失败重试残留队列不算）。
- `CacheDao.kt` 新增 `getAll()`；`BaseComposeActivity.kt`/`ComposeActivitySupport.kt` 支持主题原地刷新；`attrs.xml` 增加 `SoftCapsuleTextView` 属性；`strings.xml` 及 zh/zh-rHK/zh-rTW 四个语言文件、`updateLog.md`、`README.md` 同步更新。
- 文档同步：`README.md` 0.1 已补「应用内更新检测（只认自有发布源）」条目，0.2 构建说明、第 5 节版本与安装包、6.2 获取安装包均已改为阅读·Q 两包说明；`updateLog.md` 已补 2026/12/28 条目；上游基线与同步流程见 `docs/upstream-sync/README.md`。工作区已确认无 `.bak`/`.orig` 残留文件。

---

## 7. 同步上游（Suml-1/Legado_Max）时的注意点

1. 先看 `docs/upstream-sync/README.md` 的流程：新基线（`git fetch` 上游 → 记下新 SHA）→ 对比旧基线 `upstream-base-f89243f` 到新基线的上游改动 → 按本清单逐项迁移。
2. 下列文件/功能是阅读·Q 独有或改写过，合并上游同名文件时必须**手工合并**，不能直接 `checkout` 上游版本覆盖：
   - `app/build.gradle`（flavor 包名 `io.legado.app.yuedu.q` / `.q1`、应用名「阅读·Q」「阅读·Q1」、签名、版本号规则）
   - `help/update/AppUpdateGitHub.kt`、`UpdateApkVerifier.kt`、`DownloadService.kt`（只认自有 Release + 包名/签名校验）
   - `help/book/SegmentCommentCache.kt`、`CommentCacheControl.kt`、`ContentCacheGuard.kt`、`ContentWordCount.kt`、`ChapterListGuard.kt`、`ui/widget/dialog/CommentCacheDialog.kt`、`ContentCompareDialog.kt`、`ui/book/info/BookCacheRangeDialog.kt`
   - `res/menu/main_bookshelf.xml`、`res/menu/main_explore.xml`、`res/menu/book_read.xml`、`res/menu/book_info.xml`、`res/xml/about.xml`、`res/xml/pref_config_other.xml`
   - `ui/widget/image/PhotoView.kt`、`ui/widget/dialog/PhotoDialog.kt`（`autoFitUp`/`fitScreen` 封面大图自动放大）、`res/values/arrays.xml`、`res/values/array_values.xml`、`AndroidManifest.xml`、`ui/welcome/WelcomeActivity.kt`、`help/LauncherIconHelp.kt`（新增「默认图标」）
   - `BaseBookshelfFragment.kt`、`ReadBookActivity.kt`、`ReadBookViewModel.kt`、`ReadBook.kt`、`BookInfoActivity.kt`、`ExploreFragment.kt`、`ExploreShowActivity.kt`、`BookHelp.kt`、`CacheBook.kt`、`CacheManager.kt`、`ImageProvider.kt`、`ParagraphBubbleRenderer.kt`、`BookChapterList.kt`、`JsSourceBook.kt`、`BookContent.kt`、`LazyContentManager.kt`、`BaseService.kt`、`App.kt`、`LifecycleHelp.kt`、`CacheDao.kt`、`CacheManageScreen.kt`、`MySettingsCatalog.kt`、`MyFragment.kt`、`OtherConfigFragment.kt` 等（完整清单以补丁里的文件列表为准）
   - `constant/AppConst.kt`（稳定 ID 派生）、`constant/PreferKey.kt`、`help/config/AppConfig.kt`、`help/JsExtensions.kt`、`model/analyzeRule/*`、`model/webView/WebJsExtensions.kt`
3. 合并完成后按 `docs/upstream-sync/README.md` 的核对清单逐项确认功能未丢，再重编主体版与共存版，更新本清单、补丁与基线标签。
