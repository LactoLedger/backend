package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.disbursement.InMemoryDisbursementDoubles.Centers;
import lk.lactoledger.disbursement.InMemoryDisbursementDoubles.Entry;
import lk.lactoledger.disbursement.InMemoryDisbursementDoubles.Farmers;
import lk.lactoledger.disbursement.InMemoryDisbursementDoubles.Ledger;
import lk.lactoledger.disbursement.InMemoryDisbursementDoubles.Repository;
import lk.lactoledger.disbursement.InMemoryDisbursementDoubles.Row;
import lk.lactoledger.disbursement.InMemoryDisbursementDoubles.Storage;
import lk.lactoledger.disbursement.InMemoryDisbursementDoubles.Transactions;
import lk.lactoledger.ledger.InsufficientLedgerBalanceException;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;
import net.jqwik.api.stateful.Action;
import net.jqwik.api.stateful.ActionSequence;
import net.jqwik.api.statistics.Statistics;

/**
 * Stateful property over arbitrary orderings of Disbursement actions (REQ-FUNC-DISB.3 to .9; INV-04, INV-05, INV-07,
 * INV-08; ADR-0013 D6), with jqwik's {@link ActionSequence}. It drives the REAL {@link DisbursementService},
 * {@link DisbursementStatus} and {@link ProofFileValidator}. Everything else is an in-memory double from
 * {@link InMemoryDisbursementDoubles}: the repository, the Ledger, the storage, the collaborators and a transaction
 * double that rolls the in-memory tables back when the callback throws. No Spring context, no Docker.
 * <p>
 * Each action predicts its own outcome from a small reference model kept beside the service (which exception, in which
 * order, or success and by how much the balance moves) and compares it with what the service did. After EVERY action the
 * invariants are checked: the balance is never negative (INV-04); it moved only for an outside Intake, a successful upload
 * (by exactly the amount) or a successful reversal (by exactly the original amount), never for a create, a failed action,
 * a flag, or any INITIATED or PROOF_UPLOADED state, and no row ever rests in PROOF_UPLOADED (INV-05); one decrease entry per
 * Disbursement at most, one increase entry per Reversal, one Reversal per original, a Reversal row is never flagged or
 * reversed, and after a reversal of D the balance equals the balance before D's decrease plus the net of the unrelated
 * events since (INV-07); every row's core fields stay as created, no row disappears and statuses only move forward
 * (INV-08). The stored-file set must match the rows, so a failed action must have deleted its file.
 * <p>
 * LIMITS: this proves the SERVICE's use of the Ledger contract and its ordering of checks, not the SQL. The doubles model
 * the contract of lockLedger, applyDisbursementDecrease, applyReversalIncrease and wouldGoNegative in plain BigDecimal
 * arithmetic, including "a decrease refuses a balance too low" and "an entry exists once per Disbursement"; they do not
 * model row locks, concurrent callers, the real transaction manager, SQL, foreign keys or file encryption. The
 * integration and concurrency tests cover those. jqwik prints its seed on failure; do not suppress it.
 * Traceability (SRS Appendix F): TC-WB-DISB-05, TC-WB-DISB-07.
 */
class DisbursementLifecycleStatefulPropertyTest {

	private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
	private static final long MAX_PROOF_BYTES = 1024;
	private static final DisbursementFrequency CADENCE = DisbursementFrequency.MONTHLY;
	private static final LocalDate CREATE_DATE = LocalDate.of(2026, 10, 24);
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-25T00:00:00Z"), ZoneOffset.UTC);

	@Property(tries = 400)
	void reqFuncDisb_givenAnyOrderingOfActions_whenRun_thenLedgerAndLifecycleInvariantsHold(
			@ForAll("lifecycleActions") ActionSequence<World> actions) {
		actions.withInvariant("INV-04, INV-05, INV-07, INV-08", World::checkInvariants).run(new World());
		Statistics.label("outcome").coverage(c -> {
			for (String end : List.of("create", "upload", "flag", "reverse")) {
				c.check(end + ":ok").count(n -> n > 0);
				c.check(end + ":refused").count(n -> n > 0);
			}
		});
	}

	// ---- the actions -------------------------------------------------------------------------------------------

