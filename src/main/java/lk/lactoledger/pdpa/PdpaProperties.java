package lk.lactoledger.pdpa;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the daily overdue check (ADR-0015 D7). Not secrets, so defaults are fine: the check runs at 06:00
 * Asia/Colombo and warns about requests due within 3 days.
 *
 * @param overdueCheckCron a Spring cron expression (six fields), from PDPA_OVERDUE_CHECK_CRON
 * @param dueSoonDays how many days before the due date a request starts to be reported, from PDPA_DUE_SOON_DAYS
 */
@ConfigurationProperties("lactoledger.pdpa")
public record PdpaProperties(String overdueCheckCron, Integer dueSoonDays) {

	public static final String DEFAULT_CRON = "0 0 6 * * *";
	public static final int DEFAULT_DUE_SOON_DAYS = 3;

	public PdpaProperties {
		if (overdueCheckCron == null || overdueCheckCron.isBlank()) {
			overdueCheckCron = DEFAULT_CRON;
		}
		if (dueSoonDays == null) {
			dueSoonDays = DEFAULT_DUE_SOON_DAYS;
		}
		if (dueSoonDays < 0) {
			throw new IllegalStateException("lactoledger.pdpa.due-soon-days (PDPA_DUE_SOON_DAYS) must not be negative");
		}
	}
}
