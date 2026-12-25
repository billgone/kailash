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
import tempfile
import urllib.error
import urllib.request
import zipfile
from dataclasses import dataclass, field
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, NoReturn, cast

GITHUB_REPO = "billgone/kailash"
SKILL_NAME = "kailash"
ASSET_RE = re.compile(r"^kailash-skill-(.+)\.zip$")

CANONICAL_SKILL_DIR = Path.home() / ".kailash" / "skill" / SKILL_NAME
MANIFEST_PATH = Path.home() / ".kailash" / "install-manifest.json"

AGENTS: tuple[str, ...] = ("claude", "codex", "gemini", "openclaw", "cursor", "zcode")

_SHARED_DOTDIR_AGENTS = frozenset({"codex", "gemini", "cursor", "openclaw"})
_DOTDIR_BY_AGENT: dict[str, str] = {
    agent: ".agents" if agent in _SHARED_DOTDIR_AGENTS else f".{agent}" for agent in AGENTS
}

GITHUB_API_HEADERS = {
    "Accept": "application/vnd.github+json",
    "User-Agent": "kailash-skill-installer",
    "X-GitHub-Api-Version": "2022-11-28",
}
DOWNLOAD_TIMEOUT_SECONDS = 120

def info(message: str) -> None:

    print(f"==> {message}")

def warn(message: str) -> None:

    print(f"[warn] {message}", file=sys.stderr)

def fail(message: str) -> NoReturn:

    print(f"[error] {message}", file=sys.stderr)
    sys.exit(1)

@dataclass(frozen=True)
class Target:

    path: Path
    scope: str
    agents: tuple[str, ...]

def parse_agents(spec: str) -> list[str]:

    tokens = [token.strip().lower() for token in spec.split(",") if token.strip()]
    if not tokens:
        fail("--agents is empty; valid values: " + ", ".join(AGENTS) + " or all")
    if "all" in tokens:
        if len(tokens) > 1:
            fail('"all" must be the only value of --agents')
        return list(AGENTS)
    unknown = [token for token in tokens if token not in AGENTS]
    if unknown:
        fail("unknown agent(s): " + ", ".join(unknown) + "; valid values: " + ", ".join(AGENTS) + " or all")
    seen: set[str] = set()
    ordered: list[str] = []
    for token in tokens:
        if token not in seen:
            seen.add(token)
            ordered.append(token)
    return ordered

def resolve_targets(agents: list[str], scope: str, repo_root: Path | None) -> list[Target]:

    if scope == "project":
        if repo_root is None:
            fail("project scope requires --repo-root (or run inside a git repository)")
        prefix: Path = repo_root
    else:
        prefix = Path.home()
    grouped: dict[Path, list[str]] = {}
    for agent in agents:
        dotdir = ".agents" if agent in _SHARED_DOTDIR_AGENTS else f".{agent}"
        path = prefix / dotdir / "skills" / SKILL_NAME
        grouped.setdefault(path, []).append(agent)
    return [Target(path=path, scope=scope, agents=tuple(grouped[path])) for path in grouped]

def git_repo_root() -> Path | None:

    try:
        result = subprocess.run(
            ["git", "rev-parse", "--show-toplevel"],
            capture_output=True,
            text=True,
            timeout=10,
            check=False,
        )
    except (OSError, subprocess.TimeoutExpired):
        return None
    if result.returncode != 0:
        return None
    root = (result.stdout or "").strip()
    return Path(root) if root else None

def resolve_repo_root(args: argparse.Namespace) -> Path | None:

    if args.repo_root:
        root = Path(str(args.repo_root)).expanduser()
        if not root.is_dir():
            fail(f"--repo-root is not a directory: {root}")
        return root
    return git_repo_root()

@dataclass
class ManifestTarget:

    path: Path
    scope: str
    kind: str
    agents: list[str] = field(default_factory=list)

@dataclass
class Manifest:

    installed_version: str
    installed_at: str
    source: str
    canonical_path: Path | None
    targets: list[ManifestTarget] = field(default_factory=list)

    def find(self, path: Path) -> ManifestTarget | None:

        for target in self.targets:
            if target.path == path:
                return target
        return None

    def to_dict(self) -> dict[str, Any]:

        return {
            "schema": 1,
            "installedVersion": self.installed_version,
            "installedAt": self.installed_at,
            "source": self.source,
            "canonicalPath": str(self.canonical_path) if self.canonical_path else None,
            "targets": [
                {
                    "path": str(target.path),
                    "scope": target.scope,
                    "kind": target.kind,
                    "agents": list(target.agents),
                }
                for target in self.targets
            ],
        }

