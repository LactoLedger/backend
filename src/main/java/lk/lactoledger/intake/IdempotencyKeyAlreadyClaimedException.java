package lk.lactoledger.intake;

/**
 * Internal signal, never shown to a client: the key is already stored for this center. It is a RuntimeException so the
 * transaction that raised it rolls back and ends before the original is read in a new one (ADR-0019 D4). It carries
 * the hash of the request that tried to claim, so the caller can compare it without hashing twice.
 */
class IdempotencyKeyAlreadyClaimedException extends RuntimeException {

	private final String requestHash;

	IdempotencyKeyAlreadyClaimedException(String requestHash, Throwable cause) {
		super("Idempotency key already claimed", cause);
		this.requestHash = requestHash;
	}

	String requestHash() {
		return requestHash;
	}
}
