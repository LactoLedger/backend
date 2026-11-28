# Architectural Memory & Core Business Rules

**Workflow step:** Phase 0, Step 0.6 — 🔴 MANDATORY — Extract Knowledge
**Purpose:** This file IS the AI's persistent memory of your business rules across
every future session and every future phase. It has no expiry — treat every edit as
a reviewed, versioned, git-committed change from day one.

> **Attach Habit:** From this point forward, attach this file to every prompt that
> asks an AI to write code, write tests, generate Gherkin, draft UML, or make any
> architectural decision.

---

## 0. Source Traceability

- **Derived from:** Project Proposal — "LactoLedger: An Automated Supply Chain
  Ledger for Rural Dairy Information Systems" (E288549, submitted 30 May 2026) —
  used as the Foundational Software Concept substitute; Deep Research Note —
  "Automating Supply Chain Ledgers in Rural Dairy Information Systems" — used as
  the Deep Research Note; plus direct clarifications from the project owner
  (this session, dated as reviewed below) resolving Section 0 gaps from v1.
- **Last reviewed:** [date — pending your final sign-off]
- **Open items from extraction, current status:**
  1. **SNF formula:** industry-standard ISI formula added as Rule 2b,
     explicitly flagged as a placeholder-quality default, not a confirmed
     cooperative-specific rate.
  2. **Disbursement/payment mechanism:** a concrete dual-path disbursement
     model (bank transfer + cash, both proof-of-payment-gated). See
     Entity/Rule updates below. Note this is a **scope expansion** beyond the
     original Proposal's Deliverables (SMS receipts + ledger only) — worth
     confirming your supervisor is aware the scope grew here.
  3. **DPO trigger condition:** not addressed by source documents, carried
     forward as Constraint 5.
  4. **Disbursement confirmation vs. refund flow:** see the dedicated
     explanation below and updated Rule 5/Disbursement entity.
  5. **Inquiry routing:** inquiries are scoped to the submitting Farmer's own
     Collection Center; a Collection Center Admin can only see Inquiries from
     Farmers registered to their own center, never another center's. See
     Invariant 6 and the Inquiry entity below.
  6. **Inquiry response workflow:** when an Admin replies to an Inquiry, the
     Farmer receives the reply via SMS (regardless of phone type), the reply
     is persisted in the database, and a Farmer with Farmer Portal access can
     additionally review it there. See updated Inquiry entity and Rule 6
     below.
  7. **NF vs. E.F.U. vs. SNF naming relationship:** see the dedicated
     explanation below.
  8. **Disbursement correction/reversal:** see Rule 7 below.

### NF vs. E.F.U. vs. SNF

Dairy-pricing literature on Fat/SNF-based milk pricing (the same "two-axis"
model your Research Note references) clarifies the relationship: **E.F.U.
(Equivalent Fat Unit) is not a separate measured quantity — it is a pricing
technique that converts SNF into "fat-equivalent" units so both Fat and SNF
can be priced through a single combined rate,** typically using a fixed
conversion ratio (a commonly-cited industry example converts SNF into fat
units at roughly a 2:3 price ratio between SNF and Fat). In other words:

- **Fat%** and **SNF%** are the two independently measured quality inputs.
- **E.F.U.** is _not_ a third independent input — it is the **output** of
  combining Fat% and (SNF% converted to fat-equivalent terms) into one number
  that a single base rate can be multiplied against.
- Your Proposal's formula, labeled `NF = (0.25 × LR) + (0.22 × Fat%) + 0.72`,
  structurally matches the **standard CLR-based Fat/SNF estimation formulas**
  (Rule 2b), _not_ an E.F.U. conversion formula. This strongly suggests your
  Proposal's "NF" is actually an estimate of a **solids-related percentage**
  (SNF or Total Solids), and the Proposal's use of the label "E.F.U." in prose
  was likely a loose/informal use of the term, not the literal two-axis E.F.U.
  pricing technique described in dairy economics literature.

**Adopted interpretation:** treat "NF" in your Proposal's formula as its own
defined quantity (Rule 1) — distinct from SNF (Rule 2b) — and treat
"Equivalent Fat Unit pricing" as the _name of your Rule 3 double-axis
technique_, not as a fourth data field. This is now reflected in the Glossary
and Rules 1/3 below. **This is my recommended interpretation, not a
certainty** — if your supervisor or DAPH source material defines "NF" or
"E.F.U." differently, correct this section specifically; everything
downstream (Glossary, Rule 1, Rule 3) was adjusted based on this
interpretation.

