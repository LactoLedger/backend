package lk.lactoledger.contract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.disbursement.DisbursementTestSupport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * API envelope contract: every route answers with the success/data/error/meta envelope, the right status, the exact
 * 401/403 texts and no internals. Route-driven: a new route fails the catalogue test. All values are fake.
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class ApiEnvelopeContractIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Test-Pass-4242";
	private static final String UNAUTHENTICATED = "Invalid or expired authentication token";
	private static final String FORBIDDEN = "Insufficient privileges for this action";
	private static final Set<String> ENVELOPE_KEYS = Set.of("success", "data", "error", "meta");
	private static final Set<String> META_KEYS = Set.of("total", "page", "limit", "totalPages");
	private static final List<String> LEAKS = List.of("stackTrace", "java.lang.", "org.springframework",
			"at lk.lactoledger");

	private enum Role {
		PUB, ADM, CC, FAR, AGG
	}

	/** One catalogue entry. kind: json, none, proof or reversal. var: key of the id that fills the path variable. */
	private record Spec(Role role, String method, String pattern, int status, boolean paged, String var, String kind,
			Function<Map<String, String>, String> body) {

		String key() {
			return method + " /api/v1" + pattern;
		}
	}

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping handlerMapping;

	private final Map<String, String> ids = new LinkedHashMap<>();
	private final Map<Role, String> allowed = new LinkedHashMap<>();
	private final Map<Role, String> wrong = new LinkedHashMap<>();
	private String staffUsername;
	private String adminUsername;
	private String aggUsername;
	private String farmerMobile;

	private static String digits() {
		return String.format("%08d", ThreadLocalRandom.current().nextInt(100_000_000));
	}

	private static String randomName(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	@BeforeEach
	void fixtures() throws Exception {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		String hash = encoder.encode(PASSWORD);
		String center = db.center();
		adminUsername = randomName("adm-");
		staffUsername = randomName("stf-");
		aggUsername = randomName("agg-");
		farmerMobile = "07" + digits();
		db.staffWithLogin(center, adminUsername, "ADMIN", hash);
		db.staffWithLogin(center, staffUsername, "STAFF", hash);
		db.aggregatorOfficialWithHash(aggUsername, hash);
		String portalFarmer = db.farmerWithPortal(center, farmerMobile, "SMARTPHONE", hash);
		jdbcTemplate.update("UPDATE farmer SET consent_signature_captured = TRUE, consent_timestamp = NOW() "
				+ "WHERE farmer_id = ?", portalFarmer);
		String plainFarmer = db.farmerWithPortal(center, "07" + digits(), "FEATURE_PHONE", null);
		String ledgerFarmer = new DisbursementTestSupport(jdbcTemplate).farmerBackedByLedger(center, "100.00", true);

		ids.put("C", center);
		ids.put("F", portalFarmer);
		ids.put("G", plainFarmer);
		ids.put("D", ledgerFarmer);
		ids.put("DISB", UUID.randomUUID().toString());
		ids.put("INQ", UUID.randomUUID().toString());
		ids.put("PDPA", UUID.randomUUID().toString());
		ids.put("NONE", UUID.randomUUID().toString());

		String adminToken = login("/api/v1/auth/staff/login", "username", adminUsername);
		String staffToken = login("/api/v1/auth/staff/login", "username", staffUsername);
		String farmerToken = login("/api/v1/auth/portal/login", "mobileNumber", farmerMobile);
		String aggToken = login("/api/v1/auth/aggregator/login", "username", aggUsername);
		allowed.put(Role.ADM, adminToken);
		allowed.put(Role.CC, adminToken);
		allowed.put(Role.FAR, farmerToken);
		allowed.put(Role.AGG, aggToken);
		wrong.put(Role.ADM, staffToken);
		wrong.put(Role.CC, farmerToken);
		wrong.put(Role.FAR, adminToken);
		wrong.put(Role.AGG, adminToken);
	}

	private String login(String path, String userField, String user) throws Exception {
		String body = mockMvc.perform(request(HttpMethod.POST, path).contentType("application/json")
				.content("{\"" + userField + "\":\"" + user + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8);
		return JsonPath.read(body, "$.data.token");
	}

	// ---------------------------------------------------------------- catalogue

	private static Spec spec(Role role, String method, String pattern, int status, boolean paged, String var,
			String kind, Function<Map<String, String>, String> body) {
		return new Spec(role, method, pattern, status, paged, var, kind, body);
	}

	private static Spec get(Role role, String pattern, boolean paged, String var) {
		return spec(role, "GET", pattern, 200, paged, var, "none", i -> null);
	}

	private static Spec json(Role role, String method, String pattern, int status, String var,
			Function<Map<String, String>, String> body) {
		return spec(role, method, pattern, status, false, var, "json", body);
	}

	private List<Spec> catalogue() {
		String disbursementBody = "{\"farmerId\":\"%s\",\"method\":\"CASH\",\"amount\":10,\"date\":\"2026-10-24\","
				+ "\"frequencyContext\":\"MONTHLY\"}";
		List<Spec> list = new ArrayList<>();
		list.add(get(Role.PUB, "/health", false, "NONE"));
		list.add(json(Role.PUB, "POST", "/auth/staff/login", 200, "NONE",
				i -> "{\"username\":\"" + adminUsername + "\",\"password\":\"" + PASSWORD + "\"}"));
		list.add(json(Role.PUB, "POST", "/auth/portal/login", 200, "NONE",
				i -> "{\"mobileNumber\":\"" + farmerMobile + "\",\"password\":\"" + PASSWORD + "\"}"));
		list.add(json(Role.PUB, "POST", "/auth/aggregator/login", 200, "NONE",
				i -> "{\"username\":\"" + aggUsername + "\",\"password\":\"" + PASSWORD + "\"}"));
		list.add(get(Role.AGG, "/aggregate/volume", true, "NONE"));
		list.add(get(Role.AGG, "/aggregate/quality", true, "NONE"));
		list.add(get(Role.AGG, "/aggregate/payouts", true, "NONE"));
		list.add(get(Role.CC, "/collection-centers", true, "NONE"));
		list.add(get(Role.CC, "/collection-centers/{collectionCenterId}", false, "C"));
		list.add(json(Role.ADM, "PUT", "/collection-centers/{collectionCenterId}/disbursement-frequency", 200, "C",
				i -> "{\"disbursementFrequency\":\"MONTHLY\"}"));
		list.add(json(Role.ADM, "POST", "/collection-centers", 201, "NONE",
				i -> "{\"name\":\"" + randomName("Center ") + "\",\"region\":\"Test Region\"}"));
		list.add(get(Role.CC, "/collection-centers/{collectionCenterId}/staff", true, "C"));
		list.add(json(Role.ADM, "POST", "/collection-centers/{collectionCenterId}/staff", 201, "C",
				i -> "{\"username\":\"" + randomName("new-") + "\",\"password\":\"" + PASSWORD
						+ "\",\"role\":\"STAFF\"}"));
		list.add(json(Role.CC, "POST", "/farmers", 201, "NONE",
				i -> "{\"mobileNumber\":\"07" + digits() + "\",\"phoneType\":\"FEATURE_PHONE\"}"));
		list.add(get(Role.CC, "/farmers", true, "NONE"));
		list.add(get(Role.CC, "/farmers/{farmerId}", false, "G"));
		list.add(spec(Role.CC, "POST", "/farmers/{farmerId}/consent", 200, false, "G", "none", i -> null));
		list.add(json(Role.CC, "PUT", "/farmers/{farmerId}/bank-details", 200, "G",
				i -> "{\"bankName\":\"Test Bank\",\"accountNumber\":\"0012345678\","
						+ "\"accountHolderName\":\"Test Holder\"}"));
		list.add(json(Role.CC, "PATCH", "/farmers/{farmerId}/phone-type", 200, "G",
				i -> "{\"phoneType\":\"SMARTPHONE\"}"));
		list.add(json(Role.CC, "PATCH", "/farmers/{farmerId}/contact-details", 200, "G",
				i -> "{\"contactDetails\":\"x\"}"));
		list.add(get(Role.CC, "/farmers/{farmerId}/ledger", false, "G"));
		list.add(get(Role.ADM, "/farmers/{farmerId}/ledger/audit", false, "D"));
		list.add(json(Role.CC, "POST", "/intakes", 201, "NONE",
				i -> "{\"farmerId\":\"" + i.get("F") + "\",\"collectionCenterId\":\"" + i.get("C")
						+ "\",\"volumeLiters\":10,\"lr\":30,\"fatPercent\":4.0}"));
		list.add(json(Role.ADM, "POST", "/disbursements", 201, "NONE", i -> disbursementBody.formatted(i.get("D"))));
		list.add(spec(Role.ADM, "PUT", "/disbursements/{id}/proof-of-payment", 200, false, "DISB", "proof",
				i -> null));
		list.add(json(Role.ADM, "POST", "/disbursements/{id}/flag", 200, "DISB", i -> "{\"reason\":\"x\"}"));
		list.add(spec(Role.ADM, "POST", "/disbursements/{id}/reversal", 201, false, "DISB", "reversal", i -> null));
		list.add(get(Role.ADM, "/disbursements/{id}/history", true, "DISB"));
		list.add(get(Role.CC, "/disbursements", true, "NONE"));
		list.add(get(Role.CC, "/disbursements/{id}", false, "DISB"));
		list.add(json(Role.FAR, "POST", "/inquiries", 201, "NONE", i -> "{\"inquiryText\":\"x\"}"));
		list.add(get(Role.CC, "/inquiries", true, "NONE"));
		list.add(get(Role.CC, "/inquiries/{id}", false, "INQ"));
		list.add(json(Role.ADM, "PUT", "/inquiries/{id}/reply", 200, "INQ", i -> "{\"replyText\":\"x\"}"));
		list.add(json(Role.CC, "POST", "/pdpa/requests", 201, "NONE",
				i -> "{\"farmerId\":\"" + i.get("F") + "\",\"requestType\":\"ACCESS\"}"));
		list.add(get(Role.ADM, "/pdpa/requests", true, "NONE"));
		list.add(spec(Role.ADM, "POST", "/pdpa/requests/{id}/fulfil", 200, false, "PDPA", "none", i -> null));
		list.add(get(Role.FAR, "/portal/receipts", true, "NONE"));
		list.add(get(Role.FAR, "/portal/profile", false, "NONE"));
		list.add(get(Role.FAR, "/portal/dashboard", false, "NONE"));
		list.add(get(Role.FAR, "/portal/inquiries", true, "NONE"));
		return list;
	}

	// ---------------------------------------------------------------- request building

	private static String path(Spec spec, String value) {
		return "/api/v1" + spec.pattern().replaceAll("\\{[^}]+}", value);
	}

	private RequestBuilder build(Spec spec, String pathValue, String token, boolean valid) {
		String url = path(spec, pathValue);
		HttpMethod method = HttpMethod.valueOf(spec.method());
		String idempotency = spec.pattern().equals("/intakes") || spec.pattern().equals("/disbursements") ? UUID.randomUUID().toString() : null;
		if (spec.kind().equals("proof") || spec.kind().equals("reversal")) {
			var builder = multipart(method, url);
			String part = spec.kind().equals("proof") ? "proofFile" : "justificationFile";
			if (valid) {
				builder.file(new MockMultipartFile(part, "proof.pdf", "application/pdf",
						DisbursementTestSupport.PDF_TEXT.getBytes(StandardCharsets.UTF_8)));
				if (spec.kind().equals("reversal")) {
					builder.param("reason", "x");
				}
			}
			if (token != null) {
				builder.header("Authorization", "Bearer " + token);
			}
			return builder;
		}
		MockHttpServletRequestBuilder builder = request(method, url);
		if (valid && spec.body().apply(ids) != null) {
			builder.contentType("application/json").content(spec.body().apply(ids));
		}
		else if (!valid && !spec.method().equals("GET")) {
			builder.contentType("application/json").content("{}");
		}
		if (idempotency != null) {
			builder.header("Idempotency-Key", idempotency);
		}
		if (token != null) {
			builder.header("Authorization", "Bearer " + token);
		}
		return builder;
	}

	private MockHttpServletResponse call(RequestBuilder builder) throws Exception {
		return mockMvc.perform(builder).andReturn().getResponse();
	}

	// ---------------------------------------------------------------- envelope assertion

	@SuppressWarnings("unchecked")
	private static void envelope(String label, MockHttpServletResponse response, boolean paged, List<String> out) {
		String body;
		try {
			body = response.getContentAsString(StandardCharsets.UTF_8);
		}
		catch (Exception e) {
			out.add(label + " unreadable body");
			return;
		}
		String type = response.getContentType();
		if (type == null || !type.startsWith("application/json")) {
			out.add(label + " content type " + type + " body " + body);
			return;
		}
		Object parsed;
		try {
			parsed = JsonPath.parse(body).read("$");
		}
		catch (Exception e) {
			out.add(label + " body is not JSON: " + body);
			return;
		}
		if (!(parsed instanceof Map<?, ?> map)) {
			out.add(label + " body is not an object: " + body);
			return;
		}
		Map<String, Object> envelope = (Map<String, Object>) map;
		if (!envelope.keySet().equals(ENVELOPE_KEYS)) {
			out.add(label + " keys " + envelope.keySet());
			return;
		}
		boolean ok = response.getStatus() >= 200 && response.getStatus() < 300;
		if (!Boolean.valueOf(ok).equals(envelope.get("success"))) {
			out.add(label + " success=" + envelope.get("success") + " for status " + response.getStatus());
		}
		if (ok) {
			if (envelope.get("error") != null) {
				out.add(label + " success with error " + envelope.get("error"));
			}
			if (envelope.get("data") == null) {
				out.add(label + " success with null data");
			}
			Object meta = envelope.get("meta");
			if (paged) {
				if (!(meta instanceof Map<?, ?> m) || !m.keySet().equals(META_KEYS)
						|| !m.values().stream().allMatch(v -> v instanceof Integer || v instanceof Long)) {
					out.add(label + " meta should be total,page,limit,totalPages integers but is " + meta);
				}
			}
			else if (meta != null) {
				out.add(label + " meta should be null but is " + meta);
			}
		}
		else {
			if (envelope.get("data") != null) {
				out.add(label + " failure with data " + envelope.get("data"));
			}
			if (envelope.get("meta") != null) {
				out.add(label + " failure with meta " + envelope.get("meta"));
			}
			if (!(envelope.get("error") instanceof String text) || text.isBlank()) {
				out.add(label + " failure without error text: " + envelope.get("error"));
			}
		}
		for (String leak : LEAKS) {
			if (body.contains(leak)) {
				out.add(label + " leaks '" + leak + "'");
			}
		}
	}

	private static String errorOf(MockHttpServletResponse response) throws Exception {
		try {
			return JsonPath.read(response.getContentAsString(StandardCharsets.UTF_8), "$.error");
		}
		catch (Exception e) {
			return null;
		}
	}

	private void expectError(String label, MockHttpServletResponse response, int status, String text,
			List<String> out) throws Exception {
		envelope(label, response, false, out);
		if (response.getStatus() != status) {
			out.add(label + " status " + response.getStatus() + " expected " + status);
		}
		if (!text.equals(errorOf(response))) {
			out.add(label + " error '" + errorOf(response) + "' expected '" + text + "'");
		}
	}

	private static String idOf(MockHttpServletResponse response, String... keys) throws Exception {
		Map<String, Object> data = JsonPath.read(response.getContentAsString(StandardCharsets.UTF_8), "$.data");
		for (String key : keys) {
			if (data.get(key) instanceof String s) {
				return s;
			}
		}
		for (Object value : data.values()) {
			if (value instanceof String s && s.matches("[0-9a-f-]{36}")) {
				return s;
			}
		}
		return null;
	}

	// ---------------------------------------------------------------- tests

	// Given the application's mapped routes
	// When compared with the catalogue
	// Then they are the same set, so a new route fails the build until it is catalogued
	@Test
	void reqNfRely53_catalogue() {
		Set<String> mapped = new HashSet<>();
		for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMapping.getHandlerMethods().entrySet()) {
			if (entry.getValue().getBeanType().getSimpleName().endsWith("ProbeController")) {
				continue;
			}
			RequestMappingInfo info = entry.getKey();
			for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
				if (pattern.equals("/error")) {
					continue;
				}
				if (info.getMethodsCondition().getMethods().isEmpty()) {
					mapped.add("GET " + pattern);
				}
				info.getMethodsCondition().getMethods().forEach(m -> mapped.add(m.name() + " " + pattern));
			}
		}
		Set<String> catalogued = new HashSet<>();
		catalogue().forEach(s -> catalogued.add(s.key()));

		Set<String> unknown = new HashSet<>(mapped);
		unknown.removeAll(catalogued);
		Set<String> missing = new HashSet<>(catalogued);
		missing.removeAll(mapped);
		assertThat(catalogued).hasSize(41);
		assertThat(unknown).as("mapped but not catalogued").isEmpty();
		assertThat(missing).as("catalogued but not mapped").isEmpty();
	}

	// Given every route with its role and a valid request, in dependency order
	// When it is called
	// Then it answers the exact success status in a valid envelope
	@Test
	void reqNfRely53_success_everyRouteAnswersItsStatusInTheEnvelope() throws Exception {
		List<String> violations = new ArrayList<>();
		for (Spec spec : catalogue()) {
			String token = spec.role() == Role.PUB ? null : allowed.get(spec.role());
			MockHttpServletResponse response = call(build(spec, ids.get(spec.var()), token, true));
			envelope(spec.key(), response, spec.paged(), violations);
			if (response.getStatus() != spec.status()) {
				violations.add(spec.key() + " status " + response.getStatus() + " expected " + spec.status() + " body "
						+ response.getContentAsString(StandardCharsets.UTF_8));
				continue;
			}
			String route = spec.key();
			if (route.equals("POST /api/v1/disbursements")) {
				ids.put("DISB", idOf(response, "disbursementId", "id"));
			}
			else if (route.equals("POST /api/v1/inquiries")) {
				ids.put("INQ", idOf(response, "inquiryId", "id"));
			}
			else if (route.equals("POST /api/v1/pdpa/requests")) {
				ids.put("PDPA", idOf(response, "requestId", "pdpaRequestId", "id"));
			}
		}
		assertThat(violations).isEmpty();
	}

	// Given every non-public route
	// When called with no token and with a garbage token
	// Then each answers 401 with the exact text
	@Test
	void reqFuncAuth5_noTokenOrGarbageToken_unauthorized() throws Exception {
		List<String> violations = new ArrayList<>();
		for (Spec spec : catalogue()) {
			if (spec.role() == Role.PUB) {
				continue;
			}
			expectError(spec.key() + " no token", call(build(spec, ids.get(spec.var()), null, true)), 401,
					UNAUTHENTICATED, violations);
			expectError(spec.key() + " garbage token", call(build(spec, ids.get(spec.var()), "garbage.token.value", true)),
					401, UNAUTHENTICATED, violations);
		}
		assertThat(violations).isEmpty();
	}

	// Given every non-public route and a valid request
	// When called with a token of the wrong role
	// Then each answers 403 with the exact text
	@Test
	void reqFuncAuth6_wrongRole_forbidden() throws Exception {
		List<String> violations = new ArrayList<>();
		for (Spec spec : catalogue()) {
			if (spec.role() == Role.PUB) {
				continue;
			}
			expectError(spec.key() + " wrong role", call(build(spec, ids.get(spec.var()), wrong.get(spec.role()), true)),
					403, FORBIDDEN, violations);
		}
		assertThat(violations).isEmpty();
	}

	// Given every non-public route, the allowed role, random ids and an empty body
	// When called
	// Then each answers below 500 in a valid envelope
	@Test
	void reqNfRely53_badInput_neverServerErrorAndAlwaysEnvelope() throws Exception {
		List<String> violations = new ArrayList<>();
		for (Spec spec : catalogue()) {
			if (spec.role() == Role.PUB) {
				continue;
			}
			MockHttpServletResponse response = call(
					build(spec, UUID.randomUUID().toString(), allowed.get(spec.role()), false));
			envelope(spec.key() + " bad input", response, spec.paged(), violations);
			if (response.getStatus() >= 500) {
				violations.add(spec.key() + " bad input status " + response.getStatus() + " body "
						+ response.getContentAsString(StandardCharsets.UTF_8));
			}
		}
		assertThat(violations).isEmpty();
	}

	// Given framework-level failures
	// When provoked
	// Then each has the exact status and error text in the envelope
	@Test
	void reqNfRely53_frameworkErrors_exactStatusAndText() throws Exception {
		List<String> violations = new ArrayList<>();
		String admin = allowed.get(Role.ADM);
		expectError("unknown route", call(request(HttpMethod.GET, "/nope").header("Authorization", "Bearer " + admin)),
				404, "Resource not found", violations);
		expectError("unknown route no token", call(request(HttpMethod.GET, "/nope")), 401, UNAUTHENTICATED, violations);
		expectError("DELETE /intakes",
				call(request(HttpMethod.DELETE, "/api/v1/intakes").header("Authorization", "Bearer " + admin)), 405,
				"Method not allowed", violations);
		expectError("text/plain intake",
				call(request(HttpMethod.POST, "/api/v1/intakes").contentType("text/plain").content("hello")
						.header("Authorization", "Bearer " + admin)),
				415, "Unsupported media type", violations);
		expectError("malformed JSON",
				call(request(HttpMethod.POST, "/api/v1/farmers").contentType("application/json").content("{")
						.header("Authorization", "Bearer " + admin)),
				400, "Invalid request", violations);
		expectError("staff login {}", call(request(HttpMethod.POST, "/api/v1/auth/staff/login")
				.contentType("application/json").content("{}")), 400, "Invalid request", violations);
		expectError("staff wrong password",
				call(request(HttpMethod.POST, "/api/v1/auth/staff/login").contentType("application/json")
						.content("{\"username\":\"" + adminUsername + "\",\"password\":\"Wrong-Pass-0000\"}")),
				401, "Invalid username or password", violations);
		expectError("portal wrong password",
				call(request(HttpMethod.POST, "/api/v1/auth/portal/login").contentType("application/json")
						.content("{\"mobileNumber\":\"" + farmerMobile + "\",\"password\":\"Wrong-Pass-0000\"}")),
				401, "Invalid mobile number or password", violations);
		assertThat(violations).isEmpty();
	}
}
