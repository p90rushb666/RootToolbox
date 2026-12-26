#!/usr/bin/env python3
"""等待某个 commit 的 GitHub Actions（Unit tests）跑完并校验结果。

用法：python tools/release/wait_ci.py <commit-sha> [--repo p90rushb666/RootToolbox] [--timeout 600]
本机直连不稳时：export HTTPS_PROXY=http://<proxy-host>:<port> HTTP_PROXY=http://<proxy-host>:<port>
退出码：0 全部 success；1 有失败；2 超时。
"""
import argparse
import json
import sys
import time
import urllib.request


def fetch(url):
    last = None
    for _ in range(8):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "RootToolbox-ci-check", "Accept": "application/vnd.github+json"})
            with urllib.request.urlopen(req, timeout=30) as r:
                return json.loads(r.read().decode("utf-8"))
        except Exception as e:
            last = e
            print(time.strftime("%H:%M:%S"), "retry:", e, flush=True)
            time.sleep(8)
    raise RuntimeError(f"查询 Actions 失败：{last}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("head")
    ap.add_argument("--repo", default="p90rushb666/RootToolbox")
    ap.add_argument("--timeout", type=int, default=600)
    args = ap.parse_args()
    url = f"https://api.github.com/repos/{args.repo}/actions/runs?head_sha={args.head}&per_page=5"
    deadline = time.time() + args.timeout
    last = None
    while time.time() < deadline:
        runs = fetch(url).get("workflow_runs", [])
        state = [(r.get("name"), r.get("status"), r.get("conclusion"), r.get("run_number")) for r in runs]
        if state != last:
            print(time.strftime("%H:%M:%S"), state, flush=True)
            last = state
        if runs and all(r.get("status") == "completed" for r in runs):
            ok = all(r.get("conclusion") == "success" for r in runs)
            print("CI", "PASS" if ok else "FAIL", flush=True)
            sys.exit(0 if ok else 1)
        time.sleep(8)
    print("CI NOT FINISHED IN TIME", flush=True)
    sys.exit(2)


if __name__ == "__main__":
    main()
