#!/usr/bin/env python3
"""刷新 APK 内置的 Google 吊销列表快照。

用法（项目根目录，标准库即可；默认联网）：
    python tools/revocation/update_bundled.py

把已经下载好的 Google 原始响应用于离线生成（并固定抓取时间）：
    python tools/revocation/update_bundled.py --input status.json \\
        --fetched-at-ms 1798115150866

输出 `app/src/main/assets/revocation-status.json`，格式与应用缓存相同：
`fetchedAt` 为抓取时刻（毫秒），`entries` 为「小写十六进制序列号 → 吊销原因」。
"""
import argparse
import hashlib
import json
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "app/src/main/assets/revocation-status.json"
STATUS_URL = "https://android.googleapis.com/attestation/status"
MAX_BYTES = 16 * 1024 * 1024


def download(url):
    req = urllib.request.Request(
        url,
        headers={"Accept": "application/json", "User-Agent": "RootToolbox-revocation-updater"},
    )
    with urllib.request.urlopen(req, timeout=60) as resp:
        if resp.status != 200:
            raise RuntimeError(f"HTTP {resp.status}")
        raw = resp.read(MAX_BYTES + 1)
    if len(raw) > MAX_BYTES:
        raise RuntimeError(f"响应超过 {MAX_BYTES} 字节上限")
    return raw


def normalize(payload, fetched_at_ms):
    if not isinstance(payload, dict) or not isinstance(payload.get("entries"), dict):
        raise ValueError("Google 响应缺少 entries 对象")
    entries = {}
    for serial, item in payload["entries"].items():
        serial = str(serial).lower()
        # Google 的键混有十进制数字串和十六进制序列号（可能带大写字母）；
        # 应用匹配时会转小写，这里统一成小写十六进制并保留全部原始条目。
        if not serial or any(ch not in "0123456789abcdef" for ch in serial):
            raise ValueError(f"非法证书序列号：{serial!r}")
        if not isinstance(item, dict):
            raise ValueError(f"序列号 {serial} 对应的条目不是对象")
        # 与 RevocationStore.fetch 的解析规则保持一致：有 status 才收录。
        if not item.get("status"):
            continue
        entries[serial.lower()] = str(item.get("reason") or "")
    if not entries:
        raise ValueError("吊销列表为空")
    ordered = dict(sorted(entries.items()))
    return {"fetchedAt": int(fetched_at_ms), "entries": ordered}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, help="已下载的 Google 原始响应；省略则联网获取")
    parser.add_argument(
        "--fetched-at-ms",
        type=int,
        help="抓取时刻的 Unix 毫秒时间戳；离线转换时用于固定快照时间，默认当前时间",
    )
    args = parser.parse_args()

    if args.input:
        raw = args.input.read_bytes()
        if len(raw) > MAX_BYTES:
            raise SystemExit(f"输入文件超过 {MAX_BYTES} 字节上限")
    else:
        raw = download(STATUS_URL)
    fetched_at_ms = args.fetched_at_ms if args.fetched_at_ms is not None else time.time_ns() // 1_000_000
    if fetched_at_ms <= 0:
        raise SystemExit("--fetched-at-ms 必须大于 0")

    snapshot = normalize(json.loads(raw.decode("utf-8")), fetched_at_ms)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(
        json.dumps(snapshot, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
        newline="\n",
    )
    print(f"已写入 {OUT.relative_to(ROOT)}：{len(snapshot['entries'])} 条，fetchedAt={fetched_at_ms}")
    print(f"原始响应 SHA-256：{hashlib.sha256(raw).hexdigest()}")


if __name__ == "__main__":
    main()
