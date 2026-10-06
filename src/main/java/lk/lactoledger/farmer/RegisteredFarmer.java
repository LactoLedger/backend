package lk.lactoledger.farmer;

/** What Epic 5 needs once the consent gate has passed. Never printed, because it carries a mobile number. */
public record RegisteredFarmer(String farmerId, String collectionCenterId, String mobileNumber) {

	@Override
	public String toString() {
		return "RegisteredFarmer";
	}
}