### Disbursement confirmation vs. refund

Re-reading your two descriptions together: first you asked for "a system to
return the payment from Farmer to the collection center," then described:
Admin sends money externally → uploads a receipt → "it should received to the
collection center." Read as a full scenario rather than line-by-line, the most
coherent interpretation is: **the Collection Center itself needs confirmation
that its own outgoing payment actually landed** — i.e., the Admin is acting on
behalf of the Collection Center, and the receipt/proof is the Collection
Center's own internal confirmation record that the disbursed payment was
accounted for, not that the Farmer is sending money anywhere. There is no
indication anywhere in your answers of the Farmer initiating a payment back to
anyone. **Adopted interpretation:** this is the Disbursement confirmation
lifecycle already built (`INITIATED` → `CONFIRMED` via Proof of Payment) —
"return system" is understood to mean "the system that closes the loop /
confirms a sent payment," not a reverse cash flow. If this reading is wrong,
tell me directly and I will build a distinct refund feature instead.

---

## 1. Ubiquitous Language (Glossary)

- **Farmer:** A smallholder dairy producer who delivers raw milk to a Collection
  Center. Never referred to as "User," "Customer," or "Client" elsewhere. A
  Farmer may optionally hold Farmer Portal login credentials if they own a
  smartphone; a Farmer without a smartphone remains a full Farmer entity,
  receiving all rights (receipts, disbursement) via basic SMS/cash channels only.
- **Collection Center:** A physical rural location — in practice, part of the
  island-wide MILCO network of collection centers — where a Farmer delivers milk
  and Collection Center Staff record the Milk Intake and, per the new
  disbursement rules, manage payouts. Never referred to as "Depot," "Branch," or
  "Site."
- **Collection Center Staff / Collection Center Admin:** The secondary user who
  operates the PWA, enters intake data, manages Farmer bank/payment details, and
  initiates and confirms Disbursements. Bound by RBAC. Distinct from "Farmer"
  and from "Aggregator Management." ("Admin" in this document always means
  Collection Center Admin, never a system-wide superuser role, unless stated.)
- **Milk Intake Record (Intake):** The core transactional record created each
  time a Farmer delivers milk at a Collection Center — captures volume (liters),
  Lactometer Reading (LR), and Fat% (Gerber test result). Never referred to as
  "Order," "Transaction," or "Delivery" alone.
- **Lactometer Reading (LR) / Corrected Lactometer Reading (CLR):** LR is the raw
  reading; CLR is LR corrected for milk temperature. The pricing formulas in
  this document assume CLR unless stated otherwise — see Rule 2b for the open
  question of whether temperature correction is a separate step.
- **Fat% (Gerber test result):** A specific, distinct input value. Never
  conflated with LR/CLR or with SNF.
- **SNF (Solids-Not-Fat):** The non-fat solid content of milk (proteins,
  lactose, minerals), expressed as a percentage. Distinct from Fat% and from
  Total Solids (TS = Fat% + SNF%). See Rule 2b.
- **NF:** The computed output of Rule 1's formula
  (`0.25×LR + 0.22×Fat% + 0.72`) — treated as its own solids-related quality
  metric, distinct from SNF (Rule 2b), per Section 0. Do not use "NF" and
  "SNF" interchangeably.
- **E.F.U. (Equivalent Fat Unit) Pricing:** The **name of the Rule 3 double-axis
  pricing technique** (combining Fat% and SNF% into a single payout via
  tiered/converted rates) — not a separate measured or computed data field.
  Never treat "E.F.U." as a fourth input alongside LR, Fat%, SNF%, and NF.
- **Ledger:** The Farmer's cumulative, encrypted, **non-negative** financial
  balance record — an accrual record of what the Farmer is owed for milk
  delivered, reduced only by confirmed Disbursements. Never referred to as
  "Account" or "Wallet."
- **SMS Receipt:** The instantaneous, itemized notification sent to a Farmer's
  registered mobile number upon Intake, regardless of phone type (feature phone
  or smartphone). Never referred to as "Notification" generically.
- **Farmer Portal:** The optional smartphone-only login experience available to
  Farmers who own a smartphone. Distinct from the Collection Center Staff PWA —
  different user, different permission set, different purpose (self-service
  view, not data entry).
- **Disbursement:** A confirmed payment event that reduces a Farmer's Ledger
  balance — either a **Bank Disbursement** or a **Cash Disbursement** (see
  Section 2/3). Never conflated with "Intake" or "Ledger update from Intake,"
  which only ever increases the balance.
