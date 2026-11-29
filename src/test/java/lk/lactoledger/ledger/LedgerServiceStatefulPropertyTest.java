package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;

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
 * The real LedgerService on an in-memory repository double, driven by random action sequences (SRS 5.7; knowledge_base.md
 * section 6c). After every action: INV-04 the balance is never negative; INV-02 the balance moved only by a successful
 * intake increase, disbursement decrease or reversal increase, by exactly that amount; the balance equals the sum of its
 * entries; at most one entry per source; a refused or read-only action changes nothing. A failed action is rolled
 * back by restoring a snapshot, as a database rollback would. Sequential only: concurrency is covered by the
 * integration tests.
 */
class LedgerServiceStatefulPropertyTest {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-25T00:00:00Z"), ZoneOffset.UTC);
	private static final CallerScope SCOPE = new CenterScope("C1");

	enum IntakeRefusal { DUPLICATE, INELIGIBLE, NULL_AMOUNT, NEGATIVE, THREE_DECIMALS, BLANK_ID }

	enum DecreaseRefusal { DUPLICATE, INELIGIBLE, NULL_AMOUNT, ZERO, NEGATIVE, THREE_DECIMALS, BLANK_ID }

	enum ReversalRefusal { DUPLICATE, INELIGIBLE, ORIGINAL_NOT_DECREASED }

	@Property(tries = 300)
	void reqFuncLedger_givenAnyOrderingOfActions_whenRun_thenBalanceInvariantsHold(
			@ForAll("ledgerActions") ActionSequence<World> actions) {
		actions.withInvariant("INV-02, INV-04", World::checkInvariants).run(new World());
		Statistics.label("outcome").coverage(c -> {
			for (String name : List.of("INTAKE_OK", "INTAKE_ZERO_OK", "DECREASE_FREE_OK", "DECREASE_EXACT_OK",
					"REVERSAL_OK", "DECREASE_OVER_BY_ONE_CENT", "REUSED_LEDGER", "READ_BALANCE", "READ_REPLAY",
					"READ_WOULD_GO_NEGATIVE")) {
				c.check(name).count(n -> n > 0);
			}
			for (IntakeRefusal r : IntakeRefusal.values()) {
				c.check("INTAKE_REFUSED_" + r).count(n -> n > 0);
			}
			for (DecreaseRefusal r : DecreaseRefusal.values()) {
				c.check("DECREASE_REFUSED_" + r).count(n -> n > 0);
			}
			for (ReversalRefusal r : ReversalRefusal.values()) {
				c.check("REVERSAL_REFUSED_" + r).count(n -> n > 0);
			}
		});
	}

