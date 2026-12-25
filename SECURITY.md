# Security Policy

Kailash is a test-resource control plane: it hands out short-lived, isolated slots
(databases, search indices, queues, browsers) to test runners. It is designed to run on
a developer machine or an intranet test environment and serves test resources only —
it does not host production data.

## Supported versions

| Version | Supported |
|---|---|
| 0.5.x | yes (first public release line) |
| < 0.5.0 | no (internal pre-release iterations) |

## Reporting a vulnerability

Please do **not** report security vulnerabilities through public GitHub issues.

- Preferred: open a private vulnerability report via
  [GitHub Security Advisories](https://github.com/billgone/kailash/security/advisories).
- Alternatively, email **qiangyt@wxcount.com** (please use a descriptive subject such as
  "Kailash security report").

Include as much of the following as you can: affected version/commit, reproduction
steps or PoC, impact assessment, and any suggested fix. You will get an initial
response within a few days; we will keep you informed as the fix progresses and credit
you in the release notes unless you prefer to stay anonymous.

## Authentication model (what is enforced)

- Every `/api/*` endpoint requires authentication: a Bearer token from
  `POST /api/auth/login` (opaque random token, default TTL 12 hours, revocable via
  logout; password change revokes all sessions). HTTP Basic is disabled by default
  and is available only as an explicitly enabled verification channel.
  `/actuator/health` and `/v3/api-docs` remain anonymous. `/actuator/metrics` and
  `/actuator/prometheus` require ROOT; USER and AGENT credentials receive 403.
- With the Bearer identity cache enabled (the default), revocations made directly in the
  database (bypassing the API) take effect only after the cached entry expires (up to the
  token TTL, 12 hours by default); logout, password change, and account deletion via the
  API take effect when their transaction commits.
- Passwords are stored with BCrypt and validated against a minimum-length policy plus a
  common-password blacklist. Tokens and passwords never appear in logs.
- Meta-database secrets (slot passwords/tokens, slot specs, operation payloads/results
  and credential-group passwords) are encrypted with AES-256-GCM. Usernames remain
  readable. `KAILASH_META_ENCRYPTION_KEY` is required, must be Base64-encoded 32 bytes,
  has no default, and must be the same for the app and Flyway. Missing/invalid keys,
  corrupt ciphertext and unknown versions fail closed; there is no plaintext fallback.
- Login failures are rate-limited (temporary lockout) and audited.
- Slots and snapshots are ownership-isolated: regular users only see their own slots;
  user administration, category enable/disable, and instance registration are
  ROOT-only.
- The chrome relay validates slot ownership and target binding on every WebSocket
  handshake. All responses carry `Referrer-Policy: no-referrer`,
  `Permissions-Policy: camera=(), microphone=(), geolocation=()`, and
  `Strict-Transport-Security: max-age=31536000`. HSTS is enforced by browsers
  only for HTTPS connections, so it depends on TLS termination in front of
  kailash. The Content Security Policy includes `object-src 'none'`,
  `base-uri 'self'`, and `frame-ancestors 'none'`; external authentication mode
  additionally allows only the configured IAM web origin in `connect-src`.
  `/api/*` and `/actuator/*` responses carry `Cache-Control: no-store`; static
  SPA resources keep their normal caching behavior.

## Known trade-offs in the current release

These are deliberate, documented convenience trade-offs for the current
test-infrastructure threat model. We are explicit about them so deployers can decide
whether the product fits their environment.

1. **`?token=` query parameter on the CDP WebSocket endpoint.** Stock Chrome DevTools
   clients cannot send custom headers on the WebSocket upgrade, so the relay also
   accepts the Bearer token as a `token` query parameter (an explicit header always
   wins). This is the same convention used by comparable products. Consequence: the
   token can surface in access logs or browser history of anything that terminates the
   connection. Mitigations: the management UI never places the token in the address
   bar, tokens expire (12 h) and are revocable, and the deployment story assumes a
   trusted intranet.
2. **The management UI stores the Bearer token in `localStorage`.** This keeps the SPA
   simple (no server-side session affinity), but means a successful XSS could exfiltrate
   the token. The UI renders slot data, server error messages, and URL query values as
   text; its only former raw HTML use (the bundled brand SVG) now loads as a same-origin
   image. Regression tests cover hostile slot names, error messages, and URLs, and the
   frontend dependency audit fails on known vulnerabilities. The Maven test phase and
   the daily UT web task run both the full and production dependency audits before
   lint and unit tests, so an audit failure fails the build. These measures reduce XSS
   exposure but do not cure it: any script execution in the management origin can still
   read the token. A move to HttpOnly cookies is on the roadmap if Kailash grows a more
   public deployment story.
3. **HTTP only — no built-in TLS.** Traffic between runners and Kailash is
   plaintext unless you terminate TLS in front of the service. A Bearer token is
   equivalent to a session credential: anyone who obtains it can act as that user
   until it expires or is revoked. Bearer tokens therefore need the same transport
   protection as passwords. Put a reverse proxy in front of it when that matters
   for your network.
4. **HTTP Basic is disabled by default.** `KAILASH_AUTH_BASIC_ENABLED=true` turns
   the channel back on; it exists to verify the Basic channel itself (the
   `basic-auth-it` IT profile, the e2e stack's overridable key) and is not meant for
   production deployments.
5. **The bundled e2e stack uses shared weak credentials.** The git-tracked
   `e2e/stack/.env.local` contains team-shared passwords only for the isolated local
   test stack. They are not production credentials and must never be reused for a
   shared or real deployment. Real deployments manage their own credentials
   independently and do not use the `e2e/stack/` directory for secret management.
   Note that the git history predates this split and contains earlier credential
   values; history rewriting is being evaluated ahead of the public release.

## Deployment guidance

- Run Kailash on a trusted network. Do not expose it unfiltered to the public internet.
- Give it its own credentials on the infrastructure instances you register; slot
  credentials are derived with the minimum grants the driver supports.
- Generate the meta encryption key with `openssl rand -base64 32`, store it in a
  deployment secret manager, and inject the same value into the app and Flyway.
  The git-tracked e2e key is public and test-only; never reuse it for a shared or
  real deployment.
- Before upgrading an existing meta database, stop writers and back up both the
  meta database and agent snapshot payloads. Start the new image with the key
  already present so Flyway can run V027 before the app accepts traffic. V027
  encrypts legacy plaintext in 500-row batches and fails on a missing key,
  authentication failure or residual plaintext. Verify health and a full
  acquire/use/release cycle before reopening writers.
- Do not rotate the meta key by changing only the environment variable. Existing
  `v1` rows require the old key to decrypt and the new key to re-encrypt; perform
  rotation in a maintenance window with a verified backup/restore path.
- Keep `kailash.cdp-relay.max-connections-per-slot` at a value that matches the
  expected fan-out per chrome slot (default **4**, minimum **1**). The relay
  rejects a full slot's WebSocket handshake with 429 and releases capacity on
  close or upstream setup failure. Invalid upgrade requests are rejected before
  reservation (405 for non-`GET`, 400 for an `Upgrade` value other than a single
  `websocket` value, a `Connection` value other than exactly `Upgrade` or
  `upgrade`, or an invalid `Sec-WebSocket-Key`, 426 for missing/unsupported
  `Sec-WebSocket-Version`).
- Aggregate and retain the audit log (`/api/audit/events`) if you need an
  accountability trail across teams.
- Configure Prometheus scrapes of `/actuator/prometheus` with a ROOT Bearer
  token. Do not use a regular USER or AGENT token for collection; those roles
  are intentionally rejected with 403.

## Security update policy

Security fixes are released as patch versions and announced in the release notes of
this repository.
