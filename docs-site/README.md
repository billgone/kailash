# Kailash documentation site

Built with [Material for MkDocs](https://squidfunk.github.io/mkdocs-material/),
bilingual (English default + `*.zh.md` Chinese twins).

## Preview locally

```bash
python3 docs.py serve   # bootstraps docs-site-venv/ via uv, then serves on 0.0.0.0:8000/kailash/ (LAN-reachable)
```

## Gate

```bash
python3 docs.py check   # mkdocs build --strict + bilingual pairing + no-internal-refs scan + conflict-marker scan
```

Expected noise in `serve` logs (both harmless): `GET /versions.json 404` — the mike
version menu fetches it, and it only exists after the first real deploy; and
per-page `sitemap.xml` probes, which come from browser extensions (the built
HTML has zero sitemap references — grep it if in doubt).

Rules: every `page.md` needs a `page.zh.md` twin; no internal addresses
(placeholders like `<your-host>` instead); no leftover Git conflict markers;
social plugin needs system cairo (`apt install libcairo2`).

**Contract changes must update the docs in the same change.** Anything
user-facing — REST endpoints added/removed/renamed, DTO or spec fields,
permission levels, behavior or error-code semantics — ships with its
`docs-site/` update, or it gets sent back at review. `docs.py check` catches
the mechanical drift (broken links, missing twins, leftover Git conflict markers,
endpoint table vs. controller annotations); semantic sync is on you and your reviewer. The social plugin's first cold-cache build also
downloads fonts from Google Fonts (via requests without a timeout — if the
network can't reach it the build hangs instead of erroring), so local/CI
machines need access to that domain or a pre-warmed `.cache/`. External
services go-live checklist (Pages / giscus / GA4) is maintained by the team.
