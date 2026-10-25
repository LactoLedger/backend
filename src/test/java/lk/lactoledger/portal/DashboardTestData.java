package lk.lactoledger.portal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import lk.lactoledger.db.DbFixtures;

import org.springframework.jdbc.core.JdbcTemplate;

/** Fake Intake and Disbursement rows with chosen timestamps, dates, statuses and amounts, for the dashboard tests. */
final class DashboardTestData {

	private DashboardTestData() {
	}

	/** An Intake; the payout is stored as given (pricing is not exercised here). */
	record IntakeSeed(LocalDateTime at, String volume, String fat, String snf, String payout) {
	}

	/** A Disbursement; {@code reversalOfIndex} is the position, in the same list, of the original it reverses, or -1. */
	record DisbursementSeed(LocalDate date, String amount, String status, int reversalOfIndex) {

		static DisbursementSeed original(LocalDate date, String amount, String status) {
			return new DisbursementSeed(date, amount, status, -1);
		}

		static DisbursementSeed reversalOf(int originalIndex, LocalDate date, String amount) {
			return new DisbursementSeed(date, amount, "CONFIRMED", originalIndex);
		}

		boolean isReversal() {
			return reversalOfIndex >= 0;
		}
	}

	static String intake(JdbcTemplate jdbc, String farmerId, String centerId, IntakeSeed seed) {
		String id = DbFixtures.id();
		jdbc.update("INSERT INTO milk_intake_record (intake_id, farmer_id, collection_center_id, volume_liters, "
				+ "lr_clr, fat_percent, snf_percent, nf_value, payout_amount, intake_timestamp) "
				+ "VALUES (?, ?, ?, ?, 28.00, ?, ?, 1.0000, ?, ?)", id, farmerId, centerId, DbFixtures.dec(seed.volume()),
				DbFixtures.dec(seed.fat()), DbFixtures.dec(seed.snf()), DbFixtures.dec(seed.payout()), seed.at());
		return id;
	}

	/** Inserts the seeds in list order, so a Reversal can point at an original that comes earlier in the list. */
	static void insertAll(JdbcTemplate jdbc, String farmerId, String centerId, String staffId,
			List<IntakeSeed> intakes, List<DisbursementSeed> disbursements) {
		intakes.forEach(seed -> intake(jdbc, farmerId, centerId, seed));
		List<String> ids = new ArrayList<>();
		for (DisbursementSeed seed : disbursements) {
			String reversalOf = seed.isReversal() ? ids.get(seed.reversalOfIndex()) : null;
			ids.add(disbursement(jdbc, farmerId, staffId, seed, reversalOf));
		}
	}

	private static String disbursement(JdbcTemplate jdbc, String farmerId, String staffId, DisbursementSeed seed,
			String reversalOf) {
		String id = DbFixtures.id();
		jdbc.update("INSERT INTO disbursement (disbursement_id, farmer_id, initiating_staff_id, method, amount, "
				+ "disbursement_date, frequency_context, status, reversal_of_disbursement_id) "
				+ "VALUES (?, ?, ?, 'BANK', ?, ?, 'WEEKLY', ?, ?)", id, farmerId, staffId, DbFixtures.dec(seed.amount()),
				java.sql.Date.valueOf(seed.date()), seed.status(), reversalOf);
		return id;
	}
}
