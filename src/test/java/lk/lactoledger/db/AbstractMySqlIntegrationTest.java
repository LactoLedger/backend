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
 * The DB_* values below are inert placeholders that only satisfy application.yml; the connection
 * details from the container override them. No real secrets are used.
 * The container is a JVM-wide singleton (started once, stopped by Testcontainers' Ryuk on exit) because
 * Spring caches the context across test classes and a per-class container would leave it pointing at a stopped one.
 */
@Import(FakeSmsGatewayConfig.class)
@SpringBootTest(properties = {
		"DB_URL=jdbc:mysql://placeholder.invalid:3306/placeholder",
		"DB_USERNAME=placeholder",
		"DB_PASSWORD=placeholder",
		"CORS_ORIGIN=http://localhost:5173",
		"JWT_SECRET=test-only-fake-jwt-secret-32-bytes-minimum",
		"BANK_ACCOUNT_ENCRYPTION_KEY=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
		"PROOF_STORAGE_DIR=target/test-proofs",
		"PROOF_ENCRYPTION_KEY=ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=",
		"NOTIFY_LK_USER_ID=test-user",
		"NOTIFY_LK_API_KEY=test-api-key",
		"NOTIFY_LK_SENDER_ID=test-sender",
		"PRICING_BASE_RATE_PER_LITER=90.00",
		"PRICING_FAT_TIER_0_MIN=0.0",
		"PRICING_FAT_TIER_0_MULTIPLIER=0.90",
		"PRICING_FAT_TIER_1_MIN=3.0",
		"PRICING_FAT_TIER_1_MULTIPLIER=0.95",
		"PRICING_FAT_TIER_2_MIN=3.5",
		"PRICING_FAT_TIER_2_MULTIPLIER=1.00",
		"PRICING_FAT_TIER_3_MIN=4.0",
		"PRICING_FAT_TIER_3_MULTIPLIER=1.08",
		"PRICING_SNF_TIER_0_MIN=0.0",
		"PRICING_SNF_TIER_0_MULTIPLIER=0.90",
		"PRICING_SNF_TIER_1_MIN=8.0",
		"PRICING_SNF_TIER_1_MULTIPLIER=0.97",
		"PRICING_SNF_TIER_2_MIN=8.5",
		"PRICING_SNF_TIER_2_MULTIPLIER=1.00",
		"PRICING_SNF_TIER_3_MIN=9.0",
		"PRICING_SNF_TIER_3_MULTIPLIER=1.05"
})
public abstract class AbstractMySqlIntegrationTest {

	@ServiceConnection
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

	static {
		MYSQL.start();
	}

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
