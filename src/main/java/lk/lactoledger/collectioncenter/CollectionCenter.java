package lk.lactoledger.collectioncenter;

/** A Collection Center: ID, name and region only (SRS Appendix B.2, REQ-FUNC-FARMCC.5 and .8). */
public record CollectionCenter(String collectionCenterId, String name, String region) {
}