def load_manifest() -> Manifest | None:

    if not MANIFEST_PATH.is_file():
        return None
    try:
        raw = json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        warn(f"manifest {MANIFEST_PATH} is unreadable ({exc}); treating it as absent")
        return None
    data = cast(dict[str, Any], raw)
    version = data.get("installedVersion")
    if not isinstance(version, str):
        warn(f"manifest {MANIFEST_PATH} has no installedVersion; treating it as absent")
        return None
    targets: list[ManifestTarget] = []
    raw_targets = data.get("targets", [])
    if isinstance(raw_targets, list):
        for entry in raw_targets:
            if not isinstance(entry, dict):
                continue
            path_value = entry.get("path")
            if not isinstance(path_value, str):
                continue
            agents_value = entry.get("agents")
            targets.append(
                ManifestTarget(
                    path=Path(path_value),
                    scope=str(entry.get("scope", "user")),
                    kind=str(entry.get("kind", "copy")),
                    agents=[str(a) for a in agents_value] if isinstance(agents_value, list) else [],
                )
            )
    canonical_value = data.get("canonicalPath")
    return Manifest(
        installed_version=version,
        installed_at=str(data.get("installedAt", "")),
        source=str(data.get("source", "")),
        canonical_path=Path(canonical_value) if isinstance(canonical_value, str) else None,
        targets=targets,
    )

def save_manifest(manifest: Manifest) -> None:

    MANIFEST_PATH.parent.mkdir(parents=True, exist_ok=True)
    MANIFEST_PATH.write_text(json.dumps(manifest.to_dict(), indent=2) + "\n", encoding="utf-8")

def now_iso() -> str:

    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

def version_from_zip_name(zip_path: Path) -> str:

    match = ASSET_RE.match(zip_path.name)
    if not match:
        fail(
            f"cannot derive the version from '{zip_path.name}': expected the file to be named "
            "kailash-skill-<version>.zip (keep the name produced by package.py)"
        )
    return match.group(1)

def http_get_json(url: str) -> dict[str, Any]:

    request = urllib.request.Request(url, headers=GITHUB_API_HEADERS)
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            body = response.read()
    except urllib.error.HTTPError as exc:
        hint = ""
        if exc.code == 403:
            hint = " (rate limited? unauthenticated GitHub API allows 60 requests/hour; retry later or use --from-file)"
        fail(f"GitHub API request failed: {exc.code} {exc.reason} for {url}{hint}")
    except urllib.error.URLError as exc:
        fail(
            f"cannot reach {url}: {exc.reason}. Check your network; if you are behind a proxy, "
            "export HTTPS_PROXY (e.g. export HTTPS_PROXY=http://<proxy-host>:<proxy-port>) or use --from-file"
        )
    return cast(dict[str, Any], json.loads(body.decode("utf-8")))

def fetch_release(tag: str) -> dict[str, Any]:

    endpoint = (
        f"https://api.github.com/repos/{GITHUB_REPO}/releases/latest"
        if tag == "latest"
        else f"https://api.github.com/repos/{GITHUB_REPO}/releases/tags/{tag}"
    )
    info(f"fetching release info from https://github.com/{GITHUB_REPO} (tag: {tag})")
    return http_get_json(endpoint)

def skill_asset_url(release: dict[str, Any]) -> tuple[str, str]:

    raw_assets = release.get("assets", [])
    matches: list[tuple[str, str]] = []
    if isinstance(raw_assets, list):
        for asset in raw_assets:
            if not isinstance(asset, dict):
                continue
            name = asset.get("name")
            url = asset.get("browser_download_url")
            if isinstance(name, str) and isinstance(url, str):
                match = ASSET_RE.match(name)
                if match:
                    matches.append((match.group(1), url))
    if not matches:
        fail(
            f"release '{release.get('tag_name', '?')}' of {GITHUB_REPO} has no "
            "kailash-skill-<version>.zip asset; use --from-file to install a local zip instead"
        )
    return matches[0]

