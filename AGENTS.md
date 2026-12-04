# vault-viewer

安卓上打开并编辑 GitHub 上的 Obsidian 库。原生 View，不跑 git，直接调 GitHub 的 Git Data API。装在用户的小米/红米级 Android 10 设备上，安装包 2.3 MB。

项目在 `/root/projects/vault-viewer`（DSH 工作区就叫这个）。工具链在项目内 `.tools/`（Android SDK、Gradle、依赖缓存），`scripts/test.sh` 的默认值指向它。

改代码前先读 `docs/架构.md`（同步规则、冲突和删除的语义都在里面），发布流程在 `docs/开发.md`。

## 目录

```
core/                    纯 Kotlin，不依赖 Android
  GitHubApi.kt           ref / commit / tree / blob 五个接口
  SyncEngine.kt          pull / push / 冲突 / 状态文件
  BlobSha.kt             git blob sha = sha1("blob <len>\0" + 内容)
  Models.kt              接口的请求响应
app/
  MainActivity.kt        文件列表、同步、长按改名删除、设置
  EditorActivity.kt      编辑、保存、预览
  SearchActivity.kt      搜索页
  Markdown.kt            Markwon 装配、![[图片]] 展开
  ThemedActivity.kt      浅色/深色/跟随系统
  Errors.kt              异常翻译成人话
  SyncLog.kt             最近 50 次同步记录
  DiagnosticsActivity.kt 诊断，用户出问题时让他复制这里的内容
scripts/
  test.sh                跑全部单元测试并汇总
  ghpush.py              走 REST 推工作区，绕开 github.com 的 git 通道
  export_session.py      把 DSH 会话导出成 markdown
docs/
  架构.md  开发.md  对话记录-2026-12-04.md  历史-Termux方案.md
```

## 命令

```bash
vault-viewer/scripts/test.sh          # 约 1 分钟，改完代码必跑
vault-viewer/scripts/test.sh --live   # 加真 GitHub 往返
```

脚本自己会设 `ANDROID_HOME`、`GRADLE_USER_HOME` 这些；手动跑 Gradle 时按 `docs/开发.md` 开头导出。

## 铁律

- **不要提交 `.secrets/`**，里面是两个 PAT。`.gitignore` 和 `ghpush.py` 都跳过了它，别绕过。
- **不要 `git push`**。这条线不稳，走 `scripts/ghpush.py`；它提交工作区内容，本地 git 历史不跟远端走，别尝试合并。
- 版本号跟 CI 的 `run_number` 走（`versionCode = N`，`versionName = 0.2.N`）。发布前先看 CI 是第几次。
- 签名固定，`keystore/vault.jks`，改了就没法覆盖安装，等于让用户卸载重装、丢掉本地库。
- 改 `SyncEngine` 必须同时补 `SyncEngineTest` 的用例；删除、冲突、强制推送都有现成对照。
- 改界面跑 `:app:testDebugUnitTest`，看 `app/build/screenshots/` 的图，不要靠"应该没问题"。
- **加删测试用例或测试文件，同时改 `docs/开发.md` 的「测试分布」表**；数量以 `scripts/test.sh` 汇总的实际结果为准，覆盖范围写具体行为，不写「若干」。
- **改同步规则、界面约定、命令或发布步骤，同时改 `docs/架构.md` / `docs/开发.md` 对应小节**。`scripts/test.sh` 的参数、前置检查、汇总口径变了，同步改脚本头注释和「测试」一节。

## 用户的习惯

- 中文，直接说结论，不要客套。
- 尽量少让他装机测试：能靠 Robolectric 截图确认的就别让他装。
- 每次交付或发布，把 APK 的下载链接一起发过来，不要让他再去 Release 页找。
- 出错时他会从「设置 → 诊断 → 复制」把内容发过来，报错信息要写清楚哪一步、哪个文件。
- 他的库 `woolaof/obsidian_vault` 有 549 个文件、33 MB，手机端同步过一次全量。

## 现状

最新发布 v0.2.12（顶栏修窄屏）。已实现：拉取、推送、冲突处理、强制推送/保留云端、删除同步、搜索、深色外观、诊断。没做的：附件上传的专门入口、双链跳转、多仓库切换。
