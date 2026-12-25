> [!WARNING]
> **Not ready for public release.** This repository is currently public only to facilitate ongoing engineering work (CI, publishing infrastructure). The project has not been officially released — everything here is subject to change and should not be treated as a published version.

English | [简体中文](README.zh.md)

# Kailash

Kailash is a self-hosted test resource manager. It hands out
isolated slices of running services — a PostgreSQL schema, an Elasticsearch
index, a Redis database, a MinIO bucket, a MySQL database, a RabbitMQ vhost, a
Chrome browser context — to tests and coding agents on demand, and reclaims
them at expiry.

[![CI](https://github.com/billgone/kailash/actions/workflows/ci.yml/badge.svg)](https://github.com/billgone/kailash/actions/workflows/ci.yml)
[![Docs](https://github.com/billgone/kailash/actions/workflows/docs.yml/badge.svg)](https://billgone.github.io/kailash/)

> **[In the AI era, testing becomes the bottleneck](https://billgone.github.io/kailash/blog/2026/12/14/why-kailash/)** — the full analysis behind Kailash.

## Why Kailash?

AI coding agents work the same repository in parallel, each in its own
checkout — but the suites all point at one shared database and index, so they
interfere: one agent's cleanup deletes data another just created, and each
suite passes alone and fails together. Either testing serializes, or it moves
to CI and feedback arrives late. Testing becomes the bottleneck.

Kailash keeps the services running and hands out the data instead: each test
run gets an isolated slice on a shared instance — a PostgreSQL schema with
its own role, a MySQL database with its own user, an Elasticsearch index, a
Redis database, a MinIO bucket, a RabbitMQ vhost, a Hatchet tenant, a Chrome
context — with a random name, dedicated credentials, and ready-made
connection strings. Anything not released is reclaimed at expiry.

It is self-hosted (three reference Compose stacks under `deploy/`), speaks
through six generated clients plus the REST API, and reaches agents through a
built-in MCP server and official skill. Every resource type is a plugin — a
new category is a new plugin module, zero changes to the engine core.

**AI raised the parallelism of writing code. Kailash takes care of the
parallelism of running tests.**

## Quick start

```bash
git clone https://github.com/billgone/kailash.git
cd kailash/deploy/full
cp .env.example .env
python3 init.py
docker compose --env-file .env --env-file .env.local pull
python3 check.py
python3 up.py
python3 check.py --smoke-slot
```

`init.py` generates credentials and writes them to `.env.local`; the final
`check.py --smoke-slot` acquires, uses, and releases a real slot. The full
walkthrough — first slot, seeds, snapshots — is the
[Quickstart](https://billgone.github.io/kailash/getting-started/quickstart/)
on the documentation site.

## Documentation

Documentation lives at [billgone.github.io/kailash](https://billgone.github.io/kailash/).
Start with the [Quickstart](https://billgone.github.io/kailash/getting-started/quickstart/).

## License

Kailash itself is source-available under the Business Source License 1.1:

- Internal use is always permitted: individuals and organizations may
  download, modify, and deploy Kailash, including in production (affiliates
  under common control included).
- Offering Kailash — original or modified — to third parties on a hosted,
  managed, or embedded basis requires a commercial agreement.
- Each version automatically converts to MPL-2.0 four years after its
  publication.

Full terms and contact for commercial licensing: [LICENSE](LICENSE). The six
generated language clients (`clients/kailash-client-{java,python,typescript,javascript,rust,go}`)
are MIT-licensed; each carries its own `LICENSE` file.
