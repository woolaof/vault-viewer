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
- `.obsidian/`、`.trash/`、`.git/` 不同步。
- 状态文件 `vault-state.json` 放在工作区外面。

## 构建

CI 出 `app-debug.apk`，产物在 Actions 的 artifact 里。
