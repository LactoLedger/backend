package lk.lactoledger.pdpa;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The daily check (REQ-NF-SEC-3.6, ADR-0015 D7): one WARN line with request ids and counts for the requests that are
 * overdue or due soon. Nothing else: no Farmer id, no number, no message to anyone. There is no Data Protection Officer
 * at pilot scale (Constraint 5, TBD-10), so the solo developer acts on the warning by hand. A thin wrapper around
 * {@link OverdueSelector}; the clock is injected, so the whole thing runs in a test with a fixed instant.
 */
@Component
public class OverdueRequestCheck {

	private static final Logger log = LoggerFactory.getLogger(OverdueRequestCheck.class);

	private final OpenRequestScanRepository repository;
	private final PdpaProperties properties;
	private final Clock clock;

	OverdueRequestCheck(OpenRequestScanRepository repository, PdpaProperties properties, Clock clock) {
		this.repository = repository;
		this.properties = properties;
		this.clock = clock;
	}

	/** Runs at {@code lactoledger.pdpa.overdue-check-cron}, Asia/Colombo time (a missing setting uses the default). */
	@Scheduled(cron = "${lactoledger.pdpa.overdue-check-cron:0 0 6 * * *}", zone = "Asia/Colombo")
	public void run() {
		check(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
	}

	/** The testable body: selects, logs once when something needs attention, and returns what it found. */
	OverdueReport check(LocalDateTime now) {
		OverdueReport report = OverdueSelector.select(repository.findAllOpen(), now, properties.dueSoonDays());
		if (!report.isEmpty()) {
			log.warn("Data Subject requests need attention: overdue={} {}, dueSoon={} {}", report.overdueIds().size(),
					report.overdueIds(), report.dueSoonIds().size(), report.dueSoonIds());
		}
		return report;
	}
}
