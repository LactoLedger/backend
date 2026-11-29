package lk.lactoledger.db;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SharedMySqlContainerCapacityTest extends AbstractMySqlIntegrationTest {

	@Test
	void reqNfRely5_6_testDatabaseAcceptsEveryCachedContextPool() {
		Long max = jdbcTemplate.queryForObject("SELECT @@GLOBAL.max_connections", Long.class);

		assertThat(max).isGreaterThanOrEqualTo(320L);
	}
}
