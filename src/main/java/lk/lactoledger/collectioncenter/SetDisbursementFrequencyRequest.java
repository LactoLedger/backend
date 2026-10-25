package lk.lactoledger.collectioncenter;

/** Body of PUT /api/v1/collection-centers/{id}/disbursement-frequency. A missing or null value is checked in the service. */
public record SetDisbursementFrequencyRequest(DisbursementFrequency disbursementFrequency) {
}
