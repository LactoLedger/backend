package lk.lactoledger.portal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import lk.lactoledger.disbursement.DisbursementTrendRow;
import lk.lactoledger.intake.IntakeTrendRow;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

import org.junit.jupiter.api.Test;

/**
 * The pure dashboard assembly (REQ-FUNC-PORTAL.4, ADR-0014 D6 to D9): window, gap-fill, averages, rounding. No database,
 * no Spring. All values are fake.
 */
class DashboardAssemblerTest {

	private final DashboardAssembler assembler = new DashboardAssembler();

	private static BigDecimal d(String value) {
		return new BigDecimal(value);
	}

	// ---- examples -----------------------------------------------------------------------------------------

	// Given a window of 6 months ending October 2026
	// When its months and bounds are listed
	// Then May to October, start 1 May 00:00 and exclusive end 1 November 00:00
	@Test
	void reqFuncPortal4_givenSixMonthWindow_whenListed_thenMonthsAndBoundsRight() {
		DashboardWindow window = DashboardWindow.endingWith(YearMonth.of(2026, 10), 6);

		assertThat(window.monthList()).containsExactly(YearMonth.of(2026, 5), YearMonth.of(2026, 6),
				YearMonth.of(2026, 7), YearMonth.of(2026, 8), YearMonth.of(2026, 9), YearMonth.of(2026, 10));
		assertThat(window.startTime()).isEqualTo(LocalDateTime.of(2026, 5, 1, 0, 0));
		assertThat(window.endTimeExclusive()).isEqualTo(LocalDateTime.of(2026, 11, 1, 0, 0));
		assertThat(window.startDate()).isEqualTo(LocalDate.of(2026, 5, 1));
		assertThat(window.endDateExclusive()).isEqualTo(LocalDate.of(2026, 11, 1));
	}

	// Given windows that cross a year end, and one month in December
	// When the bounds are listed
	// Then the year rolls correctly
	@Test
	void reqFuncPortal4_givenWindowsAcrossYearEnd_whenListed_thenYearRolls() {
		DashboardWindow across = DashboardWindow.endingWith(YearMonth.of(2027, 2), 4);
		DashboardWindow december = DashboardWindow.endingWith(YearMonth.of(2026, 12), 1);

		assertThat(across.monthList()).containsExactly(YearMonth.of(2026, 11), YearMonth.of(2026, 12),
				YearMonth.of(2027, 1), YearMonth.of(2027, 2));
		assertThat(across.endDateExclusive()).isEqualTo(LocalDate.of(2027, 3, 1));
		assertThat(december.monthList()).containsExactly(YearMonth.of(2026, 12));
		assertThat(december.endDateExclusive()).isEqualTo(LocalDate.of(2027, 1, 1));
		assertThat(december.endTimeExclusive()).isEqualTo(LocalDateTime.of(2027, 1, 1, 0, 0));
	}

	// Given no rows at all
	// When assembled
	// Then one point per month with 0.00 totals and null averages
	@Test
	void reqFuncPortal4_givenNoRows_whenAssembled_thenZeroPointsAndNullAverages() {
		DashboardWindow window = DashboardWindow.endingWith(YearMonth.of(2026, 10), 3);

		DashboardView view = assembler.assemble(window, List.of(), List.of());

		assertThat(view.volumeTrend()).hasSize(3);
		assertThat(view.volumeTrend()).allSatisfy(p -> assertThat(p.totalVolumeLiters()).isEqualTo(d("0.00")));
		assertThat(view.qualityTrend()).allSatisfy(p -> {
			assertThat(p.averageFatPercent()).isNull();
			assertThat(p.averageSnfPercent()).isNull();
		});
		assertThat(view.earningsTrend()).allSatisfy(p -> {
			assertThat(p.earnedAmount()).isEqualTo(d("0.00"));
			assertThat(p.paidAmount()).isEqualTo(d("0.00"));
			assertThat(p.reversedAmount()).isEqualTo(d("0.00"));
		});
		assertThat(view.volumeTrend().get(0).month()).isEqualTo("2026-08");
	}

