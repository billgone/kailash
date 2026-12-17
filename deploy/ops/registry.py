#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

from __future__ import annotations

import base64
import json
import os
import re
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path

from ops.config import load_env, load_stack
from ops.process import confirm_or_exit

HTTP_TIMEOUT_SECONDS: int = 30
_PAGE_SIZE: int = 100
_MAX_PAGES: int = 100

_MANIFEST_ACCEPT: str = (
    "application/vnd.docker.distribution.manifest.v2+json, "
    "application/vnd.oci.image.manifest.v1+json, "
    "application/vnd.docker.distribution.manifest.list.v2+json, "
    "application/vnd.oci.image.index.v1+json"
)

_PUBLIC_REGISTRY_HOSTS: frozenset[str] = frozenset(
    {"ghcr.io", "registry-1.docker.io", "docker.io", "docker.elastic.co"}
)
_DIGEST_RE: re.Pattern[str] = re.compile(r"sha256:[0-9a-f]{64}")
_LINK_NEXT_RE: re.Pattern[str] = re.compile(r'<([^>]+)>\s*;\s*rel="?next"?')
_CHALLENGE_PARAM_RE: re.Pattern[str] = re.compile(r'(\w+)="([^"]*)"')

class _NoRedirectHandler(urllib.request.HTTPRedirectHandler):

    def redirect_request(
        self,
        req: urllib.request.Request,
        fp: object,
        code: int,
        msg: str,
        headers: object,
        newurl: str,
    ) -> None:
        return None

class RegistryError(RuntimeError):
        pass

class RegistryNotFoundError(RegistryError):
        pass

class RegistryMethodNotAllowedError(RegistryError):
        pass

@dataclass(frozen=True)
class ImageReference:

    name: str
    host: str
    repo: str
    tag: str
    digest: str | None

def _looks_like_host(segment: str) -> bool:
    return "." in segment or ":" in segment or segment == "localhost"

def parse_image_ref(ref: str) -> ImageReference:

    value = ref.strip()
    if not value:
        raise RegistryError("镜像引用为空")
    name_part, separator, digest_part = value.partition("@")
    if separator and _DIGEST_RE.fullmatch(digest_part) is None:
        raise RegistryError(f"镜像 digest 不是 sha256 形式: {value}")
    slash = name_part.rfind("/")
    colon = name_part.rfind(":")
    if colon > slash:
        name = name_part[:colon]
        tag = name_part[colon + 1 :]
    else:
        name = name_part
        tag = "latest"
    if not tag:
        raise RegistryError(f"镜像 tag 为空: {value}")
    first = name.split("/", 1)[0]
    if "/" in name and _looks_like_host(first):
        host = first
        repo = name[len(first) + 1 :]
        display_name = name
    else:
        host = "registry-1.docker.io"
        repo = name if "/" in name else f"library/{name}"
        display_name = name
    if host == "docker.io":
        host = "registry-1.docker.io"
    if not repo:
        raise RegistryError(f"镜像 repo 为空: {value}")
    return ImageReference(
        name=display_name,
        host=host,
        repo=repo,
        tag=tag,
        digest=digest_part or None,
    )

def _credentials(host: str) -> tuple[str, str] | None:

    if host not in _PUBLIC_REGISTRY_HOSTS:
        user = os.environ.get("REGISTRY_USERNAME", "").strip()
        password = os.environ.get("REGISTRY_PASSWORD", "").strip()
        if user and password:
            return user, password
    if host == "ghcr.io":
        ghcr_user = os.environ.get("GHCR_USERNAME", "").strip() or os.environ.get(
            "GITHUB_ACTOR", ""
        ).strip()
        ghcr_token = os.environ.get("GHCR_TOKEN", "").strip() or os.environ.get(
            "GITHUB_TOKEN", ""
        ).strip()
        if ghcr_user and ghcr_token:
            return ghcr_user, ghcr_token
    return None

def _opener(host: str) -> urllib.request.OpenerDirector:

    no_proxy = {
        item.strip()
        for item in os.environ.get("REGISTRY_NO_PROXY_HOSTS", "").split(",")
        if item.strip()
    }
    if host in no_proxy or host not in _PUBLIC_REGISTRY_HOSTS:
        return urllib.request.build_opener(
            urllib.request.ProxyHandler({}), _NoRedirectHandler()
        )
    return urllib.request.build_opener(_NoRedirectHandler())

