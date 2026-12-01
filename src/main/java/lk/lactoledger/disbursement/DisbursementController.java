package lk.lactoledger.disbursement;

import java.io.IOException;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.security.CurrentCaller;
import lk.lactoledger.intake.IdempotencyKey;

import java.util.List;

import lk.lactoledger.common.Page;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * The Disbursement endpoints (SRS 4.3.4): POST creates (DISB.1; required Idempotency-Key, 201 new or 200 replay, ADR-0022), PUT /:id/proof-of-payment confirms (DISB.3 to .5), POST
 * /:id/flag disputes (DISB.6), POST /:id/reversal reverses (DISB.7, .8) and GET /:id/history shows the audit chain
 * (DISB.10). GET lists (TBD-39) and GET /:id reads one Disbursement, for Staff and Admin. A correcting Disbursement (DISB.9) uses the create route. Thin: the rules and their order live in
 * DisbursementService. No route is public, so SecurityConfig's authenticated catch-all applies; the acting Admin comes
 * from the verified token.
 */
@RestController
@RequestMapping("/api/v1/disbursements")
public class DisbursementController {

	private final CurrentCaller currentCaller;
	private final DisbursementService service;
	private final DisbursementCreation creation;

	public DisbursementController(CurrentCaller currentCaller, DisbursementService service,
			DisbursementCreation creation) {
		this.currentCaller = currentCaller;
		this.service = service;
		this.creation = creation;
	}

	// REQ-FUNC-DISB.1, .2, .11. TBD-07: Admin-only is an ASSUMPTION; change this annotation and the AdminOnlyActions entry.
	// TBD-32: the required Idempotency-Key makes a retry return the original (200) instead of creating another (201).
	@PostMapping
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_DISBURSEMENT)
	public ResponseEntity<ApiResponse<DisbursementResponse>> create(
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
			@RequestBody DisbursementRequest request) {
		IdempotencyKey key = IdempotencyKey.parse(idempotencyKey);
		AuthenticatedPrincipal caller = currentCaller.require();
		DisbursementCreation.Result result = creation.create(CallerScope.from(caller), caller.identityId(), key,
				request);
		HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
		return ResponseEntity.status(status).body(ApiResponse.ok(result.response()));
	}

	/**
	 * REQ-FUNC-DISB.3, .4, .5. The part is optional at the Spring level, so a missing part reaches the service and gets
	 * the Proof of Payment text instead of a generic one. Only the size and the bytes are passed on: never the client
	 * file name or media type (ADR-0010 D1).
	 */
	@PutMapping(value = "/{id}/proof-of-payment", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CONFIRM_DISBURSEMENT)
	public ApiResponse<DisbursementResponse> uploadProofOfPayment(@PathVariable("id") String id,
			@RequestPart(name = "proofFile", required = false) MultipartFile proofFile) {
		return ApiResponse.ok(service.uploadProofOfPayment(CallerScope.from(currentCaller.require()), id,
				toUpload(proofFile)));
	}

	/**
	 * REQ-FUNC-DISB.6: flags a CONFIRMED Disbursement DISPUTED with a reason. 200 with the Disbursement in DISPUTED
	 * status. A missing or unreadable body is the global 400 "Invalid request".
	 */
	@PostMapping("/{id}/flag")
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.FLAG_DISBURSEMENT)
	public ApiResponse<DisbursementResponse> flag(@PathVariable("id") String id, @RequestBody FlagRequest request) {
		return ApiResponse.ok(service.flagDisbursement(CallerScope.from(currentCaller.require()), id, request));
	}

	/**
	 * REQ-FUNC-DISB.7, .8: creates the Reversal of a flagged Disbursement. Both parts are optional at the Spring level, so
	 * a missing one reaches the service and gets its own text. The approving Admin is the caller (TBD-03: self-approved).
	 */
	@PostMapping(value = "/{id}/reversal", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.REVERSE_DISBURSEMENT)
	public ApiResponse<ReversalResponse> reverse(@PathVariable("id") String id,
			@RequestPart(name = "justificationFile", required = false) MultipartFile justificationFile,
			@RequestParam(name = "reason", required = false) String reason) {
		AuthenticatedPrincipal caller = currentCaller.require();
		return ApiResponse.ok(service.createReversal(CallerScope.from(caller), caller.identityId(), id, reason,
				toJustification(justificationFile)));
	}

	/**
	 * REQ-FUNC-DISB.10: the audit chain of a flagged Disbursement, paginated like the other list endpoints (page from 1,
	 * default 20, limit 1 to 100). Read-only.
	 */
	@GetMapping("/{id}/history")
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.VIEW_DISBURSEMENT_HISTORY)
	public ApiResponse<List<DisbursementHistoryEntry>> history(@PathVariable("id") String id,
			@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int limit) {
		Page<DisbursementHistoryEntry> result = service.history(CallerScope.from(currentCaller.require()), id, page,
				limit);
		return ApiResponse.page(result);
	}

	/** TBD-39: one page of the center's Disbursements, newest first. TBD-07: Staff and Admin identical until decided. */
	@GetMapping
	@RequiresCollectionCenterRole
	public ApiResponse<List<DisbursementView>> list(@RequestParam(required = false) DisbursementStatus status,
			@RequestParam(required = false) String farmerId, @RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "20") int limit) {
		return ApiResponse.page(service.list(CallerScope.from(currentCaller.require()), status, farmerId, page, limit));
	}

	/** TBD-39: one Disbursement of the caller's center. 404 when missing or in another center. */
	@GetMapping("/{id}")
	@RequiresCollectionCenterRole
	public ApiResponse<DisbursementView> get(@PathVariable("id") String id) {
		return ApiResponse.ok(service.get(CallerScope.from(currentCaller.require()), id));
	}

	private static ProofUpload toJustification(MultipartFile part) {
		try {
			return toUpload(part);
		}
		catch (InvalidProofOfPaymentException unreadable) {
			throw new InvalidJustificationException();
		}
	}

	private static ProofUpload toUpload(MultipartFile part) {
		if (part == null) {
			return null;
		}
		try {
			return new ProofUpload(part.getSize(), part.getInputStream());
		}
		catch (IOException unreadable) {
			throw new InvalidProofOfPaymentException();
		}
	}
}
