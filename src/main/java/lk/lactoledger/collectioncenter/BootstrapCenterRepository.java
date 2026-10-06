package lk.lactoledger.collectioncenter;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Pre-authentication repository: it takes no CallerScope because it runs at startup, before any caller exists
 * (ADR-0006 addendum 3, an exception to ADR-0005 G3). Used only by FirstAdminBootstrap, enforced by an arch test.
 * The advisory lock is bound to the connection, so the bootstrap calls these methods inside one transaction.
 */
@Repository
public class BootstrapCenterRepository {

	static final String LOCK_NAME = "lactoledger.bootstrap.first-admin";

	private final JdbcClient jdbc;

	public BootstrapCenterRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** @return true when the MySQL advisory lock was obtained within the given seconds */
	public boolean tryLock(int seconds) {
		Integer result = jdbc.sql("SELECT GET_LOCK(:name, :seconds)").param("name", LOCK_NAME)
				.param("seconds", seconds).query(Integer.class).single();
		return result != null && result == 1;
	}

	public void unlock() {
		jdbc.sql("SELECT RELEASE_LOCK(:name)").param("name", LOCK_NAME).query(Integer.class).optional();
	}

	public List<String> findIdsByNameAndRegion(String name, String region) {
		return jdbc.sql("SELECT collection_center_id FROM collection_center WHERE name = :name AND region = :region")
				.param("name", name).param("region", region).query(String.class).list();
	}

	/** @return the new Collection Center id */
	public String insert(String name, String region) {
		String id = UUID.randomUUID().toString();
		jdbc.sql("INSERT INTO collection_center (collection_center_id, name, region) "
				+ "VALUES (:id, :name, :region)").param("id", id).param("name", name).param("region", region).update();
		return id;
	}
}
