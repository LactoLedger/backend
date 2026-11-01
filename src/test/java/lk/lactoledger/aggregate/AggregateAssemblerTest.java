package lk.lactoledger.aggregate;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import lk.lactoledger.common.PageParams;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.junit.jupiter.api.Test;

/**
 * The pure aggregate assembly (REQ-FUNC-AUTH.4, ADR-0016 D5, D6): totals over all Centers, averages as sum over count,
 * scale 2, HALF_UP, paging after totals. No database, no Spring. All values are fake.
 */
class AggregateAssemblerTest {

	private static final AggregatePeriod PERIOD = new AggregatePeriod(LocalDate.of(2026, 10, 1),
			LocalDate.of(2026, 10, 31));
	private static final PageParams ALL = PageParams.of(1, 100);
	private static final BigDecimal MAX = new BigDecimal("9999999999999.99");

	private final AggregateAssembler assembler = new AggregateAssembler();

	private static BigDecimal d(String value) {
		return new BigDecimal(value);
	}

	private static CenterVolumeQualityRow row(String id, String volume, String fat, String snf, String earned,
			long count) {
		return new CenterVolumeQualityRow(id, "Name " + id, "Region", d(volume), d(fat), d(snf), d(earned), count);
	}

	// ---- examples -----------------------------------------------------------------------------------------

	// Given two Centers with Intakes and one without
	// When the quality report is assembled
	// Then Center averages are sum over count (HALF_UP), the empty Center is null, the overall is total sum over total count
	@Test
	void reqFuncAuth4_givenCenters_whenQuality_thenAveragesFromSumsAndCounts() {
		List<CenterVolumeQualityRow> rows = List.of(row("a", "10.00", "8.05", "17.00", "0.00", 2),
				row("b", "5.00", "4.00", "9.00", "0.00", 1), row("c", "0.00", "0.00", "0.00", "0.00", 0));

		QualityReport report = assembler.quality(PERIOD, rows, ALL).body();

		assertThat(report.centers().get(0).averageFatPercent()).isEqualTo(d("4.03"));
		assertThat(report.centers().get(0).averageSnfPercent()).isEqualTo(d("8.50"));
		assertThat(report.centers().get(2).averageFatPercent()).isNull();
		assertThat(report.centers().get(2).averageSnfPercent()).isNull();
		assertThat(report.averageFatPercent()).isEqualTo(d("4.02"));
		assertThat(report.averageSnfPercent()).isEqualTo(d("8.67"));
		assertThat(report.period()).isEqualTo(new PeriodView("2026-10-01", "2026-10-31"));
	}

	// Given no Intake anywhere
	// When the quality report is assembled
	// Then the overall averages are null
	@Test
	void reqFuncAuth4_givenNoIntake_whenQuality_thenOverallAveragesNull() {
		QualityReport report = assembler.quality(PERIOD, List.of(row("c", "0", "0", "0", "0", 0)), ALL).body();

		assertThat(report.averageFatPercent()).isNull();
		assertThat(report.averageSnfPercent()).isNull();
	}

	// Given no Centers at all
	// When every report is assembled
	// Then totals are 0.00, averages null, the list is empty and total is 0
	@Test
	void reqFuncAuth4_givenNoCenters_whenAssembled_thenZerosAndEmptyPage() {
		PagedReport<VolumeReport> volume = assembler.volume(PERIOD, List.of(), ALL);
		PagedReport<PayoutReport> payouts = assembler.payouts(PERIOD, List.of(), List.of(), ALL);

		assertThat(volume.body().totalVolumeLiters()).isEqualTo(d("0.00"));
		assertThat(volume.body().centers()).isEmpty();
		assertThat(volume.paging().total()).isZero();
		assertThat(payouts.body().paidAmount()).isEqualTo(d("0.00"));
		assertThat(payouts.body().reversedAmount()).isEqualTo(d("0.00"));
	}

