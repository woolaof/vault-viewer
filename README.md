# vault-viewer

安卓上打开并编辑 GitHub 上的 Obsidian 库。原生 View，不跑 git 二进制，直接走 GitHub 的 Git Data API。

- `core/`：纯 Kotlin，同步引擎和 GitHub 客户端，本机可测，不需要 Android SDK
- `app/`：界面，文件树、编辑、预览

## 本地

只跑逻辑测试（不需要 Android SDK）：

```
./gradlew -PskipAndroid :core:test
```

不带 `-PskipAndroid` 时才会配置 `app`，那需要 `ANDROID_HOME` 指向一个装了 platform 34 的 SDK。

## 同步规则

- 拉取：拿分支指针、提交、递归 tree，只下载 blob sha 变了的文件；远端删了且本地没改的跟着删。
- 推送：本地算 git blob sha 找改动，任一文件远端也改过就整批放弃；干净时建 blob、建树、建提交、移动指针，一个同步一个提交。
- 删除：本地删掉的文件，下次推送时在同一棵树里把 `sha` 置为 `null`，云端跟着删。手机删了但电脑也改过的，算冲突，弹窗里标出「手机上没有，可能删过」。
- `.obsidian/`、`.trash/`、`.git/` 不同步。
- 状态文件 `vault-state.json` 放在工作区外面。

## 界面

- 文件列表：目录、markdown、附件；点目录进出，点笔记进编辑器；长按重命名或删除
- 搜索：文件名和正文一起搜，结果显示所在行，点结果打开笔记
- 编辑器：保存、预览；预览会把 `![[图片.png]]` 换成能显示的本地图片，表格、任务清单、删除线按 markdown 渲染
- 同步：先拉后推，一个提交装下所有改动；两边都改过时弹窗选「保留手机版」或「用云端版」
- 设置：owner / repo / branch / token、外观（跟随系统 / 浅色 / 深色）；「诊断」里看本地状态和最近 50 次同步记录

## 测试

```bash
scripts/test.sh          # core + app 全部单元测试，约 1 分钟
scripts/test.sh --live   # 加真 GitHub 往返，要 .secrets/vault-app-token
```

app 测试跑完在 `app/build/screenshots/` 留截图，改界面后直接看图。

## 文档

- `docs/架构.md`：同步规则、状态文件、冲突与删除、渲染、外观
- `docs/开发.md`：环境、构建、测试、发布、排障
- `AGENTS.md`：给接手的 agent 看的入口和铁律
- `docs/对话记录-2026-12-04.md`：这个项目从方案到 0.2.12 的对话存档

## 构建

```bash
export ANDROID_HOME=/root/projects/vault-viewer/.tools/android-sdk
export GRADLE_USER_HOME=/root/projects/vault-viewer/.tools/gradle-home
/root/projects/vault-viewer/.tools/gradle-8.11.1/bin/gradle :app:assembleDebug -PbuildNumber=13
```

CI 出 `app-debug.apk`，产物在 Actions 的 artifact 里；发布用 GitHub Release，见 `docs/开发.md`。