	@Provide
	Arbitrary<ActionSequence<World>> ledgerActions() {
		Arbitrary<Integer> farmer = Arbitraries.integers().between(0, 1);
		Arbitrary<Integer> pick = Arbitraries.integers().between(0, 1000);
		Arbitrary<Integer> cents = Arbitraries.integers().between(1, 30000);
		Arbitrary<Action<World>> intake = Combinators.combine(farmer, cents, Arbitraries.of(true, false, false))
				.as((f, c, zero) -> action("intake", w -> true, w -> w.intake(f, zero ? 0 : c)));
		Arbitrary<Action<World>> intakeRefused = Combinators.combine(Arbitraries.of(IntakeRefusal.class), farmer, pick)
				.as((k, f, p) -> action("intakeRefused", w -> k != IntakeRefusal.DUPLICATE || w.hasIntakes(),
						w -> w.refuseIntake(k, f, p)));
		Arbitrary<Action<World>> reused = Combinators.combine(farmer, cents)
				.as((f, c) -> action("reusedLedger", w -> true, w -> w.reusedLedger(f, c)));
		Arbitrary<Action<World>> decrease = Combinators.combine(farmer, pick, Arbitraries.of(true, false))
				.as((f, p, exact) -> action("decrease", w -> w.canDecrease(f), w -> w.decrease(f, p, exact)));
		Arbitrary<Action<World>> over = farmer
				.map(f -> action("decreaseOver", w -> true, w -> w.decreaseOverByOneCent(f)));
		Arbitrary<Action<World>> decreaseRefused = Combinators
				.combine(Arbitraries.of(DecreaseRefusal.class), farmer, pick)
				.as((k, f, p) -> action("decreaseRefused", w -> w.canRefuseDecrease(k, f),
						w -> w.refuseDecrease(k, f, p)));
		Arbitrary<Action<World>> reversal = pick
				.map(p -> action("reversal", World::hasUnreversedDecrease, w -> w.reversal(p)));
		Arbitrary<Action<World>> reversalRefused = Combinators.combine(Arbitraries.of(ReversalRefusal.class), farmer,
				pick).as((k, f, p) -> action("reversalRefused",
						w -> k != ReversalRefusal.DUPLICATE || w.hasReversals(), w -> w.refuseReversal(k, f, p)));
		Arbitrary<Action<World>> reads = Combinators.combine(farmer, cents, Arbitraries.integers().between(0, 2))
				.as((f, c, which) -> action("read", w -> true, w -> w.read(f, c, which)));
		return Arbitraries.sequences(Arbitraries.frequencyOf(Tuple.of(8, intake), Tuple.of(3, intakeRefused),
				Tuple.of(1, reused), Tuple.of(8, decrease), Tuple.of(2, over), Tuple.of(4, decreaseRefused),
				Tuple.of(5, reversal), Tuple.of(3, reversalRefused), Tuple.of(3, reads)));
	}

	private static Action<World> action(String name, Predicate<World> precondition, Consumer<World> body) {
		return new Action<>() {
			@Override
			public boolean precondition(World world) {
				return precondition.test(world);
			}

			@Override
			public World run(World world) {
				body.accept(world);
				return world;
			}

			@Override
			public String toString() {
				return name;
			}
		};
	}

	private static void outcome(String name) {
		Statistics.label("outcome").collect(name);
	}

	private static BigDecimal money(int cents) {
		return BigDecimal.valueOf(cents, 2);
	}

	record Source(String id, String farmerId, BigDecimal amount) {
	}

	static final class World {

		private final List<String> farmers = List.of("F1", "F2");
		private final InMemoryLedgerRepository repository = new InMemoryLedgerRepository();
		private final LedgerService service = new LedgerService(repository, CLOCK);
		private final Map<String, BigDecimal> expected = new HashMap<>();
		private final List<Source> intakes = new ArrayList<>();
		private final List<Source> decreases = new ArrayList<>();
		private final List<Source> reversals = new ArrayList<>();
		private final Set<String> reversedOriginals = new HashSet<>();
		private int next;

		World() {
			farmers.forEach(f -> {
				repository.addFarmer(f);
				expected.put(f, new BigDecimal("0.00"));
			});
		}

		boolean hasIntakes() {
			return !intakes.isEmpty();
		}

		boolean hasReversals() {
			return !reversals.isEmpty();
		}

		boolean hasUnreversedDecrease() {
			return decreases.stream().anyMatch(d -> !reversedOriginals.contains(d.id()));
		}

		boolean canDecrease(int farmerIndex) {
			return repository.balance(farmers.get(farmerIndex)).signum() > 0;
		}

		boolean canRefuseDecrease(DecreaseRefusal kind, int farmerIndex) {
			return switch (kind) {
				case DUPLICATE -> decreases.stream().anyMatch(d -> repository.balance(d.farmerId()).signum() > 0);
				case INELIGIBLE -> canDecrease(farmerIndex);
				default -> true;
			};
		}

		private String newId(String prefix) {
			return prefix + next++;
		}

		private LockedLedger lock(String farmerId) {
			return service.lockLedger(SCOPE, farmerId);
		}

		// -- successful actions ---------------------------------------------------------------------------------