	// Given three Centers and page 2 of limit 2, then page 3
	// When the volume report is assembled
	// Then page 2 holds the third Center, the total still covers all three, and page 3 is empty
	@Test
	void reqFuncAuth4_givenThreeCenters_whenSecondPage_thenTotalCoversAllCenters() {
		List<CenterVolumeQualityRow> rows = List.of(row("a", "1.10", "0", "0", "0", 1), row("b", "2.20", "0", "0", "0", 1),
				row("c", "3.30", "0", "0", "0", 1));

		PagedReport<VolumeReport> second = assembler.volume(PERIOD, rows, PageParams.of(2, 2));
		PagedReport<VolumeReport> third = assembler.volume(PERIOD, rows, PageParams.of(3, 2));

		assertThat(second.body().centers()).extracting(CenterVolume::collectionCenterId).containsExactly("c");
		assertThat(second.body().totalVolumeLiters()).isEqualTo(d("6.60"));
		assertThat(second.paging().total()).isEqualTo(3);
		assertThat(second.paging().page()).isEqualTo(2);
		assertThat(second.paging().limit()).isEqualTo(2);
		assertThat(third.body().centers()).isEmpty();
		assertThat(third.body().totalVolumeLiters()).isEqualTo(d("6.60"));
	}

	// Given a Center with no payout row
	// When the payout report is assembled
	// Then its paid and reversed are 0.00 and earned, paid and reversed are not netted
	@Test
	void reqFuncAuth4_givenCenterWithoutPayoutRow_whenPayouts_thenZeroPaidAndReversedNotNetted() {
		List<CenterVolumeQualityRow> rows = List.of(row("a", "1", "0", "0", "100.50", 1), row("b", "1", "0", "0", "7.25", 1));
		List<CenterPayoutRow> payouts = List.of(new CenterPayoutRow("a", d("60.00"), d("10.00")));

		PayoutReport report = assembler.payouts(PERIOD, rows, payouts, ALL).body();

		assertThat(report.earnedAmount()).isEqualTo(d("107.75"));
		assertThat(report.paidAmount()).isEqualTo(d("60.00"));
		assertThat(report.reversedAmount()).isEqualTo(d("10.00"));
		assertThat(report.centers().get(1).paidAmount()).isEqualTo(d("0.00"));
		assertThat(report.centers().get(1).reversedAmount()).isEqualTo(d("0.00"));
		assertThat(report.centers().get(0).earnedAmount()).isEqualTo(d("100.50"));
	}

	// ---- properties ---------------------------------------------------------------------------------------

	@Provide
	Arbitrary<BigDecimal> amounts() {
		return Arbitraries.oneOf(Arbitraries.just(BigDecimal.ZERO.setScale(2)), Arbitraries.just(MAX),
				Arbitraries.bigDecimals().between(BigDecimal.ZERO, MAX).ofScale(2));
	}

	@Provide
	Arbitrary<List<CenterVolumeQualityRow>> rows() {
		Arbitrary<CenterVolumeQualityRow> row = Combinators
				.combine(Arbitraries.strings().alpha().ofMinLength(1).ofMaxLength(8), amounts(), amounts(), amounts(),
						amounts(), Arbitraries.longs().between(0, 5000))
				.as((id, v, f, s, e, c) -> new CenterVolumeQualityRow(id, "n", "r", v, f, s, e, c));
		return row.list().ofMaxSize(12).uniqueElements(CenterVolumeQualityRow::collectionCenterId);
	}

