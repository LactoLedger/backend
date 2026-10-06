package lk.lactoledger.inquiry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.auth.JwtProperties;
import lk.lactoledger.auth.JwtTokenProvider;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.common.security.ProbeCounter;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Data-layer RBAC on a real MySQL 8.4: TC-BB-AUTH-03, TC-BB-AUTH-04, TC-WB-AUTH-01. Tokens come from the REAL login
 * endpoints. @Transactional: every test rolls back. All values are fake.
 * Seed: Centers X and Y; Admin and Staff at each; Farmers fa and fb; Inquiries ia1, ia2 (X, fa) and ib1 (Y, fb).
 */
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class DataLayerRbacIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String PROBE = "/api/v1/test-probe";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\",\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private JwtProperties jwtProperties;
	@Autowired
	private ProbeCounter counter;
	@Autowired
	private InquiryRepository repository;
	@Autowired
	private InquiryQueryService service;

	private String centerX;
	private String centerY;
	private String adminX;
	private String staffX;
	private String adminY;
	private String farmerA;
	private String farmerB;
	private String mobileA;
	private String mobileB;
	private String aggregator;
	private String ia1;
	private String ia2;
	private String ib1;

	@BeforeEach
	void seed() {
		counter.reset();
		DbFixtures db = new DbFixtures(jdbcTemplate);
		String hash = encoder.encode(PASSWORD);
		centerX = db.center();
		centerY = db.center();
		adminX = unique("ax-");
		staffX = unique("sx-");
		adminY = unique("ay-");
		db.staffWithLogin(centerX, adminX, "ADMIN", hash);
		db.staffWithLogin(centerX, staffX, "STAFF", hash);
		db.staffWithLogin(centerY, adminY, "ADMIN", hash);
		db.staffWithLogin(centerY, unique("sy-"), "STAFF", hash);
		mobileA = mobile();
		mobileB = mobile();
		farmerA = db.farmerWithPortal(centerX, mobileA, "SMARTPHONE", hash);
		farmerB = db.farmerWithPortal(centerY, mobileB, "SMARTPHONE", hash);
		aggregator = unique("agg-");
		db.aggregatorOfficialWithHash(aggregator, hash);
		ia1 = db.inquiryAt(farmerA, centerX, LocalDateTime.of(2026, 10, 1, 8, 0));
		ia2 = db.inquiryAt(farmerA, centerX, LocalDateTime.of(2026, 10, 1, 9, 0));
		ib1 = db.inquiryAt(farmerB, centerY, LocalDateTime.of(2026, 10, 1, 10, 0));
	}

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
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

	private String staffToken(String username) throws Exception {
		return token("/api/v1/auth/staff/login", "username", username);
	}

	private String farmerToken(String mobileNumber) throws Exception {
		return token("/api/v1/auth/portal/login", "mobileNumber", mobileNumber);
	}

	private String aggregatorToken() throws Exception {
		return token("/api/v1/auth/aggregator/login", "username", aggregator);
	}

	private String call(MockHttpServletRequestBuilder request, String token, int expected) throws Exception {
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return mockMvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse()
				.getContentAsString();
	}

	private List<String> ids(String body) {
		return JsonPath.read(body, "$.data[*].inquiryId");
	}

	// ---- AUTH.3 / TC-BB-AUTH-03 / PORTAL.7 / Invariant 6 --------------------------------------------------

	// Given Inquiry ia1 at Center X
	// When the Admin of X, the Admin of Y, and the Admin of X (asking for Y's ib1) request them
	// Then X gets 200 with the row, and both cross-center reads are the exact 404, byte-identical to a missing id
	@Test
	void reqFuncAuth3_tcBbAuth03_givenCrossCenterReads_whenAdminRequests_then404ExactAndNoExistenceOracle()
			throws Exception {
		String x = staffToken(adminX);
		String y = staffToken(adminY);

		String own = call(get(PROBE + "/inquiries/" + ia1), x, 200);
		assertThat((String) JsonPath.read(own, "$.data.inquiryId")).isEqualTo(ia1);
		assertThat((String) JsonPath.read(own, "$.data.collectionCenterId")).isEqualTo(centerX);

		String crossXtoY = call(get(PROBE + "/inquiries/" + ia1), y, 404);
		String crossYtoX = call(get(PROBE + "/inquiries/" + ib1), x, 404);
		String missing = call(get(PROBE + "/inquiries/" + UUID.randomUUID()), x, 404);
		assertThat(crossXtoY).isEqualTo(NOT_FOUND).isEqualTo(crossYtoX).isEqualTo(missing);
	}

	// Given Inquiries at two centers
	// When each Admin lists
	// Then X sees exactly ia1 and ia2 (newest first), Y exactly ib1, with correct meta and working pagination
	@Test
	void reqFuncAuth3_reqFuncPortal7_givenTwoCenters_whenAdminsList_thenOnlyOwnRowsWithMetaAndPaging()
			throws Exception {
		String x = staffToken(adminX);
		String listX = call(get(PROBE + "/inquiries"), x, 200);
		assertThat(ids(listX)).containsExactly(ia2, ia1);
		assertThat((Integer) JsonPath.read(listX, "$.meta.total")).isEqualTo(2);
		assertThat((Integer) JsonPath.read(listX, "$.meta.page")).isEqualTo(1);
		assertThat((Integer) JsonPath.read(listX, "$.meta.limit")).isEqualTo(20);
		assertThat((Integer) JsonPath.read(listX, "$.meta.totalPages")).isEqualTo(1);

		String page2 = call(get(PROBE + "/inquiries?page=2&limit=1"), x, 200);
		assertThat(ids(page2)).containsExactly(ia1);
		assertThat((Integer) JsonPath.read(page2, "$.meta.total")).isEqualTo(2);
		assertThat((Integer) JsonPath.read(page2, "$.meta.totalPages")).isEqualTo(2);

		assertThat(ids(call(get(PROBE + "/inquiries"), staffToken(adminY), 200))).containsExactly(ib1);
	}

	// Given out-of-range paging values
	// When listed
	// Then the exact generic 400
	@Test
	void reqNfSec33_givenInvalidPaging_whenListed_then400Generic() throws Exception {
		String x = staffToken(adminX);
		for (String query : List.of("?page=0", "?limit=0", "?limit=101", "?page=-1")) {
			assertThat(call(get(PROBE + "/inquiries" + query), x, 400))
					.isEqualTo("{\"success\":false,\"data\":null,\"error\":\"Invalid request\",\"meta\":null}");
		}
	}

	// Given a STAFF and an ADMIN of Center X (TBD-07 assumption: identical permissions)
	// When both read the same data
	// Then the responses are byte-identical
	@Test
	void reqFuncAuth6_tbd07_givenStaffAndAdminOfOneCenter_whenReading_thenIdenticalResults() throws Exception {
		String admin = staffToken(adminX);
		String staff = staffToken(staffX);
		assertThat(call(get(PROBE + "/inquiries"), staff, 200)).isEqualTo(call(get(PROBE + "/inquiries"), admin, 200));
		assertThat(call(get(PROBE + "/inquiries/" + ia1), staff, 200))
				.isEqualTo(call(get(PROBE + "/inquiries/" + ia1), admin, 200));
		assertThat(call(get(PROBE + "/inquiries/" + ib1), staff, 404))
				.isEqualTo(call(get(PROBE + "/inquiries/" + ib1), admin, 404));
	}

	// ---- Invariant 9: Farmer scope ------------------------------------------------------------------------

	// Given Farmers fa and fb
	// When each lists, and fa asks for fb's Inquiry
	// Then each sees only their own, and the cross read is the exact 404
	@Test
	void reqFuncAuth2_invariant9_givenTwoFarmers_whenListingAndCrossReading_thenOwnOnlyAnd404() throws Exception {
		String fa = farmerToken(mobileA);
		String fb = farmerToken(mobileB);
		assertThat(ids(call(get(PROBE + "/inquiries"), fa, 200))).containsExactlyInAnyOrder(ia1, ia2);
		assertThat(ids(call(get(PROBE + "/inquiries"), fb, 200))).containsExactly(ib1);
		assertThat(call(get(PROBE + "/inquiries/" + ib1), fa, 404)).isEqualTo(NOT_FOUND);
		call(get(PROBE + "/inquiries/" + ia1), fa, 200);
	}

	// ---- TC-WB-AUTH-01: repository level, no HTTP, no service ---------------------------------------------

	// Given the repository
	// When called directly with the wrong scopes
	// Then other-center and other-farmer reads are empty, and Aggregate scope is refused for individual rows
	@Test
	void reqFuncAuth3_tcWbAuth01_givenRepositoryCalledDirectly_whenWrongScope_thenNoRowsOrAccessDenied() {
		assertThat(repository.findById(new CenterScope(centerY), ia1)).isEmpty();
		assertThat(repository.findById(new CenterScope(centerX), ia1)).isPresent();
		assertThat(repository.findPage(new CenterScope(centerY), 1, 100).rows())
				.extracting(InquiryRow::inquiryId).doesNotContain(ia1, ia2).containsExactly(ib1);
		assertThat(repository.findById(new FarmerScope(farmerB), ia1)).isEmpty();
		assertThat(repository.findPage(new FarmerScope(farmerA), 1, 100).rows())
				.extracting(InquiryRow::inquiryId).containsExactlyInAnyOrder(ia1, ia2);
		assertThatThrownBy(() -> repository.findById(new AggregateScope(), ia1))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> repository.findPage(new AggregateScope(), 1, 10))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> repository.countByCollectionCenter(new CenterScope(centerX)))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> repository.countByCollectionCenter(new FarmerScope(farmerA)))
				.isInstanceOf(AccessDeniedException.class);
		assertThat(repository.countByCollectionCenter(new AggregateScope())).containsExactlyInAnyOrder(
				new CenterInquiryCount(centerX, 2), new CenterInquiryCount(centerY, 1));
	}

	// ---- AUTH.4 / TC-BB-AUTH-04: Aggregator Management is read-only and aggregate-only --------------------

	// Given an Aggregator Management token
	// When it asks for counts, individual Inquiries, and a Collection-Center write
	// Then counts per center (X 2, Y 1) with no inquiry ids, the exact 403 on individual reads and on the write,
	//      and no handler body runs for the rejected calls
	@Test
	void reqFuncAuth4_tcBbAuth04_givenAggregatorToken_whenCountsReadsAndWrite_thenAggregateOnlyAnd403Otherwise()
			throws Exception {
		String agg = aggregatorToken();

		String counts = call(get(PROBE + "/inquiry-counts"), agg, 200);
		assertThat((List<Integer>) JsonPath.read(counts, "$.data[?(@.collectionCenterId=='" + centerX + "')].count"))
				.containsExactly(2);
		assertThat((List<Integer>) JsonPath.read(counts, "$.data[?(@.collectionCenterId=='" + centerY + "')].count"))
				.containsExactly(1);
		assertThat(counts).doesNotContain(ia1, ia2, ib1, farmerA, farmerB, "Private test inquiry text");
		counter.reset();

		assertThat(call(get(PROBE + "/inquiries/" + ia1), agg, 403)).isEqualTo(FORBIDDEN);
		assertThat(call(get(PROBE + "/inquiries"), agg, 403)).isEqualTo(FORBIDDEN);
		assertThat(call(post(PROBE + "/center-write"), agg, 403)).isEqualTo(FORBIDDEN);
		assertThat(counter.hits()).isZero();
	}

	// Given Farmer, Staff and Admin tokens
	// When they call the Collection-Center write route and the aggregate route
	// Then the Farmer is 403 on the write; Staff and Admin are 200 on the write; Admin and Farmer are 403 on counts
	@Test
	void reqFuncAuth6_givenOtherRoles_whenWriteAndAggregateRoutes_thenRoleChecksHold() throws Exception {
		String farmer = farmerToken(mobileA);
		String admin = staffToken(adminX);
		String staff = staffToken(staffX);
		assertThat(call(post(PROBE + "/center-write"), farmer, 403)).isEqualTo(FORBIDDEN);
		counter.reset();
		call(post(PROBE + "/center-write"), staff, 200);
		call(post(PROBE + "/center-write"), admin, 200);
		assertThat(call(get(PROBE + "/inquiry-counts"), admin, 403)).isEqualTo(FORBIDDEN);
		assertThat(call(get(PROBE + "/inquiry-counts"), farmer, 403)).isEqualTo(FORBIDDEN);
		assertThat(counter.hits()).isEqualTo(2);
	}

	// ---- AUTH.5 on these routes ---------------------------------------------------------------------------

	// Given no token and an expired token
	// When the data routes are called
	// Then the exact 401 body, and no handler body runs
	@Test
	void reqFuncAuth5_givenNoTokenOrExpiredToken_whenDataRoutesCalled_then401ExactAndNoHandlerRun()
			throws Exception {
		JwtTokenProvider old = new JwtTokenProvider(jwtProperties,
				Clock.fixed(Instant.now().minus(Duration.ofHours(3)), ZoneOffset.UTC));
		String expired = old.issue(new AuthenticatedPrincipal("s1", Role.COLLECTION_CENTER_ADMIN, centerX, null));
		for (String path : List.of(PROBE + "/inquiries", PROBE + "/inquiries/" + ia1, PROBE + "/inquiry-counts")) {
			assertThat(call(get(path), null, 401)).isEqualTo(UNAUTHORIZED);
			assertThat(call(get(path), expired, 401)).isEqualTo(UNAUTHORIZED);
		}
		assertThat(call(post(PROBE + "/center-write"), expired, 401)).isEqualTo(UNAUTHORIZED);
		assertThat(counter.hits()).isZero();
	}

	// ---- AUTH.6: method security is active on the new service ---------------------------------------------

	// Given a service called directly under a test security context with the wrong role
	// When each method is invoked
	// Then AccessDeniedException (the proxy and @Requires... annotations are active), and the right role passes
	@Test
	void reqFuncAuth6_givenDirectServiceCallWithWrongRole_whenInvoked_thenAccessDenied() {
		runAs(new AuthenticatedPrincipal("o1", Role.AGGREGATOR_MANAGEMENT, null, null));
		assertThatThrownBy(() -> service.get(new AggregateScope(), ia1)).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.list(new AggregateScope(), 1, 10)).isInstanceOf(AccessDeniedException.class);
		assertThat(service.aggregateCounts(new AggregateScope())).hasSize(2);

		runAs(new AuthenticatedPrincipal(farmerA, Role.FARMER, null, farmerA));
		assertThatThrownBy(() -> service.aggregateCounts(new AggregateScope()))
				.isInstanceOf(AccessDeniedException.class);
		assertThat(service.get(new FarmerScope(farmerA), ia1).inquiryId()).isEqualTo(ia1);
	}

	private static void runAs(AuthenticatedPrincipal principal) {
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthentication(principal));
	}

	// ---- logs ---------------------------------------------------------------------------------------------

	// Given logins and data reads, including rejected ones
	// When the captured log is inspected
	// Then no password, username, mobile number, token or inquiry text appears
	@Test
	void reqNfSec33_givenReadsAndRejections_whenInspectingLog_thenNothingSensitive(CapturedOutput output)
			throws Exception {
		String x = staffToken(adminX);
		String agg = aggregatorToken();
		call(get(PROBE + "/inquiries"), x, 200);
		call(get(PROBE + "/inquiries/" + ib1), x, 404);
		call(get(PROBE + "/inquiries"), agg, 403);
		assertThat(output.getAll()).doesNotContain(PASSWORD, adminX, aggregator, mobileA, x, agg,
				"Private test inquiry text", "Bearer");
	}
}