	enum AmountKind { VALID, ZERO, NEGATIVE, THREE_DECIMALS, TOO_BIG, NULL }

	enum ProofKind { VALID, EMPTY, TEXT, OVERSIZE, MISSING }

	enum ReasonKind { VALID, BLANK, NULL, TOO_LONG }

	@Provide
	Arbitrary<ActionSequence<World>> lifecycleActions() {
		return Arbitraries.sequences(Arbitraries.frequencyOf(Tuple.of(5, create(false)), Tuple.of(1, create(true)),
				Tuple.of(6, upload(Arbitraries.just(ProofKind.VALID))), Tuple.of(2, upload(proofKinds())),
				Tuple.of(5, flag()), Tuple.of(7, reverse()), Tuple.of(2, intake())));
	}

	private static Arbitrary<Action<World>> create(boolean correcting) {
		Arbitrary<Integer> farmer = Arbitraries.integers().between(0, 1);
		Arbitrary<DisbursementMethod> method = Arbitraries.of(DisbursementMethod.class);
		Arbitrary<AmountKind> kind = Arbitraries.frequencyOf(Tuple.of(12, Arbitraries.just(AmountKind.VALID)),
				Tuple.of(1, Arbitraries.of(AmountKind.ZERO, AmountKind.NEGATIVE, AmountKind.THREE_DECIMALS,
						AmountKind.TOO_BIG, AmountKind.NULL)));
		Arbitrary<BigDecimal> amount = Arbitraries.integers().between(1, 15000).map(cents -> BigDecimal.valueOf(cents, 2));
		Arbitrary<Boolean> cadenceOk = Arbitraries.frequencyOf(Tuple.of(12, Arbitraries.just(true)),
				Tuple.of(1, Arbitraries.just(false)));
		return Combinators.combine(farmer, method, kind, amount, cadenceOk).as((f, m, k, a, c) -> action(
				correcting ? "createCorrecting" : "create", w -> true, w -> w.create(correcting, f, m, k, a, c)));
	}

	private static Arbitrary<ProofKind> proofKinds() {
		return Arbitraries.of(ProofKind.EMPTY, ProofKind.TEXT, ProofKind.OVERSIZE, ProofKind.MISSING, ProofKind.VALID);
	}

	private static Arbitrary<Action<World>> upload(Arbitrary<ProofKind> kind) {
		return Combinators.combine(Arbitraries.integers().between(0, 1000), kind).as((pick, k) -> action("upload",
				World::hasRows, w -> w.upload(pick, k)));
	}

	private static Arbitrary<Action<World>> flag() {
		Arbitrary<ReasonKind> reason = Arbitraries.frequencyOf(Tuple.of(8, Arbitraries.just(ReasonKind.VALID)),
				Tuple.of(1, Arbitraries.of(ReasonKind.BLANK, ReasonKind.NULL, ReasonKind.TOO_LONG)));
		return Combinators.combine(Arbitraries.integers().between(0, 1000), reason).as((pick, r) -> action("flag",
				World::hasRows, w -> w.flag(pick, r)));
	}

	private static Arbitrary<Action<World>> reverse() {
		Arbitrary<ReasonKind> reason = Arbitraries.frequencyOf(Tuple.of(8, Arbitraries.just(ReasonKind.VALID)),
				Tuple.of(1, Arbitraries.of(ReasonKind.BLANK, ReasonKind.NULL)));
		Arbitrary<ProofKind> justification = Arbitraries.frequencyOf(Tuple.of(8, Arbitraries.just(ProofKind.VALID)),
				Tuple.of(1, Arbitraries.of(ProofKind.EMPTY, ProofKind.MISSING, ProofKind.TEXT)));
		return Combinators.combine(Arbitraries.integers().between(0, 1000), reason, justification).as(
				(pick, r, j) -> action("reverse", World::hasRows, w -> w.reverse(pick, r, j)));
	}

	private static Arbitrary<Action<World>> intake() {
		return Combinators.combine(Arbitraries.integers().between(0, 1), Arbitraries.integers().between(100, 30000))
				.as((f, cents) -> action("intake", w -> true, w -> w.intake(f, BigDecimal.valueOf(cents, 2))));
	}

