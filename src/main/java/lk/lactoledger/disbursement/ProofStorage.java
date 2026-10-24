package lk.lactoledger.disbursement;

/**
 * Where Proof of Payment files live (ADR-0010 D4). Implementations keep the content encrypted at rest and hand out an
 * opaque reference, never a path. Only DisbursementService uses it. Object storage can replace the local
 * implementation without touching the callers.
 */
public interface ProofStorage {

	/** Stores the content and returns its opaque reference, {@code "<uuid>.<ext>"}. */
	String save(ProofFileType type, byte[] content);

	/**
	 * The stored content.
	 *
	 * @throws IllegalStateException when the reference is unknown, malformed or the stored file cannot be read
	 */
	byte[] read(String reference);

	/** Removes the file if it exists. Never throws and never logs the reference. */
	void deleteQuietly(String reference);
}
