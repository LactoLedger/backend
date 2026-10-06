package lk.lactoledger.inquiry;

import java.util.List;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresAggregatorManagement;
import lk.lactoledger.auth.RequiresIndividualRecordAccess;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of Inquiries (REQ-FUNC-PORTAL.7, SRS Invariants 6 and 9). Two locks, as ADR-0005 G4 says: the role
 * annotation here, and the CallerScope check inside the repository. No production controller exists yet; Component 7
 * owns the endpoints.
 */
@Service
@Transactional(readOnly = true)
public class InquiryQueryService {

	static final int MAX_LIMIT = 100;

	private final InquiryRepository repository;

	public InquiryQueryService(InquiryRepository repository) {
		this.repository = repository;
	}

	/** @throws ResourceNotFoundException when missing or outside the caller's scope (indistinguishable) */
	@RequiresIndividualRecordAccess
	public InquiryRow get(CallerScope scope, String inquiryId) {
		return repository.findById(scope, inquiryId).orElseThrow(ResourceNotFoundException::new);
	}

	/** @throws InvalidRequestException when page is below 1 or limit is outside 1..100 */
	@RequiresIndividualRecordAccess
	public Page<InquiryRow> list(CallerScope scope, int page, int limit) {
		if (page < 1 || limit < 1 || limit > MAX_LIMIT) {
			throw new InvalidRequestException();
		}
		return repository.findPage(scope, page, limit);
	}

	@RequiresAggregatorManagement
	public List<CenterInquiryCount> aggregateCounts(CallerScope scope) {
		return repository.countByCollectionCenter(scope);
	}
}
