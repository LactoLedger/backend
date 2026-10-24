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
import java.util.function.Supplier;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Flag and Reversal under concurrency on a real MySQL 8.4 (REQ-FUNC-DISB.6, .7; INV-07, INV-08; REQ-NF-RELY-5.5;
 * ADR-0011 D3, D5). Real threads, each with its own Admin security context and transaction. Not @Transactional; the
 * class deletes what it created. Thread counts are PLACEHOLDERS (TBD-15). Fake values only.
 * Traceability (SRS Appendix F): TC-BB-DISB-06, TC-BB-DISB-07, TC-WB-DISB-06, TC-WB-DISB-07.
 */
class DisbursementReversalConcurrencyIntegrationTest extends AbstractMySqlIntegrationTest {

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
	private CenterScope scope;

	@BeforeEach
	void setUp() {
		support = new DisbursementTestSupport(jdbcTemplate);
		storageDir = Path.of(proofProperties.storageDir()).toAbsolutePath().normalize();
		filesBefore = DisbursementTestSupport.storedFiles(storageDir);
		center = support.center();
		adminId = support.admin(center, "test-hash");
		scope = new CenterScope(center);
	}

	@AfterEach
	void cleanUp() throws Exception {
		for (String name : DisbursementTestSupport.newFiles(storageDir, filesBefore)) {
			Files.deleteIfExists(storageDir.resolve(name));
		}
		support.cleanUp();
	}

	/** Runs the task in N threads at the same moment; each result is null on success or the exception thrown. */
	private List<Throwable> inParallel(int threads, Supplier<Object> task) throws Exception {
		CyclicBarrier start = new CyclicBarrier(threads);
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		try {
			List<Future<Throwable>> futures = new ArrayList<>();
			for (int i = 0; i < threads; i++) {
				futures.add(pool.submit(() -> {
					DisbursementTestSupport.actAsAdmin(adminId, center);
					try {
						start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
						task.get();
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

	private String confirmedAndFlagged(String farmer, String amount) {
		String id = support.initiated(farmer, adminId, amount, "CASH");
		DisbursementTestSupport.actAsAdmin(adminId, center);
		service.uploadProofOfPayment(scope, id, new ProofUpload(PDF.length, new ByteArrayInputStream(PDF)));
		service.flagDisbursement(scope, id, new FlagRequest("wrong amount"));
		DisbursementTestSupport.clearSecurity();
		return id;
	}

	// Given a flagged original of 30.00 for a Farmer with 100.00 (balance 70.00 after its confirmation), and 8 threads
	// When all create its Reversal at the same moment
	// Then exactly one succeeds and the others get DisbursementAlreadyReversedException; there is one Reversal row, one
	//      REVERSAL_INCREASE entry, the balance is restored once to 100.00, and exactly one justification file remains
	@Test
	void reqFuncDisb7_givenManyReversalsOfOneOriginal_whenParallel_thenExactlyOneSucceedsAndOneFileRemains()
			throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String original = confirmedAndFlagged(farmer, "30.00");
		Set<String> files = DisbursementTestSupport.storedFiles(storageDir);

		List<Throwable> results = inParallel(THREADS, () -> service.createReversal(scope, adminId, original, "reason",
				new ProofUpload(PDF.length, new ByteArrayInputStream(PDF))));

		assertThat(results.stream().filter(r -> r == null).count()).isEqualTo(1);
		assertThat(results.stream().filter(r -> r != null)).hasSize(THREADS - 1)
				.allSatisfy(r -> assertThat(r).isInstanceOf(DisbursementAlreadyReversedException.class));
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM disbursement WHERE reversal_of_disbursement_id = ?",
				Integer.class, original)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ledger_entry WHERE farmer_id = ? AND "
				+ "event_type = 'REVERSAL_INCREASE'", Integer.class, farmer)).isEqualTo(1);
		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
		assertThat(DisbursementTestSupport.newFiles(storageDir, files)).hasSize(1);
	}

	// Given one CONFIRMED Disbursement and 8 threads
	// When all flag it at the same moment
	// Then exactly one succeeds and the others get DisbursementNotFlaggableException; it is DISPUTED once with one reason
	//      and the Ledger did not move
	@Test
	void reqFuncDisb6_givenManyFlagsOfOneDisbursement_whenParallel_thenExactlyOneSucceeds() throws Exception {
		String farmer = support.farmerBackedByLedger(center, "100.00", false);
		String id = support.initiated(farmer, adminId, "30.00", "CASH");
		DisbursementTestSupport.actAsAdmin(adminId, center);
		service.uploadProofOfPayment(scope, id, new ProofUpload(PDF.length, new ByteArrayInputStream(PDF)));
		DisbursementTestSupport.clearSecurity();
		int entries = support.entryCount(farmer);

		List<Throwable> results = inParallel(THREADS, () -> service.flagDisbursement(scope, id, new FlagRequest("why")));

		assertThat(results.stream().filter(r -> r == null).count()).isEqualTo(1);
		assertThat(results.stream().filter(r -> r != null)).hasSize(THREADS - 1)
				.allSatisfy(r -> assertThat(r).isInstanceOf(DisbursementNotFlaggableException.class));
		assertThat(support.status(id)).isEqualTo("DISPUTED");
		assertThat(support.balance(farmer)).isEqualByComparingTo("70.00");
		assertThat(support.entryCount(farmer)).isEqualTo(entries);
	}
}
