package lk.lactoledger.collectioncenter;

/** Body of POST /api/v1/collection-centers. No bean validation: the service rejects blanks with the generic message. */
public record CreateCollectionCenterRequest(String name, String region) {

	@Override
	public String toString() {
		return "CreateCollectionCenterRequest";
	}
}
