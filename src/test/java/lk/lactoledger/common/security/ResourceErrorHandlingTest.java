package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import lk.lactoledger.auth.AuthConfig;
import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.GlobalExceptionHandler;
import lk.lactoledger.common.SecurityConfig;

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
		"lactoledger.jwt.secret=fake-resource-error-test-secret-32-bytes!", "lactoledger.jwt.expiry-minutes=60",
		"lactoledger.bank-account.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
		"lactoledger.pii.encryption-key=MDEyMzQ1Njc4OUFCQ0RFRkdISUpLTE1OT1BRUlNUVVY=",
		"lactoledger.pii.blind-index-key=VlVUU1JRUE9OTUxLSklIR0ZFRENCQTk4NzY1NDMyMTA=" })
class ResourceErrorHandlingTest {

	@Autowired
	private MockMvc mockMvc;

	private String body(String path, int expected) throws Exception {
		JwtAuthentication staff = new JwtAuthentication(
				new AuthenticatedPrincipal("s1", Role.COLLECTION_CENTER_STAFF, "c1", null));
		return mockMvc.perform(get(path).with(authentication(staff))).andExpect(status().is(expected)).andReturn()
				.getResponse().getContentAsString();
	}

	// Given a handler that throws ResourceNotFoundException
	// When it is called
	// Then 404 with the exact generic envelope (ADR-0005, G5)
	@Test
	void reqFuncAuth3_givenResourceNotFound_whenThrown_then404ExactEnvelope() throws Exception {
		assertThat(body("/api/v1/test-probe/not-found", 404))
				.isEqualTo("{\"success\":false,\"data\":null,\"error\":\"Resource not found\",\"meta\":null}");
	}

	// Given a handler that throws InvalidRequestException
	// When it is called
	// Then 400 with the exact generic envelope
	@Test
	void reqNfSec33_givenInvalidRequest_whenThrown_then400ExactEnvelope() throws Exception {
		assertThat(body("/api/v1/test-probe/invalid", 400))
				.isEqualTo("{\"success\":false,\"data\":null,\"error\":\"Invalid request\",\"meta\":null}");
	}

	// Given a request with no verified caller reaching CurrentCaller
	// When require() is called
	// Then it throws an AuthenticationException, which the handler turns into the token 401
	@Test
	void reqFuncAuth5_givenNoVerifiedCaller_whenRequired_thenAuthenticationException() {
		org.springframework.security.core.context.SecurityContextHolder.clearContext();
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> new CurrentCaller().require())
				.isInstanceOf(org.springframework.security.core.AuthenticationException.class);
	}
}
