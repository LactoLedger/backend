package lk.lactoledger.disbursement;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.collectioncenter.CollectionCenterService;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.ledger.InsufficientLedgerBalanceException;
import lk.lactoledger.ledger.LedgerEntryResult;
import lk.lactoledger.ledger.LedgerService;
import lk.lactoledger.ledger.LockedLedger;

import org.mockito.Mockito;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Small in-memory test doubles for the stateful property (ADR-0013 D6): no Spring, no database, no Docker. Each one
 * models the CONTRACT of the real class as its Javadoc and SQL state it, in plain BigDecimal arithmetic (test code only),
 * not its implementation. They subclass the real classes with null collaborators and override only the methods the
 * Disbursement service calls. What they do not model: SQL, row locks, concurrent callers, file encryption.
 */
final class InMemoryDisbursementDoubles {

	private InMemoryDisbursementDoubles() {
	}

	/** One stored row; mutable like a table row. */
	static final class Row {
		final String id;
		final String farmerId;
		final String staffId;
		final DisbursementMethod method;
		final BigDecimal amount;
		final LocalDate date;
		final DisbursementFrequency frequency;
		final String reversalOf;
		DisbursementStatus status;
		String fileRef;
		String reason;
		String justificationRef;

		Row(String id, String farmerId, String staffId, DisbursementMethod method, BigDecimal amount, LocalDate date,
				DisbursementFrequency frequency, DisbursementStatus status, String reversalOf) {
			this.id = id;
			this.farmerId = farmerId;
			this.staffId = staffId;
			this.method = method;
			this.amount = amount;
			this.date = date;
			this.frequency = frequency;
			this.status = status;
			this.reversalOf = reversalOf;
		}

		Row copy() {
			Row copy = new Row(id, farmerId, staffId, method, amount, date, frequency, status, reversalOf);
			copy.fileRef = fileRef;
			copy.reason = reason;
			copy.justificationRef = justificationRef;
			return copy;
		}

		Disbursement toRecord() {
			return new Disbursement(id, farmerId, staffId, method, amount, date, frequency, status, reversalOf);
		}
	}

	/** The table, with the compare-and-set updates and the unique reversal index of DisbursementRepository's SQL. */
	static final class Repository extends DisbursementRepository {

		private Map<String, Row> rows = new LinkedHashMap<>();
		private final Set<String> knownFarmers;
		private int sequence;

		Repository(Set<String> knownFarmers) {
			super(null);
			this.knownFarmers = knownFarmers;
		}

		Map<String, Row> rows() {
			return rows;
		}

		Map<String, Row> snapshot() {
			Map<String, Row> copy = new LinkedHashMap<>();
			rows.forEach((id, row) -> copy.put(id, row.copy()));
			return copy;
		}

		void restore(Map<String, Row> snapshot) {
			rows = snapshot;
		}

		@Override
		public String insert(CallerScope scope, NewDisbursement d) {
			if (!knownFarmers.contains(d.farmerId())) {
				throw new ResourceNotFoundException();
			}
			String id = "D" + (++sequence);
			rows.put(id, new Row(id, d.farmerId(), d.initiatingStaffId(), d.method(), d.amount(), d.date(),
					d.frequencyContext(), DisbursementStatus.INITIATED, null));
			return id;
		}

		@Override
		public Optional<Disbursement> findById(CallerScope scope, String disbursementId) {
			return Optional.ofNullable(rows.get(disbursementId)).map(Row::toRecord);
		}

		@Override
		public int moveToProofUploaded(CallerScope scope, String disbursementId, String fileRef) {
			Row row = rows.get(disbursementId);
			if (row == null || row.status != DisbursementStatus.INITIATED) {
				return 0;
			}
			row.status = DisbursementStatus.PROOF_UPLOADED;
			row.fileRef = fileRef;
			return 1;
		}

		@Override
		public int moveToConfirmed(CallerScope scope, String disbursementId) {
			Row row = rows.get(disbursementId);
			if (row == null || row.status != DisbursementStatus.PROOF_UPLOADED) {
				return 0;
			}
			row.status = DisbursementStatus.CONFIRMED;
			return 1;
		}

		@Override
		public int markDisputed(CallerScope scope, String disbursementId, String reason) {
			Row row = rows.get(disbursementId);
			if (row == null || row.status != DisbursementStatus.CONFIRMED || row.reversalOf != null) {
				return 0;
			}
			row.status = DisbursementStatus.DISPUTED;
			row.reason = reason;
			return 1;
		}