	// Given one month with fat sum 8.05 over 2 Intakes (4.025) and one with 3.00 over 3 (exactly 1.00)
	// When assembled
	// Then 4.03 (HALF_UP, not HALF_EVEN) and 1.00, both at scale 2
	@Test
	void reqFuncPortal4_givenSumsAndCounts_whenAveraged_thenHalfUpScaleTwo() {
		DashboardWindow window = DashboardWindow.endingWith(YearMonth.of(2026, 10), 2);
		IntakeTrendRow september = new IntakeTrendRow("2026-09", d("20.00"), d("8.05"), d("16.21"), d("200.00"), 2);
		IntakeTrendRow october = new IntakeTrendRow("2026-10", d("30.00"), d("3.00"), d("6.00"), d("300.00"), 3);

		DashboardView view = assembler.assemble(window, List.of(october, september), List.of());

		assertThat(view.qualityTrend().get(0).averageFatPercent()).isEqualTo(d("4.03"));
		assertThat(view.qualityTrend().get(0).averageSnfPercent()).isEqualTo(d("8.11"));
		assertThat(view.qualityTrend().get(1).averageFatPercent()).isEqualTo(d("1.00"));
		assertThat(view.qualityTrend().get(1).averageSnfPercent()).isEqualTo(d("2.00"));
		assertThat(DashboardAssembler.average(d("1.00"), 0)).isNull();
		assertThat(DashboardAssembler.average(d("0.00"), 1)).isEqualTo(d("0.00"));
		assertThat(DashboardAssembler.average(d("10.00"), 3)).isEqualTo(d("3.33"));
		assertThat(DashboardAssembler.average(d("20.00"), 3)).isEqualTo(d("6.67"));
	}

	// Given rows that sit outside the window
	// When assembled
	// Then they are ignored and the in-window figures are exact, with earned, paid and reversed in the right month
	@Test
	void reqFuncPortal4_givenRowsOutsideWindow_whenAssembled_thenIgnored() {
		DashboardWindow window = DashboardWindow.endingWith(YearMonth.of(2026, 10), 2);
		IntakeTrendRow before = new IntakeTrendRow("2026-08", d("99.00"), d("9.00"), d("9.00"), d("999.00"), 1);
		IntakeTrendRow inside = new IntakeTrendRow("2026-10", d("5.50"), d("4.10"), d("8.20"), d("55.55"), 1);
		DisbursementTrendRow late = new DisbursementTrendRow("2026-10", d("40.00"), d("5.00"));
		DisbursementTrendRow outside = new DisbursementTrendRow("2027-01", d("1.00"), d("1.00"));

		DashboardView view = assembler.assemble(window, List.of(before, inside), List.of(outside, late));

		assertThat(view.volumeTrend()).extracting(VolumePoint::totalVolumeLiters)
				.containsExactly(d("0.00"), d("5.50"));
		assertThat(view.earningsTrend().get(1)).extracting(EarningsPoint::earnedAmount, EarningsPoint::paidAmount,
				EarningsPoint::reversedAmount).containsExactly(d("55.55"), d("40.00"), d("5.00"));
		assertThat(view.earningsTrend().get(0).paidAmount()).isEqualTo(d("0.00"));
	}

	// Given a row whose sums have a higher scale than 2
	// When assembled
	// Then the figures are normalised to scale 2
	@Test
	void reqFuncPortal4_givenOddScaleSums_whenAssembled_thenScaleTwo() {
		DashboardWindow window = DashboardWindow.endingWith(YearMonth.of(2026, 10), 1);
		IntakeTrendRow row = new IntakeTrendRow("2026-10", d("5"), d("4.1"), d("8"), d("12.5"), 1);

		DashboardView view = assembler.assemble(window, List.of(row), List.of(new DisbursementTrendRow("2026-10", d("3"),
				d("1.5"))));

		assertThat(view.volumeTrend().get(0).totalVolumeLiters().scale()).isEqualTo(2);
		assertThat(view.earningsTrend().get(0).earnedAmount()).isEqualTo(d("12.50"));
		assertThat(view.earningsTrend().get(0).paidAmount()).isEqualTo(d("3.00"));
		assertThat(view.earningsTrend().get(0).reversedAmount()).isEqualTo(d("1.50"));
		assertThat(view.qualityTrend().get(0).averageFatPercent()).isEqualTo(d("4.10"));
	}

