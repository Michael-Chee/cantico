#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""APK 条目级二进制补丁（CDP1 格式）生成 / 校验。

原理：APK 是一个 zip。跨版本未变化的条目（CRC/大小/压缩方式一致）其压缩数据逐字节相同，
补丁里只放一条 COPY(old偏移, 长度)；变化的条目、本地文件头、目录尾等直接放新字节 DATA。
手机上按补丁从旧 APK 复制区间 + 写入新字节，逐字节还原出与发布包完全一致的新 APK。

格式（小端）：
  header: b"CDP1" + int64 newSize
  records: 0x01 COPY  int64 oldOffset + int32 length
           0x02 DATA  int32 length + bytes
           0x00 END

用法：
  python apk_patch.py make   old.apk new.apk out.patch
  python apk_patch.py verify old.apk out.patch
  python apk_patch.py info   out.patch
"""
import hashlib
import struct
import sys
import zipfile

MAGIC = b"CDP1"
T_COPY, T_DATA, T_END = 1, 2, 0


def _local_header_len(f, off):
    f.seek(off)
    if f.read(4) != b"PK\x03\x04":
        raise ValueError("no local header at %d" % off)
    f.seek(off + 26)
    fn, ex = struct.unpack("<HH", f.read(4))
    return 30 + fn + ex


def _scan(path):
    f = open(path, "rb")
    z = zipfile.ZipFile(path)
    items = []
    for i in z.infolist():
        hl = _local_header_len(f, i.header_offset)
        items.append(dict(name=i.filename, off=i.header_offset, hl=hl,
                          csize=i.compress_size, size=i.file_size,
                          crc=i.CRC, ct=i.compress_type))
    z.close()
    items.sort(key=lambda x: x["off"])
    return f, items


def make(old_path, new_path, out_path):
    fo, old = _scan(old_path)
    fn, new = _scan(new_path)
    new_size = fn.seek(0, 2)
    om = {e["name"]: e for e in old}
    recs = []  # ("COPY", old_off, len) | ("DATA", bytes)
    cur = 0
    copied = data = 0

    for e in new:
        dstart = e["off"] + e["hl"]
        dend = dstart + e["csize"]
        if dstart > cur:
            recs.append(("DATA", fn_slice(fn, cur, dstart - cur)))
            data += dstart - cur
        oe = om.get(e["name"])
        copyable = (oe is not None and oe["crc"] == e["crc"] and
                    oe["csize"] == e["csize"] and oe["ct"] == e["ct"])
        if copyable:  # 校验原始压缩字节确实一致
            fo.seek(oe["off"] + oe["hl"]); a = fo.read(oe["csize"])
            fn.seek(dstart); b = fn.read(e["csize"])
            copyable = (a == b)
        if copyable:
            recs.append(("COPY", oe["off"] + oe["hl"], e["csize"]))
            copied += e["csize"]
        else:
            recs.append(("DATA", fn_slice(fn, dstart, e["csize"])))
            data += e["csize"]
        cur = dend
    if cur < new_size:
        recs.append(("DATA", fn_slice(fn, cur, new_size - cur)))
        data += new_size - cur

    # 合并相邻同类记录
    merged = []
    for r in recs:
        if merged and r[0] == "DATA" and merged[-1][0] == "DATA":
            merged[-1] = ("DATA", merged[-1][1] + r[1])
        elif merged and r[0] == "COPY" and merged[-1][0] == "COPY" \
                and merged[-1][1] + merged[-1][2] == r[1]:
            merged[-1] = ("COPY", merged[-1][1], merged[-1][2] + r[2])
        else:
            merged.append(r)

    with open(out_path, "wb") as out:
        out.write(MAGIC + struct.pack("<q", new_size))
        for r in merged:
            if r[0] == "COPY":
                out.write(struct.pack("<Bqi", T_COPY, r[1], r[2]))
            else:
                b = r[1]
                out.write(struct.pack("<Bi", T_DATA, len(b)))
                out.write(b)
        out.write(struct.pack("<B", T_END))
    print("patch: %s  size=%.2f MB  records=%d  copy=%.2f MB  data=%.2f MB" % (
        out_path, (len(MAGIC) + 8 + sum(1 + 13 if r[0] == "COPY" else 5 + len(r[1]) for r in merged) + 1) / 1048576.0,
        len(merged), copied / 1048576.0, data / 1048576.0))


def fn_slice(f, off, length):
    f.seek(off)
    return f.read(length)


def apply(old_path, patch_path, out_path):
    old = open(old_path, "rb")
    old.seek(0, 2)
    old_size = old.tell()
    with open(patch_path, "rb") as p, open(out_path, "wb") as out:
        if p.read(4) != MAGIC:
            raise ValueError("bad magic")
        new_size, = struct.unpack("<q", p.read(8))
        while True:
            t = p.read(1)
            if not t:
                raise ValueError("truncated patch")
            if t[0] == T_END:
                break
            if t[0] == T_COPY:
                off, ln = struct.unpack("<qi", p.read(12))
                if off < 0 or off + ln > old_size:
                    raise ValueError("copy out of range")
                old.seek(off)
                left = ln
                while left > 0:
                    b = old.read(min(left, 1 << 20))
                    if not b:
                        raise ValueError("old apk truncated")
                    out.write(b)
                    left -= len(b)
            elif t[0] == T_DATA:
                ln, = struct.unpack("<i", p.read(4))
                left = ln
                while left > 0:
                    b = p.read(min(left, 1 << 20))
                    if not b:
                        raise ValueError("patch truncated")
                    out.write(b)
                    left -= len(b)
            else:
                raise ValueError("bad record type %d" % t[0])
        if out.tell() != new_size:
            raise ValueError("size mismatch: %d != %d" % (out.tell(), new_size))
    return new_size


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            b = f.read(1 << 20)
            if not b:
                break
            h.update(b)
    return h.hexdigest()


def main(argv):
    cmd = argv[1] if len(argv) > 1 else ""
    if cmd == "make" and len(argv) == 5:
        make(argv[2], argv[3], argv[4])
    elif cmd == "verify" and len(argv) == 4:
        tmp = argv[3] + ".tmpcheck"
        apply(argv[2], argv[3], tmp)
        import os
        print("size=%d sha256=%s" % (os.path.getsize(tmp), sha256(tmp)))
        os.remove(tmp)
    elif cmd == "info" and len(argv) == 3:
        with open(argv[2], "rb") as p:
            assert p.read(4) == MAGIC
            print("newSize=%d" % struct.unpack("<q", p.read(8))[0])
    else:
        print(__doc__)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
