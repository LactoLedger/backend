package lk.lactoledger.aggregate;

import java.util.List;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresAggregatorManagement;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of the Aggregator Management dashboard (REQ-FUNC-AUTH.4). Two locks, as ADR-0005 G4 says: the role
 * annotation on each method and the AggregateScope check inside the repository. It only delegates.
 */
@Service
@Transactional(readOnly = true)
public class AggregateReportService {

	private final AggregateReportRepository repository;
	private final AggregateAssembler assembler;

	public AggregateReportService(AggregateReportRepository repository, AggregateAssembler assembler) {
		this.repository = repository;
		this.assembler = assembler;
	}

	/** Volume per Collection Center over the period; the total is over all Centers (ADR-0016 D5). */
	@RequiresAggregatorManagement
	public PagedReport<VolumeReport> volume(CallerScope scope, AggregateQuery query) {
		return assembler.volume(query.period(), intakeRows(scope, query), query.page());
	}

	/** Average Fat% and SNF% per Collection Center over the period. */
	@RequiresAggregatorManagement
	public PagedReport<QualityReport> quality(CallerScope scope, AggregateQuery query) {
		return assembler.quality(query.period(), intakeRows(scope, query), query.page());
	}

	/** Earned, paid and reversed amounts per Collection Center over the period. */
	@RequiresAggregatorManagement
	public PagedReport<PayoutReport> payouts(CallerScope scope, AggregateQuery query) {
		AggregatePeriod period = query.period();
		return assembler.payouts(period, intakeRows(scope, query),
				repository.findPayouts(scope, period.from(), period.endDateExclusive()), query.page());
	}

	private List<CenterVolumeQualityRow> intakeRows(CallerScope scope, AggregateQuery query) {
		return repository.findVolumeAndQuality(scope, query.period().startTime(), query.period().endTimeExclusive());
	}
}
