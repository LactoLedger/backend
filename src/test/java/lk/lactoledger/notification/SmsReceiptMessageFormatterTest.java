package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

import lk.lactoledger.intake.MilkIntakeRecordedEvent;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.junit.jupiter.api.Test;

/** The SMS Receipt body (REQ-FUNC-SMS.1, SRS 4.4 limit of 621 characters, Invariant 1). Traceability: TC-BB-SMS-01. */
class SmsReceiptMessageFormatterTest {

	private static MilkIntakeRecordedEvent event(String volume, String lr, String fat, String snf, String balance,
			Instant at) {
		return new MilkIntakeRecordedEvent("intake-1", "farmer-1", "0771234567", new BigDecimal(volume),
				new BigDecimal(lr), new BigDecimal(fat), new BigDecimal(snf), new BigDecimal(balance), at);
	}

	private static String amount(BigDecimal value) {
		return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
	}

	// Given the worked example and an instant that is 05:30 in Asia/Colombo
	// When the body is built
	// Then it has the brand first, every value with 2 decimals, and the Colombo time
	@Test
	void reqFuncSms1_givenWorkedExample_whenFormatted_thenBrandValuesAndColomboTime() {
		MilkIntakeRecordedEvent event = event("10.00", "30.00", "4.00", "9.10", "1120.60",
				Instant.parse("2026-10-24T00:00:00Z"));

		assertThat(SmsReceiptMessageFormatter.format(event)).isEqualTo(
				"LactoLedger: Milk received 10.00L, LR 30.00, Fat 4.00%, SNF 9.10%. Balance Rs 1120.60. 24-Oct-2026 05:30");
	}

	// Given values with fewer decimals
	// When the body is built
	// Then every number is shown with exactly 2 decimals
	@Test
	void reqFuncSms1_givenShortScales_whenFormatted_thenTwoDecimals() {
		String body = SmsReceiptMessageFormatter
				.format(event("5", "28.5", "3", "8.1", "0", Instant.parse("2026-01-01T00:00:00Z")));

		assertThat(body).contains("5.00L", "LR 28.50", "Fat 3.00%", "SNF 8.10%", "Balance Rs 0.00", "01-Jan-2026 05:30");
	}

	@Provide
	Arbitrary<MilkIntakeRecordedEvent> events() {
		Arbitrary<BigDecimal> volume = Arbitraries.bigDecimals().between(new BigDecimal("0.01"),
				new BigDecimal("99999999.99")).ofScale(2);
		Arbitrary<BigDecimal> lr = Arbitraries.bigDecimals().between(BigDecimal.ZERO, new BigDecimal("9999.99"))
				.ofScale(2);
		Arbitrary<BigDecimal> percent = Arbitraries.bigDecimals().between(BigDecimal.ZERO, new BigDecimal("999.99"))
				.ofScale(2);
		Arbitrary<BigDecimal> balance = Arbitraries.bigDecimals()
				.between(BigDecimal.ZERO, new BigDecimal("9999999999999.99")).ofScale(2);
		Arbitrary<Instant> at = Arbitraries.longs().between(0L, 4_000_000_000L).map(Instant::ofEpochSecond);
		return Combinators.combine(volume, lr, percent, percent, balance, at).as(
				(v, l, f, s, b, t) -> new MilkIntakeRecordedEvent("i", "f", "0771234567", v, l, f, s, b, t));
	}

	// Given any values the columns can hold
	// When the body is built
	// Then it is at most 621 ASCII characters and every number appears with 2 decimals
	@Property
	void reqFuncSms1_givenAnyColumnValues_whenFormatted_thenShortAsciiWithTwoDecimals(
			@ForAll("events") MilkIntakeRecordedEvent event) {
		String body = SmsReceiptMessageFormatter.format(event);

		assertThat(body.length()).isLessThanOrEqualTo(621);
		assertThat(body.chars().allMatch(c -> c < 128)).isTrue();
		assertThat(body).startsWith("LactoLedger: ").contains(amount(event.volumeLiters()) + "L, LR " + amount(event.lr()),
				"Fat " + amount(event.fatPercent()) + "%", "SNF " + amount(event.snf()) + "%",
				"Balance Rs " + amount(event.accumulatedBalance()) + ". ");
	}
}
