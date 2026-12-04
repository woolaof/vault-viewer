> 存档：2026-12-04 上午调研的 Termux + Markor 路线，下午改走自研 app（见 `docs/架构.md`）。留着是为了不再踩同样的坑。

# 安卓端打开并编辑 vault：Termux + Markor

远程：`https://github.com/woolaof/obsidian_vault.git`，分支 `main`，549 个文件、33 MB 内容、889 个提交、pack 386 MB。
分工：git 在 Termux 里跑，编辑用 Markor，库放共享存储 `/sdcard/ObsidianVault`。

## 上次大概卡在哪

1. **Play 商店的 Termux 停在 0.101**，2020 年之后不再更新，包管理基本不可用，`pkg install git` 装不上。必须从 F-Droid 装。
2. **克隆到 `~/` 之后 Markor 打不开**。Markor 走 SAF，只看得到 `/sdcard`，看不到 Termux 的私有目录。库必须放在共享存储里，克隆目标一开始就定成 `/sdcard/ObsidianVault`。
3. **`/sdcard` 上的仓库报 `detected dubious ownership`**。FUSE 报的文件属主和 Termux 用户对不上，git 拒绝操作。加一条 `safe.directory` 就好，不是库坏了。
4. **没跑 `termux-setup-storage`**，`~/storage/shared` 不存在，所有写入失败。
5. **Android 12 以后会杀后台进程**，克隆到一半被杀，留下半截仓库，下次 `git status` 报一堆错，看起来像装坏了。

## 0 先在电脑上推一次

桌面仓库现在领先远端 3 个提交，还有未提交的删改。这些没推上去，手机克隆到的就是旧状态。

在 Obsidian 里执行一次 commit and push，或者关掉 Obsidian 后：

```
git -C E:/woolaof/obsidian_vault push origin main
```

## 1 Termux 和 git

