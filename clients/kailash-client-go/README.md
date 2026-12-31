# kailash-client-go

Go client for [kailash](https://github.com/billgone/kailash) — a test-resource
control plane that hands out isolated, short-lived infrastructure resources
(PostgreSQL schemas, Elasticsearch indices, Redis databases, MinIO buckets,
Hatchet tenants, MySQL databases, RabbitMQ vhosts, Chrome contexts) as *slots*
acquired from a pool of registered instances.

The module contains a fully generated API layer (openapi-generator `go`
generator: typed api services + models) plus a thin hand-written facade.
Use `NewKailashClientBuilder` to configure a `KailashClient`, then call
`Build(ctx)` to create it.

## Installation

```bash
go get github.com/billgone/kailash/clients/kailash-client-go
```

The repository publishes plain `vX.Y.Z` release tags; per-module Go tags of
the form `clients/kailash-client-go/vX.Y.Z` are not published, so consume the
module from a cloned checkout — e.g. a `replace` directive pinning a release
tag — and match the checkout to your kailash server version.

## Quickstart

Point the client at a running kailash server (`http://localhost:18080` is the
default) and acquire a slot from the zero-dependency in-memory `demo` category
(note: `demo` is disabled by default on a stock deployment — a ROOT user can
enable it via `POST /api/categories/demo/enable`):

```go
package main

import (
	"context"
	"fmt"
	"log"

	kailashclient "github.com/billgone/kailash/clients/kailash-client-go"
)

func main() {
	ctx := context.Background()
	client, err := kailashclient.NewKailashClientBuilder(
		"http://localhost:18080",
		kailashclient.Password("user", "password"),
	).Build(ctx)
	if err != nil {
		log.Fatal(err)
	}

	request := kailashclient.AcquireRequest{
		Spec: kailashclient.DemoSlotSpecAsSlotSpec(
			kailashclient.NewDemoSlotSpec("my-app", "run-1", 600),
		),
	}
	slot, _, err := client.SlotControllerAPI.Acquire(ctx).
		AcquireRequest(request).
		Execute()
	if err != nil {
		log.Fatal(err)
	}
	fmt.Println(slot.GetSlotId(), slot.GetUrls())

	// Release as soon as you are done — the TTL is only a safety net.
	if _, err := client.SlotControllerAPI.Release(ctx, slot.GetSlotId()).Execute(); err != nil {
		log.Fatal(err)
	}
}
```

## `KailashSlot`

`AcquireSlot(ctx, client, request)` returns a `*KailashSlot` embedding the
acquired `Slot` and adding `Release(ctx)`:

```go
slot, err := kailashclient.AcquireSlot(ctx, client, request)
if err != nil {
    log.Fatal(err)
}
fmt.Println(slot.SlotId, slot.ResourceName, slot.ExpiresAt, slot)

defer func() {
    if err := slot.Release(ctx); err != nil {
        log.Printf("release failed (retry the same instance while ACTIVE): %v", err)
    }
}()
```

Close every connection using the slot before calling `Release(ctx)`. The
`Release(ctx)` method has three local states: `ACTIVE` sends the release request and
becomes `RELEASED` on success; on failure it returns to `ACTIVE` and returns
the original error, so the same instance can retry. A call while `RELEASING`
or after `RELEASED` returns `ErrSlotReleasing` or `ErrSlotReleased` (use
`errors.Is`), without sending another request. `ACTIVE` only means the client
allows another request: the server may already have released the slot, and
404/409 are not treated as success. A deferred call cannot retry after the
surrounding function returns; retry at the call site before returning when
cleanup must complete.

`fmt.Println(slot)` and `%#v` use redacted debug output: credential values and
credential-bearing `Auth` URLs appear as `[REDACTED]`, while `slot.Slot`
remains the unchanged response DTO. `Slot.Urls` and `Slot.Credentials` can be
nil; validate the fields your category needs after acquiring, and call
`Release(ctx)` if validation fails. The generated
`client.SlotControllerAPI.Acquire` / `Release` APIs remain available for
one-shot acquire/release without local state tracking.

`SlotSpec` is a oneOf wrapper — wrap a concrete spec with the `...AsSlotSpec`
helpers (`DemoSlotSpecAsSlotSpec`, `PgSlotSpecAsSlotSpec`,
`RedisSlotSpecAsSlotSpec`, ...).

## Authentication

kailash requires authentication on protected `/api/*` endpoints. The Go
client sends Bearer tokens only:

- `Password(username, password)` logs in during `Build(ctx)` and sends the
  returned Bearer token on subsequent requests. A failed login makes
  `Build(ctx)` return an error and no client.
- `Token(token)` uses an existing Bearer token without logging in.
- `NoCredentials()` sends no authentication header, for anonymous endpoints.

`client.Login(ctx, username, password)` remains available to authenticate again
after logout. `client.Logout(ctx)` revokes the current token and clears the
client's `Authorization` header; it does not fall back to Basic or log in again.

## Error handling

Generated api calls return `(result, *http.Response, error)`. Normalize the
error to a structured triple (`Status`, `Message`, `MessageKey`) for
i18n/branching:

```go
slot, resp, err := client.SlotControllerAPI.Acquire(ctx).AcquireRequest(request).Execute()
if err != nil {
	if apiErr := kailashclient.AsApiError(resp, err); apiErr != nil {
		log.Fatalf("kailash: HTTP %d: %s (%s)", apiErr.Status, apiErr.Message, apiErr.MessageKey)
	}
	log.Fatal(err)
}
```

In split deployments, the control-plane ↔ agent channel caps each text message
at 8 MiB (UTF-8). An oversized acquire/provision is rejected with `422
AGENT-1004` (`kailash.agent.message_too_large`); `args` carries `[bytes, limit,
target]`, where `target` names the operation type
(`ACQUIRE`, `PROVISION`, ...) and `bytes` is normally a worst-case shell
estimate (upper bound) for acquire; if the seed alone exceeds the limit, the
early rejection reports the seed's exact serialized size (a lower bound on the
complete message). For provision it is the real size. The request is not sent and the agent connection stays online.
Surface the code/messageKey/args and ask the caller to reduce the seed/spec;
do not retry the unchanged request. An oversized agent response returns `502
AGENT-1005` (`kailash.agent.response_too_large`); the instruction may already
have executed, so check the slot/resource state before retrying.

