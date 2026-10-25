package lk.lactoledger.portal;

import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresFarmer;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.PageParams;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.disbursement.FarmerDisbursementTrendRepository;
import lk.lactoledger.farmer.FarmerProfile;
import lk.lactoledger.farmer.FarmerRepository;
import lk.lactoledger.inquiry.InquiryQueryService;
import lk.lactoledger.inquiry.InquiryRow;
import lk.lactoledger.intake.FarmerIntakeTrendRepository;
import lk.lactoledger.notification.ReceiptHistoryRow;
import lk.lactoledger.notification.SmsReceiptHistoryRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of the Farmer Portal (REQ-FUNC-PORTAL.2, .3, .4, .9). Two locks, as ADR-0005 G4 says: the Farmer role annotation
 * here and the FarmerScope check inside each repository. It only delegates; the scope is always the caller's own.
 */
@Service
@Transactional(readOnly = true)
public class FarmerPortalService {

	static final int MIN_MONTHS = 1;
	static final int MAX_MONTHS = 24;

	private final SmsReceiptHistoryRepository receipts;
	private final FarmerRepository farmers;
	private final FarmerIntakeTrendRepository intakeTrend;
	private final FarmerDisbursementTrendRepository disbursementTrend;
	private final DashboardAssembler assembler;
	private final Clock clock;
	private final InquiryQueryService inquiries;

	public FarmerPortalService(SmsReceiptHistoryRepository receipts, FarmerRepository farmers,
			FarmerIntakeTrendRepository intakeTrend, FarmerDisbursementTrendRepository disbursementTrend,
			DashboardAssembler assembler, Clock clock, InquiryQueryService inquiries) {
		this.receipts = receipts;
		this.farmers = farmers;
		this.intakeTrend = intakeTrend;
		this.disbursementTrend = disbursementTrend;
		this.assembler = assembler;
		this.clock = clock;
		this.inquiries = inquiries;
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

	/**
	 * The Farmer's own volume, quality and earnings trends over the last {@code months} UTC calendar months
	 * (REQ-FUNC-PORTAL.4, .5; ADR-0014 D6).
	 *
	 * @throws InvalidRequestException when months is outside 1..24
	 */
	@RequiresFarmer
	public DashboardView dashboard(CallerScope scope, int months) {
		requireMonths(months);
		DashboardWindow window = DashboardWindow.endingWith(currentMonth(), months);
		return assembler.assemble(window, intakeTrend.findMonthly(scope, window.startTime(), window.endTimeExclusive()),
				disbursementTrend.findMonthly(scope, window.startDate(), window.endDateExclusive()));
	}

	private static void requireMonths(int months) {
		if (months < MIN_MONTHS || months > MAX_MONTHS) {
			throw new InvalidRequestException();
		}
	}

	private YearMonth currentMonth() {
		return YearMonth.from(clock.instant().atOffset(ZoneOffset.UTC));
	}

	/**
	 * The Farmer's own Inquiries with any reply, newest first (REQ-FUNC-PORTAL.9). The portal depends on the inquiry
	 * package, never the other way round (ADR-0014 D22).
	 *
	 * @throws InvalidRequestException when page is below 1 or limit is outside 1..100
	 */
	@RequiresFarmer
	public Page<InquiryRow> inquiries(CallerScope scope, int page, int limit) {
		return inquiries.list(scope, page, limit);
	}
}
