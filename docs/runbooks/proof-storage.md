# Runbook: Proof of Payment storage

For whoever deploys and runs the backend. It covers the encrypted Proof of Payment and Reversal justification files
(ADR-0010, ADR-0011). It states only what the code and the existing documents say. Where something is missing, it says so.

## 1. What is stored and where

- Each accepted Proof of Payment (on confirming a Disbursement) and each Reversal justification file is stored as one
  encrypted file in the directory named by `PROOF_STORAGE_DIR`.
- The file name is made by the server: `<uuid>.<ext>.enc`, where `<ext>` is `pdf`, `jpg` or `png`. The client's file name is
  never used.
- The database holds only the reference `<uuid>.<ext>` (without `.enc`): `proof_of_payment_file_ref` for a Proof of Payment,
  `reversal_justification_file_ref` for a Reversal justification (SRS Appendix B.6). No path is stored.
- Format of a stored file: one version byte (`0x01`), a 12-byte IV, the ciphertext, a 16-byte authentication tag. The cipher is
  AES-256-GCM, and the reference is bound into the file as associated data, so a file renamed to another reference cannot be read.
- The directory is created at startup if it does not exist. If it cannot be created, startup fails.

## 2. Settings

| Variable | Rule (from the code) | Default |
| -------- | -------------------- | ------- |
| `PROOF_STORAGE_DIR` | Required. A directory the backend can write. Not blank. | none |
| `PROOF_ENCRYPTION_KEY` | Required. The base64 of exactly 32 random bytes. Startup fails if it is missing, not valid base64, or not 32 bytes. | none |
| `PROOF_MAX_BYTES` | Optional. Greater than 0 and at most 2147483639. The largest accepted file. | 5242880 (a placeholder, TBD-29) |

The container's upload ceiling is `PROOF_MAX_BYTES` plus 64 KiB; the application's own check is the authoritative limit.

`PROOF_ENCRYPTION_KEY` is a key of its own. Do not reuse `BANK_ACCOUNT_ENCRYPTION_KEY`.

## 3. Key custody

- Generate a key with:

```bash
openssl rand -base64 32
```

- Keep it in a secret store or in the process environment of the service. Never put it in the repository, in an image, or on the
  volume it protects (`.env.example` holds only a placeholder).
- Decide who may hold it and write the names down; the project owner decides. Anyone who has both the key and a copy of the files
  can read every proof.
- Without the key the files cannot be read. Without the files the key is useless. Back up both, and back them up SEPARATELY, in
  different places with different access.
- There is no key rotation tool (TBD-29 item 9). Losing the key makes every stored file unreadable. The version byte in the file
  format would let a later tool tell schemes apart, but no such tool exists.

## 4. Persistence and space

- `PROOF_STORAGE_DIR` must be on a volume that survives a container or VM rebuild. A directory inside a container's own
  filesystem is lost on rebuild. The repository's `docker-compose.yml` runs only MySQL and defines no volume for proof files, so
  the deployment must provide one.
- In the container image the path is `/app/proofs` (set `PROOF_STORAGE_DIR=/app/proofs`). It must be a persistent mount
  (a Docker volume or a bind mount on the Azure VM) that is writable by UID 10001, the non-root user of the image. A new empty
  volume mounted over `/app/proofs` takes the image directory's ownership; a bind mount does not, so set its owner to 10001.
  With the wrong owner the application fails at startup (the directory cannot be created or written).
- The infrastructure layer gives no encryption at rest and no automated backups (infra repo ADR-002). The files are encrypted by
  the application; the backups in section 5 are the owner's manual work.
- Permissions: where the file system supports POSIX permissions, each file is written owner-only (`rw-------`). On Windows nothing
  is set and the operating system's defaults apply. The directory's own permissions are not set by the application; restrict
  them to the service account.
- What grows the directory: one file per confirmed Disbursement and one per Reversal. A file is at most `PROOF_MAX_BYTES` plus a
  small fixed overhead (1 + 12 + 16 bytes). There is no deletion path today (TBD-33).
- To size it, take `PROOF_MAX_BYTES` as the upper bound per file and the expected number of confirmed Disbursements and Reversals
  as the count, then measure real file sizes in the pilot and adjust. No figure is given here because none has been measured.

## 5. Backup and restore

- Back up: the whole `PROOF_STORAGE_DIR` and the database (the references live there), and, separately, the key.
  How often is the project owner's decision; none is set here.
- A backup of the files is only useful together with the database taken at about the same time and the same key.
- Restore: put the files back in the directory the service uses, set the same `PROOF_ENCRYPTION_KEY`, restore the database, start
  the service.
- The limit: today there is no tool to verify a restored store (TBD-29 item 8) and no endpoint reads a proof back. A restore test
  therefore means restoring the files and the key into a staging environment and, once a read path exists, confirming that a known
  Disbursement's proof can be read by the application.
- What can be checked now: that every non-null `proof_of_payment_file_ref` and `reversal_justification_file_ref` has a matching
  `<reference>.enc` file, and that the file count and sizes are plausible against those references. This does not prove the files
  decrypt.

## 6. Failures

- A crash between saving a file and the database commit leaves an orphan file (ADR-0010, TBD-29 item 6). A crash while writing
  can leave a temporary file named `upload-*.tmp`. Both hold only ciphertext and are harmless.
- Orphans and temporary files can be removed after the project owner decides how to recognise them (for example by age and by
  having no database reference). Until then, leave them.
- Never delete by hand a file that the database references.
- A missing or unreadable file for a `CONFIRMED` Disbursement is an incident: tell the project owner. Do not edit the row.
- The reverse risk is described in ADR-0010: if the commit succeeds but the connection fails before the service sees it, the
  service deletes the file although the row points at it. The window is small and no reconciliation exists.

## 7. Not covered

- No malware scan (TBD-29 item 3).
- No download endpoint (TBD-29 item 5).
- No retention period and no erasure path (TBD-33).
- No key rotation (TBD-29 item 9) and no tool to verify a restore (TBD-29 item 8).
- No object storage; the files are on a local volume (TBD-29 item 4).
- No audit of who confirmed or flagged a Disbursement (TBD-34).