	private static Action<World> action(String name, java.util.function.Predicate<World> precondition,
			java.util.function.Consumer<World> body) {
		return new Action<>() {
			@Override
			public boolean precondition(World world) {
				return precondition.test(world);
			}

			@Override
			public World run(World world) {
				Statistics.label("action").collect(name);
				body.accept(world);
				return world;
			}

			@Override
			public String toString() {
				return name;
			}
		};
	}

	// ---- the world: the real service on in-memory doubles, plus a small reference model ---------------------------

	/** What the model expects of one row. */
	static final class Ref {
		final String id;
		final String farmerId;
		final BigDecimal amount;
		final DisbursementMethod method;
		final LocalDate date;
		final String staffId;
		final String reversalOf;
		DisbursementStatus status;
		int rank;

		Ref(String id, String farmerId, BigDecimal amount, DisbursementMethod method, LocalDate date, String staffId,
				String reversalOf, DisbursementStatus status) {
			this.id = id;
			this.farmerId = farmerId;
			this.amount = amount;
			this.method = method;
			this.date = date;
			this.staffId = staffId;
			this.reversalOf = reversalOf;
			this.status = status;
		}
	}

	/** The balance before a Disbursement's decrease, and the net of unrelated events since. */
	static final class Decrease {
		final String id;
		final String farmerId;
		final BigDecimal amount;
		final BigDecimal before;
		BigDecimal net = BigDecimal.ZERO;

		Decrease(String id, String farmerId, BigDecimal amount, BigDecimal before) {
			this.id = id;
			this.farmerId = farmerId;
			this.amount = amount;
			this.before = before;
		}
	}

	static final class World {

		private static final String STAFF = "staff-1";
		private final List<String> farmers = List.of("F1", "F2");
		private final Set<String> bankEligible = Set.of("F1");
		private final CallerScope scope = new CenterScope("C1");
		private final Repository repository = new Repository(Set.copyOf(farmers));
		private final Ledger ledger = new Ledger(repository, Set.copyOf(farmers));
		private final Storage storage = new Storage();
		private final DisbursementService service = new DisbursementService(new Centers(CADENCE),
				new Farmers(bankEligible), ledger, repository, storage,
				new ProofFileValidator(new ProofStorageProperties("unused-dir", KEY, MAX_PROOF_BYTES)),
				new Transactions(repository, ledger), CLOCK);
		private final Map<String, Ref> refs = new LinkedHashMap<>();
		private final Map<String, BigDecimal> expected = new HashMap<>();
		private final Map<String, Decrease> decreases = new LinkedHashMap<>();

		World() {
			farmers.forEach(f -> expected.put(f, new BigDecimal("0.00")));
			// Both Farmers start with a delivered Intake, so a create is often accepted.
			intake(0, new BigDecimal("300.00"));
			intake(1, new BigDecimal("300.00"));
		}

		boolean hasRows() {
			return !refs.isEmpty();
		}

		private Ref pick(int index) {
			return new ArrayList<>(refs.values()).get(index % refs.size());
		}

		private BigDecimal balanceOf(String farmerId) {
			return ledger.balance(farmerId);
		}

		/** An event that moves a Farmer's balance: the model's expected balance and every other decrease's net move. */
		private void event(String farmerId, BigDecimal delta, String subjectId) {
			expected.merge(farmerId, delta, BigDecimal::add);
			decreases.values().stream().filter(d -> d.farmerId.equals(farmerId) && !d.id.equals(subjectId))
					.forEach(d -> d.net = d.net.add(delta));
		}

		private static void outcome(String name, boolean ok) {
			Statistics.label("outcome").collect(name + (ok ? ":ok" : ":refused"));
		}

		// -- create / create a correcting Disbursement --------------------------------------------------------------