def _basic_header(user: str, password: str) -> str:
    token = base64.b64encode(f"{user}:{password}".encode()).decode("ascii")
    return f"Basic {token}"

def _url_host(url: str) -> str:
    return (urllib.parse.urlsplit(url).hostname or "").lower()

def _require_same_host(client_host: str, url: str, *, what: str) -> None:

    if urllib.parse.urlsplit(url).scheme != "https":
        raise RegistryError(f"{client_host} 的 {what} 非 https（拒绝降级）: 跨源校验失败")
    target_host = _url_host(url)
    expected_host = _url_host(f"https://{client_host}")
    if target_host != expected_host:
        raise RegistryError(
            f"{client_host} 的 {what} 指向跨源地址 {target_host or url!r}——拒绝（防凭证外带）"
        )

def _version_key(version: str) -> tuple[tuple[int, int, tuple[tuple[int, int, str], ...]], ...]:

    segments: list[tuple[int, int, tuple[tuple[int, int, str], ...]]] = []
    for segment in version.lower().split("."):
        digits = ""
        for char in segment:
            if not char.isdigit():
                break
            digits += char
        suffix = segment[len(digits) :]
        suffix_key = tuple(
            (1, int(token), "") if token.isdigit() else (0, 0, token)
            for token in re.findall(r"\d+|\D+", suffix)
        )
        segments.append((int(digits) if digits else 0, 1 if not suffix else 0, suffix_key))
    return tuple(segments)