	private static BigDecimal sum(List<CenterVolumeQualityRow> rows, java.util.function.Function<CenterVolumeQualityRow, BigDecimal> f) {
		return rows.stream().map(f).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.UNNECESSARY);
	}

	// Given any rows
	// When the volume and payout totals are assembled
	// Then each total equals the independent sum over all rows, at scale 2, and the Center values sum to it
	@Property
	void reqFuncAuth4_totalsEqualSumOverAllCenters(@ForAll("rows") List<CenterVolumeQualityRow> rows) {
		PagedReport<VolumeReport> volume = assembler.volume(PERIOD, rows, ALL);
		PagedReport<PayoutReport> payouts = assembler.payouts(PERIOD, rows, List.of(), ALL);

		assertThat(volume.body().totalVolumeLiters()).isEqualTo(sum(rows, CenterVolumeQualityRow::volumeSum));
		assertThat(payouts.body().earnedAmount()).isEqualTo(sum(rows, CenterVolumeQualityRow::earnedSum));
		assertThat(volume.body().centers().stream().map(CenterVolume::totalVolumeLiters).reduce(BigDecimal.ZERO,
				BigDecimal::add)).isEqualByComparingTo(volume.body().totalVolumeLiters());
	}

	// Given any rows
	// When the quality report is assembled
	// Then the overall average is total sum over total count (not the mean of averages), scale 2, HALF_UP,
	//      null exactly when the total count is 0
	@Property
	void reqFuncAuth4_overallAverageIsSumOverCount(@ForAll("rows") List<CenterVolumeQualityRow> rows) {
		QualityReport report = assembler.quality(PERIOD, rows, ALL).body();
		long count = rows.stream().mapToLong(CenterVolumeQualityRow::sampleCount).sum();

		if (count == 0) {
			assertThat(report.averageFatPercent()).isNull();
			assertThat(report.averageSnfPercent()).isNull();
			return;
		}
		assertThat(report.averageFatPercent()).isEqualTo(
				sum(rows, CenterVolumeQualityRow::fatSum).divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP));
		assertThat(report.averageSnfPercent()).isEqualTo(
				sum(rows, CenterVolumeQualityRow::snfSum).divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP));
		assertThat(report.averageFatPercent().scale()).isEqualTo(2);
	}

	// Given any rows
	// When the quality report is assembled
	// Then a Center average is null iff its count is 0, otherwise scale 2 and never negative
	@Property
	void reqFuncAuth4_centerAverageNullIffNoIntakeAndNeverNegative(@ForAll("rows") List<CenterVolumeQualityRow> rows) {
		List<CenterQuality> centers = assembler.quality(PERIOD, rows, ALL).body().centers();

		for (int i = 0; i < rows.size(); i++) {
			boolean empty = rows.get(i).sampleCount() == 0;
			assertThat(centers.get(i).averageFatPercent() == null).isEqualTo(empty);
			assertThat(centers.get(i).averageSnfPercent() == null).isEqualTo(empty);
			if (!empty) {
				assertThat(centers.get(i).averageFatPercent().scale()).isEqualTo(2);
				assertThat(centers.get(i).averageFatPercent().signum()).isGreaterThanOrEqualTo(0);
			}
		}
	}

	// Given any rows and a shuffled copy
	// When the totals and overall averages are assembled for both
	// Then they are identical: the totals do not depend on row order
	@Property
	void reqFuncAuth4_totalsIndependentOfRowOrder(@ForAll("rows") List<CenterVolumeQualityRow> rows,
			@ForAll long seed) {
		List<CenterVolumeQualityRow> shuffled = new ArrayList<>(rows);
		Collections.shuffle(shuffled, new Random(seed));

		VolumeReport v1 = assembler.volume(PERIOD, rows, ALL).body();
		VolumeReport v2 = assembler.volume(PERIOD, shuffled, ALL).body();
		QualityReport q1 = assembler.quality(PERIOD, rows, ALL).body();
		QualityReport q2 = assembler.quality(PERIOD, shuffled, ALL).body();

		assertThat(v2.totalVolumeLiters()).isEqualTo(v1.totalVolumeLiters());
		assertThat(q2.averageFatPercent()).isEqualTo(q1.averageFatPercent());
		assertThat(q2.averageSnfPercent()).isEqualTo(q1.averageSnfPercent());
	}

	// Given any rows and any page
	// When the volume report is assembled
	// Then the total is the same for every page, and the page holds at most limit Centers
	@Property
	void reqFuncAuth4_totalSameOnEveryPage(@ForAll("rows") List<CenterVolumeQualityRow> rows,
			@ForAll @net.jqwik.api.constraints.IntRange(min = 1, max = 15) int page,
			@ForAll @net.jqwik.api.constraints.IntRange(min = 1, max = 5) int limit) {
		PagedReport<VolumeReport> all = assembler.volume(PERIOD, rows, ALL);
		PagedReport<VolumeReport> paged = assembler.volume(PERIOD, rows, PageParams.of(page, limit));

		assertThat(paged.body().totalVolumeLiters()).isEqualTo(all.body().totalVolumeLiters());
		assertThat(paged.body().centers().size()).isLessThanOrEqualTo(limit);
		assertThat(paged.paging().total()).isEqualTo(rows.size());
	}
}
