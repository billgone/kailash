#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import argparse
import hashlib
import os
import re
import shutil
import socket
import subprocess
import sys
import tempfile
from pathlib import Path
from urllib.parse import urlparse

REPO_ROOT: Path = Path(__file__).resolve().parent
DOCS_DIR: Path = REPO_ROOT / "docs-site"

DOCS_VENV: Path = REPO_ROOT / "docs-site-venv"
REQUIREMENTS: Path = DOCS_DIR / "requirements.txt"
REQUIREMENTS_STAMP: Path = DOCS_VENV / ".requirements-sha256"
MKDOCS_YML: Path = REPO_ROOT / "mkdocs.yml"
SITE_DIST: Path = REPO_ROOT / "docs-site-dist"

FORBIDDEN_PATTERNS: tuple[str, ...] = (

    "192.168.", "gitea2.wxcount.com", "proxy.wxcount.com", "sk-tangka-",

    "wxcount-iam", "tangka", "wxcount-java",

    "ka_instance", "ka_slot", "ka_snapshot", "ka_user", "ka_audit_event",
    "ka_credential_group",

    "JpaCredentialGroupStore", "SlotDriverRegistry", "PluginManifestReader",
    "ClasspathVersionConflictDetector", "KailashItApplication", "SlotTimeoutSweeper",

    "kailash-prod-init", "kailash_ops", "kailash-instance.py",
    "configs/ops-accounts", "configs/users.json",
)

FORBIDDEN_PATTERNS_RE: tuple[str, ...] = (
    r"\b10\.\d+\.\d+\.\d+\b",
    r"\b172\.(1[6-9]|2\d|3[01])\.\d+\.\d+\b",
)

PAIRING_EXEMPT: frozenset[str] = frozenset({"README.md"})

def _venv_python() -> Path:
    return DOCS_VENV / "bin" / "python"

def _requirements_digest() -> str:
    return hashlib.sha256(REQUIREMENTS.read_bytes()).hexdigest()

def _bootstrap() -> None:

    if shutil.which("uv") is None:
        sys.exit("[docs] ✗ uv not found — install uv first (https://docs.astral.sh/uv/) or fix your PATH")
    if _venv_python().exists() and REQUIREMENTS_STAMP.exists() and REQUIREMENTS_STAMP.read_text().strip() == _requirements_digest():
        return
    print(f"[docs] bootstrapping {DOCS_VENV} (uv venv + uv pip install -r {REQUIREMENTS.name})")

    env: dict[str, str] = _child_env()
    subprocess.run(["uv", "venv", str(DOCS_VENV)], check=True, env=env)
    subprocess.run(
        ["uv", "pip", "install", "--python", str(_venv_python()), "-r", str(REQUIREMENTS)],
        check=True,
        env=env,
    )

    probe: int = subprocess.run(
        [str(_venv_python()), "-c", "import cairosvg"],
        capture_output=True,
        check=False,
    ).returncode
    if probe != 0:
        sys.exit("[docs] ✗ cairosvg import failed (the social plugin needs the system cairo library) — Debian/Ubuntu: sudo apt install libcairo2")
    REQUIREMENTS_STAMP.write_text(_requirements_digest())

def _fail_if_port_busy(port: int) -> None:

    probe: socket.socket = socket.socket()
    try:
        probe.bind(("0.0.0.0", port))
    except OSError:
        sys.exit(
            f"[docs] ✗ port {port} is already in use — find the process: ss -tlnp | grep :{port}; "
            f"if a previous serve did not exit cleanly, kill that mkdocs process and retry"
        )
    finally:
        probe.close()

def _child_env() -> dict[str, str]:

    env: dict[str, str] = dict(os.environ)
    for key in ("HTTP_PROXY", "HTTPS_PROXY", "NO_PROXY"):
        value = _env_file_value(key)
        if value:
            env.setdefault(key, value)
    return env

def _env_file_value(key: str) -> str:

    for name in (".env", ".env.local"):
        path: Path = REPO_ROOT / name
        if not path.is_file():
            continue
        for line in path.read_text(encoding="utf-8").splitlines():
            stripped: str = line.strip()
            if not stripped or stripped.startswith("#") or "=" not in stripped:
                continue
            k, _, v = stripped.partition("=")
            if k.strip() == key:
                return v.strip()
    return ""

def _run_mkdocs(args: list[str]) -> int:
    _bootstrap()

    wrapper = (
        "import faulthandler, runpy, sys\n"
        "faulthandler.dump_traceback_later(600, exit=True)\n"
        "sys.argv = ['mkdocs'] + sys.argv[1:]\n"
        "runpy.run_module('mkdocs', run_name='__main__')\n"
    )
    return subprocess.run(
        [str(_venv_python()), "-X", "faulthandler", "-c", wrapper, *args],
        cwd=str(REPO_ROOT),
        env=_child_env(),
        check=False,
    ).returncode

