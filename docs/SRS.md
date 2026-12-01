# Software Requirements Specification

# LactoLedger: An Automated Supply Chain Ledger for Rural Dairy Information Systems

---

## Document Metadata

| Field                  | Value                                                                  |
| ---------------------- | ---------------------------------------------------------------------- |
| **Project Name**       | LactoLedger                                                            |
| **Document Version**   | 0.1 — Draft                                                            |
| **Date**               | 2026-07-27                                                             |
| **Prepared By**        | Yapahu Gedara Prageeth Chamara Thilakarathna (E288549)                 |
| **Organization**       | ESOFT Metro Campus / London Metropolitan University                    |
| **Methodology**        | Agile for the Solo Developer (Kanban, strict WIP limit of 1)           |
| **Sprint / Iteration** | Phase 1 — Specification & Behavior (SRS drafting, iterative)           |
| **Standard Followed**  | IEEE Std 830-1998 — IEEE Recommended Practice for SRS                  |
| **Status**             | Draft — Under Iterative Generation (Section 1–2 of 6, plus Appendices) |

---

## Revision History

| Version | Date       | Author                 | Description of Change                                                                                          |
| ------- | ---------- | ---------------------- | -------------------------------------------------------------------------------------------------------------- |
| 0.1     | 2026-07-27 | Y.G.P.C. Thilakarathna | Initial draft of §1 and §2, generated from knowledge_base.md, Project Proposal E288549, and Deep Research Note |
| 0.2     | 2026-11-29 | Y.G.P.C. Thilakarathna | Stage 4: SMS gateway named as textit.biz (ADR-0017); Appendix F test evidence added; stray AUTH.4 row moved; TBD-24 wording; UAT script added (docs/uat-script.md) |
| 0.3     | 2026-11-29 | Y.G.P.C. Thilakarathna | Hosting changed from DigitalOcean to a Microsoft Azure VM with self-hosted MySQL (infra repo ADR-001, ADR-002): §2.4, REQ-NF-SCAL-6.1, §5.7 Portability; no requirement weakened |
| 0.4     | 2026-12-01 | Y.G.P.C. Thilakarathna | `GET /api/v1/disbursements` and `GET /api/v1/disbursements/:id` added as an assumed contract (TBD-39, ADR-0021); no new requirement |
| 0.5     | 2026-12-01 | Y.G.P.C. Thilakarathna | `POST /api/v1/disbursements` requires an `Idempotency-Key` (201 new, 200 replay, 409 conflict); Appendix B.13 added; TBD-32 and TBD-24 updated (ADR-0022); no new requirement |

---

## Document Conventions & Priority Tagging System

This document observes the following conventions throughout. All requirement statements must be tagged with one of the three priority levels defined below. Priority is assigned at the time of requirement elicitation and reviewed at each sprint planning session.

| Tag          | Meaning                                                                                                                                                          | Development Impact                                                    |
| ------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------- |
| **[High]**   | Requirement is critical to core system operation. Must be implemented and verified within the current sprint. Failure to satisfy constitutes a delivery blocker. | Non-negotiable for MVP                                                |
| **[Medium]** | Requirement is significant to operational completeness but may be deferred to a subsequent iteration without immediate functional regression.                    | Target for current sprint; deferral requires documented justification |
| **[Low]**    | Requirement is desirable for system polish, reporting enrichment, or future extensibility. Subject to available sprint capacity.                                 | Backlogged if capacity is insufficient                                |

**Requirement Identifier Conventions:**

- Functional Requirements: `REQ-FUNC-<ComponentID>.<SequenceNumber>` (e.g., `REQ-FUNC-AUTH.1`)
- Non-Functional Requirements: `REQ-NF-<Category>.<SequenceNumber>` (e.g., `REQ-NF-PERF.1`)
- Use Case Identifiers: `UC-<nn>` (e.g., `UC-01`)
- The term "the system" refers exclusively to **LactoLedger** in its entirety unless otherwise qualified.

---

## Table of Contents

1. [Introduction](#1-introduction)
   - 1.1 [Purpose](#11-purpose)
   - 1.2 [Document Conventions](#12-document-conventions)
   - 1.3 [Intended Audience and Reading Suggestions](#13-intended-audience-and-reading-suggestions)
   - 1.4 [Product Scope](#14-product-scope)
   - 1.5 [References](#15-references)
2. [Overall Description](#2-overall-description)
   - 2.1 [Product Perspective](#21-product-perspective)
   - 2.2 [Product Functions](#22-product-functions)
   - 2.3 [User Classes and Characteristics](#23-user-classes-and-characteristics)
   - 2.4 [Operating Environment](#24-operating-environment)
   - 2.5 [Design and Implementation Constraints](#25-design-and-implementation-constraints)
   - 2.6 [User Documentation](#26-user-documentation)
   - 2.7 [Assumptions and Dependencies](#27-assumptions-and-dependencies)
   - 2.8 [Business Rules & Invariants](#28-business-rules--invariants)
3. [System Features — Functional Requirements](#3-system-features--functional-requirements)
   - 3.1 [Component / Epic 1: Authentication & RBAC](#31-component--epic-1-authentication--rbac)
   - 3.2 [Component / Epic 2: Farmer & Collection Center Management](#32-component--epic-2-farmer--collection-center-management)
   - 3.3 [Component / Epic 3: Milk Intake & Pricing Engine](#33-component--epic-3-milk-intake--pricing-engine)
   - 3.4 [Component / Epic 4: Ledger Management](#34-component--epic-4-ledger-management)
   - 3.5 [Component / Epic 5: SMS Receipt & Notification Service](#35-component--epic-5-sms-receipt--notification-service)
   - 3.6 [Component / Epic 6: Disbursement Lifecycle](#36-component--epic-6-disbursement-lifecycle)
   - 3.7 [Component / Epic 7: Farmer Portal & Inquiry Management](#37-component--epic-7-farmer-portal--inquiry-management)
   - 3.8 [Component / Epic 8: PDPA Compliance & Data Subject Rights](#38-component--epic-8-pdpa-compliance--data-subject-rights)
4. [External Interface Requirements](#4-external-interface-requirements)
   - 4.1 [User Interfaces](#41-user-interfaces)
   - 4.2 [Hardware Interfaces](#42-hardware-interfaces)
   - 4.3 [Software Interfaces & API Contracts](#43-software-interfaces--api-contracts)
   - 4.4 [Communications Interfaces](#44-communications-interfaces)
5. [Non-Functional Requirements](#5-non-functional-requirements)
   - 5.1 [Performance Requirements](#51-performance-requirements)
   - 5.2 [Safety Requirements](#52-safety-requirements)
   - 5.3 [Security Requirements](#53-security-requirements)
   - 5.4 [Usability Requirements](#54-usability-requirements)
   - 5.5 [Reliability & Maintainability Requirements](#55-reliability--maintainability-requirements)
   - 5.6 [Scalability Requirements](#56-scalability-requirements)
   - 5.7 [Software Quality Attributes](#57-software-quality-attributes)
6. [Appendices](#6-appendices)
   - [Appendix A: Glossary of Terms](#appendix-a-glossary-of-terms)
   - [Appendix B: Database Schema](#appendix-b-database-schema)
   - [Appendix C: Algorithmic Specifications](#appendix-c-algorithmic-specifications)
   - [Appendix D: Analysis Models (UML)](#appendix-d-analysis-models-uml)
   - [Appendix E: User Interface Wireframes](#appendix-e-user-interface-wireframes)
   - [Appendix F: Requirement Traceability Matrix](#appendix-f-requirement-traceability-matrix)
   - [Appendix G: To Be Determined (TBD) List](#appendix-g-to-be-determined-tbd-list)

---

## 1. Introduction

### 1.1 Purpose

This SRS defines the complete functional and non-functional requirements for **LactoLedger**, Version 0.1 (Draft), an automated supply chain ledger and SMS-based verification system for rural dairy cooperatives in Sri Lanka. It serves as the contractual baseline artifact governing the system's design, implementation, integration, and testing activities throughout the solo-developer, part-time academic build described in Project Proposal E288549 and its accompanying 10-month development timeline.

This document covers the **entire system scope as defined in the Project Proposal's Objectives and Deliverables**: the React Progressive Web Application (PWA) for Collection Center Staff/Admin, the Spring Boot REST API backend (including the Pricing Engine and Ledger), the textit.biz SMS integration, and the Farmer Portal. It does **not** yet cover the Agentic AI chatbot module described in the Deep Research Note's Phase 2/Month 6 timeline — that capability is not present in knowledge_base.md's Core Entities or Enterprise Business Rules, and is therefore treated as **out of scope for this SRS version** pending a future knowledge_base.md update (see §1.4 Explicit Out-of-Scope Items, and Appendix G).

### 1.2 Document Conventions

- Priority tags: See the Priority Tagging System table above.
- Requirement IDs: See the Requirement Identifier Conventions above.
- Higher-level requirement priorities are **not** automatically inherited by child requirements; each individual requirement statement (in §3, generated in later prompts) carries its own explicit priority tag.
- **Ubiquitous Language enforcement:** This document uses the exact terms defined in knowledge*base.md §1 (Glossary) throughout — \_Farmer*, _Collection Center_, _Collection Center Staff/Admin_, _Milk Intake Record_, _Ledger_, _Disbursement_, _SMS Receipt_, _Farmer Portal_, _Farmer Portal Session_, _Inquiry_, _Proof of Payment_, _Aggregator Management_. Synonyms explicitly excluded by knowledge_base.md (e.g., "User," "Account," "Wallet," "Depot," "Transaction," "Notification" used generically) are never substituted, anywhere in this SRS.
- **TBD markers:** Any item flagged `[TBD — see Appendix G]` in this document represents a genuine open question inherited from knowledge_base.md §0 or surfaced during drafting — it is not a placeholder awaiting cosmetic detail, and must not be silently resolved by any AI agent working on a later section.

### 1.3 Intended Audience and Reading Suggestions

| Reader Type                                             | Recommended Sections              | Purpose                                                                                                            |
| ------------------------------------------------------- | --------------------------------- | ------------------------------------------------------------------------------------------------------------------ |
| Academic Supervisor (Ms. Induni Jayathilaka) / Reviewer | All sections                      | Evaluate IEEE 830 compliance and requirement completeness against the approved Project Proposal                    |
| Solo Developer (Y.G.P.C. Thilakarathna) — Backend       | §2.8, §3, §4.3, §5, Appendix B, C | Pricing Engine, Ledger, Disbursement business logic, schema, and API design                                        |
| Solo Developer — Frontend (React PWA)                   | §2.3, §3, §4.1, §4.3, Appendix E  | UI surface, offline-first behavior, and API contract reference                                                     |
| Future Maintainer / Handover Reader                     | All sections                      | Architectural context and onboarding, given the solo-developer, multi-thread planning process behind this document |
| Viva Examination Panel                                  | §1.4, §2.8, §5.7, Appendix F      | Assess SMART alignment, quality-lens rigor, and traceability                                                       |

### 1.4 Product Scope

**System Name:** LactoLedger

**Problem Statement:** Rural milk collection centres in Sri Lanka currently record daily intake volumes, Fat%/SNF quality readings, and financial payouts in manual paper ledgers. This creates arithmetic error risk, opaque quality-based deductions, delayed payments, and an absence of tamper-evident records — driving income instability and trust deficits for over 349,000 smallholder dairy farmers. LactoLedger digitises the intake ledger, automates the Fat/SNF-based pricing calculation, and delivers instant SMS receipts and disbursement confirmations without requiring the farmer to own a smartphone.

**Primary Scope Boundaries:**

- Secure multi-role authentication and RBAC across three user tiers: Farmer, Collection Center Staff/Admin, Aggregator Management
- Farmer and Collection Center registration and management, including non-digital consent capture
- Milk Intake Record creation with automated NF (Rule 1) and SNF (Rule 2b) computation
- Double-axis (Fat%/SNF%) tiered payout calculation (Rule 3)
- Non-negative, append-only Ledger balance management
- Instant, per-Intake SMS Receipt dispatch via textit.biz (Rule 4)
- Dual-method (Bank/Cash) Disbursement lifecycle with mandatory Proof of Payment, including Reversal/compensating-entry handling (Rules 5, 7)
- Farmer Portal (smartphone-only, optional) for receipt history, profile, dashboard analytics, and Inquiry submission
- Inquiry management scoped to a Farmer's own registered Collection Center (Rule 6, Invariant 6)
- PDPA (Act No. 9 of 2022) compliance: encryption, consent, and Data Subject Rights handling

**Explicit Out-of-Scope Items (This Sprint / Release):**

- The Agentic AI chatbot / natural-language balance-inquiry module described in the Deep Research Note (Phase 2, Month 6) — not present in knowledge_base.md's Core Entities or Rules; deferred pending a knowledge_base.md update `[TBD — see Appendix G]`
- Any direct payment-gateway integration or in-system movement of funds — Rule 5 explicitly states LactoLedger does not move money itself, only records the Disbursement lifecycle
- Native mobile applications (the system is PWA-only per the Proposal's Resource Requirements)
- Multi-language (Sinhala/Tamil) UI localisation — referenced only as an SMS-content capability of Notify.lk (Notify.lk, since replaced by textit.biz, ADR-0017) in the Deep Research Note, not as an application-wide i18n requirement in knowledge_base.md
- Appointment of a Data Protection Officer — Constraint 5 explicitly states this is not required at solo-developer pilot scale

### 1.5 References

| #    | Title                                                                                   | Author / Source                                                             | Version / Date        | Location / URL                                                     |
| ---- | --------------------------------------------------------------------------------------- | --------------------------------------------------------------------------- | --------------------- | ------------------------------------------------------------------ |
| [1]  | IEEE Std 830-1998: Recommended Practice for SRS                                         | IEEE Standards Association                                                  | 1998                  | [Standard reference]                                               |
| [2]  | LactoLedger Project Proposal (E288549)                                                  | Y.G.P.C. Thilakarathna, ESOFT Metro Campus / London Metropolitan University | Submitted 30 May 2026 | Project*Proposal*-\_E288549.pdf                                    |
| [3]  | Automating Supply Chain Ledgers in Rural Dairy Information Systems (Deep Research Note) | Y.G.P.C. Thilakarathna (research compilation)                               | 2026                  | LactoLedger_research_note.pdf                                      |
| [4]  | knowledge_base.md — Pre-coding Research Artifact (Architectural Memory)                 | Y.G.P.C. Thilakarathna (project owner)                                      | Phase 0, Step 0.6     | ./docs/knowledge_base.md                                           |
| [5]  | Personal Data Protection Act, No. 9 of 2022 (PDPA)                                      | Parliament of Sri Lanka                                                     | 2022                  | https://www.parliament.lk/uploads/acts/gbills/english/6242.pdf     |
| [6]  | textit.biz SMS Gateway: API Documentation | textit.biz | 2026 | https://textit.biz |
| [7]  | Department of Animal Production and Health (DAPH) Dairy Industry Statistics 2023–2024   | DAPH Sri Lanka                                                              | 2024                  | https://daph.gov.lk                                                |
| [8]  | React.js Documentation                                                                  | Meta / React Team                                                           | Current               | https://react.dev                                                  |
| [9]  | Spring Boot Reference Documentation                                                     | VMware / Spring Team                                                        | Current               | https://spring.io/projects/spring-boot                             |
| [10] | MySQL 8.0 Reference Manual                                                              | Oracle Corporation                                                          | 8.0                   | https://dev.mysql.com/doc/refman/8.0/en/                           |

---

## 2. Overall Description

### 2.1 Product Perspective

**Architectural Overview:**

> LactoLedger is a **new, self-contained product** replacing an existing manual (paper-based) process — it has no direct software predecessor. Per knowledge_base.md and the Project Proposal, the system is constructed as a **Modular Monolith transitioning toward an Event-Driven Architecture**, comprising: (1) **Client Layer** — a React Progressive Web Application (PWA) operating offline-first via IndexedDB and Service Workers for Collection Center Staff/Admin use, plus a separate Farmer Portal experience for smartphone-owning Farmers; (2) **Application/API Layer** — a Spring Boot REST API enforcing JWT-based authentication and Role-Based Access Control (RBAC), housing the Pricing Engine, Ledger Module, and Disbursement lifecycle logic; (3) **Data Tier** — a MySQL relational database with AES-256 encryption at rest for PII and financial data; (4) **Notification Layer** — an asynchronous, event-driven integration with the textit.biz SMS Gateway, decoupled from the main request thread via a domain event (e.g., a Milk-Intake-Recorded event) so that third-party API latency never blocks Intake processing. See Appendix D for the full architecture diagram.

**Predecessor / Related Systems:**

> LactoLedger has no direct software predecessor. It replaces the following manual processes described in the Deep Research Note: paper exercise-book logging of daily milk intake and Fat/SNF readings at rural collection centres, manual double-axis pricing-matrix arithmetic, and ad hoc/undocumented payout confirmation with no tamper-evident audit trail.

### 2.2 Product Functions

At a high level, LactoLedger performs the following major functional categories:

- **Authentication & RBAC:** Secure login, JWT token issuance, and role-based access control across the Farmer, Collection Center Staff/Admin, and Aggregator Management tiers.
- **Farmer & Collection Center Management:** Registration, profile management, non-digital consent capture, and administrative management of Collection Center Staff/Admin accounts.
- **Milk Intake & Pricing Engine:** Recording of Milk Intake Records and automated, financial-grade-precision computation of NF, SNF, and the double-axis Fat%/SNF% tiered payout.
- **Ledger Management:** Maintenance of each Farmer's cumulative, non-negative, append-only financial balance, driven solely by Intake increases and confirmed Disbursement decreases.
- **SMS Receipt & Notification Service:** Instantaneous, itemised SMS dispatch to Farmers upon every Milk Intake Record, and SMS dispatch of Inquiry replies.
- **Disbursement Lifecycle:** Dual-method (Bank/Cash) payout recording with a mandatory Proof-of-Payment-gated confirmation step, plus compensating-entry Reversal handling for corrections.
- **Farmer Portal & Inquiry Management:** Optional smartphone-based self-service access to receipt history, profile, dashboard analytics, and Inquiry submission — with Inquiry visibility strictly scoped to the Farmer's own registered Collection Center.
- **PDPA Compliance & Data Subject Rights:** Encryption, consent, data-minimization, and access/erasure-request handling in accordance with Sri Lanka's Personal Data Protection Act No. 9 of 2022.

### 2.3 User Classes and Characteristics

| User Class                        | Role Description                                                                                                                                                                                                                                | Technical Literacy                                                                                                                                                                                               | Access Scope                                                                                                                                                                        | Frequency of Use                         |
| --------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------- |
| **Farmer**                        | Rural smallholder dairy producer who delivers raw milk to a Collection Center. Receives SMS Receipts and (optionally, if smartphone-owning) uses the Farmer Portal to view receipt history, profile, dashboard analytics, and submit Inquiries. | Low to Moderate (rural computer literacy ~16.7% per the Deep Research Note) — SMS-only interaction assumed by default; Farmer Portal use assumes basic smartphone literacy only for the subset with smartphones. | SMS Receipts and Inquiry replies (all Farmers); Farmer Portal Session (smartphone-owning Farmers only) — read/submit access to own records only                                     | Daily (as milk is delivered)             |
| **Collection Center Staff/Admin** | Secondary user operating the PWA: records Milk Intake Records, manages Farmer bank/payment details, initiates and confirms Disbursements, replies to Inquiries scoped to their own Collection Center.                                           | Moderate — capable of basic software operation, data entry, and messaging apps.                                                                                                                                  | Full CRUD within own Collection Center's data scope (Farmers, Intakes, Disbursements, Inquiries); explicitly no visibility into another Collection Center's Inquiries (Invariant 6) | Daily                                    |
| **Aggregator Management**         | Tertiary user tier (MILCO, Nestlé, Pelwatte, DAPH officials, provincial directors) requiring macro-level dashboards and analytics across Collection Centers.                                                                                    | High — proficient with ERP systems, dashboards, and cloud-based analytics.                                                                                                                                       | Read-only, macro/aggregate-level access; distinct from and never merged with Collection Center Staff/Admin or Farmer Portal access                                                  | As needed (periodic reporting/oversight) |

### 2.4 Operating Environment

| Environment Layer                    | Specification                                                                                                                                                                     |
| ------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Server Runtime**                   | Java 21, Spring Boot (Modular Monolith), run in Docker on a single Microsoft Azure Linux VM |
| **Database Engine**                  | MySQL Community Edition, AES-256 encryption at rest for PII/financial data, self-hosted in a container on the same Azure VM (infra repo ADR-002: the infrastructure layer provides no encryption at rest and no automated backups; see TBD-37) |
| **Client (Collection Center Staff)** | React Progressive Web Application (PWA), offline-first via IndexedDB and Service Workers; target devices are Android tablets/smartphones per the Proposal's Hardware Requirements |
| **Client (Farmer Portal)**           | React PWA, smartphone-only, standard mobile browser                                                                                                                               |
| **Client (Farmer, non-Portal)**      | Basic feature phone, SMS-only — no application client required                                                                                                                    |
| **Client (Aggregator Management)**   | Web dashboard, standard evergreen desktop browser                                                                                                                                 |
| **Third-Party SMS Gateway**          | textit.biz REST API                                                                                                                                                               |
| **Deployment Target**                | Microsoft Azure (single Linux VM, Docker Compose), funded by Azure for Students credits. The original proposal target was DigitalOcean (~$21/month); see infra repo ADR-001. |
| **Version Control**                  | Git/GitHub                                                                                                                                                                        |

### 2.5 Design and Implementation Constraints

| Constraint Type                       | Constraint Description                                                                                                                                                                                                                                            |
| ------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Temporal**                          | The system is developed part-time across a 10-month solo-developer schedule (per the Deep Research Note's Sprint/Month timeline), culminating in a final-year Viva presentation.                                                                                  |
| **Technological Stack**               | Must adhere strictly to React (PWA, offline-first via IndexedDB/Service Workers) for the frontend, Spring Boot (Java 21) for the backend, and MySQL for the database, per Project Proposal E288549's Resource Requirements.                                       |
| **Architectural Pattern**             | Modular Monolith transitioning toward Event-Driven Architecture (asynchronous domain events for SMS dispatch) — never a pure microservices decomposition, which the Deep Research Note explicitly identifies as unnecessary DevOps overhead for a solo developer. |
| **Financial Arithmetic**              | All Rule 1 (NF), Rule 2b (SNF), and Rule 3 (payout) calculations must use financial-grade decimal precision (e.g., Java `BigDecimal`) — floating-point arithmetic is explicitly disallowed for these computations, per knowledge_base.md Rule 1.                  |
| **Security — PDPA (Constraint 1)**    | All Farmer PII and financial data — including bank account details and Proof of Payment files — must be encrypted at rest using AES-256 and in transit using HTTPS/TLS, per knowledge_base.md Constraint 4.                                                       |
| **Security — Authentication**         | System access is governed by JSON Web Tokens (JWT) implementing Role-Based Access Control (RBAC), per the Proposal and knowledge_base.md's Authentication & RBAC entity behaviors.                                                                                |
| **Consent Capture**                   | Non-digital Farmer consent must be captured via physical signature at Collection Center registration, then digitally logged and timestamped, per Constraint 2.                                                                                                    |
| **DRY / Knowledge Duplication**       | Per knowledge_base.md §6d: NF/SNF/pricing formulas (Rules 1–3) must be implemented in exactly one backend module; Ledger balance-mutation logic (Invariants 2, 4, 5) must be enforced in exactly one Ledger-mutation service, never duplicated per entry point.   |
| **Code Quality Gates**                | Per knowledge_base.md §6a/6b: no function may exceed a CRAP score of 5; backend test suite MSI must exceed 80% (see §5.7 for full treatment).                                                                                                                     |
| **Scope Boundary — No Fund Movement** | LactoLedger must never itself move money (no payment-gateway integration in this version) — it only records the Disbursement lifecycle and gates the Ledger decrease behind an uploaded Proof of Payment, per Rule 5.                                             |

### 2.6 User Documentation

| Document                                    | Format                    | Description                                                                                                                                    |
| ------------------------------------------- | ------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------- |
| Training Manual for Collection Center Staff | PDF                       | Concise operational guide for daily Intake entry, Disbursement initiation/confirmation, and Inquiry handling, per the Proposal's Deliverables. |
| Academic Dissertation                       | PDF                       | Comprehensive documentation of architecture, evaluation findings, and PDPA compliance, per the Proposal's Deliverables.                        |
| API Reference                               | Swagger/OpenAPI           | Endpoint documentation for the internal REST API (see §4.3).                                                                                   |
| README.md                                   | Markdown, repository root | Developer setup instructions for the solo-developer build environment.                                                                         |

### 2.7 Assumptions and Dependencies

**Assumptions:**

- It is assumed that Collection Center Staff/Admin have access to an Android tablet or smartphone for UAT and daily operation, per the Proposal's Hardware Requirements.
- It is assumed that intermittent cellular/internet connectivity is the normal operating condition at rural Collection Centers, justifying the offline-first PWA design (IndexedDB + Service Workers + background sync).
- It is assumed that the textit.biz SMS Gateway remains available and maintains its current REST API contract and a per-message price to be confirmed (ADR-0017) throughout development, per Constraint 6.
- It is assumed that the Proposal's "NF" formula and the industry-standard ISI SNF formula (Rule 2b) are usable as a defensible development baseline, pending confirmation of real DAPH-specific formulas and whether the Proposal's "LR" is already a Corrected Lactometer Reading `[TBD — see Appendix G]`.
- It is assumed that the illustrative pricing-tier values in Rule 3 (base rate, Fat%/SNF% tier thresholds and multipliers) are placeholders to be replaced with real DAPH/cooperative rates before production use `[TBD — see Appendix G]`.

**Dependencies:**

- The system depends on the textit.biz REST API for all SMS Receipt and Inquiry-reply dispatch (Rules 4, 6); if textit.biz becomes unavailable, SMS-dependent functional requirements are blocked pending gateway restoration.
- The Pricing Engine (Rules 1–3) and Ledger/Disbursement mutation logic (Invariants 2, 4, 5) are architecturally dependent on being implemented in single, non-duplicated backend modules, per the DRY constraint in §2.5 — any future feature (e.g., an offline payout preview) must route through these modules rather than reimplementing logic.
- The offline-first Farmer/Collection-Center-Staff PWA experience is dependent on IndexedDB and Service Worker browser support; client devices lacking this support are out of scope for the offline-first guarantee.
- Resolution of the four open items tracked in knowledge_base.md §0 (CLR-vs-LR ambiguity, placeholder DAPH pricing tiers, Rule 7 Reversal-approval question, real DAPH base-rate values) is a dependency for finalising Rule 2b, Rule 3, and Rule 7 into production-ready, DAPH-compliant logic — see Appendix G.

### 2.8 Business Rules & Invariants

> **⚙️ Agentic AI Context Note:** This section is populated directly from knowledge_base.md §3 (Enterprise Business Rules) and §4 (System Invariants). Every business rule below is traceable to its source section. Rules and Invariants marked **Blocked** are reproduced faithfully as open questions — they are not resolved or softened here.

**Enterprise Business Rules**

| Rule ID                                                             | Business Rule Statement                                                                                                                                                                                                                                                                                                                                                                                                                                                  | Source Reference                                                        | Implies Requirement(s)         |
| ------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ----------------------------------------------------------------------- | ------------------------------ |
| **BR-01 (Rule 1 — Established)**                                    | NF is computed as `NF = (0.25 × LR) + (0.22 × Fat%) + 0.72`, using financial-grade decimal precision (no floating-point rounding). "E.F.U." is the name of the BR-03 pricing technique, not this formula's output.                                                                                                                                                                                                                                                       | [Source: knowledge_base.md §3, Rule 1; §0]                              | [REQ-FUNC-PRICE.x — Prompt 4]  |
| **BR-02 (Rule 2a/2b — Established / Blocked)**                      | Payout depends on compositional quality (Fat%, SNF%), not volume alone (Rule 2a, Established). SNF% is computed via the industry-standard ISI formula `SNF% = (CLR ÷ 4) + (0.22 × Fat%) + 0.72` (Rule 2b) — **Blocked pending confirmation of whether the Proposal's "LR" is already a CLR** `[TBD — see Appendix G]`.                                                                                                                                                   | [Source: knowledge_base.md §3, Rules 2a–2b]                             | [REQ-FUNC-PRICE.x — Prompt 4]  |
| **BR-03 (Rule 3 — Established structure / Blocked values)**         | Final payout is `volume_liters × base_rate_per_liter × fat_multiplier(Fat%) × snf_multiplier(SNF%)`. The tiered structure is confirmed; all numeric base-rate and tier-threshold/multiplier values are **illustrative placeholders, Blocked pending real DAPH base-rate and tier data** `[TBD — see Appendix G]`.                                                                                                                                                        | [Source: knowledge_base.md §3, Rule 3; §4 "Blocked pending open items"] | [REQ-FUNC-PRICE.x — Prompt 4]  |
| **BR-04 (Rule 4 — Established)**                                    | Every Milk Intake Record generates exactly one itemised SMS Receipt, immediately — never batched, never zero, never more than one.                                                                                                                                                                                                                                                                                                                                       | [Source: knowledge_base.md §3, Rule 4; §4, Invariant 3]                 | [REQ-FUNC-SMS.x — Prompt 6]    |
| **BR-05 (Rule 5 — Established)**                                    | Disbursements occur on a configurable weekly/monthly cycle per Collection Center. Both Bank and Cash methods must be supported. A Disbursement moves `INITIATED → PROOF_UPLOADED → CONFIRMED`; only reaching `CONFIRMED` (via uploaded Proof of Payment) reduces the Farmer's Ledger balance. LactoLedger never moves money itself — no payment-gateway integration is implied.                                                                                          | [Source: knowledge_base.md §3, Rule 5; §2 Disbursement entity]          | [REQ-FUNC-DISB.x — Prompt 7]   |
| **BR-06 (Rule 6 — Established)**                                    | When a Collection Center Admin replies to a Farmer's Inquiry, the reply must be delivered via SMS (regardless of Farmer phone type) and persisted in the database; a Farmer with Farmer Portal access can additionally view it there.                                                                                                                                                                                                                                    | [Source: knowledge_base.md §3, Rule 6; §2 Inquiry entity]               | [REQ-FUNC-PORTAL.x — Prompt 8] |
| **BR-07 (Rule 7 — Accepted structure / Blocked approval question)** | A `CONFIRMED` Disbursement is never edited or deleted in place. Corrections use a compensating-entry Reversal Disbursement, referencing the original, requiring its own Proof of Payment/justification; a corrected Disbursement is created fresh through the normal lifecycle; the original record is retained permanently, linked to its Reversal. **Blocked: whether a Reversal requires approval from someone above the initiating Admin** `[TBD — see Appendix G]`. | [Source: knowledge_base.md §3, Rule 7]                                  | [REQ-FUNC-DISB.x — Prompt 7]   |

**System Invariants**

| Invariant ID | Invariant Statement                                                                                                                                                                                                                                                       | Status                         | Source Reference                                           | Implies Requirement(s)               |
| ------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------ | ---------------------------------------------------------- | ------------------------------------ |
| **INV-01**   | For any Milk Intake Record with valid LR/CLR and Fat% inputs, computed NF and SNF must be a pure, deterministic function of that record's own inputs; no code path may write a manually-overridden NF/SNF value without an auditable override record.                     | Established                    | [Source: knowledge_base.md §4, Invariant 1]                | [REQ-FUNC-PRICE.x]                   |
| **INV-02**   | A Farmer's Ledger balance changes if and only if the event is a Milk Intake Record creation (increase), a Disbursement transitioning into `CONFIRMED` with Proof of Payment attached (decrease), or a Reversal Disbursement taking effect (increase by exactly the original Disbursement's amount, Rule 7 item 2) — no other event type may alter the balance, under any ordering. _(Third event added by the project owner's decision, Stage 3; ADR-0011.)_        | Established                    | [Source: knowledge_base.md §4, Invariant 2]                | [REQ-FUNC-LEDGER.x]                  |
| **INV-03**   | For any Milk Intake Record created, exactly one SMS Receipt event must be emitted — never zero, never more than one, never batched.                                                                                                                                       | Established                    | [Source: knowledge_base.md §4, Invariant 3]                | [REQ-FUNC-SMS.x]                     |
| **INV-04**   | For any sequence of Intake and Disbursement events in any order, the Ledger balance must satisfy `balance ≥ 0` at every intermediate state; any Disbursement that would drive the balance below 0 must be rejected at creation time, never merely flagged after the fact. | Established                    | [Source: knowledge_base.md §4, Invariant 4]                | [REQ-FUNC-LEDGER.x]                  |
| **INV-05**   | A Disbursement's Ledger-reducing effect must be applied on exactly one transition (`PROOF_UPLOADED → CONFIRMED`); the balance must be provably unchanged while `INITIATED` or `PROOF_UPLOADED`, for all reorderings of concurrent events.                                 | Established                    | [Source: knowledge_base.md §4, Invariant 5]                | [REQ-FUNC-DISB.x, REQ-FUNC-LEDGER.x] |
| **INV-06**   | For any Collection Center Admin affiliated with Center X and any Inquiry submitted by a Farmer registered to Center Y where X ≠ Y, the Admin's authorization layer must return zero visibility into that Inquiry — enforced as a data-access boundary, not a UI filter.   | Established                    | [Source: knowledge_base.md §4, Invariant 6]                | [REQ-FUNC-PORTAL.x]                  |
| **INV-07**   | For any Reversal Disbursement, the resulting Ledger balance must equal the balance immediately before the original `CONFIRMED` Disbursement, plus any subsequent unrelated activity — the Reversal's effect must be exactly the additive inverse of the original amount.  | Suggested — needs confirmation | [Source: knowledge_base.md §4, Invariant 7]                | [REQ-FUNC-DISB.x]                    |
| **INV-08**   | For any `CONFIRMED` Disbursement, core fields (Farmer ID, amount, method, date) must never be mutated in place; the only permitted post-confirmation changes are marking `DISPUTED`/`FLAGGED` and linking a Reversal.                                                     | Suggested — needs confirmation | [Source: knowledge_base.md §4, Invariant 8]                | [REQ-FUNC-DISB.x]                    |
| **INV-09**   | For any Farmer Portal dashboard analytics computation, the output must be derivable solely from that Farmer's own Intake/Disbursement history — never joined against or aggregated across other Farmers.                                                                  | Suggested — needs confirmation | [Source: knowledge_base.md §4, Invariant 9; Constraint 8a] | [REQ-FUNC-PORTAL.x]                  |

---

## 3. System Features — Functional Requirements

### 3.1 Component / Epic 1: Authentication & RBAC

**Description:** This component establishes the security perimeter for the entire LactoLedger system. It provides JWT-based authentication for two distinct authenticated user tiers — Collection Center Staff/Admin and Farmer Portal Session logins — plus a separate, read-oriented access path for Aggregator Management, and enforces Role-Based Access Control (RBAC) so that each tier's data-access scope matches exactly what is defined in knowledge_base.md's Glossary and Entities. Every other component (Farmer & Collection Center Management, Milk Intake & Pricing Engine, Ledger Management, Disbursement Lifecycle, Farmer Portal & Inquiry Management) depends on this component for identity and authorization, making it the algorithmic and security core of the system.

**Priority (Component Level):** High

**Assigned To:** Solo Developer (Y.G.P.C. Thilakarathna) — Backend

**Stimulus / Response Sequences:**

1. **Trigger / User Action:** A Collection Center Staff/Admin submits valid login credentials.
   → **System Response:** The system validates the credentials against the Collection Center Staff/Admin account record, issues a JWT encoding the user's role and their affiliated Collection Center ID, and grants access scoped to that Collection Center only.

2. **Trigger / User Action:** A Farmer with smartphone-enabled Portal login credentials submits valid login credentials.
   → **System Response:** The system validates the credentials against the Farmer Portal Session record, issues a JWT encoding the Farmer's own Farmer ID, and grants access scoped exclusively to that Farmer's own records (per Invariant 9's own-data-only principle).

3. **Trigger / User Action:** A Collection Center Staff/Admin (or any authenticated identity) attempts to access a resource outside their authorized scope — e.g. an Admin from Collection Center X requesting an Inquiry belonging to Collection Center Y.
   → **System Response:** The system's authorization layer rejects the request at the data-access layer (not merely a UI-layer filter), returning an HTTP 403 response, per Invariant 6.

4. **Trigger / User Action:** Aggregator Management requests a macro-level dashboard view.
   → **System Response:** The system authenticates the Aggregator Management identity and grants read-only access to aggregate, cross-Collection-Center data only — never granting Collection Center Staff/Admin's CRUD scope or a Farmer's individual-record scope.

5. **Trigger / User Action:** Any authenticated party submits an expired or tampered JWT.
   → **System Response:** The system rejects the request with an HTTP 401 response before any business logic executes.

**Functional Requirements:**

| Req. ID           | Requirement Statement                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            | Priority |
| ----------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | -------- |
| `REQ-FUNC-AUTH.1` | The system shall authenticate a **Collection Center Staff/Admin** by validating submitted credentials against the corresponding account record and, upon success, issue a signed JSON Web Token (JWT) encoding the user's identity, role (`Collection Center Staff` or `Collection Center Admin`), and their affiliated Collection Center ID. The token shall have a configurable expiry `[TBD — see Appendix G: exact expiry duration not specified in knowledge_base.md]`.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a registered Collection Center Staff/Admin with valid credentials`<br>`When they submit those credentials for authentication`<br>`Then the system issues a JWT encoding their role and Collection Center ID`<br>`And the token grants access scoped to that Collection Center only`                                                                                                                                                                                                                  | [High]   |
| `REQ-FUNC-AUTH.2` | The system shall authenticate a **Farmer** via a **Farmer Portal Session**, but only if that Farmer's account record indicates smartphone eligibility (per the Farmer entity's phone-type attribute in knowledge_base.md §2). A Farmer without smartphone eligibility shall never be issued Farmer Portal login credentials, and must continue to receive all system-derived communication (SMS Receipts, Inquiry replies) via SMS only.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer whose account record marks them as smartphone-enabled`<br>`When they submit valid Farmer Portal credentials`<br>`Then the system issues a JWT encoding their own Farmer ID`<br>`And the token grants access scoped exclusively to that Farmer's own records`<br><br>`Given a Farmer whose account record does not mark them as smartphone-enabled`<br>`When any attempt is made to authenticate them into the Farmer Portal`<br>`Then the system rejects the attempt, since no Farmer Portal credentials exist for that Farmer` | [High]   |
| `REQ-FUNC-AUTH.3` | The system shall enforce Role-Based Access Control (RBAC) such that a **Collection Center Admin's** authorization scope is strictly limited to Farmers, Milk Intake Records, Disbursements, and Inquiries associated with their own affiliated Collection Center — never another Collection Center's data — enforced at the data-access/query layer, not merely hidden in the UI, per Invariant 6.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Collection Center Admin affiliated with Collection Center X`<br>`When they request an Inquiry submitted by a Farmer registered to Collection Center Y, where X ≠ Y`<br>`Then the system's authorization layer returns zero visibility into that Inquiry`<br>`And the response indicates the resource is not found or not authorized, not merely hidden`                                                                                                                                                                                                                      | [High]   |
| `REQ-FUNC-AUTH.4` | The system shall authenticate **Aggregator Management** identities separately from Collection Center Staff/Admin and Farmer Portal identities, and shall restrict their authorization scope to read-only, macro/aggregate-level dashboards spanning multiple Collection Centers — never granting write access to individual Farmer, Intake, Ledger, or Disbursement records, and never granting Collection Center-scoped CRUD permissions.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given an authenticated Aggregator Management identity`<br>`When they request a dashboard resource`<br>`Then the system returns only aggregate, cross-Collection-Center data`<br>`And any attempt to invoke a Collection-Center-scoped write endpoint is rejected with HTTP 403`                                                                                                                                                                                                                                                              | [High]   |
| `REQ-FUNC-AUTH.5` | The system shall reject any request bearing an expired, malformed, or signature-invalid JWT with an HTTP 401 response, returning a standardized JSON error body `{ "success": false, "error": "Invalid or expired authentication token" }`, before any business logic for the requested resource is executed.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    | [High]   |
| `REQ-FUNC-AUTH.6` | The system shall reject any authenticated request where the caller's role/JWT claims do not authorize the specific action requested (e.g. a Collection Center Staff account attempting an Admin-only action such as confirming a Disbursement, if such a distinction exists between Staff and Admin sub-roles `[TBD — see Appendix G: knowledge_base.md's Glossary names "Collection Center Staff / Collection Center Admin" together but does not explicitly enumerate which actions are Admin-only versus Staff-permitted]`) with an HTTP 403 response and standardized JSON error body `{ "success": false, "error": "Insufficient privileges for this action" }`.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given an authenticated Collection Center Staff/Admin whose role does not permit a given action`<br>`When they attempt to invoke that action's endpoint`<br>`Then the system returns HTTP 403 with the standardized insufficient-privileges error body`                                                            | [Medium] |
| `REQ-FUNC-AUTH.7` | The system shall never expose or accept a generic "User," "SuperAdmin," "Account," or "Customer" role or entity anywhere in the authentication or authorization layer — every authenticated identity must be one of exactly the three roles defined in knowledge_base.md's Glossary: Farmer (via Farmer Portal Session), Collection Center Staff/Admin, or Aggregator Management.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                | [High]   |

---

### 3.2 Component / Epic 2: Farmer & Collection Center Management

**Description:** This component manages the two foundational entities that every other component depends on: the Farmer and the Collection Center. It covers Farmer registration (including non-digital consent capture, phone-type classification, and optional bank account details), Farmer profile management, Collection Center registration, and management of the Collection Center Staff/Admin accounts affiliated with each Collection Center. This component constitutes the primary data-entry surface for Collection Center Staff/Admin and is a dependency for Authentication & RBAC (Component 1), Milk Intake & Pricing Engine (Component 3), and Disbursement Lifecycle (Component 6).

**Priority (Component Level):** High

**Assigned To:** Solo Developer (Y.G.P.C. Thilakarathna) — Backend

**Stimulus / Response Sequences:**

1. **Trigger / User Action:** A Collection Center Admin registers a new Farmer at the point of first delivery, capturing the Farmer's physical signature on paper.
   → **System Response:** The system creates a Farmer record with a unique Farmer ID, registered mobile number, phone type, and a consent record, and digitally logs and timestamps the consent capture event.

2. **Trigger / User Action:** A Collection Center Admin adds optional bank account details for a Farmer who has a bank account.
   → **System Response:** The system stores the bank name, account number, and account holder name against that Farmer's record, marking the Farmer as Bank-Disbursement-eligible.

3. **Trigger / User Action:** A Collection Center Admin updates a Farmer's phone type from feature phone to smartphone.
   → **System Response:** The system updates the Farmer's Portal eligibility flag accordingly, without altering the Farmer's SMS Receipt eligibility, which remains unconditional.

4. **Trigger / User Action:** A new Collection Center is registered within the MILCO network.
   → **System Response:** The system creates a Collection Center record with a unique Center ID, name, and region, ready to have Collection Center Staff/Admin accounts affiliated with it.

5. **Trigger / User Action:** A Collection Center Admin creates a new Collection Center Staff/Admin account for their center.
   → **System Response:** The system creates the account, affiliates it with the initiating Admin's own Collection Center, and makes it available for authentication per Component 1.

**Functional Requirements:**

| Req. ID             | Requirement Statement                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                | Priority |
| ------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| `REQ-FUNC-FARMCC.1` | The system shall allow a Collection Center Admin to register a new Farmer record, capturing: a unique Farmer ID (system-generated), registered mobile number (string, required), phone type (ENUM: `FEATURE_PHONE` \| `SMARTPHONE`, required), profile/contact details, and an initial cumulative Ledger balance of zero. No other Farmer attributes beyond those listed in knowledge_base.md §2 shall be captured at registration.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Collection Center Admin registering a new Farmer`<br>`When they submit the Farmer's mobile number and phone type`<br>`Then the system creates a Farmer record with a unique Farmer ID and an initial Ledger balance of zero`                                                                                                                    | [High]   |
| `REQ-FUNC-FARMCC.2` | The system shall require, as a condition of completing Farmer registration, that a physical signature be captured on paper at the Collection Center and that this consent event be digitally logged with a timestamp against the Farmer's record, per Constraint 2. Farmer registration shall not be considered complete, and no Milk Intake Record shall be creatable for that Farmer, until this consent record exists.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Collection Center Admin registering a new Farmer`<br>`When the Farmer provides a physical signature at the Collection Center`<br>`Then the system digitally logs the consent event with a timestamp against the Farmer's record`<br>`And no Milk Intake Record can be created for that Farmer until this consent record exists`                           | [High]   |
| `REQ-FUNC-FARMCC.3` | The system shall allow a Collection Center Admin to optionally add bank account details (bank name, account number, account holder name) to an existing Farmer's record. A Farmer with no bank account details on file shall be treated as eligible only for Cash Disbursement, per Rule 5.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer record with no bank account details on file`<br>`When a Collection Center Admin adds bank name, account number, and account holder name`<br>`Then the Farmer becomes eligible for Bank Disbursement`<br>`And a Farmer with no bank details on file remains eligible only for Cash Disbursement`                                                                                                                                                                                  | [Medium] |
| `REQ-FUNC-FARMCC.4` | The system shall allow a Collection Center Admin to update a Farmer's phone type (`FEATURE_PHONE` ↔ `SMARTPHONE`). Changing phone type to `SMARTPHONE` shall make the Farmer eligible for Farmer Portal login credential issuance (per REQ-FUNC-AUTH.2); changing phone type to `FEATURE_PHONE` shall not remove or affect the Farmer's unconditional SMS Receipt eligibility.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer currently marked as FEATURE_PHONE`<br>`When a Collection Center Admin updates their phone type to SMARTPHONE`<br>`Then the Farmer becomes eligible for Farmer Portal login credentials`<br>`And the Farmer's SMS Receipt eligibility remains unchanged throughout`                                                                                                                            | [Medium] |
| `REQ-FUNC-FARMCC.5` | The system shall allow creation of a Collection Center record capturing: a unique Center ID (system-generated), Center name, and region, per knowledge_base.md §2's Collection Center entity. No additional attributes (e.g. cooperative affiliation type, chilling capacity) shall be added unless a future knowledge_base.md revision introduces them. The Disbursement cadence (knowledge_base.md §2, REQ-FUNC-DISB.11) is a configuration attribute with a default (`MONTHLY`), set separately through `PUT /api/v1/collection-centers/:id/disbursement-frequency` (Collection Center Admin only) and not captured at creation.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a request to register a new Collection Center`<br>`When a name and region are submitted`<br>`Then the system creates a Collection Center record with a unique Center ID`                                                                                                                                                                                                                                                     | [Medium] |
| `REQ-FUNC-FARMCC.6` | The system shall allow a Collection Center Admin to create a Collection Center Staff/Admin account, affiliating it exclusively with the initiating Admin's own Collection Center. A Collection Center Staff/Admin account shall never be affiliated with more than one Collection Center `[TBD — see Appendix G: knowledge_base.md does not explicitly state whether multi-center staff affiliation is disallowed or simply unaddressed; this requirement adopts the single-affiliation reading as the safer default consistent with Invariant 6's center-scoping principle]`.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Collection Center Admin affiliated with Collection Center X`<br>`When they create a new Collection Center Staff/Admin account`<br>`Then the new account is affiliated with Collection Center X only` | [High]   |
| `REQ-FUNC-FARMCC.7` | The system shall reject any attempt to register a Farmer without a registered mobile number, returning a standardized JSON error body `{ "success": false, "error": "Registered mobile number is required" }`, since all Farmers — regardless of phone type — must be reachable for the unconditional SMS Receipt behavior defined in Rule 4.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given an attempt to register a Farmer without a mobile number`<br>`When the registration request is submitted`<br>`Then the system rejects the request with a standardized error indicating the mobile number is required`                                                                                                                                                                                                                    | [High]   |
| `REQ-FUNC-FARMCC.8` | The system shall never introduce a Farmer or Collection Center attribute not present in knowledge_base.md §2 (Core Entities & Data Structures) without first flagging it as a TBD for the project owner's confirmation and a corresponding knowledge_base.md update.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 | [Low]    |

---

### 3.3 Component / Epic 3: Milk Intake & Pricing Engine

**Description:** This component is the algorithmic core of LactoLedger and the single highest-CRAP-risk area in the system per knowledge_base.md §6a. It records each Milk Intake Record delivered by a Farmer at a Collection Center and deterministically computes NF (Rule 1), SNF (Rule 2b), and the final double-axis Fat%/SNF% tiered payout (Rule 3). This component triggers the SMS Receipt event (Component 5) and the Ledger balance increase (Component 4) on every successful Intake, making it a critical upstream dependency for both. Per knowledge_base.md §6d (DRY), all pricing logic must live in exactly one backend module — no other component may reimplement or approximate these calculations.

**Priority (Component Level):** High

**Assigned To:** Solo Developer (Y.G.P.C. Thilakarathna) — Backend

**Stimulus / Response Sequences:**

1. **Trigger / User Action:** A Collection Center Staff/Admin records a new Milk Intake, entering the Farmer ID, volume (liters), Lactometer Reading (LR), and Fat% (Gerber test result).
   → **System Response:** The system creates a Milk Intake Record, computes NF (Rule 1) and SNF (Rule 2b) from the entered LR and Fat%, computes the final payout (Rule 3), increases the Farmer's Ledger balance by the payout amount, and emits a Milk-Intake-Recorded domain event.

2. **Trigger / User Action:** A Milk Intake is entered with Fat% or SNF% values falling exactly on a Rule 3 tier boundary.
   → **System Response:** The system applies the tier whose minimum threshold is satisfied, per the tier lookup structure defined in Rule 3, without gaps or overlaps in tier coverage.

3. **Trigger / User Action:** A Milk Intake is entered with a missing or invalid (e.g. negative, non-numeric) LR or Fat% value.
   → **System Response:** The system rejects the Intake before any NF/SNF/payout computation occurs, and no Ledger mutation or SMS Receipt event is triggered.

4. **Trigger / User Action:** The same LR and Fat% inputs are recomputed (e.g. via an internal audit or test) for an existing Milk Intake Record.
   → **System Response:** The system produces an identical NF and SNF result every time, per Invariant 1's determinism guarantee.

**Functional Requirements:**

| Req. ID            | Requirement Statement                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     | Priority |
| ------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| `REQ-FUNC-PRICE.1` | The system shall compute NF for every Milk Intake Record using the exact formula defined in **Rule 1**: `NF = (0.25 × LR) + (0.22 × Fat%) + 0.72`, where LR is the entered Lactometer Reading and Fat% is the entered Gerber test result. This computation shall be pure and deterministic per Invariant 1 — identical LR/Fat% inputs must always yield an identical NF result, and no code path may write a manually-overridden NF value without an accompanying, auditable override record.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Milk Intake Record with LR = 30 and Fat% = 4.0`<br>`When NF is computed`<br>`Then NF = (0.25 × 30) + (0.22 × 4.0) + 0.72 = 9.10`<br>`And recomputing NF for the same LR and Fat% always yields 9.10`                                                                                                                                                                                                                       | [High]   |
| `REQ-FUNC-PRICE.2` | The system shall compute SNF% for every Milk Intake Record using the formula defined in **Rule 2b**: `SNF% = (CLR ÷ 4) + (0.22 × Fat%) + 0.72`, where CLR is the Corrected Lactometer Reading and Fat% is the entered Gerber test result. **`[TBD — see Appendix G: Rule 2b is Blocked pending confirmation of whether the entered "LR" field is already a CLR, or whether a separate temperature-correction step must run first. This requirement's implementation must not silently assume LR = CLR; it must be built against a clearly-labeled, swappable input until this is resolved, per knowledge_base.md §4 "Blocked pending open items."]`**<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Milk Intake Record with a CLR value and Fat% = 4.0`<br>`When SNF% is computed`<br>`Then SNF% = (CLR ÷ 4) + (0.22 × 4.0) + 0.72`<br>`And the system logs whether the input used was treated as raw LR or as CLR, pending resolution of the open CLR-vs-LR question` | [High]   |
| `REQ-FUNC-PRICE.3` | The system shall determine the final payout for every Milk Intake Record using **Rule 2a**'s principle (compensation is driven by Fat% and SNF% quality, not volume alone) as implemented via **Rule 3**'s exact structure: `payout = volume_liters × base_rate_per_liter × fat_multiplier(Fat%) × snf_multiplier(SNF%)`, where `fat_multiplier` and `snf_multiplier` are tier-lookup functions over configurable Fat%/SNF% thresholds.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Milk Intake Record with volume = 10 liters, a resolved Fat% tier multiplier, and a resolved SNF% tier multiplier`<br>`When payout is computed`<br>`Then payout = volume × base_rate_per_liter × fat_multiplier × snf_multiplier`<br>`And payout is monotonically non-decreasing as fat_multiplier or snf_multiplier increases, for a fixed volume`                                                                                                                               | [High]   |
| `REQ-FUNC-PRICE.4` | The system shall treat the `PRICING_BASE_RATE_PER_LITER` value and all Fat%/SNF% tier thresholds and multipliers referenced in Rule 3 as **environment-configurable values**, never hardcoded into application logic. **`[TBD — see Appendix G: Rule 3 is Blocked pending real DAPH base-rate and tier data; the currently-configured values (e.g. PRICING_BASE_RATE_PER_LITER=90.00, tier thresholds at Fat% 3.0/3.5/4.0 and SNF% 8.0/8.5/9.0) are illustrative placeholders only, not DAPH-sourced, and must be replaced before production use without altering the tier-lookup logic itself. Each tier table also has a baseline tier at minimum 0 (D2, TBD-02 assumption), so every valid Fat%/SNF% resolves to a tier.]`**<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given the system's configured pricing environment variables`<br>`When the payout calculation runs`<br>`Then it reads base rate and tier values from configuration, never from a hardcoded constant in the pricing logic`                                                                                                     | [High]   |
| `REQ-FUNC-PRICE.5` | The system shall ensure Fat%/SNF% tier boundaries defined in Rule 3's configuration partition the input space without gaps or overlaps — every valid Fat%/SNF% value must resolve to exactly one tier multiplier, including values falling exactly on a tier's minimum threshold.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given Fat% tier boundaries at 3.0, 3.5, and 4.0 with corresponding multipliers`<br>`When a Milk Intake Record has Fat% = 3.5 exactly`<br>`Then the system applies the Tier 2 multiplier (whose minimum threshold is 3.5), not Tier 1`<br>`And every possible Fat%/SNF% input resolves to exactly one tier, never zero and never more than one`                                                                                                                                                                                                                                                                                                 | [High]   |
| `REQ-FUNC-PRICE.6` | The system shall record, for every Milk Intake Record, the Farmer ID, Collection Center ID, volume (liters), LR/CLR, Fat%, computed SNF, timestamp, computed NF value, and computed payout amount, per knowledge_base.md §2's Milk Intake Record entity attributes. No additional attributes shall be added without a knowledge_base.md update.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a successfully created Milk Intake Record`<br>`When its stored attributes are inspected`<br>`Then exactly the fields listed in knowledge_base.md §2 are present, with no additional undocumented fields`                                                                                                                                                                                                                                                                                                                                                                   | [Medium] |
| `REQ-FUNC-PRICE.7` | The system shall reject Milk Intake Record creation if volume, LR/CLR, or Fat% is missing, non-numeric, or negative, returning a standardized JSON error body `{ "success": false, "error": "Invalid or missing intake measurement" }`, and shall not perform any NF/SNF/payout computation, Ledger mutation, or SMS Receipt dispatch for a rejected Intake.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given an attempt to create a Milk Intake Record with a negative Fat% value`<br>`When the request is submitted`<br>`Then the system rejects the request before computing NF, SNF, or payout`<br>`And no Ledger balance change or SMS Receipt event occurs as a result`                                                                                                                                                                                                                                                                                               | [High]   |
| `REQ-FUNC-PRICE.8` | The system shall, upon successful Milk Intake Record creation, increase the Farmer's Ledger balance by the computed payout amount (feeding Component 4 — Ledger Management) and emit exactly one Milk-Intake-Recorded domain event to trigger the SMS Receipt (feeding Component 5), per Invariant 3.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a successfully created Milk Intake Record with a computed payout of X`<br>`When the record is persisted`<br>`Then the Farmer's Ledger balance increases by exactly X`<br>`And exactly one SMS-Receipt-triggering domain event is emitted`                                                                                                                                                                                                                                                                                                                                                                            | [High]   |

**Non-Functional Note (cross-referenced to §5):** All NF, SNF, and payout calculations in this component must be implemented using financial-grade decimal precision (e.g. Java `BigDecimal`), with no floating-point arithmetic permitted anywhere in the Pricing Engine, per Rule 1's precision mandate. Full latency, CRAP-score, and Mutation Score Indicator (MSI) treatment for this component is specified in §5.7 (Non-Functional Requirements — Software Quality Attributes) and is not repeated here.

---

### 3.4 Component / Epic 4: Ledger Management

**Description:** This component maintains each Farmer's cumulative, encrypted, non-negative financial balance — the single source of truth for what a Farmer is owed. The Ledger is mutated by exactly two event types: Milk Intake Record creation (increase, from Component 3) and confirmed Disbursement with Proof of Payment (decrease, from Component 6). This component is the second highest-CRAP-risk area in the system per knowledge_base.md §6a, and per §6d (DRY), all balance-mutation logic must live in exactly one Ledger-mutation module — no other component may implement its own inline balance arithmetic or its own negative-balance check.

**Priority (Component Level):** High

**Assigned To:** Solo Developer (Y.G.P.C. Thilakarathna) — Backend

**Stimulus / Response Sequences:**

1. **Trigger / User Action:** A Milk Intake Record is successfully created for a Farmer (per Component 3).
   → **System Response:** The single Ledger-mutation module increases that Farmer's Ledger balance by the computed payout amount and records the increase in the balance history.

2. **Trigger / User Action:** A Disbursement transitions from `PROOF_UPLOADED` to `CONFIRMED` (per Component 6).
   → **System Response:** The single Ledger-mutation module decreases that Farmer's Ledger balance by the Disbursement amount and records the decrease in the balance history.

3. **Trigger / User Action:** A Collection Center Admin attempts to initiate a Disbursement whose amount would drive the Farmer's Ledger balance below zero.
   → **System Response:** The Ledger-mutation module rejects the Disbursement at creation time, before any state transition occurs.

4. **Trigger / User Action:** Any component attempts to mutate a Farmer's Ledger balance for a reason other than a Milk Intake Record creation or a Disbursement reaching `CONFIRMED`.
   → **System Response:** The Ledger-mutation module refuses the mutation, since no other event type is authorized to alter the balance.

**Functional Requirements:**

| Req. ID             | Requirement Statement                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 | Priority |
| ------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| `REQ-FUNC-LEDGER.1` | The system shall maintain, for every Farmer, a Ledger record containing exactly the attributes defined in knowledge_base.md §2: Farmer ID, cumulative balance, and a full history of Intake-based increases, Disbursement-based decreases and Reversal-based increases. No additional attributes shall be added without a knowledge_base.md update.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a newly registered Farmer`<br>`When their Ledger record is inspected`<br>`Then it contains exactly Farmer ID, cumulative balance, and an (initially empty) mutation history`                                                                                                                                                                                                                                                                                                                 | [High]   |
| `REQ-FUNC-LEDGER.2` | The system shall increase a Farmer's Ledger balance **if and only if** the triggering event is a Milk Intake Record creation or a Reversal Disbursement taking effect (by exactly the original Disbursement's amount, Rule 7 item 2, REQ-FUNC-DISB.7), per **Invariant 2**. No other event type may increase the balance.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer with an existing Ledger balance`<br>`When a Milk Intake Record is created for that Farmer with computed payout X`<br>`Then the Ledger balance increases by exactly X`<br>`And no event type other than Milk Intake Record creation and a Reversal Disbursement taking effect ever increases the balance`                                                                                                                                                                                                                                                                                                                                               | [High]   |
| `REQ-FUNC-LEDGER.3` | The system shall decrease a Farmer's Ledger balance **if and only if** a Disbursement transitions into `CONFIRMED` state with a Proof of Payment attached, per **Invariant 2** and **Invariant 5**. A Reversal Disbursement never decreases the balance (see REQ-FUNC-LEDGER.2). The balance shall be provably unchanged while the Disbursement is in `INITIATED` or `PROOF_UPLOADED` state, for all reorderings of concurrent Disbursement/Intake events.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Disbursement in INITIATED state for a Farmer`<br>`When the Disbursement remains in INITIATED or moves to PROOF_UPLOADED`<br>`Then the Farmer's Ledger balance is unchanged`<br>`When the Disbursement transitions from PROOF_UPLOADED to CONFIRMED with Proof of Payment attached`<br>`Then, and only then, the Ledger balance decreases by the Disbursement amount`                                                                   | [High]   |
| `REQ-FUNC-LEDGER.4` | The system shall enforce, for every sequence of Intake and Disbursement events applied in any order, that the resulting Ledger balance satisfies `balance ≥ 0` at every intermediate state, not just at the end, per **Invariant 4**. Any Disbursement whose amount would drive the balance below zero shall be rejected at creation time, never merely flagged after the fact.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer with a Ledger balance of 500`<br>`When a Disbursement of amount 600 is attempted`<br>`Then the system rejects the Disbursement at creation time`<br>`And the Ledger balance remains 500, never transiently negative`                                                                                                                                                                                                          | [High]   |
| `REQ-FUNC-LEDGER.5` | The system shall implement all Ledger balance-mutation logic in **exactly one Ledger-mutation service/module**, per knowledge_base.md §6d (DRY / Knowledge Duplication Rule). No entry point — including the Milk Intake flow (Component 3), the Disbursement confirmation flow, and the Reversal flow (Component 6) — shall contain its own inline balance arithmetic or its own independent negative-balance check; all such entry points must invoke the single Ledger-mutation module.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given the Milk Intake flow, the Disbursement confirmation flow, and the Reversal flow`<br>`When any of these flows needs to change a Farmer's Ledger balance`<br>`Then all three flows invoke the same single Ledger-mutation module`<br>`And no flow contains its own inline balance-arithmetic or negative-balance-check logic` | [High]   |
| `REQ-FUNC-LEDGER.6` | The system shall reject any attempted Ledger mutation whose triggering event is not a Milk Intake Record creation, a Disbursement transition into `CONFIRMED`, or a Reversal Disbursement taking effect, returning a standardized JSON error body `{ "success": false, "error": "Unauthorized ledger mutation event" }`, per **Invariant 2**.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given an attempt to directly mutate a Farmer's Ledger balance outside of an Intake creation, a Disbursement CONFIRMED transition or a Reversal taking effect`<br>`When that attempt is made`<br>`Then the system rejects it with the standardized unauthorized-mutation error`                                                                                                                                                                                                                                                                   | [High]   |
| `REQ-FUNC-LEDGER.7` | The system shall persist a full, append-only history of every Ledger-affecting event (each Intake-based increase, each Disbursement-based decrease and each Reversal-based increase), such that the current balance is always derivable from — and auditable against — that history, supporting the audit-trail purpose described in the Research Note and Rule 7.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer's full Ledger mutation history`<br>`When the balance is recomputed by replaying that history from zero`<br>`Then the recomputed balance equals the currently stored cumulative balance`                                                                                                                                                                                                                                                                                  | [Medium] |

**Implementation note (ADR-0008) — REQ-FUNC-LEDGER.6:** the HTTP status of `Unauthorized ledger mutation event` is `403 Forbidden` (ASSUMPTION: the requirement gives only the body). The requirement text above is unchanged.

---

### 3.5 Component / Epic 5: SMS Receipt & Notification Service

**Description:** This component delivers the two SMS-based trust mechanisms that let a Farmer receive essential communication without owning a smartphone: the itemised SMS Receipt dispatched on every Milk Intake Record, and the SMS dispatch of Collection Center Admin replies to a Farmer's Inquiry. Both dispatch paths are asynchronous and decoupled from the main application thread via a domain event, so third-party gateway latency never blocks Milk Intake or Inquiry-reply processing. This component depends on Component 3 (Milk Intake & Pricing Engine) and Component 7 (Farmer Portal & Inquiry Management) as its triggering sources, and consumes the third-party textit.biz SMS Gateway, whose concrete API contract is specified in §4.

**Priority (Component Level):** High

**Assigned To:** Solo Developer (Y.G.P.C. Thilakarathna) — Backend

**Stimulus / Response Sequences:**

1. **Trigger / User Action:** A Milk Intake Record is successfully created for a Farmer (per Component 3).
   → **System Response:** The system asynchronously dispatches an itemised SMS Receipt to the Farmer's registered mobile number, without blocking the Intake creation response, per Rule 4.

2. **Trigger / User Action:** A Collection Center Admin submits a reply to a Farmer's Inquiry (per Component 7).
   → **System Response:** The system persists the reply text and timestamp against the Inquiry record and asynchronously dispatches the reply to the Farmer via SMS, regardless of the Farmer's phone type.

3. **Trigger / User Action:** A Farmer with Farmer Portal access has an Inquiry reply dispatched to them via SMS.
   → **System Response:** The reply remains additionally viewable within their Farmer Portal Session, alongside the original Inquiry.

4. **Trigger / User Action:** The textit.biz SMS Gateway is temporarily unreachable at the moment of dispatch.
   → **System Response:** The system does not block or fail the originating Milk Intake or Inquiry-reply operation; the dispatch is retried or queued independently of the originating transaction `[TBD — see Appendix G: knowledge_base.md does not specify a retry policy, backoff strategy, or maximum retry count for failed SMS dispatch]`.

**Functional Requirements:**

| Req. ID          | Requirement Statement                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      | Priority |
| ---------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| `REQ-FUNC-SMS.1` | The system shall dispatch exactly one itemised SMS Receipt for every successfully created Milk Intake Record, per **Rule 4** and **Invariant 3** — never zero, never more than one, and never deferred into a batch. The SMS Receipt shall contain the attributes defined in knowledge_base.md §2's SMS Receipt entity: Farmer mobile number, Volume, LR/CLR, Fat%, SNF, accumulated Ledger balance, and delivery timestamp.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a successfully created Milk Intake Record for a Farmer`<br>`When the Intake Record is persisted`<br>`Then exactly one SMS Receipt event is emitted for that Intake`<br>`And the SMS Receipt contains Volume, LR/CLR, Fat%, SNF, the Farmer's accumulated Ledger balance, and a delivery timestamp`                                                                                                                             | [High]   |
| `REQ-FUNC-SMS.2` | The system shall dispatch the SMS Receipt to **every** Farmer's registered mobile number regardless of phone type (feature phone or smartphone), per knowledge_base.md's SMS Receipt entity behavior. SMS Receipt eligibility shall never be gated behind Farmer Portal eligibility or smartphone ownership.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer marked as FEATURE_PHONE with no Farmer Portal access`<br>`When a Milk Intake Record is created for that Farmer`<br>`Then the SMS Receipt is dispatched to their registered mobile number`<br>`And dispatch does not depend on the Farmer having Farmer Portal access`                                                                                                                                                                                                                                                                 | [High]   |
| `REQ-FUNC-SMS.3` | The system shall dispatch every Milk-Intake-Recorded SMS Receipt asynchronously and non-blockingly with respect to the main application thread handling the Milk Intake Record creation request, per the SMS Receipt entity's behavior definition in knowledge_base.md §2 ("must not block the main application thread"). Full latency-target NFR treatment for this dispatch is specified in §5.1 and is not repeated here.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Milk Intake Record creation request`<br>`When the record is successfully persisted`<br>`Then the Milk Intake Record creation response returns to the caller without waiting for SMS Gateway confirmation`<br>`And the SMS Receipt dispatch occurs via a separate, asynchronous event listener`                                                                                                                               | [High]   |
| `REQ-FUNC-SMS.4` | The system shall, upon a Collection Center Admin submitting a reply to a Farmer's Inquiry, persist the reply text and reply timestamp against that Inquiry record **and** asynchronously dispatch the reply to the Farmer via SMS, regardless of the Farmer's phone type, per **Rule 6**.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Collection Center Admin submitting a reply to a Farmer's Inquiry`<br>`When the reply is submitted`<br>`Then the reply text and timestamp are persisted against the Inquiry record`<br>`And the reply is dispatched to the Farmer via SMS regardless of their phone type`                                                                                                                                                                                                                                                                                        | [High]   |
| `REQ-FUNC-SMS.5` | The system shall additionally make an Inquiry reply viewable within a Farmer's Farmer Portal Session, alongside the original Inquiry, if that Farmer has Farmer Portal access — without this Portal visibility replacing or delaying the SMS dispatch required by `REQ-FUNC-SMS.4`, per **Rule 6**.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer with Farmer Portal access whose Inquiry has received a reply`<br>`When they log into their Farmer Portal Session`<br>`Then the reply is visible alongside the original Inquiry`<br>`And this visibility does not substitute for the SMS dispatch, which occurs regardless`                                                                                                                                                                                                                                                                     | [Medium] |
| `REQ-FUNC-SMS.6` | The system shall dispatch Inquiry-reply SMS asynchronously and non-blockingly with respect to the Collection Center Admin's reply-submission request, mirroring the non-blocking dispatch principle established for SMS Receipts in `REQ-FUNC-SMS.3`.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Collection Center Admin submitting an Inquiry reply`<br>`When the reply is successfully persisted`<br>`Then the reply-submission response returns without waiting for SMS Gateway confirmation`                                                                                                                                                                                                                                                                                                                                                                                                     | [Medium] |
| `REQ-FUNC-SMS.7` | The system shall handle a temporarily unreachable or failing SMS Gateway without causing the originating Milk Intake Record creation or Inquiry-reply submission to fail or roll back. **`[TBD — see Appendix G: knowledge_base.md does not specify a retry policy, backoff strategy, maximum retry count, or dead-letter handling for failed SMS dispatch attempts; this must be resolved before production, since Rule 4 and Invariant 3 require exactly one SMS Receipt per Intake, and a silently-dropped dispatch would violate that guarantee.]`**<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given the SMS Gateway is unreachable at the moment of dispatch`<br>`When a Milk Intake Record is created`<br>`Then the Milk Intake Record is still successfully persisted`<br>`And the Ledger balance still increases`<br>`And the SMS dispatch failure does not roll back or block the Intake creation` | [High]   |

---

### 3.6 Component / Epic 6: Disbursement Lifecycle

**Description:** This component manages the payout side of LactoLedger's trust mechanism — the audit-trail counterpart to the SMS Receipt on the intake side. It supports dual-method (Bank or Cash) Disbursement creation, enforces the mandatory Proof-of-Payment-gated confirmation lifecycle, and implements compensating-entry Reversal handling for corrections, per Rules 5 and 7. This component is the second-highest-CRAP-risk area in the system (per knowledge_base.md §6a), owing to its state-machine complexity combined with dual-method branching, and it is the sole authorized trigger for Ledger balance decreases (Component 4).

**Priority (Component Level):** High

**Assigned To:** Solo Developer (Y.G.P.C. Thilakarathna) — Backend

**Stimulus / Response Sequences:**

1. **Trigger / User Action:** A Collection Center Admin initiates a Disbursement to a Farmer, having already sent funds externally (bank transfer or handed over cash).
   → **System Response:** The system creates a Disbursement record in `INITIATED` state, capturing Farmer ID, initiating Admin ID, method (`BANK` or `CASH`), amount, date, and frequency context — without altering the Farmer's Ledger balance.

2. **Trigger / User Action:** The Admin uploads a Proof of Payment (PDF or photo) for an `INITIATED` Disbursement.
   → **System Response:** The system transitions the Disbursement to `PROOF_UPLOADED`, then immediately to `CONFIRMED`, and only at this point decreases the Farmer's Ledger balance by the Disbursement amount (via Component 4's single Ledger-mutation module).

3. **Trigger / User Action:** An Admin attempts to initiate a `BANK` Disbursement for a Farmer with no bank account details on file.
   → **System Response:** The system rejects the Disbursement, since Bank Disbursement is only available to Farmers with bank details on file per Rule 5.

4. **Trigger / User Action:** A Collection Center Admin marks a `CONFIRMED` Disbursement as `DISPUTED`/`FLAGGED`, citing a reason (e.g. wrong amount).
   → **System Response:** The system records the dispute reason against the original Disbursement without mutating its core fields, and makes it eligible for a Reversal.

5. **Trigger / User Action:** A Collection Center Admin creates a Reversal for a `DISPUTED`/`FLAGGED` Disbursement, attaching its own Proof of Payment/justification.
   → **System Response:** The system creates a Reversal Disbursement referencing the original Disbursement's ID, which re-increases the Farmer's Ledger balance by the original amount once the Reversal itself takes effect; the original `CONFIRMED` Disbursement record is retained permanently, linked to its Reversal.

6. **Trigger / User Action:** A corrected payout is needed after a Reversal.
   → **System Response:** The system requires a **new** Disbursement to be created through the normal `INITIATED → CONFIRMED` lifecycle — never a resurrection or in-place edit of the original.

**Functional Requirements:**

| Req. ID            | Requirement Statement                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    | Priority |
| ------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| `REQ-FUNC-DISB.1`  | The system shall allow a Collection Center Admin to create a Disbursement for a Farmer, capturing exactly the attributes defined in knowledge_base.md §2's Disbursement entity: Farmer ID, Collection Center Admin ID, method (ENUM: `BANK` \| `CASH`), amount, date, frequency context (weekly/monthly, per Collection Center configuration), and a Proof of Payment file reference. The Disbursement shall be created in `INITIATED` status, per **Rule 5**.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Collection Center Admin initiating a Disbursement for a Farmer`<br>`When the Disbursement is created with method, amount, date, and frequency context`<br>`Then the Disbursement record is created in INITIATED status`<br>`And the Farmer's Ledger balance is unchanged at this point`                                                                                                                                                                                                                                                                                                                  | [High]   |
| `REQ-FUNC-DISB.2`  | The system shall only permit a `BANK` Disbursement method for a Farmer who has bank account details on file (per `REQ-FUNC-FARMCC.3`); a Farmer with no bank account details on file shall only be eligible for `CASH` Disbursement, per **Rule 5**.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer with no bank account details on file`<br>`When a Collection Center Admin attempts to initiate a BANK Disbursement for that Farmer`<br>`Then the system rejects the Disbursement`<br>`And only CASH Disbursement remains available for that Farmer`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          | [High]   |
| `REQ-FUNC-DISB.3`  | The system shall require a mandatory Proof of Payment (PDF or photo) upload for **every** Disbursement, regardless of method (`BANK` or `CASH`), with no exception path — per **Rule 5** and the Proof of Payment entity's "never optional" definition in knowledge_base.md §1.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Disbursement in INITIATED status, for either BANK or CASH method`<br>`When an attempt is made to transition it toward CONFIRMED without a Proof of Payment file`<br>`Then the system rejects the transition`<br>`And no exception path exists for either method to bypass Proof of Payment`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             | [High]   |
| `REQ-FUNC-DISB.4`  | The system shall transition a Disbursement through exactly the state sequence `INITIATED → PROOF_UPLOADED → CONFIRMED`, with no alternative state names or transition shortcuts, per **Rule 5** and **Invariant 5**. The `PROOF_UPLOADED` state shall be entered only upon Proof of Payment upload, and `CONFIRMED` shall be entered immediately upon that upload being accepted.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Disbursement in INITIATED status`<br>`When the Admin uploads a valid Proof of Payment`<br>`Then the Disbursement transitions to PROOF_UPLOADED and then to CONFIRMED`<br>`And no other state name or shortcut transition is possible`                                                                                                                                                                                                                                                                                                                                                                                                                                                 | [High]   |
| `REQ-FUNC-DISB.5`  | The system shall apply the Disbursement's Ledger-reducing effect on exactly one transition — `PROOF_UPLOADED → CONFIRMED` — per **Invariant 5**, invoking the single Ledger-mutation module defined in `REQ-FUNC-LEDGER.5`. The Farmer's Ledger balance must be provably unchanged while the Disbursement is in `INITIATED` or `PROOF_UPLOADED` state.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Disbursement moving from INITIATED to PROOF_UPLOADED`<br>`When that transition occurs`<br>`Then the Farmer's Ledger balance remains unchanged`<br>`When the Disbursement then transitions from PROOF_UPLOADED to CONFIRMED`<br>`Then, and only then, the Ledger balance decreases by the Disbursement amount`                                                                                                                                                                                                                                                                                                                                                                                                    | [High]   |
| `REQ-FUNC-DISB.6`  | The system shall allow a Collection Center Admin to mark a `CONFIRMED` Disbursement as `DISPUTED`/`FLAGGED`, capturing a reason, without mutating any of its core fields (Farmer ID, amount, method, date), per **Rule 7** and **Invariant 8**. A `CONFIRMED` Disbursement shall never be edited or deleted in place.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a CONFIRMED Disbursement`<br>`When a Collection Center Admin marks it DISPUTED/FLAGGED with a reason`<br>`Then its core fields (Farmer ID, amount, method, date) remain unchanged`<br>`And the original record is never deleted`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    | [High]   |
| `REQ-FUNC-DISB.7`  | The system shall allow creation of a **Reversal Disbursement** for a `DISPUTED`/`FLAGGED` Disbursement — a negative-effect entry referencing the original Disbursement's ID, requiring its own Proof of Payment/justification before it takes effect, per **Rule 7**, item 2. Once the Reversal takes effect, it shall re-increase the Farmer's Ledger balance by exactly the original Disbursement's amount, per **Invariant 7**.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a DISPUTED/FLAGGED Disbursement of amount X`<br>`When a Reversal Disbursement referencing it is created and its own Proof of Payment/justification is attached`<br>`Then, once the Reversal takes effect, the Farmer's Ledger balance increases by exactly X`<br>`And the increase is exactly the additive inverse of the original Disbursement amount, no more and no less`                                                                                                                                                                                                                                                           | [High]   |
| `REQ-FUNC-DISB.8`  | **`[TBD — see Appendix G]`** The system shall, in the currently-adopted interpretation, permit a Reversal Disbursement to be created and take effect based solely on the initiating Collection Center Admin's own action — i.e. a self-approved Reversal, with no distinct second-approver identity required. **This is explicitly flagged as an open question per Rule 7**: whether a Reversal requires approval from someone above the initiating Admin remains unresolved in knowledge_base.md. Should approval be required in a future revision, this requirement and Invariant 8's state machine will need an additional state and a corresponding new invariant.<br><br>**Executable Acceptance Criteria (Gherkin) — current adopted behavior:**<br>`Given a Collection Center Admin who both flagged a Disbursement as DISPUTED and created its Reversal`<br>`When the Reversal's own Proof of Payment/justification is attached`<br>`Then the Reversal takes effect without requiring a second, distinct approver identity`<br>`(This scenario is explicitly marked as pending confirmation, not as a settled design decision.)` | [Medium] |
| `REQ-FUNC-DISB.9`  | The system shall, whenever a corrected payout is needed after a Reversal, require the creation of a **new** Disbursement through the normal `INITIATED → CONFIRMED` lifecycle — never a resurrection, reopening, or in-place edit of the original Disbursement — per **Rule 7**, item 3.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Reversed Disbursement`<br>`When a corrected payout to the same Farmer is needed`<br>`Then a brand-new Disbursement is created via the standard INITIATED lifecycle`<br>`And the original Disbursement is never reopened or reused for the correction`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          | [High]   |
| `REQ-FUNC-DISB.10` | The system shall permanently retain the original `CONFIRMED` Disbursement record, linked to its Reversal (if any), so that the full history — original, dispute reason, Reversal, and any subsequent correcting Disbursement — remains visible for audit, per **Rule 7**, item 4.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given an original Disbursement that was later Reversed and corrected`<br>`When the audit history for that Farmer is inspected`<br>`Then the original Disbursement, its dispute reason, its Reversal, and the correcting Disbursement are all visible and linked`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              | [Medium] |
| `REQ-FUNC-DISB.11` | The system shall allow the Disbursement cadence (weekly or monthly) to be configured **per Collection Center**, rather than hardcoded system-wide, per **Rule 5**.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given two different Collection Centers with different configured Disbursement cadences`<br>`When each Center's Disbursement schedule is inspected`<br>`Then each reflects its own independently configured weekly or monthly cadence`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        | [Low]    |

**Implementation note (ADR-0011 D1) — REQ-FUNC-DISB.7:** "negative-effect" means the Reversal negates the original Disbursement's effect on the Farmer's balance. The Ledger entry itself is a positive `REVERSAL_INCREASE` of the original amount (Invariant 2), and the original's `DISBURSEMENT_DECREASE` entry is left as it is. The requirement text above is unchanged.

---

### 3.7 Component / Epic 7: Farmer Portal & Inquiry Management

**Description:** This component provides the optional, smartphone-only self-service experience for Farmers who own a smartphone: receipt history, profile viewing, dashboard analytics of their own progress, and Inquiry submission with SMS-delivered replies. It is architecturally distinct from the Collection Center Staff PWA (Component 2) — different user, different permission set, different purpose (self-service view, not data entry) — and depends on Component 1 (Authentication & RBAC) for Farmer Portal Session login and on Component 5 (SMS Receipt & Notification Service) for Inquiry-reply dispatch. Inquiry visibility scoping to the Farmer's own Collection Center is a hard data-access boundary in this component, not a UI-layer convenience.

**Priority (Component Level):** Medium

**Assigned To:** Solo Developer (Y.G.P.C. Thilakarathna) — Frontend/Backend

**Stimulus / Response Sequences:**

1. **Trigger / User Action:** A smartphone-enabled Farmer logs into their Farmer Portal Session.
   → **System Response:** The system grants access scoped exclusively to that Farmer's own receipt history, profile, dashboard analytics, and Inquiries — never another Farmer's records.

2. **Trigger / User Action:** A logged-in Farmer views their dashboard.
   → **System Response:** The system renders volume trend, average Fat%/SNF% quality trend, and monthly earnings trend, computed solely from that Farmer's own Milk Intake Record and Disbursement history.

3. **Trigger / User Action:** A logged-in Farmer submits an Inquiry.
   → **System Response:** The system persists the Inquiry, inheriting the Collection Center ID from the Farmer's own registered Collection Center, and makes it visible only to that Collection Center's Admin(s).

4. **Trigger / User Action:** A Collection Center Admin affiliated with Collection Center X attempts to view Inquiries.
   → **System Response:** The system returns only Inquiries submitted by Farmers registered to Collection Center X — Inquiries from Farmers registered to any other Collection Center are never visible to this Admin.

5. **Trigger / User Action:** A Collection Center Admin replies to a Farmer's Inquiry (feeding Component 5).
   → **System Response:** The reply is persisted against the Inquiry and, if the Farmer has Portal access, becomes viewable there alongside the original Inquiry, in addition to the SMS dispatch required by Component 5.

**Functional Requirements:**

| Req. ID              | Requirement Statement                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                | Priority |
| -------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| `REQ-FUNC-PORTAL.1`  | The system shall grant a Farmer Portal Session — per knowledge_base.md §2's Farmer Portal Session entity attributes (Farmer ID, login credentials, session token) — only to a Farmer whose account record marks them as smartphone-enabled, consistent with `REQ-FUNC-AUTH.2`. A Farmer Portal Session shall grant access exclusively to that Farmer's own records.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a smartphone-enabled Farmer with valid Farmer Portal credentials`<br>`When they log in`<br>`Then a Farmer Portal Session is created scoped exclusively to their own Farmer ID`<br>`And no access is granted to any other Farmer's records`                                                                                        | [High]   |
| `REQ-FUNC-PORTAL.2`  | The system shall allow a logged-in Farmer to view their own receipt history — the full set of SMS Receipts previously dispatched to them — within their Farmer Portal Session, per the Farmer Portal Session entity's behaviors in knowledge_base.md §2.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer with an active Farmer Portal Session`<br>`When they request their receipt history`<br>`Then only SMS Receipts dispatched to that Farmer are returned`                                                                                                                                                                                                                                                                               | [Medium] |
| `REQ-FUNC-PORTAL.3`  | The system shall allow a logged-in Farmer to view their own profile/contact details within their Farmer Portal Session, per knowledge_base.md §2's Farmer Portal Session entity.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer with an active Farmer Portal Session`<br>`When they request their profile view`<br>`Then only their own profile/contact details are returned`                                                                                                                                                                                                                                                                                                                                                               | [Medium] |
| `REQ-FUNC-PORTAL.4`  | The system shall present a dashboard-style analysis of the Farmer's own progress within their Farmer Portal Session, covering: volume trend, average Fat%/SNF% quality trend, and monthly earnings trend over time, per knowledge_base.md §2's Farmer Portal Session entity behaviors.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer with an active Farmer Portal Session and an existing Intake/Disbursement history`<br>`When they request their dashboard`<br>`Then the system returns their volume trend, quality trend, and earnings trend over time`                                                                                                                                                                                 | [Medium] |
| `REQ-FUNC-PORTAL.5`  | The system shall compute all Farmer Portal dashboard analytics **solely from that Farmer's own Milk Intake Record and Disbursement history** — the computation must never be joined against, or aggregated across, another Farmer's records, per **Invariant 9** and Constraint 8a's data-weaponization concern.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer's dashboard analytics computation`<br>`When the underlying query is inspected`<br>`Then it references only that Farmer's own Intake and Disbursement records`<br>`And no join or aggregation across any other Farmer's data occurs at any point`                                                                                                                            | [High]   |
| `REQ-FUNC-PORTAL.6`  | The system shall allow a logged-in Farmer to submit an Inquiry, capturing exactly the attributes defined in knowledge_base.md §2's Inquiry entity: Farmer ID, inquiry text/category, submission timestamp, and status. The Inquiry's Collection Center ID shall be automatically inherited from the submitting Farmer's own registered Collection Center — never entered or selectable by the Farmer.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer registered to Collection Center X submitting an Inquiry`<br>`When the Inquiry is created`<br>`Then its Collection Center ID is automatically set to X`<br>`And the Farmer is never given the option to select a different Collection Center`                                           | [High]   |
| `REQ-FUNC-PORTAL.7`  | The system shall make an Inquiry visible **only** to the Collection Center Admin(s) of the submitting Farmer's own registered Collection Center — never to Admins of any other Collection Center — enforced as a data-access boundary at the query/authorization layer, per **Rule 6** and **Invariant 6**.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer registered to Collection Center X submitting an Inquiry`<br>`And a Collection Center Admin affiliated with Collection Center Y, where X ≠ Y`<br>`When that Admin queries for Inquiries`<br>`Then the Inquiry from the Farmer at Collection Center X is never returned to the Admin at Collection Center Y`<br>`And this exclusion is enforced regardless of any UI-level filter` | [High]   |
| `REQ-FUNC-PORTAL.8`  | The system shall, when a Collection Center Admin replies to an Inquiry, persist the reply text and reply timestamp against that Inquiry record, per **Rule 6**. The reply-dispatch-via-SMS behavior itself is specified in `REQ-FUNC-SMS.4` and is not repeated here.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Collection Center Admin authorized to view a given Inquiry (per REQ-FUNC-PORTAL.7)`<br>`When they submit a reply`<br>`Then the reply text and reply timestamp are persisted against the Inquiry record`                                                                                                                                                                                                                       | [High]   |
| `REQ-FUNC-PORTAL.9`  | The system shall make a persisted Inquiry reply additionally viewable within the submitting Farmer's Farmer Portal Session, alongside the original Inquiry, if that Farmer has Farmer Portal access, per **Rule 6**. This Portal visibility is additive to, and never a substitute for, the SMS dispatch required by `REQ-FUNC-SMS.4`.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer with Farmer Portal access whose Inquiry has received a reply`<br>`When they view that Inquiry within their Farmer Portal Session`<br>`Then the reply text and timestamp are visible alongside the original Inquiry`                                                                                                                                   | [Medium] |
| `REQ-FUNC-PORTAL.10` | The system shall reject any attempt by a Farmer Portal Session to access another Farmer's receipt history, profile, dashboard analytics, or Inquiries, returning a standardized JSON error body `{ "success": false, "error": "Not authorized to access this resource" }`.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer Portal Session belonging to Farmer A`<br>`When a request is made for Farmer B's receipt history, profile, dashboard, or Inquiries`<br>`Then the system rejects the request with the standardized not-authorized error`                                                                                                                                                                                            | [High]   |

---

### 3.8 Component / Epic 8: PDPA Compliance & Data Subject Rights

**Description:** This component enforces LactoLedger's legal obligations under Sri Lanka's Personal Data Protection Act No. 9 of 2022 (PDPA), covering consent capture, encryption of PII and financial data, Data Subject access/erasure request handling, and data-minimization enforcement across every other component. It is a cross-cutting compliance layer rather than a standalone user-facing feature — it constrains and is enforced within Component 2 (Farmer & Collection Center Management, consent capture), Component 4 (Ledger Management, encryption), Component 6 (Disbursement Lifecycle, bank/Proof-of-Payment encryption), and Component 7 (Farmer Portal & Inquiry Management, analytics data-minimization).

**Priority (Component Level):** High

**Assigned To:** Solo Developer (Y.G.P.C. Thilakarathna) — Backend

**Stimulus / Response Sequences:**

1. **Trigger / User Action:** A Farmer is registered at a Collection Center (per Component 2).
   → **System Response:** The system requires a physical signature consent capture, digitally logged and timestamped, before the Farmer record is considered complete, per Constraint 2.

2. **Trigger / User Action:** A Farmer's PII, bank account details, or a Disbursement's Proof of Payment file is persisted anywhere in the system.
   → **System Response:** The system encrypts the data at rest using AES-256 and ensures it is transmitted only over HTTPS/TLS, per Constraint 4.

3. **Trigger / User Action:** A Farmer (or their authorized representative) submits a Data Subject access or erasure request.
   → **System Response:** The system logs the request and issues a substantive response — providing the requested data or completing the erasure — within 21 days, per Constraint 3.

4. **Trigger / User Action:** The Farmer Portal dashboard analytics feature (Component 7) computes a Farmer's own progress trends.
   → **System Response:** The system restricts data collection and computation to only what is necessary for that purpose, never repurposing it for cross-Farmer profiling, per Constraint 8 and Constraint 8a.

**Functional Requirements:**

| Req. ID            | Requirement Statement                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 | Priority |
| ------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| `REQ-FUNC-PDPA.1`  | The system shall apply PDPA (Personal Data Protection Act, No. 9 of 2022) protections to all Farmer PII and financial data, including bank account details and Proof of Payment images, treating these newly-added fields to the same standard as existing Ledger data, per **Constraint 1**.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer's bank account details and a Disbursement's Proof of Payment file`<br>`When they are stored or processed by the system`<br>`Then they are governed by the same PDPA-derived protections as the Farmer's Ledger data`                                                                                                                                                                                                                                                            | [High]   |
| `REQ-FUNC-PDPA.2`  | The system shall require a Farmer's non-digital consent — a physical signature captured at Collection Center registration — to be digitally logged and timestamped against the Farmer's record before that Farmer's registration is considered complete, per **Constraint 2**. This requirement is enforced jointly with `REQ-FUNC-FARMCC.2`.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer being registered at a Collection Center`<br>`When their physical signature is captured`<br>`Then the system digitally logs the consent event with a timestamp`<br>`And the Farmer's registration is not considered complete without this logged consent record`                                                                                                                                                                 | [High]   |
| `REQ-FUNC-PDPA.3`  | The system shall respond to a Farmer's Data Subject Rights request (access or erasure) within **21 days** of submission, per **Constraint 3**. The response shall either provide the requested data records or complete the erasure, as applicable.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer submits a Data Subject access or erasure request on Day 0`<br>`When 21 days elapse`<br>`Then the system has issued a substantive response — either the requested data or confirmation of erasure — no later than Day 21`                                                                                                                                                                                                                                                                                                  | [High]   |
| `REQ-FUNC-PDPA.4`  | The system shall encrypt Farmer PII and financial data at rest using **AES-256**, including — but not limited to — registered mobile number, bank account details, and Proof of Payment files, per **Constraint 4**. The consent flag and the consent timestamp are the one exception: they are stored in plaintext and protected by database access control only.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given any Farmer PII or financial data field, including bank account details and Proof of Payment files`<br>`When it is persisted to the database`<br>`Then it is encrypted at rest using AES-256`                                                                                                                                                                                                                                                                                                                                                 | [High]   |
| `REQ-FUNC-PDPA.5`  | The system shall secure all Farmer PII and financial data in transit — including bank account details and Proof of Payment file uploads — using **HTTPS/TLS**, with no plaintext transmission path, per **Constraint 4**.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a request that transmits Farmer PII, bank account details, or a Proof of Payment file`<br>`When that request travels between client and server`<br>`Then it is transmitted exclusively over HTTPS/TLS`                                                                                                                                                                                                                                                                                                                                                       | [High]   |
| `REQ-FUNC-PDPA.6`  | The system shall not require appointment of a Data Protection Officer (DPO) at solo-developer pilot scale, per **Constraint 5**. **`[TBD — see Appendix G: knowledge_base.md does not specify the concrete trigger condition (e.g. user-count threshold, data-volume threshold, or geographic-scale definition) at which a DPO becomes legally required; this must be resolved before any national-scale rollout, per Constraint 5's own note that the requirement is "not addressed by source documents."]`**<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given the system operating at solo-developer pilot scale`<br>`When its compliance posture is assessed`<br>`Then no DPO appointment is required at this scale`<br>`(The specific scale threshold that would change this is marked as an open question, not a settled figure.)` | [Low]    |
| `REQ-FUNC-PDPA.7`  | The system's SMS Receipt and Inquiry-reply dispatch (per Components 5 and 7) shall be costed at the per-SMS rate of the textit.biz plan (**rate to be confirmed**, ADR-0017, TBD-37), per **Constraint 6**. This is a cost-tracking/budgeting requirement and does not alter dispatch behavior itself, which is specified in `REQ-FUNC-SMS.1`–`REQ-FUNC-SMS.7`.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given the system's SMS dispatch volume over a billing period`<br>`When SMS costs are estimated or reconciled`<br>`Then the per-message rate used for estimation is the rate of the textit.biz plan (to be confirmed, ADR-0017); the code default 0.90 is a placeholder`                                                                                                                                                                                                                                | [Low]    |
| `REQ-FUNC-PDPA.8`  | The system's SMS dispatch (Components 5 and 7) shall meet the **under-5-second** latency target defined in **Constraint 7**. Full non-functional/performance treatment of this target is specified in §5.1 and is not repeated here; this entry exists solely to cross-reference the constraint's compliance relevance.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given an SMS Receipt or Inquiry-reply dispatch event`<br>`When dispatch latency is measured`<br>`Then it completes in under 5 seconds, per the SMART validation metric in Constraint 7`                                                                                                                                                                                                                                                                              | [Medium] |
| `REQ-FUNC-PDPA.9`  | The system shall collect and store only the Farmer, Collection Center, and financial data necessary for payment calculation and Disbursement execution, per **Constraint 8**'s data-minimization principle — including collecting only what is needed to execute a bank transfer reference for a Farmer's bank account details, never a full banking profile.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given a Farmer's bank account details being captured for Disbursement purposes`<br>`When the data fields collected are inspected`<br>`Then only bank name, account number, and account holder name are collected`<br>`And no additional banking-profile data (e.g. full statements, other account balances) is collected`                                                                                                      | [High]   |
| `REQ-FUNC-PDPA.10` | The system shall ensure the Farmer Portal dashboard analytics feature (per `REQ-FUNC-PORTAL.4`–`REQ-FUNC-PORTAL.5`) respects the data-minimization principle of **Constraint 8**, per **Constraint 8a**: it shall show a Farmer their own data back to them and shall never become a vector for cross-Farmer profiling or data repurposing by Aggregator Management or any other party.<br><br>**Executable Acceptance Criteria (Gherkin):**<br>`Given the Farmer Portal dashboard analytics feature`<br>`When its underlying data pipeline is inspected`<br>`Then it only ever surfaces a Farmer's own data back to that same Farmer`<br>`And no path exists by which this analytics data is aggregated or repurposed for cross-Farmer profiling by Aggregator Management or any other party`                                                        | [High]   |

> **Implementation note (REQ-FUNC-PDPA.3):** `[ASSUMPTION — docs/adr/0015-pdpa-compliance-and-data-subject-rights.md, TBD-37]` The request is logged and fulfilled through `/api/v1/pdpa/requests` (§4.3.4), stored in Appendix B.11 with `received_at` from the server clock and `due_at` equal to `received_at` plus 21 days. A Collection Center Staff or Admin logs it on behalf of the Farmer; an Admin fulfils it. Erasure pseudonymises personal fields and keeps Ledger and Disbursement records (TBD-33 option (b), still Open). "Authorized representative" is not defined and is out of scope.

> Amended 2026-10-26 (owner accepted): `REQ-FUNC-PDPA.4` now names the consent flag and consent timestamp as the one plaintext exception. Reason: they carry no identity content beyond `farmer_id`, and `chk_farmer_consent_consistency` and the SQL consent gate depend on them (ADR-0015 D2).

---

## 4. External Interface Requirements

### 4.1 User Interfaces

**UI Standards & Constraints:**

- **Framework & Styling:** React.js (Progressive Web Application), offline-first via IndexedDB and Service Workers for Collection Center Staff/Admin views, per Project Proposal E288549's Resource Requirements. Specific CSS/styling framework is `[TBD — see Appendix G: not specified in knowledge_base.md or the Proposal beyond "React.js (Frontend)"]`.
- **Design Paradigm:** Mobile/tablet-first responsive design — Collection Center Staff/Admin primarily operate on Android tablets or smartphones (per the Proposal's Hardware Requirements); the Farmer Portal is smartphone-only by definition; the Aggregator Management dashboard may assume a desktop-first layout given its "enterprise IT infrastructure" access profile (knowledge_base.md §2.3 Deep Research Note table).
- **Global Shell Components:** All authenticated Collection Center Staff/Admin views must include persistent navigation reflecting their Collection Center scope. A `/403` Forbidden page and `/404` Not Found page must be implemented across all three client surfaces (Collection Center Staff PWA, Farmer Portal, Aggregator dashboard).
- **Offline-First Requirement:** The Collection Center Staff/Admin PWA must remain operable during connectivity loss, queuing Milk Intake Record submissions locally (IndexedDB) and synchronising via background sync upon reconnection, per the Deep Research Note's Client Layer description. Full reliability NFR treatment appears in §5.5.
- **Accessibility Standard:** `[TBD — see Appendix G: no WCAG level or specific accessibility target is defined in knowledge_base.md or the Proposal]`.
- **Error Display Standard:** All form validation errors must render inline, adjacent to the offending field, consistent with the Standard API Response Envelope's `error` field (§4.3.2).

**Primary Application Views:**

| View Name                                  | Route Path                        | Primary User Class(es)        | Description                                                                                                    |
| ------------------------------------------ | --------------------------------- | ----------------------------- | -------------------------------------------------------------------------------------------------------------- |
| Authentication View (Staff/Admin)          | `/login`                          | Collection Center Staff/Admin | Login form issuing a JWT scoped to the Admin's affiliated Collection Center, per REQ-FUNC-AUTH.1.              |
| Authentication View (Farmer Portal)        | `/portal/login`                   | Farmer (smartphone-enabled)   | Login form issuing a JWT scoped to the Farmer's own records, per REQ-FUNC-AUTH.2.                              |
| Milk Intake Entry View                     | `/intake/new`                     | Collection Center Staff/Admin | Form capturing Farmer ID, volume, LR/CLR, Fat% for a new Milk Intake Record, per Component 3.                  |
| Farmer & Collection Center Management View | `/farmers`, `/collection-centers` | Collection Center Staff/Admin | Registration and profile management for Farmers and Collection Centers, per Component 2.                       |
| Disbursement Management View               | `/disbursements`                  | Collection Center Staff/Admin | Initiation, Proof of Payment upload, confirmation, dispute/flag, and Reversal actions, per Component 6.        |
| Inquiry Inbox View                         | `/inquiries`                      | Collection Center Staff/Admin | Inquiries scoped to the Admin's own Collection Center only, per REQ-FUNC-PORTAL.7.                             |
| Farmer Portal Dashboard View               | `/portal/dashboard`               | Farmer (smartphone-enabled)   | Volume/quality/earnings trend analytics derived solely from the Farmer's own records, per REQ-FUNC-PORTAL.4–5. |
| Farmer Portal Receipt History View         | `/portal/receipts`                | Farmer (smartphone-enabled)   | Read-only view of the Farmer's own SMS Receipt history, per REQ-FUNC-PORTAL.2.                                 |
| Farmer Portal Inquiry Submission View      | `/portal/inquiries`               | Farmer (smartphone-enabled)   | Inquiry submission and reply viewing, per REQ-FUNC-PORTAL.6–9.                                                 |
| Aggregator Management Dashboard View       | `/aggregator/dashboard`           | Aggregator Management         | Read-only, macro-level, cross-Collection-Center analytics, per REQ-FUNC-AUTH.4. Signs in with `POST /api/v1/auth/aggregator/login` and reads the three aggregate routes of §4.3.4 (assumed contract, TBD-38). |
| 403 Forbidden Page                         | `/403`                            | All Users                     | Rendered on RBAC/authorization rejection, per REQ-FUNC-AUTH.3, REQ-FUNC-AUTH.6, REQ-FUNC-PORTAL.10.            |
| 404 Not Found Page                         | `/404`                            | All Users                     | Rendered on invalid route or resource lookup.                                                                  |

_See **Appendix E** for UI wireframe images for each view listed above._

### 4.2 Hardware Interfaces

LactoLedger is a browser-based Progressive Web Application and has no direct, protocol-level hardware interfaces (e.g., no barcode scanner or RFID reader integration) in the current release scope. Interaction occurs through standard device I/O: touchscreen/keyboard input on Android tablets or smartphones (Collection Center Staff/Admin, per the Proposal's Hardware Requirements), and standard smartphone browser I/O (Farmer Portal). The one hardware-adjacent dependency in scope is device **camera or file-picker access**, used for capturing/uploading Proof of Payment images (PDF or photo) during the Disbursement lifecycle (Component 6):

| Interface                | Hardware Component                  | Interaction Type                                               | Protocol                  | Notes                                                                                                        |
| ------------------------ | ----------------------------------- | -------------------------------------------------------------- | ------------------------- | ------------------------------------------------------------------------------------------------------------ |
| Proof of Payment Capture | Device camera or local file storage | Photo capture or file selection, uploaded as a file attachment | HTTPS multipart/form-data | Mandatory for every Disbursement, per REQ-FUNC-DISB.3; no scanner/RFID/GPS hardware is otherwise integrated. |

### 4.3 Software Interfaces & API Contracts

#### 4.3.1 Frontend–Backend API Contract

| Property           | Specification                                                                                                                                                                                                                                                                                                                                                                                                           |
| ------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Protocol**       | HTTP/1.1 via RESTful architectural style, over HTTPS                                                                                                                                                                                                                                                                                                                                                                    |
| **Data Format**    | JSON — `Content-Type: application/json` for all request/response bodies, except Proof of Payment upload endpoints, which use `multipart/form-data`                                                                                                                                                                                                                                                                      |
| **Authentication** | JWT transmitted in the `Authorization: Bearer <token>` HTTP header for all protected endpoints. The JWT payload encodes the caller's role (`FARMER`, `COLLECTION_CENTER_STAFF`, `COLLECTION_CENTER_ADMIN`, or `AGGREGATOR_MANAGEMENT` — the exact enum values used internally to represent the three Glossary tiers) and, where applicable, the affiliated Collection Center ID or own Farmer ID, per REQ-FUNC-AUTH.1–4 |
| **CORS Policy**    | The server shall permit requests only from the designated frontend origin(s) — the Collection Center Staff/Admin PWA origin and the Farmer Portal origin — configurable via a `CORS_ORIGIN` environment variable. All other origins shall be rejected with HTTP 403 (implemented with the framework's own plain-text body `Invalid CORS request`, not the standard envelope; ADR-0015 D22)                                                                                                                                                     |
| **API Versioning** | All internal API routes shall be namespaced under `/api/v1/` for forward compatibility                                                                                                                                                                                                                                                                                                                                  |
| **Error Strategy** | All errors shall be returned as non-2xx HTTP responses with a standardized JSON error body — see §4.3.2                                                                                                                                                                                                                                                                                                                 |

#### 4.3.2 Standard API Response Envelope

All internal LactoLedger API endpoints must return responses conforming to the following standardized JSON structure:

```json
{
  "success": true | false,
  "data": "<object | array | null — primary payload on success; null on error>",
  "error": "<string | null — human-readable error message on failure; null on success>",
  "meta": {
    "total": "<integer — total record count for paginated endpoints>",
    "page": "<integer — current page number>",
    "limit": "<integer — records per page>",
    "totalPages": "<integer>"
  }
}
```

| Field     | Data Type                 | Description                                                                                                                                                        |
| --------- | ------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `success` | `boolean`                 | `true` if the operation completed without error; `false` otherwise.                                                                                                |
| `data`    | `object \| array \| null` | The primary payload of the response. `null` on error responses.                                                                                                    |
| `error`   | `string \| null`          | A human-readable, non-disclosive error description (e.g., matching the standardized error bodies defined in §3's requirement tables). `null` on success responses. |
| `meta`    | `object \| null`          | Optional pagination metadata, used for endpoints such as Inquiry Inbox listings or Farmer receipt history. Omitted on non-paginated responses.                     |

#### 4.3.3 Backend–Database Interface

The Application Tier shall communicate with the MySQL Data Tier exclusively via an ORM or query-builder layer providing parameterized queries — direct SQL string interpolation in application code is prohibited to prevent SQL injection vulnerabilities, per the Design and Implementation Constraints in §2.5. `[TBD — see Appendix G: knowledge_base.md and the Proposal specify the database engine (MySQL) but do not specify a particular ORM/migration tool; the Proposal's Resource Requirements list only "MySQL Community Edition (Database)" without naming a Java/Spring Boot data-access library — e.g. Spring Data JPA/Hibernate, or a raw JDBC + migration-tool approach]`. All schema changes shall be managed through versioned migration files, never applied ad hoc against the production database, consistent with the git-committed, versioned-change principle established for knowledge_base.md itself. The data-access client shall manage the database connection pool to prevent exhaustion under concurrent load, particularly during the "morning rush" (6:00–9:00 AM) traffic spike described in the Deep Research Note.

#### 4.3.4 Data Dictionary: Core API JSON Payloads

---

##### POST /api/v1/farmers — Request Payload

_Description:_ Registers a new Farmer at the caller's own Collection Center with consent not yet captured and a Ledger balance of zero (REQ-FUNC-FARMCC.1, REQ-FUNC-FARMCC.7). The Collection Center comes only from the JWT; a `collectionCenterId` (or any other unknown field) in the body is ignored. Callable by Collection Center Staff and Admin alike (TBD-07).

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `mobileNumber` | `string` | required \| trimmed \| max: 20 characters \| unique | Registered mobile number. No format rule exists in this SRS. |
| `phoneType` | `string` | required \| `FEATURE_PHONE` or `SMARTPHONE` | Decides Farmer Portal eligibility only, never SMS Receipt eligibility. |
| `contactDetails` | `string` | optional \| trimmed \| max: 255 characters | Profile/contact details; a blank value is stored as `null`. |

_HTTP Success Response:_ `201 Created` — body conforms to the Standard Response Envelope. `data` is the Farmer: `farmerId`, `collectionCenterId`, `mobileNumber`, `phoneType`, `consentSignatureCaptured`, `consentTimestamp` (ISO-8601 UTC, `null` until consent) and `registrationComplete`. It never contains the ledger balance, bank details or credentials.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | Missing, `null`, empty or whitespace-only `mobileNumber` (REQ-FUNC-FARMCC.7) | `{ "success": false, "data": null, "error": "Registered mobile number is required", "meta": null }` |
| `400 Bad Request` | Missing or unknown `phoneType`, `mobileNumber` longer than 20 or `contactDetails` longer than 255 characters, or an unreadable body | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `409 Conflict` | `mobileNumber` is already registered, at this or another Collection Center (the unique index is global; ADR-0006 D7; after ADR-0015 D1 it is on `mobile_number_hash`) | `{ "success": false, "data": null, "error": "Mobile number already registered", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Staff or Admin (a Farmer or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### POST /api/v1/farmers/:id/consent — No Request Body

_Description:_ Digitally logs the physical-signature consent of a Farmer of the caller's own Collection Center, with a server-side UTC timestamp that a client cannot supply (REQ-FUNC-FARMCC.2, REQ-FUNC-PDPA.2). First call wins: a repeat call changes nothing and returns the original record. The Epic 5 Milk Intake endpoint must check this consent before creating a Milk Intake Record.

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope. `data` is the Farmer: `farmerId`, `collectionCenterId`, `mobileNumber`, `phoneType`, `consentSignatureCaptured`, `consentTimestamp` (ISO-8601 UTC, `null` until consent) and `registrationComplete`. It never contains the ledger balance, bank details or credentials.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `404 Not Found` | `:id` does not exist or belongs to another Collection Center (indistinguishable) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Staff or Admin (a Farmer or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### PUT /api/v1/farmers/:id/bank-details — Request Payload

_Description:_ Adds bank account details to a Farmer of the caller's own Collection Center, or replaces all three values at once (REQ-FUNC-FARMCC.3). Details can be replaced but not removed. The account number is encrypted before it is stored (ADR-0006 D3, TBD-16 open); a Farmer with details on file becomes eligible for Bank Disbursement.

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `bankName` | `string` | required \| trimmed \| max: 100 characters | Name of the bank. |
| `accountNumber` | `string` | required \| trimmed \| max: 50 characters and 150 UTF-8 bytes | Bank account number. No format rule exists in this SRS (TBD-16). |
| `accountHolderName` | `string` | required \| trimmed \| max: 100 characters | Name of the account holder. |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` containing `farmerId`, `bankName`, `maskedAccountNumber` (only the last four characters when the number has at least 8 characters, otherwise fully masked), `accountHolderName` and `bankDisbursementEligible` (`true`). Responses never contain the full account number, the stored ciphertext or the ledger balance.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | Any field missing, `null`, blank or over its maximum, or an unreadable body; nothing is written | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `404 Not Found` | `:id` does not exist or belongs to another Collection Center (indistinguishable) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Staff or Admin (a Farmer or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### PATCH /api/v1/farmers/:id/phone-type — Request Payload

_Description:_ Changes the phone type of a Farmer of the caller's own Collection Center (REQ-FUNC-FARMCC.4). Setting the current value is a successful no-op. It never affects SMS Receipt eligibility (Rule 4) and neither issues nor clears Farmer Portal credentials (TBD-20 open); an existing Portal token stays valid until it expires (TBD-06).

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `phoneType` | `string` | required \| `FEATURE_PHONE` or `SMARTPHONE` | The new phone type. |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` containing `farmerId`, `phoneType` and `farmerPortalEligible` (`true` only for `SMARTPHONE`).

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | Missing, `null` or unknown `phoneType`, or an unreadable body; nothing is written | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `404 Not Found` | `:id` does not exist or belongs to another Collection Center (indistinguishable) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Staff or Admin (a Farmer or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### POST /api/v1/collection-centers — Request Payload

_Description:_ Creates a Collection Center record with a system-generated ID, a name and a region, and nothing else (REQ-FUNC-FARMCC.5, REQ-FUNC-FARMCC.8). Collection Center Admin only (ADR-0006 D5). Duplicate names are allowed because Appendix B.2 has no unique constraint.

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `name` | `string` | required \| trimmed \| max: 150 characters | Center name. |
| `region` | `string` | required \| trimmed \| max: 100 characters | Region of the island-wide network. |

_HTTP Success Response:_ `201 Created` — body conforms to the Standard Response Envelope with `data` containing `collectionCenterId`, `name`, `region` and `disbursementFrequency` (a new center shows the default `MONTHLY`, TBD-28).

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | `name` or `region` missing, `null`, blank or over its maximum, or an unreadable body | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Admin (Staff, Farmer and Aggregator Management are refused; ADR-0006 D5) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### PUT /api/v1/collection-centers/:id/disbursement-frequency — Request Payload

_Description:_ Sets the Disbursement cadence of the caller's own Collection Center (REQ-FUNC-DISB.11, Rule 5; REQ-FUNC-FARMCC.5). `:id` must be the caller's own center. Collection Center Admin only (assumption under TBD-07: `SET_DISBURSEMENT_FREQUENCY`). Changing the cadence never alters an existing Disbursement: each keeps its own `frequency_context`; only a new Disbursement must match the new cadence. The change is not recorded in an audit trail (ADR-0013).

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `disbursementFrequency` | `string` | required \| ENUM: `'WEEKLY'` \| `'MONTHLY'` | The new cadence. |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` containing `collectionCenterId`, `name`, `region` and `disbursementFrequency`.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | `disbursementFrequency` missing, `null` or not `WEEKLY`/`MONTHLY`, or an unreadable body; nothing is changed | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `404 Not Found` | `:id` is not the caller's own Collection Center, or does not exist (indistinguishable) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Admin (Staff, Farmer and Aggregator Management are refused) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### POST /api/v1/collection-centers/:id/staff — Request Payload

_Description:_ Creates a Collection Center Staff or Admin account affiliated exclusively with the caller's own Collection Center (REQ-FUNC-FARMCC.6; single affiliation per TBD-08). `:id` must be the caller's own center; the center is never taken from the body. Collection Center Admin only (ADR-0006 D5). The password is stored only as a BCrypt hash.

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `username` | `string` | required \| 1 to 50 non-whitespace characters \| unique (case-insensitive) | Login identifier; the same rule as the staff login request, so every created account can log in. |
| `password` | `string` | required \| min: 8 characters \| max: 72 UTF-8 bytes | Initial password. The minimum is an assumption (TBD-23); the maximum is the BCrypt limit. |
| `role` | `string` | required \| `STAFF` or `ADMIN` | Sub-role of the new account. |

_HTTP Success Response:_ `201 Created` — body conforms to the Standard Response Envelope with `data` containing `staffId`, `username`, `role` and `collectionCenterId`. Responses never contain the password or its hash.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | Invalid `username`, `password` or `role`, or an unreadable body; no account is created | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `404 Not Found` | `:id` is not the caller's own Collection Center, or does not exist (indistinguishable; no hashing happens) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `409 Conflict` | `username` is already in use anywhere in the system (discloses that it exists; accepted for an Admin-only action) | `{ "success": false, "data": null, "error": "Username already in use", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Admin (Staff, Farmer and Aggregator Management are refused; ADR-0006 D5) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### GET /api/v1/farmers — Query Parameters

_Description:_ Lists the Farmers registered at the caller's own Collection Center, paginated (REQ-NF-PERF-1.4, Appendix E.3). Farmers of other centers never appear, in the page or in `total`. Callable by Collection Center Staff and Admin alike (TBD-07).

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `page` | `integer` | optional \| default: 1 \| min: 1 | Page number, starting at 1. |
| `limit` | `integer` | optional \| default: 20 \| min: 1, max: 100 | Records per page. |
| `search` | `string` | optional \| trimmed \| max: 20 characters | Exact mobile number, matched against `mobile_number_hash` after the same normalisation as at registration (at most one Farmer matches); a prefix no longer matches. Changed from "prefix of the mobile number" by ADR-0015 D1 (the number is encrypted). `[TBD — see Appendix G, TBD-37]` |
| `sort` | `string` | optional \| `createdAt` \| default: `createdAt` | Sort column; ties are broken by `farmerId`. The `mobileNumber` option is removed by ADR-0015 D1 (ciphertext cannot be ordered); `sort=mobileNumber` is a `400 Invalid request`. `[TBD — see Appendix G, TBD-37]` |
| `order` | `string` | optional \| `asc` or `desc` \| default: `desc` | Sort direction. |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` an array of Farmers, each with `farmerId`, `mobileNumber`, `phoneType`, `registrationComplete`, `bankDisbursementEligible` and `createdAt` (ISO-8601, `null` when unknown). `meta` contains `total`, `page`, `limit` and `totalPages` (REQ-NF-PERF-1.4, §4.3.2). An empty result is `200` with an empty array and `total` 0.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | `page` or `limit` out of range or not a number, unknown `sort` or `order`, or `search` longer than 20 characters | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Staff or Admin (a Farmer or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### GET /api/v1/farmers/:id — No Request Body

_Description:_ Returns one Farmer of the caller's own Collection Center. The view never contains the account number (masked or not), the ledger balance or any credential (ADR-0006 addendum 4).

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` containing `farmerId`, `collectionCenterId`, `mobileNumber`, `phoneType`, `contactDetails`, `consentSignatureCaptured`, `consentTimestamp`, `registrationComplete`, `bankName`, `accountHolderName`, `bankDisbursementEligible` and `farmerPortalEligible`.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `404 Not Found` | `:id` does not exist or belongs to another Collection Center (indistinguishable) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Staff or Admin (a Farmer or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### GET /api/v1/farmers/:id/ledger/audit — No Request Body

_Description:_ Replays the Farmer's Ledger history (the sum of every `ledger_entry.amount`, increases positive and decreases negative) and returns it together with the stored `ledger_balance`, so the two can be compared (REQ-FUNC-LEDGER.7). Read-only: it writes nothing and takes no lock. Callable by a Collection Center Admin only, for a Farmer of the caller's own Collection Center. `[TBD — see Appendix G, TBD-07: Admin-only is an assumption]`

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` containing `replayedBalance`, `storedBalance` (both decimals with two places) and `consistent` (`true` when they are equal). A mismatch is still `200` with `consistent: false`; the divergence is logged internally as a data-integrity warning, and the log never holds balances or identifiers. A Farmer with no Ledger entries replays to `0.00`.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `404 Not Found` | `:id` does not exist or belongs to another Collection Center (indistinguishable) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Admin (a Staff, Farmer or Aggregator Management token; TBD-07 assumption) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### GET /api/v1/farmers/:id/ledger — No Request Body

_Description:_ Returns the current Ledger balance of a Farmer of the caller's own Collection Center (REQ-FUNC-LEDGER.1). Read-only: it writes nothing and takes no lock. Callable by Collection Center Staff and Admin alike. `[TBD — see Appendix G, TBD-07: Staff and Admin identical is an assumption]` `GET /api/v1/farmers/:id` is unchanged and still never contains the balance.

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` containing exactly `farmerId` and `balance` (a decimal with two places). No history and no timestamps are returned.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `404 Not Found` | `:id` does not exist or belongs to another Collection Center (indistinguishable) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Staff or Admin (a Farmer or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### PATCH /api/v1/farmers/:id/contact-details — Request Payload

_Description:_ Replaces the profile/contact details of a Farmer of the caller's own Collection Center (assumption from "profile management" in §3.2; ADR-0006 addendum 4). It changes no other column.

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `contactDetails` | `string` | optional \| trimmed \| max: 255 characters | New contact details; a blank or `null` value clears them (stored as `null`). |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` containing the Farmer detail described for `GET /api/v1/farmers/:id`.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | `contactDetails` longer than 255 characters, or an unreadable body; nothing is written | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `404 Not Found` | `:id` does not exist or belongs to another Collection Center (indistinguishable) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Staff or Admin (a Farmer or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### GET /api/v1/collection-centers — Query Parameters

_Description:_ Lists the Collection Centers visible to the caller: only the caller's own center (REQ-FUNC-AUTH.3), so `total` is 1. A center created through `POST /api/v1/collection-centers` is not visible to its creator (ADR-0006 addendum 4(d); TBD-18).

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `page` | `integer` | optional \| default: 1 \| min: 1 | Page number, starting at 1. |
| `limit` | `integer` | optional \| default: 20 \| min: 1, max: 100 | Records per page. |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` an array of `collectionCenterId`, `name`, `region` and `disbursementFrequency`. `meta` contains `total`, `page`, `limit` and `totalPages` (REQ-NF-PERF-1.4, §4.3.2).

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | `page` or `limit` out of range or not a number | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Staff or Admin (a Farmer or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### GET /api/v1/collection-centers/:id — No Request Body

_Description:_ Returns the caller's own Collection Center.

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` containing `collectionCenterId`, `name`, `region` and `disbursementFrequency`.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `404 Not Found` | `:id` is not the caller's own Collection Center, or does not exist (indistinguishable) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Staff or Admin (a Farmer or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### GET /api/v1/collection-centers/:id/staff — Query Parameters

_Description:_ Lists the Staff and Admin accounts of the caller's own Collection Center, ordered by `username` (Appendix E.3). The response never contains a password or its hash.

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `page` | `integer` | optional \| default: 1 \| min: 1 | Page number, starting at 1. |
| `limit` | `integer` | optional \| default: 20 \| min: 1, max: 100 | Records per page. |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` an array of `staffId`, `username`, `role` and `collectionCenterId`. `meta` contains `total`, `page`, `limit` and `totalPages` (REQ-NF-PERF-1.4, §4.3.2).

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | `page` or `limit` out of range or not a number | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `404 Not Found` | `:id` is not the caller's own Collection Center, or does not exist (indistinguishable) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Collection Center Staff or Admin (a Farmer or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### POST /api/v1/intakes — Request Payload

_Description:_ Creates a new Milk Intake Record for a Farmer at a Collection Center, triggering NF/SNF/payout computation (Component 3), a Ledger balance increase (Component 4), and an SMS Receipt dispatch (Component 5).

| Field                | Data Type | Constraints                    | Description                                                                                                                |
| -------------------- | --------- | ------------------------------ | -------------------------------------------------------------------------------------------------------------------------- |
| `farmerId`           | `string`  | required                       | Unique Farmer ID of the Farmer delivering milk, per knowledge_base.md §2's Milk Intake Record entity.                      |
| `collectionCenterId` | `string`  | required                       | Unique Collection Center ID where the Intake was recorded.                                                                 |
| `volumeLiters`       | `decimal` | required \| min: 0 (exclusive) | Volume of milk delivered, in liters.                                                                                       |
| `lr`                 | `decimal` | required                       | Lactometer Reading (LR) — per Rule 1; treated as CLR pending resolution of the open ambiguity flagged in REQ-FUNC-PRICE.2. Stored in `lr_clr` (TBD-01). |
| `fatPercent`         | `decimal` | required \| min: 0, max: 100   | Fat% (Gerber test result).                                                                                                 |

_Binding:_ Only the five fields above are bound. Any other field (including `nf`, `snf`, `payoutAmount` and any timestamp) is ignored, so a client cannot override a computed value (INV-01). Decimals are JSON numbers with at most 2 decimals. The Collection Center must be the caller's own (REQ-FUNC-AUTH.3).

_HTTP Success Response:_ `201 Created` — body conforms to the Standard Response Envelope with `data` containing exactly `intakeId`, `farmerId`, `collectionCenterId`, `volumeLiters`, `lr`, `fatPercent`, `snf`, `nf`, `payoutAmount` and `intakeTimestamp`. Decimals are JSON numbers at the Appendix B.4 column scales: `volumeLiters`, `lr`, `fatPercent`, `snf` and `payoutAmount` with 2 decimals, `nf` with 4. `intakeTimestamp` is the server time as ISO-8601 UTC with `Z` (for example `2026-10-18T04:30:15Z`). The response never contains the Ledger balance or the Farmer's mobile number. A replay of an earlier request (same `Idempotency-Key`, same values) returns `200 OK` with exactly the same body instead (REQ-NF-RELY-5.2, ADR-0019).

_Headers:_ `Idempotency-Key` is **required** (REQ-NF-RELY-5.2, ADR-0019): a UUID the client creates once per Intake and sends unchanged on every attempt. The first request with a key creates the Intake (`201`). A repeat with the same key and the same values (decimals compared by value, so `10` and `10.00` are the same) returns `200 OK` with the original record (the same `data` as the `201`) and creates no Intake, Ledger entry, event or SMS Receipt. The same key with different values returns `409`. A key is scoped to the caller's own Collection Center (from the token): two centers can use the same key independently. A request that fails (any 4xx or 5xx) does not consume its key. Keys are not purged (TBD-24 is open). `X-Recorded-At` is still ignored: no error, no effect, and the Intake time is the server clock (TBD-25 is open).

_HTTP Error Responses:_

| Status Code        | Condition                                                                                                                                                   | Error Body                                                                                                 |
| ------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------- |
| `400 Bad Request`  | Missing, negative, zero (volume), over-scale, out-of-range or non-numeric `volumeLiters`, `lr` or `fatPercent`, or malformed JSON, per REQ-FUNC-PRICE.7    | `{ "success": false, "data": null, "error": "Invalid or missing intake measurement", "meta": null }`        |
| `400 Bad Request`  | Blank `farmerId`, or an `Idempotency-Key` that is present but not a UUID (36 characters, 8-4-4-4-12 hex digits, any letter case)                                                                                                                                            | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }`                              |
| `400 Bad Request`  | The `Idempotency-Key` header is missing (REQ-NF-RELY-5.2) | `{ "success": false, "data": null, "error": "Idempotency-Key header is required", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22: ADR-0002 D1 chose these texts and the four-field envelope over the older two-field examples)                     | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }`      |
| `403 Forbidden`    | A Farmer or Aggregator Management token, a `collectionCenterId` that is not the caller's own, or a missing or blank `collectionCenterId`                    | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }`      |
| `404 Not Found`    | The Farmer does not exist, belongs to another Collection Center, or has no logged consent record (REQ-FUNC-FARMCC.2); the three causes are indistinguishable | `{ "success": false, "data": null, "error": "Farmer not found or registration incomplete", "meta": null }`  |
| `409 Conflict`     | The `Idempotency-Key` was already used by the caller's Collection Center with a different request (REQ-NF-RELY-5.2). Nothing is written. | `{ "success": false, "data": null, "error": "Idempotency-Key was already used with a different request", "meta": null }` |


---

##### GET /api/v1/disbursements — Query Parameters

_Description:_ `[ASSUMED CONTRACT — TBD-39]` Lists the Disbursements of the caller's Collection Center, newest first (`created_at` descending, then `disbursement_id` descending), for the Disbursement history screen. Callable by Collection Center Staff and Admin (assumption under TBD-07); a Farmer or Aggregator Management token is `403`. Read-only: no lock and no Ledger call.

| Parameter  | Data Type | Constraints                          | Description                                                                 |
| ---------- | --------- | ------------------------------------ | --------------------------------------------------------------------------- |
| `status`   | `string`  | optional \| a Disbursement status    | Only Disbursements in this status.                                          |
| `farmerId` | `string`  | optional \| blank means no filter    | Only this Farmer's Disbursements. A Farmer of another center gives `200` with an empty page. |
| `page`     | `integer` | optional \| min: 1 \| default: 1      | Page number, counted from 1.                                                |
| `limit`    | `integer` | optional \| 1 to 100 \| default: 20  | Entries per page.                                                           |

_HTTP Success Response:_ `200 OK` — `data` an array of Disbursements, `meta` holding `total`, `page`, `limit` and `totalPages`. Each has:

| Field                       | Data Type        | Description                                                                 |
| --------------------------- | ---------------- | --------------------------------------------------------------------------- |
| `disbursementId`            | `string`         | The Disbursement's id.                                                      |
| `farmerId`                  | `string`         | The Farmer.                                                                 |
| `initiatingStaffId`         | `string`         | The Collection Center staff member who initiated (for a Reversal, approved) it. |
| `method`                    | `string`         | `'BANK'` or `'CASH'`.                                                       |
| `amount`                    | `decimal`        | At scale 2.                                                                 |
| `date`                      | `string`         | ISO 8601 date.                                                              |
| `frequencyContext`          | `string`         | `'WEEKLY'` or `'MONTHLY'`.                                                  |
| `status`                    | `string`         | The Disbursement's status.                                                  |
| `disputeReason`             | `string \| null` | Set once the Disbursement is flagged.                                       |
| `reversalOfDisbursementId`  | `string \| null` | On a Reversal, the original's id.                                           |
| `reversedByDisbursementId`  | `string \| null` | On an original, the id of the Reversal that undid it.                       |
| `createdAt`                 | `string \| null` | ISO 8601 date-time, nullable in the schema (Appendix B.6).                  |

No Proof of Payment or justification file reference is ever returned.

_HTTP Error Responses:_

| Status Code | Condition | Error Body |
| --- | --- | --- |
| `400 Bad Request` | Unknown `status`, `page` below 1, `limit` outside 1 to 100, or a non-numeric value | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | A Farmer or Aggregator Management token | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

---

##### GET /api/v1/disbursements/:id — No Request Body

_Description:_ `[ASSUMED CONTRACT — TBD-39]` Returns one Disbursement of the caller's Collection Center with the same fields as the list above. Callable by Collection Center Staff and Admin (assumption under TBD-07); a Farmer or Aggregator Management token is `403`.

_HTTP Success Response:_ `200 OK` — `data` is one Disbursement (fields as in the list above).

_HTTP Error Responses:_

| Status Code | Condition | Error Body |
| --- | --- | --- |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | A Farmer or Aggregator Management token | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |
| `404 Not Found` | The Disbursement does not exist or its Farmer belongs to another Collection Center (indistinguishable) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |

---

##### POST /api/v1/disbursements — Request Payload

_Description:_ Initiates a new Disbursement in `INITIATED` status for a Farmer (Component 6). Does not itself move funds or alter the Ledger balance.

| Field              | Data Type | Constraints                                 | Description                                                                                                  |
| ------------------ | --------- | ------------------------------------------- | ------------------------------------------------------------------------------------------------------------ |
| `farmerId`         | `string`  | required                                    | Farmer to be paid, per knowledge_base.md §2's Disbursement entity.                                           |
| `method`           | `string`  | required \| ENUM: `'BANK'` \| `'CASH'`      | Disbursement method; `'BANK'` requires the Farmer to have bank account details on file, per REQ-FUNC-DISB.2. |
| `amount`           | `decimal` | required \| min: 0 (exclusive)              | Disbursement amount.                                                                                         |
| `date`             | `string`  | required \| ISO 8601 UTC date               | Date the funds were sent/handed over externally.                                                             |
| `frequencyContext` | `string`  | required \| ENUM: `'WEEKLY'` \| `'MONTHLY'` \| must equal the center's configured cadence | The Collection Center's configured Disbursement cadence (`collection_center.disbursement_frequency`, Appendix B.2), per REQ-FUNC-DISB.11. A different value is rejected with `400 "Invalid request"` (TBD-28). |

_Headers:_ `Idempotency-Key` is **required** (REQ-NF-RELY-5.2, TBD-32, ADR-0022): a UUID the client creates once per Disbursement and sends unchanged on every attempt. The first request with a key creates the Disbursement (`201`). A repeat with the same key and the same values (the amount compared by value, so `10` and `10.00` are the same) returns `200 OK` with the record's **current** state (for example `CONFIRMED` after the Proof of Payment), and creates no Disbursement and no Ledger entry. The same key with different values returns `409`. A key is scoped to the caller's own Collection Center. A request that fails does not consume its key. Keys are not purged (TBD-24 is open). Two different keys for the same payment still create two Disbursements.

_HTTP Success Response:_ `201 Created` for a new Disbursement, `200 OK` for a replay — body conforms to the Standard Response Envelope with `data` containing the Disbursement record (new ones in `INITIATED` status).

_HTTP Error Responses:_

| Status Code        | Condition                                                                                                                           | Error Body                                                                                                                  |
| ------------------ | ----------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------- |
| `400 Bad Request`  | Blank `farmerId`; `method`, `date` or `frequencyContext` missing or unknown; `amount` missing, zero, negative, over 2 decimals or not fitting `DECIMAL(15,2)`; malformed JSON; `frequencyContext` different from the center's configured cadence (TBD-28) | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }`                                              |
| `400 Bad Request`  | `Idempotency-Key` header missing | `{ "success": false, "data": null, "error": "Idempotency-Key header is required", "meta": null }` |
| `400 Bad Request`  | `Idempotency-Key` present but not a UUID | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `409 Conflict`     | The key was already used by this center with a different request body | `{ "success": false, "data": null, "error": "Idempotency-Key was already used with a different request", "meta": null }` |
| `400 Bad Request`  | `method: 'BANK'` requested but Farmer has no bank account details on file                                                           | `{ "success": false, "data": null, "error": "Farmer is not eligible for Bank Disbursement", "meta": null }`                 |
| `409 Conflict`     | Disbursement `amount` would drive the Farmer's Ledger balance below zero at confirmation time (checked at creation per Invariant 4) | `{ "success": false, "data": null, "error": "Disbursement amount exceeds available Ledger balance", "meta": null }`         |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22)                                                                                          | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }`                      |
| `403 Forbidden`    | Caller is not a Collection Center Admin (Staff, Farmer and Aggregator Management tokens included; assumption under TBD-07, `CREATE_DISBURSEMENT`) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }`                      |
| `404 Not Found`    | The Farmer does not exist or belongs to another Collection Center. ADR-0005 G5 supersedes the 403 for a Farmer of another center: missing and out-of-scope are indistinguishable | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }`                                           |


---

##### PUT /api/v1/disbursements/:id/proof-of-payment — Request Payload

_Description:_ Uploads the mandatory Proof of Payment for an `INITIATED` Disbursement, transitioning it to `PROOF_UPLOADED` and then `CONFIRMED` (Component 6), which triggers the sole authorized Ledger balance decrease (Component 4, REQ-FUNC-LEDGER.3).

| Field       | Data Type          | Constraints                               | Description                                                                                          |
| ----------- | ------------------ | ----------------------------------------- | ---------------------------------------------------------------------------------------------------- |
| `proofFile` | `file` (multipart) | required \| content: PDF, JPEG or PNG (decided from the file's bytes, not its name or `Content-Type`) \| not empty \| at most the configured maximum size (placeholder 5 MB, TBD-29) | The Proof of Payment file, per Rule 5 and the Proof of Payment entity's "never optional" definition. The client file name is never stored or used. |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` containing the Disbursement record (the same fields as the `POST` response), now in `CONFIRMED` status. "Reflecting the Farmer's decreased Ledger balance" is read as the status change: the balance itself is not part of the body (assumption, ADR-0010 D10). The Proof of Payment file reference is never returned.

_HTTP Error Responses:_

| Status Code        | Condition                                                                                                                                                                                                                  | Error Body                                                                                                                     |
| ------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------ |
| `400 Bad Request`  | `proofFile` part missing, file empty, content not PDF/JPEG/PNG, or larger than the size limit (placeholder 5 MB, assumption, TBD-29); all four give the same text                                                          | `{ "success": false, "data": null, "error": "A valid Proof of Payment file (PDF or image) is required", "meta": null }`        |
| `409 Conflict`     | Disbursement is not currently in `INITIATED` status (e.g. already `CONFIRMED`, or `DISPUTED`/`FLAGGED`), including a concurrent upload that won                                                                            | `{ "success": false, "data": null, "error": "Disbursement is not in a state that accepts Proof of Payment", "meta": null }`    |
| `409 Conflict`     | `amount` is more than the Farmer's Ledger balance at confirmation time: the authoritative check under the Ledger lock (ADR-0008 D4); another confirmation may have used the balance since creation. The row stays `INITIATED` | `{ "success": false, "data": null, "error": "Disbursement amount exceeds available Ledger balance", "meta": null }`           |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22)                                                                                                                                                                                 | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }`                         |
| `403 Forbidden`    | Caller is not a Collection Center Admin (Staff, Farmer and Aggregator Management tokens included; assumption under TBD-07, `CONFIRM_DISBURSEMENT`)                                                                         | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }`                         |
| `404 Not Found`    | The Disbursement does not exist or its Farmer belongs to another Collection Center (ADR-0005 G5): the two are indistinguishable                                                                                            | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }`                                              |

---

##### POST /api/v1/disbursements/:id/flag — Request Payload

_Description:_ Marks a `CONFIRMED` Disbursement `DISPUTED` with a reason (Component 6, REQ-FUNC-DISB.6, Rule 7 item 1). No core field changes (Invariant 8) and the Ledger is not touched. `FLAGGED` is a reserved synonym that is never written (TBD-30).

| Field    | Data Type | Constraints                                  | Description                                                           |
| -------- | --------- | -------------------------------------------- | --------------------------------------------------------------------- |
| `reason` | `string`  | required \| not blank \| max: 500 characters | Why the Disbursement is disputed (e.g. "wrong amount", "wrong Farmer"). Stored as `dispute_reason`. |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` containing the Disbursement record (the same fields as the `POST /api/v1/disbursements` response), now in `DISPUTED` status.

_HTTP Error Responses:_

| Status Code        | Condition                                                                                                                                  | Error Body                                                                                                                       |
| ------------------ | ------------------------------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------- |
| `400 Bad Request`  | `reason` missing, blank or longer than 500 characters, or malformed JSON                                                                    | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }`                                                   |
| `409 Conflict`     | The Disbursement is not `CONFIRMED` (`INITIATED`, `PROOF_UPLOADED`, already `DISPUTED`/`FLAGGED`), or it is a Reversal row                  | `{ "success": false, "data": null, "error": "Only a CONFIRMED Disbursement may be flagged for reversal", "meta": null }`         |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22)                                                                                                 | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }`                           |
| `403 Forbidden`    | Caller is not a Collection Center Admin (assumption under TBD-07, `FLAG_DISBURSEMENT`)                                                      | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }`                           |
| `404 Not Found`    | The Disbursement does not exist or its Farmer belongs to another Collection Center (ADR-0005 G5)                                            | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }`                                                |

---

##### POST /api/v1/disbursements/:id/reversal — Request Payload

_Description:_ Creates a Reversal Disbursement for a `DISPUTED`/`FLAGGED` Disbursement (Component 6), referencing the original by ID and requiring its own justification file before taking effect, per Rule 7. The Reversal row copies the farmer, method, amount and frequency context from the original, has `date` = today, `initiating_staff_id` = the approving caller, status `CONFIRMED`, and increases the Farmer's Ledger balance by exactly the original amount (event `REVERSAL_INCREASE`, Invariants 2 and 7). At most one Reversal exists per original.

Request: `multipart/form-data`.

| Field               | Data Type          | Constraints                                                                                          | Description                                                                                                                                                                  |
| ------------------- | ------------------ | ---------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `justificationFile` | `file` (multipart) | required \| content: PDF, JPEG or PNG (by bytes) \| not empty \| at most the configured maximum (TBD-29)  | Proof/justification for the Reversal, per Rule 7, item 2. Stored encrypted; its opaque reference goes in `reversal_justification_file_ref` and is never returned.             |
| `reason`            | `string` (text field) | required \| not blank \| max: 500 characters                                                      | Reason for the reversal. Validated but not stored: the `dispute_reason` on the original is the record (no column in B.6, TBD-30).                                            |

_HTTP Success Response:_ `201 Created` — body conforms to the Standard Response Envelope with `data` containing the new Reversal Disbursement record (the same fields as the `POST /api/v1/disbursements` response, status `CONFIRMED`) plus `reversalOfDisbursementId`, the id of the original. **`[TBD — see Appendix G: whether creating this Reversal itself requires a second, distinct approver identity, per Rule 7's open approval question and REQ-FUNC-DISB.8, remains unresolved; this endpoint currently reflects the self-approved interpretation.]`**

_HTTP Error Responses:_

| Status Code        | Condition                                                                                                                                         | Error Body                                                                                                                              |
| ------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------- |
| `400 Bad Request`  | Original Disbursement is not currently `DISPUTED`/`FLAGGED`                                                                                        | `{ "success": false, "data": null, "error": "Disbursement must be flagged before a Reversal can be created", "meta": null }`            |
| `400 Bad Request`  | `reason` missing, blank or longer than 500 characters                                                                                              | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }`                                                          |
| `400 Bad Request`  | `justificationFile` missing, empty, larger than the limit (TBD-29) or not PDF/JPEG/PNG by content                                                  | `{ "success": false, "data": null, "error": "A Proof of Payment / justification file is required for a Reversal", "meta": null }`      |
| `409 Conflict`     | The original already has a Reversal (including a concurrent attempt that lost)                                                                     | `{ "success": false, "data": null, "error": "Disbursement has already been reversed", "meta": null }`                                   |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22)                                                                                                        | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }`                                  |
| `403 Forbidden`    | Caller is not a Collection Center Admin (assumption under TBD-07, `REVERSE_DISBURSEMENT`)                                                          | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }`                                  |
| `404 Not Found`    | The original does not exist or its Farmer belongs to another Collection Center (ADR-0005 G5)                                                       | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }`                                                       |

---

##### GET /api/v1/disbursements/:id/history — Request Payload

_Description:_ Returns the audit chain of a Disbursement that was flagged and reversed (Component 6, REQ-FUNC-DISB.10, Rule 7 item 4), as one flat, paginated list: the ORIGINAL; its REVERSAL (if any); then the SUBSEQUENT_DISBURSEMENT entries, which exist only when a Reversal exists. `:id` may be the original or its Reversal (a Reversal id resolves to its original). Read-only: no lock and no write. A Disbursement that was never flagged returns just itself. A correcting Disbursement (Rule 7 item 3, REQ-FUNC-DISB.9) is created through the normal `POST /api/v1/disbursements`; there is no separate route for it.

Because Appendix B.6 has no column linking a correcting Disbursement to its original, the SUBSEQUENT_DISBURSEMENT entries are a heuristic (TBD-31): the same Farmer's non-Reversal Disbursements, other than the original, created at or after the Reversal's `created_at`, ordered by `created_at` and then `disbursement_id`. An unrelated later Disbursement of that Farmer is listed too.

Query parameters (validated like the other list endpoints, REQ-NF-PERF-1.4):

| Parameter | Data Type | Constraints                  | Description                         |
| --------- | --------- | ---------------------------- | ----------------------------------- |
| `page`    | `integer` | optional \| min: 1 \| default: 1 | Page number, counted from 1.        |
| `limit`   | `integer` | optional \| 1 to 100 \| default: 20 | Entries per page.                |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` an array of entries in the order above and `meta` holding `total`, `page`, `limit` and `totalPages`. Each entry has:

| Field                       | Data Type        | Description                                                                                                          |
| --------------------------- | ---------------- | -------------------------------------------------------------------------------------------------------------------- |
| `role`                      | `string`         | `'ORIGINAL'`, `'REVERSAL'` or `'SUBSEQUENT_DISBURSEMENT'`.                                                           |
| `disbursementId`            | `string`         | The Disbursement's id.                                                                                               |
| `farmerId`                  | `string`         | The Farmer.                                                                                                          |
| `initiatingStaffId`         | `string`         | The Collection Center Admin who initiated (or, for a Reversal, approved) it.                                          |
| `method`                    | `string`         | `'BANK'` or `'CASH'`.                                                                                                |
| `amount`                    | `decimal`        | At scale 2.                                                                                                          |
| `date`                      | `string`         | ISO 8601 date.                                                                                                       |
| `frequencyContext`          | `string`         | `'WEEKLY'` or `'MONTHLY'`.                                                                                           |
| `status`                    | `string`         | The Disbursement's status.                                                                                           |
| `disputeReason`             | `string \| null` | Set on the ORIGINAL once flagged; `null` on every other entry.                                                       |
| `reversalOfDisbursementId`  | `string \| null` | Set on the REVERSAL entry (the original's id); `null` on every other entry.                                          |

No file reference and no timestamp is ever returned.

_HTTP Error Responses:_

| Status Code        | Condition                                                                                                   | Error Body                                                                                             |
| ------------------ | ----------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------ |
| `400 Bad Request`  | `page` below 1, or `limit` below 1 or above 100, or a non-numeric value                                       | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }`                          |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22)                                                                  | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }`  |
| `403 Forbidden`    | Caller is not a Collection Center Admin (assumption under TBD-07, `VIEW_DISBURSEMENT_HISTORY`)               | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }`  |
| `404 Not Found`    | The Disbursement does not exist or its Farmer belongs to another Collection Center (ADR-0005 G5)            | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }`                       |

---

##### GET /api/v1/portal/receipts — Query Parameters

_Description:_ Returns the SMS Receipts of the calling Farmer's own Milk Intake Records, newest first, paginated (REQ-FUNC-PORTAL.2, REQ-NF-PERF-1.4). Callable by a Farmer Portal Session (role Farmer) only. The Farmer is always the one in the verified token (ADR-0014 D1); a `farmerId` query parameter equal to the caller's own is ignored, one that differs, and any `collectionCenterId` parameter, is rejected (REQ-FUNC-PORTAL.10, ADR-0014 D2). `[TBD — see Appendix G, TBD-22: this route uses the REQ-FUNC-PORTAL.10 text for a foreign-scope parameter]`

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `page` | `integer` | optional \| default: 1 \| min: 1 | Page number, starting at 1. |
| `limit` | `integer` | optional \| default: 20 \| min: 1, max: 100 | Records per page. |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` an array of SMS Receipts, each with `intakeId`, `volumeLiters`, `lrClr` (shown as "LR", TBD-01), `fatPercent`, `snfPercent`, `accumulatedLedgerBalance` (decimals) and `deliveryTimestamp`. A receipt never contains the Farmer's mobile number. `meta` contains `total`, `page`, `limit` and `totalPages` (§4.3.2). A Farmer with no receipts gets `200` with an empty array and `total` 0.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | `page` or `limit` out of range or not a number | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Farmer (a Staff, Admin or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |
| `403 Forbidden` | A `farmerId` query parameter other than the caller's own, or any `collectionCenterId` parameter (REQ-FUNC-PORTAL.10) | `{ "success": false, "data": null, "error": "Not authorized to access this resource", "meta": null }` |

---

##### GET /api/v1/portal/profile — No Request Body

_Description:_ Returns the calling Farmer's own profile and contact details (REQ-FUNC-PORTAL.3). Callable by a Farmer Portal Session (role Farmer) only; the same `farmerId` / `collectionCenterId` parameter rule as `GET /api/v1/portal/receipts` applies.

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` containing exactly `mobileNumber`, `phoneType`, `contactDetails`, `consentSignatureCaptured` and `consentTimestamp`. It never contains bank details, the Ledger balance, any credential, `farmerId` or `collectionCenterId` (REQ-FUNC-PDPA.10, Constraint 8). `meta` is `null`.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `404 Not Found` | The Farmer in the token no longer exists | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Farmer (a Staff, Admin or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |
| `403 Forbidden` | A `farmerId` query parameter other than the caller's own, or any `collectionCenterId` parameter (REQ-FUNC-PORTAL.10) | `{ "success": false, "data": null, "error": "Not authorized to access this resource", "meta": null }` |

---

##### GET /api/v1/portal/dashboard — Query Parameters

_Description:_ Returns the calling Farmer's own dashboard analysis: volume trend, average Fat%/SNF% quality trend and monthly earnings trend (REQ-FUNC-PORTAL.4), computed only from that Farmer's own Milk Intake Records and Disbursements (REQ-FUNC-PORTAL.5, Invariant 9, REQ-FUNC-PDPA.10, Constraint 8a). Callable by a Farmer Portal Session (role Farmer) only; the same `farmerId` / `collectionCenterId` parameter rule as `GET /api/v1/portal/receipts` applies. The window is the last `months` calendar months ending with the current month, in UTC, and every month in it has one point (zeros for totals, `null` for averages when there was no Intake). `[TBD — see Appendix G, TBD-35: UTC month buckets, simple average, the paid/reversed definition, the default and the cap are assumptions]`

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `months` | `integer` | optional \| default: 6 \| min: 1, max: 24 | Number of calendar months in the window, ending with the current month. |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope with `data` containing exactly three arrays, each with one element per month, oldest first, and `meta` `null` (the list is bounded, so there is no pagination):

- `volumeTrend`: `month` (`"YYYY-MM"`) and `totalVolumeLiters` (decimal, scale 2).
- `qualityTrend`: `month`, `averageFatPercent` and `averageSnfPercent` (decimals, scale 2; the simple average per Intake; `null` when the month has no Intake).
- `earningsTrend`: `month`, `earnedAmount` (sum of the stored Intake payouts), `paidAmount` (sum of the Farmer's original Disbursements that are `CONFIRMED`, `DISPUTED` or `FLAGGED`, by Disbursement date) and `reversedAmount` (sum of the Farmer's Reversal Disbursements, by Disbursement date); all decimals, scale 2.

It never contains a Collection Center average, a ranking, a percentile, a count or total of other Farmers, any comparison element, or the Ledger balance (REQ-FUNC-PORTAL.5, REQ-FUNC-PDPA.10, Constraint 8a).

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | `months` below 1, above 24 or not a number | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not a Farmer (a Staff, Admin or Aggregator Management token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |
| `403 Forbidden` | A `farmerId` query parameter other than the caller's own, or any `collectionCenterId` parameter (REQ-FUNC-PORTAL.10) | `{ "success": false, "data": null, "error": "Not authorized to access this resource", "meta": null }` |

---

##### Inquiry routes — POST /api/v1/inquiries, GET /api/v1/portal/inquiries, GET /api/v1/inquiries, GET /api/v1/inquiries/:id, PUT /api/v1/inquiries/:id/reply

_Description:_ A Farmer submits an Inquiry (auto-scoped to the Farmer's own Collection Center) and sees their own Inquiries with any reply; Collection Center Staff and Admin read the Inquiries of their own Collection Center; a Collection Center Admin replies, triggering SMS dispatch (Component 5) and Portal visibility (Component 7). The Collection Center always comes from the verified token or from the Farmer's own row, never from the request (Invariant 6, ADR-0014 D13 to D22). `[TBD — see Appendix G, TBD-36 (and TBD-07, TBD-17, TBD-26): roles, status values, limits and the one-reply rule are assumptions]`

| Route | Callable by | Success |
| ----- | ----------- | ------- |
| `POST /api/v1/inquiries` | Farmer only | `201 Created`, `data` is the new Inquiry |
| `GET /api/v1/portal/inquiries?page&limit` | Farmer only (own Inquiries, with `replyText` and `replyTimestamp`) | `200 OK`, paginated |
| `GET /api/v1/inquiries?page&limit` | Collection Center Staff and Admin (own Collection Center only) | `200 OK`, paginated |
| `GET /api/v1/inquiries/:id` | Collection Center Staff and Admin (own Collection Center only) | `200 OK` |
| `PUT /api/v1/inquiries/:id/reply` | Collection Center Admin only (TBD-07 assumption `REPLY_TO_INQUIRY`) | `200 OK`, `data` is the updated Inquiry |

An Inquiry record has `inquiryId`, `farmerId`, `collectionCenterId`, `inquiryText`, `submissionTimestamp`, `status` (`OPEN` or `REPLIED`, TBD-17), `replyText` and `replyTimestamp` (both `null` until replied). The list routes are newest first and carry the `meta` block of §4.3.2 (`page` default 1, `limit` default 20, max 100). A `collectionCenterId`, `farmerId` or `status` query parameter on `GET /api/v1/inquiries` is ignored. On `GET /api/v1/portal/inquiries` the same `farmerId` / `collectionCenterId` rule as `GET /api/v1/portal/receipts` applies (REQ-FUNC-PORTAL.10).

**POST /api/v1/inquiries**

| Field         | Data Type | Constraints | Description |
| ------------- | --------- | ----------- | ----------- |
| `inquiryText` | `string`  | required \| not blank after trimming \| 1 to 1000 characters after trimming | The Farmer's Inquiry text, stored trimmed. It is the only property the body accepts: any other property (for example `collectionCenterId` or `farmerId`) is a `400`, and nothing is stored. `collectionCenterId` is server-derived from the authenticated Farmer's own registered Collection Center, per REQ-FUNC-PORTAL.6. |

**PUT /api/v1/inquiries/:id/reply**

| Field       | Data Type | Constraints | Description |
| ----------- | --------- | ----------- | ----------- |
| `replyText` | `string`  | required \| not blank after trimming \| 1 to 1000 characters after trimming | The Collection Center Admin's reply, per Rule 6. Stored trimmed and never truncated (the SMS is cut as ADR-0009 A1 says). Each Inquiry takes one reply. |

_HTTP Error Responses (all five routes):_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request`  | Missing, blank or whitespace-only `inquiryText` | `{ "success": false, "data": null, "error": "Inquiry text is required", "meta": null }` |
| `400 Bad Request`  | Missing, blank or whitespace-only `replyText` (text is an assumption, TBD-36) | `{ "success": false, "data": null, "error": "Reply text is required", "meta": null }` |
| `400 Bad Request`  | Text over 1000 characters, a body larger than 8192 bytes on `POST /api/v1/inquiries` or `PUT /api/v1/inquiries/:id/reply` (checked for any authenticated caller before the role check; ADR-0014 D23), an unknown property in the body, an unreadable body, or `page` / `limit` out of range | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller has the wrong role for the route (for example a Staff token on the reply route, a Farmer or Aggregator token on the inbox) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |
| `403 Forbidden` | `GET /api/v1/portal/inquiries` only: a `farmerId` other than the caller's own, or any `collectionCenterId` (REQ-FUNC-PORTAL.10) | `{ "success": false, "data": null, "error": "Not authorized to access this resource", "meta": null }` |
| `404 Not Found` | The Inquiry does not exist or belongs to another Collection Center (identical body, ADR-0005 G5; this replaces the former 403 row for a non-affiliated Admin) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `409 Conflict` | The Inquiry already has a reply (`PUT .../reply` only) | `{ "success": false, "data": null, "error": "Inquiry already replied", "meta": null }` |

---

##### Data Subject Request routes — POST /api/v1/pdpa/requests, GET /api/v1/pdpa/requests, POST /api/v1/pdpa/requests/:id/fulfil

_Description:_ A Collection Center Staff or Admin logs a Data Subject access or erasure request on behalf of a Farmer of their own Collection Center; a Collection Center Admin lists the requests and fulfils them (REQ-FUNC-PDPA.3, REQ-NF-SEC-3.6, Constraint 3). The Collection Center always comes from the verified token and the Farmer join, never from the request (Invariant 6). `[TBD — see Appendix G, TBD-37 (and TBD-33, TBD-07): roles, shapes, the one-open-request rule and the export content are assumptions; ADR-0015 D4 to D6]`

| Route | Callable by | Success |
| ----- | ----------- | ------- |
| `POST /api/v1/pdpa/requests` | Collection Center Staff and Admin (own Collection Center only) | `201 Created`, `data` is the new request |
| `GET /api/v1/pdpa/requests?page&limit&status` | Collection Center Admin only (TBD-07 assumption `VIEW_DATA_SUBJECT_REQUESTS`) | `200 OK`, paginated |
| `POST /api/v1/pdpa/requests/:id/fulfil` | Collection Center Admin only (TBD-07 assumption `FULFIL_DATA_SUBJECT_REQUEST`) | `200 OK`; `data` is the export (`ACCESS`) or the confirmation (`ERASURE`) |

A request record has `requestId`, `farmerId`, `requestType` (`ACCESS` or `ERASURE`), `status` (`OPEN` or `FULFILLED`), `receivedAt` and `dueAt` (ISO-8601 UTC; `dueAt` is `receivedAt` plus 21 days), `resolvedAt` (`null` until fulfilled). The list items carry the same fields plus a derived `overdue` flag (`true` when `OPEN` and `dueAt` is in the past) and no personal data except `farmerId`.

**POST /api/v1/pdpa/requests**

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `farmerId` | `string` | required \| the Farmer must be at the caller's own Collection Center | The Farmer the request is for. |
| `requestType` | `string` | required \| `ACCESS` or `ERASURE` | Kind of request. Any other property in the body is a `400`. |

`receivedAt` is the server UTC clock and a client cannot supply it. At most one `OPEN` request exists per Farmer per `requestType`.

**GET /api/v1/pdpa/requests**

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `page` | `integer` | optional \| default: 1 \| min: 1 | Page number. |
| `limit` | `integer` | optional \| default: 20 \| min: 1, max: 100 | Records per page. |
| `status` | `string` | optional \| `OPEN` or `FULFILLED` \| default: `OPEN` | Status filter. Sorted by `dueAt` ascending, ties by `requestId`. |

`meta` carries `total`, `page`, `limit` and `totalPages` (§4.3.2). An empty result is `200` with an empty array.

**POST /api/v1/pdpa/requests/:id/fulfil** — no request body. `ACCESS` returns, for that Farmer only (Invariant 9): the profile (mobile number, phone type, contact details, consent timestamp, bank name, account holder name, and the bank account number as its last four digits only), the Milk Intake history, the Disbursement history, the Inquiry history and the Ledger entries, each with its `resultingBalance` `[ASSUMPTION — Ledger entries are not named by the SRS; ADR-0015 D6, D13]`. The export is one document, is not paginated and is never stored. `ERASURE` pseudonymises the Farmer's personal fields (mobile number, contact details, bank name, account number, account holder name, Portal credential, Portal session rows and the SMS Receipt numbers; `erased_at` is set) and keeps every Ledger entry, Milk Intake Record and Disbursement (ADR-0015 D3; Proof of Payment and Reversal justification files and Inquiry text are not handled, TBD-33). It returns `{ farmerId, message }` where the message says the personal data was erased and that financial records are retained. Fulfilling sets `resolvedAt`, the resolving staff and `FULFILLED` in one transaction with the work, so a failure leaves the request `OPEN`. A repeat call on a `FULFILLED` **ACCESS** request re-reads the export with `200` and changes nothing (`resolvedAt` and the resolving staff stay as they were), because the first response can be lost and the export is never stored; a repeat call on a `FULFILLED` **ERASURE** request is `409` `[ASSUMPTION — ADR-0015 D15]`. An ACCESS request for an erased Farmer is allowed: the profile shows `mobileNumber`, `contactDetails`, `bankName`, `accountHolderName` and `bankAccountLastFour` as `null` and `erasedAt` set (D14). A bank account number shorter than 8 characters is not shown at all.

_HTTP Error Responses (all three routes):_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request`  | Missing or unknown `farmerId` or `requestType`, an unknown property or an unreadable body; `page` / `limit` out of range or an unknown `status` | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden`    | Wrong role for the route (a Farmer or Aggregator token anywhere; a Staff token on the list and fulfil routes) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |
| `404 Not Found`    | The Farmer or the request does not exist or belongs to another Collection Center (identical body, ADR-0005 G5) | `{ "success": false, "data": null, "error": "Resource not found", "meta": null }` |
| `409 Conflict`     | `POST /api/v1/pdpa/requests`: an `OPEN` request of the same type already exists for the Farmer (text is an assumption, ADR-0015 D17) | `{ "success": false, "data": null, "error": "Request already open", "meta": null }` |
| `409 Conflict`     | `POST /api/v1/pdpa/requests`: an `ERASURE` request for a Farmer who is erased already (text is an assumption, ADR-0015 D14, D17) | `{ "success": false, "data": null, "error": "Farmer already erased", "meta": null }` |
| `409 Conflict`     | `POST .../fulfil`: an `ERASURE` request that is already `FULFILLED` (an ACCESS request is re-read instead, ADR-0015 D15; text is an assumption) | `{ "success": false, "data": null, "error": "Request already fulfilled", "meta": null }` |

---

##### Aggregator Management routes — GET /api/v1/aggregate/volume, GET /api/v1/aggregate/quality, GET /api/v1/aggregate/payouts

_Description:_ `[ASSUMED CONTRACT — see Appendix G, TBD-38; ADR-0016]` Read-only, cross-Collection-Center figures for the Aggregator Management dashboard (`/aggregator/dashboard`, Appendix E.11), grouped by Collection Center (REQ-FUNC-AUTH.4, Invariant 9 of the Aggregator tier: aggregate data never carries record-level data). Callable by Aggregator Management only (the JWT of `POST /api/v1/auth/aggregator/login`, see §4.3.1). The routes are `GET` only; no write, drill-down or per-Farmer route exists. No parameter other than those below is accepted: a `collectionCenterId`, a `farmerId` or any other name is a `400`, never silently ignored. The response never contains a Farmer, Intake, Ledger or Disbursement record, a mobile number, a bank detail, a Proof of Payment or a staff identity; the only identifier is `collectionCenterId`, a system id the client uses as a key and does not show.

| Field | Data Type | Constraints | Description |
| ----- | --------- | ----------- | ----------- |
| `from` | `string` | optional \| ISO date `yyyy-MM-dd` \| default: first day of the current UTC month | First UTC calendar day of the period, inclusive. |
| `to` | `string` | optional \| ISO date `yyyy-MM-dd` \| default: last day of the current UTC month | Last UTC calendar day of the period, inclusive. Must not be before `from`; the period must not exceed 366 days (assumption). |
| `page` | `integer` | optional \| default: 1 \| min: 1 | Page of Collection Centers. |
| `limit` | `integer` | optional \| default: 20 \| min: 1, max: 100 | Collection Centers per page. |

_HTTP Success Response:_ `200 OK` — body conforms to the Standard Response Envelope. `data` is an object; `meta` is the pagination block (`total`, `page`, `limit`, `totalPages`) of the `centers` list. Totals and averages are over ALL Collection Centers in the period, not just the returned page. Collection Centers are sorted by `name`, then `collectionCenterId`, so the same `page` and `limit` return the same Centers on all three routes. Every Collection Center is listed, including one with no activity (zeros, and `null` averages). All amounts and measures are decimals at scale 2.

- `GET /api/v1/aggregate/volume`: `period` (`from`, `to`), `totalVolumeLiters`, `centers[]` of `collectionCenterId`, `name`, `region`, `totalVolumeLiters`.
- `GET /api/v1/aggregate/quality`: `period`, `averageFatPercent`, `averageSnfPercent` (total sum divided by total Intake count, HALF_UP; `null` with no Intake), `centers[]` of `collectionCenterId`, `name`, `region`, `averageFatPercent`, `averageSnfPercent` (the same method per Center; `null` with no Intake).
- `GET /api/v1/aggregate/payouts`: `period`, `earnedAmount` (sum of the stored Intake payouts), `paidAmount` (original Disbursements that are `CONFIRMED`, `DISPUTED` or `FLAGGED`, by Disbursement date), `reversedAmount` (`CONFIRMED` Reversal Disbursements, by Disbursement date), `centers[]` of `collectionCenterId`, `name`, `region`, `earnedAmount`, `paidAmount`, `reversedAmount`. The three are shown side by side and never netted. A Disbursement belongs to the Collection Center of its Farmer.

_HTTP Error Responses:_

| Status Code        | Condition | Error Body |
| ------------------ | --------- | ---------- |
| `400 Bad Request` | `from` or `to` not an ISO date, `from` after `to`, a period over 366 days, `page` or `limit` out of range or not a number, a repeated parameter, or any parameter not listed above (for example `collectionCenterId`, `farmerId`) | `{ "success": false, "data": null, "error": "Invalid request", "meta": null }` |
| `401 Unauthorized` | Missing, malformed or expired JWT (TBD-22) | `{ "success": false, "data": null, "error": "Invalid or expired authentication token", "meta": null }` |
| `403 Forbidden` | Caller is not Aggregator Management (a Staff, Admin or Farmer token) | `{ "success": false, "data": null, "error": "Insufficient privileges for this action", "meta": null }` |

The reverse also holds and is tested route by route: an Aggregator Management token receives `403` with the body above on every other route of the application except the three logins and the health route (REQ-FUNC-AUTH.4).

---

### 4.4 Communications Interfaces

| Communications Function                 | Standard / Protocol                                                                 | Specification                                                                                                                                                                                                                                           |
| --------------------------------------- | ----------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **API Data Transport**                  | HTTPS / TLS 1.2+                                                                    | All client–server communication (Collection Center Staff/Admin PWA, Farmer Portal, Aggregator dashboard, and textit.biz integration) must be encrypted in transit using TLS 1.2 or higher, per Constraint 4.                                             |
| **SMS Gateway Integration (textit.biz)** | HTTP POST (JSON) to textit.biz (`https://api.textit.biz/`) | Outbound SMS Receipt (Component 5, REQ-FUNC-SMS.1–3) and Inquiry-reply (REQ-FUNC-SMS.4–6) dispatch. See the textit.biz API Contract table below for the exact request/response shape.                                                                    |
| **Offline Background Sync**             | Service Worker Background Sync API / IndexedDB                                      | Collection Center Staff/Admin PWA queues Milk Intake Record submissions locally during connectivity loss and synchronises to the backend via `POST /api/v1/intakes` upon reconnection, per §4.1's Offline-First Requirement and full treatment in §5.5. |

**textit.biz SMS Gateway REST API Contract (ADR-0017):**

| Property               | Specification                                                                                                                                                                                                                                                                                                                                                                                                         |
| ---------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Base URL**           | `https://api.textit.biz/` |
| **HTTP Method**        | `POST` |
| **Authentication**     | Header `Authorization: Basic <TEXTIT_API_KEY>`; the key is sent as issued, not encoded. Other headers: `Content-Type: application/json`, `Accept: */*`, `X-API-VERSION: v1` |
| **Request Body**       | JSON `{"to": "94XXXXXXXXX", "text": "..."}`. `to` is the recipient in `94XXXXXXXXX` format; `text` is the message. `ref` and `schd` are not sent. `[ASSUMPTION — ADR-0017: the 621-character limit is our own, not documented by textit.biz]` |
| **Success Response**   | HTTP `200` means sent. The response body is not documented. `[ASSUMPTION — ADR-0017, TBD-14: success is status exactly 200; the body is not parsed]` |
| **Failure Response**   | HTTP `400` missing parameter; `401` or `403` authentication failed; `402` low credit. No failure body is documented. `[ASSUMPTION — ADR-0017, TBD-14: any status other than 200, a timeout or an oversized body is a failure]` |
| **Rate/Cost**          | `[TBD — rate per message to be confirmed against the textit.biz plan; see TBD-37]` |
| **Notes**              | textit.biz documents no Unicode flag; Sinhala/Tamil text is sent as normal UTF-8 JSON (TBD-26). Message templates still include the brand name inside the text (Component 5). |

---

## 5. Non-Functional Requirements

### 5.1 Performance Requirements

| Req. ID           | Requirement Statement                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            | Target Metric                                                | Priority |
| ----------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------ | -------- |
| `REQ-NF-PERF-1.1` | The SMS Receipt dispatch (triggered by every Milk Intake Record creation, per REQ-FUNC-SMS.1) and the Inquiry-reply SMS dispatch (per REQ-FUNC-SMS.4) shall each complete delivery to the textit.biz gateway within the target latency defined in Constraint 7, measured from the moment the triggering domain event is emitted.                                                                                                                                                                                                  | < 5 seconds, per Constraint 7                                | [High]   |
| `REQ-NF-PERF-1.2` | The `POST /api/v1/intakes` endpoint shall complete its full processing cycle — input validation, NF/SNF/payout computation (Rules 1–3), Ledger balance update, and domain event emission — and return an HTTP response without waiting for SMS Gateway confirmation, per REQ-FUNC-SMS.3's non-blocking dispatch requirement.                                                                                                                                                                                                     | Response returned prior to SMS Gateway round-trip completing | [High]   |
| `REQ-NF-PERF-1.3` | The system shall be capable of processing concurrent Milk Intake Record submissions during the "morning rush" (approximately 6:00–9:00 AM) traffic spike described in the Deep Research Note, without the Pricing Engine or Ledger-mutation module becoming a blocking bottleneck for concurrent Farmers at different Collection Centers. `[TBD — see Appendix G: no specific concurrent-user or requests-per-second figure is defined in knowledge_base.md; a concrete load target should be established before load testing.]` | `[TBD]`                                                      | [Medium] |
| `REQ-NF-PERF-1.4` | All GET list endpoints (e.g., Inquiry Inbox, Farmer receipt history) shall return paginated responses per the Standard Response Envelope's `meta` object (§4.3.2), rather than unbounded result sets.                                                                                                                                                                                                                                                                                                                            | Paginated response required                                  | [Medium] |
| `REQ-NF-PERF-1.5` | Milk Intake Record, Ledger, and Disbursement table columns used in frequent lookups (Farmer ID, Collection Center ID, Disbursement status) shall be indexed to support efficient query execution under concurrent load.                                                                                                                                                                                                                                                                                                          | Index required — Mandatory                                   | [Medium] |

### 5.2 Safety Requirements

| Req. ID           | Requirement Statement                                                                                                                                                                                                                                                                                                 | Priority |
| ----------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| `REQ-NF-SAFE-2.1` | The system shall prevent any Ledger balance mutation that is not routed through the single Ledger-mutation module (per REQ-FUNC-LEDGER.5), since an unsafe, duplicated mutation path could silently corrupt a Farmer's financial record — this is a financial-safety safeguard, not merely a code-quality preference. | [High]   |
| `REQ-NF-SAFE-2.2` | The system shall never permit deletion or in-place editing of a `CONFIRMED` Disbursement record, per Invariant 8 — all corrections must proceed via the Reversal/compensating-entry mechanism (Rule 7), preventing silent, undetectable alteration of financial history.                                              | [High]   |
| `REQ-NF-SAFE-2.3` | The system shall reject any Disbursement whose amount would drive a Farmer's Ledger balance below zero, at creation time rather than after the fact, per Invariant 4 — preventing a Farmer's recorded balance from ever misrepresenting funds actually owed.                                                          | [High]   |
| `REQ-NF-SAFE-2.4` | No safety-critical hardware or human-physical-safety risks are present in the current system scope; LactoLedger's safety requirements are exclusively financial-integrity and audit-trail safeguards, per the Research Note's core complaint that paper ledgers permit silent, undetectable correction.               | —        |

### 5.3 Security Requirements

| Req. ID          | Requirement Statement                                                                                                                                                                                                                                                                                                      | Priority |
| ---------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| `REQ-NF-SEC-3.1` | All Farmer PII and financial data — including registered mobile number, bank account details, and Proof of Payment files — shall be encrypted at rest using **AES-256**, per Constraint 4. The consent flag and consent timestamp are stored in plaintext and protected by database access control only.                                                                                                                | [High]   |
| `REQ-NF-SEC-3.2` | All client–server communication, including Proof of Payment file uploads and bank account detail submissions, shall be encrypted in transit using **HTTPS/TLS**, per Constraint 4.                                                                                                                                         | [High]   |
| `REQ-NF-SEC-3.3` | All protected API endpoints shall validate the JWT on every request; expired tokens shall be rejected with HTTP 401; role/scope mismatches shall be rejected with HTTP 403, per REQ-FUNC-AUTH.5–6. The application shall never expose raw database error messages, stack traces, or ORM internals in HTTP response bodies. | [High]   |
| `REQ-NF-SEC-3.4` | All sensitive configuration parameters — including database connection strings, JWT signing secrets, and the textit.biz `TEXTIT_API_KEY` — shall be stored exclusively in environment variables, never committed to version control.                                                                                     | [High]   |
| `REQ-NF-SEC-3.5` | Inter-tier communication shall be restricted by a CORS policy whitelisting only the designated Collection Center Staff/Admin PWA and Farmer Portal origins, per §4.3.1. Requests from unauthorized origins shall be rejected before reaching application logic.                                                            | [High]   |
| `REQ-NF-SEC-3.6` | The system shall enforce the 21-day Data Subject Rights response window (access/erasure) defined in Constraint 3, and shall log the request-received timestamp to make this window auditable.                                                                                                                              | [High]   |

> Amended 2026-10-26 (owner accepted): `REQ-NF-SEC-3.1` now names the consent fields as the plaintext exception (ADR-0015 D2). The registered mobile number is encrypted, with a blind-index hash for lookup (Appendix B.1, ADR-0015 D1).

### 5.4 Usability Requirements

| Req. ID           | Requirement Statement                                                                                                                                                                                                                                                                                                                                     | Priority |
| ----------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| `REQ-NF-USAB-4.1` | The Collection Center Staff/Admin PWA shall render with full functional coherence on Android tablet and smartphone displays, per the Proposal's Hardware Requirements. All interactive elements shall meet a minimum touch target size of 44×44 CSS pixels. `[TBD — see Appendix G: no specific WCAG conformance level is defined in knowledge_base.md.]` | [High]   |
| `REQ-NF-USAB-4.2` | All form fields with data validation (e.g. Milk Intake volume/LR/Fat% entry, Disbursement amount entry) shall provide immediate, inline error feedback adjacent to the offending field, without requiring a full page reload, per §4.1's Error Display Standard.                                                                                          | [High]   |
| `REQ-NF-USAB-4.3` | Given the Deep Research Note's finding that rural computer literacy is significantly lower than the national average, the Collection Center Staff PWA's Milk Intake Entry View shall require minimal keystrokes and minimal navigation depth to complete a single Intake entry.                                                                           | [Medium] |
| `REQ-NF-USAB-4.4` | The Farmer Portal shall require zero application installation and function within a standard mobile browser, consistent with its PWA design intent and the Farmer Portal entity's definition in knowledge_base.md §1.                                                                                                                                     | [Medium] |

### 5.5 Reliability & Maintainability Requirements

| Req. ID           | Requirement Statement                                                                                                                                                                                                                                                                                                                                                   | Priority |
| ----------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| `REQ-NF-RELY-5.1` | The Collection Center Staff/Admin PWA shall operate offline-first: Milk Intake Record submissions entered during a loss of cellular/internet connectivity shall be queued locally using IndexedDB and Service Workers, and shall synchronize to the backend via background sync automatically upon reconnection, per the Deep Research Note's Client Layer description. | [High]   |
| `REQ-NF-RELY-5.2` | The offline background-sync mechanism (REQ-NF-RELY-5.1) shall guarantee **zero data loss**: every Milk Intake Record entered while offline must eventually be submitted to the backend exactly once upon reconnection, with no duplicate submissions and no silently dropped records.                                                                                   | [High]   |
| `REQ-NF-RELY-5.3` | The application shall implement a global error-handling layer that catches unhandled exceptions, logs the error, and returns a standardized HTTP 500 response — the application process shall not crash as a result of any unhandled database, network, or SMS Gateway error.                                                                                           | [High]   |
| `REQ-NF-RELY-5.4` | The Pricing Engine (Rules 1–3), Ledger-mutation module (Invariants 2, 4, 5), and Disbursement lifecycle logic shall each be implemented as isolated, unit-testable service-layer modules, separate from HTTP controllers and the database access layer, per §2.5's Architectural Pattern constraint.                                                                    | [High]   |
| `REQ-NF-RELY-5.5` | Disbursement operations that atomically affect both the Disbursement record and the Ledger balance (e.g. the `PROOF_UPLOADED → CONFIRMED` transition) shall be wrapped in a database transaction to ensure ACID compliance and prevent partial-write corruption, per Invariant 5.                                                                                       | [High]   |
| `REQ-NF-RELY-5.6` | The database access client shall be instantiated as a singleton to manage the connection pool efficiently, preventing exhaustion under the "morning rush" concurrent-load conditions described in the Deep Research Note, per §4.3.3.                                                                                                                                   | [Medium] |

### 5.6 Scalability Requirements

| Req. ID           | Requirement Statement                                                                                                                                                                                                                                                                                                 | Priority |
| ----------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| `REQ-NF-SCAL-6.1` | The Spring Boot application tier shall be stateless with respect to HTTP sessions — all session/identity data shall be carried client-side within the JWT (per §4.3.1), enabling horizontal scaling across multiple Azure VM instances without session affinity.                                          | [High]   |
| `REQ-NF-SCAL-6.2` | All MySQL database tables (Farmer, Collection Center, Collection Center Staff/Admin, Milk Intake Record, Ledger, Disbursement, SMS Receipt, Farmer Portal Session, Inquiry, Aggregator Management Official) shall be normalized to Third Normal Form (3NF), per Appendix B, to eliminate redundancy and support future scaling without schema rework. | [Medium] |
| `REQ-NF-SCAL-6.3` | The Event-Driven decoupling between Milk Intake Record creation and SMS dispatch (per REQ-FUNC-SMS.3) shall allow the SMS/Notification layer to be scaled or queued independently of the core API, per the Deep Research Note's Event Bus/Message Broker description.                                                 | [Medium] |

> **Note (ADR-0015):** Prompt 2 (built, passing tests) moved `REQ-FUNC-PDPA.4` and `REQ-NF-SEC-3.1` from Not Started to In Progress, not Done: the registered mobile number is now AES-256-GCM ciphertext (`TC-WB-PDPA-01`, mobile number part), but `contact_details`, `bank_name` and `bank_account_holder_name` are still plaintext PII, so the "all Farmer PII" wording is not yet met. No other Status changed: `REQ-FUNC-FARMCC.1`, `REQ-FUNC-FARMCC.7`, `REQ-FUNC-PORTAL.1` and `REQ-NF-PERF-1.4` keep their values and their tests were updated for the hash-based duplicate check, login and exact-match list search. Prompt 3 (built, passing tests) moved `REQ-FUNC-PDPA.3` and `REQ-NF-SEC-3.6` from Not Started to In Progress, not Done: the request log, the 21-day due date, the overdue flag and the daily warning, the export and the erasure all have passing tests (`TC-BB-PDPA-11`, `-12`, `-13`, `TC-WB-PDPA-03`), but erasure is TBD-33 option (b) as an assumption and still open (Proof of Payment and Reversal justification files, Inquiry text), and the daily warning needs a person to act on it (TBD-10). `REQ-FUNC-PDPA.1`, `.9` and `.10` keep their values: no new test targets them. Prompt 4 (built, passing tests; ADR-0015 D19 to D24): `contact_details`, `bank_name` and `bank_account_holder_name` are now ciphertext (V20, V21, `TC-WB-PDPA-01`), but `REQ-FUNC-PDPA.4` and `REQ-NF-SEC-3.1` stay In Progress: key rotation is open (TBD-16) and the Inquiry free text is not encrypted. `REQ-FUNC-PDPA.5` and `REQ-NF-SEC-3.2` move from Not Started to In Progress, not Done: the application sends HSTS and the other headers (tested), but TLS ends at Nginx and no host is verified (D24). `REQ-NF-SEC-3.5` moves to Done (CORS tests through the real filter chain, D22). `REQ-FUNC-PDPA.2` moves to In Progress, following `REQ-FUNC-FARMCC.2`, which is In Progress. `REQ-FUNC-PDPA.9` moves to Done (the bank details body has exactly the three fields and an extra property is stored nowhere) and `REQ-FUNC-PDPA.10` to Done (the Portal analytics tests of `REQ-FUNC-PORTAL.5`). `REQ-FUNC-PDPA.1`, `.6`, `.7`, `.8` and `REQ-NF-SEC-3.4` keep their values: no test targets them directly. `REQ-FUNC-PDPA.3` and `REQ-NF-SEC-3.6` stay In Progress (TBD-33). Test cases for the new behaviour have no ID in this table yet; they are named in the ADR-0015 hand-over, not invented here. Test cases for the new behaviour (log, list, fulfil, overdue, erasure) have no ID in this table yet; they are proposed in the ADR-0015 hand-over, not invented here. Prompt 5 (ADR-0015 D25 to D28): `REQ-FUNC-PDPA.7` moves to Done (the rate setting and the estimator have passing unit and property tests; the exact current textit.biz rate is a placeholder to confirm, TBD-37, and nothing is automated: `docs/runbooks/sms-budget.md`). `REQ-FUNC-PDPA.1` moves to In Progress, not Done: one integration test shows that the bank details, the contact details, the mobile number and the Proof of Payment files are ciphertext and that another center gets the same 404 as for the Ledger balance, but the protections the requirement points to below the application (TLS, `REQ-FUNC-PDPA.5`; encryption of the database storage and backups, D26) are not verified. `REQ-FUNC-PDPA.6` moves to In Progress: a test shows there is no DPO or super administrator role or action, and the trigger threshold stays open (TBD-10). `REQ-FUNC-PDPA.8` moves to In Progress, like `REQ-NF-PERF-1.1`: existing tests bound one dispatch attempt by the configured timeouts (4.5 s), and no test or measurement shows the real gateway latency.

### 5.7 Software Quality Attributes

> **⚙️ Agentic AI Context Note:** The Mutation Testing and CRAP Score thresholds below are reproduced **verbatim** from knowledge_base.md §6a/§6b — they are authoritative and must not be altered, re-derived, or rounded differently in any downstream artifact (code review checklists, CI gate configuration, Appendix F test mapping).

| Quality Attribute                      | Requirement Statement                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     | Priority |
| -------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| **Complexity Constraint (CRAP Score)** | No function or method within the Application tier shall exceed a **CRAP score of 5** (`complexity² × (1 − coverage)³ + complexity`), per knowledge_base.md §6a. A function scoring above 5 must be broken up before merge, not merely covered with more tests. This threshold applies with **mandatory scrutiny** to two highest-risk areas explicitly named in knowledge_base.md: **(1) the Pricing Engine** (Rules 1–3: NF, SNF, and the Fat/SNF tiered payout calculation — the most branch-heavy logic in the system, given multiple tier lookups across two independent axes), and **(2) the Disbursement lifecycle** (Rules 5, 7: `INITIATED → PROOF_UPLOADED → CONFIRMED`, plus `DISPUTED`/`FLAGGED` and Reversal creation — a state machine combined with dual-method branching). | [High]   |
| **Mutation Testing (MSI)**             | The backend test suite shall achieve a Mutation Score Indicator (MSI) **greater than 80%**, measured via PIT (Java/Spring Boot) or an equivalent mutation-testing tool integrated into CI, per knowledge_base.md §6b. Coverage percentage alone is not an acceptable substitute — a test suite with 100% line coverage but MSI below 80% on the Pricing Engine or Ledger/Disbursement modules must be treated as a failing CI gate, not a passing one.                                                                                                                                                                                                                                                                                                                                    | [High]   |
| **Property-Based Testing**             | The backend shall implement **jqwik** (preferred) or **vavr-test** property-based tests covering, at minimum, **Invariants 1–6** (Established) as executable properties against the Pricing Engine (Rules 1–3) and Ledger/Disbursement logic (Rules 5, 7), per knowledge_base.md §6c. Property tests must generate inputs across the full domain — including boundary values at Rule 3 tier thresholds — rather than relying on hand-picked examples. Once resolved, Invariants 7–9 (Suggested) and the currently-blocked items (Rule 2b's CLR-vs-LR shape properties, Rule 3's tier-monotonicity properties) shall also be covered in their currently-testable, shape-only form.                                                                                                         | [High]   |
| **Property-Based Testing (Frontend)**  | If any pricing or business logic is duplicated client-side for offline-first UX purposes (which §2.5's DRY constraint discourages, per knowledge_base.md §6d), the React PWA shall use **fast-check** to test the same properties against that client-side calculation.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   | [Medium] |
| **DRY / Knowledge Duplication**        | The NF/SNF/pricing formulas (Rules 1–3) shall be implemented in exactly one backend `PricingEngine` module; the Ledger balance-mutation rules (Invariants 2, 4, 5) shall be enforced in exactly one Ledger-mutation service, per knowledge_base.md §6d and REQ-FUNC-LEDGER.5. Neither shall be reimplemented or approximated in the PWA's offline-first (IndexedDB) logic, except as an explicitly-labeled, materially-simplified, non-authoritative estimate.                                                                                                                                                                                                                                                                                                                            | [High]   |
| **Testability**                        | All Pricing Engine, Ledger-mutation, and Disbursement-lifecycle service functions shall be unit-testable in isolation from the HTTP transport layer and the database, enabled by the layered architectural separation mandated in REQ-NF-RELY-5.4.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        | [High]   |
| **Portability**                        | The Spring Boot backend shall be deployable on any Linux-based virtual machine with Java 21 installed, per §2.4's Operating Environment, without OS-specific dependencies in application code.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           | [Medium] |
| **Interoperability**                   | All API endpoints shall return JSON conforming to the Standard Response Envelope (§4.3.2), enabling future integration (e.g. with a future Agentic AI chatbot module, currently out of scope per §1.4) without breaking the response contract.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            | [Medium] |

---

## 6. Appendices

### Appendix A: Glossary of Terms

| Term / Acronym                                                   | Definition                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| ---------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Aggregator Management**                                        | The tertiary user tier (MILCO, Nestlé, Pelwatte, DAPH officials) requiring macro-level dashboards. Distinct from Collection Center Staff and from Farmer Portal users. _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| **API**                                                          | Application Programming Interface — a set of defined endpoints enabling communication between software systems (see §4.3 for LactoLedger's specific API contracts).                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| **CLR (Corrected Lactometer Reading)**                           | See **Lactometer Reading (LR) / Corrected Lactometer Reading (CLR)**.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |
| **Collection Center**                                            | A physical rural location — in practice, part of the island-wide MILCO network of collection centers — where a Farmer delivers milk and Collection Center Staff record the Milk Intake and, per the disbursement rules, manage payouts. **Never referred to as "Depot," "Branch," or "Site."** _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| **Collection Center Staff / Collection Center Admin**            | The secondary user who operates the PWA, enters intake data, manages Farmer bank/payment details, and initiates and confirms Disbursements. Bound by RBAC. Distinct from "Farmer" and from "Aggregator Management." ("Admin" in this document always means Collection Center Admin, never a system-wide superuser role, unless stated.) _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| **CRUD**                                                         | Create, Read, Update, Delete — the four fundamental operations of persistent data management.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| **Disbursement**                                                 | A confirmed payment event that reduces a Farmer's Ledger balance — either a **Bank Disbursement** or a **Cash Disbursement**. **Never conflated with "Intake" or "Ledger update from Intake,"** which only ever increases the balance. _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| **E.F.U. (Equivalent Fat Unit) Pricing**                         | The **name of the Rule 3 double-axis pricing technique** (combining Fat% and SNF% into a single payout via tiered/converted rates) — **not a separate measured or computed data field**. **Never treat "E.F.U." as a fourth input alongside LR, Fat%, SNF%, and NF.** _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| **Farmer**                                                       | A smallholder dairy producer who delivers raw milk to a Collection Center. **Never referred to as "User," "Customer," or "Client"** elsewhere. A Farmer may optionally hold Farmer Portal login credentials if they own a smartphone; a Farmer without a smartphone remains a full Farmer entity, receiving all rights (receipts, disbursement) via basic SMS/cash channels only. _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| **Farmer Portal**                                                | The optional smartphone-only login experience available to Farmers who own a smartphone. Distinct from the Collection Center Staff PWA — different user, different permission set, different purpose (self-service view, not data entry). _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| **Fat% (Gerber test result)**                                    | A specific, distinct input value. **Never conflated with LR/CLR or with SNF.** _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| **JWT (JSON Web Token)**                                         | A signed token format used to encode authenticated identity and role claims, transmitted via the `Authorization: Bearer` header (see §4.3.1).                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| **Lactometer Reading (LR) / Corrected Lactometer Reading (CLR)** | LR is the raw reading; CLR is LR corrected for milk temperature. The pricing formulas in this document assume CLR unless stated otherwise — see Rule 2b for the open question of whether temperature correction is a separate step. _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| **Ledger**                                                       | The Farmer's cumulative, encrypted, **non-negative** financial balance record — an accrual record of what the Farmer is owed for milk delivered, reduced only by confirmed Disbursements. **Never referred to as "Account" or "Wallet."** _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| **Milk Intake Record (Intake)**                                  | The core transactional record created each time a Farmer delivers milk at a Collection Center — captures volume (liters), Lactometer Reading (LR), and Fat% (Gerber test result). **Never referred to as "Order," "Transaction," or "Delivery" alone.** _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| **NF**                                                           | The computed output of Rule 1's formula (`0.25×LR + 0.22×Fat% + 0.72`) — treated as its own solids-related quality metric, distinct from SNF (Rule 2b). **Do not use "NF" and "SNF" interchangeably.** _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| **NFR**                                                          | Non-Functional Requirement — a specification defining system quality attributes rather than discrete behaviors (see §5).                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| **NF vs. E.F.U. vs. SNF (adopted interpretation)**               | Per knowledge*base.md §0: the Proposal's "NF" formula structurally matches standard CLR-based Fat/SNF estimation formulas (Rule 2b), not an E.F.U. conversion formula, suggesting "NF" is actually an estimate of a solids-related percentage rather than the literal two-axis E.F.U. pricing technique. **Adopted interpretation:** "NF" is treated as its own defined quantity (Rule 1), distinct from SNF (Rule 2b); "Equivalent Fat Unit pricing" is treated as the name of the Rule 3 double-axis technique, not a fourth data field. **This is the recommended interpretation, not a certainty** — if the project supervisor or DAPH source material defines "NF" or "E.F.U." differently, this section (and the downstream Glossary, Rule 1, and Rule 3 entries derived from it) must be corrected accordingly. *[Source: knowledge_base.md §0]\_ |
| **ORM (Object-Relational Mapping)**                              | A data-access abstraction layer between application code and the relational database (see §4.3.3 for LactoLedger's specific backend–database interface, including an open item on the exact ORM/library choice).                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| **Proof of Payment**                                             | The mandatory uploaded evidence (PDF or photo) attached to every Disbursement, regardless of method. **Never optional.** _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| **RBAC**                                                         | Role-Based Access Control — an authorization paradigm restricting system access based on a user's assigned role (see §2.3 for LactoLedger's three user classes and Component 1 for enforcement requirements).                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
| **REST**                                                         | Representational State Transfer — the architectural style governing LactoLedger's internal API (see §4.3.1) and its integration with the textit.biz SMS Gateway (see §4.4).                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| **SMS Receipt**                                                  | The instantaneous, itemized notification sent to a Farmer's registered mobile number upon Intake, regardless of phone type (feature phone or smartphone). **Never referred to as "Notification" generically.** _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| **SNF (Solids-Not-Fat)**                                         | The non-fat solid content of milk (proteins, lactose, minerals), expressed as a percentage. Distinct from Fat% and from Total Solids (TS = Fat% + SNF%). See Rule 2b. _[Source: knowledge_base.md §1]_                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| **SPA**                                                          | Single-Page Application — a client-side rendering pattern; LactoLedger's client layers are implemented as Progressive Web Applications (PWAs), not plain SPAs, per §2.1's Architectural Overview.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| **SRS**                                                          | Software Requirements Specification — this document.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                     |
| **TBD**                                                          | To Be Determined — a placeholder indicating that required information is not yet available. See Appendix G.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |

---

### Appendix B: Database Schema

> **Architectural Constraint:** Database architecture represents an isolated delivery mechanism; core domain logic entities defined in Section 2.8 (Business Rules & Invariants) must not inherit direct structural dependencies from these relational tables.

**Normalization Target:** Third Normal Form (3NF) — All non-key attributes must be functionally dependent solely on the primary key, with no transitive dependencies.

**Storage Engine:** MySQL Community Edition, InnoDB — required for ACID compliance and foreign key enforcement, per §2.4's Operating Environment. Table names are written in title case in this appendix but implemented as lowercase snake_case (e.g. `Collection_Center` → `collection_center`) with identical column names.

---

#### B.1 Farmer Table

| Column Name                  | SQL Data Type                        | Constraints                                             | Description                                                                                                                                                                                                                                                                                            |
| ---------------------------- | ------------------------------------ | ------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `farmer_id`                  | `VARCHAR(36)`                        | `PK, NOT NULL`                                          | Unique Farmer ID, per knowledge_base.md §2's Farmer entity.                                                                                                                                                                                                                                            |
| `collection_center_id`       | `VARCHAR(36)`                        | `FK -> Collection_Center(collection_center_id), NOT NULL, INDEX` | The Collection Center where the Farmer was registered (the registering Admin's own center), per TBD-21 resolution, ADR-0006 D1.                                                                                                                                                                        |
| `mobile_number`              | `VARCHAR(255)`                       | `NOT NULL`                                              | Registered mobile number — required for SMS Receipt eligibility (REQ-FUNC-FARMCC.7), regardless of phone type. Stored encrypted as `v1:` + base64 text (AES-256-GCM, bound to the Farmer id; `PII_ENCRYPTION_KEY`), widened from `VARCHAR(20)`; the plaintext stays limited to 20 characters. Lookup and uniqueness use `mobile_number_hash`. Built in V16 (width), V17 (Java backfill of existing rows) and V18 (migrations; ADR-0015 D9). `[ASSUMPTION — ADR-0015 D1; key rotation is open, TBD-16; TBD-37.]` |
| `mobile_number_hash`         | `CHAR(64)`                           | `UNIQUE, NOT NULL`                                      | Lowercase hex HMAC-SHA256 of the normalised mobile number under `PII_BLIND_INDEX_KEY`. Used for Farmer Portal login, the duplicate check and the exact-match Farmer list search. The input is the number in 94XXXXXXXXX form when the A2 rule of ADR-0009 recognises it, otherwise the trimmed value without spaces, hyphens and one leading `+` (ADR-0015 D11). Nullable from V16 until the backfill (V17), `NOT NULL` from V18. `[ASSUMPTION — ADR-0015 D1, D9, D11; TBD-37.]` |
| `phone_type`                 | `ENUM('FEATURE_PHONE','SMARTPHONE')` | `NOT NULL`                                              | Determines Farmer Portal eligibility only, never SMS Receipt eligibility, per REQ-FUNC-FARMCC.1.                                                                                                                                                                                                       |
| `consent_signature_captured` | `BOOLEAN`                            | `NOT NULL, DEFAULT FALSE`                               | Flags whether the physical-signature consent record exists, per Constraint 2.                                                                                                                                                                                                                          |
| `consent_timestamp`          | `DATETIME`                           | `NULL`                                                  | Digital log timestamp of the physical signature consent capture, per REQ-FUNC-FARMCC.2. `NULL` until consent is captured; registration is not complete while `NULL`.                                                                                                                                   |
| `ledger_balance`             | `DECIMAL(15,2)`                      | `NOT NULL, DEFAULT 0.00, CHECK (ledger_balance >= 0)`   | Denormalized cache of the current cumulative Ledger balance for fast reads; the authoritative, append-only mutation history lives in the **Ledger_Entry** table (B.5). Must never be written to directly outside the single Ledger-mutation module (REQ-FUNC-LEDGER.5).                                |
| `bank_name`                  | `VARCHAR(640)`                       | `NULL`                                                  | Optional — present only if the Farmer has a bank account on file, per REQ-FUNC-FARMCC.3. Stored encrypted as `v1:` + base64 text (AES-256-GCM, bound to the Farmer id; `PII_ENCRYPTION_KEY`); the plaintext stays limited to 100 characters (at most 575 stored characters). Built in V20 (width) and V21 (Java backfill). `[ASSUMPTION — ADR-0015 D19; key rotation is open, TBD-16; TBD-37.]`                                                                                                                                                                                                               |
| `bank_account_number`        | `VARCHAR(255)`                       | `NULL`                                                  | Optional. Stored encrypted as `v1:` + base64 text (ADR-0006 D3), wide enough for the ciphertext of a plaintext of at most 50 characters. The plaintext is limited to 150 UTF-8 bytes so the stored value fits `VARCHAR(255)`. `[TBD — see Appendix G, TBD-16: the length of the plaintext, format validation and key rotation are still open.]` |
| `bank_account_holder_name`   | `VARCHAR(640)`                       | `NULL`                                                  | Optional. Stored encrypted like `bank_name` (plaintext limit 100 characters, at most 575 stored characters; V20, V21). `[ASSUMPTION — ADR-0015 D19; TBD-16, TBD-37.]`                                                                                                                                                                                                                                                                                              |
| `contact_details`            | `VARCHAR(1536)`                      | `NULL`                                                  | Profile/contact details, per knowledge_base.md §2's Farmer entity. Stored encrypted like `bank_name`; the plaintext stays limited to 255 characters (at most 1403 stored characters; V20, V21). `[ASSUMPTION — ADR-0015 D19; TBD-16, TBD-37.]`                                                                                                                                                                                                                                     |
| `portal_credentials_hash`    | `VARCHAR(255)`                       | `NULL`                                                  | Only present if `phone_type = 'SMARTPHONE'` and the Farmer has activated Farmer Portal access, per REQ-FUNC-AUTH.2.                                                                                                                                                                                    |
| `erased_at`                  | `DATETIME`                           | `NULL`                                                  | Set when a Data Subject erasure request is fulfilled; the Farmer's personal fields are then pseudonymised and the Ledger and Disbursement rows are kept. `NULL` for every other Farmer. Added by V16; nothing writes it until the erasure work (Prompt 3). Accepted by the owner 2026-10-26 per REQ-FUNC-FARMCC.8. `[ASSUMPTION — ADR-0015 D3; TBD-33, TBD-37.]` |
| `created_at`                 | `DATETIME`                           | `DEFAULT CURRENT_TIMESTAMP`                             | Audit timestamp for record creation.                                                                                                                                                                                                                                                                   |
| `updated_at`                 | `DATETIME`                           | `DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP` | Audit timestamp for last modification.                                                                                                                                                                                                                                                                 |

`consent_signature_captured` is TRUE exactly when `consent_timestamp` is not NULL (constraint `chk_farmer_consent_consistency`).

**Indexes:**

- `PRIMARY KEY (farmer_id)`
- `INDEX idx_farmer_collection_center (collection_center_id)`
- `UNIQUE INDEX idx_farmer_mobile_number_hash (mobile_number_hash)` — replaces `idx_farmer_mobile_number (mobile_number)`, which cannot index ciphertext (V18). `[ASSUMPTION — ADR-0015 D1; TBD-37.]`

---

#### B.2 Collection_Center Table

| Column Name            | SQL Data Type  | Constraints                                             | Description                                                            |
| ---------------------- | -------------- | ------------------------------------------------------- | ---------------------------------------------------------------------- |
| `collection_center_id` | `VARCHAR(36)`  | `PK, NOT NULL`                                          | Unique Center ID, per knowledge_base.md §2's Collection Center entity. |
| `name`                 | `VARCHAR(150)` | `NOT NULL`                                              | Collection Center name.                                                |
| `region`               | `VARCHAR(100)` | `NOT NULL`                                              | Region, part of the MILCO island-wide network.                         |
| `disbursement_frequency` | `ENUM('WEEKLY','MONTHLY')` | `NOT NULL, DEFAULT 'MONTHLY'`             | The center's Disbursement cadence, per Rule 5 and REQ-FUNC-DISB.11. Default `MONTHLY` is an assumption (TBD-28); `PUT /api/v1/collection-centers/:id/disbursement-frequency` changes it. |
| `created_at`           | `DATETIME`     | `DEFAULT CURRENT_TIMESTAMP`                             | Audit timestamp.                                                       |
| `updated_at`           | `DATETIME`     | `DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP` | Audit timestamp.                                                       |

**Indexes:**

- `PRIMARY KEY (collection_center_id)`

_Note: No columns beyond the attributes listed in knowledge_base.md §2 (name, region, Disbursement cadence) are included; in particular no cooperative affiliation type or chilling capacity. `disbursement_frequency` was added under REQ-FUNC-FARMCC.8 (knowledge_base.md §2 updated, TBD-28)._

---

#### B.3 Collection_Center_Staff Table

| Column Name            | SQL Data Type           | Constraints                                                      | Description                                                                                                                                                                                                                                                                                                    |
| ---------------------- | ----------------------- | ---------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `staff_id`             | `VARCHAR(36)`           | `PK, NOT NULL`                                                   | Unique Collection Center Staff/Admin account ID.                                                                                                                                                                                                                                                               |
| `username`             | `VARCHAR(50)`           | `NOT NULL, UNIQUE`                                               | Login identifier for Collection Center Staff/Admin authentication, per REQ-FUNC-AUTH.1. Unique across all accounts (`idx_staff_username`). Added by migration V8; see docs/adr/0002-auth-decisions.md (D2). |
| `collection_center_id` | `VARCHAR(36)`           | `FK -> Collection_Center(collection_center_id), NOT NULL, INDEX` | The single Collection Center this account is affiliated with, per REQ-FUNC-FARMCC.6 (single-affiliation adopted default — `[TBD, see Appendix G]`).                                                                                                                                                            |
| `role`                 | `ENUM('STAFF','ADMIN')` | `NOT NULL`                                                       | Distinguishes Collection Center Staff from Collection Center Admin sub-roles. `[TBD — see Appendix G: knowledge_base.md's Glossary names "Collection Center Staff / Collection Center Admin" together without enumerating which actions are Admin-only vs. Staff-permitted, per REQ-FUNC-AUTH.6's open item.]` |
| `credentials_hash`     | `VARCHAR(255)`          | `NOT NULL`                                                       | Hashed login credentials for JWT authentication, per REQ-FUNC-AUTH.1.                                                                                                                                                                                                                                          |
| `created_at`           | `DATETIME`              | `DEFAULT CURRENT_TIMESTAMP`                                      | Audit timestamp.                                                                                                                                                                                                                                                                                               |
| `updated_at`           | `DATETIME`              | `DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP`          | Audit timestamp.                                                                                                                                                                                                                                                                                               |

**Indexes:**

- `PRIMARY KEY (staff_id)`
- `UNIQUE INDEX idx_staff_username (username)`
- `INDEX idx_staff_collection_center (collection_center_id)`

---

#### B.4 Milk_Intake_Record Table

| Column Name            | SQL Data Type   | Constraints                                                      | Description                                                                                                                                         |
| ---------------------- | --------------- | ---------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| `intake_id`            | `VARCHAR(36)`   | `PK, NOT NULL`                                                   | Unique Milk Intake Record ID.                                                                                                                       |
| `farmer_id`            | `VARCHAR(36)`   | `FK -> Farmer(farmer_id), NOT NULL, INDEX`                       | The Farmer who delivered milk.                                                                                                                      |
| `collection_center_id` | `VARCHAR(36)`   | `FK -> Collection_Center(collection_center_id), NOT NULL, INDEX` | The Collection Center where the Intake was recorded.                                                                                                |
| `volume_liters`        | `DECIMAL(10,2)` | `NOT NULL, CHECK (volume_liters > 0)`                            | Volume delivered, in liters.                                                                                                                        |
| `lr_clr`               | `DECIMAL(6,2)`  | `NOT NULL`                                                       | Lactometer Reading / Corrected Lactometer Reading — labeled ambiguously pending resolution of Rule 2b's CLR-vs-LR open question (REQ-FUNC-PRICE.2). |
| `fat_percent`          | `DECIMAL(5,2)`  | `NOT NULL, CHECK (fat_percent >= 0 AND fat_percent <= 100)`      | Fat% (Gerber test result).                                                                                                                          |
| `snf_percent`          | `DECIMAL(5,2)`  | `NOT NULL`                                                       | Computed SNF%, per Rule 2b.                                                                                                                         |
| `nf_value`             | `DECIMAL(8,4)`  | `NOT NULL`                                                       | Computed NF, per Rule 1.                                                                                                                            |
| `payout_amount`        | `DECIMAL(15,2)` | `NOT NULL`                                                       | Computed final payout, per Rule 3.                                                                                                                  |
| `intake_timestamp`     | `DATETIME`      | `NOT NULL (covered by the composite B-Tree index below)`         | Timestamp of the Intake event; B-Tree indexed for range-scan reporting queries.                                                                     |

**Indexes:**

- `PRIMARY KEY (intake_id)`
- `INDEX idx_intake_farmer (farmer_id)`
- Composite B-Tree index on `(collection_center_id, intake_timestamp)` — supports Collection Center-scoped reporting and the "morning rush" query pattern described in the Deep Research Note.

---

#### B.5 Ledger_Entry Table

| Column Name              | SQL Data Type                                     | Constraints                                 | Description                                                                                                                                                            |
| ------------------------ | ------------------------------------------------- | ------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `ledger_entry_id`        | `VARCHAR(36)`                                     | `PK, NOT NULL`                              | Unique Ledger mutation event ID — the authoritative, append-only history underlying `Farmer.ledger_balance`, per REQ-FUNC-LEDGER.7.                                    |
| `farmer_id`              | `VARCHAR(36)`                                     | `FK -> Farmer(farmer_id), NOT NULL, INDEX`  | The Farmer whose balance this entry affects.                                                                                                                           |
| `event_type`             | `ENUM('INTAKE_INCREASE','DISBURSEMENT_DECREASE','REVERSAL_INCREASE')` | `NOT NULL`                                  | Restricts every entry to exactly one of the three event types authorized by Invariant 2 — no other event type may exist in this table.                                   |
| `amount`                 | `DECIMAL(15,2)`                                   | `NOT NULL`                                  | Signed effect on the balance (positive for `INTAKE_INCREASE` and `REVERSAL_INCREASE`, negative for `DISBURSEMENT_DECREASE`), per Invariants 2, 4, 5.                                           |
| `source_intake_id`       | `VARCHAR(36)`                                     | `FK -> Milk_Intake_Record(intake_id), NULL` | Populated only when `event_type = 'INTAKE_INCREASE'` — traceability required by Invariant 2.                                                                           |
| `source_disbursement_id` | `VARCHAR(36)`                                     | `FK -> Disbursement(disbursement_id), NULL` | Populated only when `event_type` is `'DISBURSEMENT_DECREASE'` (the confirmed Disbursement) or `'REVERSAL_INCREASE'` (the Reversal Disbursement's own id) — traceability required by Invariant 2 and Invariant 5 (only a `CONFIRMED` Disbursement may populate this). |
| `resulting_balance`      | `DECIMAL(15,2)`                                   | `NOT NULL, CHECK (resulting_balance >= 0)`  | Balance immediately after this entry — enables Invariant 4's "non-negative at every intermediate state" check to be verified directly from history.                    |
| `created_at`             | `DATETIME`                                        | `NOT NULL (covered by the composite (farmer_id, created_at) B-Tree index below)` | Timestamp of the mutation.                                                                                                                                             |

**Indexes:**

- `PRIMARY KEY (ledger_entry_id)`
- Composite B-Tree index on `(farmer_id, created_at)` — supports balance-history replay and audit queries per REQ-FUNC-LEDGER.7.
- `CHECK` constraint: exactly one of `source_intake_id` / `source_disbursement_id` must be non-`NULL`, matching `event_type` — enforced at the application layer within the single Ledger-mutation module (REQ-FUNC-LEDGER.5), since standard SQL `CHECK` constraints cannot express this cross-column conditional in a portable way.

---

#### B.6 Disbursement Table

| Column Name                       | SQL Data Type                                                         | Constraints                                             | Description                                                                                                                                                                                            |
| --------------------------------- | --------------------------------------------------------------------- | ------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `disbursement_id`                 | `VARCHAR(36)`                                                         | `PK, NOT NULL`                                          | Unique Disbursement ID.                                                                                                                                                                                |
| `farmer_id`                       | `VARCHAR(36)`                                                         | `FK -> Farmer(farmer_id), NOT NULL, INDEX`              | The Farmer being paid.                                                                                                                                                                                 |
| `initiating_staff_id`             | `VARCHAR(36)`                                                         | `FK -> Collection_Center_Staff(staff_id), NOT NULL`     | The Collection Center Admin who initiated it.                                                                                                                                                          |
| `method`                          | `ENUM('BANK','CASH')`                                                 | `NOT NULL`                                              | Disbursement method, per Rule 5.                                                                                                                                                                       |
| `amount`                          | `DECIMAL(15,2)`                                                       | `NOT NULL, CHECK (amount > 0)`                          | Disbursement amount.                                                                                                                                                                                   |
| `disbursement_date`               | `DATE`                                                                | `NOT NULL`                                              | Date funds were sent/handed over externally.                                                                                                                                                           |
| `frequency_context`               | `ENUM('WEEKLY','MONTHLY')`                                            | `NOT NULL`                                              | Per-Collection-Center configured cadence, per REQ-FUNC-DISB.11.                                                                                                                                        |
| `status`                          | `ENUM('INITIATED','PROOF_UPLOADED','CONFIRMED','DISPUTED','FLAGGED')` | `NOT NULL, DEFAULT 'INITIATED'`                         | Full state lifecycle per Rule 5 and Rule 7 — reproduced exactly, never as a boolean flag.                                                                                                              |
| `proof_of_payment_file_ref`       | `VARCHAR(255)`                                                        | `NULL`                                                  | Reference to the mandatory Proof of Payment file (PDF/photo); `NULL` while `status = 'INITIATED'`, and always `NULL` on a Reversal row (which carries `reversal_justification_file_ref` instead). Mandatory for both `BANK` and `CASH` before reaching `PROOF_UPLOADED`, per REQ-FUNC-DISB.3.    |
| `dispute_reason`                  | `VARCHAR(500)`                                                        | `NULL`                                                  | Populated only when `status` transitions to `DISPUTED`/`FLAGGED`, per REQ-FUNC-DISB.6.                                                                                                                 |
| `reversal_of_disbursement_id`     | `VARCHAR(36)`                                                         | `FK -> Disbursement(disbursement_id), NULL`             | Self-referencing FK: populated only on a Reversal Disbursement, linking it to the original `CONFIRMED` Disbursement it reverses, per Rule 7 and Invariant 7. `NULL` on all non-Reversal Disbursements. |
| `reversal_justification_file_ref` | `VARCHAR(255)`                                                        | `NULL`                                                  | Proof/justification file for a Reversal, populated only when `reversal_of_disbursement_id` is non-`NULL`, per Rule 7, item 2.                                                                          |
| `created_at`                      | `DATETIME`                                                            | `DEFAULT CURRENT_TIMESTAMP`                             | Audit timestamp.                                                                                                                                                                                       |
| `updated_at`                      | `DATETIME`                                                            | `DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP` | Audit timestamp.                                                                                                                                                                                       |

**Indexes:**

- `PRIMARY KEY (disbursement_id)`
- `INDEX idx_disbursement_farmer (farmer_id)`
- `INDEX idx_disbursement_status (status)` — supports lifecycle-stage queries (e.g. finding all `INITIATED` Disbursements pending Proof of Payment).
- `UNIQUE INDEX idx_disbursement_reversal (reversal_of_disbursement_id)` — supports audit-history traversal from an original Disbursement to its Reversal, per REQ-FUNC-DISB.10, and allows at most one Reversal per original (INV-07). Many `NULL` values stay allowed (all non-Reversal rows).

_Note: On a Reversal row `proof_of_payment_file_ref` is `NULL` and `reversal_justification_file_ref` holds the reference instead. `proof_of_payment_file_ref` holds an opaque, server-generated reference (`<uuid>.<ext>`), never a path and never a client file name. The file itself is stored encrypted outside the database (ADR-0010 D4, TBD-29)._

_Note: A `CONFIRMED` Disbursement's core fields (`farmer_id`, `amount`, `method`, `disbursement_date`) must never be updated in place once `status = 'CONFIRMED'`, per Invariant 8 — this is enforced at the application layer within the single Disbursement-lifecycle service, not expressible as a native SQL constraint._

---

#### B.7 SMS_Receipt Table

| Column Name                  | SQL Data Type   | Constraints                                             | Description                                                                                                                              |
| ---------------------------- | --------------- | ------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| `sms_receipt_id`             | `VARCHAR(36)`   | `PK, NOT NULL`                                          | Unique SMS Receipt event ID.                                                                                                             |
| `intake_id`                  | `VARCHAR(36)`   | `FK -> Milk_Intake_Record(intake_id), UNIQUE, NOT NULL` | The triggering Milk Intake Record — `UNIQUE` enforces Invariant 3's "exactly one SMS Receipt per Intake" rule at the schema level.       |
| `farmer_mobile_number`       | `VARCHAR(255)`  | `NOT NULL`                                              | Denormalized copy of the Farmer's mobile number at time of dispatch, for audit permanence even if the Farmer later changes their number. Stored encrypted (`v1:` + base64, `PII_ENCRYPTION_KEY`), widened from `VARCHAR(20)`. Written once on insert and never read back; the SMS is addressed from the event. Existing rows are encrypted by V17. Replaced by a placeholder on erasure (planned). `[ASSUMPTION — ADR-0015 D1, D3; TBD-37.]` |
| `volume_liters`              | `DECIMAL(10,2)` | `NOT NULL`                                              | Copied from the source Intake, per knowledge_base.md §2's SMS Receipt entity.                                                            |
| `lr_clr`                     | `DECIMAL(6,2)`  | `NOT NULL`                                              | Copied from the source Intake.                                                                                                           |
| `fat_percent`                | `DECIMAL(5,2)`  | `NOT NULL`                                              | Copied from the source Intake.                                                                                                           |
| `snf_percent`                | `DECIMAL(5,2)`  | `NOT NULL`                                              | Copied from the source Intake.                                                                                                           |
| `accumulated_ledger_balance` | `DECIMAL(15,2)` | `NOT NULL`                                              | Farmer's Ledger balance at the moment of dispatch.                                                                                       |
| `delivery_timestamp`         | `DATETIME`      | `NOT NULL`                                              | Timestamp of SMS delivery (or dispatch attempt).                                                                                         |

**Indexes:**

- `PRIMARY KEY (sms_receipt_id)`
- `UNIQUE INDEX idx_sms_receipt_intake (intake_id)` — enforces Invariant 3 at the schema level.

---

#### B.8 Farmer_Portal_Session Table

| Column Name     | SQL Data Type  | Constraints                                | Description                                                                                                                                                        |
| --------------- | -------------- | ------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `session_id`    | `VARCHAR(36)`  | `PK, NOT NULL`                             | Unique session ID.                                                                                                                                                 |
| `farmer_id`     | `VARCHAR(36)`  | `FK -> Farmer(farmer_id), NOT NULL, INDEX` | The Farmer this session belongs to — only valid for Farmers where `Farmer.phone_type = 'SMARTPHONE'`, per REQ-FUNC-PORTAL.1.                                       |
| `session_token` | `VARCHAR(500)` | `NOT NULL`                                 | Session token, per knowledge_base.md §2's Farmer Portal Session entity.                                                                                            |
| `created_at`    | `DATETIME`     | `DEFAULT CURRENT_TIMESTAMP`                | Session creation timestamp.                                                                                                                                        |
| `expires_at`    | `DATETIME`     | `NOT NULL`                                 | Session expiry. `[TBD — see Appendix G: exact expiry duration not specified in knowledge_base.md, consistent with the JWT-expiry TBD flagged in REQ-FUNC-AUTH.1.]` |

> **Clarification (no schema change):** `session_token` stores the lowercase hex SHA-256 fingerprint of the issued JWT (64 characters), never the raw token. A row is written on each successful Farmer Portal login as an audit record; request authentication does not read it, so the application tier stays stateless (REQ-NF-SCAL-6.1). See docs/adr/0004-login-endpoints.md (F7).

**Indexes:**

- `PRIMARY KEY (session_id)`
- `INDEX idx_portal_session_farmer (farmer_id)`

---

#### B.9 Inquiry Table

| Column Name            | SQL Data Type | Constraints                                                      | Description                                                                                                                                                                                                                                       |
| ---------------------- | ------------- | ---------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `inquiry_id`           | `VARCHAR(36)` | `PK, NOT NULL`                                                   | Unique Inquiry ID.                                                                                                                                                                                                                                |
| `farmer_id`            | `VARCHAR(36)` | `FK -> Farmer(farmer_id), NOT NULL, INDEX`                       | The submitting Farmer.                                                                                                                                                                                                                            |
| `collection_center_id` | `VARCHAR(36)` | `FK -> Collection_Center(collection_center_id), NOT NULL, INDEX` | **Inherited from the submitting Farmer's registered Collection Center** at submission time — never client-supplied, per REQ-FUNC-PORTAL.6. This is the explicit foreign key supporting Invariant 6's visibility scoping.                          |
| `inquiry_text`         | `TEXT`        | `NOT NULL`                                                       | Inquiry text/category.                                                                                                                                                                                                                            |
| `submission_timestamp` | `DATETIME`    | `NOT NULL`                                                       | Timestamp of submission.                                                                                                                                                                                                                          |
| `status`               | `VARCHAR(50)` | `NOT NULL`                                                       | Inquiry status. `[TBD — see Appendix G: knowledge_base.md §2 lists "status" as an Inquiry attribute but does not enumerate its possible values (e.g. OPEN/REPLIED/CLOSED); an ENUM should replace this VARCHAR once the value set is confirmed.]` |
| `reply_text`           | `TEXT`        | `NULL`                                                           | Populated when a Collection Center Admin replies, per Rule 6.                                                                                                                                                                                     |
| `reply_timestamp`      | `DATETIME`    | `NULL`                                                           | Populated alongside `reply_text`.                                                                                                                                                                                                                 |

**Indexes:**

- `PRIMARY KEY (inquiry_id)`
- `INDEX idx_inquiry_collection_center (collection_center_id)` — the primary index supporting Invariant 6's data-access-layer enforcement: every Inquiry query performed by a Collection Center Admin must filter on this column matching their own affiliated Collection Center.
- `INDEX idx_inquiry_farmer (farmer_id)`

---

#### B.10 Aggregator_Management_Official Table

| Column Name        | SQL Data Type | Constraints                 | Description                                                                                                                              |
| ------------------ | ------------- | --------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| `official_id`      | `VARCHAR(36)` | `PK, NOT NULL`              | Unique Aggregator Management identity ID.                                                                                                |
| `username`         | `VARCHAR(50)` | `NOT NULL, UNIQUE`          | Login identifier for Aggregator Management authentication, per REQ-FUNC-AUTH.4.                                                          |
| `credentials_hash` | `VARCHAR(255)`| `NOT NULL`                  | Hashed login credentials for JWT authentication, per REQ-FUNC-AUTH.4.                                                                    |
| `created_at`       | `DATETIME`    | `DEFAULT CURRENT_TIMESTAMP` | Audit timestamp.                                                                                                                         |
| `updated_at`       | `DATETIME`    | `DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP` | Audit timestamp.                                                                                             |

No Collection Center column: Aggregator Management is cross-center by definition. `[TBD — see Appendix G, TBD-18: how these identities are provisioned is unspecified.]`

**Indexes:**

- `PRIMARY KEY (official_id)`
- `UNIQUE INDEX idx_aggregator_official_username (username)`
---

#### B.11 Data_Subject_Request Table

`[ASSUMPTION — ADR-0015 D5; TBD-37.]` Created by V19.

| Column Name            | SQL Data Type                | Constraints                                                | Description |
| ---------------------- | ---------------------------- | ---------------------------------------------------------- | ----------- |
| `request_id`           | `VARCHAR(36)`                | `PK, NOT NULL`                                             | Unique request ID. |
| `farmer_id`            | `VARCHAR(36)`                | `FK -> Farmer(farmer_id), NOT NULL, INDEX`                 | The Farmer the request is about. The Collection Center is reached through this join; there is no `collection_center_id` column here. |
| `request_type`         | `ENUM('ACCESS','ERASURE')`   | `NOT NULL`                                                 | Kind of Data Subject request (REQ-FUNC-PDPA.3). |
| `status`               | `ENUM('OPEN','FULFILLED')`   | `NOT NULL`                                                 | "Overdue" is derived (`OPEN` and `due_at` in the past), never stored. |
| `received_at`          | `DATETIME`                   | `NOT NULL`                                                 | Server UTC clock at logging; a client cannot supply it (REQ-NF-SEC-3.6). |
| `due_at`               | `DATETIME`                   | `NOT NULL`                                                 | `received_at` plus 21 days (Constraint 3). |
| `resolved_at`          | `DATETIME`                   | `NULL`                                                     | Set when fulfilled. |
| `logged_by_staff_id`   | `VARCHAR(36)`                | `FK -> Collection_Center_Staff(staff_id), NOT NULL`        | The Staff or Admin who logged the request. |
| `resolved_by_staff_id` | `VARCHAR(36)`                | `FK -> Collection_Center_Staff(staff_id), NULL`            | The Admin who fulfilled it; `NULL` until fulfilled. |
| `created_at`           | `DATETIME`                   | `DEFAULT CURRENT_TIMESTAMP`                                | Audit timestamp for record creation. |

At most one `OPEN` request per Farmer per `request_type` is enforced by the service inside the create transaction (MySQL has no partial unique index). The export of an `ACCESS` request is never stored.

**Indexes:**

- `PRIMARY KEY (request_id)`
- `INDEX idx_dsr_status_due (status, due_at)` — the list and the daily overdue check.
- `INDEX idx_dsr_farmer (farmer_id)`

---

#### B.12 Intake_Idempotency_Key Table

`[ASSUMPTION — ADR-0019; TBD-24, TBD-25.]` Created by V22. One row per Idempotency-Key accepted by `POST /api/v1/intakes` (REQ-NF-RELY-5.2). It holds no personal data: a key, a hash and an Intake id.

| Column Name            | SQL Data Type  | Constraints                                                            | Description |
| ---------------------- | -------------- | ---------------------------------------------------------------------- | ----------- |
| `collection_center_id` | `VARCHAR(36)`  | `PK (part 1), FK -> Collection_Center(collection_center_id), NOT NULL` | The caller's own Collection Center, taken from the token. A key is scoped to a center, so two centers may use the same key. |
| `idempotency_key`      | `CHAR(36)`     | `PK (part 2), NOT NULL`                                                | The client's UUID, stored in lower case. |
| `request_hash`         | `CHAR(64)`     | `NOT NULL`                                                             | SHA-256 (hex) over `farmerId`, `collectionCenterId`, `volumeLiters`, `lr` and `fatPercent` in canonical form (a decimal without trailing zeros, so `10` and `10.00` are equal). Used only to tell a replay from a different request. |
| `intake_id`            | `VARCHAR(36)`  | `FK -> Milk_Intake_Record(intake_id), UNIQUE, NULL`                    | The Intake the key created. `NULL` only inside the transaction that claims the key (the key is claimed before the Intake exists); never `NULL` after commit. |
| `created_at`           | `DATETIME`     | `NOT NULL, DEFAULT CURRENT_TIMESTAMP`                                  | Server time the key was claimed. |

A failed request leaves no row (the claim is in the same transaction as the Intake and rolls back with it). Nothing is deleted: the retention period is TBD-24.

**Indexes:**

- `PRIMARY KEY (collection_center_id, idempotency_key)` — the claim, and the duplicate check.
- `UNIQUE INDEX uq_idempotency_intake (intake_id)` — one key per Intake.

#### B.13 Disbursement_Idempotency_Key Table

`[ASSUMPTION — ADR-0022; TBD-24, TBD-32.]` Created by V23. One row per Idempotency-Key accepted by `POST /api/v1/disbursements` (REQ-NF-RELY-5.2). It holds no personal data: a key, a hash and a Disbursement id.

| Column Name            | SQL Data Type  | Constraints                                                            | Description |
| ---------------------- | -------------- | ---------------------------------------------------------------------- | ----------- |
| `collection_center_id` | `VARCHAR(36)`  | `PK (part 1), FK -> Collection_Center(collection_center_id), NOT NULL` | The caller's own Collection Center, taken from the token. Two centers may use the same key. |
| `idempotency_key`      | `CHAR(36)`     | `PK (part 2), NOT NULL`                                                | The client's UUID, stored in lower case. |
| `request_hash`         | `CHAR(64)`     | `NOT NULL`                                                             | SHA-256 (hex) over `farmerId`, `method`, `amount` (without trailing zeros), `date` and `frequencyContext`. Used only to tell a replay from a different request. |
| `disbursement_id`      | `VARCHAR(36)`  | `FK -> Disbursement(disbursement_id) ON DELETE CASCADE, UNIQUE, NULL`  | The Disbursement the key created. `NULL` only inside the transaction that claims the key; never `NULL` after commit. The application never deletes a Disbursement; the cascade only keeps test cleanup simple. |
| `created_at`           | `DATETIME`     | `NOT NULL, DEFAULT CURRENT_TIMESTAMP`                                  | Server time the key was claimed. |

A failed request leaves no row. Nothing is deleted: the retention period is TBD-24.

**Indexes:**

- `PRIMARY KEY (collection_center_id, idempotency_key)` — the claim, and the duplicate check.
- `UNIQUE INDEX uq_disbursement_idempotency (disbursement_id)` — one key per Disbursement.

---

### Appendix C: Algorithmic Specifications

---

#### C.1 PricingEngine — NF and SNF Calculation

**Purpose:** Computes the two quality-related solids metrics — NF and SNF% — from a Milk Intake Record's raw LR/CLR and Fat% inputs, as pure, deterministic functions with financial-grade decimal precision.

**Implements Business Rule:** BR-01 (Rule 1 — NF Formula) and BR-02 (Rule 2b — SNF Formula), per §2.8.

**Mathematical Foundation:**

> **Rule 1 (NF):**
> `NF = (0.25 × LR) + (0.22 × Fat%) + 0.72`
>
> **Rule 2b (SNF%):**
> `SNF% = (CLR ÷ 4) + (0.22 × Fat%) + 0.72`
>
> Both formulas must be evaluated using fixed-point/arbitrary-precision decimal arithmetic (e.g. Java `BigDecimal`) — never IEEE 754 floating-point — per Rule 1's financial-grade precision mandate. Per Invariant 1, both computations must be pure and deterministic: identical LR/CLR and Fat% inputs must always yield identical NF and SNF% outputs, and no code path may silently override a computed value without an accompanying, auditable override record.
>
> **⚠️ Open item (Rule 2b):** This specification treats the `lr_clr` input as already representing CLR. Whether the raw entered value ("LR" in Rule 1's naming) is already temperature-corrected, or whether a separate correction step must run first, is unresolved — see REQ-FUNC-PRICE.2 and Appendix G.

**Pseudo-Code:**

```
FUNCTION ComputeNF(lrClrInput: Decimal, fatPercent: Decimal) -> Decimal:

  // STEP 1: Validate preconditions — reject before any computation, per REQ-FUNC-PRICE.7
  IF lrClrInput IS NULL OR fatPercent IS NULL THEN
    RETURN Exception('Invalid or missing intake measurement')
  END IF
  IF lrClrInput < 0 OR fatPercent < 0 OR fatPercent > 100 THEN
    RETURN Exception('Invalid or missing intake measurement')
  END IF

  // STEP 2: Apply Rule 1's exact formula using Decimal (never float/double) arithmetic
  nf = Decimal.multiply(Decimal("0.25"), lrClrInput)
         .add(Decimal.multiply(Decimal("0.22"), fatPercent))
         .add(Decimal("0.72"))

  // STEP 3: Return — no manual override permitted without an auditable override record (Invariant 1)
  RETURN nf

END FUNCTION


FUNCTION ComputeSNF(lrClrInput: Decimal, fatPercent: Decimal) -> Decimal:

  // STEP 1: Validate preconditions — identical precondition check to ComputeNF
  IF lrClrInput IS NULL OR fatPercent IS NULL THEN
    RETURN Exception('Invalid or missing intake measurement')
  END IF
  IF lrClrInput < 0 OR fatPercent < 0 OR fatPercent > 100 THEN
    RETURN Exception('Invalid or missing intake measurement')
  END IF

  // STEP 2: Apply Rule 2b's exact formula using Decimal arithmetic
  // NOTE: lrClrInput is assumed to already be CLR — see Appendix G open item on CLR-vs-LR ambiguity
  snfPercent = Decimal.divide(lrClrInput, Decimal("4"))
                 .add(Decimal.multiply(Decimal("0.22"), fatPercent))
                 .add(Decimal("0.72"))

  // STEP 3: Return
  RETURN snfPercent

END FUNCTION
```

**Time Complexity:** O(1) — both are fixed-arithmetic, constant-time computations with no iteration or lookups.

**Key Boundary Conditions:**

| Condition                                     | Handling                                                                                                                                                                                                                 |
| --------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `lrClrInput` or `fatPercent` missing/null     | Rejected in Step 1 with a descriptive exception before any arithmetic, per REQ-FUNC-PRICE.7.                                                                                                                             |
| `fatPercent` negative or > 100                | Rejected in Step 1 — Fat% is a percentage and must fall within a valid range.                                                                                                                                            |
| Repeated computation on identical inputs      | Must yield an identical result every time (Invariant 1) — no hidden state, randomness, or time-dependence permitted in either function.                                                                                  |
| Whether `lrClrInput` is raw LR or already CLR | **Unresolved** — see Appendix G; this specification's Rule 2b implementation assumes the input is already CLR, consistent with the formula's literal definition, but this is explicitly flagged as pending confirmation. |

**Implementation notes (ADR-0007):** NF is rounded HALF_UP to 4 decimals, SNF% to 2 decimals, and the payout is rounded once, at the end, to 2 decimals (the column scales of B.4). The SNF tier lookup uses the rounded 2-decimal SNF%, so a stored record reproduces its own payout. Inputs with more decimals than their column, or that overflow it, are rejected, not truncated; an SNF% above 999.99 is rejected. The CLR comes from the `ClrSource` seam, which currently returns the entered LR unchanged (TBD-01).

---

#### C.2 PricingEngine — Double-Axis Tiered Payout Calculation

**Purpose:** Determines the final payout for a Milk Intake Record by applying a base per-liter rate adjusted by both Fat% and SNF% tier multipliers, implementing Rule 2a's principle that compensation is driven by quality, not volume alone.

**Implements Business Rule:** BR-02 (Rule 2a) and BR-03 (Rule 3 — Double-axis / "Equivalent Fat Unit" pricing matrix), per §2.8.

**Mathematical Foundation:**

> **Rule 3:**
> `payout = volume_liters × base_rate_per_liter × fat_multiplier(Fat%) × snf_multiplier(SNF%)`
>
> where `fat_multiplier` and `snf_multiplier` are tier-lookup functions over configurable, non-overlapping, gap-free threshold ranges. Per knowledge_base.md Rule 3, `PRICING_BASE_RATE_PER_LITER` and all tier thresholds/multipliers are **environment-configurable values, illustrative placeholders only** — not DAPH-sourced, and must be replaced with real DAPH rate-table values before production use, without altering this tier-lookup structure itself. The example configuration currently in use (base rate ≈ 90.00; Fat% tiers at 3.0/3.5/4.0; SNF% tiers at 8.0/8.5/9.0) is reproduced below **only to illustrate the lookup mechanism**, per the Blocked status noted in knowledge_base.md §4.

**Pseudo-Code:**

```
// CONFIGURATION — environment-configurable, illustrative placeholders only (Rule 3, Blocked)
// Real DAPH base rate and tier thresholds/multipliers must replace these before production.
CONFIG PRICING_BASE_RATE_PER_LITER = EnvVar("PRICING_BASE_RATE_PER_LITER")  // e.g. 90.00 (placeholder)
CONFIG FAT_TIERS = EnvVar("PRICING_FAT_TIER_*")   // ordered list of (min_threshold, multiplier) pairs
CONFIG SNF_TIERS = EnvVar("PRICING_SNF_TIER_*")   // ordered list of (min_threshold, multiplier) pairs
// Variables: PRICING_FAT_TIER_<n>_MIN / _MULTIPLIER and PRICING_SNF_TIER_<n>_MIN / _MULTIPLIER, n = 0..3.
// Tier 0 is the baseline tier at minimum 0 (D2, TBD-02 assumption), so every valid input resolves to a tier.


FUNCTION FatMultiplier(fatPercent: Decimal, fatTiers: List<TierConfig>) -> Decimal:

  // STEP 1: Tiers are pre-sorted ascending by min_threshold (configuration-time invariant)
  matchedTier = NULL

  // STEP 2: Find the highest tier whose min_threshold is satisfied by fatPercent
  FOR EACH tier IN fatTiers (ascending order):
    IF fatPercent >= tier.min_threshold THEN
      matchedTier = tier
    END IF
  END FOR

  // STEP 3: Validate a tier was found — every valid Fat% must resolve to exactly one tier (REQ-FUNC-PRICE.5)
  IF matchedTier IS NULL THEN
    RETURN Exception('Fat% value falls below the lowest configured pricing tier')
  END IF

  RETURN matchedTier.multiplier

END FUNCTION


FUNCTION SnfMultiplier(snfPercent: Decimal, snfTiers: List<TierConfig>) -> Decimal:

  // Identical tier-lookup logic to FatMultiplier, applied to the SNF% axis
  matchedTier = NULL
  FOR EACH tier IN snfTiers (ascending order):
    IF snfPercent >= tier.min_threshold THEN
      matchedTier = tier
    END IF
  END FOR

  IF matchedTier IS NULL THEN
    RETURN Exception('SNF% value falls below the lowest configured pricing tier')
  END IF

  RETURN matchedTier.multiplier

END FUNCTION


FUNCTION ComputePayout(volumeLiters: Decimal, fatPercent: Decimal, snfPercent: Decimal) -> Decimal:

  // STEP 1: Validate preconditions, per REQ-FUNC-PRICE.7
  IF volumeLiters IS NULL OR volumeLiters <= 0 THEN
    RETURN Exception('Invalid or missing intake measurement')
  END IF

  // STEP 2: Resolve tier multipliers for both axes independently
  fatMult = FatMultiplier(fatPercent, FAT_TIERS)
  snfMult = SnfMultiplier(snfPercent, SNF_TIERS)

  // STEP 3: Apply Rule 3's exact structure using Decimal arithmetic
  payout = Decimal.multiply(volumeLiters, PRICING_BASE_RATE_PER_LITER)
             .multiply(fatMult)
             .multiply(snfMult)

  // STEP 4: Return — payout must be monotonically non-decreasing in fatMult/snfMult for fixed volume (property test target, per knowledge_base.md §6c)
  RETURN payout

END FUNCTION
```

**Time Complexity:** O(T) where T is the number of configured tiers per axis (typically small, e.g. 3 tiers) — effectively O(1) in practice; a binary search over pre-sorted tiers would reduce this to O(log T) if the tier count grows significantly.

**Key Boundary Conditions:**

| Condition                                                   | Handling                                                                                                                                                                                     |
| ----------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Fat%/SNF% value falls exactly on a tier's minimum threshold | Resolves to that tier (the `>=` comparison in Step 2/loop), per REQ-FUNC-PRICE.5 — e.g. Fat% = 3.5 exactly resolves to the tier whose `min_threshold = 3.5`, not the tier below it.          |
| Fat%/SNF% value falls below the lowest configured tier      | Rejected with an exception — tier coverage must have no gaps, per REQ-FUNC-PRICE.5; if this occurs in practice it indicates a tier-configuration error, not a valid business state.          |
| `volume_liters` zero or negative                            | Rejected in Step 1 before any tier lookup occurs.                                                                                                                                            |
| Base rate / tier values are placeholders                    | Explicitly flagged in the CONFIGURATION block comments; this algorithm's logic must not change when real DAPH values replace the placeholders — only the environment-variable values change. |

**Implementation notes (ADR-0007):** NF is rounded HALF_UP to 4 decimals, SNF% to 2 decimals, and the payout is rounded once, at the end, to 2 decimals (the column scales of B.4). The SNF tier lookup uses the rounded 2-decimal SNF%, so a stored record reproduces its own payout. Inputs with more decimals than their column, or that overflow it, are rejected, not truncated; an SNF% above 999.99 is rejected. The CLR comes from the `ClrSource` seam, which currently returns the entered LR unchanged (TBD-01).

---

#### C.3 Disbursement Lifecycle — State Machine and Reversal Handling

**Purpose:** Governs the Disbursement lifecycle from initiation through Proof-of-Payment-gated confirmation, and implements the compensating-entry Reversal pattern for corrections, without ever editing or deleting a `CONFIRMED` record in place.

**Implements Business Rule:** BR-05 (Rule 5 — Disbursement confirmation lifecycle) and BR-07 (Rule 7 — Disbursement correction/reversal), per §2.8. Enforces Invariant 5 (Ledger effect applies on exactly one transition), Invariant 7 (Reversal is the exact additive inverse), and Invariant 8 (`CONFIRMED` core fields never mutated in place).

**Mathematical Foundation:**

> The state machine is: `INITIATED → PROOF_UPLOADED → CONFIRMED`, with `CONFIRMED` additionally transitionable to `DISPUTED`/`FLAGGED`, from which a **Reversal Disbursement** may be created — a new, separate Disbursement-like record referencing the original by ID, whose effect is the additive inverse of the original amount (Invariant 7). The original `CONFIRMED` record is never edited or deleted (Invariant 8); it is only ever linked to its Reversal.
>
> **⚠️ Open item (Rule 7):** Whether Reversal creation requires approval from a second, distinct approver identity above the initiating Collection Center Admin is **unresolved** in knowledge_base.md. The pseudo-code below implements the **currently-adopted interpretation: a self-approved Reversal**, where the same Admin who flagged the Disbursement may also create its Reversal. This is explicitly marked as pending confirmation, not a finished design decision — see REQ-FUNC-DISB.8 and Appendix G.

**Pseudo-Code:**

```
FUNCTION CreateDisbursement(farmerId, method, amount, date, frequencyContext, initiatingStaffId) -> Disbursement:

  // STEP 1: Validate method eligibility, per REQ-FUNC-DISB.2
  IF method == 'BANK' AND Farmer.bankDetailsOnFile(farmerId) == FALSE THEN
    RETURN Exception('Farmer is not eligible for Bank Disbursement')
  END IF

  // STEP 2: Validate the amount will not drive the Ledger balance negative, per Invariant 4
  currentBalance = LedgerModule.getBalance(farmerId)
  IF amount > currentBalance THEN
    RETURN Exception('Disbursement amount exceeds available Ledger balance')
  END IF

  // STEP 3: Create the Disbursement record in INITIATED status — no Ledger mutation occurs here
  disbursement = Disbursement.create(
    farmerId=farmerId, method=method, amount=amount, date=date,
    frequencyContext=frequencyContext, initiatingStaffId=initiatingStaffId,
    status='INITIATED'
  )

  RETURN disbursement

END FUNCTION


FUNCTION UploadProofOfPayment(disbursementId, proofFile) -> Disbursement:

  disbursement = Disbursement.find(disbursementId)

  // STEP 1: Validate current state and mandatory proof, per REQ-FUNC-DISB.3–4
  IF disbursement.status != 'INITIATED' THEN
    RETURN Exception('Disbursement is not in a state that accepts Proof of Payment')
  END IF
  IF proofFile IS NULL THEN
    RETURN Exception('A valid Proof of Payment file (PDF or image) is required')
  END IF

  // STEP 2: Transition INITIATED -> PROOF_UPLOADED
  disbursement.proofOfPaymentFileRef = Storage.save(proofFile)
  disbursement.status = 'PROOF_UPLOADED'
  disbursement.save()

  // STEP 3: Immediately transition PROOF_UPLOADED -> CONFIRMED (per Rule 5 — upload IS the confirmation trigger)
  disbursement.status = 'CONFIRMED'
  disbursement.save()

  // STEP 4: Apply the Ledger-reducing effect — the ONLY point at which this Disbursement affects the balance (Invariant 5)
  // Delegates to the single Ledger-mutation module, per REQ-FUNC-LEDGER.5 — never inline arithmetic here.
  // Implementation note: the Ledger module receives the Disbursement's positive amount and stores the entry negated.
  LedgerModule.applyMutation(
    farmerId=disbursement.farmerId,
    eventType='DISBURSEMENT_DECREASE',
    amount=Decimal.negate(disbursement.amount),
    sourceDisbursementId=disbursement.disbursementId
  )

  RETURN disbursement

END FUNCTION


FUNCTION FlagDisbursement(disbursementId, reason) -> Disbursement:

  disbursement = Disbursement.find(disbursementId)

  // STEP 1: Only a CONFIRMED Disbursement may be flagged, per Rule 7 item 1
  // A Reversal row (reversalOfDisbursementId set) is never flagged: it is itself the correction.
  IF disbursement.status != 'CONFIRMED' OR disbursement.reversalOfDisbursementId IS NOT NULL THEN
    RETURN Exception('Only a CONFIRMED Disbursement may be flagged for reversal')
  END IF

  // STEP 2: Mark DISPUTED/FLAGGED WITHOUT mutating core fields (Invariant 8)
  disbursement.status = 'DISPUTED'  // or 'FLAGGED' per configured terminology
  disbursement.disputeReason = reason
  disbursement.save()
  // NOTE: farmerId, amount, method, and disbursementDate are untouched — Invariant 8

  RETURN disbursement

END FUNCTION


FUNCTION CreateReversal(originalDisbursementId, justificationFile, approvingStaffId) -> Disbursement:

  original = Disbursement.find(originalDisbursementId)

  // STEP 1: Original must be DISPUTED/FLAGGED before a Reversal can be created, per Rule 7 item 2
  IF original.status NOT IN ('DISPUTED', 'FLAGGED') THEN
    RETURN Exception('Disbursement must be flagged before a Reversal can be created')
  END IF
  IF justificationFile IS NULL THEN
    RETURN Exception('A Proof of Payment / justification file is required for a Reversal')
  END IF
  // At most one Reversal per original (Invariant 7); the unique idx_disbursement_reversal (B.6) is the backstop.
  IF Disbursement.existsReversalOf(original.disbursementId) THEN
    RETURN Exception('Disbursement has already been reversed')
  END IF

  // STEP 2: [OPEN ITEM — Rule 7 TBD] Currently-adopted interpretation: self-approved Reversal.
  // approvingStaffId is NOT required to differ from original.initiatingStaffId in this version.
  // If a future revision requires a distinct second approver, this step must be extended with
  // an approver-identity check before proceeding — see REQ-FUNC-DISB.8 and Appendix G.

  // STEP 3: Create the Reversal Disbursement — a NEW record referencing the original (never editing it)
  reversal = Disbursement.create(
    farmerId=original.farmerId,
    method=original.method,
    amount=original.amount,               // exact additive inverse per Invariant 7
    date=CurrentDate(),
    frequencyContext=original.frequencyContext,
    initiatingStaffId=approvingStaffId,
    reversalOfDisbursementId=original.disbursementId,
    reversalJustificationFileRef=Storage.save(justificationFile),
    status='CONFIRMED'                    // Reversal takes effect immediately upon its own justification, per Rule 7
  )

  // STEP 4: Apply the Ledger-increasing effect — additive inverse of the original amount (Invariant 7)
  LedgerModule.applyMutation(
    farmerId=reversal.farmerId,
    eventType='REVERSAL_INCREASE',        // the third authorized Ledger event (Invariant 2, B.5)
    amount=original.amount,               // positive — reverses the original's negative effect exactly
    sourceDisbursementId=reversal.disbursementId
  )

  // STEP 5: The original CONFIRMED record is permanently retained, now linked via reversal.reversalOfDisbursementId (Rule 7 item 4)
  RETURN reversal

END FUNCTION


FUNCTION CreateCorrectingDisbursement(farmerId, method, amount, date, frequencyContext, initiatingStaffId) -> Disbursement:

  // Per Rule 7 item 3: a corrected payout is ALWAYS a brand-new Disbursement via the normal lifecycle —
  // never a resurrection or reopening of the original or its Reversal.
  RETURN CreateDisbursement(farmerId, method, amount, date, frequencyContext, initiatingStaffId)

END FUNCTION
```

**Time Complexity:** O(1) per state transition — each function performs a constant number of lookups and a single record creation or update; no iteration over the Disbursement history is required for any individual transition.

**Key Boundary Conditions:**

| Condition                                                                       | Handling                                                                                                                                                                                                                                     |
| ------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Proof of Payment missing for either `BANK` or `CASH` method                     | Rejected in `UploadProofOfPayment` Step 1 — no exception path exists for either method, per REQ-FUNC-DISB.3.                                                                                                                                 |
| Attempt to re-flag or re-reverse a Disbursement not in the required prior state | Rejected with a descriptive exception in `FlagDisbursement` Step 1 / `CreateReversal` Step 1.                                                                                                                                                |
| Reversal approval identity                                                      | **Currently self-approved** — `approvingStaffId` is not validated against `original.initiatingStaffId`. Explicitly marked `[OPEN ITEM — Rule 7 TBD]` in Step 2 of `CreateReversal`, pending the project owner's confirmation per Appendix G. |
| Ledger balance during `INITIATED`/`PROOF_UPLOADED`                              | Provably unchanged — `LedgerModule.applyMutation` is invoked only once, inside `UploadProofOfPayment`'s Step 4, after the state has already reached `CONFIRMED` (Invariant 5).                                                               |
| Corrected payout after a Reversal                                               | Always routed through `CreateCorrectingDisbursement`, which delegates to the standard `CreateDisbursement` — never a resurrection of the original or the Reversal record (Rule 7, item 3).                                                   |
| Second Reversal of the same original                                            | Rejected in `CreateReversal` Step 1 with `Disbursement has already been reversed` (409); the unique `idx_disbursement_reversal` (B.6) is the database backstop for a concurrent attempt. |
| Flagging a Reversal row                                                         | Rejected in `FlagDisbursement` Step 1: a Reversal row is never flagged, so a Reversal cannot itself be reversed. |

---

### Appendix D: Analysis Models (UML)

> Diagrams below are rendered in Mermaid syntax (in place of exported modeling-tool images) per this iteration's request. Each diagram enforces **Screaming Architecture**: layers and entities are named for the business domain (Pricing Engine, Ledger Service, Notification Service, etc.), never for the specific database, framework, or web server implementing them.

---

#### D.1 System Architecture Diagram

```mermaid
flowchart TB
    subgraph ClientTier["Client Tier"]
        StaffPWA["Collection Center Staff/Admin PWA<br/>(offline-first, local queue)"]
        FarmerPortalUI["Farmer Portal<br/>(smartphone-only)"]
        AggregatorUI["Aggregator Management Dashboard"]
        FeaturePhone["Feature Phone<br/>(SMS only, no client)"]
    end

    subgraph AppTier["Application Tier — Business Services"]
        AuthService["Authentication & RBAC Service"]
        FarmerCCService["Farmer & Collection Center Management Service"]
        IntakeService["Milk Intake Service<br/>(consent gate, order of steps)"]
        PricingEngine["Pricing Engine<br/>(NF / SNF / Payout — Rules 1-3, pure)"]
        LedgerService["Ledger Service<br/>(single mutation module)"]
        DisbursementService["Disbursement Lifecycle Service"]
        InquiryService["Inquiry Management Service"]
        NotificationService["Notification Service<br/>(async, non-blocking)"]
        DataSubjectService["Data Subject Request Service<br/>(21-day window, export, erasure)"]
    end

    subgraph DataTier["Data Tier — Persistence"]
        Datastore["Relational Datastore<br/>(Farmer PII and bank columns AES-256-GCM encrypted by the application;<br/>storage and backup encryption below the application: unverified, ADR-0015 D26)"]
    end

    subgraph ExternalTier["External Notification Gateway"]
        SMSGateway["Third-Party SMS Gateway"]
    end

    StaffPWA -- "HTTPS / JSON + JWT" --> AuthService
    StaffPWA -- "HTTPS / JSON + JWT" --> FarmerCCService
    StaffPWA -- "HTTPS / JSON + JWT" --> IntakeService
    StaffPWA -- "HTTPS / JSON + JWT" --> DisbursementService
    StaffPWA -- "HTTPS / JSON + JWT" --> InquiryService
    StaffPWA -- "HTTPS / JSON + JWT (logs and fulfils on the Farmer's behalf)" --> DataSubjectService

    FarmerPortalUI -- "HTTPS / JSON + JWT" --> AuthService
    FarmerPortalUI -- "HTTPS / JSON + JWT" --> InquiryService
    FarmerPortalUI -- "HTTPS / JSON + JWT (read-only, own data)" --> LedgerService

    AggregatorUI -- "HTTPS / JSON + JWT (read-only, aggregate)" --> AuthService

    IntakeService -- "prices the Intake" --> PricingEngine
    IntakeService -- "consent gate" --> FarmerCCService
    IntakeService -- "increases balance (lock, then apply)" --> LedgerService
    DisbursementService -- "decreases balance on CONFIRMED" --> LedgerService
    IntakeService -- "emits Milk-Intake-Recorded event (async consumer, Epic 7)" --> NotificationService
    InquiryService -- "emits Inquiry-Reply event" --> NotificationService

    NotificationService -- "async, non-blocking dispatch" --> SMSGateway
    SMSGateway -- "SMS Receipt / Inquiry reply" --> FeaturePhone
    SMSGateway -- "SMS Receipt / Inquiry reply" --> FarmerPortalUI

    AuthService --> Datastore
    FarmerCCService --> Datastore
    IntakeService --> Datastore
    LedgerService --> Datastore
    DisbursementService --> Datastore
    InquiryService --> Datastore
    DataSubjectService --> Datastore
```

_Architectural note: This diagram deliberately omits framework/DB-specific labels (e.g. "Spring Boot Controller," "MySQL"). See §2.4 (Operating Environment) for the concrete technology mapping of each business-oriented layer above._

---

#### D.2 Use Case Diagram

```mermaid
graph LR
    Farmer((Farmer))
    CCStaffAdmin((Collection Center<br/>Staff/Admin))
    AggregatorMgmt((Aggregator<br/>Management))

    UC01[UC-01: Authenticate]
    UC02[UC-02: Register Farmer]
    UC03[UC-03: Record Milk Intake]
    UC04[UC-04: Receive SMS Receipt]
    UC05[UC-05: Initiate Disbursement]
    UC06[UC-06: Upload Proof of Payment]
    UC07[UC-07: Flag / Reverse Disbursement]
    UC08[UC-08: Submit Inquiry]
    UC09[UC-09: Reply to Inquiry]
    UC10[UC-10: View Farmer Portal Dashboard]
    UC11[UC-11: View Aggregate Dashboard]
    UC12[UC-12: Request Data Subject Access/Erasure]

    Farmer --> UC01
    Farmer --> UC04
    Farmer --> UC08
    Farmer --> UC10
    Farmer --> UC12

    CCStaffAdmin --> UC01
    CCStaffAdmin --> UC02
    CCStaffAdmin --> UC03
    CCStaffAdmin --> UC05
    CCStaffAdmin --> UC06
    CCStaffAdmin --> UC07
    CCStaffAdmin --> UC09

    AggregatorMgmt --> UC01
    AggregatorMgmt --> UC11

    UC03 -.->|"<<include>>"| UC04
    UC06 -.->|"<<include>>"| UC05
    UC07 -.->|"<<extend>>"| UC06
    UC09 -.->|"<<include>>"| UC04
```

| Use Case ID | Use Case Name                       | Primary Actor                                                | Description                                                                                   |
| ----------- | ----------------------------------- | ------------------------------------------------------------ | --------------------------------------------------------------------------------------------- |
| UC-01       | Authenticate                        | Farmer, Collection Center Staff/Admin, Aggregator Management | Log in and receive a role-scoped JWT, per Component 1.                                        |
| UC-02       | Register Farmer                     | Collection Center Staff/Admin                                | Register a Farmer, capturing consent, phone type, and optional bank details, per Component 2. |
| UC-03       | Record Milk Intake                  | Collection Center Staff/Admin                                | Record volume/LR/Fat%, triggering NF/SNF/payout computation, per Component 3.                 |
| UC-04       | Receive SMS Receipt                 | Farmer (system-triggered)                                    | Instantaneous itemized SMS Receipt upon Intake or Inquiry reply, per Component 5.             |
| UC-05       | Initiate Disbursement               | Collection Center Staff/Admin                                | Create a Disbursement in `INITIATED` status, per Component 6.                                 |
| UC-06       | Upload Proof of Payment             | Collection Center Staff/Admin                                | Mandatory upload transitioning Disbursement to `CONFIRMED`, per Component 6.                  |
| UC-07       | Flag / Reverse Disbursement         | Collection Center Staff/Admin                                | Mark `DISPUTED`/`FLAGGED` and create a compensating Reversal, per Component 6.                |
| UC-08       | Submit Inquiry                      | Farmer                                                       | Submit an Inquiry, scoped to their own Collection Center, per Component 7.                    |
| UC-09       | Reply to Inquiry                    | Collection Center Staff/Admin                                | Reply to an Inquiry scoped to their own Collection Center, per Components 5 and 7.            |
| UC-10       | View Farmer Portal Dashboard        | Farmer (smartphone-enabled)                                  | View own-data-only trend analytics, per Component 7.                                          |
| UC-11       | View Aggregate Dashboard            | Aggregator Management                                        | Read-only, macro-level analytics, per Component 1.                                            |
| UC-12       | Request Data Subject Access/Erasure | Farmer                                                       | PDPA access/erasure request within the 21-day window, per Component 8. `[ASSUMPTION — ADR-0015 D4:]` today a Collection Center Staff or Admin logs it on the Farmer's behalf; the Farmer has no route of their own. |

---

#### D.3 Entity-Relationship Diagram (ERD)

```mermaid
erDiagram
    FARMER ||--o{ MILK_INTAKE_RECORD : delivers
    FARMER ||--o{ DISBURSEMENT : receives
    FARMER ||--o{ LEDGER_ENTRY : owns
    FARMER ||--o{ INQUIRY : submits
    FARMER ||--o| FARMER_PORTAL_SESSION : "logs into (if smartphone-enabled)"
    FARMER ||--o{ DATA_SUBJECT_REQUEST : "is the subject of"

    COLLECTION_CENTER ||--o{ COLLECTION_CENTER_STAFF : employs
    COLLECTION_CENTER ||--o{ MILK_INTAKE_RECORD : records
    COLLECTION_CENTER ||--o{ INTAKE_IDEMPOTENCY_KEY : "scopes (ADR-0019)"
    MILK_INTAKE_RECORD ||--o| INTAKE_IDEMPOTENCY_KEY : "is created under (REQ-NF-RELY-5.2)"
    COLLECTION_CENTER ||--o{ INQUIRY : "scopes visibility of (Invariant 6)"

    COLLECTION_CENTER_STAFF ||--o{ DISBURSEMENT : initiates
    COLLECTION_CENTER_STAFF ||--o{ DATA_SUBJECT_REQUEST : "logs (logged_by_staff_id)"
    COLLECTION_CENTER_STAFF |o--o{ DATA_SUBJECT_REQUEST : "resolves (resolved_by_staff_id, once fulfilled)"

    MILK_INTAKE_RECORD ||--|| SMS_RECEIPT : "triggers exactly one (Invariant 3)"
    MILK_INTAKE_RECORD ||--o{ LEDGER_ENTRY : "increases balance via"

    DISBURSEMENT ||--o{ LEDGER_ENTRY : "decreases balance via (on CONFIRMED); a Reversal row increases it"
    DISBURSEMENT ||--o| DISBURSEMENT : "reversed by (self-referencing, at most one)"

    FARMER {
        string farmer_id PK
        string mobile_number "encrypted (AES-256-GCM, v1:), PII_ENCRYPTION_KEY"
        string mobile_number_hash "HMAC-SHA256 blind index, UNIQUE"
        string phone_type
        boolean consent_signature_captured "plaintext (ADR-0015 D2)"
        decimal ledger_balance
        string contact_details "encrypted (AES-256-GCM, v1:), NULL"
        string bank_name "encrypted (AES-256-GCM, v1:), NULL"
        string bank_account_number "encrypted (AES-256-GCM, v1:), BANK_ACCOUNT_ENCRYPTION_KEY, NULL"
        string bank_account_holder_name "encrypted (AES-256-GCM, v1:), NULL"
        datetime erased_at "NULL until an erasure is fulfilled"
    }

    COLLECTION_CENTER {
        string collection_center_id PK
        string name
        string region
        string disbursement_frequency "ENUM WEEKLY, MONTHLY; default MONTHLY"
    }

    COLLECTION_CENTER_STAFF {
        string staff_id PK
        string collection_center_id FK
        string role
    }

    MILK_INTAKE_RECORD {
        string intake_id PK
        string farmer_id FK
        string collection_center_id FK
        decimal volume_liters
        decimal lr_clr
        decimal fat_percent
        decimal snf_percent
        decimal nf_value
        decimal payout_amount
    }

    LEDGER_ENTRY {
        string ledger_entry_id PK
        string farmer_id FK
        string event_type "INTAKE_INCREASE, DISBURSEMENT_DECREASE, REVERSAL_INCREASE"
        decimal amount
        string source_intake_id FK
        string source_disbursement_id FK
        decimal resulting_balance
    }

    DISBURSEMENT {
        string disbursement_id PK
        string farmer_id FK
        string initiating_staff_id FK
        string method "ENUM BANK, CASH"
        decimal amount
        date disbursement_date
        string frequency_context "ENUM WEEKLY, MONTHLY"
        string status "ENUM INITIATED, PROOF_UPLOADED, CONFIRMED, DISPUTED, FLAGGED"
        string proof_of_payment_file_ref
        string dispute_reason
        string reversal_of_disbursement_id FK
        string reversal_justification_file_ref
    }

    SMS_RECEIPT {
        string sms_receipt_id PK
        string intake_id FK
        string farmer_mobile_number "encrypted (AES-256-GCM, v1:), PII_ENCRYPTION_KEY"
    }

    DATA_SUBJECT_REQUEST {
        string request_id PK
        string farmer_id FK
        string request_type "ENUM ACCESS, ERASURE"
        string status "ENUM OPEN, FULFILLED"
        datetime received_at "server UTC clock"
        datetime due_at "received_at plus 21 days"
        datetime resolved_at "NULL until fulfilled"
        string logged_by_staff_id FK
        string resolved_by_staff_id FK "NULL until fulfilled"
    }

    INTAKE_IDEMPOTENCY_KEY {
        string collection_center_id PK, FK
        string idempotency_key PK "UUID, lower case"
        string request_hash "SHA-256 hex, no personal data"
        string intake_id FK "UNIQUE, NULL only inside the claiming transaction"
    }

    FARMER_PORTAL_SESSION {
        string session_id PK
        string farmer_id FK
        string session_token
    }

    INQUIRY {
        string inquiry_id PK
        string farmer_id FK
        string collection_center_id FK
        string status
        string reply_text
    }
```

_Consistency note: This ERD mirrors Appendix B, including the `LEDGER_ENTRY` table's mutually exclusive FK to either `MILK_INTAKE_RECORD` (`INTAKE_INCREASE`) or `DISBURSEMENT`. A `DISBURSEMENT_DECREASE` entry points at the Disbursement that was confirmed and is written once, when it moves to `CONFIRMED`, with a negative amount. A `REVERSAL_INCREASE` entry points at the Reversal row (a new `CONFIRMED` Disbursement whose `reversal_of_disbursement_id` names the original) and is written once, with a positive amount equal to the original's. The original is never changed by the Reversal. Together with the unique index on `reversal_of_disbursement_id`, this enforces Invariants 2, 4, 5, 7 and 8 at the modeled-relationship level._

---

#### D.4 Class Diagram

```mermaid
classDiagram
    class IntakeService {
        +record(scope, request) IntakeResponse
        -requireOwnCenter(scope, collectionCenterId) void
        -requireFarmerId(farmerId) void
    }

    class PricingEngine {
        +computeNF(lr, fatPercent) Decimal
        +computeSNF(lr, fatPercent) Decimal
        +computePayout(volume, fatPercent, snfPercent) Decimal
        +price(volume, lr, fatPercent) PricedIntake
        +fatMultiplier(fatPercent) Decimal
        +snfMultiplier(snfPercent) Decimal
    }

    class LedgerService {
        +lockLedger(scope, farmerId) LockedLedger
        +applyIntakeIncrease(ledger, intakeId, amount) LedgerEntryResult
        +applyDisbursementDecrease(ledger, disbursementId, amount) LedgerEntryResult
        +applyReversalIncrease(ledger, reversalDisbursementId, amount) LedgerEntryResult
        +wouldGoNegative(scope, farmerId, amount) Boolean
    }

    class DisbursementLifecycleService {
        +createDisbursement(scope, staffId, request) DisbursementResponse
        +uploadProofOfPayment(scope, disbursementId, upload) DisbursementResponse
        +flagDisbursement(scope, disbursementId, request) DisbursementResponse
        +createReversal(scope, approvingStaffId, originalId, reason, justification) ReversalResponse
        +createCorrectingDisbursement(scope, staffId, request) DisbursementResponse
        +history(scope, disbursementId, page, limit) Page
    }

    class ProofFileValidator {
        +validate(upload) ValidatedProof
    }

    class ProofStorage {
        <<interface>>
        +save(type, content) String
        +read(reference) bytes
        +deleteQuietly(reference) void
    }

    class NotificationService {
        +DispatchSMSReceipt(intakeId) void
        +DispatchInquiryReply(inquiryId) void
    }

    class FarmerCollectionCenterService {
        +RegisterFarmer(mobileNumber, phoneType) Farmer
        +CaptureConsent(farmerId, timestamp) void
        +AddBankDetails(farmerId, bankName, accountNumber, holderName) void
        +RegisterCollectionCenter(name, region) CollectionCenter
        +SetDisbursementFrequency(collectionCenterId, frequency) CollectionCenter
    }

    class InquiryManagementService {
        +SubmitInquiry(farmerId, text) Inquiry
        +ReplyToInquiry(inquiryId, replyText, staffId) Inquiry
        -ValidateCollectionCenterScope(staffId, inquiryId) Boolean
    }

    class AuthenticationRBACService {
        +AuthenticateStaff(credentials) JWT
        +AuthenticateFarmerPortal(credentials) JWT
        +ValidateToken(token) Claims
        -EnforceCollectionCenterScope(claims, resourceId) Boolean
    }

    DisbursementLifecycleService --> LedgerService : lockLedger, wouldGoNegative, applyDisbursementDecrease on CONFIRMED, applyReversalIncrease on Reversal
    DisbursementLifecycleService --> ProofFileValidator : validate
    DisbursementLifecycleService --> ProofStorage : save, deleteQuietly
    DisbursementLifecycleService --> FarmerCollectionCenterService : cadence, bank eligibility
    IntakeService --> PricingEngine : price
    IntakeService --> FarmerCollectionCenterService : consent gate
    IntakeService --> LedgerService : lockLedger, applyIntakeIncrease
    IntakeService ..> NotificationService : MilkIntakeRecordedEvent (async, Epic 7)
    InquiryManagementService --> NotificationService : triggers reply SMS
    InquiryManagementService --> AuthenticationRBACService : scope check
    DisbursementLifecycleService --> AuthenticationRBACService : scope check
    FarmerCollectionCenterService --> AuthenticationRBACService : scope check
```

_Architectural note: All classes above are business-service classes reflecting the layered separation mandated in REQ-NF-RELY-5.4 (isolated, unit-testable service modules) — no HTTP-controller or ORM-repository classes are shown here, consistent with Screaming Architecture and the "isolated delivery mechanism" constraint noted at the top of Appendix B. In the code, `DisbursementLifecycleService` is the class `DisbursementService`; the Collection Center cadence (read for a Disbursement, set by the Admin) lives in `CollectionCenterService`, drawn here under the business name `FarmerCollectionCenterService` together with Collection Center registration and the cadence setter. `FarmerCollectionCenterService` also stands for `FarmerCCService` (bank eligibility). Method names follow the code's spelling for the Disbursement and Ledger services._

---

#### D.5 Disbursement Lifecycle State Diagram

```mermaid
stateDiagram-v2
    [*] --> INITIATED : createDisbursement()<br/>(Rule 5)<br/>Ledger untouched

    INITIATED --> PROOF_UPLOADED : Proof of Payment accepted<br/>(inside the confirmation transaction)

    PROOF_UPLOADED --> CONFIRMED : same transaction:<br/>Ledger decrease (Invariant 5)

    CONFIRMED --> DISPUTED : flagDisbursement(reason)<br/>(Rule 7, item 1)<br/>Core fields unchanged (Invariant 8)

    note right of PROOF_UPLOADED
        INITIATED to PROOF_UPLOADED to CONFIRMED
        happens inside ONE database transaction:
        PROOF_UPLOADED is entered and left there,
        and is never visible to another reader.
    end note

    note right of DISPUTED
        The ORIGINAL stays DISPUTED permanently
        (there is no REVERSED status). FLAGGED is a
        reserved synonym, never written (TBD-30).
        createReversal() adds a NEW CONFIRMED row
        (reversal_of_disbursement_id = the original)
        and a REVERSAL_INCREASE Ledger entry equal to
        the original amount (Invariant 7). One Reversal
        per original; a Reversal row can be neither
        flagged nor reversed.
    end note

    note right of CONFIRMED
        ⚠️ TBD-03: Whether Reversal creation
        requires a second, distinct approver
        identity above the initiating Admin
        is unresolved (Rule 7). Currently
        self-approved. See Appendix G.
    end note

    note left of INITIATED
        A corrected payout (Rule 7, item 3) is always a
        brand-new Disbursement entering here via
        createDisbursement(): never a resurrection of the
        original or its Reversal.
    end note
```

_Consistency note: Every state drawn above is a value of the Appendix B.6 `status` ENUM (`INITIATED`, `PROOF_UPLOADED`, `CONFIRMED`, `DISPUTED`; `FLAGGED` is the reserved synonym), matching Appendix C.3 and knowledge_base.md Rules 5 and 7. There is no `REVERSED` status and no pseudo-state: the Reversal is a separate row in status `CONFIRMED`, linked to the original by `reversal_of_disbursement_id`._

---

#### D.6 Data Subject Request State Diagram

`[ASSUMPTION — ADR-0015 D5, D15, D18; TBD-37.]`

```mermaid
stateDiagram-v2
    [*] --> OPEN : logRequest(farmerId, requestType)<br/>(REQ-FUNC-PDPA.3)<br/>received_at = server UTC clock<br/>due_at = received_at + 21 days

    OPEN --> FULFILLED : fulfilRequest()<br/>(Collection Center Admin)<br/>ONE transaction with the work

    note right of OPEN
        "Overdue" is NOT a state: it is derived
        (status OPEN and now strictly after due_at)
        and never stored. At most one OPEN request
        per Farmer per request_type (a second is 409).
    end note

    note right of FULFILLED
        ACCESS: a repeat fulfil re-reads the export
        and changes nothing. ERASURE: a repeat fulfil
        is refused (409). Erasure pseudonymises the
        Farmer and keeps the Ledger (TBD-33).
    end note
```

_Consistency note: The two states are the values of the Appendix B.11 `status` ENUM (`OPEN`, `FULFILLED`). There is no transition out of `FULFILLED` and no cancel state._

---

### Appendix E: User Interface Wireframes

> Wireframe images have not yet been produced for this iteration. The subsections below name and describe each primary application view implied by the Use Cases across all three user tiers, so that wireframes can be produced (e.g. via Figma or Balsamiq) and inserted against a clear, traceable list. Each view cites the §3 component(s) and requirement ID range it supports.

---

#### E.1 Collection Center Staff/Admin Authentication View

_Route: `/login` | Primary Users: Collection Center Staff/Admin_

> **[Insert wireframe image here]**

_[Wireframe image placeholder — replace with exported image from Figma / Balsamiq]_

**Supports:** Component 1 (Authentication & RBAC) — REQ-FUNC-AUTH.1, REQ-FUNC-AUTH.5

**Key Elements to Illustrate:**

- Login credential input fields (username/mobile number and password) with labels
- Sign In action and inline error message display area for invalid/expired credentials
- No Collection-Center-selection element required — the authenticated Admin's affiliated Collection Center is derived server-side from their account, per REQ-FUNC-AUTH.1

---

#### E.2 Milk Intake Entry View

_Route: `/intake/new` | Primary Users: Collection Center Staff/Admin_

> **[Insert wireframe image here]**

_[Wireframe image placeholder]_

**Supports:** Component 3 (Milk Intake & Pricing Engine) — REQ-FUNC-PRICE.1 through REQ-FUNC-PRICE.8

**Key Elements to Illustrate:**

- Farmer ID lookup/selection field, scoped to the Admin's own Collection Center
- Volume (liters), Lactometer Reading (LR/CLR), and Fat% input fields with inline validation error display
- Confirmation of computed NF, SNF, and payout amount shown to the Admin after submission
- Offline-queue indicator, reflecting the PWA's offline-first behavior per §5.5

---

#### E.3 Farmer & Collection Center Management View

_Route: `/farmers`, `/collection-centers` | Primary Users: Collection Center Staff/Admin_

> **[Insert wireframe image here]**

_[Wireframe image placeholder]_

**Supports:** Component 2 (Farmer & Collection Center Management) — REQ-FUNC-FARMCC.1 through REQ-FUNC-FARMCC.8

**Key Elements to Illustrate:**

- Searchable and sortable Farmer data table with pagination
- "Register New Farmer" form capturing mobile number, phone type, and a consent-capture confirmation step (physical signature logged/timestamped), per REQ-FUNC-FARMCC.2
- Optional bank account details entry section (bank name, account number, holder name), shown conditionally
- Collection Center registration form (name, region) and a read-only list of affiliated Collection Center Staff/Admin accounts

---

#### E.4 Disbursement Management View

_Route: `/disbursements` | Primary Users: Collection Center Staff/Admin_

> **[Insert wireframe image here]**

_[Wireframe image placeholder]_

**Supports:** Component 6 (Disbursement Lifecycle) — REQ-FUNC-DISB.1 through REQ-FUNC-DISB.11; Component 4 (Ledger Management) for balance display

**Key Elements to Illustrate:**

- Disbursement initiation form: Farmer selection, method toggle (`BANK`/`CASH`, with `BANK` disabled if no bank details on file), amount, date, and frequency context
- Status-tagged Disbursement list (`INITIATED`, `PROOF_UPLOADED`, `CONFIRMED`, `DISPUTED`/`FLAGGED`), per REQ-FUNC-DISB.4
- Mandatory Proof of Payment upload control (file/photo picker), with no bypass option for either method, per REQ-FUNC-DISB.3
- "Flag/Dispute" action with a reason-entry field, and a "Create Reversal" action requiring its own justification upload, per REQ-FUNC-DISB.6–8
- Linked audit view showing an original Disbursement alongside its Reversal and any correcting Disbursement, per REQ-FUNC-DISB.10

---

#### E.5 Inquiry Inbox View

_Route: `/inquiries` | Primary Users: Collection Center Staff/Admin_

> **[Insert wireframe image here]**

_[Wireframe image placeholder]_

**Supports:** Component 7 (Farmer Portal & Inquiry Management) — REQ-FUNC-PORTAL.7 through REQ-FUNC-PORTAL.10; Component 5 (SMS Receipt & Notification Service) — REQ-FUNC-SMS.4

**Key Elements to Illustrate:**

- Inquiry list scoped strictly to the Admin's own affiliated Collection Center — no cross-center Inquiries visible, per REQ-FUNC-PORTAL.7
- Reply text-entry form per Inquiry, with confirmation that the reply will be dispatched via SMS regardless of the Farmer's phone type
- Inquiry status indicator (e.g. open/replied)

---

#### E.6 Farmer Portal Authentication View

_Route: `/portal/login` | Primary Users: Farmer (smartphone-enabled)_

> **[Insert wireframe image here]**

_[Wireframe image placeholder]_

**Supports:** Component 1 (Authentication & RBAC) — REQ-FUNC-AUTH.2

**Key Elements to Illustrate:**

- Login credential input fields for Farmer Portal Session access
- Messaging clarifying this login path is only available to smartphone-enabled Farmers, consistent with REQ-FUNC-AUTH.2

---

#### E.7 Farmer Portal Dashboard View

_Route: `/portal/dashboard` | Primary Users: Farmer (smartphone-enabled)_

> **[Insert wireframe image here]**

_[Wireframe image placeholder]_

**Supports:** Component 7 (Farmer Portal & Inquiry Management) — REQ-FUNC-PORTAL.4, REQ-FUNC-PORTAL.5

**Key Elements to Illustrate:**

- Volume trend chart (own Intake history only)
- Average Fat%/SNF% quality trend chart (own Intake history only)
- Monthly earnings trend chart (own Ledger/Disbursement history only)
- No aggregate, cross-Farmer, or Collection-Center-level comparison element, per REQ-FUNC-PORTAL.5's data-isolation requirement

---

#### E.8 Farmer Portal Receipt History View

_Route: `/portal/receipts` | Primary Users: Farmer (smartphone-enabled)_

> **[Insert wireframe image here]**

_[Wireframe image placeholder]_

**Supports:** Component 7 (Farmer Portal & Inquiry Management) — REQ-FUNC-PORTAL.2

**Key Elements to Illustrate:**

- Chronological list of the Farmer's own SMS Receipts (volume, Fat%/SNF%, accumulated Ledger balance, delivery timestamp per Intake)
- Read-only presentation — no edit or delete actions, consistent with the Farmer Portal's "self-service view, not data entry" purpose

---

#### E.9 Farmer Portal Profile View

_Route: `/portal/profile` | Primary Users: Farmer (smartphone-enabled)_

> **[Insert wireframe image here]**

_[Wireframe image placeholder]_

**Supports:** Component 7 (Farmer Portal & Inquiry Management) — REQ-FUNC-PORTAL.3

**Key Elements to Illustrate:**

- Read-only display of the Farmer's own profile/contact details
- No bank-account-detail editing here — bank details are managed by Collection Center Staff/Admin per REQ-FUNC-FARMCC.3, not self-serviced by the Farmer

---

#### E.10 Farmer Portal Inquiry Submission View

_Route: `/portal/inquiries` | Primary Users: Farmer (smartphone-enabled)_

> **[Insert wireframe image here]**

_[Wireframe image placeholder]_

**Supports:** Component 7 (Farmer Portal & Inquiry Management) — REQ-FUNC-PORTAL.6, REQ-FUNC-PORTAL.9

**Key Elements to Illustrate:**

- Inquiry submission form (text/category entry) — no Collection Center selection field, since this is auto-inherited server-side per REQ-FUNC-PORTAL.6
- List of previously submitted Inquiries with reply text/timestamp shown alongside the original, when available, per REQ-FUNC-PORTAL.9

---

#### E.11 Aggregator Management Dashboard View

_Route: `/aggregator/dashboard` | Primary Users: Aggregator Management_

> **[Insert wireframe image here]**

_[Wireframe image placeholder]_

**Supports:** Component 1 (Authentication & RBAC) — REQ-FUNC-AUTH.4

**Key Elements to Illustrate:**

- Macro-level, cross-Collection-Center analytics only (e.g. aggregate volume, aggregate payout totals)
- No individual Farmer, Intake, Ledger, or Disbursement record-level detail or write access, per REQ-FUNC-AUTH.4
- No Collection-Center-scoped CRUD affordances anywhere in this view

---

#### E.12 403 Forbidden View / 404 Not Found View

_Route: `/403`, `/404` | Primary Users: All Users_

> **[Insert wireframe image here]**

_[Wireframe image placeholder]_

**Supports:** Component 1 (Authentication & RBAC) — REQ-FUNC-AUTH.3, REQ-FUNC-AUTH.6; Component 7 — REQ-FUNC-PORTAL.10

**Key Elements to Illustrate:**

- Standard, non-disclosive forbidden/not-found messaging, rendered on RBAC rejection or invalid route lookup across all three user tiers

---

### Appendix F: Requirement Traceability Matrix

**Test Case ID Convention:**

- Black-Box (functional) tests: `TC-BB-<COMPONENT>-<NN>`
- White-Box (structural/unit) tests: `TC-WB-<COMPONENT>-<NN>`

> **Note on White-Box coverage:** Per knowledge_base.md §6a, the **Pricing Engine** (Component 3, Rules 1–3) and the **Disbursement Lifecycle** (Component 6, Rules 5, 7) are the two explicitly named highest-CRAP-risk areas. Every functional requirement in these two components receives both a `TC-BB-` and a `TC-WB-` test case below. All other components receive `TC-BB-` as the primary case, with `TC-WB-` added where the requirement enforces an invariant, a DRY/single-module constraint, or a state-machine rule warranting structural verification.

| Req. ID              | Requirement Name                                                    | Component   | Responsible Member     | Test Case ID(s)                      | Status      |
| -------------------- | ------------------------------------------------------------------- | ----------- | ---------------------- | ------------------------------------ | ----------- |
| `REQ-FUNC-AUTH.1`    | Collection Center Staff/Admin JWT authentication                    | Component 1 | Y.G.P.C. Thilakarathna | `TC-BB-AUTH-01`                      | In Progress |
| `REQ-FUNC-AUTH.2`    | Farmer Portal Session authentication (smartphone-only)              | Component 1 | Y.G.P.C. Thilakarathna | `TC-BB-AUTH-02`                      | In Progress |
| `REQ-FUNC-AUTH.3`    | RBAC — Collection Center Admin scope isolation                      | Component 1 | Y.G.P.C. Thilakarathna | `TC-BB-AUTH-03`, `TC-WB-AUTH-01`; `UnhappyPathIntegrationTest` | In Progress |
| `REQ-FUNC-AUTH.4`    | Aggregator Management read-only, macro-scope authentication         | Component 1 | Y.G.P.C. Thilakarathna | `TC-BB-AUTH-04`; aggregate reports (ADR-0016): `AggregateReportIntegrationTest`, `AggregatorRouteSweepIntegrationTest`, `AggregateAssemblerTest`, `AggregateQueryParserTest`, `AggregateStructureArchTest`, `ApiResponseTest` | In Progress |
| `REQ-FUNC-AUTH.5`    | JWT expiry/malformed-token rejection (401)                          | Component 1 | Y.G.P.C. Thilakarathna | `TC-BB-AUTH-05`; `UnhappyPathIntegrationTest`, `ApiEnvelopeContractIntegrationTest` | In Progress |
| `REQ-FUNC-AUTH.6`    | Role/action authorization rejection (403)                           | Component 1 | Y.G.P.C. Thilakarathna | `TC-BB-AUTH-06`; `ApiEnvelopeContractIntegrationTest` | In Progress |
| `REQ-FUNC-AUTH.7`    | No generic/undefined role exposure                                  | Component 1 | Y.G.P.C. Thilakarathna | `TC-WB-AUTH-02`                      | In Progress |
| `REQ-FUNC-FARMCC.1`  | Farmer registration — core attributes                               | Component 2 | Y.G.P.C. Thilakarathna | `TC-BB-FARMCC-01`                    | Done        |
| `REQ-FUNC-FARMCC.2`  | Non-digital consent capture, digitally logged                       | Component 2 | Y.G.P.C. Thilakarathna | `TC-BB-FARMCC-02`                    | In Progress |
| `REQ-FUNC-FARMCC.3`  | Optional bank account details / Bank-Disbursement eligibility       | Component 2 | Y.G.P.C. Thilakarathna | `TC-BB-FARMCC-03`                    | Done        |
| `REQ-FUNC-FARMCC.4`  | Phone-type update / Farmer Portal eligibility                       | Component 2 | Y.G.P.C. Thilakarathna | `TC-BB-FARMCC-04`                    | In Progress |
| `REQ-FUNC-FARMCC.5`  | Collection Center registration                                      | Component 2 | Y.G.P.C. Thilakarathna | `TC-BB-FARMCC-05`                    | Done        |
| `REQ-FUNC-FARMCC.6`  | Collection Center Staff/Admin account creation (single-affiliation) | Component 2 | Y.G.P.C. Thilakarathna | `TC-BB-FARMCC-06`                    | Done        |
| `REQ-FUNC-FARMCC.7`  | Mobile number required at registration                              | Component 2 | Y.G.P.C. Thilakarathna | `TC-BB-FARMCC-07`                    | Done        |
| `REQ-FUNC-FARMCC.8`  | No undocumented attribute introduction                              | Component 2 | Y.G.P.C. Thilakarathna | `TC-WB-FARMCC-01`                    | Done        |
| `REQ-FUNC-PRICE.1`   | NF computation (Rule 1)                                             | Component 3 | Y.G.P.C. Thilakarathna | `TC-BB-PRICE-01`, `TC-WB-PRICE-01`   | Done        |
| `REQ-FUNC-PRICE.2`   | SNF% computation (Rule 2b)                                          | Component 3 | Y.G.P.C. Thilakarathna | `TC-BB-PRICE-02`, `TC-WB-PRICE-02`   | In Progress |
| `REQ-FUNC-PRICE.3`   | Double-axis payout computation (Rule 3)                             | Component 3 | Y.G.P.C. Thilakarathna | `TC-BB-PRICE-03`, `TC-WB-PRICE-03`   | Done        |
| `REQ-FUNC-PRICE.4`   | Environment-configurable pricing values                             | Component 3 | Y.G.P.C. Thilakarathna | `TC-BB-PRICE-04`, `TC-WB-PRICE-04`   | Done        |
| `REQ-FUNC-PRICE.5`   | Tier-boundary partition (no gaps/overlaps)                          | Component 3 | Y.G.P.C. Thilakarathna | `TC-BB-PRICE-05`, `TC-WB-PRICE-05`   | Done        |
| `REQ-FUNC-PRICE.6`   | Milk Intake Record attribute completeness                           | Component 3 | Y.G.P.C. Thilakarathna | `TC-BB-PRICE-06`                     | Done        |
| `REQ-FUNC-PRICE.7`   | Invalid/missing measurement rejection                               | Component 3 | Y.G.P.C. Thilakarathna | `TC-BB-PRICE-07`, `TC-WB-PRICE-06`   | Done        |
| `REQ-FUNC-PRICE.8`   | Ledger increase + SMS event emission on Intake                      | Component 3 | Y.G.P.C. Thilakarathna | `TC-BB-PRICE-08`, `TC-WB-PRICE-07`; `CriticalPathIntegrationTest` | Done        |
| `REQ-FUNC-LEDGER.1`  | Ledger record attribute completeness                                | Component 4 | Y.G.P.C. Thilakarathna | `TC-BB-LEDGER-01`                    | Done        |
| `REQ-FUNC-LEDGER.2`  | Balance increase — Intake or Reversal trigger (Invariant 2)                | Component 4 | Y.G.P.C. Thilakarathna | `TC-BB-LEDGER-02`, `TC-WB-LEDGER-01` | Done        |
| `REQ-FUNC-LEDGER.3`  | Balance decrease — CONFIRMED Disbursement only (Invariants 2, 5)    | Component 4 | Y.G.P.C. Thilakarathna | `TC-BB-LEDGER-03`, `TC-WB-LEDGER-02` | Done |
| `REQ-FUNC-LEDGER.4`  | Non-negative balance at every intermediate state (Invariant 4)      | Component 4 | Y.G.P.C. Thilakarathna | `TC-BB-LEDGER-04`, `TC-WB-LEDGER-03`; `UnhappyPathIntegrationTest` | Done |
| `REQ-FUNC-LEDGER.5`  | Single Ledger-mutation module (DRY)                                 | Component 4 | Y.G.P.C. Thilakarathna | `TC-WB-LEDGER-04`                    | Done        |
| `REQ-FUNC-LEDGER.6`  | Unauthorized mutation rejection                                     | Component 4 | Y.G.P.C. Thilakarathna | `TC-BB-LEDGER-05`                    | In Progress |
| `REQ-FUNC-LEDGER.7`  | Append-only, replayable mutation history                            | Component 4 | Y.G.P.C. Thilakarathna | `TC-BB-LEDGER-06`                    | Done        |
| `REQ-FUNC-SMS.1`     | Exactly one SMS Receipt per Intake (Invariant 3)                    | Component 5 | Y.G.P.C. Thilakarathna | `TC-BB-SMS-01`, `TC-WB-SMS-01`       | Done        |
| `REQ-FUNC-SMS.2`     | SMS Receipt to all Farmers regardless of phone type                 | Component 5 | Y.G.P.C. Thilakarathna | `TC-BB-SMS-02`                       | Done        |
| `REQ-FUNC-SMS.3`     | Non-blocking, async SMS Receipt dispatch                            | Component 5 | Y.G.P.C. Thilakarathna | `TC-BB-SMS-03`, `TC-WB-SMS-02`       | Done        |
| `REQ-FUNC-SMS.4`     | Inquiry-reply SMS dispatch, persisted + sent                        | Component 5 | Y.G.P.C. Thilakarathna | `TC-BB-SMS-04`                       | Done        |
| `REQ-FUNC-SMS.5`     | Inquiry-reply Portal visibility (additive)                          | Component 5 | Y.G.P.C. Thilakarathna | `TC-BB-SMS-05`                       | Done        |
| `REQ-FUNC-SMS.6`     | Non-blocking Inquiry-reply dispatch                                 | Component 5 | Y.G.P.C. Thilakarathna | `TC-BB-SMS-06`                       | Done        |
| `REQ-FUNC-SMS.7`     | SMS Gateway failure does not roll back Intake/reply                 | Component 5 | Y.G.P.C. Thilakarathna | `TC-BB-SMS-07`; `UnhappyPathIntegrationTest`, `TextitSmsGatewayClientTest`, `TextitSmsGatewayClientWireTest`, `TextitBaseUrlContractTest` | Done        |
| `REQ-FUNC-DISB.1`    | Disbursement creation — INITIATED status                            | Component 6 | Y.G.P.C. Thilakarathna | `TC-BB-DISB-01`, `TC-WB-DISB-01`     | Done |
| `REQ-FUNC-DISB.2`    | BANK method eligibility gate                                        | Component 6 | Y.G.P.C. Thilakarathna | `TC-BB-DISB-02`, `TC-WB-DISB-02`     | Done |
| `REQ-FUNC-DISB.3`    | Mandatory Proof of Payment, both methods                            | Component 6 | Y.G.P.C. Thilakarathna | `TC-BB-DISB-03`, `TC-WB-DISB-03`; `UnhappyPathIntegrationTest` | Done |
| `REQ-FUNC-DISB.4`    | State sequence INITIATED→PROOF_UPLOADED→CONFIRMED                   | Component 6 | Y.G.P.C. Thilakarathna | `TC-BB-DISB-04`, `TC-WB-DISB-04`     | Done |
| `REQ-FUNC-DISB.5`    | Ledger effect on exactly one transition (Invariant 5)               | Component 6 | Y.G.P.C. Thilakarathna | `TC-BB-DISB-05`, `TC-WB-DISB-05`     | Done |
| `REQ-FUNC-DISB.6`    | DISPUTED/FLAGGED without core-field mutation (Invariant 8)          | Component 6 | Y.G.P.C. Thilakarathna | `TC-BB-DISB-06`, `TC-WB-DISB-06`     | Done |
| `REQ-FUNC-DISB.7`    | Reversal creation — additive inverse (Invariant 7)                  | Component 6 | Y.G.P.C. Thilakarathna | `TC-BB-DISB-07`, `TC-WB-DISB-07`     | Done |
| `REQ-FUNC-DISB.8`    | Reversal approval — self-approved (TBD, Rule 7)                     | Component 6 | Y.G.P.C. Thilakarathna | `TC-BB-DISB-08`, `TC-WB-DISB-08`     | In Progress |
| `REQ-FUNC-DISB.9`    | Corrected payout — new Disbursement only                            | Component 6 | Y.G.P.C. Thilakarathna | `TC-BB-DISB-09`, `TC-WB-DISB-09`     | Done |
| `REQ-FUNC-DISB.10`   | Permanent retention, original linked to Reversal                    | Component 6 | Y.G.P.C. Thilakarathna | `TC-BB-DISB-10`                      | Done |
| `REQ-FUNC-DISB.11`   | Per-Collection-Center configurable cadence                          | Component 6 | Y.G.P.C. Thilakarathna | `TC-BB-DISB-11`                      | Done        |
| `REQ-FUNC-PORTAL.1`  | Farmer Portal Session — smartphone-only, own-scope                  | Component 7 | Y.G.P.C. Thilakarathna | `TC-BB-PORTAL-01`                    | Done        |
| `REQ-FUNC-PORTAL.2`  | Own receipt history view                                            | Component 7 | Y.G.P.C. Thilakarathna | `TC-BB-PORTAL-02`                    | Done        |
| `REQ-FUNC-PORTAL.3`  | Own profile view                                                    | Component 7 | Y.G.P.C. Thilakarathna | `TC-BB-PORTAL-03`                    | Done        |
| `REQ-FUNC-PORTAL.4`  | Dashboard analytics (volume/quality/earnings trends)                | Component 7 | Y.G.P.C. Thilakarathna | `TC-BB-PORTAL-04`                    | Done        |
| `REQ-FUNC-PORTAL.5`  | Analytics own-data-only, no cross-Farmer join (Invariant 9)         | Component 7 | Y.G.P.C. Thilakarathna | `TC-BB-PORTAL-05`, `TC-WB-PORTAL-01` | Done        |
| `REQ-FUNC-PORTAL.6`  | Inquiry submission, auto-inherited Collection Center                | Component 7 | Y.G.P.C. Thilakarathna | `TC-BB-PORTAL-06`                    | Done        |
| `REQ-FUNC-PORTAL.7`  | Inquiry visibility scoped to own Collection Center (Invariant 6)    | Component 7 | Y.G.P.C. Thilakarathna | `TC-BB-PORTAL-07`, `TC-WB-PORTAL-02` | Done        |
| `REQ-FUNC-PORTAL.8`  | Inquiry reply — persisted                                           | Component 7 | Y.G.P.C. Thilakarathna | `TC-BB-PORTAL-08`                    | Done        |
| `REQ-FUNC-PORTAL.9`  | Inquiry reply — Portal visibility (additive to SMS)                 | Component 7 | Y.G.P.C. Thilakarathna | `TC-BB-PORTAL-09`                    | Done        |
| `REQ-FUNC-PORTAL.10` | Cross-Farmer access rejection                                       | Component 7 | Y.G.P.C. Thilakarathna | `TC-BB-PORTAL-10`, `TC-WB-PORTAL-03` | Done        |
| `REQ-FUNC-PDPA.1`    | PDPA scope — PII and financial data incl. bank/PoP                  | Component 8 | Y.G.P.C. Thilakarathna | `TC-BB-PDPA-01`                      | In Progress |
| `REQ-FUNC-PDPA.2`    | Consent capture, digitally logged                                   | Component 8 | Y.G.P.C. Thilakarathna | `TC-BB-PDPA-02`                      | In Progress |
| `REQ-FUNC-PDPA.3`    | 21-day Data Subject Rights response window                          | Component 8 | Y.G.P.C. Thilakarathna | `TC-BB-PDPA-03`, `TC-BB-PDPA-11`, `TC-BB-PDPA-13`, `TC-WB-PDPA-03`                    | In Progress |
| `REQ-FUNC-PDPA.4`    | AES-256 encryption at rest                                          | Component 8 | Y.G.P.C. Thilakarathna | `TC-BB-PDPA-04`, `TC-WB-PDPA-01`     | In Progress |
| `REQ-FUNC-PDPA.5`    | HTTPS/TLS encryption in transit                                     | Component 8 | Y.G.P.C. Thilakarathna | `TC-BB-PDPA-05`                      | In Progress |
| `REQ-FUNC-PDPA.6`    | DPO trigger condition (not required at pilot scale)                 | Component 8 | Y.G.P.C. Thilakarathna | `TC-BB-PDPA-06`                      | In Progress |
| `REQ-FUNC-PDPA.7`    | SMS cost tracking (~LKR 0.90/message)                               | Component 8 | Y.G.P.C. Thilakarathna | `TC-BB-PDPA-07`                      | Done        |
| `REQ-FUNC-PDPA.8`    | SMS latency cross-reference (<5s)                                   | Component 8 | Y.G.P.C. Thilakarathna | `TC-BB-PDPA-08`                      | In Progress |
| `REQ-FUNC-PDPA.9`    | Data-minimization — bank details                                    | Component 8 | Y.G.P.C. Thilakarathna | `TC-BB-PDPA-09`                      | Done        |
| `REQ-FUNC-PDPA.10`   | Data-minimization — Farmer Portal analytics (Constraint 8a)         | Component 8 | Y.G.P.C. Thilakarathna | `TC-BB-PDPA-10`, `TC-WB-PDPA-02`     | Done        |
| `REQ-NF-PERF-1.1`    | SMS dispatch latency (<5s)                                          | —           | Y.G.P.C. Thilakarathna | `TC-PERF-01`                         | In Progress |
| `REQ-NF-PERF-1.2`    | Non-blocking Intake response                                        | —           | Y.G.P.C. Thilakarathna | `TC-PERF-02`                         | In Progress |
| `REQ-NF-PERF-1.3`    | Concurrent "morning rush" load (TBD target)                         | —           | Y.G.P.C. Thilakarathna | `TC-PERF-03`                         | Not Started |
| `REQ-NF-PERF-1.4`    | Paginated GET list responses                                        | —           | Y.G.P.C. Thilakarathna | `TC-PERF-04`                         | Not Started |
| `REQ-NF-PERF-1.5`    | Indexing on frequent-lookup columns                                 | —           | Y.G.P.C. Thilakarathna | `TC-PERF-05`                         | Not Started |
| `REQ-NF-SAFE-2.1`    | Single Ledger-mutation path (financial safety)                      | —           | Y.G.P.C. Thilakarathna | `TC-SAFE-01`                         | Not Started |
| `REQ-NF-SAFE-2.2`    | No in-place edit/delete of CONFIRMED Disbursement                   | —           | Y.G.P.C. Thilakarathna | `TC-SAFE-02`                         | Not Started |
| `REQ-NF-SAFE-2.3`    | Reject Disbursement driving balance negative                        | —           | Y.G.P.C. Thilakarathna | `TC-SAFE-03`                         | Not Started |
| `REQ-NF-SEC-3.1`     | AES-256 at rest, all PII/financial data                             | —           | Y.G.P.C. Thilakarathna | `TC-SEC-01`                          | In Progress |
| `REQ-NF-SEC-3.2`     | HTTPS/TLS in transit                                                | —           | Y.G.P.C. Thilakarathna | `TC-SEC-02`                          | In Progress |
| `REQ-NF-SEC-3.3`     | JWT validation, 401/403 handling                                    | —           | Y.G.P.C. Thilakarathna | `TC-SEC-03`                          | In Progress |
| `REQ-NF-SEC-3.4`     | Secrets in environment variables only                               | —           | Y.G.P.C. Thilakarathna | `TC-SEC-04`                          | In Progress |
| `REQ-NF-SEC-3.5`     | CORS whitelist enforcement                                          | —           | Y.G.P.C. Thilakarathna | `TC-SEC-05`                          | Done        |
| `REQ-NF-SEC-3.6`     | 21-day DSR window auditability                                      | —           | Y.G.P.C. Thilakarathna | `TC-SEC-06`, `TC-BB-PDPA-12`, `TC-BB-PDPA-13`                        | In Progress |
| `REQ-NF-USAB-4.1`    | Tablet/smartphone rendering, touch targets                          | —           | Y.G.P.C. Thilakarathna | `TC-USAB-01`                         | Not Started |
| `REQ-NF-USAB-4.2`    | Inline validation feedback                                          | —           | Y.G.P.C. Thilakarathna | `TC-USAB-02`                         | Not Started |
| `REQ-NF-USAB-4.3`    | Minimal-keystroke Intake entry                                      | —           | Y.G.P.C. Thilakarathna | `TC-USAB-03`                         | Not Started |
| `REQ-NF-USAB-4.4`    | Farmer Portal — zero install                                        | —           | Y.G.P.C. Thilakarathna | `TC-USAB-04`                         | Not Started |
| `REQ-NF-RELY-5.1`    | Offline-first queuing (IndexedDB/Service Workers)                   | —           | Y.G.P.C. Thilakarathna | `TC-RELY-01`                         | Not Started |
| `REQ-NF-RELY-5.2`    | Zero data loss on reconnection sync (server side: idempotent `POST /api/v1/intakes`, ADR-0019; the end-to-end run with the PWA queue is not proved) | Component 3 | Y.G.P.C. Thilakarathna | `TC-RELY-02`; `UnhappyPathIntegrationTest` | In Progress |
| `REQ-NF-RELY-5.3`    | Global error-handling, no process crash                             | —           | Y.G.P.C. Thilakarathna | `TC-RELY-03`; `ApiEnvelopeContractIntegrationTest` | In Progress |
| `REQ-NF-RELY-5.4`    | Isolated, unit-testable service layering                            | —           | Y.G.P.C. Thilakarathna | `TC-RELY-04`                         | Not Started |
| `REQ-NF-RELY-5.5`    | ACID transaction wrapping (Disbursement/Ledger)                     | —           | Y.G.P.C. Thilakarathna | `TC-RELY-05`                         | Done |
| `REQ-NF-RELY-5.6`    | Singleton DB connection pool                                        | —           | Y.G.P.C. Thilakarathna | `TC-RELY-06`                         | Not Started |
| `REQ-NF-SCAL-6.1`    | Stateless application tier (JWT-based sessions)                     | —           | Y.G.P.C. Thilakarathna | `TC-SCAL-01`                         | Not Started |
| `REQ-NF-SCAL-6.2`    | 3NF normalization, all tables                                       | —           | Y.G.P.C. Thilakarathna | `TC-SCAL-02`                         | In Progress |
| `REQ-NF-SCAL-6.3`    | Independent SMS/Notification layer scaling                          | —           | Y.G.P.C. Thilakarathna | `TC-SCAL-03`                         | Not Started |

---

### Appendix G: To Be Determined (TBD) List

| TBD ID | Location in SRS                                                                                | Description of Unknown                                                                                                                                                                                                                                                                                                                                                                                                                                             | Owner                                                                                            | Target Resolution Date                                              | Status |
| ------ | ---------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------------------------------------ | ------------------------------------------------------------------- | ------ |
| TBD-01 | §1.4; knowledge_base.md §0                                                                     | Whether the Proposal's "LR" field is already a Corrected Lactometer Reading (CLR), or whether a separate temperature-correction step must run before Rule 2b's SNF formula is applied. Blocks final confirmation of Rule 2b and REQ-FUNC-PRICE.2.                                                                                                                                                                                                                  | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Open; LR label kept in SMS Receipts, see ADR-0009 |
| TBD-02 | §2.8 (BR-03); §3.3 (REQ-FUNC-PRICE.4); knowledge_base.md §3, Rule 3                            | `PRICING_BASE_RATE_PER_LITER` and all Fat%/SNF% tier thresholds/multipliers are illustrative placeholders, not sourced from a real DAPH circular. Real DAPH base-rate and tier data are required before production use. Assumption (D2, ADR-0007): each tier table also has a baseline tier at minimum 0, so every valid Fat% and SNF% resolves to a tier.                                                                                                                                                                                                                                            | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Open   |
| TBD-03 | §2.8 (BR-07); §3.6 (REQ-FUNC-DISB.8); Appendix C.3; Appendix D.5; knowledge_base.md §3, Rule 7 | Whether a Reversal Disbursement requires approval from a supervisor-level identity above the initiating Collection Center Admin, or whether the currently-adopted self-approved Reversal is acceptable as final design. If approval is added, Invariant 8's state machine will need an additional state and a corresponding new invariant.                                                                                                                         | Y.G.P.C. Thilakarathna (project owner), in consultation with supervisor (Ms. Induni Jayathilaka) | TBD — assign before Sprint 1                                        | Open   |
| TBD-04 | §3.3 (REQ-FUNC-PRICE.4); §2.8 (BR-03)                                                          | Real DAPH base-rate values and tier boundary/multiplier data are needed to replace the illustrative Rule 3 configuration before this goes to production. (Distinct from TBD-02: TBD-02 covers the _structural_ placeholder-vs-real-data risk; TBD-04 tracks the specific _sourcing action_ of obtaining DAPH's published rate table.) Assumption (D2, ADR-0007): the real data must keep a baseline tier at minimum 0 on each axis.                                                                                                                              | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Open   |
| TBD-05 | §1.4 (Out-of-Scope); Deep Research Note Phase 2/Month 6                                        | The Agentic AI chatbot / natural-language balance-inquiry module described in the Deep Research Note is not present in knowledge_base.md's Core Entities or Enterprise Business Rules. Needs supervisor confirmation on whether this is genuinely out of scope for this SRS version, or whether knowledge_base.md requires an update to bring it in scope — noting this would also constitute the scope expansion already flagged in knowledge_base.md §0, item 2. | Y.G.P.C. Thilakarathna (project owner), in consultation with supervisor                          | TBD — assign before Sprint 1                                        | Open   |
| TBD-06 | §3.1 (REQ-FUNC-AUTH.1); Appendix B.8                                                           | Exact JWT / Farmer Portal Session token expiry duration is not specified in knowledge_base.md.                                                                                                                                                                                                                                                                                                                                                                     | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Open   |
| TBD-07 | §3.1 (REQ-FUNC-AUTH.6); Appendix B.3                                                           | Whether "Collection Center Staff" and "Collection Center Admin" carry distinct permission sets, or are functionally identical — knowledge_base.md's Glossary names them together without enumerating a Staff-vs-Admin permission split. Partly decided (still open): creating a Collection Center or a Staff/Admin account is Admin-only; everything else stays identical, see ADR-0006 D5. Two Admin-only actions are now enforced (creating a Collection Center and creating a Staff/Admin account, ADR-0006 D5); everything else stays identical for Staff and Admin. The ledger audit endpoint (`GET /api/v1/farmers/:id/ledger/audit`) is Admin-only as an assumption (`VIEW_LEDGER_AUDIT`). The balance read endpoint (`GET /api/v1/farmers/:id/ledger`) is Staff + Admin as an assumption. Data Subject requests (ADR-0015 D4, assumption): logging a request is Staff + Admin; listing (`VIEW_DATA_SUBJECT_REQUESTS`) and fulfilling (`FULFIL_DATA_SUBJECT_REQUEST`) are Admin-only. Listing and reading Disbursements (`GET /api/v1/disbursements`, `GET /api/v1/disbursements/:id`) is Staff + Admin as an assumption (TBD-39). | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Open   |
| TBD-08 | §3.2 (REQ-FUNC-FARMCC.6); Appendix B.3                                                         | Whether a Collection Center Staff/Admin account may be affiliated with more than one Collection Center — knowledge_base.md is silent; this SRS adopts single-affiliation as the safer, Invariant-6-consistent default pending confirmation. Single affiliation is enforced structurally: one `collection_center_id` column, taken from the token (ADR-0006 addendum 2). | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Open   |
| TBD-09 | §3.5 (REQ-FUNC-SMS.7); §4.4 (textit.biz API Contract)                                           | No retry policy, backoff strategy, maximum retry count, or dead-letter handling is specified for a failed/unreachable SMS Gateway dispatch attempt. This is a genuine gap: Invariant 3 requires exactly one SMS Receipt per Intake, and a silently-dropped dispatch on gateway failure would violate that guarantee without a defined recovery mechanism.                                                                                                          | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Open; single-attempt seam is SmsDispatchPolicy, see ADR-0009; unchanged by the textit.biz switch (ADR-0017), textit.biz documents no retry or idempotency behaviour |
| TBD-10 | §3.8 (REQ-FUNC-PDPA.6); knowledge_base.md §5, Constraint 5                                     | The concrete Data Protection Officer (DPO) trigger condition (e.g. user-count threshold, data-volume threshold, or geographic-scale definition) at which a DPO becomes legally required is not specified in knowledge_base.md — acknowledged there as "not addressed by source documents."                                                                                                                                                                         | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before national-scale rollout (not required for pilot) | Open   |
| TBD-11 | §4.1 (User Interfaces)                                                                         | No specific CSS/styling framework is specified beyond "React.js (Frontend)" in the Proposal's Resource Requirements.                                                                                                                                                                                                                                                                                                                                               | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Open   |
| TBD-12 | §4.1 (User Interfaces — Accessibility Standard)                                                | No WCAG conformance level or specific accessibility target is defined in knowledge_base.md or the Proposal.                                                                                                                                                                                                                                                                                                                                                        | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Open   |
| TBD-13 | §4.3.3 (Backend–Database Interface)                                                            | No specific ORM/data-access library is named for the Spring Boot–MySQL interface — the Proposal's Resource Requirements list only "MySQL Community Edition (Database)" without naming a Java/Spring Boot data-access library (e.g. Spring Data JPA/Hibernate vs. raw JDBC + migration tool).                                                                                                                                                                       | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Partially resolved: migration tool = Flyway (see docs/adr/0001-migration-tool.md). Data-access layer (JPA vs JdbcClient/JdbcTemplate) still open. Component 2 uses JdbcClient (ADR-0006 D4) |
| TBD-14 | §4.4 (textit.biz SMS Gateway REST API Contract)                                                 | textit.biz documents the status codes 200 (sent), 400 (missing parameter), 401/403 (authentication failed) and 402 (low credit), but no response body. The body shape and any error detail must be confirmed against the live API or textit.biz support before REQ-FUNC-SMS.7's failure-handling logic can be finalized.                                                                                                                            | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Open; ASSUMPTION (ADR-0017): success is status exactly 200, the body is not parsed, everything else is a failure |
| TBD-15 | §5.1 (REQ-NF-PERF-1.3)                                                                         | No specific concurrent-user or requests-per-second load target is defined for the "morning rush" (6:00–9:00 AM) traffic-spike scenario the Deep Research Note describes only qualitatively.                                                                                                                                                                                                                                                                        | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1 (needed before load testing)           | Open; notificationExecutor sizing is a placeholder, see ADR-0009 |
| TBD-16 | Appendix B.1 (Farmer table, `bank_account_number`)                                             | Exact field length, format validation, and whether encryption is applied at the application layer vs. database-column-level encryption is unspecified for the bank account number field; Constraint 4 requires AES-256 at rest but does not specify the mechanism. Direction (assumption, still open): application-layer AES-256-GCM behind one `BankAccountProtector`, key from `BANK_ACCOUNT_ENCRYPTION_KEY`, ciphertext bound to the Farmer id, column widened to `VARCHAR(255)` (V11); see ADR-0006 D3 and its Prompt 2 addendum. Still open: plaintext length and format validation (50 characters is only an upper bound), key rotation. Mobile and bank protection are built (ADR-0015 D1, D9 to D12, assumptions): the registered mobile number and `sms_receipt.farmer_mobile_number` are AES-256-GCM ciphertext under `PII_ENCRYPTION_KEY` (class `AesGcmPiiProtector`, same scheme as the bank protector, Farmer id as associated data), with a separate `PII_BLIND_INDEX_KEY` for the lookup hash `mobile_number_hash` (V16 to V18); the existing bank ciphertext is not migrated. Key rotation for all three keys is still open and out of scope for the pilot. Also encrypted under `PII_ENCRYPTION_KEY` (ADR-0015 D19, V20 and V21, assumptions): `contact_details`, `bank_name` and `bank_account_holder_name`; the bank account number stays under the bank key and is not migrated. There is still no rotation tool for any of the four keys (bank, PII encryption, blind index, proof); `docs/runbooks/pii-keys.md` says what a loss stops and what a rotation would need.                                                                                                                                                                                                 | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Open   |
| TBD-17 | Appendix B.9 (Inquiry table, `status` column)                                                  | knowledge_base.md §2 lists "status" as an Inquiry attribute but does not enumerate its possible values (e.g. `OPEN`/`REPLIED`/`CLOSED`); an ENUM should replace the current `VARCHAR(50)` placeholder once the value set is confirmed.                                                                                                                                                                                                                             Stage 3 (ADR-0014 D15) implements `OPEN` and `REPLIED` as assumed, as a Java enum over the existing VARCHAR; the values are still not confirmed (TBD-36). | Y.G.P.C. Thilakarathna (project owner)                                                           | TBD — assign before Sprint 1                                        | Open; assumed values `OPEN` and `REPLIED`, not built yet (ADR-0014) |
| TBD-18 | §3.1 (REQ-FUNC-AUTH.4); Appendix B.3, B.10 | How Aggregator Management identities are provisioned (who creates them, how the first one exists) is unspecified; the same gap applies to the very first Collection Center Admin, since only an Admin could create further accounts and no creation path is defined (see also TBD-08). Assumption (still open): no public route creates the first Admin; an environment-driven bootstrap does, see ADR-0006 D2. The bootstrap runner is deferred to Prompt 4. Assumption (still open): an environment-driven, idempotent runner creates one Collection Center and its first Admin from a pre-hashed BCrypt password (ADR-0006 addendum 3); production provisioning of Aggregator Management identities is still open. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-19 | §3.1 (REQ-FUNC-AUTH.1, .2, .4); login endpoints | No lockout, rate limiting or other brute-force protection is specified for the three login endpoints; the policy (thresholds, lock duration, reset, alerting) is undecided. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-20 | §3.1 (REQ-FUNC-AUTH.2); §3.2 (REQ-FUNC-FARMCC.4); Appendix B.1 (`portal_credentials_hash`) | The Farmer Portal credential issuance flow is unspecified: who sets `farmer.portal_credentials_hash`, when (including when a Farmer's phone type changes to `SMARTPHONE`), how the Farmer learns the initial password, and how it is reset. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-21 | §3.1 (REQ-FUNC-AUTH.3); §3.7 (REQ-FUNC-PORTAL.6, .7); Appendix B.1 | Appendix B.1 has no link between a Farmer and a Collection Center (no `collection_center_id`), while REQ-FUNC-AUTH.3 and REQ-FUNC-PORTAL.6/.7 scope Farmers and Inquiries by the Farmer's "registered" Collection Center. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before Component 2 | Resolved (ADR-0006 D1) |
| TBD-22 | §4.3.3 (API tables); §3.1 (REQ-FUNC-AUTH.5, .6) | The error texts in the §4.3.3 tables ("Authentication required.", "Access Denied: Insufficient privileges.", "Not authorized to access this resource") differ from the standardized bodies of REQ-FUNC-AUTH.5/.6; ADR-0002 D1 chose the AUTH.5/.6 texts and the four-field envelope. This build also uses the REQ-FUNC-PORTAL.10 text "Not authorized to access this resource", in the four-field envelope, for a foreign-scope parameter on the Farmer Portal routes (ADR-0014 D2). | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before Sprint 1 | Open |
| TBD-23 | §3.2 (REQ-FUNC-FARMCC.6); Appendix B.3 | Password policy for Collection Center Staff/Admin accounts (minimum length, complexity, expiry, reset) is unspecified; this build requires at least 8 characters and at most 72 UTF-8 bytes as an assumption. No password change or reset exists for Staff/Admin accounts yet. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-24 | §4.3.4 (`POST /api/v1/intakes`); Appendix B.12; ADR-0019 D7 | How long idempotency keys for `POST /api/v1/intakes` are retained (the replay window). **Implemented without a purge** (ADR-0019, V22): every key is kept forever, so a replay always finds its original, and `intake_idempotency_key` grows by one row per Intake. The same holds for `disbursement_idempotency_key` (V23, ADR-0022): no purge, one row per Disbursement. The point where a purge would go is marked `TBD-24` in `IdempotencyKeyRepository`. The owner must decide the window (it must outlast the longest time a queued Intake can stay on a device; this is the PWA's own TBD-26, not TBD-26 in this table) before a purge is written. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-25 | §4.3.4 (`POST /api/v1/intakes`); ADR-0007 I7; ADR-0019 D8 | The acceptable window for a client-supplied `X-Recorded-At` (maximum age and maximum future skew) before it is treated as implausible and ignored. **Still open and still not implemented:** the header is ignored (no error, no effect) even though the PWA sends it, so a queued Intake carries the server receipt time, not the time of the milk delivery (ADR-0019 D8). | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-26 | §3.5 (REQ-FUNC-SMS.4); §4.4 (textit.biz API Contract); ADR-0009 | Inquiry-reply SMS: maximum length and Unicode handling. The SRS does not say what happens to a reply longer than the 621 character limit (our own since ADR-0017); ASSUMPTION A1 (ADR-0009): the body is the brand name plus the reply, cut to 621 characters and ending with "...". Sinhala or Tamil replies are sent as normal UTF-8 JSON, because textit.biz documents no unicode flag (ADR-0017); how textit.biz counts and prices such messages is not verified. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before production | Open |
| TBD-27 | §3.2 (REQ-FUNC-FARMCC.1, .7); §4.3 (`mobileNumber`); Appendix B.1, B.7; ADR-0009 | Farmer mobile number format is not validated at registration (only length at most 20), while the SMS gateway accepts only Sri Lankan mobile formats; a malformed number means the Farmer never receives an SMS Receipt and the only trace is a WARN log (Rule 4, INV-03). | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before production | Open |
| TBD-28 | §3.6 (REQ-FUNC-DISB.1, .11); §4.3.4 (`POST /api/v1/disbursements`, `PUT /api/v1/collection-centers/:id/disbursement-frequency`); Appendix B.2; ADR-0013 | The default Disbursement cadence of a Collection Center is `MONTHLY` (assumption; existing and new centers get it, knowledge_base.md §2 leaves it to the cooperative). The cadence is changed by `PUT /api/v1/collection-centers/:id/disbursement-frequency` (Admin-only, an assumption under TBD-07; no audit trail of the change; ADR-0013); the default stays an open assumption. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-29 | §3.6 (REQ-FUNC-DISB.3); §4.3.4 (`PUT /api/v1/disbursements/:id/proof-of-payment`); Appendix B.6; ADR-0010 | Proof of Payment upload limits and storage, all assumptions. (1) The maximum file size is a placeholder of 5 MB (`PROOF_MAX_BYTES`); an oversize file is a 400. (2) Accepted types are PDF, JPEG and PNG, decided from the file's content, not its name or `Content-Type`. (3) There is no malware scan (accepted risk). (4) Files live on a local volume, encrypted with AES-256-GCM under their own key (`PROOF_ENCRYPTION_KEY`), instead of object storage (Spaces). (5) There is no download endpoint. (6) A file can be orphaned if the process dies between saving the file and the commit. (7) An INITIATED Disbursement that can never be confirmed (for example the balance is too low) cannot be cancelled: no cancel endpoint exists. (8) There is no tool to verify the proof store after a restore: a backup is only known good when someone can read a file back, and no read path exists yet (there is no download endpoint). (9) Losing `PROOF_ENCRYPTION_KEY` makes every stored file unreadable, and there is no key rotation tool. The stored file format starts with a version byte (currently `0x01`, then a 12-byte IV, the ciphertext and a 16-byte tag), which would let a later tool tell schemes apart. See docs/runbooks/proof-storage.md. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-30 | §3.6 (REQ-FUNC-DISB.6, .7, .8); §4.3.4 (`POST /api/v1/disbursements/:id/flag`, `POST /api/v1/disbursements/:id/reversal`); Appendix B.5, B.6, C.3; ADR-0011 | Stage 3 assumptions, decided by the project owner but not yet in a source document. (1) Endpoint shapes and status codes: flag is `POST` with a JSON `reason` and answers 200; the Reversal is a `POST` with a multipart `justificationFile` and a `reason` field and answers 201; both are Admin-only (TBD-07). (2) A Reversal's Ledger effect is a third event type `REVERSAL_INCREASE` in `ledger_entry` (positive amount, source = the Reversal's id), which extends Invariant 2. (3) The Reversal's `reason` is validated but not stored (no column in B.6). (4) Only `DISPUTED` is ever written; `FLAGGED` stays a reserved synonym that is accepted when read. (5) An oversize Reversal file that the servlet container rejects before our validator gets the Proof of Payment text ("A valid Proof of Payment file (PDF or image) is required"), not the justification text. (6) The Reversal date is the server date. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-31 | §3.6 (REQ-FUNC-DISB.9, .10); §4.3.4 (`GET /api/v1/disbursements/:id/history`, `POST /api/v1/disbursements`); Appendix B.6; ADR-0012 | Stage 4 assumptions. (1) The history links a correcting Disbursement to its original only by Farmer and creation time, so an unrelated later Disbursement of that Farmer is listed as SUBSEQUENT_DISBURSEMENT too; an explicit link would need a new column in B.6 (for example `corrects_disbursement_id`) and a migration. (2) The history is Admin-only (TBD-07) and paginated (page default 1, limit default 20). (3) `createCorrectingDisbursement` exists as a named service method that delegates to `createDisbursement`, without its own route. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-32 | §3.6 (REQ-FUNC-DISB.1, .3); §4.3.4 (`POST /api/v1/disbursements`); REQ-NF-RELY-5.2; ADR-0013 | `POST /api/v1/disbursements` double submission. **Implemented as an assumption** (ADR-0022, V23, Appendix B.13): a required `Idempotency-Key` header, same contract as Intakes. A retry with the same key and body returns `200` with the record's current state and creates nothing. **Still open:** two different keys for the same payment create two `INITIATED` Disbursements, and both can be confirmed if the balance allows; refusing a duplicate (same Farmer, method, amount and date while `INITIATED`) is not built. The project owner must confirm the header contract. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open (header implemented as an assumption) |
| TBD-33 | §3.8 (REQ-FUNC-PDPA.3); §5 (REQ-NF-SEC-3.6); §3.6 (REQ-FUNC-DISB.10); §3.4 (REQ-FUNC-LEDGER.7); Appendix B.5, B.6; ADR-0010, ADR-0011 | Erasure versus permanent retention. REQ-FUNC-PDPA.3 and REQ-NF-SEC-3.6 require an erasure request to be completed within 21 days (Constraint 3). REQ-FUNC-DISB.10, REQ-FUNC-LEDGER.7, the append-only Ledger and the note under B.6 say that a `CONFIRMED` Disbursement and the Ledger history are retained permanently. Proof of Payment and Reversal justification files (encrypted on disk, ADR-0010) may contain a Farmer's name or bank details. No deletion or erasure path exists for them, for Disbursement rows or for Ledger entries, and no retention period is defined. NONE of the options below is implemented, and the ErasureHandler assumption of ADR-0015 D3 does not close this item. Options for the owner, to be checked with the person who advises on the PDPA: (a) retain the financial records on a stated legal basis and answer an erasure request accordingly; (b) pseudonymise the Farmer's personal fields and delete the proof files after a defined retention period, keeping the rows; (c) per-Farmer encryption keys, so that deleting a key makes that Farmer's files unreadable (crypto-shredding; heavy). The owner must decide which option applies, the retention period (if any), and whether the permanent-retention requirements or the erasure requirements give way, and then have the affected requirements amended. ASSUMPTION (ADR-0015 D3, TBD-37): behind an `ErasureHandler` interface, an `ERASURE` request implements option (b) for personal fields only: mobile number, contact details, bank name, account number, account holder name, Portal credentials and `sms_receipt.farmer_mobile_number` are pseudonymised or cleared, Farmer Portal Session rows are deleted, and every Ledger, Milk Intake and Disbursement row is kept. Proof of Payment files and Reversal justification files are NOT touched, and free text in Inquiries is left as is; those gaps and the retention period are still open. The Farmer's response must state that financial records are retained; this must be checked with whoever advises on the PDPA. Implemented in Prompt 3 as `PseudonymisingErasureHandler` (ADR-0015 D3, D13 to D18), in one transaction with the request update; it also clears the Portal credential and deletes the Farmer Portal Session rows. Not handled and still open: Proof of Payment files, Reversal justification files, Inquiry free text, the retention period, and an issued Farmer Portal JWT (valid until it expires). Prompt 4 (ADR-0015 D20) closed two of the paths an erased Farmer could reach: the Farmer write routes and a new Disbursement now answer `409` "Farmer already erased"; the gaps above are unchanged, and `docs/runbooks/data-subject-requests.md` lists what erasure does not erase. Status stays Open. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-34 | §3.6 (REQ-FUNC-DISB.4, .6, .7, .10, .11); Appendix B.6; ADR-0010, ADR-0011, ADR-0013 | Audit attribution. B.6 records who created a Disbursement (`initiating_staff_id`, which for a Reversal row is the approving Admin) and `created_at`. It does not record who confirmed it or when, who flagged it or when, why a Reversal was made (the reason is validated but not stored, TBD-30), or who changed a Collection Center's cadence (ADR-0013 D4). The SRS requires none of this. NONE of the options below is implemented. Options: (a) nullable columns `confirmed_at`, `confirmed_by_staff_id`, `flagged_at` and `flagged_by_staff_id` (a migration, a B.6 change and a few lines of code), plus a column or table for the Reversal reason and the cadence change if wanted; (b) a general append-only `disbursement_event` table (heavier, one design for every event). The owner must decide whether the audit needs these facts, and which option. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-35 | §3.7 (REQ-FUNC-PORTAL.4, .5); §4.3.4 (`GET /api/v1/portal/dashboard`); Appendix B.4, B.6; ADR-0014 | Dashboard assumptions (stage 2). (1) Months are UTC calendar months, because timestamps are stored in UTC; a Sri Lankan delivery between 00:00 and 05:30 local time falls in the previous UTC day, so near a month boundary it can be counted in the previous month. (2) The quality trend is the simple average per Intake, not volume-weighted; a volume-weighted average would reflect payout more closely. (3) `paidAmount` counts original Disbursements in `CONFIRMED`, `DISPUTED` or `FLAGGED` status (the Ledger decrease has been applied) by Disbursement date, and `reversedAmount` counts `CONFIRMED` Reversal Disbursements by Disbursement date; `INITIATED` and `PROOF_UPLOADED` rows count nowhere. (4) The window defaults to 6 months and is capped at 24. NONE of these is confirmed by the SRS. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-36 | §3.7 (REQ-FUNC-PORTAL.6 to .9); §3.5 (REQ-FUNC-SMS.4 to .6); §4.3.4 (Inquiry routes); Appendix B.9; ADR-0014 | Inquiry assumptions (stage 3). (1) `inquiryText` and `replyText` are 1 to 1000 characters after trimming; the reply is stored whole and only the SMS is cut (ADR-0009 A1, TBD-26). (2) An Inquiry takes one reply: a second reply is `409 Inquiry already replied`; there is no edit and no close. (3) Reply is Collection Center Admin-only (BR-06, REQ-FUNC-PORTAL.8; action `REPLY_TO_INQUIRY`, TBD-07) while the inbox is open to Staff and Admin (the SRS view table). (4) An Inquiry of another Collection Center is `404 Resource not found`, the same as a missing one, not the `403` of the former SRS row (ADR-0005 G5). (5) There is no duplicate-submission protection: two identical submissions create two Inquiries. (6) `REPLIED` is the only status after `OPEN`. (7) The text "Reply text is required" is an assumption; the SRS table gives only "Inquiry text is required". (8) The submit body accepts only `inquiryText`; any other property is a `400`. (9) The JSON body of `POST /api/v1/inquiries` and `PUT /api/v1/inquiries/:id/reply` is limited to 8192 bytes (`INQUIRY_MAX_BODY_BYTES`, ADR-0014 D23); a larger one is the same `400 Invalid request`, not a `413`. There is still no limit on the number of Inquiries per Farmer (owner decision, TBD-19). | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-37 | §3.8 (REQ-FUNC-PDPA.3, .4); §5.3 (REQ-NF-SEC-3.1, 3.6); §4.3.4 (`GET /api/v1/farmers`, `/api/v1/pdpa/requests` routes); Appendix B.1, B.7, B.11; knowledge_base.md §2; ADR-0015 | PDPA component assumptions (all ASSUMPTION, none confirmed by the SRS). (1) D1: `mobile_number` and `sms_receipt.farmer_mobile_number` are AES-256-GCM ciphertext (`PII_ENCRYPTION_KEY`); `mobile_number_hash` (HMAC-SHA256 under `PII_BLIND_INDEX_KEY`) carries the unique index; login and the duplicate check use the hash; the hash input is the Notify.lk form (rule A2) when recognised, so `0712345678` and `+94712345678` become one Farmer (a behaviour change); the Farmer list search is exact match and the `mobileNumber` sort is removed (§4.3.4 edited); a backfill migration is needed for existing rows (risk and rollback in ADR-0015). (2) D2: consent fields stay plaintext; the amended wording of REQ-FUNC-PDPA.4 and REQ-NF-SEC-3.1 was accepted by the owner 2026-10-26 and is applied in §3.8 and §5.3. (3) D3: erasure is pseudonymisation behind `ErasureHandler` (TBD-33); new nullable Farmer attribute `erased_at` (REQ-FUNC-FARMCC.8; knowledge_base.md §2; accepted by the owner 2026-10-26); an issued Portal JWT stays valid until expiry; a second ERASURE request for an already erased Farmer is undecided. (4) D4: a Staff or Admin logs a request for a Farmer of their own center, an Admin lists and fulfils (`VIEW_DATA_SUBJECT_REQUESTS`, `FULFIL_DATA_SUBJECT_REQUEST`, TBD-07); no Farmer Portal route; "authorized representative" is out of scope. (5) D5/D6: the B.11 columns; at most one `OPEN` request per Farmer per type, a second is `409` (the texts "Request already open" and "Request already fulfilled" are assumptions); `due_at` is `received_at` plus 21 days; overdue is derived; the list defaults to `OPEN`, sorted by `due_at`; the ACCESS export holds the profile (bank number last four digits only), Intake, Disbursement and Inquiry history and Ledger entries (Ledger entries are an assumption, and `resulting_balance` exposes the balance); Proof of Payment files are not in the export. (6) D7: a daily check (`PDPA_OVERDUE_CHECK_CRON`, default `0 0 6 * * *` in Asia/Colombo; `PDPA_DUE_SOON_DAYS`, default 3) logs ids and counts only. (7) D8: built in Prompt 4 (item 10); TLS termination is infrastructure work. (8) D9 to D12 (built, Prompt 2): V16 (SQL), V17 (the one Java migration, a recorded exception to SQL-first ADR-0001, registered as a Spring bean because Spring Boot passes `JavaMigration` beans to Flyway), V18 (SQL); the backfill aborts before writing on a hash collision and names Farmer ids only, and reads all candidate rows into memory; `PII_ENCRYPTION_KEY` and `PII_BLIND_INDEX_KEY` have no defaults and must differ; one `MobileNumberNormalizer` for every hash; `AesGcmPiiProtector` deliberately repeats the bank scheme; the two new crypto classes are added by name to the allowed set of `BankAccountAccessArchTest`; the new keys must be set before the first start after this change, because the application runs Flyway itself. (9) D13 to D18 (built, Prompt 3; the table is V19): Ledger entries are in the ACCESS export with `resulting_balance` (owner decision, D13); a second ERASURE request for an erased Farmer is `409` "Farmer already erased", an ACCESS request for an erased Farmer returns the profile as erased (D14); a repeat `fulfil` of a `FULFILLED` ACCESS request re-reads the export and changes nothing, of an ERASURE request is `409` (D15); a new Milk Intake Record for an erased Farmer is refused with the existing "Farmer not found or registration incomplete" `404` (D16); fixed 409 texts "Request already open", "Request already fulfilled", "Farmer already erased" (D17); overdue means strictly after `due_at`, all times are the server UTC clock, `due_at` is computed in one place (D18). Paths an erased Farmer can still reach, NOT changed (D16): a new Disbursement (CASH; BANK is refused because the bank number is gone); an Admin's reply to an old Inquiry (the SMS goes to the placeholder number and the gateway client rejects it); an already issued Farmer Portal JWT (new login is impossible); the Farmer update routes (bank details, contact details, phone type, consent), which can store new personal data on the row; registering the old number again as a new Farmer; Inquiry text the Farmer wrote. (10) D19 to D24 (built, Prompt 4; V20 is SQL, V21 is the second Java migration): `contact_details`, `bank_name` and `bank_account_holder_name` are AES-256-GCM ciphertext under `PII_ENCRYPTION_KEY` (widths 1536, 640, 640, B.1), `bank_account_number` is not migrated (D19); V21 encrypts every non-NULL value with no "already encrypted" test and relies on Flyway running it once in one transaction (D21); the Farmer write routes and a new Disbursement refuse an erased Farmer with `409` "Farmer already erased", which narrows item (9) (D20): still open are an issued Portal JWT, an Admin reply to an old Inquiry, the Inquiry free text and re-registration of the old number; the unlisted-Origin `403` keeps Spring's plain-text body and no handler was added (D22); `Strict-Transport-Security` (default 30 days via `HSTS_MAX_AGE_SECONDS`, no `includeSubDomains`, no `preload`), `Referrer-Policy: no-referrer` and `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'` are emitted by the application, X-Forwarded headers are not trusted, and Nginx must not add HSTS (D23); REQ-FUNC-PDPA.5 and REQ-NF-SEC-3.2 stay In Progress until a host is verified (D24). (11) D25 to D28 (Prompt 5, all ASSUMPTIONS): the Proof of Payment file reference in the database is a random `<uuid>.<ext>` with no personal data, deliberately not encrypted, and is the associated data of the encrypted file (D25); "financial data" in REQ-FUNC-PDPA.4 and REQ-NF-SEC-3.1 is read as Farmer PII, bank details and Proof of Payment files, and Ledger entries, Milk Intake Records and Disbursement amounts stay DECIMAL columns because the Ledger rules need SQL arithmetic, the non-negative CHECK and the balance replay audit, protected by Collection Center scoping, TLS and encryption below the application (D26); **OPEN, owner: the project owner, marker: BEFORE PILOT GO-LIVE:** whether the storage and the backups of the chosen DigitalOcean Managed MySQL plan are encrypted at rest is NOT verified; read the plan's documentation and record the answer (`docs/runbooks/transport-security.md`, section 8); the bank details route ignores an unknown property and stores it nowhere, DECIDED by the owner and closed (D27); **PLACEHOLDER TO CONFIRM:** the SMS rate for REQ-FUNC-PDPA.7 is `SMS_COST_PER_MESSAGE_LKR`, default 0.90, "approximately" per the SRS; confirm the rate of the textit.biz plan actually bought (ADR-0017 replaced Notify.lk; the 0.90 default is the old Notify.lk figure); estimation only, nothing automated, Inquiry-reply SMS are not counted by the `sms_receipt` query (D28, `docs/runbooks/sms-budget.md`); the Disbursement flag now locks the Farmer row first so every path locks the Farmer row before a Disbursement or Ledger row (D28 lock-order audit, ADR-0011 D3 amended). | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-38 | §3.1 (REQ-FUNC-AUTH.4); §4.3.4 (Aggregator Management routes); Appendix B.2, B.4, B.6, E.11; ADR-0016 | Aggregator dashboard assumptions (all ASSUMPTION, none confirmed by the SRS). (a) The three routes `GET /api/v1/aggregate/volume`, `/quality` and `/payouts`, the object-plus-`meta` response shape, the parameters `from`, `to`, `page` and `limit`, the UTC-day period (default: the current UTC month), and the cap `MAX_RANGE_DAYS` of 366 days. (b) "Payout" is shown as three figures, never netted: earned (sum of Intake `payout_amount`), paid and reversed (same status rules as TBD-35 item 3); the UI labels are "Payout earned" and "Disbursed". (c) Averages are the simple average per Intake (total sum divided by Intake count, HALF_UP, scale 2), also for the overall figure; a volume-weighted average is the alternative and is a one-method change. (d) A Disbursement is counted in the Collection Center of its Farmer (`farmer.collection_center_id`), the join every Disbursement read already uses (ADR-0005 G3); the SRS and knowledge base do not say. If a Farmer is ever moved to another Collection Center, all of that Farmer's past Disbursements move with them in these figures, while past Intakes stay with the Center on the Intake row; the Disbursement table has no Collection Center column and none was added. (e) Small-cohort disclosure: a Collection Center with very few Farmers can make an aggregate effectively individual data (Constraint 8a). NO minimum-cohort threshold is implemented; the owner must decide whether to suppress or merge small Centers before the pilot go-live. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |
| TBD-39 | §4.3.4 (`GET /api/v1/disbursements`, `GET /api/v1/disbursements/:id`); Appendix B.6; ADR-0021 | Disbursement read assumptions (all ASSUMPTION; the frontend already calls the routes). (a) The two read contracts: filters `status`, `farmerId`, `page`, `limit`; newest first; Staff and Admin may both read (TBD-07). (b) `createdAt` is returned and is nullable. (c) `reversedByDisbursementId` is derived from the Reversal row, with no new column. (d) A `farmerId` of another center gives `200` with an empty page, not `404`; an id of another center is `404`, the same as an unknown id. | Y.G.P.C. Thilakarathna (project owner) | TBD — assign before the pilot go-live | Open |

---

_— End of Software Requirements Specification —_

_LactoLedger SRS | Version 0.1 — Draft | ESOFT Metro Campus / London Metropolitan University_

---
