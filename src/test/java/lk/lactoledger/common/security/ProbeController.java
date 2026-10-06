package lk.lactoledger.common.security;

import java.util.Map;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.RequiresAggregatorManagement;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.auth.RequiresFarmer;
import lk.lactoledger.common.ApiResponse;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Test-only endpoints. Every handler body bumps the counter, so "counter == 0" proves no business logic ran. */
@RestController
@RequestMapping("/api/v1/test-probe")
public class ProbeController {

	private final ProbeCounter counter;
	private final ProbeService service;

	ProbeController(ProbeCounter counter, ProbeService service) {
		this.counter = counter;
		this.service = service;
	}

	@GetMapping("/farmer")
	@RequiresFarmer
	ApiResponse<Map<String, String>> farmer() {
		return reachedAs();
	}

	@GetMapping("/staff")
	@RequiresCollectionCenterRole
	ApiResponse<Map<String, String>> staff() {
		return reachedAs();
	}

	@GetMapping("/aggregator")
	@RequiresAggregatorManagement
	ApiResponse<Map<String, String>> aggregator() {
		return reachedAs();
	}

	@GetMapping("/boom")
	@RequiresCollectionCenterRole
	ApiResponse<Void> boom() {
		counter.hit();
		throw new RuntimeException("jdbc:mysql://secret-host/db password=hunter2");
	}

	@GetMapping("/param")
	@RequiresCollectionCenterRole
	ApiResponse<Integer> param(@RequestParam int n) {
		counter.hit();
		return ApiResponse.ok(n);
	}

	@PostMapping(value = "/echo", consumes = "application/json")
	@RequiresCollectionCenterRole
	ApiResponse<Map<String, Object>> echo(@RequestBody Map<String, Object> body) {
		counter.hit();
		return ApiResponse.ok(body);
	}

	@GetMapping("/status")
	@RequiresCollectionCenterRole
	ApiResponse<Void> status() {
		counter.hit();
		throw new ResponseStatusException(HttpStatus.CONFLICT, "private detail that must not leak");
	}

	@GetMapping("/not-found")
	@RequiresCollectionCenterRole
	ApiResponse<Void> notFound() {
		counter.hit();
		throw new lk.lactoledger.common.ResourceNotFoundException();
	}

	@GetMapping("/invalid")
	@RequiresCollectionCenterRole
	ApiResponse<Void> invalid() {
		counter.hit();
		throw new lk.lactoledger.common.InvalidRequestException();
	}

	@GetMapping("/denied")
	@RequiresCollectionCenterRole
	ApiResponse<Void> denied() {
		counter.hit();
		service.denied();
		return ApiResponse.ok(null);
	}

	/** Reads the principal from the security context, as later controllers will. */
	private ApiResponse<Map<String, String>> reachedAs() {
		counter.hit();
		AuthenticatedPrincipal principal = ((JwtAuthentication) SecurityContextHolder.getContext()
				.getAuthentication()).getPrincipal();
		return ApiResponse.ok(Map.of("identityId", principal.identityId(), "role", principal.role().name()));
	}
}
