package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.ledger.InsufficientLedgerBalanceException;
import lk.lactoledger.ledger.LedgerAudit;
import lk.lactoledger.ledger.LedgerService;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Property-style test of the confirmation against a real database (REQ-FUNC-DISB.5, INV-04, INV-05, REQ-FUNC-LEDGER.3,
 * .7). jqwik generates the inputs (it does not run the Spring context for a @Property method, and no extra dependency is
 * allowed), and a plain JUnit test drives them, a few tries only because every try uses a real database. For a random
 * starting balance and random Disbursement amounts: create them all, upload proofs in random order, then check the
 * balance, the ledger entries, the statuses and the stored files together.
 * Traceability (SRS Appendix F): TC-BB-DISB-05, TC-WB-DISB-05.
 */
class DisbursementConfirmationPropertyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int TRIES = 8;
	private static final byte[] PDF = DisbursementTestSupport.PDF_TEXT.getBytes(StandardCharsets.UTF_8);

	@Autowired
	private DisbursementService service;
	@Autowired
	private LedgerService ledgerService;
	@Autowired
	private ProofStorage storage;
	@Autowired
	private ProofStorageProperties proofProperties;

	private DisbursementTestSupport support;
	private Path storageDir;
	private Set<String> filesBefore;

	@BeforeEach
	void setUp() {
		support = new DisbursementTestSupport(jdbcTemplate);
		storageDir = Path.of(proofProperties.storageDir()).toAbsolutePath().normalize();
		filesBefore = DisbursementTestSupport.storedFiles(storageDir);
	}

	@AfterEach
	void cleanUp() throws Exception {
		for (String name : DisbursementTestSupport.newFiles(storageDir, filesBefore)) {
			Files.deleteIfExists(storageDir.resolve(name));
		}
		support.cleanUp();
	}

	private static Arbitrary<List<Integer>> amountsInCents() {
		return Arbitraries.integers().between(1, 30_000).list().ofMinSize(2).ofMaxSize(5);
	}

	// Given a random starting balance and 2 to 5 random INITIATED Disbursements (BANK and CASH mixed)
	// When their proofs are uploaded in a random order
	// Then at the end: the balance is the start minus the sum of the CONFIRMED amounts and never negative; every CONFIRMED
	//      one has exactly one ledger entry of its negated amount and a readable stored file; every rejected one is
	//      still INITIATED with no ledger entry, no reference and no stored file; the untouched ones never changed the
	//      balance; and the Ledger replay says consistent
	@Test
	void invariant5_givenRandomBalanceAndAmounts_whenUploadedInRandomOrder_thenLedgerAndFilesMatchConfirmedOnly()
			throws Exception {
		Random random = new Random(Arbitraries.longs().sample());
		String center = support.center();
		String adminId = support.admin(center, "test-hash");
		DisbursementTestSupport.actAsAdmin(adminId, center);
		CenterScope scope = new CenterScope(center);

		for (int attempt = 0; attempt < TRIES; attempt++) {
			long startCents = Arbitraries.longs().between(0, 60_000).sample();
			List<Integer> amounts = amountsInCents().sample();
			String farmer = support.farmerBackedByLedger(center, BigDecimal.valueOf(startCents, 2).toPlainString(),
					true);
			if (startCents == 0) {
				// A zero balance has no backing entry worth asserting; the farmer row alone is the start.
				jdbcTemplate.update("DELETE FROM ledger_entry WHERE farmer_id = ?", farmer);
			}
			Set<String> before = DisbursementTestSupport.storedFiles(storageDir);
			List<String> ids = new ArrayList<>();
			for (int i = 0; i < amounts.size(); i++) {
				String amount = BigDecimal.valueOf(amounts.get(i), 2).toPlainString();
				ids.add(support.initiated(farmer, adminId, amount, i % 2 == 0 ? "BANK" : "CASH"));
			}
			int entriesAtStart = support.entryCount(farmer);
			Collections.shuffle(ids, random);

			BigDecimal confirmedSum = BigDecimal.ZERO;
			int confirmed = 0;
			for (String id : ids) {
				try {
					service.uploadProofOfPayment(scope, id, new ProofUpload(PDF.length, new ByteArrayInputStream(PDF)));
				}
				catch (InsufficientLedgerBalanceException rejected) {
					// Expected for an amount larger than what is left.
				}
			}

			for (String id : ids) {
				BigDecimal amount = jdbcTemplate.queryForObject("SELECT amount FROM disbursement WHERE disbursement_id = ?",
						BigDecimal.class, id);
				if ("CONFIRMED".equals(support.status(id))) {
					confirmed++;
					confirmedSum = confirmedSum.add(amount);
					assertThat(jdbcTemplate.queryForList(
							"SELECT amount FROM ledger_entry WHERE source_disbursement_id = ?", BigDecimal.class, id))
							.hasSize(1).first().satisfies(a -> assertThat(a).isEqualByComparingTo(amount.negate()));
					assertThat(storage.read(support.fileRef(id))).isEqualTo(PDF);
				}
				else {
					assertThat(support.status(id)).isEqualTo("INITIATED");
					assertThat(support.fileRef(id)).isNull();
					assertThat(jdbcTemplate.queryForObject(
							"SELECT COUNT(*) FROM ledger_entry WHERE source_disbursement_id = ?", Integer.class, id))
							.isZero();
				}
			}
			BigDecimal expected = BigDecimal.valueOf(startCents, 2).subtract(confirmedSum);
			assertThat(support.balance(farmer)).isEqualByComparingTo(expected);
			assertThat(support.balance(farmer).signum()).isGreaterThanOrEqualTo(0);
			assertThat(support.entryCount(farmer)).isEqualTo(entriesAtStart + confirmed);
			assertThat(DisbursementTestSupport.newFiles(storageDir, before)).hasSize(confirmed);
			LedgerAudit audit = ledgerService.replayBalance(scope, farmer);
			assertThat(audit.consistent()).isTrue();
		}
	}
}
