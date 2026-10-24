package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.ledger.InsufficientLedgerBalanceException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Confirmation under concurrency on a real MySQL 8.4 (REQ-FUNC-DISB.5, INV-04, INV-05, REQ-NF-RELY-5.5; ADR-0008 D1, D4;
 * ADR-0010 D5 to D7). Real threads, each with its own Admin security context and its own transaction. Not @Transactional;
 * the class deletes what it created. Thread counts are PLACEHOLDERS (TBD-15). Fake values only.
 * Traceability (SRS Appendix F): TC-BB-DISB-05, TC-WB-DISB-05.
 */
class DisbursementProofConcurrencyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int THREADS = 8;
	private static final int TIMEOUT_SECONDS = 60;
	private static final byte[] PDF = DisbursementTestSupport.PDF_TEXT.getBytes(StandardCharsets.UTF_8);

	@Autowired
	private DisbursementService service;
	@Autowired
	private ProofStorageProperties proofProperties;

	private DisbursementTestSupport support;
	private Path storageDir;
	private Set<String> filesBefore;
	private String center;
	private String adminId;

	@BeforeEach
	void setUp() {
		support = new DisbursementTestSupport(jdbcTemplate);
		storageDir = Path.of(proofProperties.storageDir()).toAbsolutePath().normalize();
		filesBefore = DisbursementTestSupport.storedFiles(storageDir);
		center = support.center();
		adminId = support.admin(center, "test-hash");
	}

	@AfterEach
	void cleanUp() throws Exception {
		for (String name : DisbursementTestSupport.newFiles(storageDir, filesBefore)) {
			Files.deleteIfExists(storageDir.resolve(name));
		}
		support.cleanUp();
	}

	/** Runs the upload for every id at the same moment; the result per task is null on success or the exception. */
	private List<Throwable> uploadInParallel(List<String> disbursementIds) throws Exception {
		CyclicBarrier start = new CyclicBarrier(disbursementIds.size());
		ExecutorService pool = Executors.newFixedThreadPool(disbursementIds.size());
		try {
			List<Future<Throwable>> futures = new ArrayList<>();
			for (String id : disbursementIds) {
				futures.add(pool.submit(() -> {
					DisbursementTestSupport.actAsAdmin(adminId, center);
					try {
						start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
						service.uploadProofOfPayment(new CenterScope(center), id,
								new ProofUpload(PDF.length, new ByteArrayInputStream(PDF)));
						return null;
					}
					catch (RuntimeException failed) {
						return failed;
					}
					finally {
						DisbursementTestSupport.clearSecurity();
					}
				}));
			}
			List<Throwable> results = new ArrayList<>();
			for (Future<Throwable> future : futures) {
				try {
					results.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
				}
				catch (ExecutionException e) {
					results.add(e.getCause());
				}
			}
			return results;
		}
		finally {
			pool.shutdownNow();
		}
	}

	// Given one INITIATED Disbursement of 30.00 for a Farmer with 100.00, and 8 threads
	// When all upload a Proof of Payment for it at the same moment
	// Then exactly one succeeds and the others get 409 (not awaiting proof); there is one ledger entry beyond the
	//      starting one, the balance dropped once to 70.00, and exactly one stored file remains
	@Test
	void reqFuncDisb5_givenManyUploadsForOneDisbursement_whenParallel_thenExactlyOneConfirmsAndOneFileRemains()
			throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String disbursement = support.initiated(farmer, adminId, "30.00", "CASH");

		List<Throwable> results = uploadInParallel(java.util.Collections.nCopies(THREADS, disbursement));

		assertThat(results.stream().filter(r -> r == null).count()).isEqualTo(1);
		assertThat(results.stream().filter(r -> r != null)).hasSize(THREADS - 1)
				.allSatisfy(r -> assertThat(r).isInstanceOf(DisbursementNotAwaitingProofException.class));
		assertThat(support.status(disbursement)).isEqualTo("CONFIRMED");
		assertThat(support.entryCount(farmer)).isEqualTo(2);
		assertThat(support.balance(farmer)).isEqualByComparingTo("70.00");
		Set<String> added = DisbursementTestSupport.newFiles(storageDir, filesBefore);
		assertThat(added).hasSize(1);
		assertThat(support.fileRef(disbursement) + ".enc").isEqualTo(added.iterator().next());
	}

	// Given two INITIATED Disbursements of 60.00 each for a Farmer with 100.00 (each passed the creation-time hint)
	// When both are confirmed in parallel
	// Then exactly one succeeds and the other gets InsufficientLedgerBalanceException; the balance is 40.00, never
	//      negative; the loser is still INITIATED with no reference and no ledger entry, and its file is deleted
	@Test
	void invariant4_givenTwoDisbursementsExceedingBalance_whenConfirmedInParallel_thenOneWinsAndLoserKeepsNothing()
			throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String first = support.initiated(farmer, adminId, "60.00", "CASH");
		String second = support.initiated(farmer, adminId, "60.00", "BANK");

		List<Throwable> results = uploadInParallel(List.of(first, second));

		assertThat(results.stream().filter(r -> r == null).count()).isEqualTo(1);
		assertThat(results.stream().filter(r -> r != null).findFirst().orElseThrow())
				.isInstanceOf(InsufficientLedgerBalanceException.class);
		assertThat(support.balance(farmer)).isEqualByComparingTo("40.00");
		assertThat(support.entryCount(farmer)).isEqualTo(2);
		String winner = "CONFIRMED".equals(support.status(first)) ? first : second;
		String loser = winner.equals(first) ? second : first;
		assertThat(support.status(winner)).isEqualTo("CONFIRMED");
		assertThat(support.status(loser)).isEqualTo("INITIATED");
		assertThat(support.fileRef(loser)).isNull();
		Set<String> added = DisbursementTestSupport.newFiles(storageDir, filesBefore);
		assertThat(added).hasSize(1);
		assertThat(support.fileRef(winner) + ".enc").isEqualTo(added.iterator().next());
	}
}
