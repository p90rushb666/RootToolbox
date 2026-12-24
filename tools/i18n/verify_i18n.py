#!/usr/bin/env python3
"""校验全量中英双语是否齐全、有没有漏翻的中文硬编码。

用法（在任意目录均可）：
    python tools/i18n/verify_i18n.py

检查项：
1. 源码里所有 T("…") / tf("…") / tp(n, "…") 的字面量 key（+ 枚举手动清单）都在 en_all.json 里；
2. 非日志行里是否残留未走 T/tf/tp 的中文字符串字面量（枚举原始值除外，且其译文也必须在表里）；
3. res/values/strings.xml 与 res/values-en/strings.xml 的 key 集合一致。
退出码：有缺翻 / 残留 / XML 不一致时非 0。
"""
import json
import os
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT / "app/src/main/java/dev/mochi/rootbox"
TRANS_FILE = ROOT / "tools/i18n/en_all.json"

MANUAL = [
    "默认排序", "收藏置顶，可用优先，最近更新在前", "最晚到期", "到期时间越晚越靠前，无到期时间排最后",
    "最近更新", "按索引更新时间倒序", "名称", "按文件名 / 编号字母序", "品牌", "按 RKP 设备品牌字母序",
    "用户应用", "只编译第三方（非系统）应用", "全部应用", "包含系统应用，耗时更长",
    "快速", "只做必要的校验与快速编译，速度最快", "热点", "按配置文件编译热点代码，日常推荐",
    "全量", "全量 AOT 编译，占用空间最大、启动最快",
    "系统档位", "2 线程", "4 线程", "8 线程", "全开",
    "异常", "注意", "未确认", "正常",
    "运行环境", "密钥模块", "备份中心", "密钥库", "密钥检测", "设置", "诊断",
]


def decode_escape(s, j):
    if j + 1 >= len(s):
        return "", len(s)
    c = s[j + 1]
    mapping = {"n": "\n", "t": "\t", "r": "\r", "\\": "\\", '"': '"', "'": "'", "$": "$", "b": "\b", "f": "\f"}
    if c in mapping:
        return mapping[c], j + 2
    if c == "u" and j + 6 <= len(s):
        try:
            return chr(int(s[j + 2:j + 6], 16)), j + 6
        except ValueError:
            pass
    return c, j + 2


def find_matching_brace(s, start):
    depth = 1
    j = start
    n = len(s)
    while j < n:
        c = s[j]
        if c == '"':
            if s.startswith('"""', j):
                j += 3
                while j < n and not s.startswith('"""', j):
                    j += 2 if s[j] == "\\" else 1
                j += 3
                continue
            j += 1
            while j < n:
                if s[j] == "\\":
                    j += 2
                    continue
                if s[j] == '"':
                    j += 1
                    break
                if s[j] == "$" and j + 1 < n and s[j + 1] == "{":
                    j = find_matching_brace(s, j + 2) + 1
                    continue
                j += 1
            continue
        if c == "'":
            j += 1
            while j < n:
                if s[j] == "\\":
                    j += 2
                    continue
                if s[j] == "'":
                    j += 1
                    break
                j += 1
            continue
        if c == "/" and j + 1 < n and s[j + 1] == "/":
            while j < n and s[j] != "\n":
                j += 1
            continue
        if c == "/" and j + 1 < n and s[j + 1] == "*":
            j += 2
            while j + 1 < n and not (s[j] == "*" and s[j + 1] == "/"):
                j += 1
            j += 2
            continue
        if c == "{":
            depth += 1
        elif c == "}":
            depth -= 1
            if depth == 0:
                return j
        j += 1
    return n - 1


def parse_string(s, i):
    """Parse Kotlin regular string starting at s[i] == '"'. Returns (end_idx, segments, exprs)."""
    assert s[i] == '"'
    n = len(s)
    j = i + 1
    segments = [""]
    exprs = []
    while j < n:
        c = s[j]
        if c == "\\":
            dec, nj = decode_escape(s, j)
            segments[-1] += dec
            j = nj
            continue
        if c == '"':
            return j + 1, segments, exprs
        if c == "$" and j + 1 < n and s[j + 1] == "{":
            k = find_matching_brace(s, j + 2)
            exprs.append(s[ j + 2:k].strip())
            segments.append("")
            j = k + 1
            continue
        if c == "$" and j + 1 < n and (s[j + 1].isalpha() or s[j + 1] == "_"):
            k = j + 1
            while k < n and (s[k].isalnum() or s[k] == "_"):
                k += 1
            exprs.append(s[j + 1:k])
            segments.append("")
            j = k
            continue
        segments[-1] += c
        j += 1
    return n, segments, exprs


def skip_ws(s, i):
    while i < len(s) and s[i] in " \t\r\n":
        i += 1
    return i


