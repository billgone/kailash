---
date: 2026-10-12
slug: hello-kailash
tags: [announcement]
---

# Kailash docs site is live

Preparing test resources shouldn't take over your development time. Kailash
allocates PostgreSQL schemas, Elasticsearch indices, Redis databases, Hatchet
tenants, MinIO buckets, MySQL databases, RabbitMQ vhosts, and Chrome contexts,
and manages expiry and release. The docs now cover these workflows in English
and Chinese. Try an acquisition first, then look up the resource, client, or
deployment instructions you need.

## A map of the site

You don't need to read it cover to cover. Pick from seven sections, with an
API reference and FAQ for quick lookups:

- **[Getting Started](../../getting-started/quickstart.md)** — three short
  pages take you from a running server to your first slot acquired, seeded,
  snapshotted and released.
- **[Concepts](../../concepts/slots-lifecycle.md)** — the model behind the
  API: the slot lifecycle, the instance pool that places slots, specs and
  credentials, snapshots, and who owns what.
- **[Categories](../../categories/postgresql.md)** — one page per resource
  type — PostgreSQL, Elasticsearch, Redis, Hatchet, MinIO, MySQL, RabbitMQ,
  Chrome and Demo — with its spec fields and seed options.
- **[Clients](../../clients/index.md)** — first-class SDKs for Java, Python,
  TypeScript, JavaScript, Go and Rust, plus the plain REST API.
- **[Guides](../../guides/junit-it.md)** — instructions organized by task: JUnit
  integration tests, pytest fixtures, credential groups, seeds and snapshots,
  the web UI, and the Chrome tunnel.
- **[Administration](../../administration/compose-stack.md)** — for
  operators: the compose stack reference, instances and enablement, meta and
  snapshot stores.
- **[Plugin Development](../../plugin-development/anatomy.md)** — how to add
  a resource type through a plugin: the two-jar structure, the driver SPI
  contract, and testing.

## Improving the docs

Found a typo, a missing example, or an explanation that's hard to follow?
Send a pull request. Pages are Markdown under
[`docs-site/` in the kailash repository](https://github.com/billgone/kailash/tree/master/docs-site).
Keep three things in mind before submitting:

- **Keep English and Chinese in sync.** Every English page `page.md` has a
  corresponding Chinese page `page.zh.md`; when you change one, update the
  other in the same pull request.
- **The gate.** `python3 docs.py check` builds the site in strict mode —
  broken links and warnings fail the build — and additionally verifies the
  bilingual pairing and that no forbidden strings appear in pages.
- **Links point at real pages.** Internal links reference pages that exist,
  so renaming or moving a page includes updating the links to it.

Fixes, missing topics and new guides are welcome as pull requests. The site
lives at <https://billgone.github.io/kailash/> — the fastest way in is the
[Quickstart](../../getting-started/quickstart.md).
