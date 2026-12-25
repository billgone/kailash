#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path
from typing import Any, NoReturn, cast

REPO_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO_ROOT))

from skills.package import ASSET_NAME_TEMPLATE, TARGET_DIR, read_revision  # noqa: E402

GITHUB_REPO = "billgone/kailash"
TAG_PREFIX = "v"
DEFAULT_VERSION = "latest"
RELEASE_NOTES = (
    "kailash test-resource manager release.\n\n"
    "Install the agent skill from the kailash-skill-*.zip asset with\n"
    "skills/install.py (see the repository README for details)."
)

GITHUB_API_BASE_URL = "https://api.github.com"
GITHUB_API_HEADERS = {
    "Accept": "application/vnd.github+json",
    "User-Agent": "kailash-skill-uploader",
    "X-GitHub-Api-Version": "2022-11-28",
}
API_TIMEOUT_SECONDS = 60
UPLOAD_TIMEOUT_SECONDS = 300
GH_TIMEOUT_SECONDS = 120

def info(message: str) -> None:

    print(f"==> {message}")

def fail(message: str) -> NoReturn:

    print(f"[error] {message}", file=sys.stderr)
    sys.exit(1)

def resolve_tag(version_arg: str, repo_root: Path) -> str:

    if version_arg != DEFAULT_VERSION:
        return version_arg
    return TAG_PREFIX + read_revision(repo_root)

def version_from_tag(tag: str) -> str:

    version = tag[len(TAG_PREFIX):] if tag.startswith(TAG_PREFIX) else tag
    if not version or re.search(r"\s", version):
        fail(f"invalid release tag '{tag}': must be one non-empty token without whitespace")
    return version

def asset_path(repo_root: Path, tag: str) -> Path:

    version = version_from_tag(tag)
    return repo_root / TARGET_DIR / ASSET_NAME_TEMPLATE.format(version=version)

def missing_tag_message(tag: str) -> str:

    return (
        f"tag '{tag}' does not exist on https://github.com/{GITHUB_REPO}; this script never "
        "creates tags -- publish the commit and the tag first via the export-github.py flow "
        "(it exports, syncs the tags, and pushes the branch and tags after the final push "
        "confirmation), then re-run this script"
    )

def api_token() -> str:

    token = os.environ.get("GITHUB_TOKEN")
    if not token:
        fail(
            "the gh CLI is not installed and GITHUB_TOKEN is not set; either install gh "
            "(https://cli.github.com/) and run 'gh auth login', or export GITHUB_TOKEN "
            f"with a token that has push access to {GITHUB_REPO}"
        )
    return token

def api_get(url: str, headers: dict[str, str]) -> tuple[int, dict[str, Any]]:

    request = urllib.request.Request(url, headers=headers)
    try:
        with urllib.request.urlopen(request, timeout=API_TIMEOUT_SECONDS) as response:
            return 200, cast(dict[str, Any], json.loads(response.read().decode("utf-8")))
    except urllib.error.HTTPError as exc:
        if exc.code == 404:
            return 404, {}
        hint = ""
        if exc.code == 403:
            hint = " (rate limited? unauthenticated GitHub API allows 60 requests/hour; retry later or install gh)"
        fail(f"GitHub API request failed: {exc.code} {exc.reason} for {url}{hint}")
    except urllib.error.URLError as exc:
        fail(
            f"cannot reach {url}: {exc.reason}. Check your network; if you are behind a proxy, "
            "export HTTPS_PROXY (e.g. export HTTPS_PROXY=http://<proxy-host>:<proxy-port>)"
        )

def ensure_remote_tag(headers: dict[str, str], tag: str) -> None:

    info(f"checking that tag {tag} exists on https://github.com/{GITHUB_REPO}")
    status, _ = api_get(f"{GITHUB_API_BASE_URL}/repos/{GITHUB_REPO}/git/ref/tags/{tag}", headers)
    if status == 404:
        fail(missing_tag_message(tag))

def fetch_release(headers: dict[str, str], tag: str) -> dict[str, Any] | None:

    status, release = api_get(f"{GITHUB_API_BASE_URL}/repos/{GITHUB_REPO}/releases/tags/{tag}", headers)
    return None if status == 404 else release

def create_release(headers: dict[str, str], tag: str) -> dict[str, Any]:

    payload = {"tag_name": tag, "name": f"kailash {version_from_tag(tag)}", "body": RELEASE_NOTES}
    request = urllib.request.Request(
        f"{GITHUB_API_BASE_URL}/repos/{GITHUB_REPO}/releases",
        data=json.dumps(payload).encode("utf-8"),
        headers={**headers, "Content-Type": "application/json"},
        method="POST",
    )
    info(f"creating the release object for tag {tag} (the tag itself already exists)")
    try:
        with urllib.request.urlopen(request, timeout=API_TIMEOUT_SECONDS) as response:
            return cast(dict[str, Any], json.loads(response.read().decode("utf-8")))
    except urllib.error.HTTPError as exc:
        fail(f"release creation failed: {exc.code} {exc.reason} for tag {tag}")
    except urllib.error.URLError as exc:
        fail(f"cannot reach {GITHUB_API_BASE_URL}: {exc.reason}. Check your network and retry")