		void intake(int farmerIndex, int cents) {
			String farmer = farmers.get(farmerIndex);
			String id = newId("I");
			BigDecimal amount = money(cents);
			repository.addIntake(id, farmer);
			LedgerEntryResult result = service.applyIntakeIncrease(lock(farmer), id, amount);
			expected.merge(farmer, amount, BigDecimal::add);
			assertThat(result.resultingBalance()).as("returned balance").isEqualByComparingTo(expected.get(farmer));
			intakes.add(new Source(id, farmer, amount));
			outcome(cents == 0 ? "INTAKE_ZERO_OK" : "INTAKE_OK");
		}

		void decrease(int farmerIndex, int pick, boolean exact) {
			String farmer = farmers.get(farmerIndex);
			BigDecimal balance = repository.balance(farmer);
			BigDecimal amount = exact ? balance : money(1 + pick % balance.movePointRight(2).intValueExact());
			String id = newId("D");
			repository.addDisbursement(id, farmer, amount);
			assertThat(service.wouldGoNegative(SCOPE, farmer, amount)).as("wouldGoNegative agrees").isFalse();
			LedgerEntryResult result = service.applyDisbursementDecrease(lock(farmer), id, amount);
			expected.merge(farmer, amount.negate(), BigDecimal::add);
			assertThat(result.resultingBalance()).as("returned balance").isEqualByComparingTo(expected.get(farmer));
			decreases.add(new Source(id, farmer, amount));
			outcome(exact ? "DECREASE_EXACT_OK" : "DECREASE_FREE_OK");
		}

		void reversal(int pick) {
			List<Source> open = decreases.stream().filter(d -> !reversedOriginals.contains(d.id())).toList();
			Source original = open.get(pick % open.size());
			String id = newId("R");
			repository.addReversal(id, original.farmerId(), original.amount(), original.id());
			LedgerEntryResult result = service.applyReversalIncrease(lock(original.farmerId()), id,
					original.amount());
			expected.merge(original.farmerId(), original.amount(), BigDecimal::add);
			assertThat(result.resultingBalance()).as("returned balance")
					.isEqualByComparingTo(expected.get(original.farmerId()));
			reversedOriginals.add(original.id());
			reversals.add(new Source(id, original.farmerId(), original.amount()));
			outcome("REVERSAL_OK");
		}

		/** A second apply with the same LockedLedger is refused; the first apply stands. */
		void reusedLedger(int farmerIndex, int cents) {
			String farmer = farmers.get(farmerIndex);
			String first = newId("I");
			String second = newId("I");
			repository.addIntake(first, farmer);
			repository.addIntake(second, farmer);
			LockedLedger locked = lock(farmer);
			service.applyIntakeIncrease(locked, first, money(cents));
			expected.merge(farmer, money(cents), BigDecimal::add);
			intakes.add(new Source(first, farmer, money(cents)));
			InMemoryLedgerRepository.Snapshot before = repository.snapshot();
			Throwable thrown = catchThrowable(() -> service.applyIntakeIncrease(locked, second, money(cents)));
			assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessage("Locked ledger was already applied");
			assertUnchanged(before);
			outcome("REUSED_LEDGER");
		}

		void decreaseOverByOneCent(int farmerIndex) {
			String farmer = farmers.get(farmerIndex);
			BigDecimal amount = repository.balance(farmer).add(new BigDecimal("0.01"));
			String id = newId("D");
			repository.addDisbursement(id, farmer, amount);
			InMemoryLedgerRepository.Snapshot before = repository.snapshot();
			assertThat(service.wouldGoNegative(SCOPE, farmer, amount)).as("wouldGoNegative agrees").isTrue();
			Throwable thrown = catchThrowable(() -> service.applyDisbursementDecrease(lock(farmer), id, amount));
			assertThat(thrown).isInstanceOf(InsufficientLedgerBalanceException.class);
			assertUnchanged(before);
			repository.restore(before);
			outcome("DECREASE_OVER_BY_ONE_CENT");
		}

		// -- refused actions: nothing may change ------------------------------------------------------------------

