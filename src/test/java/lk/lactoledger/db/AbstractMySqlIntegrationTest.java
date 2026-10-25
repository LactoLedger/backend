package lk.lactoledger.db;

import javax.sql.DataSource;

import lk.lactoledger.notification.FakeSmsGatewayConfig;
import lk.lactoledger.notification.FakeSmsGatewayConfig.FakeSmsGatewayClient;

import org.junit.jupiter.api.BeforeEach;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Base class for integration tests that need a real MySQL 8.4 (same image as docker-compose.yml).
 * The container is wired in through @ServiceConnection, so the DataSource never points at the local
 * docker-compose database; Flyway runs against the container when the Spring context starts.
 * The settings are in {@link FakeApplicationEnvironment}; the container is the JVM-wide singleton in
 * {@link SharedMySqlContainer}, shared with {@link AbstractMySqlWebIntegrationTest}.
 */
@Import(FakeSmsGatewayConfig.class)
@SpringBootTest
@FakeApplicationEnvironment
public abstract class AbstractMySqlIntegrationTest {

	@ServiceConnection
	static final MySQLContainer MYSQL = SharedMySqlContainer.INSTANCE;

	@Autowired
	protected DataSource dataSource;

	@Autowired
	protected JdbcTemplate jdbcTemplate;

	@Autowired
	protected FakeSmsGatewayClient fakeSmsGateway;

	/** Real HTTP must never leave the test JVM: every context uses the fake gateway, reset for each test. */
	@BeforeEach
	void resetFakeSmsGateway() {
		fakeSmsGateway.reset();
	}
}
