package lk.lactoledger.ledger;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import lk.lactoledger.auth.CallerScope;

/**
 * An in-memory double of {@link LedgerRepository} for stateful property tests. It models the SQL contract in the
 * repository Javadoc: lock and read return empty for an unknown Farmer; an insert returns 0 for a source that is not
 * eligible (an Intake that is not the Farmer's, a Disbursement that is not a CONFIRMED one of this amount, a Reversal
 * whose original has no decrease entry); {@code updateBalance} returns 1 for a known Farmer. It has no locks: the tests
 * are sequential. {@link #snapshot()} and {@link #restore} stand in for a transaction rollback.
 */
class InMemoryLedgerRepository extends LedgerRepository {

	record Entry(String entryId, String farmerId, String type, BigDecimal amount, BigDecimal resultingBalance,
			String intakeId, String disbursementId) {
	}

	record Snapshot(Map<String, BigDecimal> balances, List<Entry> entries) {
	}

	private final Map<String, BigDecimal> balances = new HashMap<>();
	private final List<Entry> entries = new ArrayList<>();
	/** intakeId to farmerId: the Intake rows that exist. */
	private final Map<String, String> intakes = new HashMap<>();
	/** disbursementId to farmerId and amount: CONFIRMED, non-Reversal Disbursements. */
	private final Map<String, Eligible> disbursements = new HashMap<>();
	/** reversalId to the original Disbursement id: CONFIRMED Reversals. */
	private final Map<String, Eligible> reversals = new HashMap<>();
	private final Set<String> knownFarmers = new HashSet<>();

	record Eligible(String farmerId, BigDecimal amount, String originalId) {
	}

	InMemoryLedgerRepository() {
		super(null);
	}

	void addFarmer(String farmerId) {
		knownFarmers.add(farmerId);
		balances.put(farmerId, new BigDecimal("0.00"));
	}

	void addIntake(String intakeId, String farmerId) {
		intakes.put(intakeId, farmerId);
	}

	void addDisbursement(String disbursementId, String farmerId, BigDecimal amount) {
		disbursements.put(disbursementId, new Eligible(farmerId, amount, null));
	}

	void addReversal(String reversalId, String farmerId, BigDecimal amount, String originalId) {
		reversals.put(reversalId, new Eligible(farmerId, amount, originalId));
	}

	Snapshot snapshot() {
		return new Snapshot(new HashMap<>(balances), new ArrayList<>(entries));
	}

	void restore(Snapshot snapshot) {
		balances.clear();
		balances.putAll(snapshot.balances());
		entries.clear();
		entries.addAll(snapshot.entries());
	}

	BigDecimal balance(String farmerId) {
		return balances.get(farmerId);
	}

	List<Entry> entries() {
		return List.copyOf(entries);
	}

	@Override
	public Optional<BigDecimal> lockBalance(CallerScope scope, String farmerId) {
		return Optional.ofNullable(balances.get(farmerId));
	}

	@Override
	public Optional<BigDecimal> readBalance(CallerScope scope, String farmerId) {
		return Optional.ofNullable(balances.get(farmerId));
	}

	@Override
	public int updateBalance(CallerScope scope, String farmerId, BigDecimal balance) {
		if (!knownFarmers.contains(farmerId)) {
			return 0;
		}
		balances.put(farmerId, balance);
		return 1;
	}

	@Override
	public int insertIntakeIncrease(CallerScope scope, String ledgerEntryId, String farmerId, String intakeId,
			BigDecimal amount, BigDecimal resultingBalance, LocalDateTime createdAt) {
		if (!farmerId.equals(intakes.get(intakeId))) {
			return 0;
		}
		entries.add(new Entry(ledgerEntryId, farmerId, "INTAKE_INCREASE", amount, resultingBalance, intakeId, null));
		return 1;
	}

	@Override
	public int insertDisbursementDecrease(CallerScope scope, String ledgerEntryId, String farmerId,
			String disbursementId, BigDecimal amount, BigDecimal resultingBalance, LocalDateTime createdAt) {
		Eligible source = disbursements.get(disbursementId);
		if (source == null || !source.farmerId().equals(farmerId) || source.amount().compareTo(amount) != 0) {
			return 0;
		}
		entries.add(new Entry(ledgerEntryId, farmerId, "DISBURSEMENT_DECREASE", amount.negate(), resultingBalance,
				null, disbursementId));
		return 1;
	}

	@Override
	public int insertReversalIncrease(CallerScope scope, String ledgerEntryId, String farmerId, String reversalId,
			BigDecimal amount, BigDecimal resultingBalance, LocalDateTime createdAt) {
		Eligible source = reversals.get(reversalId);
		if (source == null || !source.farmerId().equals(farmerId) || source.amount().compareTo(amount) != 0) {
			return 0;
		}
		boolean originalDecreased = entries.stream().anyMatch(
				e -> e.type().equals("DISBURSEMENT_DECREASE") && source.originalId().equals(e.disbursementId()));
		if (!originalDecreased) {
			return 0;
		}
		entries.add(new Entry(ledgerEntryId, farmerId, "REVERSAL_INCREASE", amount, resultingBalance, null,
				reversalId));
		return 1;
	}

	@Override
	public boolean existsEntryForIntake(CallerScope scope, String farmerId, String intakeId) {
		return entries.stream().anyMatch(e -> intakeId.equals(e.intakeId()));
	}

	@Override
	public boolean existsEntryForDisbursement(CallerScope scope, String farmerId, String disbursementId) {
		return entries.stream().anyMatch(e -> disbursementId.equals(e.disbursementId()));
	}

	@Override
	public Optional<LedgerBalances> readBalances(CallerScope scope, String farmerId) {
		BigDecimal stored = balances.get(farmerId);
		if (stored == null) {
			return Optional.empty();
		}
		BigDecimal replayed = entries.stream().filter(e -> e.farmerId().equals(farmerId)).map(Entry::amount)
				.reduce(BigDecimal.ZERO, BigDecimal::add);
		return Optional.of(new LedgerBalances(replayed, stored));
	}
}
