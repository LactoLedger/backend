package lk.lactoledger.aggregate;

import static lk.lactoledger.aggregate.AggregateTestSupport.FORBIDDEN;
import static lk.lactoledger.aggregate.AggregateTestSupport.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * REQ-FUNC-AUTH.4 Gherkin criterion, route-driven: EVERY route the application maps, other than a short allow-list, is
 * called with an Aggregator Management token and must answer 403 (not 404, 405, 400 or 200). New routes are covered
 * without anyone remembering to add them. All values are fake.
 */
@AutoConfigureMockMvc
@Transactional
@Import(AggregateTestSupport.ClockConfig.class)
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class AggregatorRouteSweepIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String DUMMY_ID = "00000000-0000-0000-0000-000000000000";
	/** The aggregate GETs, the three public logins, the health route and Spring's own /error. */
	private static final Set<String> ALLOWED = Set.of("GET /api/v1/aggregate/volume", "GET /api/v1/aggregate/quality",
			"GET /api/v1/aggregate/payouts", "POST /api/v1/auth/staff/login", "POST /api/v1/auth/portal/login",
			"POST /api/v1/auth/aggregator/login", "GET /api/v1/health");

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	@org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping handlerMapping;

	private record Route(HttpMethod method, String path) {
		String key() {
			return method + " " + path;
		}
	}

	private List<Route> routes() {
		List<Route> routes = new ArrayList<>();
		for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMapping.getHandlerMethods().entrySet()) {
			if (entry.getValue().getBeanType().getSimpleName().endsWith("ProbeController")) {
				continue; // test-source fixtures, not application routes
			}
			RequestMappingInfo info = entry.getKey();
			Set<String> patterns = info.getPathPatternsCondition().getPatternValues();
			Set<org.springframework.web.bind.annotation.RequestMethod> methods = info.getMethodsCondition().getMethods();
			for (String pattern : patterns) {
				if (methods.isEmpty()) {
					routes.add(new Route(HttpMethod.GET, pattern));
				}
				methods.forEach(m -> routes.add(new Route(HttpMethod.valueOf(m.name()), pattern)));
			}
		}
		return routes;
	}

	private static String concrete(String pattern) {
		return pattern.replaceAll("\\{[^}]+}", DUMMY_ID);
	}

	private RequestBuilder build(Route route, String token) {
		String path = concrete(route.path());
		String bearer = "Bearer " + token;
		if (path.contains("/proof-of-payment") || path.endsWith("/reversal")) {
			return multipart(route.method(), path)
					.file(new MockMultipartFile("file", "p.png", "image/png", new byte[] { 1, 2, 3 }))
					.param("justification", "fake").header("Authorization", bearer);
		}
		return request(route.method(), path).contentType("application/json").content("{}").header("Authorization",
				bearer);
	}

	// Given every route mapped in the application
	// When the Aggregator Management token calls each one that is not allow-listed (dummy ids, minimal bodies)
	// Then each answers HTTP 403 with the exact insufficient-privileges body
	@Test
	void reqFuncAuth4_givenEveryMappedRoute_whenAggregatorCallsIt_thenForbidden() throws Exception {
		String username = AggregateTestSupport.unique("agg-");
		new DbFixtures(jdbcTemplate).aggregatorOfficialWithHash(username, encoder.encode(PASSWORD));
		String token = AggregateTestSupport.token(mockMvc, "/api/v1/auth/aggregator/login", "username", username);

		List<Route> candidates = routes().stream().filter(r -> !ALLOWED.contains(r.key()))
				.filter(r -> !r.path().equals("/error")).toList();
		List<String> notForbidden = new ArrayList<>();
		for (Route route : candidates) {
			var response = mockMvc.perform(build(route, token)).andReturn().getResponse();
			if (response.getStatus() != 403 || !FORBIDDEN.equals(response.getContentAsString())) {
				notForbidden.add(route.key() + " -> " + response.getStatus() + " " + response.getContentAsString());
			}
		}

		System.out.println("SWEEP routes checked: " + candidates.size());
		candidates.forEach(r -> System.out.println("SWEEP " + r.key()));
		assertThat(candidates.size()).as("the sweep found the application's routes").isGreaterThan(20);
		assertThat(notForbidden).as("routes that let the Aggregator through or answered something else").isEmpty();
	}

	// Given the allow-list
	// When it is compared with the mapped routes
	// Then every allow-listed route really exists (a rename cannot silently shrink the sweep)
	@Test
	void reqFuncAuth4_givenAllowList_whenComparedWithMappings_thenEveryEntryExists() {
		Set<String> mapped = new java.util.HashSet<>();
		routes().forEach(r -> mapped.add(r.key()));

		assertThat(mapped).containsAll(ALLOWED);
	}
}
