package lk.lactoledger.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(HealthController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "lactoledger.cors.allowed-origins=http://localhost:5173")
class SecurityErrorBodyTest {

	@Autowired
	private MockMvc mockMvc;

	// Given a request without credentials to a protected path
	// When the security chain rejects it
	// Then it is HTTP 401 with exactly the four-field envelope and a string error (ADR-0002 D1, REQ-FUNC-AUTH.5)
	@Test
	void reqFuncAuth5_givenNoCredentials_whenProtectedPathRequested_then401WithExactEnvelope() throws Exception {
		String body = mockMvc.perform(get("/api/v1/anything")).andExpect(status().isUnauthorized()).andReturn()
				.getResponse().getContentAsString();
		assertThat(body).isEqualTo(
				"{\"success\":false,\"data\":null,\"error\":\"Invalid or expired authentication token\",\"meta\":null}");
	}

	// Given an authenticated caller whose request the chain denies
	// When the security chain rejects it
	// Then it is HTTP 403 with exactly the four-field envelope and a string error (ADR-0002 D1, REQ-FUNC-AUTH.6)
	@Test
	void reqFuncAuth6_givenAuthenticatedCaller_whenDenied_then403WithExactEnvelope() throws Exception {
		String body = mockMvc.perform(get("/api/v1/anything").with(user("someone").roles("X")))
				.andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();
		assertThat(body).isEqualTo(
				"{\"success\":false,\"data\":null,\"error\":\"Insufficient privileges for this action\",\"meta\":null}");
	}
}
