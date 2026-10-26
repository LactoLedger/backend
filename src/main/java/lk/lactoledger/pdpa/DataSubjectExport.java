package lk.lactoledger.pdpa;

import java.util.List;

import lk.lactoledger.disbursement.DisbursementExportRow;
import lk.lactoledger.farmer.FarmerExportProfile;
import lk.lactoledger.inquiry.InquiryRow;
import lk.lactoledger.intake.IntakeHistoryRow;
import lk.lactoledger.ledger.LedgerEntryRow;

/**
 * The ACCESS export of one Farmer (ADR-0015 D6, D13): the Farmer's own profile, Milk Intake history, Disbursement history,
 * Inquiry history and Ledger entries, and nothing of any other Farmer (Invariant 9). One document, not paginated, never
 * stored and never logged. It carries personal data, so it prints only its class name.
 */
public record DataSubjectExport(FarmerExportProfile profile, List<IntakeHistoryRow> intakes,
		List<DisbursementExportRow> disbursements, List<InquiryRow> inquiries, List<LedgerEntryRow> ledgerEntries) {

	@Override
	public String toString() {
		return "DataSubjectExport";
	}
}
