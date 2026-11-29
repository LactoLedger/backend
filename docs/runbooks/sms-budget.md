# Runbook: SMS cost estimate (REQ-FUNC-PDPA.7)

For the project owner and the developer who runs the backend. It follows REQ-FUNC-PDPA.7, Constraint 6 and ADR-0015 D28. It
states only what the code and the existing documents say. **Nothing here is automated**: no job counts messages, no report is
produced, no alert is sent, and the SMS dispatch itself is unchanged (REQ-FUNC-SMS.1 to .7). The application only holds the rate
and a calculation (`SmsCostEstimator`); a person does the rest.

## 1. The rate

- The rate of the textit.biz plan is **to be confirmed** (ADR-0017). The code default `0.90` is the old Notify.lk basic-plan figure and is only a placeholder.
- Setting: `SMS_COST_PER_MESSAGE_LKR` (optional, not a secret). It must be above zero or startup fails. It affects the estimate
  only.
- **ASSUMPTION / placeholder to confirm (TBD-37):** the exact rate of the plan actually bought. Check the owner's textit.biz
  account or invoice and set the variable. The rate is not read from textit.biz by the application.

## 2. Count the messages of a billing period

The `sms_receipt` table has one row per SMS Receipt. Use a parameterized query; never paste dates into a string by hand in an
application. In a MySQL client, with the period as a half-open range (start included, end excluded):

```sql
SELECT COUNT(*) AS receipt_rows
FROM sms_receipt
WHERE delivery_timestamp >= ?   -- period start, for example '2026-11-01 00:00:00'
  AND delivery_timestamp <  ?;  -- period end (exclusive), for example '2026-12-01 00:00:00'
```

Limits, stated plainly:

- **The count is a lower bound of what textit.biz billed.** Inquiry-reply SMS are sent through the same gateway but are NOT stored
  in `sms_receipt` (there is no table for them), so they are missing from this count. Count them from another source if one is
  needed; none exists in the application today.
- The row is stored also when a send fails (one attempt, no retry, TBD-09). So the count includes attempts that may not have been
  billed. Whether a failed send is billed is a question for textit.biz's own documentation.
- The timestamps are the server's UTC clock. Choose the period boundaries in UTC, or convert them, so they match the textit.biz
  invoice period.

## 3. Apply the rate

- Cost estimate = count x rate, in LKR, rounded half up to two decimals. `SmsCostEstimator.estimate(count)` does exactly this with
  BigDecimal (for example 1000 messages at 0.90 is 900.00).
- By hand: multiply the count by the rate and round to two decimals. Do not use a spreadsheet format that turns the result into a
  floating-point number if the invoice is to be matched to the cent.
- The result is an ESTIMATE. It is not a reconciliation with the invoice.

## 4. Check the real textit.biz balance

- The real balance, the real rate and the invoices are in the owner's textit.biz account. Use textit.biz's own documentation and
  dashboard for them. The application never reads the balance; it only sees HTTP 402 (low credit) as a failed send.
- Compare the estimate with the invoice at the end of each period and write the difference down. A large gap means the count is
  missing messages (section 2) or the rate is wrong (section 1).

## 5. Not covered

- No automatic counting, reporting, budget alert or top-up reminder.
- No count of Inquiry-reply SMS.
- No textit.biz balance check from the application, and no statement about what happens when the balance runs out beyond the documented 402 (the application treats a failed send as a failed attempt and does not retry).