		void refuseIntake(IntakeRefusal kind, int farmerIndex, int pick) {
			String farmer = farmers.get(farmerIndex);
			String id = newId("I");
			repository.addIntake(id, farmer);
			String sourceId = id;
			BigDecimal amount = new BigDecimal("1.00");
			String message = null;
			Class<? extends Throwable> type = IllegalArgumentException.class;
			switch (kind) {
				case DUPLICATE -> {
					Source existing = intakes.get(pick % intakes.size());
					farmer = existing.farmerId();
					sourceId = existing.id();
					type = IllegalStateException.class;
					message = LedgerService.DUPLICATE_INTAKE;
				}
				case INELIGIBLE -> {
					sourceId = newId("GHOST");
					type = IllegalStateException.class;
					message = LedgerService.INTAKE_NOT_FOR_FARMER;
				}
				case NULL_AMOUNT -> amount = null;
				case NEGATIVE -> amount = new BigDecimal("-0.01");
				case THREE_DECIMALS -> amount = new BigDecimal("1.001");
				case BLANK_ID -> sourceId = " ";
			}
			String finalFarmer = farmer;
			String finalId = sourceId;
			BigDecimal finalAmount = amount;
			InMemoryLedgerRepository.Snapshot before = repository.snapshot();
			Throwable thrown = catchThrowable(
					() -> service.applyIntakeIncrease(lock(finalFarmer), finalId, finalAmount));
			assertRefusal(thrown, type, message, kind == IntakeRefusal.INELIGIBLE, before);
			outcome("INTAKE_REFUSED_" + kind);
		}

		void refuseDecrease(DecreaseRefusal kind, int farmerIndex, int pick) {
			String farmer = farmers.get(farmerIndex);
			String id = newId("D");
			BigDecimal amount = new BigDecimal("1.00");
			repository.addDisbursement(id, farmer, amount);
			String sourceId = id;
			String message = null;
			Class<? extends Throwable> type = IllegalArgumentException.class;
			switch (kind) {
				case DUPLICATE -> {
					List<Source> usable = decreases.stream()
							.filter(d -> repository.balance(d.farmerId()).signum() > 0).toList();
					Source existing = usable.get(pick % usable.size());
					farmer = existing.farmerId();
					sourceId = existing.id();
					amount = new BigDecimal("0.01");
					type = IllegalStateException.class;
					message = LedgerService.DUPLICATE_DISBURSEMENT;
				}
				case INELIGIBLE -> {
					sourceId = newId("GHOST");
					amount = new BigDecimal("0.01");
					type = IllegalStateException.class;
					message = LedgerService.DISBURSEMENT_NOT_CONFIRMED_FOR_FARMER;
				}
				case NULL_AMOUNT -> amount = null;
				case ZERO -> amount = new BigDecimal("0.00");
				case NEGATIVE -> amount = new BigDecimal("-1.00");
				case THREE_DECIMALS -> amount = new BigDecimal("1.001");
				case BLANK_ID -> sourceId = "";
			}
			String finalFarmer = farmer;
			String finalId = sourceId;
			BigDecimal finalAmount = amount;
			InMemoryLedgerRepository.Snapshot before = repository.snapshot();
			Throwable thrown = catchThrowable(
					() -> service.applyDisbursementDecrease(lock(finalFarmer), finalId, finalAmount));
			assertRefusal(thrown, type, message, kind == DecreaseRefusal.INELIGIBLE, before);
			outcome("DECREASE_REFUSED_" + kind);
		}

