package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lk.lactoledger.intake.MilkIntakeRecordedEvent;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * INV-03 (exactly one SMS Receipt per Intake) as a property over random sequential deliveries (knowledge_base.md 6c). The
 * real NotificationService runs on an in-memory SmsReceiptRepository and a fake SmsDispatchPolicy; the listener is called
 * directly, with repeated intake ids and a gateway that succeeds, fails or throws. Each distinct intake gets exactly one
 * dispatch attempt and exactly one row, and nothing propagates.
 *
 * <p>
 * Limitation: insert failures are not generated. The listener dispatches BEFORE it inserts the row, so a failed insert
 * followed by a redelivery would send a second SMS (no outbox; related TBD-09). That is recorded in
 * docs/testing/invariant-coverage.md, not fixed here. Sequential only: the concurrent-duplicate race is closed by the
 * unique index, which this double does not model.
 */
class SmsReceiptExactlyOncePropertyTest {

	enum Gateway { SUCCESS, FAILURE, THROWS }

	record ReceiptAttempt(int intake, Gateway gateway) {
	}

	/** Rows are kept in memory, one list entry per insert. */
	static final class InMemoryReceipts extends SmsReceiptRepository {

		final List<SmsReceiptRow> rows = new ArrayList<>();

		InMemoryReceipts() {
			super(null, null, null);
		}

		@Override
		boolean existsForIntake(String intakeId) {
			return rows.stream().anyMatch(r -> r.intakeId().equals(intakeId));
		}

		@Override
		boolean insert(SmsReceiptRow row) {
			rows.add(row);
			return true;
		}
	}

	/** Counts attempts per mobile number (one number per intake) and answers from the delivery's gateway outcome. */
	static final class FakePolicy implements SmsDispatchPolicy {

		final Map<String, Integer> attempts = new HashMap<>();
		Gateway next = Gateway.SUCCESS;

		@Override
		public SmsDispatchResult dispatch(String mobileNumber, String message) {
			attempts.merge(mobileNumber, 1, Integer::sum);
			return switch (next) {
				case SUCCESS -> SmsDispatchResult.success();
				case FAILURE -> SmsDispatchResult.failure("gateway said no");
				case THROWS -> throw new IllegalStateException("gateway down");
			};
		}
	}

	@Provide
	Arbitrary<List<ReceiptAttempt>> deliveries() {
		return Combinators.combine(Arbitraries.integers().between(0, 5), Arbitraries.of(Gateway.class))
				.as(ReceiptAttempt::new).list().ofMinSize(1).ofMaxSize(40);
	}

	private static String number(int intake) {
		return "07700000" + intake;
	}

	private static MilkIntakeRecordedEvent event(int intake) {
		return new MilkIntakeRecordedEvent("intake-" + intake, "farmer-" + intake, number(intake),
				new BigDecimal("10.00"), new BigDecimal("30.00"), new BigDecimal("4.00"), new BigDecimal("9.10"),
				new BigDecimal("1120.60"), Instant.parse("2026-10-24T00:00:00Z"));
	}

	// Given a random sequence of deliveries with repeated intake ids and any gateway outcome
	// When each is handed to the listener
	// Then nothing propagates, and every distinct intake has exactly one dispatch attempt and exactly one row, however
	//      often it was redelivered and whatever the first attempt's outcome
	@Property(tries = 300)
	void reqFuncSms1_invariant3_givenRepeatedDeliveries_whenHandled_thenOneAttemptAndOneRowPerIntake(
			@ForAll("deliveries") List<ReceiptAttempt> deliveries) {
		InMemoryReceipts receipts = new InMemoryReceipts();
		FakePolicy policy = new FakePolicy();
		NotificationService service = new NotificationService(policy, receipts);
		Set<Integer> distinct = new HashSet<>();

		for (ReceiptAttempt delivery : deliveries) {
			policy.next = delivery.gateway();
			assertThatCode(() -> service.onMilkIntakeRecorded(event(delivery.intake()))).doesNotThrowAnyException();
			distinct.add(delivery.intake());
		}

		assertThat(receipts.rows).as("one row per distinct intake").hasSize(distinct.size());
		assertThat(receipts.rows.stream().map(SmsReceiptRow::intakeId).distinct().count()).isEqualTo(distinct.size());
		assertThat(policy.attempts.keySet()).containsExactlyInAnyOrderElementsOf(
				distinct.stream().map(SmsReceiptExactlyOncePropertyTest::number).toList());
		assertThat(policy.attempts.values()).as("one dispatch attempt per distinct intake").allMatch(n -> n == 1);
	}
}