class RegistryClient:

    def __init__(self, reference: ImageReference) -> None:
        self.reference: ImageReference = reference
        self.host: str = reference.host
        self.repo: str = reference.repo
        self._token: str | None = None
        self._opener: urllib.request.OpenerDirector = _opener(self.host)

    @classmethod
    def for_image_ref(cls, ref: str) -> RegistryClient:
        return cls(parse_image_ref(ref))

    @property
    def base_url(self) -> str:
        return f"https://{self.host}/v2"

    def image_ref(self, tag: str, digest: str | None = None) -> str:

        ref = f"{self.reference.name}:{tag}"
        return f"{ref}@{digest}" if digest else ref

    def _fetch_token(self, challenge: str) -> str:
        params = dict(_CHALLENGE_PARAM_RE.findall(challenge))
        realm = params.get("realm")
        if not realm:
            raise RegistryError(f"{self.host} 的 Bearer 挑战缺 realm: {challenge}")
        query: dict[str, str] = {}
        if params.get("service"):
            query["service"] = params["service"]
        if params.get("scope"):
            query["scope"] = params["scope"]
        url = realm + ("?" + urllib.parse.urlencode(query) if query else "")
        headers = {"User-Agent": "kailash-deploy-update-deps"}
        credentials = _credentials(self.host)
        if credentials is not None:

            _require_same_host(self.host, url, what="token realm")
            headers["Authorization"] = _basic_header(*credentials)
        request = urllib.request.Request(url, headers=headers, method="GET")
        try:
            with self._opener.open(request, timeout=HTTP_TIMEOUT_SECONDS) as response:
                payload: object = json.loads(response.read().decode("utf-8"))
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
            raise RegistryError(f"{self.host} token 获取失败: {exc}") from exc
        if not isinstance(payload, dict):
            raise RegistryError(f"{self.host} token 响应非对象")
        token = payload.get("token") or payload.get("access_token")
        if not isinstance(token, str) or not token:
            raise RegistryError(f"{self.host} token 响应缺 token")
        return token

    def _request(
        self, url: str, *, method: str = "GET", accept: str | None = None
    ) -> tuple[bytes, dict[str, str]]:

        headers: dict[str, str] = {"User-Agent": "kailash-deploy-update-deps"}
        if accept is not None:
            headers["Accept"] = accept
        if self._token is not None:
            headers["Authorization"] = f"Bearer {self._token}"
        else:
            credentials = _credentials(self.host)
            if credentials is not None:
                headers["Authorization"] = _basic_header(*credentials)
        request = urllib.request.Request(url, headers=headers, method=method)
        try:
            with self._opener.open(request, timeout=HTTP_TIMEOUT_SECONDS) as response:
                return response.read(), {
                    key.lower(): value for key, value in response.headers.items()
                }
        except urllib.error.HTTPError as exc:
            if exc.code == 401:
                challenge = exc.headers.get("WWW-Authenticate", "")
                if challenge.lower().startswith("bearer "):
                    self._token = self._fetch_token(challenge)
                elif challenge.lower().startswith("basic "):
                    credentials = _credentials(self.host)
                    if credentials is None:
                        raise RegistryError(
                            f"{self.host} 要求 Basic 认证（设置 REGISTRY_USERNAME/REGISTRY_PASSWORD）"
                        ) from exc
                    self._token = ""
                else:
                    raise RegistryError(
                        f"{self.host} 返回 401 且无支持的认证挑战: {challenge!r}"
                    ) from exc
                return self._retry(url, method, accept)
            if exc.code in (405, 501):
                raise RegistryMethodNotAllowedError(
                    f"{method} {url} → HTTP {exc.code}（方法不支持）"
                ) from exc
            if exc.code == 404:
                raise RegistryNotFoundError(
                    f"{method} {url} → HTTP 404"
                ) from exc
            detail = "（凭证无效或无权读）" if exc.code in (403, 401) else ""
            raise RegistryError(f"{method} {url} → HTTP {exc.code}{detail}") from exc
        except (urllib.error.URLError, TimeoutError) as exc:
            raise RegistryError(f"{method} {url} 失败: {exc}") from exc

    def _retry(
        self, url: str, method: str, accept: str | None
    ) -> tuple[bytes, dict[str, str]]:
        headers: dict[str, str] = {"User-Agent": "kailash-deploy-update-deps"}
        if accept is not None:
            headers["Accept"] = accept
        if self._token:
            headers["Authorization"] = f"Bearer {self._token}"
        else:
            credentials = _credentials(self.host)
            if credentials is None:
                raise RegistryError(f"{self.host} 认证失败")
            headers["Authorization"] = _basic_header(*credentials)
        request = urllib.request.Request(url, headers=headers, method=method)
        try:
            with self._opener.open(request, timeout=HTTP_TIMEOUT_SECONDS) as response:
                return response.read(), {
                    key.lower(): value for key, value in response.headers.items()
                }
        except urllib.error.HTTPError as exc:
            if exc.code in (405, 501):
                raise RegistryMethodNotAllowedError(
                    f"{method} {url} → HTTP {exc.code}（方法不支持）"
                ) from exc
            if exc.code == 404:
                raise RegistryNotFoundError(f"{method} {url} → HTTP 404") from exc
            raise RegistryError(f"{method} {url} → HTTP {exc.code}（认证后仍被拒）") from exc
        except (urllib.error.URLError, TimeoutError) as exc:
            raise RegistryError(f"{method} {url} 失败: {exc}") from exc

    def tags(self) -> list[str]:

        tags: list[str] = []
        url = f"{self.base_url}/{self.repo}/tags/list?n={_PAGE_SIZE}"
        seen_pages = 0
        while True:
            body, headers = self._request(url)
            try:
                payload: object = json.loads(body.decode("utf-8"))
            except (UnicodeDecodeError, json.JSONDecodeError) as exc:
                raise RegistryError(f"{self.repo} 的 tags/list 响应不是合法 JSON: {exc}") from exc
            if not isinstance(payload, dict):
                raise RegistryError(f"{self.repo} 的 tags/list 响应非对象")
            raw_tags = payload.get("tags", [])
            if raw_tags is None:
                raw_tags = []
            if not isinstance(raw_tags, list) or not all(
                isinstance(tag, str) for tag in raw_tags
            ):
                raise RegistryError(f"{self.repo} 的 tags/list 响应含非法 tags")
            tags.extend(tag for tag in raw_tags if tag)
            seen_pages += 1
            link = headers.get("link", "")
            next_url = _LINK_NEXT_RE.search(link)
            if next_url is None:
                break
            if seen_pages >= _MAX_PAGES:
                raise RegistryError(
                    f"{self.repo} 的 tags/list 超过 {_MAX_PAGES} 页仍有下一页——拒绝静默漏读"
                )
            joined = urllib.parse.urljoin(f"https://{self.host}/", next_url.group(1))

            _require_same_host(self.host, joined, what="Link rel=next")
            url = joined
        if not tags:
            raise RegistryError(f"{self.repo} 的 tags/list 未列出任何 tag")
        return sorted(tags, key=lambda tag: _version_key(tag.lower()))

    def manifest_digest(self, tag: str) -> str:

        url = f"{self.base_url}/{self.repo}/manifests/{tag}"
        try:
            _body, headers = self._request(url, method="HEAD", accept=_MANIFEST_ACCEPT)
        except RegistryMethodNotAllowedError:

            _body, headers = self._request(url, accept=_MANIFEST_ACCEPT)
        digest = headers.get("docker-content-digest", "")
        if not digest:
            raise RegistryError(f"{self.repo}:{tag} 的 manifest 响应未带 Docker-Content-Digest")
        return digest

