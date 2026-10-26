package lk.lactoledger.pdpa;

import java.time.LocalDateTime;

import lk.lactoledger.auth.CallerScope;

/**
 * The erasure policy behind an ERASURE request (ADR-0015 D3). One method, so the policy can be swapped when TBD-33 is
 * decided. It runs inside the transaction of the fulfil call: if it throws, nothing it did stays and the request stays
 * OPEN.
 */
public interface ErasureHandler {

	/**
	 * Erases the personal data of a Farmer of the caller's center.
	 *
	 * @param now the server UTC time, written as {@code erased_at}
	 * @throws FarmerAlreadyErasedException when the Farmer is missing, out of scope or already erased
	 */
	ErasureConfirmation erase(CallerScope scope, String farmerId, LocalDateTime now);
}
