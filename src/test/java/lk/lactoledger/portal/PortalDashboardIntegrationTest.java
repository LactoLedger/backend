package lk.lactoledger.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.JwtProperties;
import lk.lactoledger.auth.JwtTokenProvider;
import lk.lactoledger.auth.Role;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.farmer.MutableClock;
import lk.lactoledger.portal.DashboardTestData.DisbursementSeed;
import lk.lactoledger.portal.DashboardTestData.IntakeSeed;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Farmer Portal dashboard on a real MySQL 8.4: TC-BB-PORTAL-04, TC-BB-PORTAL-05, TC-BB-PORTAL-10. Tokens come from the
 * REAL login endpoints; the Clock is fixed at 2026-10-15T12:00:00Z, so the default window is 2026-05 to 2026-10.
 * @Transactional: every test rolls back. All values are fake. Seed: Centers X and Y; Farmers A and B (X) and D (Y);
 * Staff, Admin, Aggregator.
 */
@AutoConfigureMockMvc
@Transactional
@Import(PortalDashboardIntegrationTest.ClockConfig.class)
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class PortalDashboardIntegrationTest extends AbstractMySqlIntegrationTest {

	@TestConfiguration
	static class ClockConfig {
		@Bean
		@Primary
		MutableClock dashboardTestClock() {
			return new MutableClock(NOW);
		}
	}

	private static final Instant NOW = Instant.parse("2026-10-15T12:00:00Z");
	private static final String PASSWORD = "Correct-Horse-9";
	private static final String DASHBOARD = "/api/v1/portal/dashboard";
	private static final String NOT_AUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Not authorized to access this resource\",\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";
	private static final String BAD_REQUEST = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\",\"meta\":null}";
	private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
			.build();

	/** Farmer A's Intakes: four months with Intakes, July empty, boundary Intakes, two outside the default window. */
	private static final List<IntakeSeed> INTAKES_A = List.of(
			new IntakeSeed(LocalDateTime.of(2026, 4, 30, 23, 59, 59), "99.00", "5.00", "9.00", "9999.99"),
			new IntakeSeed(LocalDateTime.of(2026, 5, 31, 23, 59, 59), "10.00", "4.10", "8.20", "1000.10"),
			new IntakeSeed(LocalDateTime.of(2026, 6, 1, 0, 0, 0), "20.50", "3.80", "8.00", "2050.55"),
			new IntakeSeed(LocalDateTime.of(2026, 6, 30, 12, 0, 0), "5.25", "4.00", "8.10", "525.25"),
			new IntakeSeed(LocalDateTime.of(2026, 8, 10, 6, 0, 0), "12.00", "4.05", "8.15", "1234.56"),
			new IntakeSeed(LocalDateTime.of(2026, 8, 20, 18, 30, 0), "8.00", "4.00", "8.11", "808.08"),
			new IntakeSeed(LocalDateTime.of(2026, 9, 15, 8, 0, 0), "33.33", "4.21", "8.31", "3333.33"),
			new IntakeSeed(LocalDateTime.of(2026, 10, 1, 0, 0, 0), "7.00", "4.50", "8.50", "777.70"),
			new IntakeSeed(LocalDateTime.of(2026, 11, 1, 0, 0, 0), "98.00", "5.00", "9.00", "9898.98"));

	/** Farmer A's Disbursements: INITIATED and PROOF_UPLOADED must count nowhere; index 2 is reversed by index 3. */
	private static final List<DisbursementSeed> DISBURSEMENTS_A = List.of(
			DisbursementSeed.original(LocalDate.of(2026, 4, 30), "8888.88", "CONFIRMED"),
			DisbursementSeed.original(LocalDate.of(2026, 5, 1), "12.34", "CONFIRMED"),
			DisbursementSeed.original(LocalDate.of(2026, 8, 3), "606.06", "DISPUTED"),
			DisbursementSeed.reversalOf(2, LocalDate.of(2026, 8, 20), "606.06"),
			DisbursementSeed.original(LocalDate.of(2026, 6, 5), "1111.11", "CONFIRMED"),
			DisbursementSeed.original(LocalDate.of(2026, 9, 2), "255.55", "FLAGGED"),
			DisbursementSeed.original(LocalDate.of(2026, 9, 10), "3000.01", "INITIATED"),
			DisbursementSeed.original(LocalDate.of(2026, 9, 11), "4000.02", "PROOF_UPLOADED"),
			DisbursementSeed.original(LocalDate.of(2026, 10, 1), "100.10", "CONFIRMED"),
			DisbursementSeed.original(LocalDate.of(2026, 10, 31), "56.78", "CONFIRMED"),
			DisbursementSeed.original(LocalDate.of(2026, 11, 1), "7777.77", "CONFIRMED"));

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private JwtProperties jwtProperties;

	private DbFixtures db;
	private String centerX;
	private String centerY;
	private String staffId;
	private String farmerA;
	private String farmerB;
	private String farmerD;
	private String mobileA;
	private String mobileB;
	private String adminX;
	private String staffX;
	private String aggregator;

	@BeforeEach
	void seed() {
		db = new DbFixtures(jdbcTemplate);
		String hash = encoder.encode(PASSWORD);
		centerX = db.center();
		centerY = db.center();
		adminX = unique("ax-");
		staffX = unique("sx-");
		staffId = db.staffWithLogin(centerX, adminX, "ADMIN", hash);
		db.staffWithLogin(centerX, staffX, "STAFF", hash);
		aggregator = unique("agg-");
		db.aggregatorOfficialWithHash(aggregator, hash);
		mobileA = mobile();
		mobileB = mobile();
		farmerA = db.farmerWithPortal(centerX, mobileA, "SMARTPHONE", hash);
		farmerB = db.farmerWithPortal(centerX, mobileB, "SMARTPHONE", hash);
		farmerD = db.farmerWithPortal(centerY, mobile(), "SMARTPHONE", hash);
		jdbcTemplate.update("UPDATE farmer SET ledger_balance = ? WHERE farmer_id = ?", DbFixtures.dec("424242.42"),
				farmerA);
		DashboardTestData.insertAll(jdbcTemplate, farmerA, centerX, staffId, INTAKES_A, DISBURSEMENTS_A);
	}

	// ---- helpers ------------------------------------------------------------------------------------------

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private static String mobile() {
		return "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
	}

	private String token(String path, String key, String identity) throws Exception {
		String json = "{\"" + key + "\":\"" + identity + "\",\"password\":\"" + PASSWORD + "\"}";
		String body = mockMvc.perform(post(path).contentType("application/json").content(json))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private String farmerToken(String mobileNumber) throws Exception {
		return token("/api/v1/auth/portal/login", "mobileNumber", mobileNumber);
	}

	private String call(MockHttpServletRequestBuilder request, String token, int expected) throws Exception {
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private JsonNode data(String body) {
		return JSON.readTree(body).get("data");
	}

	private static BigDecimal sum(List<BigDecimal> values) {
		return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.UNNECESSARY);
	}

	private static List<IntakeSeed> intakesIn(YearMonth month) {
		return INTAKES_A.stream().filter(s -> YearMonth.from(s.at()).equals(month)).toList();
	}

	private static List<DisbursementSeed> disbursementsIn(YearMonth month, Predicate<DisbursementSeed> filter) {
		return DISBURSEMENTS_A.stream().filter(s -> YearMonth.from(s.date()).equals(month)).filter(filter).toList();
	}

	/** Average computed independently of the assembler: sum divided by count, scale 2, HALF_UP. */
	private static BigDecimal expectedAverage(List<IntakeSeed> seeds, Function<IntakeSeed, String> value) {
		if (seeds.isEmpty()) {
			return null;
		}
		BigDecimal total = sum(seeds.stream().map(s -> new BigDecimal(value.apply(s))).toList());
		return total.divide(BigDecimal.valueOf(seeds.size()), 2, RoundingMode.HALF_UP);
	}

	private static void assertExactDecimal(JsonNode actual, BigDecimal expected, String what) {
		if (expected == null) {
			assertThat(actual.isNull()).as(what).isTrue();
			return;
		}
		assertThat(actual.isNull()).as(what).isFalse();
		assertThat(actual.decimalValue()).as(what).isEqualTo(expected);
	}

	private void assertMonth(JsonNode data, int index, YearMonth month) {
		assertThat(data.get("volumeTrend").get(index).get("month").asString()).isEqualTo(month.toString());
		assertThat(data.get("qualityTrend").get(index).get("month").asString()).isEqualTo(month.toString());
		assertThat(data.get("earningsTrend").get(index).get("month").asString()).isEqualTo(month.toString());

		List<IntakeSeed> intakes = intakesIn(month);
		String at = " " + month;
		assertExactDecimal(data.get("volumeTrend").get(index).get("totalVolumeLiters"),
				sum(intakes.stream().map(s -> new BigDecimal(s.volume())).toList()), "volume" + at);
		assertExactDecimal(data.get("qualityTrend").get(index).get("averageFatPercent"),
				expectedAverage(intakes, IntakeSeed::fat), "fat" + at);
		assertExactDecimal(data.get("qualityTrend").get(index).get("averageSnfPercent"),
				expectedAverage(intakes, IntakeSeed::snf), "snf" + at);
		JsonNode earnings = data.get("earningsTrend").get(index);
		assertExactDecimal(earnings.get("earnedAmount"), sum(intakes.stream().map(s -> new BigDecimal(s.payout())).toList()),
				"earned" + at);
		Predicate<DisbursementSeed> paid = s -> !s.isReversal()
				&& Set.of("CONFIRMED", "DISPUTED", "FLAGGED").contains(s.status());
		Predicate<DisbursementSeed> reversed = s -> s.isReversal() && s.status().equals("CONFIRMED");
		assertExactDecimal(earnings.get("paidAmount"),
				sum(disbursementsIn(month, paid).stream().map(s -> new BigDecimal(s.amount())).toList()), "paid" + at);
		assertExactDecimal(earnings.get("reversedAmount"),
				sum(disbursementsIn(month, reversed).stream().map(s -> new BigDecimal(s.amount())).toList()),
				"reversed" + at);
	}

	// ---- PORTAL.4 / TC-BB-PORTAL-04 -----------------------------------------------------------------------

	// Given Farmer A with Intakes in May, June, August, September and October, none in July, boundary Intakes, a
	//       DISPUTED original with its Reversal, a FLAGGED original, and INITIATED and PROOF_UPLOADED rows
	// When A requests the dashboard with the default window (clock 2026-10-15)
	// Then six months 2026-05 to 2026-10, oldest first, and every volume, average, earned, paid and reversed figure
	//      equals the independently computed BigDecimal at scale 2; July is zeros and null averages
	@Test
	void reqFuncPortal4_tcBbPortal04_givenFarmerWithHistory_whenDefaultDashboard_thenEveryFigureExact()
			throws Exception {
		JsonNode data = data(call(get(DASHBOARD), farmerToken(mobileA), 200));

		assertThat(data.get("volumeTrend").size()).isEqualTo(6);
		assertThat(data.get("qualityTrend").size()).isEqualTo(6);
		assertThat(data.get("earningsTrend").size()).isEqualTo(6);
		for (int i = 0; i < 6; i++) {
			assertMonth(data, i, YearMonth.of(2026, 5).plusMonths(i));
		}
	}

	// Given the same history
	// When the dashboard is read
	// Then hand-checked anchors hold: June volume 25.75, August fat 4.03 (4.025 rounded HALF_UP), August paid 606.06 and
	//      reversed 606.06, September paid 255.55 (INITIATED and PROOF_UPLOADED not counted), July empty
	@Test
	void reqFuncPortal4_tcBbPortal04_givenFarmerWithHistory_whenDashboard_thenHandCheckedAnchors() throws Exception {
		JsonNode data = data(call(get(DASHBOARD), farmerToken(mobileA), 200));

		assertThat(data.get("volumeTrend").get(1).get("totalVolumeLiters").decimalValue())
				.isEqualTo(new BigDecimal("25.75"));
		assertThat(data.get("qualityTrend").get(3).get("averageFatPercent").decimalValue())
				.isEqualTo(new BigDecimal("4.03"));
		assertThat(data.get("qualityTrend").get(3).get("averageSnfPercent").decimalValue())
				.isEqualTo(new BigDecimal("8.13"));
		assertThat(data.get("earningsTrend").get(3).get("paidAmount").decimalValue()).isEqualTo(new BigDecimal("606.06"));
		assertThat(data.get("earningsTrend").get(3).get("reversedAmount").decimalValue())
				.isEqualTo(new BigDecimal("606.06"));
		assertThat(data.get("earningsTrend").get(4).get("paidAmount").decimalValue()).isEqualTo(new BigDecimal("255.55"));
		assertThat(data.get("volumeTrend").get(2).get("totalVolumeLiters").decimalValue())
				.isEqualTo(new BigDecimal("0.00"));
		assertThat(data.get("qualityTrend").get(2).get("averageFatPercent").isNull()).isTrue();
		assertThat(data.get("qualityTrend").get(2).get("averageSnfPercent").isNull()).isTrue();
		assertThat(data.get("earningsTrend").get(2).get("earnedAmount").decimalValue())
				.isEqualTo(new BigDecimal("0.00"));
	}

	// Given the history
	// When months is 1, 7 and 24
	// Then 1 gives only 2026-10; 7 adds 2026-04 so the 23:59:59 Intake on 30 April now counts; 24 starts 2024-11
	@Test
	void reqFuncPortal4_givenMonthsParameter_whenRequested_thenWindowFollowsIt() throws Exception {
		String a = farmerToken(mobileA);

		JsonNode one = data(call(get(DASHBOARD + "?months=1"), a, 200));
		assertThat(one.get("volumeTrend").size()).isEqualTo(1);
		assertMonth(one, 0, YearMonth.of(2026, 10));

		JsonNode seven = data(call(get(DASHBOARD + "?months=7"), a, 200));
		assertThat(seven.get("volumeTrend").size()).isEqualTo(7);
		assertMonth(seven, 0, YearMonth.of(2026, 4));
		assertThat(seven.get("volumeTrend").get(0).get("totalVolumeLiters").decimalValue())
				.isEqualTo(new BigDecimal("99.00"));
		assertThat(seven.get("earningsTrend").get(0).get("paidAmount").decimalValue())
				.isEqualTo(new BigDecimal("8888.88"));

		JsonNode max = data(call(get(DASHBOARD + "?months=24"), a, 200));
		assertThat(max.get("volumeTrend").size()).isEqualTo(24);
		assertThat(max.get("volumeTrend").get(0).get("month").asString()).isEqualTo("2024-11");
		assertThat(max.get("volumeTrend").get(23).get("month").asString()).isEqualTo("2026-10");
	}

	// Given invalid months values
	// When the dashboard is requested
	// Then the exact generic 400
	@Test
	void reqFuncPortal4_givenInvalidMonths_whenRequested_then400Generic() throws Exception {
		String a = farmerToken(mobileA);

		for (String query : List.of("?months=0", "?months=25", "?months=-1", "?months=abc", "?months=2.5")) {
			assertThat(call(get(DASHBOARD + query), a, 400)).as(query).isEqualTo(BAD_REQUEST);
		}
		// An empty value is treated by Spring as absent, so the default of 6 applies.
		assertThat(data(call(get(DASHBOARD + "?months="), a, 200)).get("volumeTrend").size()).isEqualTo(6);
	}

	// Given a Farmer with no Intakes or Disbursements
	// When the dashboard is requested
	// Then six points of zeros and null averages, not an error
	@Test
	void reqFuncPortal4_givenFarmerWithNoHistory_whenDashboard_thenZeroPointsNotError() throws Exception {
		JsonNode data = data(call(get(DASHBOARD), farmerToken(mobileB), 200));

		assertThat(data.get("volumeTrend").size()).isEqualTo(6);
		for (int i = 0; i < 6; i++) {
			assertThat(data.get("volumeTrend").get(i).get("totalVolumeLiters").decimalValue())
					.isEqualTo(new BigDecimal("0.00"));
			assertThat(data.get("qualityTrend").get(i).get("averageFatPercent").isNull()).isTrue();
			assertThat(data.get("earningsTrend").get(i).get("earnedAmount").decimalValue())
					.isEqualTo(new BigDecimal("0.00"));
			assertThat(data.get("earningsTrend").get(i).get("paidAmount").decimalValue())
					.isEqualTo(new BigDecimal("0.00"));
			assertThat(data.get("earningsTrend").get(i).get("reversedAmount").decimalValue())
					.isEqualTo(new BigDecimal("0.00"));
		}
	}

	// ---- PORTAL.5 / TC-BB-PORTAL-05 -----------------------------------------------------------------------

	// Given A's baseline dashboard (B and D have no rows yet)
	// When large Intakes and Disbursements are added for Farmer B (same Collection Center) in the same months, then more
	//      for Farmer D at another Collection Center
	// Then A's full JSON response is identical to the baseline each time
	@Test
	void reqFuncPortal5_tcBbPortal05_givenOtherFarmersRows_whenADashboard_thenIdenticalToBaseline() throws Exception {
		String a = farmerToken(mobileA);
		String baseline = call(get(DASHBOARD), a, 200);
		String baselineYear = call(get(DASHBOARD + "?months=24"), a, 200);

		List<IntakeSeed> big = new ArrayList<>();
		List<DisbursementSeed> bigPay = new ArrayList<>();
		for (int month = 5; month <= 10; month++) {
			big.add(new IntakeSeed(LocalDateTime.of(2026, month, 3, 7, 0), "9000.00", "6.00", "9.50", "900000.00"));
			big.add(new IntakeSeed(LocalDateTime.of(2026, month, 28, 7, 0), "8000.00", "2.00", "7.00", "800000.00"));
			bigPay.add(DisbursementSeed.original(LocalDate.of(2026, month, 4), "500000.00", "CONFIRMED"));
			bigPay.add(DisbursementSeed.original(LocalDate.of(2026, month, 5), "400000.00", "DISPUTED"));
		}
		DashboardTestData.insertAll(jdbcTemplate, farmerB, centerX, staffId, big, bigPay);
		assertThat(call(get(DASHBOARD), a, 200)).isEqualTo(baseline);
		assertThat(call(get(DASHBOARD + "?months=24"), a, 200)).isEqualTo(baselineYear);

		String staffY = db.staff(centerY);
		DashboardTestData.insertAll(jdbcTemplate, farmerD, centerY, staffY, big, bigPay);
		assertThat(call(get(DASHBOARD), a, 200)).isEqualTo(baseline);
		assertThat(call(get(DASHBOARD + "?months=24"), a, 200)).isEqualTo(baselineYear);
	}

	// Given B's token and A's history
	// When B requests the dashboard
	// Then B sees only B's own (empty) figures and nothing of A's
	@Test
	void reqFuncPortal5_givenFarmerB_whenDashboard_thenNothingOfA() throws Exception {
		String body = call(get(DASHBOARD), farmerToken(mobileB), 200);

		assertThat(body).doesNotContain("25.75", "1111.11", "606.06", farmerA, mobileA);
	}

	// Given the dashboard response
	// When every key at every level is collected
	// Then the keys are exactly the contract and none names a center, rank, percentile, comparison, other Farmer or balance
	@Test
	void reqFuncPortal5_reqFuncPdpa10_givenDashboard_whenListingKeys_thenOnlyOwnFigureKeys() throws Exception {
		String body = call(get(DASHBOARD), farmerToken(mobileA), 200);
		JsonNode root = JSON.readTree(body);
		JsonNode data = root.get("data");

		assertThat(new TreeSet<>(root.propertyNames())).containsExactly("data", "error", "meta", "success");
		assertThat(new TreeSet<>(data.propertyNames())).containsExactly("earningsTrend", "qualityTrend", "volumeTrend");
		assertThat(new TreeSet<>(data.get("volumeTrend").get(0).propertyNames()))
				.containsExactly("month", "totalVolumeLiters");
		assertThat(new TreeSet<>(data.get("qualityTrend").get(0).propertyNames()))
				.containsExactly("averageFatPercent", "averageSnfPercent", "month");
		assertThat(new TreeSet<>(data.get("earningsTrend").get(0).propertyNames()))
				.containsExactly("earnedAmount", "month", "paidAmount", "reversedAmount");
		Set<String> allKeys = new TreeSet<>();
		collectKeys(root, allKeys);
		assertThat(allKeys).noneMatch(k -> k.toLowerCase().matches(".*(rank|percentile|balance|center|compar|other|"
				+ "farmercount|totalfarmers|ledger|peer|cohort).*"));
		assertThat(root.get("meta").isNull()).isTrue();
		assertThat(body).doesNotContain("424242.42", farmerA, centerX, mobileA);
	}

	private static void collectKeys(JsonNode node, Set<String> keys) {
		node.properties().forEach(entry -> {
			keys.add(entry.getKey());
			collectKeys(entry.getValue(), keys);
		});
		node.forEach(child -> collectKeys(child, keys));
	}

	// ---- PORTAL.10 and access rules -----------------------------------------------------------------------

	// Given A's token
	// When A names B's farmerId, or any collectionCenterId, on the dashboard
	// Then 403 with the exact PORTAL.10 body and nothing of B's; A's own farmerId gives the same 200 as no parameter
	@Test
	void reqFuncPortal10_tcBbPortal10_givenForeignScopeParameters_whenDashboard_then403ExactAndOwnIdIgnored()
			throws Exception {
		String a = farmerToken(mobileA);

		String foreign = call(get(DASHBOARD + "?farmerId=" + farmerB), a, 403);
		assertThat(foreign).isEqualTo(NOT_AUTHORIZED).doesNotContain(farmerB, mobileB);
		assertThat(call(get(DASHBOARD + "?months=3&farmerId=" + farmerB), a, 403)).isEqualTo(NOT_AUTHORIZED);
		assertThat(call(get(DASHBOARD + "?collectionCenterId=" + centerX), a, 403)).isEqualTo(NOT_AUTHORIZED);
		assertThat(call(get(DASHBOARD + "?farmerId=" + farmerA), a, 200)).isEqualTo(call(get(DASHBOARD), a, 200));
	}

	// Given a Staff, an Admin and an Aggregator Management token
	// When each calls the dashboard (also with a foreign farmerId)
	// Then the exact "Insufficient privileges" 403, never data
	@Test
	void reqFuncPortal10_reqFuncAuth6_givenNonFarmerTokens_whenDashboard_then403InsufficientPrivileges()
			throws Exception {
		List<String> tokens = List.of(token("/api/v1/auth/staff/login", "username", staffX),
				token("/api/v1/auth/staff/login", "username", adminX),
				token("/api/v1/auth/aggregator/login", "username", aggregator));
		for (String token : tokens) {
			for (String query : List.of("", "?farmerId=" + farmerB, "?months=3")) {
				assertThat(call(get(DASHBOARD + query), token, 403)).isEqualTo(FORBIDDEN);
			}
		}
	}

	// Given no token and an expired Farmer token
	// When the dashboard is called
	// Then the exact 401 body
	@Test
	void reqFuncPortal10_reqFuncAuth5_givenNoTokenOrExpiredToken_whenDashboard_then401Exact() throws Exception {
		JwtTokenProvider old = new JwtTokenProvider(jwtProperties, Clock.fixed(NOW.minus(Duration.ofHours(3)),
				java.time.ZoneOffset.UTC));
		String expired = old.issue(new AuthenticatedPrincipal(farmerA, Role.FARMER, null, farmerA));

		assertThat(call(get(DASHBOARD), null, 401)).isEqualTo(UNAUTHORIZED);
		assertThat(call(get(DASHBOARD), expired, 401)).isEqualTo(UNAUTHORIZED);
	}

	// ---- logs ---------------------------------------------------------------------------------------------

	// Given successful reads, a 400 and 403s
	// When the captured log is inspected
	// Then no amount, volume, balance, mobile number, Farmer id or token appears
	@Test
	void reqNfSec33_givenDashboardRequests_whenInspectingLog_thenNothingSensitive(CapturedOutput output)
			throws Exception {
		String a = farmerToken(mobileA);
		call(get(DASHBOARD), a, 200);
		call(get(DASHBOARD + "?months=24"), a, 200);
		call(get(DASHBOARD + "?months=25"), a, 400);
		call(get(DASHBOARD + "?months=abc"), a, 400);
		call(get(DASHBOARD + "?farmerId=" + farmerB), a, 403);
		call(get(DASHBOARD + "?collectionCenterId=" + centerY), a, 403);

		assertThat(output.getAll()).doesNotContain(PASSWORD, mobileA, mobileB, a, "Bearer", "1000.10", "2050.55",
				"1234.56", "3333.33", "606.06", "1111.11", "255.55", "25.75", "424242.42", farmerA, farmerB);
	}
}
