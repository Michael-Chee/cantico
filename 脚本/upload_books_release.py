#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""把歌本资源包（zip）上传到 Gitee 仓库的发行版（Release）附件。

用法（在工程根目录）：
    python 脚本/upload_books_release.py --tag books-v1
    python 脚本/upload_books_release.py --tag books-v1 --dir 安装包/歌本包 --only b11 b12
    python 脚本/upload_books_release.py --tag books-v1 --force      # 覆盖同名附件

令牌来源（按优先级）：
    1) --token-file 指定的文件（默认 gitee_token.txt，已在 .gitignore 中）
    2) 环境变量 GITEE_TOKEN
令牌只用于请求，不会被打印或写进任何产物。

流程：找到/创建发行版 -> 逐个上传附件 -> 用公开下载地址核对 HTTP 200 与字节数。
"""

import argparse
import json
import os
import sys
import urllib.error
import urllib.request
import uuid

API = "https://gitee.com/api/v5"


def read_token(path: str) -> str:
    """读令牌：优先文件，其次环境变量。"""
    if path and os.path.exists(path):
        token = open(path, encoding="utf-8").read().strip()
        if token:
            return token
    token = os.environ.get("GITEE_TOKEN", "").strip()
    if token:
        return token
    raise SystemExit("未找到令牌：请把令牌写入 %s，或设置环境变量 GITEE_TOKEN" % path)


def call(method: str, url: str, token: str, payload=None):
    """调用 API，返回 (状态码, 解析后的 JSON 或原文)。"""
    data = None
    headers = {"Accept": "application/json"}
    if payload is not None:
        data = json.dumps(payload).encode("utf-8")
        headers["Content-Type"] = "application/json;charset=UTF-8"
    sep = "&" if "?" in url else "?"
    req = urllib.request.Request(
        url + sep + "access_token=" + token, data=data, headers=headers, method=method
    )
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            body = resp.read().decode("utf-8", "replace")
            return resp.status, (json.loads(body) if body.strip() else None)
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", "replace")
        return e.code, body


def multipart(field: str, filename: str, content: bytes):
    """构造 multipart/form-data 请求体。"""
    boundary = "----choir" + uuid.uuid4().hex
    head = (
        "--%s\r\nContent-Disposition: form-data; name=\"%s\"; filename=\"%s\"\r\n"
        "Content-Type: application/zip\r\n\r\n" % (boundary, field, filename)
    ).encode("utf-8")
    tail = ("\r\n--%s--\r\n" % boundary).encode("utf-8")
    return boundary, head + content + tail


def upload_asset(owner: str, repo: str, release_id, path: str, token: str):
    """上传单个附件，返回 (状态码, 响应)。"""
    name = os.path.basename(path)
    content = open(path, "rb").read()
    boundary, body = multipart("file", name, content)
    url = "%s/repos/%s/%s/releases/%s/attach_files?access_token=%s" % (
        API, owner, repo, release_id, token
    )
    req = urllib.request.Request(
        url,
        data=body,
        headers={
            "Content-Type": "multipart/form-data; boundary=%s" % boundary,
            "Accept": "application/json",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=600) as resp:
            return resp.status, resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")


def remote_size(url: str):
    """读取公开下载地址的状态码与字节数（跟随跳转）。"""
    req = urllib.request.Request(url, headers={"User-Agent": "choir-release-check"})
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            return resp.status, resp.headers.get("Content-Length")
    except urllib.error.HTTPError as e:
        return e.code, None


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--owner", default="michael-chee-battista")
    parser.add_argument("--repo", default="choir-songbook")
    parser.add_argument("--tag", default="books-v1", help="发行版标签名")
    parser.add_argument("--name", default=None, help="发行版标题，默认同标签")
    parser.add_argument("--dir", default="安装包/歌本包", help="zip 所在目录")
    parser.add_argument("--only", nargs="*", default=None, help="只传这些 id，如 b11 b12")
    parser.add_argument("--token-file", default="gitee_token.txt")
    parser.add_argument("--force", action="store_true", help="同名附件已存在时仍重传")
    parser.add_argument("--dry-run", action="store_true", help="只显示将要做什么")
    args = parser.parse_args()

    token = read_token(args.token_file)
    base = "%s/repos/%s/%s" % (API, args.owner, args.repo)

    status, release = call("GET", "%s/releases/tags/%s" % (base, args.tag), token)
    if status == 200 and isinstance(release, dict):
        print("发行版已存在：%s (id=%s)" % (args.tag, release.get("id")))
    else:
        print("发行版不存在，准备创建 %s" % args.tag)
        if args.dry_run:
            return
        status, release = call(
            "POST",
            "%s/releases" % base,
            token,
            {
                "tag_name": args.tag,
                "name": args.name or args.tag,
                "target_commitish": "master",
                "body": "歌本资源包（按需安装）",
                "prerelease": False,
            },
        )
        if status not in (200, 201) or not isinstance(release, dict):
            raise SystemExit("创建发行版失败：%s %s" % (status, release))
        print("已创建：id=%s" % release.get("id"))

    release_id = release.get("id")
    existing = {a.get("name"): a for a in (release.get("assets") or [])}
    print("现有附件：%s" % (", ".join(sorted(existing)) or "无"))

    files = sorted(
        os.path.join(args.dir, f)
        for f in os.listdir(args.dir)
        if f.endswith(".zip") and (not args.only or f.split("-")[0] in args.only)
    )
    if not files:
        raise SystemExit("目录 %s 下没有匹配的 zip" % args.dir)

    ok, bad = [], []
    for path in files:
        name = os.path.basename(path)
        size = os.path.getsize(path)
        if name in existing and not args.force:
            print("跳过（已存在）：%s" % name)
            ok.append((name, size))
            continue
        if args.dry_run:
            print("将上传：%s (%.1f MB)" % (name, size / 1048576))
            continue
        print("上传中：%s (%.1f MB) ..." % (name, size / 1048576), flush=True)
        code, body = upload_asset(args.owner, args.repo, release_id, path, token)
        ok.append((name, size)) if code in (200, 201) else bad.append((name, code, body[:200]))
        print("  -> %s" % code)

    print("\n核对公开下载地址：")
    for name, size in ok:
        url = "https://gitee.com/%s/%s/releases/download/%s/%s" % (
            args.owner, args.repo, args.tag, name
        )
        code, length = remote_size(url)
        flag = "OK" if code == 200 and str(size) == str(length) else "注意"
        print("  %-14s HTTP %s  %s 字节  期望 %s  %s" % (name, code, length, size, flag))

    if bad:
        print("\n失败：")
        for name, code, body in bad:
            print("  %s -> %s %s" % (name, code, body))
        sys.exit(1)
    print("\n完成。")


if __name__ == "__main__":
    main()
