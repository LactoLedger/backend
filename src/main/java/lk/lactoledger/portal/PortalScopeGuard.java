package lk.lactoledger.portal;

import java.util.Arrays;
import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * REQ-FUNC-PORTAL.10 (ADR-0014 D2): a portal request may not name another Farmer or any Collection Center. The scope
 * itself always comes from the token; this only rejects a request that tries to say otherwise.
 */
@Component
public class PortalScopeGuard {

	static final String FARMER_ID = "farmerId";
	static final String COLLECTION_CENTER_ID = "collectionCenterId";

	/**
	 * @param ownFarmerId the caller's own Farmer id, from the verified token
	 * @param parameters  the request's query parameters
	 * @throws NotAuthorizedResourceException for a {@code farmerId} other than the caller's own, or any
	 *                                        {@code collectionCenterId}
	 */
	public void check(String ownFarmerId, Map<String, String[]> parameters) {
		if (parameters.containsKey(COLLECTION_CENTER_ID) || namesAnother(ownFarmerId, parameters.get(FARMER_ID))) {
			throw new NotAuthorizedResourceException();
		}
	}

	private static boolean namesAnother(String ownFarmerId, String[] farmerIds) {
		return farmerIds != null && Arrays.stream(farmerIds).anyMatch(id -> !ownFarmerId.equals(id));
	}
}
