package lk.lactoledger.db;

import org.testcontainers.mysql.MySQLContainer;

/**
 * The one MySQL 8.4 container of the test JVM (same image as docker-compose.yml), started once and stopped by
 * Testcontainers' Ryuk on exit. A singleton because Spring caches the context across test classes and a per-class
 * container would leave it pointing at a stopped one. Both integration bases use it. The raised connection limit
 * covers 32 cached contexts x 10 pooled connections.
 */
final class SharedMySqlContainer {

	static final MySQLContainer INSTANCE = new MySQLContainer("mysql:8.4").withCommand("--max-connections=500");

	static {
		INSTANCE.start();
	}

	private SharedMySqlContainer() {
	}
}