def download(url: str, dest: Path) -> None:

    info(f"downloading {url}")
    request = urllib.request.Request(url, headers={"User-Agent": GITHUB_API_HEADERS["User-Agent"]})
    dest.parent.mkdir(parents=True, exist_ok=True)
    try:
        with urllib.request.urlopen(request, timeout=DOWNLOAD_TIMEOUT_SECONDS) as response, dest.open("wb") as out:
            while True:
                chunk = response.read(1 << 16)
                if not chunk:
                    break
                out.write(chunk)
    except urllib.error.HTTPError as exc:
        fail(f"download failed: {exc.code} {exc.reason} for {url}")
    except urllib.error.URLError as exc:
        fail(
            f"cannot reach {url}: {exc.reason}. Check your network; if you are behind a proxy, "
            "export HTTPS_PROXY (e.g. export HTTPS_PROXY=http://<proxy-host>:<proxy-port>) or use --from-file"
        )
    info(f"downloaded {dest.stat().st_size} bytes -> {dest}")

def validate_zip_layout(zip_path: Path) -> None:

    with zipfile.ZipFile(zip_path) as archive:
        names = archive.namelist()
    for name in names:
        normalized = Path(name.replace("\\", "/"))
        first = normalized.parts[0] if normalized.parts else ""
        if normalized.is_absolute() or ".." in normalized.parts or re.match(r"^[A-Za-z]:", first):
            fail(f"unsafe entry '{name}' in {zip_path}; refusing to extract")
    if f"{SKILL_NAME}/SKILL.md" not in names and f"{SKILL_NAME}\\SKILL.md" not in names:
        fail(f"{zip_path.name} does not contain {SKILL_NAME}/SKILL.md at the zip root; not a kailash skill asset")
    outside = [
        name
        for name in names
        if not name.replace("\\", "/").startswith(SKILL_NAME + "/") and name.replace("\\", "/") != SKILL_NAME + "/"
    ]
    if outside:
        fail(f"{zip_path.name} contains entries outside the '{SKILL_NAME}/' top-level directory: {outside[:3]}")

def remove_path(path: Path) -> None:

    if path.is_symlink() or path.is_file():
        path.unlink()
    elif path.is_dir():
        shutil.rmtree(path)

def extract_canonical(zip_path: Path) -> None:

    skill_root = CANONICAL_SKILL_DIR.parent
    skill_root.mkdir(parents=True, exist_ok=True)
    staging_root = Path(tempfile.mkdtemp(prefix=".kailash-staging-", dir=skill_root))
    backup_dir = staging_root.with_name(staging_root.name + "-old")
    backup_kept = False
    try:
        with zipfile.ZipFile(zip_path) as archive:
            archive.extractall(staging_root)
        extracted = staging_root / SKILL_NAME
        if not extracted.is_dir():
            fail(f"{zip_path.name} has no '{SKILL_NAME}/' directory after extraction")
        moved_aside = False
        if not CANONICAL_SKILL_DIR.is_symlink() and CANONICAL_SKILL_DIR.is_dir():

            CANONICAL_SKILL_DIR.rename(backup_dir)
            moved_aside = True
        else:
            remove_path(CANONICAL_SKILL_DIR)
        try:
            extracted.rename(CANONICAL_SKILL_DIR)
        except OSError as swap_exc:
            if moved_aside:
                try:
                    backup_dir.rename(CANONICAL_SKILL_DIR)
                except OSError as restore_exc:
                    backup_kept = True
                    warn(
                        "canonical swap failed and the previous copy could not be restored "
                        f"({restore_exc}); it is left at {backup_dir}"
                    )
            raise swap_exc
    finally:
        shutil.rmtree(staging_root, ignore_errors=True)
        if not backup_kept:
            shutil.rmtree(backup_dir, ignore_errors=True)
    info(f"canonical copy installed: {CANONICAL_SKILL_DIR}")

def extract_to_temp(zip_path: Path) -> Path:

    temp_root = Path(tempfile.mkdtemp(prefix="kailash-skill-"))
    with zipfile.ZipFile(zip_path) as archive:
        archive.extractall(temp_root)
    return temp_root / SKILL_NAME

def link_resolves_to(target: Path, canonical: Path) -> bool:

    if not target.is_symlink():
        return False
    try:
        return target.resolve() == canonical.resolve()
    except OSError:
        return False

def is_our_content(target: Path, source_skill_dir: Path) -> bool:

    if target.is_symlink() or not target.is_dir():
        return False
    source_skill_md = source_skill_dir / "SKILL.md"
    target_skill_md = target / "SKILL.md"
    if not source_skill_md.is_file() or not target_skill_md.is_file():
        return False
    try:
        return target_skill_md.read_bytes() == source_skill_md.read_bytes()
    except OSError:
        return False

