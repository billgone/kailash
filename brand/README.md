# Kailash Brand Assets (logo v8)

The Mount Kailash mountain logo (v8, final): asymmetric mountain body + unfilled light-blue strokes + enlarged pure-white snow cap + cool-white clouds.
This directory is the **single source** of the logo — every scenario (website / banner / demos / external docs) takes it from here; keep no copies elsewhere.

## Files and their roles

| File | Purpose | Color mechanism |
|---|---|---|
| `kailash-logo.svg` | **UI variant** — for inlining in the kailash-web frontend only (login-page brand area, top-bar wordmark) | Three CSS variables: `--kailash-line` (mountain body / ridge / outlines), `--kailash-snow` (snow-cap fill, always `#ffffff`), `--kailash-cloud` (cloud fill). The file embeds a `<style>` with self-contained light defaults plus a `body[arco-theme="dark"]` override |
| `kailash-logo-color.svg` | **Standalone full-color variant** — every external context outside a UI theme: website / banner / README / slide decks / dark backgrounds | No CSS variables; dark-context solid colors hardcoded: line `#3aa3ff` + snow cap `#ffffff` + clouds `#e3eefb` |
| `favicon.svg` | Browser tab icon | Derived from the full-color variant (same color values) — tabs have no UI theme context, so solid colors are always used |
| tunnel-client icons (generated, not stored) | The tunnel client's app icons and tray icons are **generated** from the full-color variant at build time (`tunnel-client/packaging/icons/gen-icons.py`); the rendered PNG / `.ico` / `.icns` artifacts are kept out of the repository | Full-color variant rendered as-is (app icons); tray composite scales it down uniformly on a new canvas and adds a status dot whose three colors are new values used only there |
| `README.md` | This document | — |

## Color values (v8, final — do not change)

| Variable | Dark | Light |
|---|---|---|
| `--kailash-line` (mountain body / ridge / outlines) | `#3aa3ff` | `#1f8fff` |
| `--kailash-snow` (snow-cap fill) | `#ffffff` (constant) | `#ffffff` (constant) |
| `--kailash-cloud` (cloud fill) | `#e3eefb` | `#d7e4f3` |

## Usage constraints

1. **No recoloring, no distortion**: never adjust color values / stroke widths / viewBox / path data; no stretching, cropping, rotation, or drop shadows. Uniform scaling is not in the prohibited list (the same way `favicon.svg`'s 24×24 canvas is displayed at 16×16 by the browser).
2. **Always use the full-color variant** (`kailash-logo-color.svg`) for external scenarios — the UI variant depends on the in-page `body[arco-theme]` context; outside a UI it does not follow any theme, and its light colors lack contrast on external dark backgrounds.
3. **How the UI variant is inlined** (kailash-web resolves the vite alias `@brand` → this directory):

   ```ts
   // Import the SVG text with ?raw and inline it via v-html — inlining is required (no <img src>),
   // so the dark override rule (body[arco-theme="dark"] svg) matches inside the page document.
   import logoRaw from "@brand/kailash-logo.svg?raw";
   ```

   When the UI variant is referenced via `<img src>`, the SVG is a standalone document: it always shows the light defaults and does not switch in dark mode — use the full-color variant whenever an image form is needed.
4. Changing the logo means changing the four path bodies (design spec §3 "logo brand asset conventions"); all three files must be updated in lockstep — never only one of them.
