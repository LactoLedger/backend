package lk.lactoledger.farmer;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.PhoneType;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Farmer registration and the consent gate (REQ-FUNC-FARMCC.1, .2, .7; REQ-FUNC-PDPA.2; ADR-0006 D1, D6, D7). Two
 * locks, as ADR-0005 G4 says: the role annotation here and the CallerScope check inside the repository.
 */
@Service
public class FarmerCCService {

	static final int MAX_MOBILE_NUMBER = 20;
	static final int MAX_CONTACT_DETAILS = 255;

	private final FarmerRepository repository;
	private final Clock clock;

	public FarmerCCService(FarmerRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	/**
	 * Registers a Farmer at the caller's own Collection Center, consent not yet captured. Input is trimmed; lengths
	 * are checked on the trimmed value, in characters as MySQL counts them.
	 *
	 * @throws MobileNumberRequiredException when the mobile number is null, empty or only whitespace
	 * @throws InvalidRequestException when phoneType is null, the mobile number is longer than 20 or the contact
	 *         details are longer than 255
	 * @throws DuplicateMobileNumberException when the mobile number is already registered
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional
	public Farmer registerFarmer(CallerScope scope, String mobileNumber, PhoneType phoneType, String contactDetails) {
		// The SRS defines no mobile number format (REQ-FUNC-FARMCC.7): only required, at most 20 characters, unique.
		if (mobileNumber == null || mobileNumber.isBlank()) {
			throw new MobileNumberRequiredException();
		}
		String mobile = mobileNumber.strip();
		String contact = contactDetails == null || contactDetails.isBlank() ? null : contactDetails.strip();
		if (phoneType == null || tooLong(mobile, MAX_MOBILE_NUMBER) || tooLong(contact, MAX_CONTACT_DETAILS)) {
			throw new InvalidRequestException();
		}
		return repository.insert(scope, new NewFarmer(mobile, phoneType, contact));
	}

	/**
	 * Records the physical-signature consent with the server clock (REQ-FUNC-FARMCC.2, REQ-FUNC-PDPA.2). First writer
	 * wins; a repeat call returns the stored record unchanged (idempotent).
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional
	public Farmer recordConsent(CallerScope scope, String farmerId) {
		// DATETIME has no fractional seconds; truncate so the stored value equals the clock reading.
		LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
		repository.markConsentCaptured(scope, farmerId, now);
		// Zero rows changed means missing, out of scope or already captured; the re-read tells them apart.
		return repository.findById(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
	}

	/**
	 * The consent gate. Epic 5 must call this before creating a Milk Intake Record (REQ-FUNC-FARMCC.2).
	 *
	 * @throws FarmerNotRegisteredException when the Farmer does not exist, belongs to another Collection Center or has
	 *         not completed consent; the three causes are indistinguishable
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional(readOnly = true)
	public RegisteredFarmer requireRegisteredFarmer(CallerScope scope, String farmerId) {
		Farmer farmer = repository.findById(scope, farmerId).filter(Farmer::registrationComplete)
				.orElseThrow(FarmerNotRegisteredException::new);
		return new RegisteredFarmer(farmer.farmerId(), farmer.collectionCenterId(), farmer.mobileNumber());
	}

	private static boolean tooLong(String value, int max) {
		return value != null && value.codePointCount(0, value.length()) > max;
	}
}