@dataclass(frozen=True)
class ImagePin:

    key: str
    env_key: str
    label: str
    major_prefix: str | None = None
    require_sub: str | None = None
    lockstep_group: str | None = None
    stable_only: bool = True
    local: bool = False

def pins_from_stack(stack: dict[str, object]) -> list[ImagePin]:
    raw_pins = stack.get("image_pins", [])
    if not isinstance(raw_pins, list) or not all(isinstance(item, dict) for item in raw_pins):
        raise TypeError("stack.json 的 image_pins 必须是对象数组")
    pins: list[ImagePin] = []
    for raw in raw_pins:
        if not isinstance(raw, dict):
            continue
        key = raw.get("key")
        env_key = raw.get("env_key")
        label = raw.get("label", env_key)
        if not isinstance(key, str) or not isinstance(env_key, str) or not isinstance(label, str):
            raise TypeError("image_pins 条目必须含字符串 key/env_key/label")
        major_prefix = raw.get("major_prefix")
        require_sub = raw.get("require_sub")
        lockstep_group = raw.get("lockstep_group")
        stable_only = raw.get("stable_only", True)
        local = raw.get("local", False)
        if major_prefix is not None and not isinstance(major_prefix, str):
            raise TypeError(f"{key} 的 major_prefix 必须是字符串")
        if require_sub is not None and not isinstance(require_sub, str):
            raise TypeError(f"{key} 的 require_sub 必须是字符串")
        if lockstep_group is not None and not isinstance(lockstep_group, str):
            raise TypeError(f"{key} 的 lockstep_group 必须是字符串")
        if not isinstance(stable_only, bool):
            raise TypeError(f"{key} 的 stable_only 必须是布尔值")
        if not isinstance(local, bool):
            raise TypeError(f"{key} 的 local 必须是布尔值")
        pins.append(
            ImagePin(
                key=key,
                env_key=env_key,
                label=label,
                major_prefix=major_prefix,
                require_sub=require_sub,
                lockstep_group=lockstep_group,
                stable_only=stable_only,
                local=local,
            )
        )
    return pins

@dataclass(frozen=True)
class ImageStatus:

    pin: ImagePin
    client: RegistryClient
    tag: str
    digest: str | None
    registry_digest: str | None
    newer_tags: tuple[str, ...]

def _is_stable_tag(tag: str) -> bool:

    value = tag.lower()
    if re.search(r"(?:alpha|beta|rc|snapshot|preview)", value):
        return False
    patterns = (
        r"v?\d+(?:\.\d+)*",
        r"v?\d+(?:\.\d+)*-tangka\.\d+",
        r"v?\d+(?:\.\d+)*-wx\.\d+",
        r"v?\d+(?:\.\d+)*-management",
        r"release\.[0-9tz:-]+(?:-cpuv1)?(?:-tangka\.\d+)?",
    )
    return any(re.fullmatch(pattern, value) is not None for pattern in patterns)

def _newer_tags(
    current: str,
    published: list[str],
    major_prefix: str | None,
    require_sub: str | None,
    *,
    stable_only: bool = True,
) -> tuple[str, ...]:
    current_key = _version_key(current.lower())
    newer = tuple(
        tag
        for tag in published
        if tag.lower() != current.lower() and _version_key(tag.lower()) > current_key
    )
    if stable_only:
        newer = tuple(tag for tag in newer if _is_stable_tag(tag))
    if major_prefix is not None:
        prefix = f"{major_prefix}."
        newer = tuple(tag for tag in newer if tag.startswith(prefix))
    if require_sub is not None:
        newer = tuple(tag for tag in newer if require_sub in tag)
    return newer

