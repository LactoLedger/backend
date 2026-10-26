package lk.lactoledger.notification;

import lk.lactoledger.auth.CallerScope;

import org.springframework.stereotype.Component;

/**
 * The one public door to the stored SMS Receipt numbers for an erasure (ADR-0015 D3, TBD-33 option (b)).
 * SmsReceiptRepository stays package-private (ADR-0009); this class only forwards. It changes no other receipt column:
 * the volume, quality figures and balance of a receipt belong to the retained financial records.
 */
@Component
public class SmsReceiptErasure {

	private final SmsReceiptRepository repository;

	SmsReceiptErasure(SmsReceiptRepository repository) {
		this.repository = repository;
	}

	/**
	 * Replaces the stored number of every SMS Receipt of the Farmer, in the caller's transaction.
	 *
	 * @param protectedPlaceholder the placeholder number, already protected with PiiProtector for this Farmer
	 * @return the number of receipts changed
	 */
	public int replaceNumbers(CallerScope scope, String farmerId, String protectedPlaceholder) {
		return repository.replaceNumbersOfFarmer(scope, farmerId, protectedPlaceholder);
	}
}