		void create(boolean correcting, int farmerIndex, DisbursementMethod method, AmountKind kind, BigDecimal valid,
				boolean cadenceOk) {
			String farmer = farmers.get(farmerIndex);
			BigDecimal amount = switch (kind) {
				case VALID -> valid;
				case ZERO -> new BigDecimal("0.00");
				case NEGATIVE -> valid.negate();
				case THREE_DECIMALS -> new BigDecimal("1.001");
				case TOO_BIG -> new BigDecimal("12345678901234.00");
				case NULL -> null;
			};
			DisbursementFrequency frequency = cadenceOk ? CADENCE : DisbursementFrequency.WEEKLY;
			DisbursementRequest request = new DisbursementRequest(farmer, method, amount, CREATE_DATE, frequency);
			// Fixed order: shape, cadence, bank eligibility (BANK only), the Invariant 4 pre-check.
			Class<? extends Exception> refusal = null;
			if (kind != AmountKind.VALID || !cadenceOk) {
				refusal = InvalidRequestException.class;
			}
			else if (method == DisbursementMethod.BANK && !bankEligible.contains(farmer)) {
				refusal = FarmerNotBankEligibleException.class;
			}
			else if (valid.compareTo(balanceOf(farmer)) > 0) {
				refusal = InsufficientLedgerBalanceException.class;
			}
			if (refusal != null) {
				assertThatThrownBy(() -> run(correcting, request)).isInstanceOf(refusal);
				outcome("create", false);
				return;
			}
			DisbursementResponse response = run(correcting, request);
			assertThat(response.status()).isEqualTo(DisbursementStatus.INITIATED);
			refs.put(response.disbursementId(), new Ref(response.disbursementId(), farmer, valid, method, CREATE_DATE,
					STAFF, null, DisbursementStatus.INITIATED));
			outcome("create", true);
		}

		private DisbursementResponse run(boolean correcting, DisbursementRequest request) {
			return correcting ? service.createCorrectingDisbursement(scope, STAFF, request)
					: service.createDisbursement(scope, STAFF, request);
		}

		// -- upload a Proof of Payment (valid, invalid, again) ---------------------------------------------------------

		void upload(int index, ProofKind kind) {
			Ref ref = pick(index);
			Class<? extends Exception> refusal = null;
			if (ref.status != DisbursementStatus.INITIATED) {
				refusal = DisbursementNotAwaitingProofException.class;
			}
			else if (kind != ProofKind.VALID) {
				refusal = InvalidProofOfPaymentException.class;
			}
			else if (ref.amount.compareTo(balanceOf(ref.farmerId)) > 0) {
				refusal = InsufficientLedgerBalanceException.class;
			}
			if (refusal != null) {
				assertThatThrownBy(() -> service.uploadProofOfPayment(scope, ref.id, proof(kind)))
						.isInstanceOf(refusal);
				outcome("upload", false);
				return;
			}
			DisbursementResponse response = service.uploadProofOfPayment(scope, ref.id, proof(kind));
			assertThat(response.status()).isEqualTo(DisbursementStatus.CONFIRMED);
			BigDecimal before = expected.get(ref.farmerId);
			event(ref.farmerId, ref.amount.negate(), ref.id);
			decreases.put(ref.id, new Decrease(ref.id, ref.farmerId, ref.amount, before));
			ref.status = DisbursementStatus.CONFIRMED;
			outcome("upload", true);
		}

		// -- flag (valid, again, wrong state) -----------------------------------------------------------------------

		void flag(int index, ReasonKind reasonKind) {
			Ref ref = pick(index);
			FlagRequest request = new FlagRequest(reason(reasonKind));
			Class<? extends Exception> refusal = null;
			if (ref.reversalOf != null || ref.status != DisbursementStatus.CONFIRMED) {
				refusal = DisbursementNotFlaggableException.class;
			}
			else if (reasonKind != ReasonKind.VALID) {
				refusal = InvalidRequestException.class;
			}
			if (refusal != null) {
				assertThatThrownBy(() -> service.flagDisbursement(scope, ref.id, request)).isInstanceOf(refusal);
				outcome("flag", false);
				return;
			}
			assertThat(service.flagDisbursement(scope, ref.id, request).status()).isEqualTo(DisbursementStatus.DISPUTED);
			ref.status = DisbursementStatus.DISPUTED;
			outcome("flag", true);
		}

		// -- reverse (valid, again, wrong state, invalid reason or justification) --------------------------------------

