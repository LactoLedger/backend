# Runbook: Transport security (HTTPS/TLS, headers, CORS)

For whoever deploys and runs the backend on the Droplet. It covers REQ-FUNC-PDPA.5, REQ-NF-SEC-3.2 and REQ-NF-SEC-3.5 (ADR-0015
D8, D22 to D24). It states only what the code and the existing documents say. Where something is not decided, it says so.

**None of the Nginx, certificate and database-TLS steps below has been verified: no host exists yet.** They are what must be true
on a deployed host. The application's own part is tested (section 2). Until a host is verified, REQ-FUNC-PDPA.5 and
REQ-NF-SEC-3.2 stay In Progress (D24).

## 1. Who does what

| Concern | Done by | Where |
| ------- | ------- | ----- |
| Redirect port 80 to 443 | Nginx | Infrastructure epic |
| TLS 1.2 or later only, certificate, renewal | Nginx and Let's Encrypt | Infrastructure epic |
| The application reachable only through Nginx | Droplet firewall and the application's bind address | Infrastructure epic |
| `Strict-Transport-Security` | **The application** (never Nginx) | `SecurityConfig` |
| `X-Content-Type-Options`, `X-Frame-Options`, `Cache-Control`, `Referrer-Policy`, `Content-Security-Policy` | The application | `SecurityConfig` |
| CORS (which browser origins may call the API) | The application | `CORS_ORIGIN` |
| Database connection over TLS | The application's JDBC URL and Managed MySQL | `DB_URL` |

## 2. What the application guarantees (tested)

Test class `CorsAndSecurityHeadersTest` and `SecurityConfigStartupTest`.

