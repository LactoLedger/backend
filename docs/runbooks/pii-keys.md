# Runbook: PII, bank and proof keys

For whoever deploys and runs the backend. It covers the four secret keys that protect Farmer data at rest (ADR-0015 D1, D10,
D19; ADR-0006 D3; ADR-0010). It states only what the code and the existing documents say. Where something is missing, it says so.
No real key belongs in this file, in the repository, or in a chat.

## 1. The four keys

| Variable | Protects | Rule (from the code) |
| -------- | -------- | -------------------- |
| `PII_ENCRYPTION_KEY` | `farmer.mobile_number`, `sms_receipt.farmer_mobile_number`, `farmer.contact_details`, `farmer.bank_name`, `farmer.bank_account_holder_name` (AES-256-GCM, Farmer id as associated data, stored as `v1:` + base64) | Base64 of exactly 32 bytes. Startup fails if missing, blank, not base64, wrong length, or equal to `PII_BLIND_INDEX_KEY`. |
| `PII_BLIND_INDEX_KEY` | `farmer.mobile_number_hash` (HMAC-SHA256 of the normalised number): Farmer Portal login, the duplicate check on registration, the exact-number search | Same format and checks. |
| `BANK_ACCOUNT_ENCRYPTION_KEY` | `farmer.bank_account_number` (same scheme, key of its own) | Base64 of exactly 32 bytes. Startup fails otherwise. |
| `PROOF_ENCRYPTION_KEY` | Proof of Payment and Reversal justification files in `PROOF_STORAGE_DIR` | Base64 of exactly 32 bytes. Startup fails otherwise. See `proof-storage.md`. |

The code does not compare the bank, PII and proof keys with each other; keeping them different is a rule for people. The
consent flag and consent timestamp are not encrypted (ADR-0015 D2).

## 2. Generating a key

Run once per key, on the machine that will hold it, and put the output straight into the secret store or the service's environment:

```bash
openssl rand -base64 32
```

Generate each key separately. Never copy a key from a test, from `.env.example`, or from the README: those values are fake and public.

## 3. Where each key lives

- In the process environment of the service, or in a secret store that fills the environment. Never in the repository, in an image,
  in a log, or on the volume it protects (REQ-NF-SEC-3.4). `.env.example` holds only the placeholder `change-me`.
- Which secret store, and who may read it, is not decided here; the project owner decides and writes the names down.
- Keys are read at startup. Changing one needs a restart.

## 4. Backup: together, and apart from the database

- A database backup is useless without `PII_ENCRYPTION_KEY`, `PII_BLIND_INDEX_KEY` and `BANK_ACCOUNT_ENCRYPTION_KEY`. A copy of the
  proof files is useless without `PROOF_ENCRYPTION_KEY`.
- Back the keys up TOGETHER (one record that lists all four, so a restore never mixes keys from different dates) and keep that
  record APART from the database backup and the proof files: different place, different access. Anyone holding both a backup and
  its keys can read the data.
- How often, where, and by whom is the project owner's decision. None is set here.

## 5. If a key is lost

| Lost key | What stops working | What still works |
| -------- | ------------------ | ---------------- |
| `PII_ENCRYPTION_KEY` | Every stored mobile number, contact detail, bank name and holder name becomes unreadable. Reading a Farmer (list, detail, profile, ACCESS export) fails with a server error. The SMS Receipt and Inquiry-reply SMS cannot be sent, because the number is read from the Farmer row. A new Farmer can be registered with a NEW key, but old rows stay unreadable. No recovery exists. | Rows are intact; Ledger, Milk Intake Records and Disbursement amounts do not use this key. |
| `PII_BLIND_INDEX_KEY` | Farmer Portal login and the duplicate-number check fail for existing Farmers, and the exact-number search finds nothing. | Reading Farmers still works. The hash can be recomputed for every Farmer from the decrypted number if `PII_ENCRYPTION_KEY` survives; no tool does this today (it would be a one-off job). |
| `BANK_ACCOUNT_ENCRYPTION_KEY` | Every stored bank account number becomes unreadable; the ACCESS export fails for a Farmer with bank details. No recovery exists. A Bank Disbursement only checks whether a number exists, so it is not blocked by the loss itself. | Everything else. |
| `PROOF_ENCRYPTION_KEY` | Every stored Proof of Payment and Reversal justification file becomes unreadable. | Everything else. |

If a key may have LEAKED rather than been lost: the ciphertext it protects must be treated as exposed, and there is no rotation tool
(section 6). Tell the project owner immediately.

## 6. Rotation: not built

- No tool rotates any of the four keys (TBD-16; TBD-29 item 9 for the proof key). The `v1:` prefix lets a later scheme coexist, but
  nothing implements one.
- A rotation of `PII_ENCRYPTION_KEY` would need: a maintenance window with the service stopped; a backup; a job that reads every
  protected value with the old key and writes it with the new one, in one transaction (it must also cover
  `sms_receipt.farmer_mobile_number`); a way to start the service with both keys during the job; a restore test afterwards. A
  rotation of `PII_BLIND_INDEX_KEY` needs the same for `mobile_number_hash`, which is derived from decrypted numbers, and for the
  erasure placeholders. Files under `PROOF_STORAGE_DIR` would need a similar job. None of this exists or is estimated.

## 7. Restore test (do it before the pilot, and after any key or backup change)

Use a staging environment, never production data on a laptop.

1. Restore the database backup into an empty staging database.
2. Set the four keys from the key record (not from the live service's environment) and start the service. Startup fails if a key is
   malformed.
3. Log in as a Collection Center Admin and open a Farmer that has a mobile number, contact details and bank details (list, then
   detail). The values must be readable. A server error on reading a Farmer means the PII key does not match the backup.
4. Fulfil an ACCESS request for that Farmer in staging: the export must show the number, contact details and bank fields, and the
   last four characters of the account number. A failure points at the bank key.
5. Log in to the Farmer Portal as a Farmer with credentials: a failure points at the blind-index key.
6. Check the proof files as in `proof-storage.md` section 5. Once a read path exists, read one proof back.
7. Write the date, the backup used and the result in the key record. Delete the staging data.

## 8. Not covered

- No rotation (TBD-16, TBD-29 item 9) and no tool to re-hash or re-encrypt.
- No decision on the secret store, on who holds the keys, or on how often to back up.
- Free text the Farmer wrote in an Inquiry (`inquiry_text`, `reply_text`) is not encrypted by these keys (TBD-33, TBD-36).
