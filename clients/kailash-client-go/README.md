# kailash-client-go

Go client for [kailash](https://github.com/qiangyt/kailash) — a test-resource
control plane that hands out isolated, short-lived infrastructure resources
(PostgreSQL schemas, Elasticsearch indices, Redis databases, MinIO buckets,
Hatchet tenants, MySQL databases, RabbitMQ vhosts, Chrome contexts) as *slots*
acquired from a pool of registered instances.

The module contains a fully generated API layer (openapi-generator `go`
generator: typed api services + models) plus a thin hand-written facade,
`NewKailashClient` / `KailashFacade`, which is the recommended entry point.

## Installation

```bash
go get github.com/qiangyt/kailash/clients/kailash-client-go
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

	kailashclient "github.com/qiangyt/kailash/clients/kailash-client-go"
)

func main() {
	ctx := context.Background()
	client := kailashclient.NewKailashClient("http://localhost:18080", "user", "password")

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

`SlotSpec` is a oneOf wrapper — wrap a concrete spec with the `...AsSlotSpec`
helpers (`DemoSlotSpecAsSlotSpec`, `PgSlotSpecAsSlotSpec`,
`RedisSlotSpecAsSlotSpec`, ...).

## Authentication

kailash requires authentication on all `/api/*` endpoints (Basic or Bearer):

- `NewKailashClient(baseURL, username, password)` sends HTTP Basic on every
  request.
- `client.Login(ctx, username, password)` exchanges the credentials for a
  Bearer token (TTL 12h on the server) and uses it for subsequent requests;
  `client.Logout(ctx)` revokes it and falls back to Basic (or clears the
  header if no Basic credentials were given).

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

## Timeouts and retries

The client does not impose its own timeouts or automatic retries — pass a
`context.Context` with a deadline or set the HTTP client on the facade's
shared configuration, e.g.
`client.GetConfig().HTTPClient = &http.Client{Timeout: 30 * time.Second}`
(constructing a `Configuration` yourself only feeds `NewAPIClient`, bypassing
the facade's Basic auth and Login/Logout helpers). See the
[main README](https://github.com/qiangyt/kailash) for the full auth model,
error contract, and plugin/category documentation.

## Other clients

The same API is available as
[Java](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-java),
[Python](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-python),
[TypeScript](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-typescript),
[JavaScript](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-javascript),
and [Rust](https://github.com/qiangyt/kailash/tree/main/clients/kailash-client-rust)
clients.
