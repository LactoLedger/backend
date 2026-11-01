package lk.lactoledger.aggregate;

import static lk.lactoledger.aggregate.AggregateTestSupport.BAD_REQUEST;
import static lk.lactoledger.aggregate.AggregateTestSupport.FORBIDDEN;
import static lk.lactoledger.aggregate.AggregateTestSupport.NOW;
import static lk.lactoledger.aggregate.AggregateTestSupport.PASSWORD;
import static lk.lactoledger.aggregate.AggregateTestSupport.UNAUTHORIZED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.JwtProperties;
import lk.lactoledger.auth.JwtTokenProvider;
import lk.lactoledger.auth.Role;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Aggregate reports on a real MySQL 8.4 (REQ-FUNC-AUTH.4, Invariant 9, ADR-0016). Tokens come from the REAL login
 * endpoints; the Clock is fixed at 2019-06-15T12:00:00Z, so the default period is June 2019. @Transactional: every test
 * rolls back. All values are fake. Seed: Centers Alpha and Beta with activity, Gamma without; Farmers A1, A2 (Alpha),
 * B1 (Beta), G1 (Gamma); Staff, Admin, Aggregator.
 */
@AutoConfigureMockMvc
@Transactional
@Import(AggregateTestSupport.ClockConfig.class)
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class AggregateReportIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String VOLUME = "/api/v1/aggregate/volume";
	private static final String QUALITY = "/api/v1/aggregate/quality";
	private static final String PAYOUTS = "/api/v1/aggregate/payouts";
	private static final List<String> ROUTES = List.of(VOLUME, QUALITY, PAYOUTS);
	private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
			.build();

	/** Key fragments that would mean record-level data (case-insensitive substrings). */
	private static final List<String> LEAK_FRAGMENTS = List.of("farmerid", "intakeid", "disbursementid", "ledger",
			"staff", "mobile", "bank", "account", "proof", "reason");

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private JwtProperties jwtProperties;

	private String alpha;
	private String beta;
	private String gamma;
	private String aggregator;
	private String adminToken;
	private String staffToken;
	private String farmerToken;
	private String farmerA1;

	@BeforeEach
	void seed() throws Exception {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		String hash = encoder.encode(PASSWORD);
		alpha = db.center();
		beta = db.center();
		gamma = db.center();
		AggregateTestSupport.rename(jdbcTemplate, alpha, "Aaa Alpha 2019", "North");
		AggregateTestSupport.rename(jdbcTemplate, beta, "Aab Beta 2019", "South");
		AggregateTestSupport.rename(jdbcTemplate, gamma, "Aac Gamma 2019", "East");
		String admin = AggregateTestSupport.unique("ax-");
		String staff = AggregateTestSupport.unique("sx-");
		String staffId = db.staffWithLogin(alpha, admin, "ADMIN", hash);
		db.staffWithLogin(alpha, staff, "STAFF", hash);
		aggregator = AggregateTestSupport.unique("agg-");
		db.aggregatorOfficialWithHash(aggregator, hash);
		String mobileA1 = AggregateTestSupport.mobile();
		farmerA1 = db.farmerWithPortal(alpha, mobileA1, "SMARTPHONE", hash);
		String farmerA2 = db.farmerWithPortal(alpha, AggregateTestSupport.mobile(), "SMARTPHONE", hash);
		String farmerB1 = db.farmerWithPortal(beta, AggregateTestSupport.mobile(), "SMARTPHONE", hash);
		db.farmerWithPortal(gamma, AggregateTestSupport.mobile(), "SMARTPHONE", hash);

		// Alpha: two Intakes inside (first and last second of June), one just before and one just after.
		AggregateTestSupport.intake(jdbcTemplate, farmerA1, alpha, LocalDateTime.of(2019, 6, 1, 0, 0, 0), "10.00", "4.00",
				"8.00", "1000.00");
		AggregateTestSupport.intake(jdbcTemplate, farmerA2, alpha, LocalDateTime.of(2019, 6, 30, 23, 59, 59), "20.50",
				"4.05", "8.15", "2050.55");
		AggregateTestSupport.intake(jdbcTemplate, farmerA1, alpha, LocalDateTime.of(2019, 5, 31, 23, 59, 59), "99.00",
				"5.00", "9.00", "9999.99");
		AggregateTestSupport.intake(jdbcTemplate, farmerA1, alpha, LocalDateTime.of(2019, 7, 1, 0, 0, 0), "98.00", "5.00",
				"9.00", "9898.98");
		// Beta: two Intakes inside.
		AggregateTestSupport.intake(jdbcTemplate, farmerB1, beta, LocalDateTime.of(2019, 6, 15, 8, 0, 0), "5.25", "3.80",
				"8.10", "525.25");
		AggregateTestSupport.intake(jdbcTemplate, farmerB1, beta, LocalDateTime.of(2019, 6, 20, 8, 0, 0), "7.75", "3.75",
				"8.20", "775.50");

		// Alpha Disbursements: CONFIRMED, DISPUTED (reversed later), FLAGGED count as paid; INITIATED and PROOF_UPLOADED
		// count nowhere; one on each side of the period is outside.
		AggregateTestSupport.disbursement(jdbcTemplate, farmerA1, staffId, LocalDate.of(2019, 6, 3), "500.00", "CONFIRMED",
				null);
		String disputed = AggregateTestSupport.disbursement(jdbcTemplate, farmerA2, staffId, LocalDate.of(2019, 6, 10),
				"200.00", "DISPUTED", null);
		AggregateTestSupport.disbursement(jdbcTemplate, farmerA1, staffId, LocalDate.of(2019, 6, 12), "100.10", "FLAGGED",
				null);
		AggregateTestSupport.disbursement(jdbcTemplate, farmerA2, staffId, LocalDate.of(2019, 6, 20), "200.00",
				"CONFIRMED", disputed);
		AggregateTestSupport.disbursement(jdbcTemplate, farmerA1, staffId, LocalDate.of(2019, 6, 5), "3000.01", "INITIATED",
				null);
		AggregateTestSupport.disbursement(jdbcTemplate, farmerA1, staffId, LocalDate.of(2019, 6, 6), "4000.02",
				"PROOF_UPLOADED", null);
		AggregateTestSupport.disbursement(jdbcTemplate, farmerA1, staffId, LocalDate.of(2019, 5, 31), "8888.88",
				"CONFIRMED", null);
		AggregateTestSupport.disbursement(jdbcTemplate, farmerA1, staffId, LocalDate.of(2019, 7, 1), "7777.77",
				"CONFIRMED", null);
		// Beta: a CONFIRMED Disbursement on the last day of June.
		AggregateTestSupport.disbursement(jdbcTemplate, farmerB1, staffId, LocalDate.of(2019, 6, 30), "50.55", "CONFIRMED",
				null);

		aggregatorToken(aggregator);
		adminToken = AggregateTestSupport.token(mockMvc, "/api/v1/auth/staff/login", "username", admin);
		staffToken = AggregateTestSupport.token(mockMvc, "/api/v1/auth/staff/login", "username", staff);
		farmerToken = AggregateTestSupport.token(mockMvc, "/api/v1/auth/portal/login", "mobileNumber", mobileA1);
	}

	private String aggregatorToken;

	private void aggregatorToken(String username) throws Exception {
		aggregatorToken = AggregateTestSupport.token(mockMvc, "/api/v1/auth/aggregator/login", "username", username);
	}

	// ---- helpers ------------------------------------------------------------------------------------------

	private String call(String url, String token, int expected) throws Exception {
		MockHttpServletRequestBuilder request = get(url);
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private JsonNode read(String url) throws Exception {
		return JSON.readTree(call(url, aggregatorToken, 200));
	}

	private static JsonNode center(JsonNode body, String id) {
		for (JsonNode c : body.get("data").get("centers")) {
			if (c.get("collectionCenterId").asString().equals(id)) {
				return c;
			}
		}
		throw new AssertionError("Center not on the page: " + id);
	}

	private static void assertDecimal(JsonNode actual, String expected) {
		if (expected == null) {
			assertThat(actual.isNull()).isTrue();
			return;
		}
		assertThat(actual.isNull()).isFalse();
		assertThat(actual.decimalValue()).isEqualTo(new BigDecimal(expected));
	}

	private List<String> centerIdsOnPage(String route, int page, int limit) throws Exception {
		JsonNode body = read(route + "?page=" + page + "&limit=" + limit);
		List<String> ids = new ArrayList<>();
		body.get("data").get("centers").forEach(c -> ids.add(c.get("collectionCenterId").asString()));
		return ids;
	}

	// ---- figures ------------------------------------------------------------------------------------------

	// Given Centers Alpha, Beta and an idle Gamma, with boundary Intakes
	// When the Aggregator reads volume for the default period (clock 2019-06-15, so June 2019)
	// Then every Center and the total are exact, Gamma is 0.00, and the Intakes just outside the period are not counted
	@Test
	void reqFuncAuth4_givenSeededCenters_whenVolume_thenExactPerCenterAndTotal() throws Exception {
		JsonNode body = read(VOLUME + "?limit=100");

		assertThat(body.get("success").asBoolean()).isTrue();
		assertThat(body.get("error").isNull()).isTrue();
		assertThat(body.get("data").get("period").get("from").asString()).isEqualTo("2019-06-01");
		assertThat(body.get("data").get("period").get("to").asString()).isEqualTo("2019-06-30");
		assertDecimal(center(body, alpha).get("totalVolumeLiters"), "30.50");
		assertDecimal(center(body, beta).get("totalVolumeLiters"), "13.00");
		assertDecimal(center(body, gamma).get("totalVolumeLiters"), "0.00");
		assertDecimal(body.get("data").get("totalVolumeLiters"), "43.50");
		assertThat(center(body, alpha).get("name").asString()).isEqualTo("Aaa Alpha 2019");
		assertThat(center(body, alpha).get("region").asString()).isEqualTo("North");
	}

	// Given the same data
	// When the Aggregator reads quality
	// Then averages are sum over count HALF_UP per Center, null for Gamma, and overall is total sum over total count
	@Test
	void reqFuncAuth4_givenSeededCenters_whenQuality_thenExactAveragesAndNullForIdleCenter() throws Exception {
		JsonNode body = read(QUALITY + "?limit=100");

		assertDecimal(center(body, alpha).get("averageFatPercent"), "4.03");
		assertDecimal(center(body, alpha).get("averageSnfPercent"), "8.08");
		assertDecimal(center(body, beta).get("averageFatPercent"), "3.78");
		assertDecimal(center(body, beta).get("averageSnfPercent"), "8.15");
		assertDecimal(center(body, gamma).get("averageFatPercent"), null);
		assertDecimal(center(body, gamma).get("averageSnfPercent"), null);
		assertDecimal(body.get("data").get("averageFatPercent"), "3.90");
		assertDecimal(body.get("data").get("averageSnfPercent"), "8.11");
	}

	// Given the same data
	// When the Aggregator reads payouts
	// Then earned is the Intake payout sum; paid counts CONFIRMED, DISPUTED and FLAGGED originals; reversed counts the
	//      CONFIRMED Reversal; INITIATED, PROOF_UPLOADED and the dates outside the period count nowhere; no netting
	@Test
	void reqFuncAuth4_givenSeededCenters_whenPayouts_thenEarnedPaidReversedExactAndNotNetted() throws Exception {
		JsonNode body = read(PAYOUTS + "?limit=100");

		JsonNode a = center(body, alpha);
		assertDecimal(a.get("earnedAmount"), "3050.55");
		assertDecimal(a.get("paidAmount"), "800.10");
		assertDecimal(a.get("reversedAmount"), "200.00");
		JsonNode b = center(body, beta);
		assertDecimal(b.get("earnedAmount"), "1300.75");
		assertDecimal(b.get("paidAmount"), "50.55");
		assertDecimal(b.get("reversedAmount"), "0.00");
		JsonNode g = center(body, gamma);
		assertDecimal(g.get("earnedAmount"), "0.00");
		assertDecimal(g.get("paidAmount"), "0.00");
		assertDecimal(g.get("reversedAmount"), "0.00");
		assertDecimal(body.get("data").get("earnedAmount"), "4351.30");
		assertDecimal(body.get("data").get("paidAmount"), "850.65");
		assertDecimal(body.get("data").get("reversedAmount"), "200.00");
	}

	// Given explicit from and to
	// When a single day is asked for
	// Then both ends are inclusive and the window is the whole UTC day: 2019-06-01 holds only the 00:00:00 Intake
	@Test
	void reqFuncAuth4_givenSingleDayPeriods_whenVolume_thenInclusiveUtcDays() throws Exception {
		JsonNode first = read(VOLUME + "?from=2019-06-01&to=2019-06-01&limit=100");
		JsonNode last = read(VOLUME + "?from=2019-06-30&to=2019-06-30&limit=100");
		JsonNode before = read(VOLUME + "?from=2019-05-31&to=2019-05-31&limit=100");

		assertDecimal(center(first, alpha).get("totalVolumeLiters"), "10.00");
		assertDecimal(center(last, alpha).get("totalVolumeLiters"), "20.50");
		assertDecimal(center(before, alpha).get("totalVolumeLiters"), "99.00");
		assertThat(first.get("data").get("period").get("from").asString()).isEqualTo("2019-06-01");
	}

	// Given Disbursements on the first and last day of the period
	// When payouts for those single days are read
	// Then the Disbursement date is inclusive at both ends
	@Test
	void reqFuncAuth4_givenSingleDayPeriods_whenPayouts_thenDisbursementDatesInclusive() throws Exception {
		JsonNode lastDay = read(PAYOUTS + "?from=2019-06-30&to=2019-06-30&limit=100");
		JsonNode dayBefore = read(PAYOUTS + "?from=2019-05-31&to=2019-05-31&limit=100");

		assertDecimal(center(lastDay, beta).get("paidAmount"), "50.55");
		assertDecimal(center(lastDay, alpha).get("paidAmount"), "0.00");
		assertDecimal(center(dayBefore, alpha).get("paidAmount"), "8888.88");
	}

	// Given the three Centers and every route
	// When all pages of limit 1 are read
	// Then the page meta is right, the pages are disjoint, the same on all three routes, and the per-Center values of
	//      all pages add up to the total of the response (totals cover every Center, not the page)
	@Test
	void reqFuncAuth4_givenAllPages_whenReadOnEveryRoute_thenAlignedAndTotalsAddUp() throws Exception {
		JsonNode first = read(VOLUME + "?page=1&limit=1");
		long total = first.get("meta").get("total").asLong();
		assertThat(total).isGreaterThanOrEqualTo(3);
		assertThat(first.get("meta").get("limit").asInt()).isEqualTo(1);
		assertThat(first.get("meta").get("totalPages").asLong()).isEqualTo(total);
		BigDecimal volumeTotal = first.get("data").get("totalVolumeLiters").decimalValue();
		BigDecimal sum = BigDecimal.ZERO;
		List<String> seen = new ArrayList<>();
		for (int page = 1; page <= total; page++) {
			List<String> ids = centerIdsOnPage(VOLUME, page, 1);
			assertThat(centerIdsOnPage(QUALITY, page, 1)).isEqualTo(ids);
			assertThat(centerIdsOnPage(PAYOUTS, page, 1)).isEqualTo(ids);
			assertThat(ids).hasSize(1);
			assertThat(seen).doesNotContainAnyElementsOf(ids);
			seen.addAll(ids);
			JsonNode body = read(VOLUME + "?page=" + page + "&limit=1");
			assertThat(body.get("data").get("totalVolumeLiters").decimalValue()).isEqualTo(volumeTotal);
			sum = sum.add(body.get("data").get("centers").get(0).get("totalVolumeLiters").decimalValue());
		}
		assertThat(sum).isEqualByComparingTo(volumeTotal);
		assertThat(seen).containsSubsequence(alpha, beta, gamma);
		assertThat(centerIdsOnPage(VOLUME, (int) total + 1, 1)).isEmpty();
	}

	// ---- authorization ------------------------------------------------------------------------------------

	// Given every aggregate route
	// When an Aggregator, a Staff, an Admin and a Farmer call it
	// Then only the Aggregator gets 200; the others get the exact 403 body
	@Test
	void reqFuncAuth4_givenRoleMatrix_whenEveryRoute_thenOnlyAggregatorAllowed() throws Exception {
		for (String route : ROUTES) {
			call(route, aggregatorToken, 200);
			assertThat(call(route, staffToken, 403)).as(route).isEqualTo(FORBIDDEN);
			assertThat(call(route, adminToken, 403)).as(route).isEqualTo(FORBIDDEN);
			assertThat(call(route, farmerToken, 403)).as(route).isEqualTo(FORBIDDEN);
		}
	}

	// Given no token, an expired token and a tampered token
	// When every aggregate route is called
	// Then the exact 401 body
	@Test
	void reqFuncAuth4_givenNoExpiredOrTamperedToken_whenEveryRoute_then401Exact() throws Exception {
		JwtTokenProvider old = new JwtTokenProvider(jwtProperties,
				Clock.fixed(NOW.minus(Duration.ofHours(3)), ZoneOffset.UTC));
		String expired = old.issue(new AuthenticatedPrincipal("official-1", Role.AGGREGATOR_MANAGEMENT, null, null));
		String tampered = aggregatorToken.substring(0, aggregatorToken.length() - 3)
				+ (aggregatorToken.endsWith("AAA") ? "BBB" : "AAA");

		for (String route : ROUTES) {
			assertThat(call(route, null, 401)).as(route).isEqualTo(UNAUTHORIZED);
			assertThat(call(route, expired, 401)).as(route).isEqualTo(UNAUTHORIZED);
			assertThat(call(route, tampered, 401)).as(route).isEqualTo(UNAUTHORIZED);
		}
	}

	// ---- validation ---------------------------------------------------------------------------------------

	// Given bad dates, from after to, a range over 366 days, bad paging and forbidden extra parameters
	// When every route is called by the Aggregator
	// Then the exact generic 400; 366 days exactly is still 200
	@Test
	void reqFuncAuth4_givenInvalidQuery_whenEveryRoute_then400Generic() throws Exception {
		List<String> bad = List.of("?from=2019-13-01", "?from=nope", "?to=2019-6-1", "?from=2019-06-10&to=2019-06-09",
				"?from=2018-01-01&to=2019-01-02", "?page=0", "?page=-1", "?page=x", "?limit=0", "?limit=101", "?limit=x",
				"?collectionCenterId=abc", "?farmerId=abc", "?sort=name", "?from=2019-06-01&from=2019-06-02");
		for (String route : ROUTES) {
			for (String query : bad) {
				assertThat(call(route + query, aggregatorToken, 400)).as(route + query).isEqualTo(BAD_REQUEST);
			}
			call(route + "?from=2018-01-01&to=2019-01-01", aggregatorToken, 200);
		}
	}

	// ---- no record-level data -----------------------------------------------------------------------------

	// Given the three responses
	// When every JSON key is scanned
	// Then none contains farmer, intake, disbursement, ledger, staff, mobile, bank, account, proof or reason, and the
	//      only id key is collectionCenterId
	@Test
	void reqFuncAuth4_inv09_givenResponses_whenScanningKeys_thenNoRecordLevelData() throws Exception {
		for (String route : ROUTES) {
			Set<String> keys = new java.util.TreeSet<>();
			collectKeys(read(route + "?limit=100"), keys);
			for (String key : keys) {
				String lower = key.toLowerCase(Locale.ROOT);
				assertThat(LEAK_FRAGMENTS.stream().filter(lower::contains).toList()).as(route + " key " + key).isEmpty();
				assertThat(!lower.endsWith("id") || key.equals("collectionCenterId")).as(route + " id key " + key)
						.isTrue();
			}
			assertThat(keys).contains("collectionCenterId");
		}
	}

	private static void collectKeys(JsonNode node, Set<String> keys) {
		if (node.isObject()) {
			node.propertyNames().forEach(name -> {
				keys.add(name);
				collectKeys(node.get(name), keys);
			});
		}
		else if (node.isArray()) {
			node.forEach(child -> collectKeys(child, keys));
		}
	}

	// ---- one real response per route, for the report -------------------------------------------------------

	// Given the seeded data
	// When the Aggregator reads each route with limit 3 for the seeded period
	// Then the three bodies are printed (fake data) so they can be quoted
	@Test
	void reqFuncAuth4_givenSeededData_whenReadingEachRoute_thenPrintSampleBodies() throws Exception {
		for (String route : ROUTES) {
			System.out.println("SAMPLE " + route + " -> " + call(route + "?from=2019-06-01&to=2019-06-30&page=1&limit=100",
					aggregatorToken, 200));
		}
		assertThat(farmerA1).isNotNull();
	}
}
