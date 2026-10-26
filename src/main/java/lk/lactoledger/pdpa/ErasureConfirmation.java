package lk.lactoledger.pdpa;

/**
 * What the Collection Center Admin gets back for a fulfilled ERASURE request (ADR-0015 D3, D6). It says what was done to
 * the personal fields and that the financial records are retained, and nothing else about law.
 */
public record ErasureConfirmation(String farmerId, String message) {

	public static final String RETAINED_MESSAGE = "The Farmer's personal data was erased. Financial records "
			+ "(Ledger entries, Milk Intake Records and Disbursements) are retained.";

	public static ErasureConfirmation of(String farmerId) {
		return new ErasureConfirmation(farmerId, RETAINED_MESSAGE);
	}
}
