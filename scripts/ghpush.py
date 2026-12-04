#!/usr/bin/env python3
"""通过 GitHub REST API 推送工作区，绕开 github.com 的 git 通道。"""
import base64
import hashlib
import json
import os
import subprocess
import sys
import time
import urllib.request
import urllib.error

HERE = os.path.dirname(os.path.abspath(__file__))
TOKEN_FILE = os.environ.get("VAULT_TOKEN_FILE", os.path.join(HERE, "..", ".secrets", "vault-app-token"))
TOKEN = open(os.path.expanduser(TOKEN_FILE)).read().strip()
OWNER, REPO, BRANCH = "woolaof", "vault-viewer", "main"
ROOT = sys.argv[1] if len(sys.argv) > 1 else "."
MESSAGE = sys.argv[2] if len(sys.argv) > 2 else "sync from workspace"
SKIP_DIRS = {
    ".git", "build", ".gradle", ".idea", "captures", ".robolectric-deps", ".testhome",
    ".local", ".secrets", ".tools",
}
SKIP_FILES = {"local.properties"}


def api(method, path, body=None, raw=None, ctype="application/json"):
    url = path if path.startswith("http") else f"https://api.github.com{path}"
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Authorization", f"Bearer {TOKEN}")
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("X-GitHub-Api-Version", "2022-11-28")
    if data is not None:
        req.add_header("Content-Type", ctype)
    for attempt in range(5):
        try:
            with urllib.request.urlopen(req, timeout=60) as resp:
                return json.loads(resp.read() or b"{}")
        except urllib.error.HTTPError as e:
            detail = e.read().decode()[:300]
            if e.code in (403, 429, 500, 502, 503) and attempt < 4:
                time.sleep(2 * (attempt + 1))
                continue
            raise SystemExit(f"{method} {path} -> {e.code}: {detail}")
        except Exception:
            if attempt < 4:
                time.sleep(2 * (attempt + 1))
                continue
            raise


def blob_sha(data):
    h = hashlib.sha1()
    h.update(b"blob %d\0" % len(data))
    h.update(data)
    return h.hexdigest()


def local_files():
    out = {}
    for base, dirs, files in os.walk(ROOT):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
        for name in files:
            if name in SKIP_FILES:
                continue
            full = os.path.join(base, name)
            rel = os.path.relpath(full, ROOT).replace(os.sep, "/")
            out[rel] = open(full, "rb").read()
    return out


def main():
    files = local_files()
    ref = api("GET", f"/repos/{OWNER}/{REPO}/git/ref/heads/{BRANCH}")
    head = ref["object"]["sha"]
    commit = api("GET", f"/repos/{OWNER}/{REPO}/git/commits/{head}")
    tree_sha = commit["tree"]["sha"]
    remote = {
        e["path"]: e["sha"]
        for e in api("GET", f"/repos/{OWNER}/{REPO}/git/trees/{tree_sha}?recursive=1")["tree"]
        if e["type"] == "blob"
    }

    changed = {p: b for p, b in files.items() if remote.get(p) != blob_sha(b)}
    if not changed:
        print("没有变化")
        return

    items = []
    for path, data in changed.items():
        sha = api("POST", f"/repos/{OWNER}/{REPO}/git/blobs",
                  {"content": base64.b64encode(data).decode(), "encoding": "base64"})["sha"]
        items.append({"path": path, "mode": "100644", "type": "blob", "sha": sha})

    tree = api("POST", f"/repos/{OWNER}/{REPO}/git/trees", {"base_tree": tree_sha, "tree": items})["sha"]
    new_commit = api("POST", f"/repos/{OWNER}/{REPO}/git/commits",
                     {"message": MESSAGE, "tree": tree, "parents": [head]})["sha"]
    api("PATCH", f"/repos/{OWNER}/{REPO}/git/refs/heads/{BRANCH}", {"sha": new_commit, "force": False})
    print(f"推送 {len(items)} 个文件 -> {new_commit[:7]}")
    for p in changed:
        print("  ", p)


if __name__ == "__main__":
    main()