- Every response, including 401, 403, 405 and a rejected CORS request, carries:
  - `Strict-Transport-Security: max-age=<HSTS_MAX_AGE_SECONDS>`: no `includeSubDomains`, no `preload`;
  - `X-Content-Type-Options: nosniff`;
  - `X-Frame-Options: DENY`;
  - `Cache-Control` containing `no-store` (Spring Security's default, so no Farmer data is cached by a browser or proxy);
  - `Referrer-Policy: no-referrer`;
  - `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'` (a JSON API serves no page, so nothing may load).
- **HSTS is emitted by the application on every response**, not only on requests it sees as HTTPS. Behind Nginx the application sees
  plain HTTP. The application does NOT trust `X-Forwarded-*` headers (`server.forward-headers-strategy` is not set, and a test
  checks that): a caller cannot change what the application believes about the connection. A browser ignores HSTS received over
  plain HTTP, so the header is harmless on a developer machine.
- **Nginx must NOT add `Strict-Transport-Security`** (no `add_header Strict-Transport-Security`). Two headers would be sent. If
  the owner later prefers Nginx to emit it, remove it from `SecurityConfig` in the same change, never run both.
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

## 3. What Nginx and the Droplet must do (not verified)

1. **Redirect 80 to 443** for every path (a `301`), so no request is served over plain HTTP.
2. **TLS 1.2 or later only**: `ssl_protocols TLSv1.2 TLSv1.3;`. Choose ciphers from a current recommendation (for example the
   Mozilla "intermediate" profile); no list is fixed here.
3. **Certificate from Let's Encrypt with automatic renewal** (for example `certbot` with its renewal timer). Check that renewal
   works with a dry run after set-up and after each Nginx change. The domain name is not decided.
4. **The application only through Nginx**: start the backend bound to localhost (`server.address=127.0.0.1`, set through the
   environment, for example `SERVER_ADDRESS`; the application's `application.yml` does not set it today, so this is a deployment
   setting to add and test) and close the application port (`SERVER_PORT`, default 8080) in the Droplet firewall. Nginx proxies to
   `127.0.0.1:<port>`. Nginx should pass `Host` and may pass `X-Forwarded-*`; the application ignores them.
5. Do not let Nginx add or strip the headers listed in section 2. Nginx passes the application's response headers through; verify it.
6. Request size: Nginx's `client_max_body_size` must be at least `PROOF_MAX_BYTES` plus 64 KiB, or Proof of Payment uploads fail
   before reaching the application (5242880 bytes by default; see `proof-storage.md`).

## 4. Managed MySQL over TLS (not verified)

- Connector/J reads the mode from `sslMode` on the JDBC URL (MySQL Connector/J documentation, "Security" properties). Values:
  `DISABLED`, `PREFERRED` (the default), `REQUIRED`, `VERIFY_CA`, `VERIFY_IDENTITY`. `PREFERRED` silently falls back to an
  unencrypted connection, so it is NOT enough.
- Minimum: `sslMode=REQUIRED` (encrypted, server certificate not checked). Better: `sslMode=VERIFY_CA` or `VERIFY_IDENTITY`, which
  also check the server certificate against a CA you trust. For that, give the CA certificate of the Managed MySQL service to the JVM
  through a trust store: `trustCertificateKeyStoreUrl`, `trustCertificateKeyStoreType` (`JKS` or `PKCS12`) and
  `trustCertificateKeyStorePassword`. Without `trustCertificateKeyStoreUrl`, the JVM's system trust store is used
  (`fallbackToSystemTrustStore` defaults to `true`).
- Shape of the URL (illustrative; the host and the trust store path are not decided, and the password must come from the
  environment, never from the repository):

```text
DB_URL=jdbc:mysql://<managed-mysql-host>:<port>/<database>?sslMode=VERIFY_IDENTITY&trustCertificateKeyStoreUrl=file:<path-to-truststore>&trustCertificateKeyStoreType=PKCS12
```

- Whether the Managed MySQL service of the chosen provider requires TLS, which CA it uses, and which `sslMode` it accepts are
  to be read from that provider's documentation when the database is created. They are not known here. Local development and
  the tests use a local container without TLS; do not copy those URLs to the Droplet.

## 5. Verification (after a host exists)

Replace `<host>` with the real host name. Do not paste real tokens into shared places.

```bash
curl -sI http://<host>/api/v1/health
```

Expect `301` (or `308`) with a `Location` starting `https://`, and no body from the application.

```bash
curl -sI https://<host>/api/v1/health
```

Expect `200` and, exactly once each, the headers of section 2 with `Strict-Transport-Security: max-age=<your value>`. Two
`Strict-Transport-Security` lines mean Nginx adds it too: remove the Nginx one.

```bash
openssl s_client -connect <host>:443 -servername <host> -tls1_1 </dev/null
```

Expect the handshake to fail (TLS 1.1 refused). Repeat with `-tls1_2` and `-tls1_3`: both should connect, showing the
Let's Encrypt chain and `Verify return code: 0 (ok)`.

```bash
curl -s -o /dev/null -w "%{http_code}\n" -H "Origin: https://evil.example.test" https://<host>/api/v1/health
```

Expect `403`. With an Origin that IS in `CORS_ORIGIN`, expect `200` and a matching `Access-Control-Allow-Origin`.

Also check from the Droplet's outside (another machine) that `http://<droplet-ip>:<application port>` does NOT answer, and that
the certificate renewal dry run succeeds. For the database, check the connection's cipher from a MySQL client with
`SHOW SESSION STATUS LIKE 'Ssl_cipher';` (a non-empty value means the session is encrypted).

## 6. Rollback

- Headers: set `HSTS_MAX_AGE_SECONDS=0` and restart; browsers drop the HSTS entry the next time they see the header (a browser
  only learns this over HTTPS, so keep HTTPS working while it expires). Other headers have no setting; revert the code change.
- Nginx: restore the previous site file and reload. Do not remove the 80-to-443 redirect without telling the owner: plain HTTP
  would carry Farmer data.
- Database TLS: revert the JDBC URL to its previous value and restart. Do not go back to `DISABLED` or `PREFERRED` on a real host.

## 7. Cost

No cost change in the application. Let's Encrypt certificates are free; whether the Managed MySQL plan or the Droplet changes price
for these steps is not known here and is not claimed.

## 8. Encryption below the application (NOT verified)

The application encrypts the Farmer PII, the bank account details and the Proof of Payment files itself (ADR-0015 D1, D19, D25). It
does NOT encrypt the Ledger entries, Milk Intake Records and Disbursement amounts, because the Ledger rules need them in SQL
(ADR-0015 D26). For those, and as a second layer for everything else, the database storage and its backups should be encrypted
at rest by the database host. **Today nobody has checked this, and this repository cannot say.**

What the project owner must check before the pilot go-live, in the documentation and the control panel of the chosen managed
MySQL plan (and of the Droplet volume that holds `PROOF_STORAGE_DIR`):

1. Is the database storage (the data volume) encrypted at rest? With what algorithm and whose key?
2. Are the automated backups, and any manual dump taken for a restore test, encrypted at rest?
3. Where do the backups live, who can read them, and how long are they kept? A readable backup without the keys is still the
   Ledger in plaintext (the amounts and ids, not the PII columns).
4. Is the connection to the database encrypted (section 4)?

How to record the answer: write the date, the plan name, the source consulted (the provider's documentation page or support
answer, quoted or linked) and the answer to each question above in the owner's key record (the same record as
`docs/runbooks/pii-keys.md` section 4), and update TBD-37 in SRS Appendix G. An answer of "not stated in the documentation" is a
valid answer and counts as "not verified".

If any answer is no or unknown: REQ-FUNC-PDPA.4 and REQ-NF-SEC-3.1 are not met for the unencrypted financial columns. The owner
must decide, in writing, between another plan, an extra layer, or a documented exception. Nothing in the code can fix this.

This runbook gives no provider-specific steps or settings, because none are sourced in this repository.

## 9. Not covered

- No host exists, so nothing in sections 3 to 5 is verified. REQ-FUNC-PDPA.5 and REQ-NF-SEC-3.2 stay In Progress (D24).
- No rate limit (TBD-19), no web application firewall, no HSTS preload.
- The 403 for an unlisted Origin is not the JSON envelope (D22).
- The encryption of the database storage and backups is not verified (section 8, ADR-0015 D26).
