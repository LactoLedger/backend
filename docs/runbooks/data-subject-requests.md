# Runbook: Data Subject requests (access and erasure, 21 days)

For the Collection Center Admin and the developer who runs the backend. It follows ADR-0015 D3 to D7 and D13 to D18 and SRS §3.8.
It states only what the code and the existing documents say. Where something is not decided, it says so. Nothing here is legal advice.

## 1. The rule and the clock

- A Farmer may ask for a copy of their data (ACCESS) or for their personal data to be erased (ERASURE). The system must answer
  within **21 days** of the request (Constraint 3, REQ-FUNC-PDPA.3).
- The clock starts when the request is LOGGED. The server writes `received_at` from its own UTC clock and sets
  `due_at` = `received_at` + 21 days. Nobody can type either value.
- A request is OVERDUE only when the current time is strictly after `due_at`. Fulfilling at exactly `due_at` is on time.
- Farmers have no route of their own for this today (ADR-0015 D4). A Collection Center Staff or Admin logs the request on the
  Farmer's behalf. Log it on the day the Farmer asks, because the 21 days count from the logging, and a late logging does not
  shorten the Farmer's real deadline. "Authorized representative" (a person acting for the Farmer) is not defined in the SRS and
  is not supported.

## 2. Logging a request (Staff or Admin)

1. Confirm who is asking. How to confirm identity is not decided (ask the PDPA adviser, section 8); do not log a request for a
   caller you cannot identify.
2. Call `POST /api/v1/pdpa/requests` with `farmerId` and `requestType` (`ACCESS` or `ERASURE`). The Farmer must belong to your
   Collection Center.
3. Expect `201` with `requestId`, `status` `OPEN`, `receivedAt` and `dueAt`. Write the `requestId` down for the Farmer.
4. `409 Request already open`: this Farmer already has an open request of that type. Use the existing one.
   `409 Farmer already erased`: an ERASURE request for a Farmer who is already erased. `404 Resource not found`: the Farmer does
   not exist or is at another center (the two look the same on purpose).

## 3. The daily check (developer)

- Every day at 06:00 Asia/Colombo time the backend looks at all OPEN requests (setting `PDPA_OVERDUE_CHECK_CRON`, default
  `0 0 6 * * *`). Requests due within `PDPA_DUE_SOON_DAYS` days (default 3) or already overdue are written to the log as ONE WARN
  line of this form:

```text
Data Subject requests need attention: overdue=<n> [<request ids>], dueSoon=<n> [<request ids>]
```

- The line contains request ids and counts only, no personal data. When nothing needs attention, nothing is logged.
- Nothing is sent or escalated automatically: no SMS, no email. At pilot scale there is no Data Protection Officer (Constraint 5,
  TBD-10), so the developer must read the log every day and tell the Collection Center Admin. Where the logs are kept and how
  they are read is a deployment matter that is not set here. If the backend is down at 06:00 the check is skipped for that day; it
  does not run later on its own.
- The job assumes one running instance. With several instances each would write the line, which is harmless.

## 4. Listing open requests (Admin)

`GET /api/v1/pdpa/requests` (default `status=OPEN`, sorted by `dueAt`, oldest deadline first). Each item has the derived `overdue`
flag and the Farmer id, nothing else personal. Work from the top of the list.

## 5. Fulfilling an ACCESS request (Admin)

1. Call `POST /api/v1/pdpa/requests/<requestId>/fulfil`. The response `data` is the export of THIS Farmer only: profile (mobile
   number, phone type, contact details, consent time, bank name, account holder name, and only the last four characters of the
   bank account number), Milk Intake history, Disbursement history, Inquiry history, and Ledger entries with their balances.
   Proof of Payment files and Reversal justification files are not included (TBD-33).
2. The export is NOT stored and NOT logged. It exists only in that one response. Treat the response as the Farmer's personal data:
   do not paste it into chat, email or a shared drive, and do not leave it in a browser tab or a download folder.
3. The request becomes `FULFILLED` in the same transaction. If the call fails, it stays `OPEN` and nothing is lost; call again.
4. If the response is lost after a success, call `fulfil` again: for an ACCESS request this re-reads the export and changes
   nothing (D15).
