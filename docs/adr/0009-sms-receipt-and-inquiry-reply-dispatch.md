# ADR-0009: SMS Receipt and Inquiry-reply dispatch (SRS §3.5, §4.4, Appendix B.7, B.9, C.2)

- **Status:** **Accepted — D1 to D9 below. TBD-01, TBD-09, TBD-14 and TBD-15 stay open in SRS Appendix G; D1, D2, D3 and D5 record the assumption made for each. TBD-26 (Inquiry-reply length and Unicode, D8) and TBD-27 (Farmer mobile number format) are new and open. The Inquiry reply WRITE path and Portal visibility are NOT built (Epic 9).**
- **Date:** 2026-10-24
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- ADR-0007 I3 publishes `MilkIntakeRecordedEvent` once per Intake, inside the Intake transaction, and left the consumer
  to Epic 7 ("Open and deferred"). This ADR is that consumer (REQ-FUNC-SMS.1, .2, .3, .7, REQ-NF-PERF-1.1, .2,
  Invariant 3, BR-04).
- REQ-FUNC-SMS.4, .6 and the reply side of .7 need the same machinery for an Inquiry reply. The reply is written by the
  Epic 9 reply service; this ADR builds only the dispatch half.
- `sms_receipt` (V6, Appendix B.7) already exists with a unique index on `intake_id`. No migration is added.
- Notify.lk's failure response is unpublished (TBD-14) and no retry policy is decided (TBD-09).

## Decisions

**D1. Event consumers.** `NotificationService` listens with `@TransactionalEventListener(AFTER_COMMIT)` and `@Async` on
a dedicated `notificationExecutor` (2 threads, unbounded queue, so a task is never rejected after the Intake has
committed, which could otherwise surface as a 500 on a committed Intake). Defining an `Executor` bean disables Boot's
default `applicationTaskExecutor`, so a plain `@Async` now runs on `notificationExecutor` too; nothing in the project
broke. ASSUMPTION: the sizing is a placeholder (TBD-15). Shutdown waits up to 30 seconds for queued tasks.

**D2. `SmsDispatchPolicy` is the TBD-09 seam.** `SingleAttemptDispatchPolicy` makes exactly one gateway attempt. There
is no retry, no backoff and no dead-letter. A later policy replaces that one class; `NotificationService` depends on the
policy and never on `SmsGatewayClient` (ArchUnit pins it).

**D3. Gateway client.** `NotifyLkSmsGatewayClient` sends a form POST, so `api_key` stays out of URLs and access logs
(the SRS allows GET or POST without saying how a POST is encoded). `NotifyProperties` refuses a `base-url` that is not
an absolute `https` URL with a host (Constraint 4, TLS 1.2+), because the body carries the key; the only exception is a
loopback host (`localhost`, `127.0.0.1`, `[::1]`), so local wire tests can use `http`. Redirects are never followed, so
the key is never re-posted. The client reads at most 2048 bytes of the response; a larger body is a failure, never a
success. The JDK read timeout alone bounds only the wait for the response headers, so a body that stalls or
trickles would hold one of the 2 executor threads forever. The WHOLE call is therefore bounded by
`connect-timeout-millis + read-timeout-millis` (4.5 s): one shared daemon watchdog per client closes the response at the
deadline, the blocked read fails, and the result is the failure "gateway unreachable". Still exactly one attempt, no
extra thread per call. Success is HTTP 2xx plus `"status": "success"`; every
other outcome is a generic failure carrying the truncated raw body (TBD-14: no failure schema is assumed). Timeouts are
1500 ms connect and 3000 ms read, worst case 4.5 s, under the 5 s target of Constraint 7 (ASSUMPTION). Stored mobile
numbers are normalized to `9471XXXXXXX` (ASSUMPTION: spaces, hyphens and a leading `+` are stripped; local and
international Sri Lankan mobile forms are accepted). `type=unicode` is sent only when the message has a character above
0x7F (ASSUMPTION, D8). The client logs nothing and never throws.

**D4. `SmsReceiptRepository` is package-private and takes no `CallerScope`.** It runs on an async thread with no
caller. ADR-0005 G3 and G4 target public, caller-facing methods; the compiler restricts callers to
`lk.lactoledger.notification`, and an ArchUnit rule pins that. `DataLayerAuthorizationArchTest` and its exempt sets are
unchanged. Two existing guard tests needed small edits: `CredentialsAccessArchTest` gained `SmsReceiptRepository` in its
list of `JdbcClient` users (it touches no credential column), and `LedgerWriteGuardTest` now ignores the exact column
name `accumulated_ledger_balance` (Appendix B.7), because its text scan for `ledger_balance` matched that column of
another table. A real write to `ledger_balance` on the same line is still reported (a sample line proves it).