- **Proof of Payment:** The mandatory uploaded evidence (PDF or photo) attached
  to every Disbursement, regardless of method. Never optional.
- **Aggregator Management:** The tertiary user tier (MILCO, Nestlé, Pelwatte,
  DAPH officials) requiring macro-level dashboards. Distinct from Collection
  Center Staff and from Farmer Portal users.

---

## 2. Core Entities & Data Structures

- **Entity Name:** Farmer
  - **Core Attributes:** Unique Farmer ID, registered Collection Center
    (Collection Center ID), registered mobile number, phone type
    (feature phone / smartphone — determines Farmer Portal eligibility, not
    receipt eligibility, since all Farmers get SMS Receipts), consent record
    (signature + timestamp), cumulative Ledger balance, optional bank account
    details (bank name, account number, account holder name — only if the
    Farmer has a bank account), profile/contact details, Portal login
    credentials (only if smartphone-enabled), erased-at timestamp (**new,
    accepted by the owner 2026-10-26** per REQ-FUNC-FARMCC.8: empty unless a
    Data Subject erasure request was fulfilled; see ADR-0015 D3, SRS TBD-37).
  - **Behaviors:** Receives SMS Receipts (always); optionally logs into Farmer
    Portal to view receipt history, profile, and dashboard; submits inquiries;
    requests PDPA data access/erasure.

- **Entity Name:** Collection Center
  - **Core Attributes:** Center ID/name, region (part of the MILCO island-wide
    network), Disbursement cadence (`WEEKLY` or `MONTHLY`, a per-center setting
    per Rule 5, default `MONTHLY`), list of affiliated Collection Center
    Staff/Admin accounts. No
    further attribute list (e.g. cooperative affiliation type, chilling
    capacity) is given in either source document; add only if your build
    actually needs it.
  - **Behaviors:** Records Milk Intake events; manages Farmer bank/payment
    details; initiates and confirms Disbursements (bank or cash).

- **Entity Name:** Milk Intake Record
  - **Core Attributes:** Farmer ID, Collection Center ID, Volume (liters),
    LR/CLR, Fat%, SNF (computed), timestamp, computed NF/E.F.U. value, computed
    payout amount.
  - **Behaviors:** Triggers computation of NF/E.F.U. and SNF; triggers an SMS
    Receipt event upon creation; **increases** the Farmer's Ledger balance.

- **Entity Name:** Ledger
  - **Core Attributes:** Farmer ID, cumulative balance (**must be ≥ 0 — see
    Invariant 4, updated**), full history of Intake-based increases,
    Disbursement-based decreases and Reversal-based increases.
  - **Behaviors:** Balance increases on each Milk Intake Record (and by
    exactly the original amount when a Reversal Disbursement takes effect);
    balance decreases only on a confirmed Disbursement with an attached Proof of
    Payment.

