package lk.lactoledger.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.disbursement.DisbursementTrendRow;
import lk.lactoledger.disbursement.FarmerDisbursementTrendRepository;
import lk.lactoledger.intake.FarmerIntakeTrendRepository;
import lk.lactoledger.intake.IntakeTrendRow;
import lk.lactoledger.portal.DashboardTestData.DisbursementSeed;
import lk.lactoledger.portal.DashboardTestData.IntakeSeed;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

/**
 * The two trend repositories on a real MySQL 8.4 (REQ-FUNC-PORTAL.4, .5, ADR-0014 D9, D10). @Transactional: every test
 * rolls back. All values are fake. Farmers A and B share Collection Center X.
 */
@Transactional
class FarmerTrendRepositoriesIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final LocalDateTime FROM = LocalDateTime.of(2026, 5, 1, 0, 0);
	private static final LocalDateTime TO = LocalDateTime.of(2026, 7, 1, 0, 0);

	@Autowired
	private FarmerIntakeTrendRepository intakes;
	@Autowired
	private FarmerDisbursementTrendRepository disbursements;

	private String centerX;
	private String staffId;
	private String farmerA;
	private String farmerB;

	@BeforeEach
	void seed() {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		centerX = db.center();
		staffId = db.staff(centerX);
		farmerA = db.farmer(centerX);
		farmerB = db.farmer(centerX);
	}

	private void addIntake(String farmer, LocalDateTime at, String volume, String payout) {
		DashboardTestData.intake(jdbcTemplate, farmer, centerX, new IntakeSeed(at, volume, "4.00", "8.00", payout));
	}

	private void addDisbursement(String farmer, LocalDate date, String amount, String status) {
		DashboardTestData.insertAll(jdbcTemplate, farmer, centerX, staffId, List.of(),
				List.of(DisbursementSeed.original(date, amount, status)));
	}

	// Given Intakes of Farmers A and B in the same months
	// When the Intake trend is read for A
	// Then only A's sums come back, grouped by UTC month, with the count of A's Intakes
	@Test
	void reqFuncPortal5_givenTwoFarmersIntakes_whenFindMonthlyForA_thenOnlyAsSums() {
		addIntake(farmerA, LocalDateTime.of(2026, 5, 10, 8, 0), "10.00", "100.00");
		addIntake(farmerA, LocalDateTime.of(2026, 5, 20, 8, 0), "5.50", "55.00");
		addIntake(farmerA, LocalDateTime.of(2026, 6, 2, 8, 0), "1.00", "10.00");
		addIntake(farmerB, LocalDateTime.of(2026, 5, 11, 8, 0), "9999.00", "99999.00");
		addIntake(farmerB, LocalDateTime.of(2026, 6, 12, 8, 0), "8888.00", "88888.00");

		List<IntakeTrendRow> rows = intakes.findMonthly(new FarmerScope(farmerA), FROM, TO);

		assertThat(rows).hasSize(2);
		IntakeTrendRow may = rows.stream().filter(r -> r.month().equals("2026-05")).findFirst().orElseThrow();
		assertThat(may.totalVolumeLiters()).isEqualByComparingTo("15.50");
		assertThat(may.fatPercentSum()).isEqualByComparingTo("8.00");
		assertThat(may.snfPercentSum()).isEqualByComparingTo("16.00");
		assertThat(may.payoutSum()).isEqualByComparingTo("155.00");
		assertThat(may.intakeCount()).isEqualTo(2);
		IntakeTrendRow june = rows.stream().filter(r -> r.month().equals("2026-06")).findFirst().orElseThrow();
		assertThat(june.totalVolumeLiters()).isEqualByComparingTo("1.00");
		assertThat(june.intakeCount()).isEqualTo(1);
		assertThat(intakes.findMonthly(new FarmerScope(db().farmer(centerX)), FROM, TO)).isEmpty();
	}

	// Given Intakes at 23:59:59 on 31 May, at 00:00:00 on 1 June and just outside the window on both sides
	// When the Intake trend is read for [1 May, 1 June) and for [1 June, 1 July)
	// Then 23:59:59 is in May, 00:00:00 on the 1st is in June, and the window end is exclusive
	@Test
	void reqFuncPortal4_givenMonthBoundaries_whenFindMonthly_thenBucketsAndWindowEndsAreRight() {
		addIntake(farmerA, LocalDateTime.of(2026, 4, 30, 23, 59, 59), "1.00", "1.00");
		addIntake(farmerA, LocalDateTime.of(2026, 5, 1, 0, 0, 0), "2.00", "2.00");
		addIntake(farmerA, LocalDateTime.of(2026, 5, 31, 23, 59, 59), "4.00", "4.00");
		addIntake(farmerA, LocalDateTime.of(2026, 6, 1, 0, 0, 0), "8.00", "8.00");
		addIntake(farmerA, LocalDateTime.of(2026, 7, 1, 0, 0, 0), "16.00", "16.00");

		List<IntakeTrendRow> may = intakes.findMonthly(new FarmerScope(farmerA), FROM, LocalDateTime.of(2026, 6, 1, 0, 0));
		List<IntakeTrendRow> june = intakes.findMonthly(new FarmerScope(farmerA), LocalDateTime.of(2026, 6, 1, 0, 0), TO);

		assertThat(may).hasSize(1);
		assertThat(may.get(0).month()).isEqualTo("2026-05");
		assertThat(may.get(0).totalVolumeLiters()).isEqualByComparingTo("6.00");
		assertThat(june).hasSize(1);
		assertThat(june.get(0).month()).isEqualTo("2026-06");
		assertThat(june.get(0).totalVolumeLiters()).isEqualByComparingTo("8.00");
	}

	// Given a Center and an Aggregate scope
	// When either trend repository is asked
	// Then AccessDeniedException and nothing is read
	@Test
	void reqFuncPortal5_givenCenterOrAggregateScope_whenFindMonthly_thenAccessDenied() {
		addIntake(farmerA, LocalDateTime.of(2026, 5, 10, 8, 0), "10.00", "100.00");

		assertThatThrownBy(() -> intakes.findMonthly(new CenterScope(centerX), FROM, TO))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> intakes.findMonthly(new AggregateScope(), FROM, TO))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> disbursements.findMonthly(new CenterScope(centerX), FROM.toLocalDate(), TO.toLocalDate()))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> disbursements.findMonthly(new AggregateScope(), FROM.toLocalDate(), TO.toLocalDate()))
				.isInstanceOf(AccessDeniedException.class);
	}

	// Given Disbursements of every status, a Reversal, and Farmer B's rows
	// When the Disbursement trend is read for A
	// Then paid counts original CONFIRMED, DISPUTED and FLAGGED, reversed counts the CONFIRMED Reversal, INITIATED and
	//      PROOF_UPLOADED count nowhere, and none of B's amounts appear
	@Test
	void reqFuncPortal4_givenAllStatuses_whenFindMonthly_thenPaidAndReversedDefinitionsHold() {
		LocalDate may = LocalDate.of(2026, 5, 12);
		List<DisbursementSeed> seeds = List.of(DisbursementSeed.original(may, "100.00", "CONFIRMED"),
				DisbursementSeed.original(may, "20.00", "DISPUTED"), DisbursementSeed.reversalOf(1, may, "20.00"),
				DisbursementSeed.original(may, "3.00", "FLAGGED"), DisbursementSeed.original(may, "4000.00", "INITIATED"),
				DisbursementSeed.original(may, "5000.00", "PROOF_UPLOADED"));
		DashboardTestData.insertAll(jdbcTemplate, farmerA, centerX, staffId, List.of(), seeds);
		addDisbursement(farmerB, may, "70000.00", "CONFIRMED");
		addDisbursement(farmerA, LocalDate.of(2026, 6, 1), "6000.00", "INITIATED");

		List<DisbursementTrendRow> rows = disbursements.findMonthly(new FarmerScope(farmerA), LocalDate.of(2026, 5, 1),
				LocalDate.of(2026, 7, 1));

		DisbursementTrendRow row = rows.stream().filter(r -> r.month().equals("2026-05")).findFirst().orElseThrow();
		assertThat(row.paid()).isEqualByComparingTo(new BigDecimal("123.00"));
		assertThat(row.reversed()).isEqualByComparingTo(new BigDecimal("20.00"));
		DisbursementTrendRow june = rows.stream().filter(r -> r.month().equals("2026-06")).findFirst().orElseThrow();
		assertThat(june.paid()).isEqualByComparingTo("0.00");
		assertThat(june.reversed()).isEqualByComparingTo("0.00");
	}

	// Given Disbursements dated 30 April, 1 May, 31 May, 1 June
	// When the Disbursement trend is read for [1 May, 1 June)
	// Then 1 May and 31 May are in May and the 30th and the 1st of June are outside
	@Test
	void reqFuncPortal4_givenDateBoundaries_whenFindMonthly_thenFirstAndLastDayInAndEndExclusive() {
		addDisbursement(farmerA, LocalDate.of(2026, 4, 30), "1.00", "CONFIRMED");
		addDisbursement(farmerA, LocalDate.of(2026, 5, 1), "2.00", "CONFIRMED");
		addDisbursement(farmerA, LocalDate.of(2026, 5, 31), "4.00", "CONFIRMED");
		addDisbursement(farmerA, LocalDate.of(2026, 6, 1), "8.00", "CONFIRMED");

		List<DisbursementTrendRow> rows = disbursements.findMonthly(new FarmerScope(farmerA), LocalDate.of(2026, 5, 1),
				LocalDate.of(2026, 6, 1));

		assertThat(rows).hasSize(1);
		assertThat(rows.get(0).month()).isEqualTo("2026-05");
		assertThat(rows.get(0).paid()).isEqualByComparingTo("6.00");
	}

	// Given a trend row
	// When printed
	// Then only the class name appears
	@Test
	void reqNfSec33_givenTrendRows_whenPrinted_thenClassNameOnly() {
		assertThat(new IntakeTrendRow("2026-05", BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.TEN, 1)
				.toString()).isEqualTo("IntakeTrendRow");
		assertThat(new DisbursementTrendRow("2026-05", BigDecimal.TEN, BigDecimal.ONE).toString())
				.isEqualTo("DisbursementTrendRow");
	}

	private DbFixtures db() {
		return new DbFixtures(jdbcTemplate);
	}
}
