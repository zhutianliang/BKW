#!/usr/bin/env python3
"""把模板与 release.json 构建成可直接托管到 GitHub Pages 的静态站点（docs/）。"""
from __future__ import annotations

import html
import json
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parent
TEMPLATE = ROOT / "templates" / "index.html"
DOCS = ROOT / "docs"


def build() -> None:
    release = json.loads((ROOT / "release.json").read_text(encoding="utf-8"))
    tpl = TEMPLATE.read_text(encoding="utf-8")
    replacements = {
        "{{VERSION}}": html.escape(str(release["versionName"])),
        "{{VERSION_CODE}}": html.escape(str(release["versionCode"])),
        "{{RELEASE_DATE}}": html.escape(str(release.get("publishedAt", ""))),
        "{{RELEASE_NOTES}}": html.escape(str(release.get("releaseNotes", ""))),
        "{{DOWNLOAD_URL}}": html.escape(str(release["downloadUrl"]), quote=True),
        "{{RELEASE_PAGE}}": html.escape(str(release.get("releasePage", "")), quote=True),
        "{{REPO_URL}}": html.escape(str(release.get("repoUrl", "")), quote=True),
        "{{PAGES_URL}}": html.escape(str(release.get("pagesUrl", "")), quote=True),
        "{{API_URL}}": html.escape(str(release.get("apiUrl", "")), quote=True),
    }
    out = tpl
    for key, value in replacements.items():
        out = out.replace(key, value)

    DOCS.mkdir(parents=True, exist_ok=True)
    (DOCS / "index.html").write_text(out, encoding="utf-8")
    (DOCS / ".nojekyll").write_text("", encoding="utf-8")

    api_dir = DOCS / "api"
    api_dir.mkdir(parents=True, exist_ok=True)
    payload = {
        "ok": True,
        "latestVersionCode": int(release["versionCode"]),
        "latestVersionName": release["versionName"],
        "minSupportedVersionCode": int(release.get("minSupportedVersionCode", 1)),
        "forceUpdate": bool(release.get("forceUpdate", False)),
        "downloadUrl": release["downloadUrl"],
        "releasePage": release.get("releasePage", ""),
        "homepage": release.get("pagesUrl", ""),
        "releaseNotes": release.get("releaseNotes", ""),
        "publishedAt": release.get("publishedAt", ""),
    }
    (api_dir / "update.json").write_text(
        json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )

    # 如果存在 assets 目录则一并复制到 docs/assets
    assets = ROOT / "assets"
    if assets.is_dir():
        dest = DOCS / "assets"
        if dest.exists():
            shutil.rmtree(dest)
        shutil.copytree(assets, dest)
    print(f"构建完成：{DOCS / 'index.html'}")
    print(f"更新接口 JSON：{api_dir / 'update.json'}")


if __name__ == "__main__":
    build()