- **Entity Name:** Disbursement _(new — added per your clarification, updated
  this version with a confirmation sub-flow)_
  - **Core Attributes:** Farmer ID, Collection Center Admin ID (who initiated
    it), method (`BANK` or `CASH`), amount, date, frequency context
    (weekly/monthly — matches the cooperative's payout cycle), Proof of Payment
    file reference (PDF or photo — **mandatory for both methods**), **status**
    (see updated status lifecycle below).
  - **Status lifecycle (expanded per your clarification):**
    1. `INITIATED` — Admin has sent the money externally (via own online bank
       platform / CRM machine, for `BANK`; or handed over cash, for `CASH`) but
       has not yet uploaded proof.
    2. `PROOF_UPLOADED` — Admin uploads the Proof of Payment (PDF or photo) to
       LactoLedger.
    3. `CONFIRMED` — the Proof of Payment upload is what triggers this state;
       only at this point does the Ledger balance decrease (see Invariant 5,
       unchanged).
  - **Behaviors:** A Disbursement is created in `INITIATED` state and **must
    not** reduce the Ledger balance until it reaches `CONFIRMED` via a Proof of
    Payment upload. This two-step lifecycle is the audit trail replacing the
    old paper-ledger trust gap — mirroring, on the payout side, what the SMS
    Receipt does on the intake side.
  - **Correction/reversal handling:** see Rule 7 below — recommended
    resolution, pending your review.

- **Entity Name:** SMS Receipt
  - **Core Attributes:** Farmer mobile number, Volume, LR/CLR, Fat%, SNF,
    accumulated Ledger balance, delivery timestamp.
  - **Behaviors:** Dispatched asynchronously upon Milk Intake Record creation;
    must not block the main application thread — asserted as a business-level
    trust mechanism, not merely an implementation detail.

- **Entity Name:** Farmer Portal Session _(new — added per your clarification)_
  - **Core Attributes:** Farmer ID, login credentials, session token.
  - **Behaviors:** Grants read access to: receipt history, profile/contact
    details, an inquiry submission page (with reply visibility, per updated
    Inquiry entity), Terms & Conditions, and a dashboard-style analysis of the
    Farmer's own progress — accepted as covering: volume trend, average
    Fat%/SNF% quality trend, and monthly earnings trend over time.

- **Entity Name:** Inquiry _(updated per your clarifications)_
  - **Core Attributes:** Farmer ID, Collection Center ID (inherited from the
    submitting Farmer's registered center), inquiry text/category, submission
    timestamp, status, **reply text, reply timestamp**.
  - **Behaviors:** Submitted via Farmer Portal; saved to the database; visible
    **only** to the Collection Center Admin(s) of the Farmer's own registered
    Collection Center (Invariant 6). When an Admin submits a reply, the reply
    text is persisted in the database **and** dispatched to the Farmer as an
    **SMS** (regardless of phone type — mirrors the SMS Receipt principle: the
    Farmer should never need a smartphone to receive it). If the Farmer has
    Farmer Portal access, the reply is also viewable there, alongside the
    original Inquiry.

- **Entity Name:** Data Subject Request _(new — ASSUMPTION, flagged for owner
  confirmation; ADR-0015 D5, SRS B.11, TBD-37)_
  - **Core Attributes:** Farmer ID, request type (`ACCESS` or `ERASURE`),
    status (`OPEN` or `FULFILLED`), received timestamp, due timestamp (received
    plus 21 days, Constraint 3), resolved timestamp, the Collection Center
    Staff/Admin who logged it, the Collection Center Admin who fulfilled it.
  - **Behaviors:** Logged by a Collection Center Staff/Admin on behalf of a
    Farmer of their own Collection Center; fulfilled by a Collection Center
    Admin. "Overdue" is derived, not stored (strictly after the due timestamp).
    Fulfilling an `ACCESS` request returns the Farmer's own data, Ledger entries
    included, and can be repeated; fulfilling an `ERASURE` request pseudonymises
    the Farmer's personal fields and keeps the Ledger, Milk Intake Records and
    Disbursements (ADR-0015 D3, D13 to D15; TBD-33 still open).

---

## 3. Enterprise Business Rules (The "Paper & Pencil" Rules)

- **Rule 1 — NF Formula (confirmed, from Proposal; naming clarified in
  Section 0):**
  `NF = (0.25 × LR) + (0.22 × Fat%) + 0.72`
  Must be implemented with financial-grade decimal precision (no floating-point
  rounding errors) — a business requirement, not just an implementation detail.
  Per Section 0, "E.F.U." is not this formula's output — it is the name of the
  Rule 3 pricing technique.

- **Rule 2a — Payout depends on compositional quality, not volume alone
  (confirmed, from Research Note):** Compensation is driven by Fat% and SNF%,
  not liters delivered alone.

- **Rule 2b — SNF Formula (added this version, per your request for "the best
  formula"):** The industry-standard **ISI (Bureau of Indian Standards) formula**
  is recommended, since it is the most widely cited standard formula for
  deriving SNF from CLR and Fat%, and its structure closely parallels the NF
  formula your Proposal already uses:

  `SNF% = (CLR ÷ 4) + (0.22 × Fat%) + 0.72`

  where CLR = Corrected Lactometer Reading, Fat% = Gerber test result.

  **Please note:**
  - This is the standard **ISI formula**, not a Sri Lanka DAPH-specific
    published formula (no DAPH-specific SNF formula appears in either source
    document). Treat it as a strong, defensible placeholder — the kind that's
    "correct enough to build and test against," not necessarily what DAPH's
    own circular says. If you can get DAPH's actual SNF circular, swap the
    constants only — the shape of the formula (CLR/4 + coefficient×Fat + constant)
    is standard enough to keep.
  - It requires **CLR** (corrected for temperature), not raw LR. Your NF formula
    (Rule 1) uses "LR" without stating whether it's already corrected. This is
    still an open question: confirm whether your Proposal's "LR" is actually
    already a CLR, or whether temperature correction is a separate step neither
    document currently describes.
  - This formula uses the **same 0.22 and 0.72 constants** as your Rule 1 NF
    formula, which is a plausible sign that "NF" in your Proposal may in fact
    already partially encode an SNF-like calculation. This strengthens the
    Section 0 ambiguity around NF vs. E.F.U. vs. SNF — worth double-checking
    with your supervisor before Step 1.1 (SRS).

- **Rule 3 — Double-axis / "Equivalent Fat Unit" pricing matrix (structure
  confirmed, values are environment-configurable per your request):** This is
  the technique your Research Note refers to as "E.F.U. pricing" — see Section
  0's resolution of the NF/E.F.U./SNF naming question.

  Final payout is computed by applying a **base rate** to the milk volume,
  then adjusting by both Fat% and SNF% tiers, rather than a flat per-liter rate.
  Structure:

  ```
  payout = volume_liters × base_rate_per_liter
           × fat_multiplier(fat_percent)
           × snf_multiplier(snf_percent)
  ```

  **Environment variables (example placeholder values only — replace with real
  DAPH/cooperative rates after development, without changing the logic):**

  ```
  # Base rate
  PRICING_BASE_RATE_PER_LITER=90.00        # LKR, example placeholder

  # Fat% tiers (example placeholder structure — adjust count/values freely)
  PRICING_FAT_TIER_0_MIN=0.0
  PRICING_FAT_TIER_0_MULTIPLIER=0.90
  PRICING_FAT_TIER_1_MIN=3.0
  PRICING_FAT_TIER_1_MULTIPLIER=0.95
  PRICING_FAT_TIER_2_MIN=3.5
  PRICING_FAT_TIER_2_MULTIPLIER=1.00
  PRICING_FAT_TIER_3_MIN=4.0
  PRICING_FAT_TIER_3_MULTIPLIER=1.08

  # SNF% tiers (example placeholder structure — adjust count/values freely)
  PRICING_SNF_TIER_0_MIN=0.0
  PRICING_SNF_TIER_0_MULTIPLIER=0.90
  PRICING_SNF_TIER_1_MIN=8.0
  PRICING_SNF_TIER_1_MULTIPLIER=0.97
  PRICING_SNF_TIER_2_MIN=8.5
  PRICING_SNF_TIER_2_MULTIPLIER=1.00
  PRICING_SNF_TIER_3_MIN=9.0
  PRICING_SNF_TIER_3_MULTIPLIER=1.05
  ```

  ⚠️ **These numeric values are entirely illustrative placeholders** — chosen
  only to exercise the tier logic in code/tests, not sourced from any DAPH
  circular. The real base rate and tier boundaries/multipliers must come from
  DAPH's actual published rate table before this goes to production.

  D2 (TBD-02 assumption): each axis must include a baseline tier with minimum 0
  so every valid Fat% and SNF% resolves to a tier.

- **Rule 4 — SMS Receipt triggered per Intake, not batched (confirmed):** Every
  Milk Intake Record generates an itemized SMS Receipt immediately.

- **Rule 5 — Disbursement cadence, dual-method requirement, and confirmation
  step (updated per your clarifications):**
  - Disbursements occur on a **weekly or monthly** cycle (cooperative's choice,
    should be a per-Collection-Center configurable setting, not hardcoded).
  - **Two payment methods must both be supported:**
    - **Bank Disbursement:** Used only if the Farmer has bank account details on
      file. Collection Center Admin sends funds manually via their own online
      banking platform or CRM machine (e.g. BOC Online) **outside the system**.
    - **Cash Disbursement:** Used if the Farmer has no bank account on file.
      Collection Center Admin pays cash directly.
  - **Mandatory confirmation step (clarified this version):** regardless of
    method, after the money has been sent/handed over externally, the Admin
    must upload a Proof of Payment (PDF or photo) to LactoLedger. This upload is
    what moves the Disbursement from `INITIATED` to `CONFIRMED` and is the only
    trigger that reduces the Farmer's Ledger balance (see updated Disbursement
    entity and Invariant 5).
  - **In both cases, LactoLedger does not move money itself** — it only records
    the Disbursement lifecycle and requires Proof of Payment before the Ledger
    balance is reduced. This is a deliberate scope boundary: no payment gateway
    integration is implied by this rule (consistent with the Proposal's
    original scope, which did not include fund transfer).
  - See Section 0's discussion of Disbursement confirmation vs. refund for the
    reasoning behind this interpretation.

- **Rule 6 — Inquiry reply delivery (added per your clarification):** When a
  Collection Center Admin replies to a Farmer's Inquiry, the reply must be
  delivered to the Farmer via SMS (regardless of phone type) and persisted in
  the database. A Farmer with Farmer Portal access can additionally view the
  reply there. This mirrors Rule 4 (SMS Receipt) in principle: no Farmer should
  need a smartphone to receive essential communication from their Collection
  Center.

- **Rule 7 — Disbursement correction/reversal (accepted):**

  Standard financial-ledger practice for handling mistaken entries is the
  **compensating entry** pattern: a `CONFIRMED` Disbursement is never edited or
  deleted in place, since that would destroy the audit trail your entire
  system exists to create (see Constraint on immutability implied throughout
  this document). Instead:
  1. A `CONFIRMED` Disbursement can be marked `DISPUTED`/`FLAGGED` by a
     Collection Center Admin, with a reason (e.g. wrong amount, wrong Farmer).
  2. A **Reversal Disbursement** is created: a negative-effect entry (it negates
     the original's effect on the balance; the Ledger entry itself is a positive increase) that
     re-increases the Farmer's Ledger balance by the original Disbursement's
     amount, referencing the original Disbursement's ID. This also requires its
     own Proof of Payment/justification (e.g. a note or approval record) before
     it takes effect — mirroring Invariant 5's principle that nothing reduces
     or restores the Ledger without evidence.
  3. If a corrected Disbursement is then needed (e.g. the right amount to the
     right Farmer), a **new** Disbursement is created through the normal
     `INITIATED → CONFIRMED` lifecycle — it is never a resurrection of the
     original.
  4. The original `CONFIRMED` Disbursement record is retained permanently,
     linked to its Reversal, so the full history (original mistake, reversal,
     correction) remains visible for audit — this is the same anti-corruption
     principle driving the entire project (Research Note's core complaint was
     that paper ledgers allow silent, undetectable correction).

  This is based on standard accounting practice (compensating/reversing
  entries) rather than something either source document specifies, and you've
  accepted it as the project's approach. One open design question remains:
  whether a Reversal should require approval from someone above the initiating
  Admin (e.g. a supervisor role), since as written any Admin could reverse
  their own mistake unchecked.

---

## 4. System Invariants (Updated — Property Testing Formalization)

> **Step 1.4 note:** Restated below in "for all inputs" form per the Property
> Testing lens. Original numbering preserved; phrasing tightened for direct
> use as jqwik/fast-check property statements.

- **Invariant 1 (Established):** _For any_ Milk Intake Record with valid
  LR/CLR and Fat% inputs, the computed NF (Rule 1) and SNF (Rule 2b) values
  must be a pure, deterministic function of that record's own LR/CLR and
  Fat% — repeated computation on identical inputs must yield an identical
  result, and no code path may write a manually-overridden NF/SNF value
  without an accompanying, auditable override record.

- **Invariant 2 (Established):** _For any_ sequence of Ledger-affecting
  events applied to a Farmer's Ledger, the balance changes **if and only if**
  the event is one of (a) a Milk Intake Record creation (increase), (b) a
  Disbursement transitioning into `CONFIRMED` state with a Proof of Payment
  attached (decrease), or (c) a Reversal Disbursement taking effect (increase by
  exactly the original Disbursement's amount, Rule 7 item 2; project owner
  decision, Stage 3) — no other event type may alter the balance, under any
  ordering or interleaving of events.

- **Invariant 3 (Established):** _For any_ Milk Intake Record created, exactly
  one SMS Receipt event must be emitted — never zero, never more than one,
  and never deferred into a batch.

- **Invariant 4 (Established):** _For any_ sequence of Intake and Disbursement
  events applied in any order, the resulting Ledger balance must satisfy
  `balance ≥ 0` at every intermediate state, not just at the end — and any
  attempted Disbursement whose amount would drive the balance below 0 must be
  rejected at creation time, never merely flagged after the fact.

- **Invariant 5 (Established):** _For any_ Disbursement, its Ledger-reducing
  effect must be applied on exactly one transition: `PROOF_UPLOADED →
CONFIRMED`. The balance must be provably unchanged while the Disbursement is
  in `INITIATED` or `PROOF_UPLOADED` state, for all reorderings of concurrent
  Disbursement/Intake events.

- **Invariant 6 (Established):** _For any_ Collection Center Admin A affiliated
  with Center X, and any Inquiry submitted by a Farmer registered to Center Y
  where X ≠ Y, A's query/authorization layer must return zero visibility into
  that Inquiry — enforced as a data-access boundary, not a UI-layer filter,
  for all Admin/Inquiry pairings.

### New Invariants — Suggested, needs confirmation

- **Invariant 7 (Suggested):** _For any_ Reversal Disbursement, the Farmer's
  Ledger balance after the Reversal is applied must equal the balance
  immediately before the original `CONFIRMED` Disbursement was applied, plus
  any subsequent unrelated Intake/Disbursement activity — i.e., a Reversal's
  effect must be exactly the additive inverse of the original Disbursement
  amount, no more, no less. _(Grounded in Rule 7, item 2.)_

- **Invariant 8 (Suggested):** _For any_ `CONFIRMED` Disbursement, once
  created, its core fields (Farmer ID, amount, method, date) must never be
  mutated in place — the only permitted state changes afterward are marking
  it `DISPUTED`/`FLAGGED` and linking a Reversal Disbursement to it. _(Grounded
  in Rule 7, item 1 and the audit-trail rationale in Section 0.)_

- **Invariant 9 (Suggested):** _For any_ Farmer Portal dashboard analytics
  computation, the output must be derivable solely from that Farmer's own
  Intake/Disbursement history — never joined against another Farmer's records
  or aggregated across Farmers. _(Grounded in Entity: Farmer Portal Session,
  and Constraint 8a's data-weaponization concern.)_

### Blocked pending open items

- **Rule 2b / CLR ambiguity — Blocked pending confirmation of whether
  Proposal's "LR" is already a CLR.** A property test can verify the SNF
  formula's mathematical shape now (`SNF% = (CLR/4) + 0.22×Fat% + 0.72` is
  monotonic in CLR and Fat%, deterministic, reproducible) but **cannot** yet
  assert correctness of SNF against real-world Fat/CLR sample pairs, since it
  is unknown whether a temperature-correction step must run before this
  formula is applied.

- **Rule 3 / placeholder pricing tiers — Blocked pending real DAPH base-rate
  and tier data.** A property test can verify now that `payout` is
  monotonically non-decreasing in `fat_multiplier` and `snf_multiplier` for
  fixed volume, and that tier boundaries partition the input space without
  gaps or overlaps. It **cannot** yet assert the payout value itself is
  DAPH-compliant, since `PRICING_BASE_RATE_PER_LITER` and all tier
  thresholds/multipliers are illustrative placeholders.

- **Rule 7 / Reversal approval — Blocked pending decision on whether a
  Reversal requires supervisor-level approval above the initiating Admin.**
  Invariant 7/8 above can be tested as written (self-approved Reversal), but
  if approval is added, a new invariant ("no Reversal may reach an
  effect-applying state without a second, distinct approver identity") will
  need to be appended and Invariant 8's state-machine will need an extra
  state.

---

## 5. Cross-Cutting Constraints

- **Constraint 1 — PDPA (Personal Data Protection Act, No. 9 of 2022)** governs
  all Farmer PII and financial data, including newly-added bank account details
  and Proof of Payment images — these are financial PII and must be held to the
  same encryption/access standards as existing Ledger data.
- **Constraint 2 — Non-digital consent capture:** Physical signature at
  Collection Center registration, digitally logged and timestamped.
- **Constraint 3 — Data Subject Rights response window:** 21-day mandated
  response window for access/erasure requests.
- **Constraint 4 — Encryption mandates:** AES-256 at rest, HTTPS/TLS in
  transit — now explicitly including bank account numbers and uploaded Proof of
  Payment files, which are more sensitive than the original scope's SMS/ledger
  data and deserve explicit mention rather than assumed coverage.
- _Note on Constraints 2 to 4 (ASSUMPTION, ADR-0015; D2 and `erased_at` accepted by the owner 2026-10-26):_
  the consent flag and consent timestamp are kept in plaintext because the
  database consistency CHECK and the consent gate depend on them (D2); they
  hold no identity content beyond the Farmer ID. Separately, Constraint 3
  (erasure within 21 days) is in tension with permanent retention of the
  Ledger and Disbursement history (Invariant 5, Rule 7): the build
  pseudonymises the Farmer's personal fields and keeps the financial rows
  (D3, SRS TBD-33 option (b), still open). Proof of Payment files are not
  covered by that erasure. To be checked with whoever advises on the PDPA.
  Also recorded in ADR-0015 D19 and D20 (ASSUMPTION): a Farmer's contact
  details, bank name and account holder name are encrypted at rest like the
  mobile number and the bank account number, and an erased Farmer can no
  longer be edited or paid (existing Disbursements can still be confirmed,
  flagged and reversed).
- **Constraint 5 — DPO trigger condition:** Not required for solo-developer
  pilot; required at national scale.
- **Constraint 6 — Third-party SMS cost/rate:** textit.biz; the per-SMS rate is to be
  confirmed (ADR-0017). The earlier ~LKR 0.90 figure was the Notify.lk basic plan.
- **Constraint 7 — SMS latency target:** Under 5 seconds (SMART validation
  metric).
- **Constraint 8 — Data minimization principle:** Collect only what's necessary
  for payment calculation, to avoid enabling algorithmic profiling — now also
  relevant to the Farmer Portal dashboard/analysis feature (Constraint 8a
  below) and to bank account data (collect only what's needed to execute a
  transfer reference, not a full banking profile).
- **Constraint 8a (new — flagging as my own suggestion):** If the Farmer Portal
  dashboard shows "analysis of their progress," this analytics feature should
  itself respect Constraint 8 — i.e., it should show the Farmer their own data
  back to them, not become a vector for the same "data weaponization" risk the
  Research Note explicitly warns about if such analysis were ever repurposed
  for cross-farmer profiling by Aggregator Management.

---

## 6. Quality Lenses

### 6a. CRAP Score Limit

- **Threshold:** No function/method may exceed a **CRAP score of 5**
  (`complexity² × (1 − coverage)³ + complexity`, per the Phase 1 reference).
  A function scoring above 5 must be broken up before merge, not merely
  covered with more tests.
- **Highest-risk areas — mandatory scrutiny:**
  - The **pricing engine** (Rules 1–3: NF, SNF, and the Fat/SNF tiered payout
    calculation) — this is the most branch-heavy logic in the system
    (multiple tier lookups × two independent axes) and the single place where
    an AI-generated implementation is most likely to produce a large,
    low-coverage, high-complexity function.
  - The **Disbursement lifecycle** (Rules 5, 7: `INITIATED → PROOF_UPLOADED →
CONFIRMED`, plus `DISPUTED`/`FLAGGED` and Reversal creation) — the state
    machine plus dual-method (bank/cash) branching is a second high-CRAP
    risk zone.

### 6b. Mutation Score Indicator (MSI)

- **Target:** Backend test suite MSI **> 80%**, measured via PIT (Java/Spring
  Boot) or an equivalent mutation-testing tool integrated into CI.
- Coverage percentage alone is not an acceptable substitute — a test suite
  with 100% line coverage but MSI below this threshold on the pricing engine
  or Ledger/Disbursement modules must be treated as a failing gate, not a
  passing one.

### 6c. Property-Based Testing Requirement

- **Backend (Java/Spring Boot):** Use **jqwik** (preferred) or **vavr-test**
  to implement Invariants 1–6 (Established above) as executable properties
  against the pricing engine (Rules 1–3) and Ledger/Disbursement logic (Rules
  5, 7). Each property test must generate inputs across the full domain (not
  hand-picked examples) — e.g. LR/CLR and Fat% generated across realistic
  ranges including boundary values at tier thresholds.
- **Frontend (React PWA, if any pricing/business logic is duplicated for
  offline-first UX):** Use **fast-check** to test the same properties against
  any client-side calculation — see 6d below for why this duplication should
  be avoided rather than merely tested.
- Confirmed: the properties under test are Invariants 1–6 (Established) plus,
  once resolved, Invariants 7–9 (Suggested) and the blocked-item tests listed
  above in their currently-testable (shape-only) form.

### 6d. DRY / Knowledge Duplication Rule

- The **NF/SNF/pricing formulas (Rules 1–3)** must be implemented in
  **exactly one backend module** (e.g. a single `PricingEngine` service).
  They must **never** be reimplemented, approximated, or partially
  duplicated into the React PWA's offline-first (IndexedDB) validation or
  preview logic, even for UX purposes such as showing an estimated payout
  before sync — any client-side preview must either call the backend or be
  explicitly labeled as a non-authoritative estimate with a materially
  simplified, clearly-distinct calculation path.
- The **Ledger balance-mutation rules (Invariants 2, 4, 5)** must be enforced
  in **exactly one place** — a single Ledger-mutation service/module — and
  must **never** be re-implemented per entry point. Concretely: the PWA
  intake flow, the Disbursement confirmation flow, and the Reversal flow must
  all route through the same balance-mutation code path; none may contain
  its own inline balance arithmetic or its own negative-balance check.

---

### Note

Every future AI agent in this project (SRS generation, Gherkin drafting, UML,
coding, code review) should be fed this file as context. If a new business rule
surfaces mid-project, this file gets updated and re-committed — never patched
silently only inside a prompt.
