package lk.lactoledger.pdpa;

import java.time.LocalDateTime;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.PortalLoginRepository;
import lk.lactoledger.auth.PortalSessionRepository;
import lk.lactoledger.common.security.MobileNumberIndex;
import lk.lactoledger.common.security.PiiProtector;
import lk.lactoledger.farmer.FarmerRepository;
import lk.lactoledger.notification.SmsReceiptErasure;

import org.springframework.stereotype.Component;

/**
 * TBD-33 is open. This is option (b) as an assumption (ADR-0015 D3): the Farmer's personal fields are pseudonymised and
 * every Ledger entry, Milk Intake Record and Disbursement row is kept. The policy is swappable here (see
 * {@link ErasureHandler}). NOT handled, and still listed in TBD-33: the Proof of Payment files and the Reversal
 * justification files on disk (they may name the Farmer), and the Inquiry free text ({@code inquiry_text},
 * {@code reply_text}). An already issued Farmer Portal JWT also stays valid until it expires.
 * <p>
 * Order: the Farmer row first, through a method that must match exactly one row; only then the Portal credential, the
 * Portal session rows and the SMS Receipt numbers. The caller runs all of it in one transaction.
 */
@Component
public class PseudonymisingErasureHandler implements ErasureHandler {

	private final FarmerRepository farmers;
	private final PortalLoginRepository portalLogin;
	private final PortalSessionRepository portalSessions;
	private final SmsReceiptErasure receipts;
	private final PiiProtector pii;
	private final MobileNumberIndex mobileIndex;

	public PseudonymisingErasureHandler(FarmerRepository farmers, PortalLoginRepository portalLogin,
			PortalSessionRepository portalSessions, SmsReceiptErasure receipts, PiiProtector pii,
			MobileNumberIndex mobileIndex) {
		this.farmers = farmers;
		this.portalLogin = portalLogin;
		this.portalSessions = portalSessions;
		this.receipts = receipts;
		this.pii = pii;
		this.mobileIndex = mobileIndex;
	}

	@Override
	public ErasureConfirmation erase(CallerScope scope, String farmerId, LocalDateTime now) {
		String placeholder = ErasurePlaceholder.text(farmerId);
		String stored = pii.protect(farmerId, placeholder);
		if (farmers.pseudonymise(scope, farmerId, stored, mobileIndex.hash(placeholder), now) != 1) {
			throw new FarmerAlreadyErasedException();
		}
		portalLogin.clearPortalCredentials(scope, farmerId);
		portalSessions.deleteOfFarmer(scope, farmerId);
		receipts.replaceNumbers(scope, farmerId, stored);
		return ErasureConfirmation.of(farmerId);
	}
}
