package lk.lactoledger.pdpa;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.disbursement.FarmerDisbursementHistoryRepository;
import lk.lactoledger.farmer.FarmerExportReader;
import lk.lactoledger.inquiry.InquiryRepository;
import lk.lactoledger.intake.FarmerIntakeHistoryRepository;
import lk.lactoledger.ledger.LedgerService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds the ACCESS export of a Data Subject request (ADR-0015 D6, D13). Read-only, never stores or logs the result. Every
 * part is read through the owning module with the caller's scope plus the Farmer id: no SQL on another module's table
 * lives here, and nothing here does arithmetic on a balance (the Ledger entries are listed as they are stored). The
 * profile comes from {@link FarmerExportReader}, so the stored form of the contact and bank fields can change without
 * touching this class.
 */
@Service
public class DataSubjectExportService {

	private final FarmerExportReader profiles;
	private final FarmerIntakeHistoryRepository intakes;
	private final FarmerDisbursementHistoryRepository disbursements;
	private final InquiryRepository inquiries;
	private final LedgerService ledger;

	public DataSubjectExportService(FarmerExportReader profiles, FarmerIntakeHistoryRepository intakes,
			FarmerDisbursementHistoryRepository disbursements, InquiryRepository inquiries, LedgerService ledger) {
		this.profiles = profiles;
		this.intakes = intakes;
		this.disbursements = disbursements;
		this.inquiries = inquiries;
		this.ledger = ledger;
	}

	/**
	 * @throws lk.lactoledger.common.ResourceNotFoundException when the Farmer is missing or belongs to another
	 *         Collection Center
	 */
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.FULFIL_DATA_SUBJECT_REQUEST)
	@Transactional(readOnly = true)
	public DataSubjectExport export(CallerScope scope, String farmerId) {
		return new DataSubjectExport(profiles.read(scope, farmerId), intakes.findAllOfFarmer(scope, farmerId),
				disbursements.findAllOfFarmer(scope, farmerId), inquiries.findAllOfFarmer(scope, farmerId),
				ledger.listEntries(scope, farmerId));
	}
}