5. Getting the export to the Farmer safely is NOT decided in the code or the SRS. A proposal for the owner to confirm: give it to
   the Farmer in person at the Collection Center after checking identity, on paper or on the Admin's own screen, and destroy
   any copy afterwards. Do not send it by SMS or by unencrypted email. The SRS asks for a "substantive response" by day 21 and
   says nothing about the channel.

## 6. Fulfilling an ERASURE request (Admin)

1. Before fulfilling, tell the Farmer what will and will not happen (below). Erasure cannot be undone. A backup of the database
   that was taken before the erasure still holds the old data until that backup is deleted; how long backups are kept is not
   decided.
2. Call `POST /api/v1/pdpa/requests/<requestId>/fulfil`. In one transaction the system:
   - replaces the mobile number with a placeholder that can never match a login or a new registration;
   - sets contact details, bank name, bank account number and account holder name to empty;
   - clears the Farmer Portal credential and deletes the Farmer's Portal session rows;
   - replaces the number on the Farmer's SMS Receipt records with the same placeholder;
   - records the time in `erased_at`, and marks the request `FULFILLED`.
   The answer says that financial records are retained. A repeat call on a fulfilled ERASURE request is `409 Request already
   fulfilled`.
3. After erasure the system refuses to change the Farmer (`409 Farmer already erased`), refuses a new Milk Intake Record for them
   (as an unregistered Farmer), and refuses a new Disbursement. Existing Disbursements can still be confirmed, flagged and
   reversed.

### What erasure does NOT erase (TBD-33 stays open)

- **Ledger entries, Milk Intake Records and Disbursements are kept** (REQ-FUNC-DISB.10, REQ-FUNC-LEDGER.7). No retention period is
  defined, and whether keeping them is lawful for the Farmer's request must be confirmed with the PDPA adviser before the pilot.
- **Proof of Payment files and Reversal justification files are untouched.** They may contain the Farmer's name or bank details.
  There is no deletion path.
- **Inquiry free text** (`inquiry_text`, `reply_text`) is left as written and stays readable by the center's Admins. Whether it
  counts as personal data is the owner's decision.
- **A Farmer Portal token already issued stays valid until it expires** (TBD-06); only a new login is impossible.
- **An Admin's reply to an old Inquiry** of the erased Farmer is still possible; the SMS goes nowhere because the number is the
  placeholder, and the gateway client logs a failure.
- **The old number can be registered again as a new Farmer**; that is a new, separate Farmer.
- Backups and logs taken before the erasure are not changed.

Tell the Farmer these limits honestly. Do not say "all your data was deleted".

## 7. The day-21 check

- The daily WARN line is the early warning. On the day a request shows as `dueSoon`, the Admin opens the list and fulfils it. Do not
  wait for the last day.
- On day 21 (the `dueAt` day) the developer lists `status=OPEN` and confirms that nothing is overdue. If a request is overdue,
  fulfil it at once and write down why it was late; the system does not record a reason. The list's `overdue` flag, the stored
  `received_at` / `due_at` / `resolved_at` and the log are the audit trail for the 21-day window (REQ-NF-SEC-3.6).
- Who is "the developer" and who is "the Admin" is one person each at pilot scale; if they are the same person, the daily log read is
  that person's task.

## 8. Who to ask

- **The PDPA adviser.** Who this is has NOT been decided; the project owner must name one before the pilot (ADR-0015 D3). Questions
  for them: how to confirm a Farmer's identity; whether keeping financial records after an erasure request is acceptable and for
  how long; whether Proof of Payment files, justification files and Inquiry text must be erased; how the access export may reach
  the Farmer; how long backups may keep erased data; who counts as an authorized representative.
- **The project owner** for any step not described here.

## 9. Not covered

- No Farmer-facing route and no automatic reminder (SMS or email) to anyone.
- No retention period, no deletion of proof or justification files, no erasure of Inquiry text (TBD-33).
- No record of why a request was fulfilled late, and no record of who was told.