		void reverse(int index, ReasonKind reasonKind, ProofKind justificationKind) {
			Ref original = pick(index);
			String reason = reason(reasonKind);
			boolean alreadyReversed = refs.values().stream().anyMatch(r -> original.id.equals(r.reversalOf));
			Class<? extends Exception> refusal = null;
			if (original.status != DisbursementStatus.DISPUTED) {
				refusal = DisbursementNotFlaggedException.class;
			}
			else if (reasonKind != ReasonKind.VALID) {
				refusal = InvalidRequestException.class;
			}
			else if (justificationKind != ProofKind.VALID) {
				refusal = InvalidJustificationException.class;
			}
			else if (alreadyReversed) {
				refusal = DisbursementAlreadyReversedException.class;
			}
			if (refusal != null) {
				assertThatThrownBy(() -> service.createReversal(scope, STAFF, original.id, reason,
						proof(justificationKind))).isInstanceOf(refusal);
				outcome("reverse", false);
				return;
			}
			ReversalResponse response = service.createReversal(scope, STAFF, original.id, reason,
					proof(justificationKind));
			assertThat(response.status()).isEqualTo(DisbursementStatus.CONFIRMED);
			assertThat(response.reversalOfDisbursementId()).isEqualTo(original.id);
			refs.put(response.disbursementId(), new Ref(response.disbursementId(), original.farmerId, original.amount,
					original.method, LocalDate.now(CLOCK), STAFF, original.id, DisbursementStatus.CONFIRMED));
			event(original.farmerId, original.amount, original.id);
			outcome("reverse", true);
		}

		// -- an Intake from outside the lifecycle ----------------------------------------------------------------------

		void intake(int farmerIndex, BigDecimal amount) {
			String farmer = farmers.get(farmerIndex);
			ledger.outsideIntake(farmer, amount);
			event(farmer, amount, null);
			outcome("intake", true);
		}

		// -- inputs --------------------------------------------------------------------------------------------------

		private static ProofUpload proof(ProofKind kind) {
			byte[] pdf = DisbursementTestSupport.PDF_TEXT.getBytes(StandardCharsets.UTF_8);
			return switch (kind) {
				case VALID -> new ProofUpload(pdf.length, new ByteArrayInputStream(pdf));
				case EMPTY -> new ProofUpload(0, new ByteArrayInputStream(new byte[0]));
				case TEXT -> new ProofUpload(14, new ByteArrayInputStream("just some text".getBytes(StandardCharsets.UTF_8)));
				case OVERSIZE -> {
					byte[] big = new byte[(int) MAX_PROOF_BYTES + 1];
					System.arraycopy(pdf, 0, big, 0, pdf.length);
					yield new ProofUpload(big.length, new ByteArrayInputStream(big));
				}
				case MISSING -> null;
			};
		}

		private static String reason(ReasonKind kind) {
			return switch (kind) {
				case VALID -> "Wrong amount";
				case BLANK -> "   ";
				case NULL -> null;
				case TOO_LONG -> "x".repeat(DisbursementService.MAX_REASON_CHARACTERS + 1);
			};
		}

		// -- the invariants, checked after every action --------------------------------------------------------------

		void checkInvariants() {
			checkLedger();
			checkRows();
			checkEntries();
			checkReversals();
			checkInvariant7Balance();
			checkStoredFiles();
		}

