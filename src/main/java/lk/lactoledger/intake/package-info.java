/**
 * Component 3: recording a Milk Intake (SRS REQ-FUNC-PRICE.1 to .8, ADR-0007).
 *
 * <p>Flow: {@code IntakeController} (thin) calls {@code IntakeService.record}, one transaction, in this order: own
 * center check, id check, price ({@code PricingEngine}), consent gate ({@code FarmerCCService}), lock the Ledger,
 * insert the Intake ({@code IntakeRepository}), apply the increase ({@code LedgerService}), publish one
 * {@code MilkIntakeRecordedEvent}. Ownership: pricing arithmetic belongs to {@code pricing}, balance arithmetic and
 * every {@code ledger} write to {@code ledger}; this package owns only the endpoint, the order and the Intake row.
 * The SMS consumer of the event is in {@code notification} (ADR-0009); nothing here calls {@code notification}.
 */
package lk.lactoledger.intake;
