#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
import base64
import hashlib
import os
import re
import shutil
import sys
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MAVEN_CONFIG = ROOT / ".mvn" / "maven.config"
CHISEL_VERSION = "1.12.0-wx.2"

CHISEL_AMD64_SHA256 = "58236b516869dec75daff60cc3e9cd850d50b40817d51d6631044f96a56cfe9b"
CHISEL_ARM64_SHA256 = "0efb423774dd11c6e5d97969dee0549232ed3ebb5f9fd1b171ec8dd5f0e53960"

CHROME_ZIP_SHA256 = "13113b963ac22fffdad898a677591028e4397c46c1daa9e61811258eed6e35b5"
CHROME_ZIP_MIN_BYTES = 100 * 1024 * 1024

STAGED_JAR_CLASSIFIERS: dict[str, str | None] = {
    "kailash-app": "exec",
    "kailash-cdp-relay-app": None,
    "kailash-agent": None,
    "kailash-camellia": None,
}

CAMELLIA_CORE_JAR_RE = re.compile(r"^BOOT-INF/lib/camellia-redis-proxy-core-.+-wx\.\d+[^/]*\.jar$")
CAMELLIA_NETTY_VERSION = "4.2.19.Final"
CAMELLIA_NETTY_JAR_RE = re.compile(r"^BOOT-INF/lib/netty-[^/]+\.jar$")

CAMELLIA_NETTY_PINNED_RE = re.compile(
    rf"^BOOT-INF/lib/netty-.+?-{re.escape(CAMELLIA_NETTY_VERSION)}(?:-[^/]+)?\.jar$"
)

def read_revision() -> str:
    text = MAVEN_CONFIG.read_text(encoding="utf-8")
    match = re.search(r"^-Drevision=(\S+)\s*$", text, re.MULTILINE)
    if match is None:
        raise SystemExit(f"[oss-release] ERROR: no -Drevision line in {MAVEN_CONFIG}")
    return match.group(1)

def _module_jar(module: str, version: str) -> Path:

    classifier = STAGED_JAR_CLASSIFIERS.get(module)
    classifier_suffix = f"-{classifier}" if classifier else ""
    jar = ROOT / module / "target" / f"{module}-{version}{classifier_suffix}.jar"
    if not jar.is_file():
        raise SystemExit(
            f"[oss-release] ERROR: {module} has no target/{module}-{version}{classifier_suffix}.jar — "
            "run the Maven build step first"
        )
    return jar

def _stage_jar(module: str, version: str) -> Path:
    staging = ROOT / module / "target" / "docker"
    if staging.exists():
        shutil.rmtree(staging)
    staging.mkdir(parents=True)
    dest = staging / "app.jar"
    shutil.copy2(_module_jar(module, version), dest)
    return dest

def _stage_license(context: str) -> None:
    dest = ROOT / context / "target" / "docker" / "LICENSE"
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(ROOT / "LICENSE", dest)

def _stage_camellia_mit_license(context: str) -> None:

    dest = ROOT / context / "target" / "docker" / "camellia-MIT"
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(ROOT / context / "camellia-MIT", dest)

def assert_camellia_jar_contents(camellia_jar: Path) -> None:

    with zipfile.ZipFile(camellia_jar) as zf:
        entries = zf.namelist()
    core_hits = [e for e in entries if CAMELLIA_CORE_JAR_RE.match(e)]
    if not core_hits:
        raise SystemExit(
            f"[oss-release] ERROR: {camellia_jar} lacks the fork-coordinate jar — "
            "BOOT-INF/lib/camellia-redis-proxy-core-*-wx.*.jar not found "
            "(upstream original mixed in? dependencies must use the fork coordinates, "
            "version carries the -wx. suffix)"
        )
    netty_jars = [e for e in entries if CAMELLIA_NETTY_JAR_RE.match(e)]
    if not netty_jars:
        raise SystemExit(
            f"[oss-release] ERROR: {camellia_jar} has no netty jar under BOOT-INF/lib — "
            "not a repackaged fat jar?"
        )
    bad_netty = [e for e in netty_jars if not CAMELLIA_NETTY_PINNED_RE.match(e)]
    if bad_netty:
        raise SystemExit(
            f"[oss-release] ERROR: netty version drift in {camellia_jar} "
            f"(expected {CAMELLIA_NETTY_VERSION} everywhere):\n  " + "\n  ".join(bad_netty)
        )
    print(
        f"[oss-release] camellia jar content contract OK: {core_hits[0]} + "
        f"netty {len(netty_jars)} jars all {CAMELLIA_NETTY_VERSION}",
        flush=True,
    )

