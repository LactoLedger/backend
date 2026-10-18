package lk.lactoledger.ledger;

import java.math.BigDecimal;

import lk.lactoledger.auth.CallerScope;

/**
 * Proof that one Farmer's Ledger is locked in the current transaction (ADR-0007 L3). Only {@link LedgerService} can
 * create one (package-private constructor; a record cannot be used because Java requires a public record to have a
 * public canonical constructor). It carries the balance read under the lock, so it is single-use: applying a change
 * consumes it, because the balance it holds is stale afterwards. Never prints the Farmer id or the balance.
 */
public final class LockedLedger {

	private final CallerScope scope;
	private final String farmerId;
	private final BigDecimal balance;
	private boolean used;

	LockedLedger(CallerScope scope, String farmerId, BigDecimal balance) {
		this.scope = scope;
		this.farmerId = farmerId;
		this.balance = balance;
	}

	CallerScope scope() {
		return scope;
	}

	String farmerId() {
		return farmerId;
	}

	BigDecimal balance() {
		return balance;
	}

	/** Marks the ledger as applied; a second use would add to a stale balance. */
	void consume() {
		if (used) {
			throw new IllegalStateException("Locked ledger was already applied");
		}
		used = true;
	}

	@Override
	public String toString() {
		return "LockedLedger";
	}
}
