/**
 * Component 5: SMS Receipts and Inquiry-reply SMS (SRS REQ-FUNC-SMS.1 to .7, REQ-NF-PERF-1.1, .2, ADR-0009).
 *
 * <p>Consumes two events, both with an AFTER_COMMIT, async listener on {@code notificationExecutor}:
 * {@code MilkIntakeRecordedEvent} (from {@code intake}; one SMS Receipt and one {@code sms_receipt} row per Intake) and
 * {@code InquiryReplySubmittedEvent} (from {@code inquiry}; one SMS, no row). Two seams isolate the open decisions:
 * {@code SmsGatewayClient} (the gateway, TBD-14) and {@code SmsDispatchPolicy} (retry, TBD-09; today one attempt).
 *
 * <p>Rules: no dependency on {@code ledger} or {@code pricing} (the balance comes from the event); nothing outside this
 * package uses {@code NotifyLkSmsGatewayClient} or {@code SmsReceiptRepository}. The repository is package-private and
 * takes no {@code CallerScope}, because it runs on an async thread with no caller (ADR-0005 G3 and G4 target public,
 * caller-facing methods; ADR-0009 D4). Logs hold only fixed words plus the opaque intake id or inquiry id (ADR-0007 I8,
 * ADR-0009 D7); the gateway URL must be https (Constraint 4).
 */
package lk.lactoledger.notification;
