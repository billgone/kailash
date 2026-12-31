---
tags: [client]
---

# Go

Create a client with `NewKailashClientBuilder(baseURL, credentials)` and
`Build(ctx)` when calling Kailash from Go tests or tools, then use the API
service you need. `Build(ctx)` returns a `*KailashClient`, which embeds the
generated `*APIClient`; the typed APIs and models remain directly accessible.

## Installation

```bash
go get github.com/billgone/kailash/clients/kailash-client-go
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

	kailashclient "github.com/billgone/kailash/clients/kailash-client-go"
)

func main() {
	ctx := context.Background()
	b := kailashclient.NewKailashClientBuilder(
		"http://<your-host>:48080",
		kailashclient.Password("<user>", "<password>"),
	)
	client, err := b.Build(ctx)
	if err != nil {
		log.Fatal(err)
	}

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

## `KailashSlot`

`AcquireSlot(ctx, client, request)` returns the acquired slot and its
`Release(ctx)` method. Read the embedded DTO's `SlotId` and `ResourceName`, or
use `Slot` for the original generated DTO:

```go
package main

import (
	"context"
	"log"

	kailashclient "github.com/billgone/kailash/clients/kailash-client-go"
)

func main() {
	ctx := context.Background()
	client, err := kailashclient.NewKailashClientBuilder(
		"http://<your-host>:48080",
		kailashclient.Password("<user>", "<password>"),
	).Build(ctx)
	if err != nil {
		log.Fatal(err)
	}

	request := kailashclient.AcquireRequest{
		Spec: kailashclient.RedisSlotSpecAsSlotSpec(
			kailashclient.NewRedisSlotSpec("my-app", "run-1", 600),
		),
		IdempotencyKey: kailashclient.PtrString("run-1:redis-main"),
	}
	resource, err := kailashclient.AcquireSlot(ctx, client, request)
	if err != nil {
		log.Fatal(err)
	}
	defer func() {
		if err := resource.Release(ctx); err != nil {
			log.Print(err)
		}
	}()
	log.Println(resource.SlotId, resource.ResourceName)
}
```

| State when `Release(ctx)` is called | Result |
| --- | --- |
| `ACTIVE` | Atomically change to `RELEASING`, then call the server. Success changes the state to `RELEASED`; failure changes it back to `ACTIVE` and returns the original error. |
| `RELEASING` | Immediately return `ErrSlotReleasing`, without sending a request. |
| `RELEASED` | Immediately return `ErrSlotReleased`, without sending a request. |

Use `errors.Is(err, ErrSlotReleasing)` or `errors.Is(err, ErrSlotReleased)` to
identify these local sentinel errors. `ACTIVE` only means the client permits
another request; it does not guarantee the server still has the slot. The
client neither reconciles automatically nor treats `404` as success.
`fmt.Println(resource)` uses the redacted debug output: passwords and
credentialed `Auth` URLs show `[REDACTED]`, while the original DTO is unchanged.

Close every connection using the slot before calling `Release(ctx)`;
`Credentials` and `Urls` may be nil, so check the fields your category needs.

## The `KailashClient` facade

`NewKailashClientBuilder(baseURL, credentials)` creates a builder without
sending requests. `Build(ctx)` returns a `*KailashClient` that embeds the
generated `*APIClient`, so every generated api service is reachable directly:
`client.SlotControllerAPI`, `client.SnapshotControllerAPI`,
`client.CategoryControllerAPI`, `client.InstanceControllerAPI`,
`client.AuthControllerAPI`, `client.UserControllerAPI`, and more.

## Authentication

Except for login, `/api/*` requests require authentication. Construct the
client with `NewKailashClientBuilder(baseURL, credentials).Build(ctx)`:

- `Password(username, password)` logs in once during `Build(ctx)`; every later
  request carries the returned `Bearer` token. The server token lifetime is
  12 hours.
- `Token(token)` skips login and sends the supplied token.
- `NoCredentials()` skips login and sends no authentication header.

Configure options such as `.Timeout(d)` or `.HTTPClient(hc)` between
`NewKailashClientBuilder(...)` and `Build(ctx)`. After `client.Logout(ctx)`
revokes the token, the client sends no authentication header; call
`client.Login(ctx, username, password)` to authenticate again. A `401`
response does not trigger an automatic login. The context passed to `Build`
is used only for the login request; later API calls use their own context.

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
`.Timeout(d)` before `Build(ctx)`. For a custom transport, use
`.HTTPClient(hc)`; `Build` copies it and leaves the copy's `Timeout` untouched
unless you also call `Timeout(d)`. Without `HTTPClient` or `Timeout` the client
sets no timeout; either way it does not retry automatically.