def _content_pages() -> list[Path]:

    return [
        p
        for p in sorted(DOCS_DIR.rglob("*.md"))
        if not any(part.startswith(".") for part in p.relative_to(DOCS_DIR).parts)
    ]

def _check_pairing() -> list[str]:

    problems: list[str] = []
    for page in _content_pages():
        if page.name.endswith(".zh.md"):
            base_name: str = page.name.removesuffix(".zh.md") + ".md"
            if base_name in PAIRING_EXEMPT:
                continue
            base: Path = page.with_name(base_name)
            if not base.exists():
                problems.append(
                    f"{page.relative_to(DOCS_DIR)} is an orphan zh page (no English twin {base_name})"
                )
            continue
        if page.name in PAIRING_EXEMPT:
            continue
        twin: Path = page.with_name(page.name.removesuffix(".md") + ".zh.md")
        if not twin.exists():
            problems.append(f"{page.relative_to(DOCS_DIR)} is missing its zh twin {twin.name}")
    return problems

def _check_forbidden() -> list[str]:

    hits: list[str] = []
    for target in [*_content_pages(), MKDOCS_YML]:
        text: str = target.read_text(encoding="utf-8")
        for pattern in FORBIDDEN_PATTERNS:
            if pattern in text:
                hits.append(f"{target.relative_to(REPO_ROOT)} contains forbidden string {pattern!r}")
        for pattern in FORBIDDEN_PATTERNS_RE:
            match: re.Match[str] | None = re.search(pattern, text)
            if match:
                hits.append(
                    f"{target.relative_to(REPO_ROOT)} contains forbidden pattern {pattern!r} (matched {match.group(0)!r})"
                )
    return hits

CONTROLLERS_GLOBS: tuple[str, ...] = (
    "kailash-app/src/main/java/com/wxcount/kailash/engine/**/controller/*.java",

    "kailash-cdp-relay/src/main/java/**/endpoint/*.java",
)

SERVLET_ENDPOINT_SPECS: tuple[tuple[str, str, tuple[str, ...]], ...] = (
    (
        "kailash-app/src/main/java/com/wxcount/kailash/mcp/McpServerConfiguration.java",
        "MCP_ENDPOINT",
        ("POST", "GET", "DELETE"),
    ),
)
API_REFERENCE: Path = DOCS_DIR / "api-reference.md"
API_REFERENCE_ZH: Path = DOCS_DIR / "api-reference.zh.md"
_CLASS_PREFIX_RE: re.Pattern[str] = re.compile(r'@RequestMapping\("([^"]+)"\)')
_METHOD_RE: re.Pattern[str] = re.compile(
    r"@(Get|Post|Put|Patch|Delete)Mapping(?:\(\s*(?:value\s*=\s*)?\"([^\"]*)\")?"
)

_DOC_ROW_RE: re.Pattern[str] = re.compile(r"^\| (`[^`|]+`(?: / `[^`|]+`)*) \| `(/api/[^`]+)` \|")
_METHOD_CELL_RE: re.Pattern[str] = re.compile(r"[A-Z]+")

def _normalize_path(path: str) -> str:

    return re.sub(r"\{[^}]*\}", "{}", path.split("?", 1)[0])

def _code_endpoints() -> set[str]:

    endpoints: set[str] = set()
    for pattern in CONTROLLERS_GLOBS:
        for src in sorted(REPO_ROOT.glob(pattern)):

            text: str = re.sub(r"/\*\*.*?\*/", "", src.read_text(encoding="utf-8"), flags=re.DOTALL)
            prefix_match = _CLASS_PREFIX_RE.search(text)
            prefix: str = prefix_match.group(1) if prefix_match else ""
            for method, path in _METHOD_RE.findall(text):
                endpoints.add(f"{method.upper()} {_normalize_path(prefix + path)}")
    return endpoints

def _servlet_endpoints() -> set[str]:

    endpoints: set[str] = set()
    for rel_path, constant, methods in SERVLET_ENDPOINT_SPECS:
        src: Path = REPO_ROOT / rel_path
        text = src.read_text(encoding="utf-8")
        declaration = re.search(rf'String {constant}\s*=\s*"([^"]+)"', text)
        if declaration is None:
            raise SystemExit(
                f"[docs] ✗ {rel_path} no longer declares String {constant} — "
                "update SERVLET_ENDPOINT_SPECS in docs.py"
            )
        for method in methods:
            endpoints.add(f"{method} {_normalize_path(declaration.group(1))}")
    return endpoints

