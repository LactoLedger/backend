package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionOperations;

/**
 * The first-Admin bootstrap under concurrency (ADR-0006 addendum 3 (f), the MySQL advisory lock). Not @Transactional
 * on purpose: each thread needs its own connection and committed rows. Deletes what it created. Values are fake.
 */
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class BootstrapConcurrencyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int ROUNDS = 5;

	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private BootstrapCenterRepository centers;
	@Autowired
	private BootstrapAdminRepository admins;
	@Autowired
	private TransactionOperations transactions;

	private final List<String> centerNames = new ArrayList<>();

	@AfterEach
	void cleanUp() {
		for (String name : centerNames) {
			jdbcTemplate.update("DELETE FROM collection_center_staff WHERE collection_center_id IN "
					+ "(SELECT collection_center_id FROM collection_center WHERE name = ?)", name);
			jdbcTemplate.update("DELETE FROM collection_center WHERE name = ?", name);
		}
	}

	// Given two runners with the same variables
	// When they run at the same moment (repeated for five different centers)
	// Then exactly one center and one admin exist afterwards
	@Test
	void reqFuncFarmcc6_tbd18_givenTwoParallelRuns_whenRacing_thenExactlyOneCenterAndOneAdmin() throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < ROUNDS; round++) {
				String name = "Race-" + UUID.randomUUID().toString().substring(0, 12);
				String username = "race-" + UUID.randomUUID().toString().substring(0, 12);
				centerNames.add(name);
				BootstrapProperties properties = new BootstrapProperties(name, "Central", username,
						encoder.encode("Race-Pass-123"));
				CyclicBarrier start = new CyclicBarrier(2);
				List<Future<?>> runs = new ArrayList<>();
				for (int i = 0; i < 2; i++) {
					runs.add(pool.submit(() -> {
						start.await();
						new FirstAdminBootstrap(properties, centers, admins, transactions).bootstrap();
						return null;
					}));
				}
				for (Future<?> run : runs) {
					run.get();
				}

				assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM collection_center WHERE name = ?",
						Integer.class, name)).as("centers in round %d", round).isEqualTo(1);
				assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM collection_center_staff WHERE username = ?",
						Integer.class, username)).as("admins in round %d", round).isEqualTo(1);
			}
		}
		finally {
			pool.shutdownNow();
		}
	}
}
