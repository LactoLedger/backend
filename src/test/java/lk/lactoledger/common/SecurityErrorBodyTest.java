package lk.lactoledger.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import lk.lactoledger.auth.AuthConfig;
import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.common.security.ProbeController;
import lk.lactoledger.common.security.ProbeCounter;
import lk.lactoledger.common.security.ProbeService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ProbeController.class)
@Import({ SecurityConfig.class, AuthConfig.class, GlobalExceptionHandler.class, ProbeCounter.class,
		ProbeService.class })
@TestPropertySource(properties = { "lactoledger.cors.allowed-origins=http://localhost:5173",
		"lactoledger.jwt.secret=fake-error-body-test-secret-at-least-32-bytes", "lactoledger.jwt.expiry-minutes=60",
		"lactoledger.bank-account.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
		"lactoledger.pii.encryption-key=MDEyMzQ1Njc4OUFCQ0RFRkdISUpLTE1OT1BRUlNUVVY=",
		"lactoledger.pii.blind-index-key=VlVUU1JRUE9OTUxLSklIR0ZFRENCQTk4NzY1NDMyMTA=" })
class SecurityErrorBodyTest {

	@Autowired
	private MockMvc mockMvc;

	// Given a request without credentials to a protected path
	// When the security chain rejects it
	// Then it is HTTP 401 with exactly the four-field envelope and a string error (ADR-0002 D1, REQ-FUNC-AUTH.5)
	@Test
	void reqFuncAuth5_givenNoCredentials_whenProtectedPathRequested_then401WithExactEnvelope() throws Exception {
		String body = mockMvc.perform(get("/api/v1/test-probe/farmer")).andExpect(status().isUnauthorized())
				.andReturn().getResponse().getContentAsString();
		assertThat(body).isEqualTo(
				"{\"success\":false,\"data\":null,\"error\":\"Invalid or expired authentication token\",\"meta\":null}");
	}

	// Given an authenticated Collection Center Staff caller (a real Role, not a fake one)
	// When it calls an endpoint that is for Aggregator Management only
	// Then it is HTTP 403 with exactly the four-field envelope and a string error (ADR-0002 D1, REQ-FUNC-AUTH.6)
	@Test
	void reqFuncAuth6_givenStaffCaller_whenAggregatorEndpointCalled_then403WithExactEnvelope() throws Exception {
		JwtAuthentication staff = new JwtAuthentication(
				new AuthenticatedPrincipal("staff-1", Role.COLLECTION_CENTER_STAFF, "center-1", null));
		String body = mockMvc.perform(get("/api/v1/test-probe/aggregator").with(authentication(staff)))
				.andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();
		assertThat(body).isEqualTo(
				"{\"success\":false,\"data\":null,\"error\":\"Insufficient privileges for this action\",\"meta\":null}");
	}
}