def _doc_endpoints(page: Path) -> set[str]:

    endpoints: set[str] = set()
    for line in page.read_text(encoding="utf-8").splitlines():
        row = _DOC_ROW_RE.match(line.strip())
        if row:
            for method in _METHOD_CELL_RE.findall(row.group(1)):
                endpoints.add(f"{method} {_normalize_path(row.group(2))}")
    return endpoints

def _check_endpoints() -> list[str]:

    problems: list[str] = []
    code: set[str] = _code_endpoints() | _servlet_endpoints()
    for page in (API_REFERENCE, API_REFERENCE_ZH):
        doc: set[str] = _doc_endpoints(page)
        for endpoint in sorted(code - doc):
            problems.append(f"{page.name} missing endpoint: {endpoint}")
        for endpoint in sorted(doc - code):
            problems.append(f"{page.name} has an endpoint not present in code: {endpoint}")
    return problems

def _check_conflict_markers() -> list[str]:

    boundary = re.compile(r"^(?:<{7}|>{7})(?:\s|$)")
    separator = re.compile(r"^(?:={7}|\|{7})(?:\s|$)")
    problems: list[str] = []
    for target in _content_pages():
        text = target.read_text(encoding="utf-8")
        lines = text.splitlines()
        in_conflict = any(boundary.match(line) for line in lines)
        for line_number, line in enumerate(lines, 1):

            if boundary.match(line) or (in_conflict and separator.match(line)):
                problems.append(
                    f"{target.relative_to(REPO_ROOT)}:{line_number} contains a Git conflict marker: {line}"
                )
    return problems

SITE_LINK_FILES: tuple[Path, ...] = (
    REPO_ROOT / "README.oss.md",
    REPO_ROOT / "README.oss.zh.md",
    REPO_ROOT / "skills/kailash/SKILL.md",
)
_SITE_LINK_RE: re.Pattern[str] = re.compile(
    r"https://billgone\.github\.io/kailash(/[^\s)\]<>\"'`*。，；、]*)"
)
_SITE_VERSION_SEG_RE: re.Pattern[str] = re.compile(r"^(?:dev|latest|v?\d+\.\d+)/")

def _resolve_site_link(link_path: str) -> Path:

    stripped: str = link_path.split("#", 1)[0].split("?", 1)[0].lstrip("/")
    stripped = _SITE_VERSION_SEG_RE.sub("", stripped, count=1)
    target: Path = SITE_DIST / stripped
    return target if target.is_file() else target / "index.html"

def _check_site_links() -> list[str]:

    problems: list[str] = []
    for path in [*_content_pages(), *SITE_LINK_FILES]:
        if not path.is_file():
            problems.append(f"{path.relative_to(REPO_ROOT)} is missing — was the public facade file deleted?")
            continue
        text: str = path.read_text(encoding="utf-8")
        for match in _SITE_LINK_RE.finditer(text):
            line: int = text.count("\n", 0, match.start()) + 1
            expected: Path = _resolve_site_link(match.group(1))
            if not expected.is_file():
                problems.append(
                    f"{path.relative_to(REPO_ROOT)}:{line} site link does not resolve in the built site: "
                    f"{match.group(0)} (expected {expected.relative_to(REPO_ROOT)})"
                )
    return problems

def _cmd_check() -> int:
    rc: int = _run_mkdocs(["build", "--strict"])
    if rc != 0:
        return rc
    problems: list[str] = (
        _check_pairing()
        + _check_forbidden()
        + _check_conflict_markers()
        + _check_endpoints()
        + _check_site_links()
    )
    for problem in problems:
        print(f"[docs] ✗ {problem}")
    if problems:
        return 1
    print(
        "[docs] ✓ strict build + bilingual pairing (both directions) + internal-trace scan + "
        "conflict-marker scan + endpoint comparison (controllers + servlet registrations) + "
        "site-link resolution (README/SKILL/docs pages) all green"
    )
    return 0

GH_PAGES_BRANCH: str = "gh-pages"
FALLBACK_404_TEMPLATE: str = """<!DOCTYPE html>
<html>
<head>
  <meta charset="utf-8">
  <title>Redirecting</title>
  <script>
    (function () {
      var base = "@SITE_BASE@";
      var rest = window.location.pathname.slice(base.length);
      var first = rest.split("/")[0];
      // Already versioned (/kailash/dev/..., /kailash/latest/..., /kailash/0.10/...)
      // or the bare site root: nothing to prepend — this is a real 404, stop (no loop).
      if (first === "" || /^(dev|latest|v?\\d+\\.\\d+)$/.test(first)) return;
      window.location.replace(
        base + "@DEFAULT_VERSION@/" + rest + window.location.search + window.location.hash
      );
    })();
  </script>
  <noscript><meta http-equiv="refresh" content="1; url=@SITE_BASE@@DEFAULT_VERSION@/"></noscript>
</head>
<body>
  <p>Page not found. <a href="@SITE_BASE@@DEFAULT_VERSION@/">Go to the docs</a>.</p>
</body>
</html>
"""