def collect_statuses(env: dict[str, str], pins: list[ImagePin]) -> list[ImageStatus]:

    statuses: list[ImageStatus] = []
    tags_cache: dict[tuple[str, str], list[str]] = {}
    for pin in pins:
        if pin.local:

            continue
        ref = env.get(pin.env_key, "").strip()
        if not ref:
            raise RegistryError(f".env 的 {pin.env_key} 未配置——镜像钉点缺失，拒绝巡检")
        client = RegistryClient.for_image_ref(ref)
        reference = client.reference
        try:
            registry_digest: str | None = client.manifest_digest(reference.tag)
        except RegistryNotFoundError:
            registry_digest = None
        cache_key = (client.host, client.repo)
        if cache_key not in tags_cache:
            tags_cache[cache_key] = client.tags()
        statuses.append(
            ImageStatus(
                pin=pin,
                client=client,
                tag=reference.tag,
                digest=reference.digest,
                registry_digest=registry_digest,
                newer_tags=_newer_tags(
                    reference.tag, tags_cache[cache_key], pin.major_prefix, pin.require_sub,
                    stable_only=pin.stable_only,
                ),
            )
        )
    return statuses

def _short_digest(digest: str | None) -> str:
    if not digest:
        return "未锁定"
    return digest[: len("sha256:") + 12] + "…"

def _newest_line(tags: tuple[str, ...]) -> str:
    shown = tags[-5:]
    ellipsis = "… " if len(tags) > 5 else ""
    return ellipsis + "  ".join([*shown[:-1], f"{shown[-1]}（最新）"])

def _print_report(statuses: list[ImageStatus]) -> None:
    lines: list[str] = ["镜像指针巡检", ""]
    for index, status in enumerate(statuses, 1):
        lines.append(f"{index}. {status.pin.label}")
        if status.registry_digest is None:
            drift = "⚠ 当前 tag 已从 registry 删除——钉点已死，必须升级到新 tag"
        elif status.digest is None:
            drift = "未锁定 digest（首次 --apply 时写入）"
        elif status.digest != status.registry_digest:
            drift = (
                f"⚠ digest 已漂移（钉死 {_short_digest(status.digest)}，"
                f"registry 当前 {_short_digest(status.registry_digest)}）"
            )
        else:
            drift = "digest 与 registry 一致"
        lines.append(
            f"   钉点: .env: {status.pin.env_key}    当前: {status.tag} @ "
            f"{_short_digest(status.digest)}（{drift}）"
        )
        if status.newer_tags:
            lines.append(f"   可升级 tag: {_newest_line(status.newer_tags)}")
        elif status.registry_digest is None:
            lines.append("   ⚠ registry 上无更新 tag——当前 tag 已死且无替代，找发布方确认")
        else:
            lines.append("   已是最新，无可升级 tag")
        lines.append("")
    candidates = [
        f"{status.pin.key}={status.newer_tags[-1]}"
        for status in statuses
        if status.newer_tags
    ]
    lines.append(
        "升级命令: python3 update-deps.py --apply " + (" ".join(candidates) or "<名称>=<tag>")
    )
    print("\n".join(lines))

def _validate_target(status: ImageStatus, target: str) -> None:
    if target.lower() == status.tag.lower():
        if status.registry_digest is None:
            raise RegistryError(
                f"{status.pin.key} 当前 tag {status.tag} 已从 registry 删除——同 tag 无法刷新"
            )
        if status.digest == status.registry_digest:
            raise RegistryError(
                f"{status.pin.key} 已在 tag {target} 且 digest 与 registry 一致，无需更新"
            )
        return
    if target not in status.newer_tags:
        available = "  ".join(status.newer_tags) or "（无可升级 tag）"
        raise RegistryError(
            f"{status.pin.key}={target} 不是可用升级目标——须是 registry 已发布、"
            f"新于当前 {status.tag} 的 tag；可升级: {available}"
        )

def _check_lockstep(
    status_by_key: dict[str, ImageStatus], selections: dict[str, str]
) -> None:
    groups: dict[str, dict[str, str]] = {}
    for key, status in status_by_key.items():
        group = status.pin.lockstep_group
        if group is None or status.pin.local:
            continue
        groups.setdefault(group, {})[key] = selections.get(key, status.tag)
    for group, tags in groups.items():
        versions = {tag for tag in tags.values() if tag}
        if len(versions) > 1:
            detail = "，".join(f"{key}={tag}" for key, tag in tags.items())
            raise RegistryError(
                f"镜像组 {group} 的 tag 不一致（组内应同号发布）——{detail}。"
                f"如确需单镜像升级，请把组内全部钉点都列进 --apply（同 tag 项表示只刷 digest）"
            )

