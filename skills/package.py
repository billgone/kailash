#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import os
import re
import sys
import zipfile
from pathlib import Path
from typing import NoReturn

SKILL_NAME = "kailash"
SKILL_SOURCE_DIR = Path("skills") / SKILL_NAME
TARGET_DIR = Path("target")
ASSET_NAME_TEMPLATE = "kailash-skill-{version}.zip"

REVISION_LINE_RE = re.compile(r"^-Drevision=(?P<version>\S+)\s*$")

def info(message: str) -> None:

    print(f"==> {message}")

def fail(message: str) -> NoReturn:

    print(f"[error] {message}", file=sys.stderr)
    sys.exit(1)

def read_revision(repo_root: Path) -> str:

    config_path = repo_root / ".mvn" / "maven.config"
    if not config_path.is_file():
        fail(f"version source not found: {config_path} (this script must stay inside the kailash repo)")
    versions = [
        match.group("version")
        for line in config_path.read_text(encoding="utf-8").splitlines()
        if (match := REVISION_LINE_RE.match(line.strip())) is not None
    ]
    if not versions:
        fail(
            f"no '-Drevision=<version>' line found in {config_path}; the file must "
            "contain exactly one (e.g. -Drevision=1.2.3)"
        )
    if len(versions) > 1:
        fail(
            f"{len(versions)} '-Drevision=' lines found in {config_path}: {versions}; "
            "expected exactly one (the version must have a single source)"
        )
    return versions[0]

def validate_version(version: str) -> str:

    if not version or re.search(r"\s", version):
        fail(f"invalid version '{version}': must be one non-empty token without whitespace")
    return version

def _sorted_skill_files(skill_dir: Path) -> list[Path]:

    files: list[Path] = []
    for root, dirs, names in os.walk(skill_dir):
        dirs.sort()
        files.extend(sorted(Path(root) / name for name in names))
    return files

def package_skill(repo_root: Path, version: str) -> Path:

    validate_version(version)
    skill_dir = repo_root / SKILL_SOURCE_DIR
    skill_md = skill_dir / "SKILL.md"
    if not skill_md.is_file():
        fail(f"{skill_md} not found; the skill source directory must contain SKILL.md before packaging")
    target_dir = repo_root / TARGET_DIR
    target_dir.mkdir(parents=True, exist_ok=True)
    zip_path = target_dir / ASSET_NAME_TEMPLATE.format(version=version)
    with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        for file in _sorted_skill_files(skill_dir):
            archive.write(file, file.relative_to(skill_dir.parent).as_posix())
    return zip_path

def main() -> int:

    repo_root = Path(__file__).resolve().parent.parent
    version = read_revision(repo_root)
    info(f"packaging the '{SKILL_NAME}' skill (version {version}, read from .mvn/maven.config)")
    zip_path = package_skill(repo_root, version)
    with zipfile.ZipFile(zip_path) as archive:
        entries = len(archive.namelist())
    info(f"wrote {zip_path} ({entries} entries, {zip_path.stat().st_size} bytes)")
    return 0

if __name__ == "__main__":
    sys.exit(main())
