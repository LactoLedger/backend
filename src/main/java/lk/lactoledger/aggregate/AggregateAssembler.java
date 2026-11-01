package lk.lactoledger.aggregate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

import lk.lactoledger.common.Page;
import lk.lactoledger.common.PageParams;

import org.springframework.stereotype.Component;

/**
 * Pure assembly of the aggregate reports (REQ-FUNC-AUTH.4, ADR-0016 D5, D6): no I/O, no clock. It gets the rows of ALL
 * Collection Centers, computes the totals over all of them, and only then cuts out the requested page of Centers. An
 * average is the sum divided by the Intake count at scale 2, HALF_UP, and {@code null} when the count is 0 (ADR-0014
 * D8); the overall average is the overall sum divided by the overall count, never a mean of the Center averages.
 * A volume-weighted average would replace {@link #average} only (ADR-0016 D6).
 */
@Component
public class AggregateAssembler {

	private static final int SCALE = 2;
	private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE);

	public PagedReport<VolumeReport> volume(AggregatePeriod period, List<CenterVolumeQualityRow> rows, PageParams params) {
		Page<CenterVolume> page = slice(rows.stream().map(AggregateAssembler::centerVolume).toList(), params);
		return new PagedReport<>(
				new VolumeReport(periodView(period), total(rows, CenterVolumeQualityRow::volumeSum), page.rows()), page);
	}

	public PagedReport<QualityReport> quality(AggregatePeriod period, List<CenterVolumeQualityRow> rows,
			PageParams params) {
		Page<CenterQuality> page = slice(rows.stream().map(AggregateAssembler::centerQuality).toList(), params);
		long count = count(rows, CenterVolumeQualityRow::sampleCount);
		return new PagedReport<>(new QualityReport(periodView(period),
				average(total(rows, CenterVolumeQualityRow::fatSum), count),
				average(total(rows, CenterVolumeQualityRow::snfSum), count), page.rows()), page);
	}

	/** Centers without a payout row (none is expected) count as zero paid and reversed. */
	public PagedReport<PayoutReport> payouts(AggregatePeriod period, List<CenterVolumeQualityRow> rows,
			List<CenterPayoutRow> payouts, PageParams params) {
		Map<String, CenterPayoutRow> byCenter = payouts.stream()
				.collect(Collectors.toMap(CenterPayoutRow::collectionCenterId, Function.identity()));
		Page<CenterPayout> page = slice(rows.stream().map(r -> centerPayout(r, byCenter.get(r.collectionCenterId())))
				.toList(), params);
		return new PagedReport<>(new PayoutReport(periodView(period), total(rows, CenterVolumeQualityRow::earnedSum),
				total(payouts, CenterPayoutRow::paidSum), total(payouts, CenterPayoutRow::reversedSum), page.rows()),
				page);
	}

	private static CenterVolume centerVolume(CenterVolumeQualityRow row) {
		return new CenterVolume(row.collectionCenterId(), row.name(), row.region(), money(row.volumeSum()));
	}

	private static CenterQuality centerQuality(CenterVolumeQualityRow row) {
		return new CenterQuality(row.collectionCenterId(), row.name(), row.region(),
				average(row.fatSum(), row.sampleCount()), average(row.snfSum(), row.sampleCount()));
	}

	private static CenterPayout centerPayout(CenterVolumeQualityRow row, CenterPayoutRow payout) {
		return new CenterPayout(row.collectionCenterId(), row.name(), row.region(), money(row.earnedSum()),
				payout == null ? ZERO : money(payout.paidSum()), payout == null ? ZERO : money(payout.reversedSum()));
	}

	private static PeriodView periodView(AggregatePeriod period) {
		return new PeriodView(period.from().toString(), period.to().toString());
	}

	/** The rows from the requested page, plus the number of all rows. A page past the end is empty. */
	static <T> Page<T> slice(List<T> all, PageParams params) {
		int start = (int) Math.min(params.offset(), all.size());
		int end = (int) Math.min((long) start + params.limit(), all.size());
		return new Page<>(all.subList(start, end), all.size(), params.page(), params.limit());
	}

	private static <R> BigDecimal total(List<R> rows, Function<R, BigDecimal> value) {
		return money(rows.stream().map(value).reduce(BigDecimal.ZERO, BigDecimal::add));
	}

	private static <R> long count(List<R> rows, ToLongFunction<R> value) {
		return rows.stream().mapToLong(value).sum();
	}

	/** Sum divided by count, scale 2, HALF_UP; {@code null} when there is nothing to average. */
	static BigDecimal average(BigDecimal sum, long count) {
		if (count == 0) {
			return null;
		}
		return sum.divide(BigDecimal.valueOf(count), SCALE, RoundingMode.HALF_UP);
	}

	private static BigDecimal money(BigDecimal value) {
		return value.setScale(SCALE, RoundingMode.HALF_UP);
	}
}
