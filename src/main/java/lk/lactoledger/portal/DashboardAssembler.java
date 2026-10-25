package lk.lactoledger.portal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import lk.lactoledger.disbursement.DisbursementTrendRow;
import lk.lactoledger.intake.IntakeTrendRow;

import org.springframework.stereotype.Component;

/**
 * Pure assembly of the Farmer's dashboard (REQ-FUNC-PORTAL.4, ADR-0014 D6 to D9): no I/O, no clock. It gets the window
 * and the two row lists, which are already the Farmer's own, and fills every month of the window: zeros for totals,
 * {@code null} for an average with no Intake. Averages are sum divided by count at scale 2, HALF_UP. Rows outside the
 * window are ignored.
 */
@Component
public class DashboardAssembler {

	private static final int SCALE = 2;
	private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE);

	public DashboardView assemble(DashboardWindow window, List<IntakeTrendRow> intakes,
			List<DisbursementTrendRow> disbursements) {
		Map<String, IntakeTrendRow> intakeByMonth = byMonth(intakes, IntakeTrendRow::month);
		Map<String, DisbursementTrendRow> disbursementByMonth = byMonth(disbursements, DisbursementTrendRow::month);
		List<YearMonth> months = window.monthList();
		return new DashboardView(
				months.stream().map(m -> volume(m, intakeByMonth.get(m.toString()))).toList(),
				months.stream().map(m -> quality(m, intakeByMonth.get(m.toString()))).toList(),
				months.stream()
						.map(m -> earnings(m, intakeByMonth.get(m.toString()), disbursementByMonth.get(m.toString())))
						.toList());
	}

	private static <T> Map<String, T> byMonth(List<T> rows, Function<T, String> month) {
		return rows.stream().collect(Collectors.toMap(month, Function.identity()));
	}

	private static VolumePoint volume(YearMonth month, IntakeTrendRow intake) {
		return new VolumePoint(month.toString(), intake == null ? ZERO : money(intake.totalVolumeLiters()));
	}

	private static QualityPoint quality(YearMonth month, IntakeTrendRow intake) {
		if (intake == null) {
			return new QualityPoint(month.toString(), null, null);
		}
		return new QualityPoint(month.toString(), average(intake.fatPercentSum(), intake.intakeCount()),
				average(intake.snfPercentSum(), intake.intakeCount()));
	}

	private static EarningsPoint earnings(YearMonth month, IntakeTrendRow intake, DisbursementTrendRow disbursement) {
		return new EarningsPoint(month.toString(), intake == null ? ZERO : money(intake.payoutSum()),
				disbursement == null ? ZERO : money(disbursement.paid()),
				disbursement == null ? ZERO : money(disbursement.reversed()));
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