def upload_asset_api(headers: dict[str, str], release: dict[str, Any], zip_path: Path) -> None:

    upload_url = str(release.get("upload_url", "")).split("{")[0]
    if not upload_url:
        fail(
            f"release for tag '{release.get('tag_name', '?')}' returned no upload_url; "
            "remove the broken release on GitHub and re-run this script"
        )
    name = urllib.parse.quote(zip_path.name)
    request = urllib.request.Request(
        f"{upload_url}?name={name}",
        data=zip_path.read_bytes(),
        headers={**headers, "Content-Type": "application/zip"},
        method="POST",
    )
    info(f"uploading {zip_path.name} ({zip_path.stat().st_size} bytes)")
    try:
        with urllib.request.urlopen(request, timeout=UPLOAD_TIMEOUT_SECONDS) as response:
            asset = cast(dict[str, Any], json.loads(response.read().decode("utf-8")))
    except urllib.error.HTTPError as exc:
        fail(f"asset upload failed: {exc.code} {exc.reason} for {upload_url}?name={name}")
    except urllib.error.URLError as exc:
        fail(f"cannot reach {upload_url}: {exc.reason}. Check your network and retry")
    browser_url = asset.get("browser_download_url")
    if isinstance(browser_url, str):
        info(f"asset available at {browser_url}")

def upload_with_api(tag: str, zip_path: Path) -> None:

    headers = {**GITHUB_API_HEADERS, "Authorization": f"Bearer {api_token()}"}
    ensure_remote_tag(headers, tag)
    release = fetch_release(headers, tag)
    if release is None:
        release = create_release(headers, tag)
    upload_asset_api(headers, release, zip_path)

def run_gh(gh: str, gh_args: list[str], allow_failure: bool = False) -> subprocess.CompletedProcess[str]:

    try:
        result = subprocess.run(
            [gh, *gh_args], capture_output=True, text=True, timeout=GH_TIMEOUT_SECONDS, check=False
        )
    except (OSError, subprocess.TimeoutExpired) as exc:
        fail(f"cannot run '{gh}': {exc}")
    if result.returncode != 0 and not allow_failure:
        detail = (result.stderr or result.stdout or "").strip()
        fail(f"gh {' '.join(gh_args)} failed (rc={result.returncode}): {detail}")
    return result

def upload_with_gh(gh: str, tag: str, zip_path: Path) -> None:

    info(f"using the gh CLI ({gh})")
    repo_args = ["--repo", GITHUB_REPO]
    tag_ref = run_gh(gh, ["api", f"repos/{GITHUB_REPO}/git/ref/tags/{tag}"], allow_failure=True)
    if tag_ref.returncode != 0:
        fail(missing_tag_message(tag))
    if run_gh(gh, ["release", "view", tag, *repo_args], allow_failure=True).returncode != 0:
        _ = run_gh(
            gh,
            [
                "release", "create", tag,
                "--title", f"kailash {version_from_tag(tag)}",
                "--notes", RELEASE_NOTES,
                *repo_args,
            ],
        )
    info(f"uploading {zip_path.name} to release {tag}")
    _ = run_gh(gh, ["release", "upload", tag, str(zip_path), "--clobber", *repo_args])

def build_parser() -> argparse.ArgumentParser:

    parser = argparse.ArgumentParser(
        prog="upload-release.py",
        description=(
            "Upload the packaged kailash skill zip (target/kailash-skill-<version>.zip) as a "
            f"GitHub release asset of {GITHUB_REPO}. Explicit opt-in: nothing is uploaded "
            "automatically."
        ),
        epilog=(
            "the release tag must already exist on GitHub (produced by the export-github.py "
            "release flow) -- this script never creates tags; it creates the release object "
            "when the tag has none, then uploads the zip (re-uploads overwrite via --clobber)."
        ),
    )
    parser.add_argument(
        "--version",
        default=DEFAULT_VERSION,
        metavar="TAG|latest",
        help=(
            f"release tag to upload to (default: {DEFAULT_VERSION} = '{TAG_PREFIX}' + the revision "
            f"from .mvn/maven.config); the packaged asset is looked up as "
            '"target/kailash-skill-<tag without leading \'v\'>.zip"'
        ),
    )
    return parser

def main(argv: list[str] | None = None) -> int:

    args = build_parser().parse_args(argv)
    tag = resolve_tag(str(args.version), REPO_ROOT)
    zip_path = asset_path(REPO_ROOT, tag)
    if not zip_path.is_file():
        fail(
            f"packaged asset not found: {zip_path}; run 'python3 skills/package.py' first "
            "(or pass --version matching an already-packaged version)"
        )
    with zipfile.ZipFile(zip_path) as archive:
        entries = len(archive.namelist())
    info(f"asset: {zip_path} ({entries} entries, {zip_path.stat().st_size} bytes)")

    gh = shutil.which("gh")
    if gh is not None:
        upload_with_gh(gh, tag, zip_path)
    else:
        info("gh CLI not found; falling back to the GitHub REST API")
        upload_with_api(tag, zip_path)
    info(f"done: https://github.com/{GITHUB_REPO}/releases/tag/{tag}")
    return 0

if __name__ == "__main__":
    sys.exit(main())