def _site_base_path() -> str:

    match: re.Match[str] | None = re.search(
        r"^site_url:\s*(\S+)\s*$", MKDOCS_YML.read_text(encoding="utf-8"), re.MULTILINE
    )
    if match is None:
        raise SystemExit(
            "[docs] ✗ mkdocs.yml no longer declares site_url — cannot derive the 404 redirect base path"
        )
    path: str = urlparse(match.group(1)).path
    return path if path.endswith("/") else path + "/"

def _fallback_404_html(version: str) -> str:
    return (
        FALLBACK_404_TEMPLATE.replace("@SITE_BASE@", _site_base_path())
        .replace("@DEFAULT_VERSION@", version)
    )

def _sync_ghpages_404(repo: Path, version: str, remote: str = "origin") -> None:

    fetch: subprocess.CompletedProcess[str] = subprocess.run(
        ["git", "fetch", remote, GH_PAGES_BRANCH],
        cwd=str(repo),
        capture_output=True,
        text=True,
        check=False,
    )
    if fetch.returncode != 0:
        sys.exit(
            f"[docs] ✗ git fetch {remote} {GH_PAGES_BRANCH} failed — the {GH_PAGES_BRANCH} branch must exist "
            f"(the docs workflow creates it via 'mike deploy'); run that first. git stderr:\n{fetch.stderr}"
        )
    worktree: Path = Path(tempfile.mkdtemp(prefix="kailash-404-worktree-"))
    added: subprocess.CompletedProcess[str] = subprocess.run(
        ["git", "worktree", "add", "--detach", str(worktree), f"{remote}/{GH_PAGES_BRANCH}"],
        cwd=str(repo),
        capture_output=True,
        text=True,
        check=False,
    )
    if added.returncode != 0:
        shutil.rmtree(worktree, ignore_errors=True)
        sys.exit(f"[docs] ✗ git worktree add failed:\n{added.stderr}")
    try:
        (worktree / "404.html").write_text(_fallback_404_html(version), encoding="utf-8")
        status: subprocess.CompletedProcess[str] = subprocess.run(
            ["git", "status", "--porcelain", "--", "404.html"],
            cwd=str(worktree),
            capture_output=True,
            text=True,
            check=False,
        )
        if status.stdout.strip() == "":
            print(f"[docs] ✓ gh-pages root 404.html already targets '{version}' — nothing to push")
            return
        subprocess.run(
            ["git", "add", "404.html"],
            cwd=str(worktree),
            capture_output=True,
            check=True,
        )
        subprocess.run(
            ["git", "commit", "-m", f"docs: point the root 404 redirect at default version {version}"],
            cwd=str(worktree),
            capture_output=True,
            text=True,
            check=True,
        )
        pushed: subprocess.CompletedProcess[str] = subprocess.run(
            ["git", "push", remote, f"HEAD:{GH_PAGES_BRANCH}"],
            cwd=str(worktree),
            capture_output=True,
            text=True,
            check=False,
        )
        if pushed.returncode != 0:
            sys.exit(f"[docs] ✗ git push {remote} {GH_PAGES_BRANCH} failed:\n{pushed.stderr}")
        print(f"[docs] ✓ gh-pages root 404.html pushed — version-less links now fall back to '{version}'")
    finally:
        subprocess.run(
            ["git", "worktree", "remove", "--force", str(worktree)],
            cwd=str(repo),
            capture_output=True,
            check=False,
        )

def _cmd_deploy_404(version: str) -> int:
    _sync_ghpages_404(REPO_ROOT, version)
    return 0

def main() -> int:
    parser: argparse.ArgumentParser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "command", nargs="?", choices=["serve", "build", "check", "deploy-404"], default=None
    )
    parser.add_argument(
        "version", nargs="?", default=None, help="default version the 404 fallback targets (deploy-404 only)"
    )
    args: argparse.Namespace = parser.parse_args()
    if args.command is None:
        _bootstrap()
        print(f"[docs] ✓ venv ready: {DOCS_VENV}")
        return 0
    if args.command == "check":
        return _cmd_check()
    if args.command == "deploy-404":
        if not args.version:
            parser.error("deploy-404 requires a version argument, e.g.: python3 docs.py deploy-404 dev")
        return _cmd_deploy_404(args.version)
    if args.command == "serve":
        _fail_if_port_busy(8000)
        return _run_mkdocs(["serve", "--dev-addr", "0.0.0.0:8000"])
    return _run_mkdocs([args.command])

if __name__ == "__main__":
    sys.exit(main())