从 F-Droid 装 [Termux](https://f-droid.org/packages/com.termux/)，不要用 Play 商店版。

```
pkg update
pkg install git
git --version
```

通过标准：打印出 `git version 2.x`。
失败：`pkg update` 报 GPG 错误或 403 就换源，`termux-change-repo` 选清华或中科大。

## 2 存储权限

```
termux-setup-storage
ls ~/storage/shared | head
```

通过标准：列出 Android 根目录的内容（`Android`、`DCIM`、`Download` 之类）。
失败：弹窗里没给存储权限，去系统设置里给 Termux 打开存储权限再跑一次。

再验写权限：

```
mkdir -p /sdcard/ObsidianVault
touch /sdcard/ObsidianVault/.probe && rm /sdcard/ObsidianVault/.probe && echo 可写
```

失败（`Permission denied`，常见于 MIUI、ColorOS）：把库改放 `/sdcard/Documents/ObsidianVault`，后面所有路径跟着换。

## 3 认证

在 GitHub 建一个 fine-grained token：Settings → Developer settings → Personal access tokens → Fine-grained tokens。只选 `woolaof/obsidian_vault` 这一个仓库，权限只给 `Contents: Read and write`，有效期设一年。

```
git config --global credential.helper store
git config --global user.name "woolaof-phone"
git config --global user.email "你的邮箱"
curl -sI https://github.com | head -1
```

通过标准：`HTTP/2 200` 或 `HTTP/1.1 200`。
失败：连不上 GitHub，先解决网络（代理或 TUN 模式），git 不单独配代理的话走系统网络。

## 4 克隆

```
cd /sdcard
git clone https://github.com/woolaof/obsidian_vault.git ObsidianVault
```

提示 `Username` 填 `woolaof`，`Password` 粘贴 token（不是账号密码）。

首次下载 386 MB，等它走完，中途别锁屏。空间或流量紧张时换成部分克隆：

```
git clone --filter=blob:none https://github.com/woolaof/obsidian_vault.git ObsidianVault
```

只下提交和目录树，约 35 MB；之后翻旧版本、合并大改动时会临时联网补文件。

克隆完立刻做三件事：

```
cd /sdcard/ObsidianVault
git config --global --add safe.directory "$(pwd -P)"
git config --global core.fileMode false
git config --global core.quotepath false
git status
```

通过标准：`git status` 输出 `On branch main` 和 `nothing to commit`，没有 `dubious ownership`。

## 5 Markor 打开

装 [Markor](https://f-droid.org/packages/net.gsantner.markor/)，右上角菜单 → 打开文件夹 → 内部存储 → `ObsidianVault` → 允许访问。

改一篇笔记存盘，回 Termux 跑一次同步，去 GitHub 网页确认有新提交。

## 日常同步

把下面存成 `~/bin/sync.sh`，`chmod +x`。三条分支都验过：无改动、正常推送、二进制冲突回滚。

```bash
#!/data/data/com.termux/files/usr/bin/bash
# 手机端同步：提交本地改动 -> 合并远端 -> 推送
set -u
VAULT="${1:-/sdcard/ObsidianVault}"
cd "$VAULT" || { echo "找不到库目录：$VAULT"; exit 1; }
git rev-parse --git-dir >/dev/null 2>&1 || { echo "这里不是 git 仓库：$VAULT"; exit 1; }

git add -A
if ! git diff --cached --quiet; then
  git commit -q -m "phone: $(date '+%Y-%m-%d %H:%M')"
fi

if ! git pull --no-rebase origin main; then
  if git rev-parse -q --verify MERGE_HEAD >/dev/null 2>&1; then
    git merge --abort
    echo "有冲突，已撤销这次合并。你的改动在本地提交里，没丢。"
    git status -sb
    exit 2
  fi
  echo "拉取失败，先查网络。"
  exit 3
fi

git push origin main || { echo "推送失败，检查网络或 PAT 权限。"; exit 4; }
echo "已同步：$(git log -1 --format='%h %s')"
```

日常用两种触发方式：

- Termux 里敲 `bash ~/bin/sync.sh`
- 装 Termux:Widget，把脚本放进 `~/.shortcuts/`，桌面上加一个小组件，改完点一下

写之前先点一次同步（拉到最新），写完再点一次（推上去）。

## 冲突怎么处理

脚本退出码 2 表示同一批文件两边都改了。`.gitattributes` 里 `*.md merge=union`，纯文字笔记会自动拼合，不会出现 `<<<<<<<`；会卡住的是图片、PDF 这类二进制。

手工处理：

```
cd /sdcard/ObsidianVault
git status
git pull --no-rebase origin main
# 编辑冲突文件，删掉 <<<<<<< ======= >>>>>>> 三段标记
git add -A && git commit -m "resolve" && git push origin main
```

## 桌面端调一处

obsidian-git 现在是每 10 分钟自动提交、自动推送关着（`autoPushInterval: 0`）。电脑上写的东西不点推送就上不了云，手机拉到的会一直是旧的。把 `autoPushInterval` 改成 5。

## 对照表

| 现象 | 原因 | 处理 |
|---|---|---|
| `pkg install git` 找不到包 | Play 商店版 Termux | 换 F-Droid 版 |
| `~/storage/shared` 不存在 | 没授权存储 | `termux-setup-storage`，系统设置里给权限 |
| `detected dubious ownership` | `/sdcard` 属主不一致 | `git config --global --add safe.directory <库路径>` |
| `Permission denied` 建目录 | ROM 的存储限制 | 换到 `/sdcard/Documents/` |
| 克隆中断，`git status` 报错 | 后台被系统杀 | 删掉半截目录重克隆，保持屏幕常亮 |
| `Authentication failed` | 用了账号密码或 token 权限不足 | 用 fine-grained token，勾 Contents 读写 |
| `Failed to connect ... 443` | 网络 | 代理或 TUN |
| 合并后冲突标记 | 二进制被两边改 | 按上节手工处理 |

## 再失败就退的两条路

Termux 在这台设备上仍然走不通时，先保证能改字：

- **GitHub 网页编辑器**：手机浏览器打开仓库，进到文件点铅笔，改完 Commit changes。零安装、不用 token，缺点是要在线、不能整库浏览、图片和大文件改不了。
- **只读副本**：GitHub 仓库页 Code → Download ZIP 解到手机，用 Markor 看，改动不往回传。只适合查资料。
