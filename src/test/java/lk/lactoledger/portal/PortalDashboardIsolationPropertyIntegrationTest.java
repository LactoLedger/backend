package lk.lactoledger.portal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.portal.DashboardTestData.DisbursementSeed;
import lk.lactoledger.portal.DashboardTestData.IntakeSeed;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Property-style test against a real database for INV-09 (REQ-FUNC-PORTAL.5): a Farmer's dashboard does not change when
 * other Farmers' rows are added or removed. As in DisbursementReversalPropertyIntegrationTest, a plain JUnit test draws a
 * few random scenarios from a seeded java.util.Random (the Spring context cannot be injected into a jqwik @Property
 * without a new dependency), and every assertion message carries the seed and the try number. The service is called as a
 * real Farmer (role annotation active). @Transactional: every test rolls back. Traceability (SRS Appendix F):
 * TC-BB-PORTAL-05, TC-WB-PORTAL-01.
 */
@Transactional
@Import(PortalDashboardIntegrationTest.ClockConfig.class)
class PortalDashboardIsolationPropertyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int TRIES = 6;
	private static final String[] STATUSES = { "INITIATED", "PROOF_UPLOADED", "CONFIRMED", "DISPUTED", "FLAGGED" };
	private static final LocalDate FIRST_DAY = LocalDate.of(2026, 3, 1);

	@Autowired
	private FarmerPortalService service;

	@AfterEach
	void clearSecurity() {
		SecurityContextHolder.clearContext();
	}

	private static String cents(Random random, int maxWhole) {
		return random.nextInt(maxWhole) + "." + String.format("%02d", random.nextInt(100));
	}

	private static List<IntakeSeed> intakes(Random random, int count) {
		List<IntakeSeed> seeds = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			LocalDateTime at = FIRST_DAY.plusDays(random.nextInt(270)).atStartOfDay().plusMinutes(random.nextInt(1440));
			seeds.add(new IntakeSeed(at, "1" + cents(random, 99), cents(random, 8), cents(random, 9), cents(random, 99999)));
		}
		return seeds;
	}

	private static List<DisbursementSeed> disbursements(Random random, int count) {
		List<DisbursementSeed> seeds = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			LocalDate date = FIRST_DAY.plusDays(random.nextInt(270));
			String status = STATUSES[random.nextInt(STATUSES.length)];
			seeds.add(DisbursementSeed.original(date, "1" + cents(random, 9999), status));
		}
		reverseSome(random, seeds);
		return seeds;
	}

	/** Appends a Reversal for some DISPUTED originals: at most one each, as the unique index requires. */
	private static void reverseSome(Random random, List<DisbursementSeed> seeds) {
		int originals = seeds.size();
		for (int i = 0; i < originals; i++) {
			if (seeds.get(i).status().equals("DISPUTED") && random.nextBoolean()) {
				seeds.add(DisbursementSeed.reversalOf(i, seeds.get(i).date().plusDays(1), seeds.get(i).amount()));
			}
		}
	}

	private DashboardView dashboardOf(String farmerId, int months) {
		SecurityContextHolder.getContext().setAuthentication(
				new JwtAuthentication(new AuthenticatedPrincipal(farmerId, Role.FARMER, null, farmerId)));
		return service.dashboard(new FarmerScope(farmerId), months);
	}

	// Given a random Farmer A with random Intakes and Disbursements, and several other Farmers at the same and at another
	//       Collection Center
	// When other Farmers' rows are added, then more are added, then all of them are removed
	// Then A's dashboard (for several windows) is identical at every step
	@Test
	void reqFuncPortal5_invariant9_givenRandomFarmers_whenOthersRowsChange_thenFarmerADashboardNeverChanges() {
		long seed = System.nanoTime();
		Random random = new Random(seed);
		DbFixtures db = new DbFixtures(jdbcTemplate);
		for (int attempt = 0; attempt < TRIES; attempt++) {
			String context = "seed=" + seed + " try=" + attempt;
			String centerX = db.center();
			String centerY = db.center();
			String staffX = db.staff(centerX);
			String staffY = db.staff(centerY);
			String farmerA = db.farmer(centerX);
			List<String> others = List.of(db.farmer(centerX), db.farmer(centerX), db.farmer(centerY));
			DashboardTestData.insertAll(jdbcTemplate, farmerA, centerX, staffX, intakes(random, 1 + random.nextInt(12)),
					disbursements(random, random.nextInt(10)));
			int months = 1 + random.nextInt(24);
			DashboardView baseline = dashboardOf(farmerA, months);
			DashboardView baselineDefault = dashboardOf(farmerA, 6);

			for (int round = 0; round < 2; round++) {
				for (String other : others) {
					boolean sameCenter = !other.equals(others.get(2));
					DashboardTestData.insertAll(jdbcTemplate, other, sameCenter ? centerX : centerY,
							sameCenter ? staffX : staffY, intakes(random, random.nextInt(12)),
							disbursements(random, random.nextInt(10)));
				}
				assertThat(dashboardOf(farmerA, months)).as(context + " round=" + round).isEqualTo(baseline);
				assertThat(dashboardOf(farmerA, 6)).as(context + " round=" + round).isEqualTo(baselineDefault);
			}

			for (String other : others) {
				jdbcTemplate.update("DELETE FROM disbursement WHERE farmer_id = ? AND reversal_of_disbursement_id IS NOT NULL",
						other);
				jdbcTemplate.update("DELETE FROM disbursement WHERE farmer_id = ?", other);
				jdbcTemplate.update("DELETE FROM milk_intake_record WHERE farmer_id = ?", other);
			}
			assertThat(dashboardOf(farmerA, months)).as(context + " after removal").isEqualTo(baseline);
		}
	}
}