def extract_keys():
    keys = {}
    for dp, _, fs in os.walk(SRC):
        for f in sorted(fs):
            if not f.endswith(".kt") or f in ("I18n.kt", "I18nEn.kt"):
                continue
            p = Path(dp) / f
            rel = p.relative_to(SRC).as_posix()
            s = p.read_text(encoding="utf-8")
            n = len(s)
            i = 0
            while i < n:
                if s.startswith("//", i):
                    e = s.find("\n", i)
                    i = n if e == -1 else e
                    continue
                if s.startswith("/*", i):
                    depth = 1
                    j = i + 2
                    while j < n and depth > 0:
                        if s.startswith("/*", j):
                            depth += 1
                            j += 2
                        elif s.startswith("*/", j):
                            depth -= 1
                            j += 2
                        else:
                            j += 1
                    i = j
                    continue
                if s[i] == '"':
                    if s.startswith('"""', i):
                        e = s.find('"""', i + 3)
                        i = n if e == -1 else e + 3
                    else:
                        e, _, _ = parse_string(s, i)
                        i = e
                    continue
                if s[i] in "Tt":
                    m = re.match(r"(T|tf|tp)\s*\(", s[i:])
                    if m and (i == 0 or not (s[i - 1].isalnum() or s[i - 1] == "_")):
                        name = m.group(1)
                        j = skip_ws(s, i + m.end())
                        if name == "tp":
                            depth = 0
                            while j < n:
                                if s[j] == "(":
                                    depth += 1
                                elif s[j] == ")":
                                    depth -= 1
                                elif s[j] == "," and depth == 0:
                                    j += 1
                                    break
                                j += 1
                                if j < n and s[j] == '"':
                                    end, _, _ = parse_string(s, j)
                                    j = end
                            j = skip_ws(s, j)
                        if j < n and s[j] == '"' and not s.startswith('"""', j):
                            e, segs, exprs = parse_string(s, j)
                            if not exprs:
                                key = "".join(segs)
                                keys.setdefault(key, []).append(f"{rel}:{s.count(chr(10), 0, i) + 1}")
                            i = e
                            continue
                i += 1
    for k in MANUAL:
        keys.setdefault(k, ["manual-enum"])
    return keys


def main() -> int:
    raw = TRANS_FILE.read_bytes()
    if raw.startswith(b"\xef\xbb\xbf"):
        print("FAIL en_all.json 带 BOM")
        return 1
    trans = json.loads(raw.decode("utf-8"))
    keys = extract_keys()

    missing = [k for k in keys if k not in trans]
    extra = [k for k in trans if k not in keys]
    print(f"used keys {len(keys)} translated {len(trans)} missing {len(missing)} extra {len(extra)}")
    for k in missing[:30]:
        print("MISSING", repr(k), keys[k][:2])
    for k in extra[:15]:
        print("EXTRA", repr(k))

    # 扫描未走 i18n 的中文字符串字面量（日志行与枚举原始值除外）
    strlit = re.compile(r'"(?:[^"\\]|\\.)*"')
    others = []
    for dp, _, fs in os.walk(SRC):
        for f in sorted(fs):
            if not f.endswith(".kt") or f in ("I18n.kt", "I18nEn.kt"):
                continue
            p = Path(dp) / f
            for no, ln in enumerate(p.read_text(encoding="utf-8").splitlines(), 1):
                code = ln.split("//")[0]
                if code.lstrip().startswith("*") or code.lstrip().startswith("/*"):
                    continue
                for m in strlit.finditer(code):
                    v = m.group(0)[1:-1]
                    if not any("\u4e00" <= c <= "\u9fff" or "\u3000" <= c <= "\u303f" or "\uff00" <= c <= "\uffef" for c in v):
                        continue
                    pre = code[:m.start()].rstrip()
                    if re.search(r"(?:^|[^A-Za-z0-9_])(T|tf|tp)\($", pre):
                        continue
                    if re.search(r"\b(?:DiagLog|Log)\.", code):
                        continue
                    others.append((p.relative_to(SRC).as_posix(), no, ln.strip()[:120], v))
    non_enum = [x for x in others if not re.match(r"^[A-Z][A-Z0-9_]*\(", x[2])]
    enum_vals = {x[3] for x in others if re.match(r"^[A-Z][A-Z0-9_]*\(", x[2])}
    enum_missing = [v for v in sorted(enum_vals) if v not in trans]
    print(f"raw non-log literals {len(others)} non-enum {len(non_enum)} enum-missing {len(enum_missing)}")
    for x in non_enum[:20]:
        print("RAW", x[0], x[1], x[3][:60])
    for v in enum_missing[:20]:
        print("ENUM-MISSING", repr(v))

    # XML 中英 key 对齐
    import re as _re
    zh_xml = (ROOT / "app/src/main/res/values/strings.xml").read_text(encoding="utf-8")
    en_xml = (ROOT / "app/src/main/res/values-en/strings.xml").read_text(encoding="utf-8")
    kz = set(_re.findall(r'<string name="([^"]+)"', zh_xml))
    ke = set(_re.findall(r'<string name="([^"]+)"', en_xml))
    xml_diff = sorted(kz ^ ke)
    print(f"xml strings zh {len(kz)} en {len(ke)} diff {len(xml_diff)}")
    for k in xml_diff[:20]:
        print("XML-DIFF", k)

    ok = not missing and not non_enum and not enum_missing and not xml_diff
    print("I18N", "PASS" if ok else "FAIL")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
