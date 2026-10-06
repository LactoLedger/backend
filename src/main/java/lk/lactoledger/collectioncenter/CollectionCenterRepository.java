package lk.lactoledger.collectioncenter;

import java.util.UUID;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Writes Collection Centers (SRS Appendix B.2). Every method takes a CallerScope (ADR-0005, G3); creating a center is a
 * Collection Center caller's action (Admin-only, enforced in the service, ADR-0006 D5). Reading is not built yet.
 */
@Repository
public class CollectionCenterRepository {

	private static final String INSERT = "INSERT INTO collection_center (collection_center_id, name, region) "
			+ "VALUES (:collectionCenterId, :name, :region)";

	private final JdbcClient jdbc;

	public CollectionCenterRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** @throws AccessDeniedException when the scope is not a Collection Center scope */
	public CollectionCenter insert(CallerScope scope, String name, String region) {
		if (!(scope instanceof CenterScope)) {
			throw new AccessDeniedException("Only a Collection Center caller may create a Collection Center");
		}
		String id = UUID.randomUUID().toString();
		jdbc.sql(INSERT).param("collectionCenterId", id).param("name", name).param("region", region).update();
		return new CollectionCenter(id, name, region);
	}
}