def verify_staged_jars() -> None:

    for module in STAGED_JAR_CLASSIFIERS:
        jar = ROOT / module / "target" / "docker" / "app.jar"
        if not jar.is_file():
            raise SystemExit(f"[oss-release] ERROR: {jar} missing — run stage-jars first")
        with zipfile.ZipFile(jar) as zf:
            manifest = zf.read("META-INF/MANIFEST.MF").decode("utf-8", errors="replace")
        if not any(line.startswith("Main-Class:") for line in manifest.splitlines()):
            raise SystemExit(
                f"[oss-release] ERROR: {jar} manifest has no Main-Class — "
                "thin jar staged instead of the executable fat jar?"
            )
        print(f"[oss-release] staged jar Main-Class OK: {jar}", flush=True)

def stage_jars(version: str) -> None:
    for module in ("kailash-app", "kailash-cdp-relay-app", "kailash-agent"):
        _stage_jar(module, version)
        print(f"[oss-release] staged {module}/target/docker/app.jar", flush=True)

    camellia_jar = _stage_jar("kailash-camellia", version)
    assert_camellia_jar_contents(camellia_jar)
    print("[oss-release] staged kailash-camellia/target/docker/app.jar", flush=True)
    for context in (
        "kailash-app",
        "kailash-cdp-relay-app",
        "kailash-agent",
        "kailash-chrome",
        "kailash-chisel",
        "kailash-init",
        "kailash-camellia",
    ):
        _stage_license(context)

    _stage_camellia_mit_license("kailash-camellia")

def _download(url: str, dest: Path, auth_header: str | None = None) -> None:
    dest.parent.mkdir(parents=True, exist_ok=True)
    headers = {"User-Agent": "kailash-oss-release"}
    if auth_header is not None:
        headers["Authorization"] = auth_header
    request = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(request, timeout=120) as response, dest.open("wb") as out:
        shutil.copyfileobj(response, out)
    if dest.stat().st_size == 0:
        raise SystemExit(f"[oss-release] ERROR: downloaded empty file from {url}")

def _verify_sha256(path: Path, expected: str, label: str) -> None:

    digest = hashlib.sha256()
    with path.open("rb") as source:
        while chunk := source.read(1024 * 1024):
            digest.update(chunk)
    actual = digest.hexdigest()
    if actual != expected:
        raise SystemExit(
            f"[oss-release] ERROR: {label} sha256 mismatch: {actual} != {expected} ({path})"
        )

def download_chrome() -> None:
    dockerfile = (ROOT / "kailash-chrome" / "Dockerfile").read_text(encoding="utf-8")
    match = re.search(r"COPY (chrome-linux64-[\d.]+\.zip)", dockerfile)
    if match is None:
        raise SystemExit("[oss-release] ERROR: chrome zip name not found in kailash-chrome/Dockerfile")
    zip_name = match.group(1)
    version = zip_name[len("chrome-linux64-") : -len(".zip")]
    url = (
        "https://storage.googleapis.com/chrome-for-testing-public/"
        f"{version}/linux64/chrome-linux64.zip"
    )
    dest = ROOT / "kailash-chrome" / zip_name
    print(f"[oss-release] downloading {url}", flush=True)
    _download(url, dest)
    if dest.stat().st_size < CHROME_ZIP_MIN_BYTES:
        raise SystemExit(
            f"[oss-release] ERROR: chrome zip too small ({dest.stat().st_size} bytes): {dest}"
        )
    _verify_sha256(dest, CHROME_ZIP_SHA256, "chrome zip")
    print(f"[oss-release] chrome zip ready: {dest} ({dest.stat().st_size} bytes)", flush=True)

