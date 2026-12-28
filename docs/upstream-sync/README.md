# 上游基线与同步说明（Suml-1/Legado_Max）

阅读·Q 基于 [阅读 Max / Legado Max](https://github.com/Suml-1/Legado_Max) 二次修改。为了以后能安全地同步上游的新功能和修复，同时不丢阅读·Q 自己的改动，本目录保存了：

| 项目 | 内容 |
| --- | --- |
| 上游仓库 | `https://github.com/Suml-1/Legado_Max` |
| 当前上游基线提交 | `f89243f4b1ebb7b6713d22eb8fb18259054e72db`（2026-12-23，`fix(分享导入): 分享规则源时由系统分享面板选择搜索或导入`） |
| 基线标签 | `upstream-base-f89243f`（仓库内的附注标签，指向上面这个提交，带完整提交说明） |
| 相对上游改动清单 | [`legado-q-changes-vs-upstream.md`](legado-q-changes-vs-upstream.md) |
| 相对上游差异补丁 | [`patch/legado-q_vs_upstream-f89243f4b1.patch`](patch/legado-q_vs_upstream-f89243f4b1.patch) |

> 以后每次把上游基线往前推进时，**新增一个** `upstream-base-<新基线短哈希>` 标签（旧标签保留），更新本文件的基线提交，并刷新改动清单与补丁。

## 1. 怎么查看差异

```bash
# 查看阅读·Q 相对上游基线的全部改动（文件列表 + 统计）
git diff --stat upstream-base-f89243f..main

# 查看某个文件的差异
git diff upstream-base-f89243f..main -- app/src/main/java/io/legado/app/help/update/AppUpdateGitHub.kt

# 只看补丁文件列表
git apply --stat docs/upstream-sync/patch/legado-q_vs_upstream-f89243f4b1.patch
```

标签 `upstream-base-f89243f` 不属于 `main` 分支历史，不影响 `main` 的提交记录。拉取时用 `git fetch origin tag upstream-base-f89243f`（或正常 `git fetch --tags`）。

## 2. 为什么同时保存「清单」和「补丁」

- 补丁 `patch/legado-q_vs_upstream-f89243f4b1.patch` 是 `git diff upstream-base-f89243f..main` 的文本版本（不含补丁文件自身），用于查看/对照每个文件的逐行差异；
- 清单 `legado-q-changes-vs-upstream.md` 按「菜单与界面 / 段评改造 / 更新检测 / 主体与共存差异 / 安全合规 / 其它功能」分类说明**为什么改**、**改了哪些行为**，只看补丁的行是看不出设计意图的；
- 两者冲突时以 `main` 代码为准，并回头修正文档。

## 3. 同步上游的操作流程

1. **记录当前基线**：确认本文件的基线提交与标签（当前 `f89243f4b1…` / `upstream-base-f89243f`）。
2. **拉取上游新提交**：
   ```bash
   git remote add upstream https://github.com/Suml-1/Legado_Max.git   # 只需一次
   git fetch upstream main
   git log --oneline upstream-base-f89243f..upstream/main            # 看上游新增了什么
   git diff --stat upstream-base-f89243f upstream/main               # 看上游动了哪些文件
   ```
3. **先看冲突面**：把上一步的文件列表与清单第 7 节「必须手工合并的文件」比对，与阅读·Q 改动重叠的文件要手工合并。
4. **按清单迁移合并**（推荐在新分支上做，例如 `sync/upstream-<新短哈希>`）：
   - 上游新增/修改且与阅读·Q 无关的文件：可直接取上游版本；
   - 与阅读·Q 改动重叠的文件：以清单对应条目为约束逐块合并，**绝不整文件覆盖**，尤其不能覆盖：
     - 段评 / 章评 / 书评缓存控制（`SegmentCommentCache.kt`、`CommentCacheControl.kt`、`CommentCacheDialog.kt` 及 `CacheBook` / `BookHelp` / `ImageProvider` / `BaseService` / `App` / `LifecycleHelp` 里的接入点）；
     - 书架菜单新增项（日志、正文校验，顺序为日志在上、正文校验在下；评论清理入口已从书架菜单移除，仅保留在缓存管理页）、恢复后的 12 个原版图标，以及阅读页 / 简介页 / 发现页的布局调整；
     - 正文缓存防覆盖保护与校验开关（`ContentCacheGuard.kt`、`ContentWordCount.kt`、`ContentCompareDialog.kt`、`BookCacheRangeDialog.kt` 及 `ReadBook*` / `BookContent` / `BookHelp` / `CacheBook` / `ContentEditDialog` 等接入点）；
     - 目录坍缩保护（`ChapterListGuard.kt` 及 `BookChapterList` / `JsSourceBook` 接入点）；
     - 只认自有仓库 Release 的更新检测（`AppUpdateGitHub.kt`、`UpdateApkVerifier.kt`、`DownloadService.kt` 校验钩子、关于页与 24 小时节流入口），**不得改回上游访问官方 Release / Gitee 的逻辑**；
     - 主体版 / 共存版差异（`app/build.gradle` 的 flavor、包名、应用名、签名、版本号规则、`google-services.json` 配置项）；
     - 稳定用户 ID 派生（`AppConst.kt`，必须按本机 ANDROID_ID 哈希派生，不得改成写死某个用户 ID）；
     - 清理缓存的滑块确认及各处接入点。
5. **合并后逐项核对功能未丢**：
   - 对照清单第 1~6 节抽查：书架菜单 12 个原版图标 + 右侧「日志」「正文校验」（无「评论清理」项）；发现页无排序按钮、原位置是切换新版发现、三点位置是书源管理、分组按钮不变；简介页三按钮「加入书架 → 离线缓存 → 阅读」；清理缓存滑块确认；正文校验页开关与内置规则；目录坍缩保护；更新检测只出现自有仓库地址并按包名区分 `LegadoQ_` / `LegadoQ1_`；
   - 全仓（含文档、补丁、提交历史）不出现写死的用户 ID 字面量，也没有 `FIXED_USER_ID` / `fixedUserId` 之类的注入配置；
   - `local.properties` 只有 `sdk.dir`，没有签名密钥、令牌、私人书源入库；`LICENSE`（GPL-3.0）与 README 里的原作者署名、上游链接仍在。
6. **重编两个包**（仅 arm64-v8a；versionName 精确到小时 `yy.MMddHH`，versionCode 精确到分钟 `yyDDDHHmm`，同一小时内两个 flavor 的 versionName 可能相同，但 versionCode 不同、互不影响）：
   ```bash
   ./gradlew :app:assembleAppMaxRelease   # 主体版「阅读·Q」 io.legado.app.yuedu.q.release
   ./gradlew :app:assembleAppSRelease     # 共存版「阅读·Q1」 io.legado.app.yuedu.q1.release
   ```
   核对包名、应用名、versionName / versionCode、两包签名一致，解包 dex 里不出现写死的用户 ID。
7. **更新记录**：
   - 把新基线的完整提交 SHA 写进本文件，并新增 `upstream-base-<新短哈希>` 标签（指向上游新提交，附注说明基线时间与本次同步内容），旧标签保留；
   - 更新 `legado-q-changes-vs-upstream.md`（清单）与 `patch/legado-q_vs_upstream-<新短哈希>.patch`；
   - 在 `app/src/main/assets/web/help/md/updateLog.md` 补一条同步说明。
8. **发布**：main 提交并推送 → 打版本标签 → 上传源码 zip 与两个公开 APK 到 `319454708/Legado1212` 的 GitHub Release（附件命名 `LegadoQ_v<版本>_public_arm64-v8a.apk`、`LegadoQ1_v<版本>_public_arm64-v8a.apk`、`LegadoQ_v<版本>_source.zip`）→ 用发布后的真实 Release 核对应用内更新检测能正确识别本包对应的新版本。
