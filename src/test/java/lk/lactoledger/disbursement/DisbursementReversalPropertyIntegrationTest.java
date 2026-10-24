package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.ledger.LedgerAudit;
import lk.lactoledger.ledger.LedgerService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Property-style tests against a real database for INV-07 (a Reversal restores exactly the original effect) and INV-08
 * (flagging changes no core field and deletes nothing). A plain JUnit test draws a few random scenarios from a seeded
 * java.util.Random (the Spring context cannot be injected into a jqwik @Property without a new dependency), and every
 * assertion message carries the seed and the try number, so a failure can be replayed by fixing the seed below.
 * Traceability (SRS Appendix F): TC-BB-DISB-06, TC-BB-DISB-07, TC-WB-DISB-06, TC-WB-DISB-07.
 */
class DisbursementReversalPropertyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int TRIES = 6;
	private static final byte[] PDF = DisbursementTestSupport.PDF_TEXT.getBytes(StandardCharsets.UTF_8);

	@Autowired
	private DisbursementService service;
	@Autowired
	private LedgerService ledgerService;
	@Autowired
	private TransactionOperations transactions;
	@Autowired
	private ProofStorageProperties proofProperties;

	private DisbursementTestSupport support;
	private Path storageDir;
	private Set<String> filesBefore;
	private String center;
	private String adminId;
	private CenterScope scope;

	@BeforeEach
	void setUp() {
		support = new DisbursementTestSupport(jdbcTemplate);
		storageDir = Path.of(proofProperties.storageDir()).toAbsolutePath().normalize();
		filesBefore = DisbursementTestSupport.storedFiles(storageDir);
		center = support.center();
		adminId = support.admin(center, "test-hash");
		scope = new CenterScope(center);
		DisbursementTestSupport.actAsAdmin(adminId, center);
	}

	@AfterEach
	void cleanUp() throws Exception {
		for (String name : DisbursementTestSupport.newFiles(storageDir, filesBefore)) {
			Files.deleteIfExists(storageDir.resolve(name));
		}
		support.cleanUp();
	}

	private static String money(long cents) {
		return BigDecimal.valueOf(cents, 2).toPlainString();
	}

	private void confirm(String id) {
		service.uploadProofOfPayment(scope, id, new ProofUpload(PDF.length, new ByteArrayInputStream(PDF)));
	}

	private String confirmedDisbursement(String farmer, long cents, Random random) {
		String id = support.initiated(farmer, adminId, money(cents), random.nextBoolean() ? "BANK" : "CASH");
		confirm(id);
		return id;
	}

	// Given a random starting balance, a random Disbursement D, and random unrelated Intakes and other Disbursements
	//       before and after D
	// When D is confirmed, flagged and reversed
	// Then the final balance equals start plus every unrelated Intake minus every unrelated Disbursement (as if D had never
	//      been confirmed), D's decrease and the Reversal's increase are exact negatives, no resulting_balance was ever
	//      negative, and the replay is consistent (INV-07)
	@Test
	void invariant7_givenRandomHistory_whenOriginalFlaggedAndReversed_thenBalanceAsIfNeverConfirmed() {
		long seed = System.nanoTime();
		Random random = new Random(seed);
		for (int attempt = 0; attempt < TRIES; attempt++) {
			String context = "seed=" + seed + " try=" + attempt;
			long start = 20_000 + random.nextInt(80_000);
			String farmer = support.farmerBackedByLedger(center, money(start), random.nextBoolean());
			long expected = start;
			long running = start;

			if (random.nextBoolean()) {
				long intake = 1 + random.nextInt(50_000);
				support.applyIntake(transactions, ledgerService, center, farmer, money(intake));
				expected += intake;
				running += intake;
			}
			if (random.nextBoolean()) {
				long other = 1 + random.nextInt((int) (running / 4));
				confirmedDisbursement(farmer, other, random);
				expected -= other;
				running -= other;
			}
			long amount = 1 + random.nextInt((int) (running / 3));
			String original = confirmedDisbursement(farmer, amount, random);
			running -= amount;
			if (random.nextBoolean()) {
				long intake = 1 + random.nextInt(50_000);
				support.applyIntake(transactions, ledgerService, center, farmer, money(intake));
				expected += intake;
				running += intake;
			}
			if (random.nextBoolean()) {
				long other = 1 + random.nextInt((int) (running / 3));
				confirmedDisbursement(farmer, other, random);
				expected -= other;
				running -= other;
			}

			service.flagDisbursement(scope, original, new FlagRequest("random scenario"));
			ReversalResponse reversal = service.createReversal(scope, adminId, original, "random scenario",
					new ProofUpload(PDF.length, new ByteArrayInputStream(PDF)));

			assertThat(support.balance(farmer)).as(context).isEqualByComparingTo(money(expected));
			BigDecimal decrease = jdbcTemplate.queryForObject("SELECT amount FROM ledger_entry WHERE source_disbursement_id = ? "
					+ "AND event_type = 'DISBURSEMENT_DECREASE'", BigDecimal.class, original);
			BigDecimal increase = jdbcTemplate.queryForObject("SELECT amount FROM ledger_entry WHERE source_disbursement_id = ? "
					+ "AND event_type = 'REVERSAL_INCREASE'", BigDecimal.class, reversal.disbursementId());
			assertThat(decrease.add(increase)).as(context).isEqualByComparingTo("0.00");
			assertThat(increase).as(context).isEqualByComparingTo(money(amount));
			assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ledger_entry WHERE farmer_id = ? AND "
					+ "resulting_balance < 0", Integer.class, farmer)).as(context).isZero();
			LedgerAudit audit = ledgerService.replayBalance(scope, farmer);
			assertThat(audit.consistent()).as(context).isTrue();
		}
	}

	// Given several random CONFIRMED Disbursements, some flagged and some not
	// When the flagged ones are compared with a snapshot taken just before
	// Then farmer_id, amount, method, disbursement_date, frequency_context, staff and the proof reference are identical, the
	//      row still exists, the status is DISPUTED for flagged and CONFIRMED for the rest, and the Ledger did not move (INV-08)
	@Test
	void invariant8_givenRandomDisbursements_whenSomeFlagged_thenCoreFieldsIdenticalAndRowsKept() {
		long seed = System.nanoTime();
		Random random = new Random(seed);
		for (int attempt = 0; attempt < TRIES; attempt++) {
			String context = "seed=" + seed + " try=" + attempt;
			String farmer = support.farmerBackedByLedger(center, "900.00", true);
			List<String> ids = new ArrayList<>();
			int count = 2 + random.nextInt(3);
			for (int i = 0; i < count; i++) {
				ids.add(confirmedDisbursement(farmer, 1 + random.nextInt(10_000), random));
			}
			BigDecimal balance = support.balance(farmer);
			int entries = support.entryCount(farmer);

			for (String id : ids) {
				Map<String, Object> before = jdbcTemplate.queryForMap("SELECT farmer_id, amount, method, disbursement_date, "
						+ "frequency_context, initiating_staff_id, proof_of_payment_file_ref FROM disbursement "
						+ "WHERE disbursement_id = ?", id);
				boolean flag = random.nextBoolean();
				if (flag) {
					service.flagDisbursement(scope, id, new FlagRequest("reason " + random.nextInt(1000)));
				}
				assertThat(jdbcTemplate.queryForMap("SELECT farmer_id, amount, method, disbursement_date, frequency_context, "
						+ "initiating_staff_id, proof_of_payment_file_ref FROM disbursement WHERE disbursement_id = ?", id))
						.as(context).isEqualTo(before);
				assertThat(support.status(id)).as(context).isEqualTo(flag ? "DISPUTED" : "CONFIRMED");
			}
			assertThat(support.disbursementCount(farmer)).as(context).isEqualTo(count);
			assertThat(support.balance(farmer)).as(context).isEqualByComparingTo(balance);
			assertThat(support.entryCount(farmer)).as(context).isEqualTo(entries);
		}
	}
}
