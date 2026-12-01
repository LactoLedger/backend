package lk.lactoledger.disbursement;

import java.math.BigDecimal;
import java.util.Optional;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.disbursement.DisbursementIdempotencyRepository.StoredKey;
import lk.lactoledger.intake.IdempotencyKey;
import lk.lactoledger.intake.IdempotencyKeyConflictException;

import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Creates a Disbursement once per Idempotency-Key (REQ-NF-RELY-5.2, TBD-32, ADR-0022). Deliberately not
 * {@code @Transactional}: the claim, the create and the attach share one transaction, and a replay is read after it has
 * ended. A refused or failed request rolls the claim back, so the key is not consumed. A replay returns the record's
 * CURRENT state, not its state at creation.
 */
@Service
public class DisbursementCreation {

	/** The outcome: the Disbursement, and whether it is an earlier one replayed (200) or new (201). */
	public record Result(DisbursementResponse response, boolean replayed) {
	}

	private final DisbursementService service;
	private final DisbursementIdempotencyRepository keys;
	private final TransactionOperations transactions;

	public DisbursementCreation(DisbursementService service, DisbursementIdempotencyRepository keys,
			TransactionOperations transactions) {
		this.service = service;
		this.keys = keys;
		this.transactions = transactions;
	}

	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_DISBURSEMENT)
	public Result create(CallerScope scope, String staffId, IdempotencyKey key, DisbursementRequest request) {
		BigDecimal amount = DisbursementService.requireShape(request);
		String hash = DisbursementFingerprint.of(request, amount);
		try {
			return attempt(scope, staffId, key, request, hash);
		}
		catch (PessimisticLockingFailureException e) {
			return attempt(scope, staffId, key, request, hash);
		}
	}

	private Result attempt(CallerScope scope, String staffId, IdempotencyKey key, DisbursementRequest request,
			String hash) {
		Optional<DisbursementResponse> created = transactions.execute(status -> claimAndCreate(scope, staffId, key,
				request, hash));
		return created.map(response -> new Result(response, false)).orElseGet(() -> replay(scope, key, hash));
	}

	private Optional<DisbursementResponse> claimAndCreate(CallerScope scope, String staffId, IdempotencyKey key,
			DisbursementRequest request, String hash) {
		if (!keys.claim(scope, key, hash)) {
			return Optional.empty();
		}
		DisbursementResponse response = service.createDisbursement(scope, staffId, request);
		keys.attach(scope, key, response.disbursementId());
		return Optional.of(response);
	}

	private Result replay(CallerScope scope, IdempotencyKey key, String hash) {
		StoredKey stored = keys.find(scope, key)
				.orElseThrow(() -> new IllegalStateException("Idempotency key has no committed Disbursement"));
		if (!stored.requestHash().equals(hash)) {
			throw new IdempotencyKeyConflictException();
		}
		return new Result(toResponse(service.get(scope, stored.disbursementId())), true);
	}

	private static DisbursementResponse toResponse(DisbursementView view) {
		return new DisbursementResponse(view.disbursementId(), view.farmerId(), view.initiatingStaffId(),
				view.method(), view.amount(), view.date(), view.frequencyContext(), view.status());
	}
}
