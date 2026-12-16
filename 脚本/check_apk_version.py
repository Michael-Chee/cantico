#!/usr/bin/env python3
"""校验 APK 的 versionCode/versionName 与 build.gradle 一致。

用途：打新包.ps1 编译后调用，防止“build.gradle 改了但 APK 没重编译”
或“update.json 版本与安装包不一致”导致 App 反复提示更新。

用法：
  python 脚本/check_apk_version.py --apk 安装包/同声Cantico-1.22.apk --gradle android/app/build.gradle
"""
from __future__ import annotations

import argparse
import re
import struct
import zipfile
from pathlib import Path


def parse_axml_manifest(buf: bytes) -> dict[str, str]:
    """从二进制 AndroidManifest.xml（AXML）中取 manifest 元素的属性。"""
    offset = 8
    strings: list[str] = []
    while offset + 8 <= len(buf):
        chunk_type, _header_size, chunk_size = struct.unpack("<HHI", buf[offset:offset + 8])
        if chunk_type == 0x0001:
            count, _style_count, flags, string_start, _style_start = struct.unpack(
                "<IIIII", buf[offset + 8:offset + 28]
            )
            is_utf8 = bool(flags & 0x100)
            offsets = struct.unpack("<%dI" % count, buf[offset + 28:offset + 28 + 4 * count])
            base = offset + string_start
            for item in offsets:
                pos = base + item
                if is_utf8:
                    pos += 1
                    if buf[pos - 1] & 0x80:
                        pos += 1
                    length = buf[pos]
                    pos += 1
                    if length & 0x80:
                        length = ((length & 0x7F) << 8) | buf[pos]
                        pos += 1
                    strings.append(buf[pos:pos + length].decode("utf-8", "replace"))
                else:
                    length = struct.unpack("<H", buf[pos:pos + 2])[0]
                    pos += 2
                    if length & 0x8000:
                        length = ((length & 0x7FFF) << 16) | struct.unpack("<H", buf[pos:pos + 2])[0]
                        pos += 2
                    strings.append(buf[pos:pos + length * 2].decode("utf-16le", "replace"))
        elif chunk_type == 0x0102:
            _ns, name_index = struct.unpack("<II", buf[offset + 16:offset + 24])
            attr_start, attr_size, attr_count = struct.unpack("<HHH", buf[offset + 24:offset + 30])
            tag = strings[name_index] if name_index < len(strings) else ""
            if tag == "manifest":
                result: dict[str, str] = {}
                base = offset + 16 + attr_start
                for index in range(attr_count):
                    attr = buf[base + index * attr_size: base + (index + 1) * attr_size]
                    _ans, name_index, raw_index = struct.unpack("<III", attr[:12])
                    data_type = attr[15]
                    data = struct.unpack("<I", attr[16:20])[0]
                    key = strings[name_index] if name_index < len(strings) else ""
                    raw = strings[raw_index] if raw_index < len(strings) else ""
                    if key in ("versionCode", "versionName", "package"):
                        result[key] = raw if data_type == 0x03 else str(data)
                return result
        offset += chunk_size
    return {}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--gradle", type=Path, required=True)
    args = parser.parse_args()

    with zipfile.ZipFile(args.apk) as archive:
        manifest = parse_axml_manifest(archive.read("AndroidManifest.xml"))

    gradle = args.gradle.read_text(encoding="utf-8")
    code_match = re.search(r"versionCode\s+(\d+)", gradle)
    name_match = re.search(r'versionName\s+"([^"]+)"', gradle)
    if not code_match or not name_match:
        raise SystemExit("build.gradle 中找不到 versionCode/versionName")

    expected_code, expected_name = code_match.group(1), name_match.group(1)
    actual_code, actual_name = manifest.get("versionCode"), manifest.get("versionName")
    print(f"APK:    versionCode={actual_code} versionName={actual_name}")
    print(f"gradle: versionCode={expected_code} versionName={expected_name}")

    if actual_code != expected_code or actual_name != expected_name:
        raise SystemExit("版本不一致：APK 与 build.gradle 对不上")
    print("版本一致")


if __name__ == "__main__":
    main()