def classify_target(target: Path, manifest: Manifest | None, source_skill_dir: Path | None) -> str:

    if not target.exists() and not target.is_symlink():
        return "absent"
    if manifest is not None and manifest.find(target) is not None:
        return "ours"
    canonical = manifest.canonical_path if (manifest and manifest.canonical_path) else CANONICAL_SKILL_DIR
    if link_resolves_to(target, canonical):
        return "ours"
    if source_skill_dir is not None and is_our_content(target, source_skill_dir):
        return "ours"
    return "foreign"

def copy_tree(source_skill_dir: Path, target: Path) -> None:

    remove_path(target)
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copytree(source_skill_dir, target)

def ensure_target(
    target: Path,
    kind: str,
    source_skill_dir: Path,
    canonical: Path | None,
    manifest: Manifest | None,
) -> str:

    state = classify_target(target, manifest, source_skill_dir)
    if state == "foreign":
        warn(
            f"skip {target}: it already exists and was not installed by this script "
            "(remove it manually, or run --uninstall, if you want it replaced)"
        )
        return "skipped"
    if state == "ours":
        if kind == "link" and canonical is not None and link_resolves_to(target, canonical):
            return "kept"
        remove_path(target)
    if kind == "link":
        if canonical is None:
            fail("internal error: link kind requires a canonical copy path")
        target.parent.mkdir(parents=True, exist_ok=True)
        target.symlink_to(canonical, target_is_directory=True)
    else:
        copy_tree(source_skill_dir, target)
    return "created"

def already_up_to_date(
    version: str,
    targets: list[Target],
    kind: str,
    canonical: Path | None,
    manifest: Manifest | None,
) -> bool:

    if manifest is None or manifest.installed_version != version:
        return False
    if kind == "link":
        if canonical is None or not canonical.is_dir():
            return False
    for target in targets:
        path = target.path
        if kind == "link":
            if canonical is None or not link_resolves_to(path, canonical):
                return False
        elif not (path.is_dir() and (path / "SKILL.md").is_file()):
            return False
    return True

def update_manifest(
    manifest: Manifest | None,
    version: str,
    targets: list[Target],
    kind: str,
    canonical: Path | None,
    source: str,
) -> None:

    base = manifest or Manifest(
        installed_version=version,
        installed_at=now_iso(),
        source=source,
        canonical_path=None,
    )
    base.installed_version = version
    base.installed_at = now_iso()
    base.source = source
    for target in targets:
        recorded = base.find(target.path)
        if recorded is None:
            base.targets.append(
                ManifestTarget(path=target.path, scope=target.scope, kind=kind, agents=list(target.agents))
            )
        else:
            recorded.kind = kind
            recorded.scope = target.scope
            for agent in target.agents:
                if agent not in recorded.agents:
                    recorded.agents.append(agent)

    base.canonical_path = canonical if any(t.kind == "link" for t in base.targets) else None
    save_manifest(base)

def cmd_install(args: argparse.Namespace) -> int:

    agents = parse_agents(str(args.agents))
    scope = str(args.scope)
    repo_root = resolve_repo_root(args)
    targets = resolve_targets(agents, scope, repo_root)
    kind = "copy" if (scope == "project" or args.copy) else "link"

    manifest = load_manifest()
    canonical = manifest.canonical_path if (manifest and manifest.canonical_path) else CANONICAL_SKILL_DIR

    source_zip: Path
    download_url: str | None = None
    if args.from_file is not None:
        source_zip = Path(str(args.from_file)).expanduser()
        if not source_zip.is_file():
            fail(f"--from-file zip not found: {source_zip}")
        version = version_from_zip_name(source_zip)
    else:
        release = fetch_release(str(args.version))
        version, download_url = skill_asset_url(release)

    if already_up_to_date(version, targets, kind, canonical, manifest):
        info(f"kailash skill is already up to date (version {version}); nothing to do")
        return 0

    if download_url is not None:

        fd, temp_name = tempfile.mkstemp(prefix=f"kailash-skill-{version}-", suffix=".zip")
        os.close(fd)
        source_zip = Path(temp_name)
        download(download_url, source_zip)
    validate_zip_layout(source_zip)

    if manifest is None or manifest.installed_version != version or not canonical.is_dir():
        extract_canonical(source_zip)

    temp_extract_root: Path | None = None
    if kind == "copy" and scope == "project":
        source_skill_dir = extract_to_temp(source_zip)
        temp_extract_root = source_skill_dir.parent
    else:
        source_skill_dir = canonical

    created = 0
    kept = 0
    for target in targets:
        result = ensure_target(target.path, kind, source_skill_dir, canonical, manifest)
        if result == "created":
            created += 1
            print(f"    installed ({kind}): {target.path} ({', '.join(target.agents)})")
        elif result == "kept":
            kept += 1

    if temp_extract_root is not None:
        shutil.rmtree(temp_extract_root, ignore_errors=True)
    if download_url is not None:
        source_zip.unlink(missing_ok=True)

    if created == 0 and kept == 0:
        warn("no targets were installed (every existing target is foreign; see warnings above)")
        return 1

    source_label = f"local file {args.from_file}" if args.from_file else f"github {GITHUB_REPO} release {args.version}"
    update_manifest(manifest, version, targets, kind, canonical, source=source_label)
    info(f"kailash skill {version} installed ({scope} scope, {kind})")
    return 0

