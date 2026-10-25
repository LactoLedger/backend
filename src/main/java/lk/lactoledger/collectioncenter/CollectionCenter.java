package lk.lactoledger.collectioncenter;

/** A Collection Center: ID, name, region and Disbursement cadence (SRS Appendix B.2, REQ-FUNC-FARMCC.5 and .8, DISB.11). */
public record CollectionCenter(String collectionCenterId, String name, String region,
		DisbursementFrequency disbursementFrequency) {
}
