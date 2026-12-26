#!/usr/bin/env python3
"""一键发布 GitHub Release（幂等 + 网络自动重试）：推 tag -> 建 Release -> 上传 APK。

发布前请先确认：
1. 本地改动已 commit，且 main 已推送、GitHub Actions 单测通过（tools/release/wait_ci.py <sha>）；
2. 根目录已放好 APK（如 RootToolbox-3.0.4-release.apk），工作区干净；
3. release body 已写好（建议放 .toolchain/release_body_xxx.md，可含 __SHA256__ 占位符）。

用法：
    python tools/release/publish.py --tag v3.0.4 \\
        --apk RootToolbox-3.0.4-release.apk --body .toolchain/release_body_304.md
可选参数：
    --title "Root Toolbox v3.0.4"（默认 "Root Toolbox <tag>"）
    --repo p90rushb666/RootToolbox  --owner p90rushb666
    --expected-main <上版 tag 的 commit sha>   # 不填则跳过「远端 main 是否为预期」检查（仍要求 main 已是 HEAD 或刚推上去）
Token：优先环境变量 ROOTBOX_GH_TOKEN 或 GH_TOKEN；否则走 `git credential fill`（本机已存 GitHub 凭据）。
本机直连 github 不稳时加代理：export HTTPS_PROXY=http://<proxy-host>:<port> HTTP_PROXY=http://<proxy-host>:<port>
"""
import argparse
import hashlib
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request

API = "https://api.github.com"


def git(*args, check=True, env=None, timeout=None):
    p = subprocess.run(["git", *args], capture_output=True, text=True, env=env, timeout=timeout)
    if p.returncode and check:
        raise RuntimeError(f"git {' '.join(args[:2])} 失败：{(p.stderr.strip() or p.stdout.strip())[:300]}")
    return p.stdout.strip()


