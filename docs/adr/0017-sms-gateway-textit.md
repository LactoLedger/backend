# ADR-0017: SMS gateway switched from Notify.lk to textit.biz

- **Status:** **Accepted. Every decision is an ASSUMPTION unless it quotes textit.biz's documented status codes. TBD-09, TBD-14, TBD-26 and TBD-37 stay Open.**
- **Date:** 2026-11-28
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)
- **Supersedes:** the gateway parts of ADR-0009 (the Notify.lk request shape, the success body, the failure handling and the `type=unicode` rule). The rest of ADR-0009 (async dispatch, `sms_receipt` rows, one attempt, the `SmsGatewayClient` and `SmsDispatchPolicy` seams) is unchanged.

## Context

- The owner already holds textit.biz credits, and the per-message cost is lower than the Notify.lk basic plan (~LKR 0.90, Constraint 6).
- The seams of ADR-0009 were built so the gateway can change without touching `NotificationService`, the message formatters or the database.

## Decision

1. `TextitSmsGatewayClient` replaces `NotifyLkSmsGatewayClient`; `TextitProperties` (`lactoledger.textit.*`) replaces `NotifyProperties`; `SmsMobileNumbers` replaces `NotifyLkMobileNumbers`. `MobileNumberNormalizer` is unchanged, because the mobile blind index depends on it.
2. Request: `POST https://api.textit.biz/`, headers `Content-Type: application/json`, `Accept: */*`, `X-API-VERSION: v1`, `Authorization: Basic <TEXTIT_API_KEY>` (the key is sent as issued, not encoded). Body `{"to":"94XXXXXXXXX","text":"..."}`, built with Jackson. `ref` and `schd` are not sent.
3. Configuration: one secret, `TEXTIT_API_KEY`, with no default. `NOTIFY_LK_USER_ID`, `NOTIFY_LK_API_KEY` and `NOTIFY_LK_SENDER_ID` are removed, and so is the `NotifyDEMO` startup warning and the Notify.lk account status check.
4. Unchanged: one attempt (TBD-09), the whole-call deadline, the bounded response read, no redirects, https-only base URL (loopback http for tests), the current timeouts, no logging in the client, the key redacted in `toString` and never in exception text.
5. ASSUMPTION (TBD-14): textit.biz documents the status codes 200 (sent), 400 (missing parameter), 401 and 403 (authentication failed) and 402 (low credit), but no response body. Success is HTTP status exactly 200, within the deadline and the size bound. The body is not parsed. Every other status, a timeout or an oversized body is a failure. The failure detail is a fixed text with the status code, never the response body.
6. ASSUMPTION (TBD-26): textit.biz documents no unicode flag, so Sinhala and Tamil text is sent as normal UTF-8 JSON. Segment size, counting and price for such text are not verified.
7. ASSUMPTION: the 621-character message limit is now our own limit. It came from Notify.lk; textit.biz documents none.
8. Rate: **to be confirmed** against the textit.biz plan (TBD-37). `SMS_COST_PER_MESSAGE_LKR` keeps the old default `0.90` only as a placeholder.

## Trade-offs

- Cheaper messages and credits already paid, against a gateway whose documentation here gives no response body and no failure detail. The client can tell a 402 or 401 apart by status only.
- Treating only 200 as success means a 201 or 204 would be reported as a failed send even if it were delivered. This is the safer error for a billing-sensitive path, and it is not verified against the live API.
- No retry (TBD-09) is unchanged. textit.biz documents no idempotency, so a retry policy would still need a decision.

## PDPA

- textit.biz now receives Farmer mobile numbers and the message text, which includes the Farmer's balance (SMS Receipt) or the Inquiry reply. It is a data processor under the PDPA.
- The textit.biz terms (data retention, sub-processors, location, a processor agreement) are **not yet checked**. They must be checked before production use, and the result recorded here or in a later ADR.
- The text is not logged by this client (ADR-0007 I8).

## Rollback

Revert the commit that introduced this ADR. The seams of ADR-0009 are unchanged, so the database needs no migration, and `sms_receipt` rows are the same for both gateways. A rollback needs the three `NOTIFY_LK_*` variables again.

## Open

- TBD-09 (retry and dead-letter), TBD-14 (response body and error detail), TBD-26 (Unicode counting and price) and TBD-37 (the real rate, and the PDPA terms above) all stay Open.
- No live call to textit.biz is part of the normal tests. The opt-in `TextitLiveGatewayTest` (`TEXTIT_LIVE_TEST=true`) is the planned evidence for TBD-14 and TBD-26.
