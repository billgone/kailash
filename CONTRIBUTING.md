# Contributing to Kailash

Thanks for your interest in improving Kailash! This document explains how to get a
development environment running, what the repository layout is, and what we expect from
a pull request.

## Reporting issues

- Bug reports and feature requests go through
  [GitHub Issues](https://github.com/billgone/kailash/issues). Please use the provided
  templates and include reproduction steps.
- For security vulnerabilities, do **not** open a public issue — follow
  [SECURITY.md](SECURITY.md).

## Building from source

Prerequisites:

- JDK 25 — the bundled Maven wrapper (`./mvnw`) provides Maven itself; a local Maven
  3.9+ (`mvn`/`mvnd`) works as well
- Node 22 + pnpm 11 (`corepack enable`) — needed to build the management UI and the
  TypeScript/JavaScript clients
- Go 1.24+ and a Rust toolchain — needed for the Go and Rust client modules

```bash
git clone https://github.com/billgone/kailash.git
cd kailash
./mvnw install
```

The project is a single multi-module Maven reactor; Maven resolves the module build
order. Every commit must keep `./mvnw install` green — continuous integration runs
exactly this build plus the checks below.

## What CI checks

- `./mvnw install` compiles and packages every module (engine, relay, plugins, web UI,
  java client) and verifies license headers (`license:check`).
- The Python client is installed into a fresh virtual environment and imported, so
  packaging regressions (missing runtime dependencies) are caught early.
- The TypeScript client is type-checked, built, and unit-tested with vitest.
- The JavaScript, Go, and Rust clients are syntax-checked / compiled, vetted, and tested.

## Repository layout

See the module table in the [README](README.md). The two most useful entry points:

- `kailash-app/` — the always-on service (engine core, plugin discovery, OpenAPI export)
- `plugins/kailash-plugin-demo/` — the minimal, zero-dependency reference plugin

## Adding a resource category (plugin)

New resource types are added as plugins — a pair of jars (a `sdk` contract module and a
`driver` runtime module) — with zero changes to the core. The
[plugin development guide](docs-site/plugin-development/spi-contract.md) walks through
the full contract, and `plugins/kailash-plugin-demo` is the template to copy.

## Source style

- Files carry the SPDX license header (`Copyright (c) 2026 Yiting Qiang` + an
  `SPDX-License-Identifier` line): server-side sources use `BUSL-1.1`, while the six
  language clients (`kailash-client-{java,python,typescript,javascript,rust,go}`) use
  `MIT`; `mvn license:check` enforces it.
- Java follows the existing formatting in each module; keep diff noise low.
- Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/)
  (`feat:`, `fix:`, `refactor:`, `docs:`, `chore:` …), which is what the changelog is
  built from.

## Pull requests

1. Fork the repository and create a topic branch.
2. Keep the change focused; add or adjust documentation when behavior changes.
3. Make sure `mvn install` passes locally.
4. Open the pull request using the provided template and link the issue it addresses.

## License

By contributing, you agree that your contributions are licensed under the
[Business Source License 1.1](LICENSE) for server-side code, and under the MIT
License for the six language clients
(`kailash-client-{java,python,typescript,javascript,rust,go}`).

In addition, all contributions are subject to the [Contributor License Agreement](CLA.md)
(贡献者许可协议，工程草案): you retain copyright, grant the Maintainer the right to
sublicense your contributions (including commercial dual licensing), grant a patent
license, and the Maintainer commits to releasing contributions under the Repository's
existing open-source/source-available license. By submitting a pull request you agree
to the CLA.
