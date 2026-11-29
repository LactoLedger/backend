# Runbook: Transport security (HTTPS/TLS, headers, CORS)

For whoever deploys and runs the backend on the Azure VM. It covers REQ-FUNC-PDPA.5, REQ-NF-SEC-3.2 and REQ-NF-SEC-3.5 (ADR-0015
D8, D22 to D24). It states only what the code and the existing documents say. Where something is not decided, it says so.

Hosting (infra repo ADR-001, ADR-002): one Azure Linux VM running Docker Compose, with Caddy as the reverse proxy and MySQL 8.4
self-hosted in a container on the internal Docker network.

**None of the Caddy, certificate and database steps below has been verified: no host exists yet.** They are what must be true
on a deployed host. The application's own part is tested (section 2). Until a host is verified, REQ-FUNC-PDPA.5 and
REQ-NF-SEC-3.2 stay In Progress (D24).

## 1. Who does what

| Concern | Done by | Where |
| ------- | ------- | ----- |
| Redirect port 80 to 443 | Caddy (automatic HTTPS) | Infrastructure repo |
| TLS 1.2 or later only, certificate, renewal | Caddy (automatic HTTPS, public ACME CA) | Infrastructure repo |
| The application reachable only through Caddy | Docker network; the backend port is not published to the host | Infrastructure repo |
| `Strict-Transport-Security` | **The application** (never Caddy) | `SecurityConfig` |
| `X-Content-Type-Options`, `X-Frame-Options`, `Cache-Control`, `Referrer-Policy`, `Content-Security-Policy` | The application | `SecurityConfig` |
| CORS (which browser origins may call the API) | The application | `CORS_ORIGIN` |
| Database connection | The application's JDBC URL; MySQL on the internal Docker network | `DB_URL` |

## 2. What the application guarantees (tested)

Test class `CorsAndSecurityHeadersTest` and `SecurityConfigStartupTest`.

- Every response, including 401, 403, 405 and a rejected CORS request, carries:
  - `Strict-Transport-Security: max-age=<HSTS_MAX_AGE_SECONDS>`: no `includeSubDomains`, no `preload`;
  - `X-Content-Type-Options: nosniff`;
  - `X-Frame-Options: DENY`;
  - `Cache-Control` containing `no-store` (Spring Security's default, so no Farmer data is cached by a browser or proxy);
  - `Referrer-Policy: no-referrer`;
  - `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'` (a JSON API serves no page, so nothing may load).
- **HSTS is emitted by the application on every response**, not only on requests it sees as HTTPS. Behind Caddy the application sees
  plain HTTP. The application does NOT trust `X-Forwarded-*` headers (`server.forward-headers-strategy` is not set, and a test
  checks that): a caller cannot change what the application believes about the connection. A browser ignores HSTS received over
  plain HTTP, so the header is harmless on a developer machine.
- **Caddy must NOT add `Strict-Transport-Security`** (no `header Strict-Transport-Security ...` in the Caddyfile). Two headers
  would be sent. If the owner later prefers Caddy to emit it, remove it from `SecurityConfig` in the same change, never run both.
- `HSTS_MAX_AGE_SECONDS` is optional, default 2592000 (30 days). Trade-off: a browser that has seen the header refuses plain HTTP
  to that host for that long, so if HTTPS breaks (an expired certificate) those users are locked out until it is fixed or the
  time passes. Start with the default; raise it (31536000 is the usual next step) only after the host has been stable for some
  weeks. `0` makes browsers forget the host. A negative value stops startup. `includeSubDomains` is off because the host name
  is not known and the setting would bind every subdomain; `preload` is off because a preload list entry is very hard to undo.
- A request from an Origin not listed in `CORS_ORIGIN` is answered **403** before any controller or service runs, on protected
  routes, on login and on a preflight, with no `Access-Control-Allow-Origin`. The 403 body is Spring's own plain text
  `Invalid CORS request`, NOT the standard JSON envelope; the SRS asks only for the 403 and no handler was added (D22). Several
  origins are listed comma-separated. An empty list or `*` stops startup. A request with no `Origin` header (curl, a server) is
  not affected by CORS.
- The application does not terminate TLS and has no setting for it.

## 3. What Caddy and the VM must do (not verified)

1. **Redirect 80 to 443.** Caddy's automatic HTTPS redirects HTTP (default port 80) to HTTPS (default port 443) for the site
   addresses it manages (Caddy documentation, "Automatic HTTPS"). Ports 80 and 443 must be open to the internet, because the HTTP
   challenge needs port 80. Check the status code of the redirect on the real host (section 5).
2. **TLS 1.2 or later only.** Caddy's default minimum is TLS 1.2 and its default maximum is TLS 1.3 (documentation of the `tls`
   directive). Do not set `protocols` lower. Caddy may change its defaults in new releases, so re-check after an upgrade.
