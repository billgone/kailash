---
tags: [client]
---

# REST API

For a quick script, debugging, or a language without a client, use HTTP
directly. The six language clients call these same resource-management APIs.
Start with curl authentication, acquisition, and release, then get the running
instance's OpenAPI spec if you want to generate your own client.

## Authentication

Except for login, `/api/*` requests require authentication. Log in once to
obtain a token, then send `Authorization: Bearer <token>` on each request. The
server token lifetime is 12 hours. HTTP Basic is disabled by default.

```bash
TOKEN=$(curl -sS -X POST http://<your-host>:48080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"<user>","password":"<password>"}' | jq -r .token)

curl -sS -H "Authorization: Bearer $TOKEN" http://<your-host>:48080/api/categories
```

Revoke with `POST /api/auth/logout` (same `Authorization` header).

The full model — ROOT/USER/AGENT roles and slot ownership — is in
[Auth & Ownership](../concepts/auth-ownership.md).

Requests with a body must carry a `Content-Length` header. `curl -d` and
`curl --data-binary @file.json` do this; streaming a body (`curl -T -`) sends it
chunked and is rejected with `411`. Request bodies are capped at 69 MiB (`413`
above that).

## Start with acquire and release { #the-two-calls-every-workflow-needs }

**Acquire** — `POST /api/slots`. A `redis` slot with the required base fields
(`callerApp`, `callerRun`, `timeoutSeconds` — required on every category):

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X POST http://<your-host>:48080/api/slots \
  -H 'Content-Type: application/json' \
  -d '{"spec":{"category":"redis","callerApp":"my-app","callerRun":"run-1","timeoutSeconds":600}}'
```

Response `200` (values abbreviated):

```json
{
  "slotId": "slot-V1StGXR8-Z5jdHi6B-myT",
  "category": "redis",
  "resourceName": "3",
  "connection": {
    "category": "redis", "scheme": "redis",
    "host": "<your-host>", "port": 46379, "db": 3, "channelPrefix": "kg_a1b2c3d4"
  },
  "urls": {
    "redis": "redis://<your-host>:46379/3",
    "redisAuth": "redis://slot-slot-V1StGXR8-Z5jdHi6B-myT:<password>@<your-host>:46379/3"
  },
  "credentials": { "username": "slot-slot-V1StGXR8-Z5jdHi6B-myT", "password": "..." },
  "status": "ALLOCATED",
  "expiresAt": "2027-01-01T12:10:00Z"
}
```

`slotId`, `resourceName`, and `expiresAt` are always present; `credentials` and
`urls` may be absent depending on the category.

The `spec` object is polymorphic, keyed by `category` — each category's
fields are documented under [Categories](../categories/redis.md), and the
full acquire lifecycle (seed, snapshot, transitional states) in
[Your First Slot](../getting-started/first-slot.md) and
[Slots & Lifecycle](../concepts/slots-lifecycle.md). No seed here, so the slot
lands at `ALLOCATED`. With a `seed` object in `spec`, the engine persists the
real resource details, runs a separate provision, and returns `PROVISIONED`
in the same call.

Next to `spec` the body may carry optional top-level fields — `snapshotId`,
`whenFull`, `clientId` and `idempotencyKey`. The last one makes retries
safe: a 1–128 printable-ASCII string identifying one logical acquisition;
while the slot bound to your key is alive, resending the same key with an
unchanged `spec` returns the existing slot instead of creating a second one
([Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire)).

**Release** — `DELETE /api/slots/{slotId}`, which deprovisions the underlying
resource together with the slot record:

```bash
curl -sS -H "Authorization: Bearer $TOKEN" -X DELETE \
  'http://<your-host>:48080/api/slots/slot-V1StGXR8-Z5jdHi6B-myT'
```

## Getting the OpenAPI spec

Generate against the OpenAPI document from the instance you'll use, so the
client includes that instance's registered plugins:

- `GET /v3/api-docs` — this endpoint requires no credentials, and the
  document covers every category registered on that
  instance — first-party and third-party, enabled and disabled alike:

  ```bash
  curl -sS http://<your-host>:48080/v3/api-docs -o kailash-api.json
  ```

## Generating your own client

The repository's `client-codegen/` directory is a stub Maven project for
exactly this: clone the repository, `cd client-codegen`, and run
openapi-generator against your instance's spec (prerequisites: JDK 17+ and
Maven — the generator plugin is pulled from Maven Central):

```bash
# python (pydantic v2)
mvn org.openapitools:openapi-generator-maven-plugin:7.23.0:generate \
  -Dopenapi.generator.maven.plugin.inputSpec=http://<your-host>:48080/v3/api-docs \
  -Dopenapi.generator.maven.plugin.generatorName=python \
  -Dopenapi.generator.maven.plugin.output=<output-dir> \
  -Dopenapi.generator.maven.plugin.packageName=kailash_client \
  -Dopenapi.generator.maven.plugin.generateApis=true \
  -Dopenapi.generator.maven.plugin.generateSupportingFiles=true \
  -Dopenapi.generator.maven.plugin.generateApiTests=false \
  -Dopenapi.generator.maven.plugin.generateModelTests=false \
  -Dopenapi.generator.maven.plugin.generateApiDocumentation=false \
  -Dopenapi.generator.maven.plugin.generateModelDocumentation=false
```

Swap `generatorName` for your target (`rust`, `go`, `typescript-fetch`,
`javascript`, or any other openapi-generator generator) — the output is
self-contained. Because the spec comes from your instance, the generated
models cover whatever categories that instance has registered, including
third-party plugins.
