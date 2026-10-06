package lk.lactoledger.db;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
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
@SpringBootTest(properties = {
		"DB_URL=jdbc:mysql://placeholder.invalid:3306/placeholder",
		"DB_USERNAME=placeholder",
		"DB_PASSWORD=placeholder",
		"CORS_ORIGIN=http://localhost:5173",
		"JWT_SECRET=test-only-fake-jwt-secret-32-bytes-minimum",
		"BANK_ACCOUNT_ENCRYPTION_KEY=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
		"NOTIFY_LK_USER_ID=test-user",
		"NOTIFY_LK_API_KEY=test-api-key"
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
}