def _updated_env_text(path: Path, updates: dict[str, str]) -> str:

    old = path.read_text(encoding="utf-8")
    new = old
    for key, value in updates.items():
        pattern = re.compile(rf"(?m)^{re.escape(key)}=.*$")
        hits = len(pattern.findall(new))
        if hits != 1:
            raise RegistryError(f"{path.name} 中 {key}= 行数异常（期望 1，实际 {hits}）——拒绝改写")
        new = pattern.sub(f"{key}={value}", new, count=1)
    return new

def _apply(
    stack_root: Path,
    statuses: list[ImageStatus],
    pairs: list[tuple[str, str]],
) -> int:
    status_by_key = {status.pin.key: status for status in statuses}
    selections: dict[str, str] = {}
    for key, target in pairs:
        if key in selections:
            raise RegistryError(f"--apply 重复指定 {key}")
        if key not in status_by_key:
            known = " / ".join(status_by_key)
            raise RegistryError(f"未知钉点名 {key}（可用: {known}）")
        selections[key] = target
    for key, target in selections.items():
        _validate_target(status_by_key[key], target)
    _check_lockstep(status_by_key, selections)
    env_path = stack_root / ".env"

    updates: dict[str, str] = {}
    for key, target in selections.items():
        status = status_by_key[key]
        digest = status.client.manifest_digest(target)
        updates[status.pin.env_key] = status.client.image_ref(target, digest)
    new_text = _updated_env_text(env_path, updates)

    fd, temp_name = tempfile.mkstemp(prefix=".env.update-", dir=env_path.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as handle:
            handle.write(new_text)
            handle.flush()
            os.fsync(handle.fileno())
        os.chmod(temp_name, env_path.stat().st_mode & 0o777)
        os.replace(temp_name, env_path)
    finally:
        if os.path.exists(temp_name):
            os.unlink(temp_name)
    for key, new_ref in updates.items():
        print(f"  ✓ {key}: {new_ref}")
    print("· 改动停在工作区（未 commit、未 push）；部署生效 = docker pull + up + check")
    return 0

def _choices_lines(statuses: list[ImageStatus]) -> list[str]:
    lines: list[str] = []
    for status in statuses:
        options = list(reversed(status.newer_tags))
        if (
            status.registry_digest is not None
            and status.digest is not None
            and status.digest != status.registry_digest
        ):
            options.append(status.tag)
        if options:
            lines.append(f"{status.pin.key}|{status.tag}|{','.join(options)}")
    return lines

def _parse_update_args(argv: list[str]) -> tuple[bool, list[tuple[str, str]], bool]:
    choices = False
    assume_yes = False
    pairs: list[tuple[str, str]] = []
    index = 0
    while index < len(argv):
        arg = argv[index]
        if arg == "--choices":
            choices = True
            index += 1
        elif arg == "--yes":
            assume_yes = True
            index += 1
        elif arg == "--apply":
            index += 1
            if index >= len(argv) or argv[index].startswith("--"):
                raise ValueError("--apply 后需要 NAME=TAG 列表")
            while index < len(argv) and not argv[index].startswith("--"):
                token = argv[index]
                match = re.fullmatch(r"([a-z0-9-]+)=([0-9A-Za-z._-]+)", token)
                if match is None:
                    raise ValueError(f"--apply 参数应为 <钉点名>=<tag>，收到: {token!r}")
                pairs.append((match.group(1), match.group(2)))
                index += 1
        else:
            raise ValueError(f"update-deps 不支持的参数: {arg}")
    if choices and pairs:
        raise ValueError("--choices 与 --apply 互斥")
    return choices, pairs, assume_yes

def update_deps(stack_root: Path, argv: list[str]) -> int:

    choices, pairs, assume_yes = _parse_update_args(argv)
    stack = load_stack(stack_root)
    pins = pins_from_stack(stack)
    if not pins:
        raise RegistryError("stack.json 缺 image_pins（无法巡检镜像）")
    env = load_env(stack_root)
    try:
        statuses = collect_statuses(env, pins)
    except RegistryError as exc:
        print(f"[update-deps] ✗ {exc}", file=sys.stderr if choices else sys.stdout)
        return 1
    if choices:
        for line in _choices_lines(statuses):
            print(line)
        return 0
    if pairs:
        confirm_or_exit(f"改写 .env 镜像钉点 {len(pairs)} 处", assume_yes=assume_yes)
        return _apply(stack_root, statuses, pairs)
    _print_report(statuses)
    return 0
