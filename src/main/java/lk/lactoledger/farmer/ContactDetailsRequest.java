package lk.lactoledger.farmer;

/** Body of PATCH /api/v1/farmers/{farmerId}/contact-details. Prints only its class name: it carries personal data. */
public record ContactDetailsRequest(String contactDetails) {

	@Override
	public String toString() {
		return "ContactDetailsRequest";
	}
}
