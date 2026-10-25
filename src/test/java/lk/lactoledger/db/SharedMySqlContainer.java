package lk.lactoledger.db;

import org.testcontainers.mysql.MySQLContainer;

/**
 * The one MySQL 8.4 container of the test JVM (same image as docker-compose.yml), started once and stopped by
 * Testcontainers' Ryuk on exit. A singleton because Spring caches the context across test classes and a per-class
 * container would leave it pointing at a stopped one. Both integration bases use it.
 */
final class SharedMySqlContainer {

	static final MySQLContainer INSTANCE = new MySQLContainer("mysql:8.4");

	static {
		INSTANCE.start();
	}

	private SharedMySqlContainer() {
	}
}