	// Given the view records
	// When printed
	// Then only the class name appears (no amounts or volumes)
	@Test
	void reqNfSec33_givenViewRecords_whenPrinted_thenClassNamesOnly() {
		assertThat(new VolumePoint("2026-10", d("123.45")).toString()).isEqualTo("VolumePoint");
		assertThat(new QualityPoint("2026-10", d("4.10"), d("8.20")).toString()).isEqualTo("QualityPoint");
		assertThat(new EarningsPoint("2026-10", d("1.00"), d("2.00"), d("3.00")).toString()).isEqualTo("EarningsPoint");
		assertThat(new DashboardView(List.of(), List.of(), List.of()).toString()).isEqualTo("DashboardView");
	}

	// ---- properties ---------------------------------------------------------------------------------------

	private static BigDecimal cents(Random random, int maxWhole) {
		return BigDecimal.valueOf(random.nextInt(maxWhole * 100), 2);
	}

	// Given any generated rows and any months in 1..24
	// When assembled (twice)
	// Then exactly months points, strictly ascending and ending with the current month, totals equal the sums of the
	//      in-window inputs, every average lies between the min and max of its inputs (null for a month with no Intake),
	//      every figure has scale 2, and the result is deterministic
	@Property(tries = 300)
	void reqFuncPortal4_givenAnyRowsAndMonths_whenAssembled_thenWindowTotalsAveragesAndDeterminism(
			@ForAll @IntRange(min = 1, max = 24) int months, @ForAll long seed) {
		Random random = new Random(seed);
		YearMonth current = YearMonth.of(2000 + random.nextInt(100), 1 + random.nextInt(12));
		DashboardWindow window = DashboardWindow.endingWith(current, months);
		List<IntakeTrendRow> intakeRows = new ArrayList<>();
		List<DisbursementTrendRow> disbursementRows = new ArrayList<>();
		List<List<BigDecimal>> fats = new ArrayList<>();
		List<List<BigDecimal>> snfs = new ArrayList<>();
		List<YearMonth> intakeMonths = new ArrayList<>();
		for (int back = -2; back < months + 2; back++) {
			YearMonth month = current.minusMonths(back);
			if (random.nextInt(10) < 6) {
				int count = 1 + random.nextInt(20);
				List<BigDecimal> fat = Stream.generate(() -> cents(random, 100)).limit(count).toList();
				List<BigDecimal> snf = Stream.generate(() -> cents(random, 100)).limit(count).toList();
				intakeRows.add(new IntakeTrendRow(month.toString(), cents(random, 90000), sum(fat), sum(snf),
						cents(random, 900000), count));
				fats.add(fat);
				snfs.add(snf);
				intakeMonths.add(month);
			}
			if (random.nextInt(10) < 5) {
				disbursementRows.add(new DisbursementTrendRow(month.toString(), cents(random, 900000),
						cents(random, 900000)));
			}
		}
		Collections.shuffle(intakeRows, random);

		DashboardView view = assembler.assemble(window, intakeRows, disbursementRows);

		assertThat(view).isEqualTo(assembler.assemble(window, intakeRows, disbursementRows));
		List<String> expectedMonths = window.monthList().stream().map(YearMonth::toString).toList();
		assertThat(view.volumeTrend()).extracting(VolumePoint::month).containsExactlyElementsOf(expectedMonths);
		assertThat(view.qualityTrend()).extracting(QualityPoint::month).containsExactlyElementsOf(expectedMonths);
		assertThat(view.earningsTrend()).extracting(EarningsPoint::month).containsExactlyElementsOf(expectedMonths);
		assertThat(view.volumeTrend()).hasSize(months);
		assertThat(expectedMonths).isSorted().doesNotHaveDuplicates();
		assertThat(expectedMonths.get(months - 1)).isEqualTo(current.toString());

		List<IntakeTrendRow> inWindow = intakeRows.stream().filter(r -> expectedMonths.contains(r.month())).toList();
		assertThat(sum(view.volumeTrend().stream().map(VolumePoint::totalVolumeLiters).toList()))
				.isEqualTo(sum(inWindow.stream().map(IntakeTrendRow::totalVolumeLiters).toList()));
		assertThat(sum(view.earningsTrend().stream().map(EarningsPoint::earnedAmount).toList()))
				.isEqualTo(sum(inWindow.stream().map(IntakeTrendRow::payoutSum).toList()));
		List<DisbursementTrendRow> payInWindow = disbursementRows.stream()
				.filter(r -> expectedMonths.contains(r.month())).toList();
		assertThat(sum(view.earningsTrend().stream().map(EarningsPoint::paidAmount).toList()))
				.isEqualTo(sum(payInWindow.stream().map(DisbursementTrendRow::paid).toList()));
		assertThat(sum(view.earningsTrend().stream().map(EarningsPoint::reversedAmount).toList()))
				.isEqualTo(sum(payInWindow.stream().map(DisbursementTrendRow::reversed).toList()));

		for (int i = 0; i < months; i++) {
			YearMonth month = window.monthList().get(i);
			int at = intakeMonths.indexOf(month);
			QualityPoint quality = view.qualityTrend().get(i);
			if (at < 0) {
				assertThat(quality.averageFatPercent()).isNull();
				assertThat(quality.averageSnfPercent()).isNull();
			}
			else {
				assertThat(quality.averageFatPercent()).isBetween(Collections.min(fats.get(at)),
						Collections.max(fats.get(at)));
				assertThat(quality.averageSnfPercent()).isBetween(Collections.min(snfs.get(at)),
						Collections.max(snfs.get(at)));
				assertThat(quality.averageFatPercent().scale()).isEqualTo(2);
			}
			assertThat(view.volumeTrend().get(i).totalVolumeLiters().scale()).isEqualTo(2);
			assertThat(view.earningsTrend().get(i).earnedAmount().scale()).isEqualTo(2);
			assertThat(view.earningsTrend().get(i).paidAmount().scale()).isEqualTo(2);
			assertThat(view.earningsTrend().get(i).reversedAmount().scale()).isEqualTo(2);
		}
	}