		/** INV-04 and INV-05: never negative; moved only by the events the model recorded; history adds up. */
		private void checkLedger() {
			for (String farmer : farmers) {
				BigDecimal balance = balanceOf(farmer);
				assertThat(balance.signum()).as("INV-04 balance of %s", farmer).isGreaterThanOrEqualTo(0);
				assertThat(balance).as("INV-05 balance moved only by recorded events").isEqualByComparingTo(expected.get(farmer));
				BigDecimal replay = ledger.entries().stream().filter(e -> e.farmerId().equals(farmer))
						.map(Entry::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
				assertThat(replay).as("balance equals the sum of its entries").isEqualByComparingTo(balance);
			}
			ledger.entries().forEach(e -> assertThat(e.resultingBalance().signum()).as("INV-04 at every entry")
					.isGreaterThanOrEqualTo(0));
		}

		/** INV-08 and INV-05: nothing disappears or changes core fields; statuses only move forward; none rests in PROOF_UPLOADED. */
		private void checkRows() {
			assertThat(repository.rows().keySet()).as("INV-08 no row disappears and none appears unseen")
					.containsExactlyInAnyOrderElementsOf(refs.keySet());
			for (Ref ref : refs.values()) {
				Row row = repository.rows().get(ref.id);
				assertThat(row.farmerId).isEqualTo(ref.farmerId);
				assertThat(row.amount).isEqualByComparingTo(ref.amount);
				assertThat(row.method).isEqualTo(ref.method);
				assertThat(row.date).isEqualTo(ref.date);
				assertThat(row.staffId).isEqualTo(ref.staffId);
				assertThat(row.frequency).isEqualTo(CADENCE);
				assertThat(row.reversalOf).isEqualTo(ref.reversalOf);
				assertThat(row.status).as("status of a row").isEqualTo(ref.status);
				assertThat(row.status).as("INV-05 PROOF_UPLOADED is never left standing")
						.isNotEqualTo(DisbursementStatus.PROOF_UPLOADED);
				assertThat(row.status.ordinal()).as("statuses only move forward").isGreaterThanOrEqualTo(ref.rank);
				ref.rank = row.status.ordinal();
			}
		}

		/** INV-05 and INV-07: the entries match the rows exactly, one per Disbursement and one per Reversal. */
		private void checkEntries() {
			Map<String, List<Entry>> bySource = new HashMap<>();
			ledger.entries().stream().filter(e -> !e.type().equals("INTAKE_INCREASE"))
					.forEach(e -> bySource.computeIfAbsent(e.sourceId(), k -> new ArrayList<>()).add(e));
			assertThat(bySource.keySet()).as("every non-Intake entry belongs to a known row").isSubsetOf(refs.keySet());
			for (Ref ref : refs.values()) {
				List<Entry> entries = bySource.getOrDefault(ref.id, List.of());
				if (ref.reversalOf != null) {
					assertThat(entries).as("one increase entry per Reversal").hasSize(1);
					assertThat(entries.get(0).type()).isEqualTo("REVERSAL_INCREASE");
					assertThat(entries.get(0).amount()).isEqualByComparingTo(ref.amount);
				}
				else if (ref.status == DisbursementStatus.INITIATED) {
					assertThat(entries).as("INV-05 an INITIATED Disbursement has no entry").isEmpty();
				}
				else {
					assertThat(entries).as("one decrease entry per confirmed Disbursement").hasSize(1);
					assertThat(entries.get(0).type()).isEqualTo("DISBURSEMENT_DECREASE");
					assertThat(entries.get(0).amount()).isEqualByComparingTo(ref.amount.negate());
				}
			}
		}

		/** INV-07: at most one Reversal per original, only of a DISPUTED original; a Reversal is never flagged or reversed. */
		private void checkReversals() {
			Map<String, Integer> perOriginal = new HashMap<>();
			for (Ref ref : refs.values()) {
				if (ref.reversalOf == null) {
					continue;
				}
				Ref original = refs.get(ref.reversalOf);
				assertThat(original.reversalOf).as("a Reversal is never reversed").isNull();
				assertThat(original.status).isEqualTo(DisbursementStatus.DISPUTED);
				assertThat(ref.status).as("a Reversal row stays CONFIRMED, never flagged").isEqualTo(DisbursementStatus.CONFIRMED);
				perOriginal.merge(ref.reversalOf, 1, Integer::sum);
			}
			assertThat(perOriginal.values()).as("at most one Reversal per original").allMatch(n -> n == 1);
		}

		/** INV-07: balance = balance before D's decrease, minus D, plus the net of unrelated events, plus D back if reversed. */
		private void checkInvariant7Balance() {
			for (Decrease d : decreases.values()) {
				boolean reversed = refs.values().stream().anyMatch(r -> d.id.equals(r.reversalOf));
				BigDecimal expectedBalance = d.before.subtract(d.amount).add(d.net).add(reversed ? d.amount : BigDecimal.ZERO);
				assertThat(balanceOf(d.farmerId)).as("INV-07 balance relation for a decreased Disbursement")
						.isEqualByComparingTo(expectedBalance);
			}
		}

		/** One stored file per confirmed original and per Reversal: a failed action must have deleted its file. */
		private void checkStoredFiles() {
			long expectedFiles = refs.values().stream().filter(r -> r.reversalOf != null
					|| r.status == DisbursementStatus.CONFIRMED || r.status == DisbursementStatus.DISPUTED).count();
			assertThat((long) storage.live().size()).as("stored files match the rows").isEqualTo(expectedFiles);
		}
	}
}
