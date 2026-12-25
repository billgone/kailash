# Kailash

**AI agents are already coding in parallel. Tests shouldn't still fight over one middleware stack.**

AI coding has pushed development parallelism to a new order of magnitude; test
environments haven't kept up. Kailash allocates separate schemas, indexes,
buckets, browser contexts, and other test resources on running services: test
code and AI agents acquire and release them through the API and MCP—no stack
per task, no manual provisioning; unreleased resources expire and are reclaimed.

!!! abstract "Code is parallel now. Tests aren't."
    With several agents and tasks running at once, tests still share one
    database and one index: each suite passes alone, together they fail
    intermittently; integration tests queue serially, and full verification
    slips to the end of CI. Among the teams Currents worked with,
    shared-database runs failed 15–30% of the time — test environments don't
    go far enough, and the AI era has blown that up.
    [Agents code in parallel. Why do tests still queue?](blog/posts/why-kailash.md) — the full analysis, and a different solution.

## Worth reading

- [50-plus agents made a Mac the bottleneck](https://thenewstack.io/ai-agents-remote-sandboxes/): Vercel CTO Malte Ubl on concurrent builds, remote sandboxes, and testing changes without pushing first.
- [What breaks when tests share a database](https://currents.dev/posts/what-breaks-when-your-test-suite-grows-from-20-to-500-tests): among teams Currents worked with, shared-database runs failed 15–30% of the time, versus under 2% with isolation.
- [Can CI keep up with coding agents?](https://thenewstack.io/ci-for-coding-agents/): the gap between quick feedback during development and full verification in CI. (Signadot-sponsored article)

## Put it to work

- **Writing tests**: use the [API](api-reference.md) or a [client for your language](clients/index.md). Six language clients cover the resource lifecycle; pass the connection details to the application under test.
- **Working with an AI agent**: connect [MCP](guides/mcp-server.md) and the [official skill](https://github.com/billgone/kailash/blob/master/skills/kailash/SKILL.md) for test-data setup and troubleshooting, without passing credentials back and forth.

## Supported services

[PostgreSQL](categories/postgresql.md) · [Elasticsearch](categories/elasticsearch.md) ·
[Redis](concepts/redis-isolation-tiers.md) · [MySQL](categories/mysql.md) ·
[MinIO](categories/minio.md) · [RabbitMQ](categories/rabbitmq.md) ·
[Hatchet](categories/hatchet.md) · [Chrome](categories/chrome.md)

Need another resource type? [Write a plugin](plugin-development/anatomy.md) to add it.

[Quickstart](getting-started/quickstart.md) · [Deploy shared services](getting-started/deploy-your-own.md)