def cmd_uninstall(args: argparse.Namespace) -> int:

    agents = parse_agents(str(args.agents))
    scope = str(args.scope)
    repo_root = resolve_repo_root(args)
    targets = resolve_targets(agents, scope, repo_root)
    manifest = load_manifest()
    had_manifest = manifest is not None

    removed_any = False
    for target in targets:
        state = classify_target(target.path, manifest, None)
        if state == "absent":
            print(f"    already absent: {target.path}")
            continue
        if state == "foreign":
            warn(f"skip {target.path}: not installed by this script; leaving it untouched")
            continue
        remove_path(target.path)
        removed_any = True
        print(f"    removed: {target.path} ({', '.join(target.agents)})")

    if manifest is not None:
        for target in targets:
            recorded = manifest.find(target.path)
            if recorded is None:
                continue
            recorded.agents = [agent for agent in recorded.agents if agent not in set(target.agents)]
            if not recorded.agents:
                manifest.targets.remove(recorded)
        if not manifest.targets:
            MANIFEST_PATH.unlink(missing_ok=True)
            print(f"    manifest removed: {MANIFEST_PATH}")
            manifest = None
        else:
            save_manifest(manifest)

    if scope == "user" and (had_manifest or removed_any):

        remaining_links = any(t.kind == "link" for t in manifest.targets) if manifest else False
        canonical = manifest.canonical_path if (manifest and manifest.canonical_path) else CANONICAL_SKILL_DIR
        if not remaining_links and (canonical / "SKILL.md").is_file():
            remove_path(canonical)
            removed_any = True
            print(f"    removed canonical copy: {canonical}")

    if not removed_any:
        if had_manifest:
            info("nothing to uninstall (targets were already absent or foreign)")
        else:
            warn("nothing installed by this tool (no manifest record and nothing was removed)")
    else:
        info("kailash skill uninstalled")
    return 0

def build_parser() -> argparse.ArgumentParser:

    parser = argparse.ArgumentParser(
        prog="install.py",
        description="Install the kailash agent skill for AI coding agents (Linux/macOS; Windows: install.ps1).",
        epilog=(
            "user scope (default) links each agent directory to a canonical copy under ~/.kailash/skill/; "
            "project scope copies into <repo>/.agents|.claude|.zcode/skills/kailash for git-shared setups. "
            "codex/gemini/cursor/openclaw share the .agents directory (one target covers all four)."
        ),
    )
    parser.add_argument("--scope", choices=["user", "project"], default="user", help="installation scope (default: user)")
    parser.add_argument(
        "--agents",
        default="all",
        metavar="LIST",
        help="comma-separated agents: " + ",".join(AGENTS) + ", or all (default: all)",
    )
    parser.add_argument(
        "--version",
        default="latest",
        metavar="TAG",
        help="release tag to install (default: latest; only used when downloading from GitHub)",
    )
    parser.add_argument(
        "--from-file",
        metavar="ZIP",
        help="install from a local kailash-skill-<version>.zip (skips the download; offline / CI)",
    )
    parser.add_argument("--copy", action="store_true", help="user scope: copy instead of symlink")
    parser.add_argument("--uninstall", action="store_true", help="remove the selected targets and the canonical copy")
    parser.add_argument(
        "--repo-root",
        metavar="PATH",
        help="repository root for project scope (default: the git repository of the current directory)",
    )
    return parser

def main(argv: list[str] | None = None) -> int:

    parser = build_parser()
    args = parser.parse_args(argv)
    if args.uninstall:
        return cmd_uninstall(args)
    return cmd_install(args)

if __name__ == "__main__":
    sys.exit(main())
