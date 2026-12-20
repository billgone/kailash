# Kailash Brand Assets (logo v9)

The Mount Kailash contour-line logo (v9, alpenglow palette — candidate #15): three nested contour lines with one vertical alpenglow gradient (summit gold → alpenglow orange → shadow blue) + a warm-outlined pure-white snow cap.
This directory is the **single source** of the logo — every scenario (website / banner / demos / external docs) takes it from here; keep no copies elsewhere.

## Files and their roles

| File | Purpose | Color mechanism |
|---|---|---|
| `kailash-logo.svg` | **UI variant** — for inlining in the kailash-web frontend only (login-page brand area, top-bar wordmark) | Five CSS variables: `--kailash-glow-top` / `--kailash-glow-mid` / `--kailash-glow-base` (the vertical contour gradient), `--kailash-snow` (snow-cap fill, always `#ffffff`), and `--kailash-snow-stroke` (snow-cap outline). The file embeds a `<style>` with self-contained light defaults plus a `body[arco-theme="dark"]` override |
| `kailash-logo-color.svg` | **Standalone full-color variant** — every external context outside a UI theme: website / banner / README / slide decks / dark backgrounds | No CSS variables; dark-context solid colors hardcoded: contour gradient `#ffe2a4` → `#f0a23c` → `#2f8ae8`, snow cap `#ffffff` + outline `#f0a23c` |
| `favicon.svg` | Browser tab icon | Derived from the full-color variant (same color values) — tabs have no UI theme context, so solid colors are always used |
| tunnel-client icons (generated, committed) | The tunnel client's app icons and tray icons are **generated** from the full-color variant by (`tunnel-client/packaging/icons/gen-icons.py`); the rendered PNG / `.ico` / `.icns` artifacts are committed into the repository (regenerate and commit them whenever the logo or template changes) | Full-color variant rendered as-is (app icons); tray composite scales it down uniformly on a new canvas and adds a status dot whose three colors are new values used only there |
| `README.md` | This document | — |

## Color values (v9, final — do not change)

| Variable | Dark | Light | Standalone full-color |
|---|---|---|---|
| `--kailash-glow-top` (contour gradient summit stop) | `#ffe2a4` | `#d9952e` | `#ffe2a4` |
| `--kailash-glow-mid` (contour gradient midpoint stop) | `#f0a23c` | `#cf6f20` | `#f0a23c` |
| `--kailash-glow-base` (contour gradient base stop) | `#2f8ae8` | `#1f6fd6` | `#2f8ae8` |
| `--kailash-snow` (snow-cap fill) | `#ffffff` (constant) | `#ffffff` (constant) | `#ffffff` |
| `--kailash-snow-stroke` (snow-cap outline) | `#f0a23c` | `#cf7a20` | `#f0a23c` |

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
4. Changing the logo means changing the four mark paths plus the `<defs>` gradient (design spec §3 "logo brand asset conventions"); all three files must be updated in lockstep — never only one of them.
   The tunnel-client icon generator extracts the `<defs>` block and the four `<path>` elements verbatim from `kailash-logo-color.svg` (the `<defs>` block carries the gradient that the contour paths reference) — keep the gradient inside a single `<defs>` element and keep each path self-closing.
