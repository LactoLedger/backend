package lk.lactoledger.farmer;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.common.security.BankAccountProtector;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads one Farmer's profile for the ACCESS export of a Data Subject request (ADR-0015 D6). Lives in the farmer
 * package because the account number is revealed here and only its last four characters leave the package
 * (ADR-0006 D3). The pdpa package never sees the stored column, so a later change to how the contact and bank fields are
 * stored changes this class and the repository, not the pdpa code.
 */
@Service
public class FarmerExportReader {

	static final int LAST_DIGITS = 4;
	/** Same rule as the masked number of the bank details response: shorter numbers are not shown at all. */
	static final int SHOW_MIN_LENGTH = 8;

	private final FarmerRepository repository;
	private final BankAccountProtector protector;

	public FarmerExportReader(FarmerRepository repository, BankAccountProtector protector) {
		this.repository = repository;
		this.protector = protector;
	}

	/** @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center */
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.FULFIL_DATA_SUBJECT_REQUEST)
	@Transactional(readOnly = true)
	public FarmerExportProfile read(CallerScope scope, String farmerId) {
		FarmerExportRow row = repository.findExportRow(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
		return row.erasedAt() == null ? profile(row) : erasedProfile(row);
	}

	private FarmerExportProfile profile(FarmerExportRow row) {
		return new FarmerExportProfile(row.farmerId(), row.mobileNumber(), row.phoneType(), row.contactDetails(),
				row.consentTimestamp(), row.bankName(), row.accountHolderName(), lastFour(row), null);
	}

	/** The stored values are the placeholder (D3), not personal data: they are shown as erased. */
	private static FarmerExportProfile erasedProfile(FarmerExportRow row) {
		return new FarmerExportProfile(row.farmerId(), null, row.phoneType(), null, row.consentTimestamp(), null, null,
				null, row.erasedAt());
	}

	private String lastFour(FarmerExportRow row) {
		if (row.protectedAccountNumber() == null) {
			return null;
		}
		String number = protector.reveal(row.farmerId(), row.protectedAccountNumber());
		return number.length() >= SHOW_MIN_LENGTH ? number.substring(number.length() - LAST_DIGITS) : null;
	}
}