def resolve_token():
    for name in ("ROOTBOX_GH_TOKEN", "GH_TOKEN"):
        t = os.environ.get(name, "").strip()
        if t:
            return t
    p = subprocess.run(
        ["git", "credential", "fill"],
        input="protocol=https\nhost=github.com\n\n",
        capture_output=True, text=True,
        env={**os.environ, "GIT_TERMINAL_PROMPT": "0"},
    )
    for line in p.stdout.splitlines():
        if line.startswith("password="):
            return line[len("password="):].strip()
    sys.exit("没有可用 GitHub Token：设置 ROOTBOX_GH_TOKEN，或先在本机保存 git 的 GitHub 凭据")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--tag", required=True)
    ap.add_argument("--apk", required=True)
    ap.add_argument("--body", required=True)
    ap.add_argument("--title")
    ap.add_argument("--repo", default="p90rushb666/RootToolbox")
    ap.add_argument("--owner", default="p90rushb666")
    ap.add_argument("--expected-main", default="")
    ap.add_argument("--deadline-minutes", type=int, default=15)
    args = ap.parse_args()
    tag, title, apk = args.tag, args.title or f"Root Toolbox {args.tag}", args.apk
    repo, owner = args.repo, args.owner
    token = resolve_token()

    def api(method, path, payload=None):
        data = json.dumps(payload).encode() if payload is not None else None
        last = None
        for attempt in range(4):
            req = urllib.request.Request(
                API + path, data=data, method=method,
                headers={
                    "Authorization": f"Bearer {token}",
                    "Accept": "application/vnd.github+json",
                    "X-GitHub-Api-Version": "2022-11-28",
                    "Content-Type": "application/json",
                },
            )
            try:
                with urllib.request.urlopen(req, timeout=30) as r:
                    return r.status, json.loads(r.read().decode() or "{}")
            except urllib.error.HTTPError as e:
                try:
                    body = json.loads(e.read().decode() or "{}")
                except Exception:
                    body = {}
                return e.code, body
            except Exception as e:
                last = e
                time.sleep(3)
        raise RuntimeError(f"API {method} {path} 连接失败：{last}")

    def upload_asset(release_id, path):
        url = f"https://uploads.github.com/repos/{repo}/releases/{release_id}/assets?name={apk}"
        last = None
        for attempt in range(3):
            req = urllib.request.Request(
                url, data=open(path, "rb").read(), method="POST",
                headers={
                    "Authorization": f"Bearer {token}",
                    "Accept": "application/vnd.github+json",
                    "X-GitHub-Api-Version": "2022-11-28",
                    "Content-Type": "application/vnd.android.package-archive",
                },
            )
            try:
                with urllib.request.urlopen(req, timeout=300) as r:
                    return r.status, json.loads(r.read().decode() or "{}")
            except urllib.error.HTTPError as e:
                try:
                    return e.code, json.loads(e.read().decode() or "{}")
                except Exception:
                    return e.code, {}
            except Exception as e:
                last = e
                if attempt < 2:
                    time.sleep(5)
        raise RuntimeError(f"上传资产连接失败：{last}")

    if git("status", "--porcelain"):
        sys.exit("工作区不干净，请先提交")
    if not os.path.isfile(apk):
        sys.exit(f"缺少 {apk}")
    if not os.path.isfile(args.body):
        sys.exit(f"缺少文案 {args.body}")
    sha = hashlib.sha256(open(apk, "rb").read()).hexdigest()
    size = os.path.getsize(apk)
    head = git("rev-parse", "HEAD")
    raw_body = open(args.body, encoding="utf-8").read()
    body = raw_body.replace("__SHA256__", sha)
    if sha not in body:
        sys.exit("文案里既没有 __SHA256__ 占位符，也没有当前 APK 的 SHA-256，请先补上")
    print("本地 HEAD =", head, "| APK =", size, "B | sha256 =", sha, flush=True)

    push_env = {**os.environ, "GIT_TERMINAL_PROMPT": "0", "GCM_INTERACTIVE": "never"}
    url = f"https://x-access-token:{token}@github.com/{repo}.git"
    started = time.time()
    backoff = 10
    while True:
        if time.time() - started > args.deadline_minutes * 60:
            sys.exit("发布超时：请稍后重跑本脚本（幂等，可安全重试）")
        try:
            st, me = api("GET", "/user")
            if st != 200:
                sys.exit(f"Token 校验失败：HTTP {st} {me.get('message')}")
            if me.get("login") != owner:
                sys.exit(f"Token 属于 {me.get('login')}，不是 {owner}")

            # 1) main：只允许 已推送（=HEAD） 或 尚未推送（=expected-main）
            st, ref = api("GET", f"/repos/{repo}/git/ref/heads/main")
            if st != 200:
                raise RuntimeError(f"查询远端 main 失败：HTTP {st} {ref.get('message')}")
            remote_main = ref["object"]["sha"]
            if remote_main == head:
                print("== 1. main 已在远端 — 跳过 ==", flush=True)
            elif args.expected_main and remote_main == args.expected_main:
                print(f"== 1. 推送 main（{remote_main[:7]} -> {head[:7]}） ==", flush=True)
                git("-c", "credential.helper=", "push", url, "HEAD:refs/heads/main", env=push_env, timeout=120)
                st, ref = api("GET", f"/repos/{repo}/git/ref/heads/main")
                if st != 200 or ref["object"]["sha"] != head:
                    raise RuntimeError("push 后远端 main 与 HEAD 不一致")
                print("   main 已推送", flush=True)
            else:
                sys.exit(f"远端 main 既不是 HEAD 也不是 --expected-main（{remote_main}），中止；先用 tools/release/push_main.py")

            # 2) tag（annotated tag，指向 HEAD）
            st, _ = api("GET", f"/repos/{repo}/git/ref/tags/{tag}")
            if st == 200:
                print(f"== 2. tag {tag} 已存在 — 跳过 ==", flush=True)
            else:
                print(f"== 2. 推送 tag {tag} ==", flush=True)
                if not git("tag", "-l", tag, check=False):
                    git("tag", "-a", tag, "-m", title)
                git("-c", "credential.helper=", "push", url, tag, env=push_env, timeout=120)
                st, _ = api("GET", f"/repos/{repo}/git/ref/tags/{tag}")
                if st != 200:
                    raise RuntimeError(f"push 后查不到 tag {tag}")

            # 3) Release
            print("== 3. 创建 / 复用 Release ==", flush=True)
            st, rel = api("POST", f"/repos/{repo}/releases", {
                "tag_name": tag, "target_commitish": "main", "name": title,
                "body": body, "draft": False, "prerelease": False,
            })
            if st == 422 and "already_exists" in json.dumps(rel):
                st, rel = api("GET", f"/repos/{repo}/releases/tags/{tag}")
            if st not in (200, 201):
                if st >= 500:
                    raise RuntimeError(f"创建 Release 服务端错误：HTTP {st}")
                sys.exit(f"创建 Release 失败：HTTP {st} {rel.get('message')}")
            print("  ", rel["html_url"], flush=True)

            # 4) 资产
            if any(a["name"] == apk for a in rel.get("assets", [])):
                print("== 4. APK 已上传 — 跳过 ==", flush=True)
            else:
                print("== 4. 上传 APK ==", flush=True)
                st, asset = upload_asset(rel["id"], apk)
                if st != 201:
                    raise RuntimeError(f"上传失败：HTTP {st} {asset.get('message')}")
                print("  ", asset["browser_download_url"], flush=True)

            # 5) 自检
            st, rel2 = api("GET", f"/repos/{repo}/releases/tags/{tag}")
            assets = [(a["name"], a["size"]) for a in rel2.get("assets", [])]
            ok_asset = any(n == apk and int(sz) == size for n, sz in assets)
            ok_sha = sha in rel2.get("body", "")
            print("== 5. 自检 ==", flush=True)
            print("   tag =", rel2.get("tag_name"), "| draft =", rel2.get("draft"), "| prerelease =", rel2.get("prerelease"), flush=True)
            print("   body 内 SHA 一致 =", ok_sha, "| APK 尺寸一致 =", ok_asset, assets, flush=True)
            if not (ok_sha and ok_asset):
                raise RuntimeError("Release 自检未通过")
            cfg = open(".git/config", encoding="utf-8", errors="ignore").read()
            print("   .git/config", "发现 Token（请清理）" if token in cfg else "无 Token 残留", flush=True)
            print("== 完成 ==", flush=True)
            print(f"   done: https://github.com/{repo}/releases/tag/{tag}", flush=True)
            break
        except Exception as e:  # 网络/临时失败：退避重试
            elapsed = int(time.time() - started)
            print(f"[{elapsed:4d}s] 失败：{e} — {backoff}s 后重试", flush=True)
            time.sleep(backoff)
            backoff = min(backoff * 2, 60)


if __name__ == "__main__":
    main()
