#!/usr/bin/env bash
# 跑 core 与 app 的单元测试，汇总结果。用法：
#
#   ./scripts/test.sh              # 全部单元测试（离线）
#   ./scripts/test.sh --online     # 需要下载新依赖时
#   ./scripts/test.sh --live       # 额外的真 GitHub 往返测试，要 .secrets/vault-app-token
#
# 环境可用 VAULT_TOOLS、GRADLE_BIN、ANDROID_HOME、GRADLE_USER_HOME 覆盖。
set -uo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
TOOLS=${VAULT_TOOLS:-/root/projects/通用/.tools}
export ANDROID_HOME=${ANDROID_HOME:-$TOOLS/android-sdk}
export ANDROID_USER_HOME=${ANDROID_USER_HOME:-$TOOLS/android-home}
export GRADLE_USER_HOME=${GRADLE_USER_HOME:-$TOOLS/gradle-home}
GRADLE=${GRADLE_BIN:-$TOOLS/gradle-8.11.1/bin/gradle}
TOKEN_FILE=$ROOT/.secrets/vault-app-token

LIVE=0
OFFLINE=(--offline)
for arg in "$@"; do
    case "$arg" in
        --live) LIVE=1 ;;
        --online) OFFLINE=() ;;
        -h | --help) sed -n '2,9p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
        *) echo "不认识的参数：$arg" >&2; exit 2 ;;
    esac
done

die() { echo "✗ $*" >&2; exit 1; }

# 参数是一串「名字=结果目录」，打印每个套件的通过/失败，有失败返回 1。
summarize() {
    python3 - "$@" <<'PY'
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

bad = False
for spec in sys.argv[1:]:
    name, _, raw = spec.partition("=")
    path = Path(raw)
    files = sorted(path.glob("*.xml")) if path.is_dir() else []
    if not files:
        print(f"{name:6} 没有测试结果，构建大概失败了")
        bad = True
        continue
    total = skipped = failures = errors = 0
    for f in files:
        try:
            suite = ET.parse(f).getroot()
        except ET.ParseError:
            print(f"{name:6} 读不了 {f}")
            bad = True
            continue
        total += int(suite.get("tests", 0))
        skipped += int(suite.get("skipped", 0))
        failures += int(suite.get("failures", 0))
        errors += int(suite.get("errors", 0))
        for case in suite.iter("testcase"):
            for kind in ("failure", "error"):
                node = case.find(kind)
                if node is not None:
                    msg = (node.get("message") or "").strip().splitlines()
                    print(f"   ✗ {case.get('classname')}.{case.get('name')}: {msg[0] if msg else kind}")
    passed = total - skipped - failures - errors
    print(f"{name:6} 共 {total} 个：通过 {passed}，跳过 {skipped}，失败 {failures + errors}")
    if failures or errors or total == 0:
        bad = True
sys.exit(1 if bad else 0)
PY
}

[ -x "$GRADLE" ] || die "找不到 gradle：$GRADLE。用 GRADLE_BIN 指定，或把工具装在 $TOOLS"
[ -d "$ANDROID_HOME/platforms/android-34" ] || die "ANDROID_HOME 下没有 platform 34：$ANDROID_HOME"
ls "$ROOT"/.robolectric-deps/android-all-instrumented-*.jar >/dev/null 2>&1 ||
    die "缺 Robolectric 运行时 jar，见 docs/开发.md「Robolectric」一节"

start=$(date +%s)
echo "== core 测试"
"$GRADLE" -p "$ROOT" -PskipAndroid :core:test "${OFFLINE[@]}" --console=plain
core_status=$?

echo
echo "== app 测试（Robolectric 截图写在 app/build/screenshots）"
"$GRADLE" -p "$ROOT" :app:testDebugUnitTest "${OFFLINE[@]}" --console=plain
app_status=$?

echo
summarize "core=$ROOT/core/build/test-results/test" "app=$ROOT/app/build/test-results/testDebugUnitTest"
summary_status=$?

live_status=0
if [ "$LIVE" = 1 ]; then
    echo
    echo "== 真 GitHub 往返（woolaof/vault-viewer 的 sync-e2e 分支）"
    [ -s "$TOKEN_FILE" ] || die "没有 $TOKEN_FILE"
    # --rerun-tasks：GITHUB_TOKEN 不是 Gradle 的输入，不强制重跑会直接拿缓存的结果
    GITHUB_TOKEN=$(cat "$TOKEN_FILE") "$GRADLE" -p "$ROOT" -PskipAndroid :core:test \
        --tests '*LiveSyncTest*' --rerun-tasks "${OFFLINE[@]}" --console=plain
    live_status=$?
    echo
    summarize "live=$ROOT/core/build/test-results/test"
    live_summary=$?
    [ "$live_status" = 0 ] && live_status=$live_summary
fi

end=$(date +%s)
echo
if [ "$core_status" != 0 ] || [ "$app_status" != 0 ] || [ "$summary_status" != 0 ] || [ "$live_status" != 0 ]; then
    echo "有失败，看上面的 ✗ 和 gradle 输出"
    echo "耗时 $((end - start)) 秒"
    exit 1
fi
echo "全部通过，耗时 $((end - start)) 秒"
