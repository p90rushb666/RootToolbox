#!/usr/bin/env python3
"""带重试地把当前 HEAD 推到 origin main 并确认远端一致。

用法：python tools/release/push_main.py [--branch main]
本机直连不稳时：export HTTPS_PROXY=http://<proxy-host>:<port> HTTP_PROXY=http://<proxy-host>:<port>
"""
import argparse
import subprocess
import sys
import time


def git(*args, timeout=120):
    p = subprocess.run(["git", *args], capture_output=True, text=True, timeout=timeout)
    return p.returncode, (p.stdout + p.stderr).strip()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--branch", default="main")
    args = ap.parse_args()
    head = git("rev-parse", "HEAD")[1]
    print("HEAD =", head, flush=True)
    backoff = 5
    for attempt in range(1, 13):
        rc, out = git("push", "origin", f"HEAD:refs/heads/{args.branch}", timeout=90)
        print(f"[{attempt}] push rc={rc}: {out.splitlines()[-1] if out else ''}", flush=True)
        if rc == 0:
            break
        time.sleep(backoff)
        backoff = min(backoff * 2, 30)
    else:
        sys.exit("push failed after retries")

    for attempt in range(1, 8):
        rc, out = git("ls-remote", "origin", f"refs/heads/{args.branch}")
        line = out.splitlines()[0] if out.splitlines() else ""
        if line.startswith(head):
            print(f"remote {args.branch} == HEAD:", head[:7], flush=True)
            sys.exit(0)
        print(f"[{attempt}] ls-remote not yet: {line[:70]}", flush=True)
        time.sleep(5)
    sys.exit("ls-remote verify failed")


if __name__ == "__main__":
    main()
