#!/usr/bin/env python3
"""发布后独立核对：远端 main/tag/Release/资产/下载字节/CI 与本地完全一致。

用法：
    python tools/release/verify_release.py --tag v3.0.4 \\
        --apk RootToolbox-3.0.4-release.apk --body .toolchain/release_body_304.md
可选：--repo p90rushb666/RootToolbox --prev-tag v3.0.3
本机直连不稳时加代理：export HTTPS_PROXY=http://<proxy-host>:<port> HTTP_PROXY=http://<proxy-host>:<port>
"""
import argparse
import hashlib
import json
import subprocess
import sys
import time
import urllib.request

UA = {"User-Agent": "RootToolbox-release-check"}


def sh(*args, timeout=60):
    p = subprocess.run(["git", *args], capture_output=True, text=True, timeout=timeout)
    return p.returncode, (p.stdout + p.stderr).strip()


def sha_bytes(b):
    return hashlib.sha256(b).hexdigest()


def get(url, timeout=120, accept="*/*", retries=6):
    last = None
    for _ in range(retries):
        try:
            req = urllib.request.Request(url, headers={**UA, "Accept": accept})
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.status, r.headers, r.read()
        except Exception as e:
            last = e
            time.sleep(3)
    raise RuntimeError(f"GET {url} 失败：{last}")


def get_json(url):
    st, _, raw = get(url, 40, "application/vnd.github+json")
    return st, json.loads(raw.decode("utf-8"))


