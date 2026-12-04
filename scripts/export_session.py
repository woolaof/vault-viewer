#!/usr/bin/env python3
"""把这个工作区最近的一次 DSH 会话导出成 markdown。

只保留用户和助手的文字，工具调用和思考过程丢掉；token 会被抹掉。
默认取 /root/.dsh/sessions 下最近写入的会话文件，也就是正在跑的那个。

    python3 scripts/export_session.py                    # 导到 docs/对话记录.md
    python3 scripts/export_session.py -o docs/x.md       # 指定输出
    python3 scripts/export_session.py --session <文件>   # 指定会话
"""
import argparse
import json
import re
import subprocess
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

SESSIONS = Path("/root/.dsh/sessions")
TZ = timezone(timedelta(hours=8))
SECRET = re.compile(r"(github_pat_[A-Za-z0-9_]{20,}|gh[pousr]_[A-Za-z0-9]{20,})")

SKIP_PREFIXES = ("<system-reminder>", "<compacted-summary>", "<task-notification>")


def newest_session() -> Path:
    files = list(SESSIONS.rglob("session.v4.jsonl.zstd"))
    if not files:
        sys.exit(f"{SESSIONS} 下没有会话文件")
    return max(files, key=lambda p: p.stat().st_mtime)


def load(path: Path) -> list[dict]:
    if path.suffix == ".zstd":
        raw = subprocess.run(["zstd", "-dc", str(path)], capture_output=True, check=True).stdout
    else:
        raw = path.read_bytes()
    return [json.loads(line) for line in raw.decode("utf-8").splitlines() if line.strip()]


def stamp(ms: int) -> str:
    return datetime.fromtimestamp(ms / 1000, TZ).strftime("%m-%d %H:%M")


def clean(text: str) -> str:
    return SECRET.sub("「TOKEN 已隐去」", text).strip()


def messages(events: list[dict]) -> list[tuple[str, int, str]]:
    out = []
    for event in events:
        if event.get("type") == "user/message":
            data = event["data"]
            if data.get("source", {}).get("kind") != "user":
                continue
            text = "\n".join(b.get("text", "") for b in data["content"] if b.get("type") == "text")
            text = clean(text)
            if not text or text.startswith(SKIP_PREFIXES):
                continue
            out.append(("我", event["time"], text))
        elif event.get("type") == "assistant/message":
            blocks = [b.get("text", "") for b in event["data"]["message"]["content"] if b.get("type") == "text"]
            text = clean("\n".join(b for b in blocks if b.strip()))
            if not text:
                continue
            out.append(("助手", event["time"], text))
    return out


def render(path: Path, events: list[dict], items: list[tuple[str, int, str]]) -> str:
    head = next((e for e in events if e.get("type") == "session"), {})
    lines = [
        "# 对话记录",
        "",
        f"> 从 DSH 会话 `{head.get('id', '?')}` 导出，工作目录 `{head.get('cwd', '?')}`。",
        f"> 只保留用户和助手的文字，工具调用和思考过程已省略。导出于 {stamp(int(datetime.now().timestamp() * 1000))}。",
        f"> 会话开始时 {stamp(items[0][1])}，最后一条 {stamp(items[-1][1])}；导出时正在进行的这一轮可能不完整。",
        "",
    ]
    for who, when, text in items:
        lines += [f"## {who}（{stamp(when)}）", "", text, ""]
    return "\n".join(lines)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--session", type=Path, help="会话文件，默认取最近写入的")
    parser.add_argument("-o", "--output", type=Path, help="输出文件，默认 docs/对话记录.md")
    args = parser.parse_args()

    path = args.session or newest_session()
    if not path.is_file():
        sys.exit(f"没有这个文件：{path}")
    events = load(path)
    items = messages(events)
    if not items:
        sys.exit("这个会话里没有可导出的消息")

    out = args.output or Path(__file__).resolve().parent.parent / "docs" / "对话记录.md"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(render(path, events, items), encoding="utf-8")
    print(f"{path}\n-> {out}（{len(items)} 条消息，{out.stat().st_size // 1024} KB）")


if __name__ == "__main__":
    main()
