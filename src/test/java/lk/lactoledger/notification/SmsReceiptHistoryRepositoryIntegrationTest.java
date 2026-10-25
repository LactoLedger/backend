package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.List;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.common.Page;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

/**
 * TC-BB-PORTAL-02 and TC-WB-PORTAL-03 at the data layer, on a real MySQL 8.4: the repository called directly, no HTTP
 * and no service. All values are fake.
 */
@Transactional
class SmsReceiptHistoryRepositoryIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final LocalDateTime T0 = LocalDateTime.of(2026, 10, 1, 8, 0);

	@Autowired
	private SmsReceiptHistoryRepository repository;

	private String receipt(DbFixtures db, String farmerId, String centerId, int hour, String balance) {
		String intake = db.intake(farmerId, centerId);
		db.smsReceiptAt(intake, "0711111111", T0.plusHours(hour), balance);
		return intake;
	}

	// Given three Farmers with 2, 3 and 1 receipts (two at one center, one at another)
	// When findPage is called with one FarmerScope at a time
	// Then only that Farmer has rows back, newest first, with that Farmer count, and no mobile number is carried
	@Test
	void reqFuncPortal2_tcWbPortal03_givenThreeFarmers_whenFindPageForOne_thenOnlyThatFarmersRowsAndCount() {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		String centerX = db.center();
		String centerY = db.center();
		String fa = db.farmer(centerX);
		String fb = db.farmer(centerX);
		String fc = db.farmer(centerY);
		String a1 = receipt(db, fa, centerX, 0, "10.50");
		String a2 = receipt(db, fa, centerX, 1, "11.50");
		String b1 = receipt(db, fb, centerX, 0, "20.50");
		String b2 = receipt(db, fb, centerX, 1, "21.50");
		String b3 = receipt(db, fb, centerX, 2, "22.50");
		String c1 = receipt(db, fc, centerY, 5, "30.50");

		Page<ReceiptHistoryRow> a = repository.findPage(new FarmerScope(fa), 1, 20);
		assertThat(a.rows()).extracting(ReceiptHistoryRow::intakeId).containsExactly(a2, a1);
		assertThat(a.total()).isEqualTo(2);
		Page<ReceiptHistoryRow> b = repository.findPage(new FarmerScope(fb), 1, 20);
		assertThat(b.rows()).extracting(ReceiptHistoryRow::intakeId).containsExactly(b3, b2, b1);
		assertThat(b.total()).isEqualTo(3);
		Page<ReceiptHistoryRow> c = repository.findPage(new FarmerScope(fc), 1, 20);
		assertThat(c.rows()).extracting(ReceiptHistoryRow::intakeId).containsExactly(c1);
		assertThat(c.total()).isEqualTo(1);

		ReceiptHistoryRow top = a.rows().get(0);
		assertThat(top.accumulatedLedgerBalance()).isEqualByComparingTo("11.50");
		assertThat(top.volumeLiters()).isEqualByComparingTo("10.00");
		assertThat(top.deliveryTimestamp()).isEqualTo(T0.plusHours(1));
		assertThat(top.toString()).isEqualTo("ReceiptHistoryRow");
	}

	// Given a Farmer with three receipts
	// When pages of size 2 are requested, and a Farmer with no receipts and an unknown id are queried
	// Then the slices, the page and limit echoed back, and empty pages with total 0
	@Test
	void reqFuncPortal2_givenPagingAndEmptyCases_whenFindPage_thenSlicesAndEmptyPages() {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		String center = db.center();
		String fa = db.farmer(center);
		String empty = db.farmer(center);
		String r0 = receipt(db, fa, center, 0, "1.00");
		String r1 = receipt(db, fa, center, 1, "2.00");
		String r2 = receipt(db, fa, center, 2, "3.00");

		Page<ReceiptHistoryRow> first = repository.findPage(new FarmerScope(fa), 1, 2);
		Page<ReceiptHistoryRow> second = repository.findPage(new FarmerScope(fa), 2, 2);
		assertThat(first.rows()).extracting(ReceiptHistoryRow::intakeId).containsExactly(r2, r1);
		assertThat(second.rows()).extracting(ReceiptHistoryRow::intakeId).containsExactly(r0);
		assertThat(second.page()).isEqualTo(2);
		assertThat(second.limit()).isEqualTo(2);
		assertThat(second.total()).isEqualTo(3);
		assertThat(second.totalPages()).isEqualTo(2);
		assertThat(repository.findPage(new FarmerScope(empty), 1, 20).rows()).isEmpty();
		assertThat(repository.findPage(new FarmerScope(empty), 1, 20).total()).isZero();
		assertThat(repository.findPage(new FarmerScope("no-such-farmer"), 1, 20).rows()).isEmpty();
	}

	// Given a center with a Farmer who has a receipt
	// When the repository is called with a CenterScope (that center) or an AggregateScope
	// Then AccessDeniedException, because receipt history is for a Farmer only
	@Test
	void reqFuncPortal10_tcWbPortal03_givenCenterOrAggregateScope_whenFindPage_thenAccessDenied() {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		String center = db.center();
		receipt(db, db.farmer(center), center, 0, "1.00");

		for (CallerScope scope : List.of(new CenterScope(center), new AggregateScope())) {
			assertThatThrownBy(() -> repository.findPage(scope, 1, 20)).isInstanceOf(AccessDeniedException.class);
		}
	}
}