def download_chisel() -> None:
    user = os.environ.get("GITEA_PYPI_USER", "").strip()
    token = os.environ.get("GITEA_PYPI_TOKEN", "").strip()
    if not user or not token:
        raise SystemExit(
            "[oss-release] ERROR: 缺 gitea2 凭证（GITEA_PYPI_USER/GITEA_PYPI_TOKEN，"
            "仓根 .env.local 层）——chisel 走 gitea2 下载需认证"
        )
    auth = "Basic " + base64.b64encode(f"{user}:{token}".encode()).decode("ascii")
    pinned_sha256 = {"amd64": CHISEL_AMD64_SHA256, "arm64": CHISEL_ARM64_SHA256}
    for arch in ("amd64", "arm64"):
        url = (
            "https://gitea2.wxcount.com/api/packages/kailash/generic/chisel-fork/"
            f"v{CHISEL_VERSION}/chisel_linux_{arch}"
        )
        dest = ROOT / "kailash-chisel" / f"chisel-linux-{arch}"
        print(f"[oss-release] downloading {url}", flush=True)
        _download(url, dest, auth)
        _verify_sha256(dest, pinned_sha256[arch], f"chisel {arch}")
        dest.chmod(0o755)
        print(f"[oss-release] chisel {arch} ready: {dest}", flush=True)

def _simple_version(path: Path, pattern: str, label: str) -> str:
    match = re.search(pattern, path.read_text(encoding="utf-8"), re.MULTILINE)
    if match is None:
        raise SystemExit(f"[oss-release] ERROR: cannot read version from {path} ({label})")
    return match.group(1)

def check_versions() -> None:
    version = read_revision()
    checks = {
        "clients/kailash-client-python/pyproject.toml": r'^version\s*=\s*"([^"]+)"',
        "clients/kailash-client-typescript/package.json": r'"version"\s*:\s*"([^"]+)"',
        "clients/kailash-client-javascript/package.json": r'"version"\s*:\s*"([^"]+)"',
        "clients/kailash-client-rust/Cargo.toml": r'^version\s*=\s*"([^"]+)"',
    }
    for rel, pattern in checks.items():
        found = _simple_version(ROOT / rel, pattern, rel)
        if found != version:
            raise SystemExit(
                f"[oss-release] ERROR: version drift — {rel} is {found}, maven.config is {version}"
            )
    lock = (ROOT / "clients/kailash-client-rust/Cargo.lock").read_text(encoding="utf-8")
    lock_match = re.search(
        r'\nname = "kailash-client"\nversion = "([^"]+)"', lock
    )
    if lock_match is None or lock_match.group(1) != version:
        raise SystemExit(
            "[oss-release] ERROR: version drift — clients/kailash-client-rust/Cargo.lock "
            f"is not {version}"
        )
    print(f"[oss-release] version check OK: {version}", flush=True)

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=[
        "version", "check-versions", "stage-jars", "verify-staged-jars",
        "check-camellia-jar", "download-chrome", "download-chisel",
    ])
    args = parser.parse_args()

    if args.command == "version":
        print(read_revision())
        return 0
    if args.command == "check-versions":
        check_versions()
        return 0
    if args.command == "stage-jars":
        stage_jars(read_revision())
        return 0
    if args.command == "verify-staged-jars":
        verify_staged_jars()
        return 0
    if args.command == "check-camellia-jar":
        assert_camellia_jar_contents(_module_jar("kailash-camellia", read_revision()))
        return 0
    if args.command == "download-chrome":
        download_chrome()
        return 0
    if args.command == "download-chisel":
        download_chisel()
        return 0
    return 1

if __name__ == "__main__":
    sys.exit(main())