		@Override
		public int insertReversal(CallerScope scope, String originalId, String newId, String approvingStaffId,
				LocalDate date, String justificationRef) {
			Row original = rows.get(originalId);
			if (original == null || !original.status.isDisputedOrFlagged() || original.reversalOf != null) {
				return 0;
			}
			if (findReversalOf(scope, originalId).isPresent()) {
				throw new DisbursementAlreadyReversedException();
			}
			Row reversal = new Row(newId, original.farmerId, approvingStaffId, original.method, original.amount, date,
					original.frequency, DisbursementStatus.CONFIRMED, originalId);
			reversal.justificationRef = justificationRef;
			rows.put(newId, reversal);
			return 1;
		}

		@Override
		public Optional<String> findReversalOf(CallerScope scope, String originalId) {
			return rows.values().stream().filter(r -> originalId.equals(r.reversalOf)).map(r -> r.id).findFirst();
		}
	}

	/** One appended ledger_entry. */
	record Entry(String id, String farmerId, String type, BigDecimal amount, String sourceId,
			BigDecimal resultingBalance) {
	}

	/**
	 * The contract of lockLedger, applyDisbursementDecrease, applyReversalIncrease and wouldGoNegative: a decrease is
	 * refused when the balance is too low; an entry exists once per Disbursement; the Disbursement row must already be
	 * saved in the state the Ledger's Javadoc requires (the SQL's insert-select enforces the same). Also the outside
	 * Intake increase, which the property applies directly.
	 */
	static final class Ledger extends LedgerService {

		private Map<String, BigDecimal> balances = new HashMap<>();
		private List<Entry> entries = new ArrayList<>();
		private final Map<LockedLedger, String> locks = new IdentityHashMap<>();
		private final Set<LockedLedger> consumed = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
		private final Repository repository;
		private int sequence;

		Ledger(Repository repository, Set<String> farmers) {
			super(null, Clock.systemUTC());
			this.repository = repository;
			farmers.forEach(f -> balances.put(f, new BigDecimal("0.00")));
		}

		BigDecimal balance(String farmerId) {
			return balances.get(farmerId);
		}

		List<Entry> entries() {
			return entries;
		}

		Map<String, BigDecimal> balances() {
			return balances;
		}

		Object[] snapshot() {
			return new Object[] { new HashMap<>(balances), new ArrayList<>(entries) };
		}

		@SuppressWarnings("unchecked")
		void restore(Object[] snapshot) {
			balances = (Map<String, BigDecimal>) snapshot[0];
			entries = (List<Entry>) snapshot[1];
		}

		/** An Intake from outside the Disbursement lifecycle (REQ-FUNC-LEDGER.2). */
		void outsideIntake(String farmerId, BigDecimal amount) {
			append(farmerId, "INTAKE_INCREASE", amount, "I" + (++sequence));
		}

		@Override
		public LockedLedger lockLedger(CallerScope scope, String farmerId) {
			if (!balances.containsKey(farmerId)) {
				throw new ResourceNotFoundException();
			}
			LockedLedger locked = Mockito.mock(LockedLedger.class);
			locks.put(locked, farmerId);
			return locked;
		}

		@Override
		public LedgerEntryResult applyDisbursementDecrease(LockedLedger ledger, String disbursementId,
				BigDecimal amount) {
			String farmerId = requireLock(ledger);
			requireId(disbursementId);
			requirePositiveAmount(amount);
			if (amount.compareTo(balances.get(farmerId)) > 0) {
				throw new InsufficientLedgerBalanceException();
			}
			requireNoEntryYet(farmerId, disbursementId);
			Row row = repository.rows().get(disbursementId);
			if (row == null || !row.farmerId.equals(farmerId) || row.status != DisbursementStatus.CONFIRMED
					|| row.reversalOf != null || row.amount.compareTo(amount) != 0) {
				throw new IllegalStateException("Disbursement is not this Farmer's CONFIRMED, non-Reversal Disbursement");
			}
			consumed.add(ledger);
			return append(farmerId, "DISBURSEMENT_DECREASE", amount.negate(), disbursementId);
		}

		@Override
		public LedgerEntryResult applyReversalIncrease(LockedLedger ledger, String reversalDisbursementId,
				BigDecimal amount) {
			String farmerId = requireLock(ledger);
			requireId(reversalDisbursementId);
			requirePositiveAmount(amount);
			requireNoEntryYet(farmerId, reversalDisbursementId);
			Row reversal = repository.rows().get(reversalDisbursementId);
			Row original = reversal == null || reversal.reversalOf == null ? null
					: repository.rows().get(reversal.reversalOf);
			if (reversal == null || original == null || !reversal.farmerId.equals(farmerId)
					|| reversal.status != DisbursementStatus.CONFIRMED || !original.status.isDisputedOrFlagged()
					|| original.amount.compareTo(amount) != 0 || reversal.amount.compareTo(amount) != 0
					|| !hasEntry(original.id, "DISBURSEMENT_DECREASE")) {
				throw new IllegalStateException("Reversal is not this Farmer's valid Reversal of this amount");
			}
			consumed.add(ledger);
			return append(farmerId, "REVERSAL_INCREASE", amount, reversalDisbursementId);
		}