	private static BigDecimal sum(List<BigDecimal> values) {
		return values.stream().reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
	}

	// ---- no floating point --------------------------------------------------------------------------------

	private static final Pattern FLOATING = Pattern.compile("\\b(float|double|Float|Double)\\b");
	private static final Path MAIN = Path.of("src/main/java/lk/lactoledger");

	// Given the dashboard sources: the portal package and the two trend repositories with their rows
	// When code lines are scanned for float or double
	// Then none is found (INV-01, ADR-0014 D8)
	@Test
	void invariant1_givenDashboardSources_whenScanningForFloatingPoint_thenNone() throws IOException {
		List<Path> files = new ArrayList<>();
		try (Stream<Path> portal = Files.walk(MAIN.resolve("portal"))) {
			portal.filter(f -> f.toString().endsWith(".java")).forEach(files::add);
		}
		files.add(MAIN.resolve("intake/FarmerIntakeTrendRepository.java"));
		files.add(MAIN.resolve("intake/IntakeTrendRow.java"));
		files.add(MAIN.resolve("disbursement/FarmerDisbursementTrendRepository.java"));
		files.add(MAIN.resolve("disbursement/DisbursementTrendRow.java"));

		List<String> offenders = new ArrayList<>();
		for (Path file : files) {
			for (String line : Files.readAllLines(file)) {
				String trimmed = line.trim();
				boolean comment = trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*");
				if (!comment && FLOATING.matcher(line).find()) {
					offenders.add(file.getFileName() + ": " + trimmed);
				}
			}
		}

		assertThat(files).hasSizeGreaterThan(8);
		assertThat(offenders).isEmpty();
		assertThat(FLOATING.matcher("private double x;").find()).isTrue();
		assertThat(FLOATING.matcher("BigDecimal x;").find()).isFalse();
	}
}