		void refuseReversal(ReversalRefusal kind, int farmerIndex, int pick) {
			String farmer = farmers.get(farmerIndex);
			BigDecimal amount = new BigDecimal("1.00");
			String sourceId;
			String message;
			switch (kind) {
				case DUPLICATE -> {
					Source existing = reversals.get(pick % reversals.size());
					farmer = existing.farmerId();
					sourceId = existing.id();
					amount = existing.amount();
					message = LedgerService.DUPLICATE_DISBURSEMENT;
				}
				case INELIGIBLE -> {
					sourceId = newId("GHOST");
					message = LedgerService.REVERSAL_NOT_VALID_FOR_FARMER;
				}
				default -> {
					sourceId = newId("R");
					repository.addReversal(sourceId, farmer, amount, "never-decreased");
					message = LedgerService.REVERSAL_NOT_VALID_FOR_FARMER;
				}
			}
			String finalFarmer = farmer;
			String finalId = sourceId;
			BigDecimal finalAmount = amount;
			InMemoryLedgerRepository.Snapshot before = repository.snapshot();
			Throwable thrown = catchThrowable(
					() -> service.applyReversalIncrease(lock(finalFarmer), finalId, finalAmount));
			assertRefusal(thrown, IllegalStateException.class, message, kind != ReversalRefusal.DUPLICATE, before);
			outcome("REVERSAL_REFUSED_" + kind);
		}

		/**
		 * The refusal type and message are right. A refusal found before the first write leaves the repository untouched;
		 * a refusal found by the insert (0 rows) has already written the balance, which the rollback undoes.
		 */
		private void assertRefusal(Throwable thrown, Class<? extends Throwable> type, String message,
				boolean afterWrite, InMemoryLedgerRepository.Snapshot before) {
			assertThat(thrown).isInstanceOf(type);
			if (message != null) {
				assertThat(thrown).hasMessage(message);
			}
			if (!afterWrite) {
				assertUnchanged(before);
			}
			repository.restore(before);
		}

		private void assertUnchanged(InMemoryLedgerRepository.Snapshot before) {
			assertThat(repository.snapshot()).as("a refused action changes nothing").isEqualTo(before);
		}

		// -- read-only actions -------------------------------------------------------------------------------------

		void read(int farmerIndex, int cents, int which) {
			String farmer = farmers.get(farmerIndex);
			InMemoryLedgerRepository.Snapshot before = repository.snapshot();
			switch (which) {
				case 0 -> {
					assertThat(service.getBalance(SCOPE, farmer).balance()).isEqualByComparingTo(expected.get(farmer));
					outcome("READ_BALANCE");
				}
				case 1 -> {
					LedgerAudit audit = service.replayBalance(SCOPE, farmer);
					assertThat(audit.consistent()).isTrue();
					assertThat(audit.replayedBalance()).isEqualByComparingTo(expected.get(farmer));
					assertThat(audit.storedBalance()).isEqualByComparingTo(expected.get(farmer));
					outcome("READ_REPLAY");
				}
				default -> {
					BigDecimal amount = money(cents);
					assertThat(service.wouldGoNegative(SCOPE, farmer, amount)).isEqualTo(amount.compareTo(expected.get(farmer)) > 0);
					outcome("READ_WOULD_GO_NEGATIVE");
				}
			}
			assertUnchanged(before);
		}

		// -- the invariants, checked after every action ----------------------------------------------------------------

		void checkInvariants() {
			Set<String> sources = new HashSet<>();
			for (String farmer : farmers) {
				BigDecimal balance = repository.balance(farmer);
				assertThat(balance.signum()).as("INV-04 balance of %s", farmer).isGreaterThanOrEqualTo(0);
				assertThat(balance).as("INV-02 balance moved only by successful events").isEqualByComparingTo(expected.get(farmer));
				BigDecimal sum = repository.entries().stream().filter(e -> e.farmerId().equals(farmer))
						.map(InMemoryLedgerRepository.Entry::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
				assertThat(sum).as("balance equals the sum of its entries").isEqualByComparingTo(balance);
			}
			for (InMemoryLedgerRepository.Entry entry : repository.entries()) {
				assertThat(entry.resultingBalance().signum()).as("INV-04 at every entry").isGreaterThanOrEqualTo(0);
				String source = entry.intakeId() != null ? "intake:" + entry.intakeId()
						: "disbursement:" + entry.disbursementId();
				assertThat(sources.add(source)).as("at most one entry per source %s", source).isTrue();
			}
		}
	}
}
