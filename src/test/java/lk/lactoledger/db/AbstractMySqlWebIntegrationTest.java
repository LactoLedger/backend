package lk.lactoledger.db;

import javax.sql.DataSource;

import lk.lactoledger.notification.FakeSmsGatewayConfig;
import lk.lactoledger.notification.FakeSmsGatewayConfig.FakeSmsGatewayClient;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Base class for tests that need a real servlet container (RANDOM_PORT) and a real MySQL 8.4, so they talk real HTTP and
 * real multipart parsing (ADR-0013 D5). The MockMvc tests keep {@link AbstractMySqlIntegrationTest}; both share the
 * container and the fake settings. A web test cannot be {@code @Transactional}, so it commits and cleans up after itself.
 */
@Import(FakeSmsGatewayConfig.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@FakeApplicationEnvironment
public abstract class AbstractMySqlWebIntegrationTest {

	@ServiceConnection
	static final MySQLContainer MYSQL = SharedMySqlContainer.INSTANCE;

	@LocalServerPort
	protected int port;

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
