---
tags: [client]
---

# Go

Create a client with `NewKailashClient` when calling Kailash from Go tests or
tools, then use the API service you need. The returned `KailashFacade` includes
the typed APIs and models produced by openapi-generator, which remain directly
accessible.

## Installation

```bash
go get github.com/qiangyt/kailash/clients/kailash-client-go
```

The Go client is a nested module under `clients/kailash-client-go`. The
repository publishes plain `vX.Y.Z` release tags; per-module Go tags of the
form `clients/kailash-client-go/vX.Y.Z` are not published, so consume the
module from a cloned checkout — e.g. a `replace` directive pinning a release
tag — and match the checkout to your kailash server version.

## Minimal example

Acquire a `redis` slot, print its connection URL, release in a `defer` (the form that also deprovisions the underlying resource):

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
	client := kailashclient.NewKailashClient("http://<your-host>:48080", "<user>", "<password>")

	request := kailashclient.AcquireRequest{
		Spec: kailashclient.RedisSlotSpecAsSlotSpec(
			kailashclient.NewRedisSlotSpec("my-app", "run-1", 600),
		),
		IdempotencyKey: kailashclient.PtrString("run-1:redis-main"),
	}
	slot, _, err := client.SlotControllerAPI.Acquire(ctx).AcquireRequest(request).Execute()
	if err != nil {
		log.Fatal(err)
	}
	defer func() {
		if _, err := client.SlotControllerAPI.Release(ctx, slot.GetSlotId()).
			Execute(); err != nil {
			log.Print(err)
		}
	}()
	fmt.Println(slot.GetSlotId(), slot.GetUrls()["redis"])
}
```

`SlotSpec` is a oneOf wrapper. Choose a concrete type such as `PgSlotSpec` or
`RedisSlotSpec`, then wrap it with the matching `...AsSlotSpec` helper. When
switching resource types, check the fields on its [category page](../categories/redis.md).

`AcquireRequest` also carries the optional `IdempotencyKey` (a `*string` —
use the `PtrString` helper): while the slot bound to your key is alive,
resending the same key with an unchanged spec returns the existing slot
instead of creating a second one. One key per logical acquisition; semantics
and recipes: [Idempotent acquire](../concepts/slots-lifecycle.md#idempotent-acquire).

## The `KailashFacade`

`NewKailashClient(baseURL, auth...)` returns a `KailashFacade` (the credentials are an optional variadic argument)
that embeds the generated `*APIClient`, so every generated api service is
reachable directly: `client.SlotControllerAPI`,
`client.SnapshotControllerAPI`, `client.CategoryControllerAPI`,
`client.InstanceControllerAPI`, `client.AuthControllerAPI`,
`client.UserControllerAPI`, and more.

## Authentication

Except for login, `/api/*` requests require authentication. Use one of the
following methods:

- `NewKailashClient(baseURL, auth...)` sends HTTP Basic on every
  request.
- `client.Login(ctx, username, password)` exchanges the credentials for a
  Bearer token (12h TTL on the server) and uses it for subsequent requests;
  `client.Logout(ctx)` revokes it and falls back to Basic (or clears the
  header if no Basic credentials were given).

The full model — ROOT/USER/AGENT roles and slot ownership — is in
[Auth & Ownership](../concepts/auth-ownership.md).

## Errors and timeouts

Generated api calls return `(result, *http.Response, error)`. Normalize the
error to the `Status` / `Message` / `MessageKey` triple:

```go
slot, resp, err := client.SlotControllerAPI.Acquire(ctx).AcquireRequest(request).Execute()
if err != nil {
	if apiErr := kailashclient.AsApiError(resp, err); apiErr != nil {
		log.Fatalf("kailash: HTTP %d: %s (%s)", apiErr.Status, apiErr.Message, apiErr.MessageKey)
	}
	log.Fatal(err)
}
```

Bound call duration with a `context.Context` deadline or configure
`kailashclient.NewConfiguration().HTTPClient`. The client itself sets no timeout
and does not retry automatically.