def ls_remote(*refs):
    last = None
    for _ in range(4):
        rc, out = sh("ls-remote", "origin", *refs)
        lines = [l for l in out.splitlines() if "\t" in l]
        if rc == 0 and lines:
            return dict((name, sha) for sha, name in (l.split("\t", 1) for l in lines))
        last = out
        time.sleep(4)
    raise RuntimeError(f"git ls-remote 失败：{last}")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--tag", required=True)
    ap.add_argument("--apk", required=True)
    ap.add_argument("--body", required=True)
    ap.add_argument("--repo", default="p90rushb666/RootToolbox")
    ap.add_argument("--prev-tag", default="")
    args = ap.parse_args()
    tag, apk, body_path, repo = args.tag, args.apk, args.body, args.repo
    title = f"Root Toolbox {tag}"
    head = sh("rev-parse", "HEAD")[1]
    apk_bytes = open(apk, "rb").read()
    apk_sha, apk_size = sha_bytes(apk_bytes), len(apk_bytes)
    local_body = open(body_path, encoding="utf-8").read()
    accepted_bodies = {local_body}
    if "__SHA256__" in local_body:
        accepted_bodies.add(local_body.replace("__SHA256__", apk_sha))
    print("local HEAD:", head)
    print("local APK :", apk_size, "B", apk_sha, "\n")

    ok = True

    def check(name, cond, extra=""):
        nonlocal ok
        ok = ok and bool(cond)
        print(("PASS  " if cond else "FAIL  ") + name + (f"  [{extra}]" if extra else ""))

    refs = ls_remote("refs/heads/main", f"refs/tags/{tag}", f"refs/tags/{tag}^{{}}")
    check("remote main == local HEAD", refs.get("refs/heads/main") == head, head[:7])
    check(f"tag {tag} 解引用 == local HEAD", refs.get(f"refs/tags/{tag}^{{}}") == head, (refs.get(f"refs/tags/{tag}^{{}}") or "")[:7])
    tag_obj = refs.get(f"refs/tags/{tag}", "")
    check("tag 为 annotated tag", tag_obj not in ("", head), tag_obj[:7])
    rc, diff = sh("diff", "--name-only", f"{tag}..HEAD")
    check("tag 与 main 无差异", diff == "", diff or "none")
    st, tag_api = get_json(f"https://api.github.com/repos/{repo}/git/tags/{tag_obj}")
    check(f"tag message == {title}", (tag_api.get("message") or "").strip() == title, (tag_api.get("message") or "").strip())
    check("tag 指向 commit == HEAD", (tag_api.get("object") or {}).get("sha") == head)

    st, rel = get_json(f"https://api.github.com/repos/{repo}/releases/tags/{tag}")
    check("releases/tags 200", st == 200)
    check("tag_name / name", rel.get("tag_name") == tag and rel.get("name") == title, f"{rel.get('tag_name')} / {rel.get('name')}")
    check("非 draft / 非 prerelease", rel.get("draft") is False and rel.get("prerelease") is False)
    check("Release body 与本地文案一致", (rel.get("body") or "") in accepted_bodies, f"{len(rel.get('body') or '')} chars")
    check("body 含 APK SHA-256", apk_sha in (rel.get("body") or ""))
    st, latest = get_json(f"https://api.github.com/repos/{repo}/releases/latest")
    check(f"latest release == {tag}", latest.get("tag_name") == tag, latest.get("tag_name") or "")

    assets = rel.get("assets", [])
    asset = assets[0] if len(assets) == 1 else {}
    check("资产数量 == 1", len(assets) == 1, str([a.get("name") for a in assets]))
    check("资产名 / 状态", asset.get("name") == apk and asset.get("state") == "uploaded", f"{asset.get('name')} / {asset.get('state')}")
    check("资产大小 == 本地", asset.get("size") == apk_size, str(asset.get("size")))
    check("GitHub digest == 本地 SHA-256", (asset.get("digest") or "") == f"sha256:{apk_sha}", asset.get("digest") or "")

    st, _, data = get(asset.get("browser_download_url", ""), timeout=180)
    check("重新下载资产 == 本地字节", st == 200 and data == apk_bytes, f"{len(data)} B")
    check("下载资产 SHA-256 一致", sha_bytes(data) == apk_sha, sha_bytes(data)[:16] + "…")

    st, _, exp_html = get(f"https://github.com/{repo}/releases/expanded_assets/{tag}", 60)
    exp = exp_html.decode("utf-8", "ignore")
    # GitHub 资产区按 3 位有效数字显示大小（如 11.4 MB / 7.35 MB）；两位小数仅兼容旧页面。
    size_txt = f"{apk_size / 1048576:.3g} MB"
    legacy_size_txt = f"{apk_size / 1048576:.2f} MB"
    check(
        f"资产区含下载链接与 {size_txt}",
        f"/releases/download/{tag}/{apk}" in exp and (size_txt in exp or legacy_size_txt in exp),
    )

    st, _, page = get(f"https://github.com/{repo}/releases/tag/{tag}", 60)
    html = page.decode("utf-8", "ignore")
    check("Release 页面 200 且含标题", st == 200 and title in html)

    st, _, raw = get(f"https://raw.githubusercontent.com/{repo}/main/README.md", 60)
    local_readme = open("README.md", "rb").read()
    check("远端 main README == 本地", st == 200 and raw.replace(b"\r\n", b"\n") == local_readme.replace(b"\r\n", b"\n"), f"{len(raw)}B")

    if args.prev_tag:
        st, prev = get_json(f"https://api.github.com/repos/{repo}/releases/tags/{args.prev_tag}")
        prev_assets = [(a.get("name"), a.get("size")) for a in prev.get("assets", [])]
        check(f"上一个 Release {args.prev_tag} 仍完好", st == 200 and prev.get("tag_name") == args.prev_tag and bool(prev_assets), str(prev_assets))

    try:
        st, runs = get_json(f"https://api.github.com/repos/{repo}/actions/runs?head_sha={head}&per_page=5")
        rs = runs.get("workflow_runs", [])
        info = [(r.get("name"), r.get("status"), r.get("conclusion"), r.get("run_number")) for r in rs]
        check("GitHub Actions 单测在 main HEAD 上 success", any(r.get("name") == "Unit tests" and r.get("conclusion") == "success" for r in rs), str(info))
    except Exception as ex:
        check("GitHub Actions 单测在 main HEAD 上 success", False, f"query failed: {ex}")

    check("本地工作区干净", sh("status", "--porcelain")[1] == "")
    cfg = open(".git/config", encoding="utf-8", errors="ignore").read()
    check(".git/config 无 token 残留", "x-access-token:" not in cfg and "@github.com" not in cfg)

    print("\n" + ("ALL PASS" if ok else "SOME CHECKS FAILED"))
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
