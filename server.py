#!/usr/bin/env python3
"""Windroid 官网本地服务（纯 Python 标准库，无第三方依赖）。

- 静态站点：docs/
- 应用内更新检测接口：GET /api/update（可选 ?versionCode=1 计算 hasUpdate / mustUpdate）
- 下载跳转：GET /api/download

用法：
    python server.py            # http://127.0.0.1:8000
    set PORT=9000 && python server.py
"""
from __future__ import annotations

import json
import mimetypes
import os
import posixpath
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parent
DOCS = ROOT / "docs"
RELEASE_FILE = ROOT / "release.json"


def load_release() -> dict:
    with RELEASE_FILE.open("r", encoding="utf-8") as f:
        return json.load(f)


def build_update_payload(current_version_code: int | None = None) -> dict:
    r = load_release()
    latest = int(r["versionCode"])
    minimum = int(r.get("minSupportedVersionCode", 1))
    payload = {
        "ok": True,
        "latestVersionCode": latest,
        "latestVersionName": r["versionName"],
        "minSupportedVersionCode": minimum,
        "forceUpdate": bool(r.get("forceUpdate", False)),
        "downloadUrl": r["downloadUrl"],
        "releasePage": r.get("releasePage", ""),
        "homepage": r.get("pagesUrl", ""),
        "releaseNotes": r.get("releaseNotes", ""),
        "publishedAt": r.get("publishedAt", ""),
    }
    if current_version_code is not None:
        payload["currentVersionCode"] = current_version_code
        payload["hasUpdate"] = latest > current_version_code
        payload["mustUpdate"] = bool(payload["forceUpdate"]) or current_version_code < minimum
    return payload


class Handler(BaseHTTPRequestHandler):
    server_version = "WindroidSite/1.0"

    def log_message(self, fmt: str, *args) -> None:  # 简洁日志
        print("[windroid] " + (fmt % args))

    def _json(self, data: dict, status: int = 200) -> None:
        body = json.dumps(data, ensure_ascii=False, indent=2).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store, max-age=0")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def do_OPTIONS(self) -> None:
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.end_headers()

    def do_HEAD(self) -> None:
        self.do_GET()

    def do_GET(self) -> None:
        parsed = urllib.parse.urlparse(self.path)
        path = urllib.parse.unquote(parsed.path)
        query = urllib.parse.parse_qs(parsed.query)

        if path in ("/api/update", "/api/update/"):
            current = None
            raw = (query.get("versionCode") or query.get("version_code") or [None])[0]
            if raw is not None:
                try:
                    current = int(raw)
                except ValueError:
                    self._json({"ok": False, "error": "versionCode 必须是整数"}, 400)
                    return
            self._json(build_update_payload(current))
            return

        if path in ("/api/download", "/api/download/"):
            target = load_release()["downloadUrl"]
            self.send_response(302)
            self.send_header("Location", target)
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            return

        if path == "/healthz":
            self._json({"ok": True})
            return

        # 静态文件：映射到 docs/
        if path == "/":
            rel = "index.html"
        else:
            rel = posixpath.normpath(path.lstrip("/"))
            if rel.startswith("..") or rel.startswith("/"):
                self.send_error(403)
                return
        file_path = (DOCS / rel).resolve()
        try:
            file_path.relative_to(DOCS.resolve())
        except ValueError:
            self.send_error(403)
            return
        if file_path.is_dir():
            file_path = file_path / "index.html"
        if not file_path.is_file():
            self.send_error(404)
            return
        data = file_path.read_bytes()
        ctype, _ = mimetypes.guess_type(str(file_path))
        if not ctype:
            ctype = "application/octet-stream"
        if ctype.startswith("text/") or ctype in ("application/javascript", "application/json"):
            ctype += "; charset=utf-8"
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-cache")
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(data)


def main() -> None:
    port = int(os.environ.get("PORT", "8000"))
    host = os.environ.get("HOST", "127.0.0.1")
    httpd = ThreadingHTTPServer((host, port), Handler)
    print(f"Windroid 官网已启动：http://{host}:{port}/")
    print(f"更新检测接口：http://{host}:{port}/api/update?versionCode=1")
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        print("\n已停止")
    finally:
        httpd.server_close()


if __name__ == "__main__":
    main()