3. **Certificate with automatic renewal.** Caddy obtains and renews certificates from a public ACME CA such as Let's Encrypt or
   ZeroSSL. The certificate storage must survive a container rebuild (a persistent volume for Caddy's data), or Caddy asks for
   new certificates on every start. The domain name is not decided.
4. **The application only through Caddy.** The backend container does not publish its port to the host (no `ports:` entry for
   it in Docker Compose). Caddy reaches it by service name on the internal Docker network. The VM's network security rules should
   allow only 80 and 443 from the internet (plus SSH from the owner's address). Caddy's `reverse_proxy` sets `X-Forwarded-For` and
   `X-Forwarded-Proto` towards the application; the application ignores them.
5. **Do not let Caddy add or override the headers listed in section 2.** `reverse_proxy` passes the upstream response headers
   through unless the Caddyfile changes them with `header_down` or a `header` directive. Do not write either for these headers.
   Verify with section 5.
6. **Request size.** Caddy sets no request body limit unless the Caddyfile uses `request_body { max_size ... }`. If it does, the
   value must be at least `PROOF_MAX_BYTES` plus 64 KiB, or Proof of Payment uploads fail before reaching the application
   (5242880 bytes by default; see `proof-storage.md`).

## 4. Database traffic (not verified)

- MySQL runs in a container on the internal Docker network, not published to the host. Database traffic stays on that network.
  This is a decision to be recorded in infra ADR-005; until then it is an intention.
- **`sslMode` must not be set to `DISABLED`** on `DB_URL`. Connector/J reads the mode from `sslMode` on the JDBC URL (MySQL
  Connector/J documentation, "Security" properties). Values: `DISABLED`, `PREFERRED` (the default), `REQUIRED`, `VERIFY_CA`,
  `VERIFY_IDENTITY`. Leave the default or choose `REQUIRED` or stronger; do not weaken it to make a connection work.
- Whether the MySQL 8.4 container offers TLS on the Docker network, and with which certificate, is not known here. If it uses a
  self-signed certificate, `VERIFY_CA` or `VERIFY_IDENTITY` needs that CA in a trust store (`trustCertificateKeyStoreUrl`,
  `trustCertificateKeyStoreType`, `trustCertificateKeyStorePassword`). The password must come from the environment, never from
  the repository.
- Local development and the tests use a local container without TLS; do not copy those URLs to the VM.

## 5. Verification (after a host exists)

Replace `<host>` with the real host name. Do not paste real tokens into shared places.

```bash
curl -sI http://<host>/api/v1/health
```

Expect a redirect (`301`, `302`, `307` or `308`: note which one Caddy sends) with a `Location` starting `https://`, and no body
from the application.

```bash
curl -sI https://<host>/api/v1/health
```

Expect `200` and, exactly once each, the headers of section 2 with `Strict-Transport-Security: max-age=<your value>`. Two
`Strict-Transport-Security` lines mean Caddy adds it too: remove the Caddy one.

```bash
openssl s_client -connect <host>:443 -servername <host> -tls1_1 </dev/null
```

Expect the handshake to fail (TLS 1.1 refused). Repeat with `-tls1_2` and `-tls1_3`: both should connect, showing the
certificate chain and `Verify return code: 0 (ok)`.

```bash
curl -s -o /dev/null -w "%{http_code}\n" -H "Origin: https://evil.example.test" https://<host>/api/v1/health
```

Expect `403`. With an Origin that IS in `CORS_ORIGIN`, expect `200` and a matching `Access-Control-Allow-Origin`.

Also check from another machine that `http://<vm-ip>:8080` (or the configured `SERVER_PORT`) does NOT answer, and that Caddy
renews its certificate (read its log after the first renewal window). For the database, check the connection's cipher from a MySQL
client with `SHOW SESSION STATUS LIKE 'Ssl_cipher';` (a non-empty value means the session is encrypted).

## 6. Rollback

- Headers: set `HSTS_MAX_AGE_SECONDS=0` and restart; browsers drop the HSTS entry the next time they see the header (a browser
  only learns this over HTTPS, so keep HTTPS working while it expires). Other headers have no setting; revert the code change.
- Caddy: restore the previous Caddyfile and reload. Do not remove the 80-to-443 redirect without telling the owner: plain HTTP
  would carry Farmer data.
- Database: revert the JDBC URL to its previous value and restart. Do not set `sslMode=DISABLED` on a real host.

## 7. Cost

No cost change in the application. Caddy is free, and so are certificates from a public ACME CA. The VM runs on Azure for Students
credits (infra repo ADR-001); whether these steps change that cost is not known here and is not claimed.

## 8. Encryption below the application (NOT verified)

The application encrypts the Farmer PII, the bank account details and the Proof of Payment files itself (ADR-0015 D1, D19, D25). It
does NOT encrypt the Ledger entries, Milk Intake Records and Disbursement amounts, because the Ledger rules need them in SQL
(ADR-0015 D26). **Under the current hosting the infrastructure layer provides no encryption at rest and no automated backups
(infra repo ADR-002).** The database volume, the proof volume and any backup the owner takes by hand are therefore readable by
anyone with access to the VM disk or to a copy of it. The application-level encryption is the only protection for the PII, bank and
proof data; the Ledger amounts and ids are in plaintext.

What the project owner must check or decide before the pilot go-live:

1. Is the VM's disk encrypted by the cloud platform by default, and with whose key? The documentation of the chosen VM and disk
   type must be read; nothing here states it.
2. Where do manual backups (database dumps, the proof directory, the keys) live, who can read them, and how long are they kept?
   A readable dump without the keys is still the Ledger in plaintext.
3. Is the connection to the database encrypted (section 4)?

How to record the answer: write the date, the source consulted (the provider's documentation page or support answer, quoted or
linked) and the answer to each question above in the owner's key record (the same record as `docs/runbooks/pii-keys.md` section 4),
and update TBD-37 in SRS Appendix G. An answer of "not stated in the documentation" is a valid answer and counts as "not verified".

If any answer is no or unknown: REQ-FUNC-PDPA.4 and REQ-NF-SEC-3.1 are not met for the unencrypted financial columns. The owner
must decide, in writing, between another setup, an extra layer, or a documented exception. Nothing in the code can fix this.

This runbook gives no provider-specific steps or settings, because none are sourced in this repository.

## 9. Not covered

- No host exists, so nothing in sections 3 to 5 is verified. REQ-FUNC-PDPA.5 and REQ-NF-SEC-3.2 stay In Progress (D24).
- No rate limit (TBD-19), no web application firewall, no HSTS preload.
- The 403 for an unlisted Origin is not the JSON envelope (D22).
- The encryption of the database storage and backups is not verified (section 8, ADR-0015 D26).
