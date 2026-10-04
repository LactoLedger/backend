package lk.lactoledger.common;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
class HealthControllerTest {

	@Autowired
	private MockMvc mockMvc;

	// Given a freshly cloned repository
	// When the application starts
	// Then GET /api/v1/health returns {success:true,data:{status:'UP'}}
	@Test
	void givenFreshlyGeneratedProject_whenGetHealth_thenReturnsUpEnvelope() throws Exception {
		mockMvc.perform(get("/api/v1/health"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.success").value(true))
				.andExpect(jsonPath("$.data.status").value("UP"))
				.andExpect(jsonPath("$.error").value((Object) null))
				.andExpect(jsonPath("$.meta").value((Object) null));
	}
}