**D5. The receipt balance is `event.accumulatedBalance()`.** The notification module never reads or writes the Ledger
(Invariant 3, the single Ledger-mutation module); the event already carries the balance right after the Intake, which is
what the Farmer expects to see. The body labels the reading "LR" because TBD-01 (LR versus CLR) is open.

**D6. Exactly once.** The event is published once. The listener checks for an existing row, sends, and then inserts. The
existence guard only covers a re-delivered event; `idx_sms_receipt_intake` is the schema backstop. A failing result or
a throwing dispatch still writes the row (REQ-FUNC-SMS.7: nothing rolls back). The listener never throws.

**D7. Logging.** Log lines hold fixed words plus the opaque `intakeId` or `inquiryId` only. Never a number, a message,
a balance, a measurement or an exception message. This extends ADR-0007 I8 (those two ids are allowed for triage).

**D8. Inquiry-reply path.** `InquiryReplySubmittedEvent` (in `lk.lactoledger.inquiry`) is consumed by the same service.
No `sms_receipt` row: the reply is persisted on the Inquiry row by Epic 9. The body is the brand name plus the stripped
reply, cut to 621 characters and ending with "..." when longer, never splitting a surrogate pair (ASSUMPTION A1: the SRS
is silent, and truncating beats the client rejecting the message so that the Farmer gets nothing). A blank number or
blank text is skipped with one fixed WARN. Non-ASCII replies are sent with `type=unicode` (ASSUMPTION A3: Notify.lk may
count and price Unicode messages per shorter segment; not verified). Both assumptions are recorded as **TBD-26**.

**D9. Tests.** A primary fake gateway (`FakeSmsGatewayConfig`) is imported by `AbstractMySqlIntegrationTest`, so real
Notify.lk is never contacted. Cleanup waits for `notificationExecutor` to go idle and deletes `sms_receipt` rows before
the Intakes (and Inquiries before Farmers). ArchUnit pins: `inquiry` never depends on `notification`; `notification`
depends on `inquiry` only through `InquiryReplySubmittedEvent`; `notification` never depends on `ledger` or `pricing`;
only `notification` touches `SmsReceiptRepository` and `NotifyLkSmsGatewayClient`.

## Epic 9 handoff contract

1. Publish `InquiryReplySubmittedEvent` with `ApplicationEventPublisher` inside the reply transaction, after the reply
   text and timestamp are persisted.
2. Exactly once per reply.
3. `mobileNumber` comes from the registered Farmer, whatever the phone type.
4. Do not call the notification module directly; do not catch the dispatch (it is async, after commit).
5. REQ-FUNC-SMS.5 and REQ-FUNC-PORTAL.8 and .9 (Portal visibility of the reply) are Epic 9.
6. The reply service must run inside a transaction (`@Transactional`): a `@TransactionalEventListener` is silently
   skipped when no transaction is active, which would drop the SMS. Epic 9 must include an integration test that sees
   the SMS fire after its commit.

## Consequences

- An Intake or reply never waits for the gateway and never fails because of it (REQ-NF-PERF-1.2).
- The pool has 2 threads, so a slow gateway delays later SMS messages, not the API.
- A gateway failure is visible only in a WARN log (see below).

## Open and deferred

- **TBD-09:** retry, backoff and dead-letter (replace `SingleAttemptDispatchPolicy`).
- **TBD-14:** the real failure response shape and error codes.
- **TBD-15:** the morning-rush load target, hence the executor sizing.
- **TBD-01:** LR versus CLR.
- **TBD-26 (new):** Inquiry-reply maximum length and Unicode handling.
- **No status column on `sms_receipt`:** a failed dispatch is visible only in a WARN log. Proposal: a `dispatch_status`
  column in a later migration, with an Appendix B.7 edit and a `SchemaMatchesAppendixBTest` change. Not done.
- **Farmer mobile number format (TBD-27):** registration checks only length (at most 20), while the gateway accepts only
  Sri Lankan mobile formats (after normalization). A malformed number means the Farmer never gets a receipt, and the
  only trace is a WARN log (Rule 4, INV-03). Documentation only; no code change.
- **A database failure before the send** (for example during the existence check) drops that receipt with only a WARN
  log (same family as the crash window below).
- **Live-gateway evidence** for A1, A3, TBD-14 and TBD-15 is collected with `NotifyLkLiveGatewayTest` (opt-in); until it
  is run these stay assumptions.
- **Crash window:** a crash between the send and the insert can send an SMS without a row.
- **A failed reply SMS** leaves no trace except the WARN log.