## Timeouts and retries

The builder imposes no timeout by default and performs no automatic retries.
Set a timeout before building, or pass a `context.Context` with a deadline to
each API call:

```go
client, err := kailashclient.NewKailashClientBuilder(
	"http://localhost:18080",
	kailashclient.Password("user", "password"),
).
	Timeout(30 * time.Second).
	Build(ctx)
```

`HTTPClient(custom)` supplies a custom `*http.Client`, for example to configure
a `Transport`. `Build` copies the supplied client, preserves its transport and
other settings, and does not mutate the caller's instance. The copy keeps its own
`Timeout` unless you call `Timeout(d)` explicitly — without that call the builder
applies no timeout of its own. Constructing a `Configuration` yourself only
feeds `NewAPIClient`, bypassing the builder's login and credential handling.
See the
[main README](https://github.com/billgone/kailash) for the full auth model,
error contract, and plugin/category documentation.

## Other clients

The same API is available as
[Java](https://github.com/billgone/kailash/tree/main/clients/kailash-client-java),
[Python](https://github.com/billgone/kailash/tree/main/clients/kailash-client-python),
[TypeScript](https://github.com/billgone/kailash/tree/main/clients/kailash-client-typescript),
[JavaScript](https://github.com/billgone/kailash/tree/main/clients/kailash-client-javascript),
and [Rust](https://github.com/billgone/kailash/tree/main/clients/kailash-client-rust)
clients.
