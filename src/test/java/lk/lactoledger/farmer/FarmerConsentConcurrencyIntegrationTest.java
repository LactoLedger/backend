package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * REQ-FUNC-FARMCC.2 under concurrency (ADR-0006 D6: first writer wins). Not @Transactional on purpose: the two
 * threads need committed rows, so this class deletes what it created. Repository level: no HTTP, no security context.
 * Traceability (SRS Appendix F): TC-BB-FARMCC-02.
 */
class FarmerConsentConcurrencyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int ROUNDS = 25;

	@Autowired
	private FarmerRepository repository;

	private final List<String> farmers = new ArrayList<>();
	private String center;

	@AfterEach
	void cleanUp() {
		farmers.forEach(id -> jdbcTemplate.update("DELETE FROM farmer WHERE farmer_id = ?", id));
		if (center != null) {
			jdbcTemplate.update("DELETE FROM collection_center WHERE collection_center_id = ?", center);
		}
	}

	// Given a Farmer without consent, and two callers racing with different timestamps
	// When both capture consent at the same moment (repeated for 25 Farmers)
	// Then exactly one update changes a row, and the stored timestamp is the winner's, never overwritten
	@Test
	void reqFuncFarmcc2_givenTwoParallelConsentCalls_whenRacing_thenExactlyOneUpdateAndFirstTimestampKept()
			throws Exception {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		center = db.center();
		CenterScope scope = new CenterScope(center);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < ROUNDS; round++) {
				String farmerId = db.farmer(center);
				farmers.add(farmerId);
				LocalDateTime a = LocalDateTime.of(2026, 10, 7, 4, 30, 15);
				LocalDateTime b = LocalDateTime.of(2026, 10, 7, 4, 30, 16);
				CyclicBarrier start = new CyclicBarrier(2);
				Future<Integer> first = pool.submit(race(start, scope, farmerId, a));
				Future<Integer> second = pool.submit(race(start, scope, farmerId, b));

				int changed = first.get() + second.get();

				assertThat(changed).as("rows changed in round %d", round).isEqualTo(1);
				LocalDateTime stored = jdbcTemplate.queryForObject(
						"SELECT consent_timestamp FROM farmer WHERE farmer_id = ?", LocalDateTime.class, farmerId);
				LocalDateTime winner = first.get() == 1 ? a : b;
				assertThat(stored).isEqualTo(winner);
			}
		}
		finally {
			pool.shutdownNow();
		}
	}

	private Callable<Integer> race(CyclicBarrier start, CenterScope scope, String farmerId, LocalDateTime at) {
		return () -> {
			start.await();
			return repository.markConsentCaptured(scope, farmerId, at);
		};
	}
}
