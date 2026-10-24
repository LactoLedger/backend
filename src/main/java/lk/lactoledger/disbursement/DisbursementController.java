package lk.lactoledger.disbursement;

import java.io.IOException;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.common.ApiResponse;
import lk.lactoledger.common.security.CurrentCaller;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * POST /api/v1/disbursements and PUT /api/v1/disbursements/:id/proof-of-payment (SRS 4.3.4). Thin: the rules and their order live in DisbursementService. The route is not
 * public, so SecurityConfig's authenticated catch-all applies; the initiating Admin comes from the verified token.
 */
@RestController
@RequestMapping("/api/v1/disbursements")
public class DisbursementController {

	private final CurrentCaller currentCaller;
	private final DisbursementService service;

	public DisbursementController(CurrentCaller currentCaller, DisbursementService service) {
		this.currentCaller = currentCaller;
		this.service = service;
	}

	// REQ-FUNC-DISB.1, .2, .11. TBD-07: Admin-only is an ASSUMPTION; change this annotation and the AdminOnlyActions entry.
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_DISBURSEMENT)
	public ApiResponse<DisbursementResponse> create(@RequestBody DisbursementRequest request) {
		AuthenticatedPrincipal caller = currentCaller.require();
		return ApiResponse.ok(service.createDisbursement(CallerScope.from(caller), caller.identityId(), request));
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
