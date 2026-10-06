package lk.lactoledger.auth;

import jakarta.validation.Valid;

import lk.lactoledger.common.ApiResponse;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Login routes (ADR-0004, F1). Public by design (see PublicEndpoints) and whitelisted in EndpointAuthorizationArchTest;
 * thin: validation here, rules in AuthService.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

	private final AuthService service;

	public AuthController(AuthService service) {
		this.service = service;
	}

	@PostMapping("/staff/login")
	public ApiResponse<LoginResponse> staffLogin(@Valid @RequestBody UsernameLoginRequest request) {
		return ApiResponse.ok(service.authenticateStaff(request.username(), request.password()));
	}

	@PostMapping("/portal/login")
	public ApiResponse<LoginResponse> portalLogin(@Valid @RequestBody PortalLoginRequest request) {
		return ApiResponse.ok(service.authenticateFarmerPortal(request.mobileNumber(), request.password()));
	}

	@PostMapping("/aggregator/login")
	public ApiResponse<LoginResponse> aggregatorLogin(@Valid @RequestBody UsernameLoginRequest request) {
		return ApiResponse.ok(service.authenticateAggregatorManagement(request.username(), request.password()));
	}
}
