#!/usr/bin/env python3
"""从 tools/i18n/en_all.json 生成 app/src/main/java/dev/mochi/rootbox/i18n/I18nEn.kt。

用法（在任意目录均可）：
    python tools/i18n/gen_en_kt.py

说明：en_all.json 是英文词条唯一真源（中文原文 key → English）。新增/修改 T()/tf()/tp() 文案后，
把它加进 en_all.json，再跑本脚本与 verify_i18n.py。写文件固定 LF，避免 Windows 下 CRLF 噪声。
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "tools/i18n/en_all.json"
OUT = ROOT / "app/src/main/java/dev/mochi/rootbox/i18n/I18nEn.kt"
PART_SIZE = 300


def kstr(s: str) -> str:
    out = []
    for ch in s:
        if ch == "\\":
            out.append("\\\\")
        elif ch == '"':
            out.append('\\"')
        elif ch == "$":
            out.append("\\$")
        elif ch == "\n":
            out.append("\\n")
        elif ch == "\r":
            out.append("\\r")
        elif ch == "\t":
            out.append("\\t")
        else:
            out.append(ch)
    return '"' + "".join(out) + '"'


def main() -> None:
    raw = SRC.read_bytes()
    if raw.startswith(b"\xef\xbb\xbf"):
        raise SystemExit("en_all.json 不应带 BOM")
    trans = json.loads(raw.decode("utf-8"))
    items = sorted(trans.items())
    parts = [items[i:i + PART_SIZE] for i in range(0, len(items), PART_SIZE)]

    lines = [
        "package dev.mochi.rootbox.i18n",
        "",
        "/** 英文词条表：中文原文（T/tf/tp 的 key）→ English，按分片避免单个方法过大。 */",
        "object I18nEn {",
        "    val translations: Map<String, String> = buildMap {",
    ]
    for idx in range(1, len(parts) + 1):
        lines.append(f"        putAll(part{idx}())")
    lines.append("    }")
    for idx, part in enumerate(parts, 1):
        lines.append("")
        lines.append(f"    private fun part{idx}(): Map<String, String> = mapOf(")
        for k, v in part:
            lines.append(f"        {kstr(k)} to {kstr(v)},")
        lines.append("    )")
    lines.append("}")

    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print(f"generated entries {len(items)} parts {len(parts)} -> {OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