		@Override
		public boolean wouldGoNegative(CallerScope scope, String farmerId, BigDecimal amount) {
			requirePositiveAmount(amount);
			BigDecimal balance = balances.get(farmerId);
			if (balance == null) {
				throw new ResourceNotFoundException();
			}
			return amount.compareTo(balance) > 0;
		}

		private String requireLock(LockedLedger ledger) {
			String farmerId = locks.get(ledger);
			if (farmerId == null || consumed.contains(ledger)) {
				throw new IllegalStateException("Locked ledger was already applied");
			}
			return farmerId;
		}

		private static void requireId(String id) {
			if (id == null || id.isBlank()) {
				throw new IllegalArgumentException("A Disbursement id is required");
			}
		}

		private static void requirePositiveAmount(BigDecimal amount) {
			if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
				throw new IllegalArgumentException("Invalid amount");
			}
		}

		private void requireNoEntryYet(String farmerId, String sourceId) {
			if (entries.stream().anyMatch(e -> e.farmerId().equals(farmerId) && sourceId.equals(e.sourceId()))) {
				throw new IllegalStateException("A Ledger entry already exists for this Disbursement");
			}
		}

		private boolean hasEntry(String sourceId, String type) {
			return entries.stream().anyMatch(e -> sourceId.equals(e.sourceId()) && e.type().equals(type));
		}

		private LedgerEntryResult append(String farmerId, String type, BigDecimal signedAmount, String sourceId) {
			BigDecimal newBalance = balances.get(farmerId).add(signedAmount);
			balances.put(farmerId, newBalance);
			String id = "E" + (++sequence);
			entries.add(new Entry(id, farmerId, type, signedAmount, sourceId, newBalance));
			return new LedgerEntryResult(id, newBalance);
		}
	}

	/** Stores nothing but the set of live references. */
	static final class Storage implements ProofStorage {

		private Set<String> live = new HashSet<>();
		private int sequence;

		Set<String> live() {
			return live;
		}

		Set<String> snapshot() {
			return new HashSet<>(live);
		}

		@Override
		public String save(ProofFileType type, byte[] content) {
			String reference = "ref-" + (++sequence) + ".pdf";
			live.add(reference);
			return reference;
		}

		@Override
		public byte[] read(String reference) {
			throw new UnsupportedOperationException("not needed by the Disbursement service");
		}

		@Override
		public void deleteQuietly(String reference) {
			live.remove(reference);
		}
	}

	/**
	 * A pass-through that also puts the in-memory tables back when the callback throws, which is what a database rollback
	 * does. Without it a refused decrease would leave a row CONFIRMED with no entry, an artefact of the double. Files are
	 * not rolled back: the service deletes them itself, and the property checks that it does.
	 */
	static final class Transactions implements TransactionOperations {

		private final Repository repository;
		private final Ledger ledger;

		Transactions(Repository repository, Ledger ledger) {
			this.repository = repository;
			this.ledger = ledger;
		}

		@Override
		public <T> T execute(TransactionCallback<T> action) throws TransactionException {
			Map<String, Row> rows = repository.snapshot();
			Object[] ledgerState = ledger.snapshot();
			try {
				return action.doInTransaction(new SimpleTransactionStatus());
			}
			catch (Throwable failed) {
				repository.restore(rows);
				ledger.restore(ledgerState);
				throw failed;
			}
		}
	}

	/** The center's cadence is fixed. */
	static final class Centers extends CollectionCenterService {

		private final DisbursementFrequency cadence;

		Centers(DisbursementFrequency cadence) {
			super(null, null, null, null);
			this.cadence = cadence;
		}

		@Override
		public DisbursementFrequency findDisbursementFrequency(CallerScope scope) {
			return cadence;
		}
	}

	/** Bank eligibility per Farmer. */
	static final class Farmers extends FarmerCCService {

		private final Set<String> bankEligible;

		Farmers(Set<String> bankEligible) {
			super(null, Clock.systemUTC(), null);
			this.bankEligible = bankEligible;
		}

		@Override
		public boolean isBankEligible(CallerScope scope, String farmerId) {
			return bankEligible.contains(farmerId);
		}

		/** No Farmer is erased in this double (ADR-0015 D20). */
		@Override
		public void requireNotErased(CallerScope scope, String farmerId) {
		}

		/** Every Farmer exists and no row lock is needed in this sequential double. */
		@Override
		public void lockFarmer(CallerScope scope, String farmerId) {
		}
	}
}
