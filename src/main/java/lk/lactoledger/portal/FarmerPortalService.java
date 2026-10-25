package lk.lactoledger.portal;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresFarmer;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.PageParams;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerProfile;
import lk.lactoledger.farmer.FarmerRepository;
import lk.lactoledger.notification.ReceiptHistoryRow;
import lk.lactoledger.notification.SmsReceiptHistoryRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of the Farmer Portal (REQ-FUNC-PORTAL.2, .3). Two locks, as ADR-0005 G4 says: the Farmer role annotation
 * here and the FarmerScope check inside each repository. It only delegates; the scope is always the caller's own.
 */
@Service
@Transactional(readOnly = true)
public class FarmerPortalService {

	private final SmsReceiptHistoryRepository receipts;
	private final FarmerRepository farmers;

	public FarmerPortalService(SmsReceiptHistoryRepository receipts, FarmerRepository farmers) {
		this.receipts = receipts;
		this.farmers = farmers;
	}

	/** @throws InvalidRequestException when page is below 1 or limit is outside 1..100 */
	@RequiresFarmer
	public Page<ReceiptHistoryRow> receiptHistory(CallerScope scope, int page, int limit) {
		PageParams params = PageParams.of(page, limit);
		return receipts.findPage(scope, params.page(), params.limit());
	}

	/** @throws ResourceNotFoundException when the Farmer in the token no longer exists */
	@RequiresFarmer
	public FarmerProfile profile(CallerScope scope) {
		return farmers.findProfile(scope).orElseThrow(ResourceNotFoundException::new);
	}
}
