package lk.lactoledger.inquiry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Inquiry routes on a real MySQL 8.4: TC-BB-PORTAL-06 to -09, TC-WB-PORTAL-02 (Invariant 6). Tokens come from the REAL
 * login endpoints. @Transactional: every test rolls back, so the AFTER_COMMIT SMS listener never fires here (the SMS
 * wiring is in InquiryReplySmsIntegrationTest); the published events are recorded instead. All values are fake.
 * Seed: Centers X and Y; Admin and Staff at each; Farmers fx1, fx2 (X, SMARTPHONE), fxf (X, FEATURE_PHONE) and fy1
 * (Y, SMARTPHONE); X holds three Inquiries (two of fx1, one of fx2), Y holds two (fy1). A Farmer who is not
 * SMARTPHONE cannot obtain a token: see LoginEndpointsIntegrationTest (REQ-FUNC-AUTH.2, TC-BB-AUTH-02).
 */
@AutoConfigureMockMvc
@Transactional
@RecordApplicationEvents
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class InquiryApiIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Correct-Horse-9";
	private static final String INQUIRIES = "/api/v1/inquiries";
	private static final String PORTAL = "/api/v1/portal/inquiries";
	private static final String JSON = "application/json";
	private static final String NOT_FOUND = "{\"success\":false,\"data\":null,\"error\":\"Resource not found\",\"meta\":null}";
	private static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	private static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";
	private static final String NOT_AUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Not authorized to access this resource\",\"meta\":null}";
	private static final String INVALID = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\",\"meta\":null}";
	private static final String TEXT_REQUIRED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Inquiry text is required\",\"meta\":null}";
	private static final String REPLY_REQUIRED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Reply text is required\",\"meta\":null}";
	private static final String ALREADY_REPLIED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Inquiry already replied\",\"meta\":null}";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private ApplicationEvents events;

	private String centerX;
	private String centerY;
	private String adminX;
	private String staffX;
	private String adminY;
	private String staffY;
	private String aggregator;
	private String farmerX1;
	private String farmerX2;
	private String farmerFeature;
	private String farmerY1;
	private String mobileX1;
	private String mobileX2;
	private String mobileFeature;
	private String mobileY1;
	private List<String> inquiriesX;
	private List<String> inquiriesY;

	@BeforeEach
	void seed() {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		String hash = encoder.encode(PASSWORD);
		centerX = db.center();
		centerY = db.center();
		adminX = unique("ax-");
		staffX = unique("sx-");
		adminY = unique("ay-");
		staffY = unique("sy-");
		aggregator = unique("agg-");
		db.staffWithLogin(centerX, adminX, "ADMIN", hash);
		db.staffWithLogin(centerX, staffX, "STAFF", hash);
		db.staffWithLogin(centerY, adminY, "ADMIN", hash);
		db.staffWithLogin(centerY, staffY, "STAFF", hash);
		db.aggregatorOfficialWithHash(aggregator, hash);
		mobileX1 = mobile();
		mobileX2 = mobile();
		mobileFeature = mobile();
		mobileY1 = mobile();
		farmerX1 = db.farmerWithPortal(centerX, mobileX1, "SMARTPHONE", hash);
		farmerX2 = db.farmerWithPortal(centerX, mobileX2, "SMARTPHONE", hash);
		farmerFeature = db.farmerWithPortal(centerX, mobileFeature, "FEATURE_PHONE", null);
		farmerY1 = db.farmerWithPortal(centerY, mobileY1, "SMARTPHONE", hash);
		LocalDateTime t0 = LocalDateTime.of(2026, 10, 1, 8, 0);
		inquiriesX = List.of(insert(farmerX1, centerX, "X-text-one", t0), insert(farmerX1, centerX, "X-text-two", t0.plusHours(1)),
				insert(farmerX2, centerX, "X-text-three", t0.plusHours(2)));
		inquiriesY = List.of(insert(farmerY1, centerY, "Y-text-one", t0.plusMinutes(30)),
				insert(farmerY1, centerY, "Y-text-two", t0.plusHours(3)));
	}

	// ---- helpers ------------------------------------------------------------------------------------------

	private String insert(String farmer, String center, String text, LocalDateTime at) {
		String id = DbFixtures.id();
		jdbcTemplate.update("INSERT INTO inquiry (inquiry_id, farmer_id, collection_center_id, inquiry_text, "
				+ "submission_timestamp, status) VALUES (?, ?, ?, ?, ?, 'OPEN')", id, farmer, center, text, at);
		return id;
	}

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private static String mobile() {
		return "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
	}

	private String token(String path, String key, String identity) throws Exception {
		String json = "{\"" + key + "\":\"" + identity + "\",\"password\":\"" + PASSWORD + "\"}";
		String body = mockMvc.perform(post(path).contentType(JSON).content(json)).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	private String farmerToken(String mobileNumber) throws Exception {
		return token("/api/v1/auth/portal/login", "mobileNumber", mobileNumber);
	}

	private String staffToken(String username) throws Exception {
		return token("/api/v1/auth/staff/login", "username", username);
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

	private String submit(String token, String json, int expected) throws Exception {
		return call(post(INQUIRIES).contentType(JSON).content(json), token, expected);
	}

	private String reply(String token, String inquiryId, String json, int expected) throws Exception {
		return call(put(INQUIRIES + "/" + inquiryId + "/reply").contentType(JSON).content(json), token, expected);
	}

	private static String textJson(String text) {
		return "{\"inquiryText\":\"" + text + "\"}";
	}

	private static String replyJson(String text) {
		return "{\"replyText\":\"" + text + "\"}";
	}

	private List<String> ids(String body) {
		return JsonPath.read(body, "$.data[*].inquiryId");
	}

	private int inquiryCount() {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM inquiry", Integer.class);
	}

	private Map<String, Object> row(String inquiryId) {
		return jdbcTemplate.queryForMap("SELECT * FROM inquiry WHERE inquiry_id = ?", inquiryId);
	}

	private long replyEvents() {
		return events.stream(InquiryReplySubmittedEvent.class).count();
	}

	// ---- PORTAL.6 / TC-BB-PORTAL-06 -----------------------------------------------------------------------

	// Given Farmer fx1 registered to Center X
	// When fx1 submits an Inquiry (with padding spaces)
	// Then 201; the body has status OPEN, collectionCenterId X, the trimmed text and no reply; the stored row has
	//      collection_center_id X
	@Test
	void reqFuncPortal6_tcBbPortal06_givenFarmerAtX_whenSubmit_then201WithCenterXInheritedAndOpen() throws Exception {
		String body = submit(farmerToken(mobileX1), textJson("  Where is my payment?  "), 201);

		String id = JsonPath.read(body, "$.data.inquiryId");
		assertThat((String) JsonPath.read(body, "$.data.collectionCenterId")).isEqualTo(centerX);
		assertThat((String) JsonPath.read(body, "$.data.farmerId")).isEqualTo(farmerX1);
		assertThat((String) JsonPath.read(body, "$.data.status")).isEqualTo("OPEN");
		assertThat((String) JsonPath.read(body, "$.data.inquiryText")).isEqualTo("Where is my payment?");
		assertThat((Object) JsonPath.read(body, "$.data.replyText")).isNull();
		assertThat((Object) JsonPath.read(body, "$.data.replyTimestamp")).isNull();
		assertThat(row(id).get("collection_center_id")).isEqualTo(centerX);
		assertThat(row(id).get("farmer_id")).isEqualTo(farmerX1);
		assertThat(row(id).get("status")).isEqualTo("OPEN");
		assertThat(row(id).get("inquiry_text")).isEqualTo("Where is my payment?");
		assertThat(replyEvents()).isZero();
	}

	// Given a Farmer at Y
	// When fy1 submits
	// Then the Inquiry is Center Y's, not X's
	@Test
	void reqFuncPortal6_givenFarmerAtY_whenSubmit_thenCenterY() throws Exception {
		String body = submit(farmerToken(mobileY1), textJson("hello"), 201);

		assertThat((String) JsonPath.read(body, "$.data.collectionCenterId")).isEqualTo(centerY);
	}

	// Given a body that carries collectionCenterId, farmerId or any other property
	// When the Farmer submits
	// Then 400 Invalid request and NOTHING is inserted (extra properties are not ignored)
	@Test
	void reqFuncPortal6_tcWbPortal02_givenExtraBodyProperties_whenSubmit_then400AndNothingInserted() throws Exception {
		String f = farmerToken(mobileX1);
		int before = inquiryCount();

		for (String json : List.of(
				"{\"inquiryText\":\"hi\",\"collectionCenterId\":\"" + centerY + "\"}",
				"{\"inquiryText\":\"hi\",\"collectionCenterId\":\"" + centerX + "\"}",
				"{\"inquiryText\":\"hi\",\"farmerId\":\"" + farmerX2 + "\"}",
				"{\"inquiryText\":\"hi\",\"status\":\"REPLIED\"}",
				"{\"inquiryText\":\"hi\",\"replyText\":\"x\"}", "{\"inquiryText\":\"hi\",\"other\":null}",
				"{\"collectionCenterId\":\"" + centerY + "\"}")) {
			assertThat(submit(f, json, 400)).as(json).isEqualTo(INVALID);
		}
		assertThat(inquiryCount()).isEqualTo(before);
	}

	// Given a collectionCenterId query parameter on the POST
	// When the Farmer submits
	// Then it changes nothing: the Inquiry is Center X's
	@Test
	void reqFuncPortal6_givenCenterQueryParameter_whenSubmit_thenIgnoredAndCenterXInherited() throws Exception {
		String body = call(post(INQUIRIES + "?collectionCenterId=" + centerY + "&farmerId=" + farmerX2)
				.contentType(JSON).content(textJson("hi")), farmerToken(mobileX1), 201);

		assertThat((String) JsonPath.read(body, "$.data.collectionCenterId")).isEqualTo(centerX);
		assertThat((String) JsonPath.read(body, "$.data.farmerId")).isEqualTo(farmerX1);
	}

	// Given missing, null, empty, blank and whitespace-only text, and an unreadable body
	// When the Farmer submits
	// Then 400 with "Inquiry text is required" (or the generic text for an unreadable body); nothing is inserted
	@Test
	void reqFuncPortal6_givenBlankOrMissingText_whenSubmit_then400WithFixedMessage() throws Exception {
		String f = farmerToken(mobileX1);
		int before = inquiryCount();

		for (String json : List.of("{}", "{\"inquiryText\":null}", "{\"inquiryText\":\"\"}", "{\"inquiryText\":\"   \"}",
				"{\"inquiryText\":\"\\t\\n \"}")) {
			assertThat(submit(f, json, 400)).as(json).isEqualTo(TEXT_REQUIRED);
		}
		assertThat(submit(f, "not json", 400)).isEqualTo(INVALID);
		assertThat(submit(f, "{\"inquiryText\":[\"a\"]}", 400)).isEqualTo(INVALID);
		assertThat(inquiryCount()).isEqualTo(before);
	}

	// Given texts of 1000 and 1001 characters (and 1000 after trimming 1002 with spaces)
	// When the Farmer submits
	// Then 1000 is accepted and 1001 is the generic 400
	@Test
	void reqFuncPortal6_givenTextLengths_whenSubmit_thenLimit1000() throws Exception {
		String f = farmerToken(mobileX1);

		submit(f, textJson("a".repeat(1000)), 201);
		submit(f, textJson(" " + "a".repeat(1000) + " "), 201);
		assertThat(submit(f, textJson("a".repeat(1001)), 400)).isEqualTo(INVALID);
		submit(f, textJson("a"), 201);
	}

	// Given Staff, Admin and Aggregator tokens, and no token
	// When each submits
	// Then 403 Insufficient privileges / 401, and nothing is inserted
	@Test
	void reqFuncPortal6_reqFuncAuth6_givenNonFarmerOrNoToken_whenSubmit_then403Or401() throws Exception {
		int before = inquiryCount();

		for (String token : List.of(staffToken(staffX), staffToken(adminX), aggregatorToken())) {
			assertThat(submit(token, textJson("hi"), 403)).isEqualTo(FORBIDDEN);
		}
		assertThat(submit(null, textJson("hi"), 401)).isEqualTo(UNAUTHORIZED);
		assertThat(inquiryCount()).isEqualTo(before);
	}

	// ---- PORTAL.7 / TC-BB-PORTAL-07 / TC-WB-PORTAL-02 (Invariant 6) --------------------------------------

	// Given Centers X and Y with Admins and Staff and several Inquiries each
	// When X's Admin and Staff list the inbox, and Y's likewise
	// Then each sees exactly their own center's rows, newest first, with the right meta total, and none of the other
	//      center's text appears in the response
	@Test
	void reqFuncPortal7_tcBbPortal07_givenTwoCenters_whenInbox_thenEachSeesOnlyItsOwn() throws Exception {
		for (String token : List.of(staffToken(adminX), staffToken(staffX))) {
			String body = call(get(INQUIRIES), token, 200);
			assertThat(ids(body)).containsExactly(inquiriesX.get(2), inquiriesX.get(1), inquiriesX.get(0));
			assertThat((Integer) JsonPath.read(body, "$.meta.total")).isEqualTo(3);
			assertThat(body).doesNotContain("Y-text", farmerY1, centerY);
		}
		for (String token : List.of(staffToken(adminY), staffToken(staffY))) {
			String body = call(get(INQUIRIES), token, 200);
			assertThat(ids(body)).containsExactly(inquiriesY.get(1), inquiriesY.get(0));
			assertThat((Integer) JsonPath.read(body, "$.meta.total")).isEqualTo(2);
			assertThat(body).doesNotContain("X-text", farmerX1, centerX);
		}
	}

	// Given an Inquiry of Center Y and a random missing id
	// When X's Admin and Staff GET each
	// Then both are the identical 404 body, and the reverse holds for Y
	@Test
	void reqFuncPortal7_tcWbPortal02_givenOtherCentersInquiry_whenGetOne_then404IdenticalToMissing() throws Exception {
		for (String token : List.of(staffToken(adminX), staffToken(staffX))) {
			String foreign = call(get(INQUIRIES + "/" + inquiriesY.get(0)), token, 404);
			String missing = call(get(INQUIRIES + "/" + UUID.randomUUID()), token, 404);
			assertThat(foreign).isEqualTo(missing).isEqualTo(NOT_FOUND);
			assertThat(call(get(INQUIRIES + "/" + inquiriesX.get(0)), token, 200)).contains("X-text-one");
		}
		for (String token : List.of(staffToken(adminY), staffToken(staffY))) {
			assertThat(call(get(INQUIRIES + "/" + inquiriesX.get(0)), token, 404))
					.isEqualTo(call(get(INQUIRIES + "/" + UUID.randomUUID()), token, 404)).isEqualTo(NOT_FOUND);
		}
	}

	// Given manipulated query parameters
	// When X's and Y's Admin and Staff list the inbox with collectionCenterId, farmerId and status
	// Then the response is identical to the one without parameters
	@Test
	void reqFuncPortal7_tcWbPortal02_givenManipulatedParameters_whenInbox_thenResultUnchanged() throws Exception {
		String x = staffToken(adminX);
		String y = staffToken(staffY);
		String baselineX = call(get(INQUIRIES), x, 200);
		String baselineY = call(get(INQUIRIES), y, 200);

		for (String query : List.of("?collectionCenterId=" + centerY, "?collectionCenterId=" + centerX,
				"?farmerId=" + farmerY1, "?farmerId=" + farmerX2, "?status=OPEN", "?status=REPLIED",
				"?collectionCenterId=" + centerY + "&farmerId=" + farmerY1 + "&status=OPEN")) {
			assertThat(call(get(INQUIRIES + query), x, 200)).as(query).isEqualTo(baselineX);
			assertThat(call(get(INQUIRIES + query), y, 200)).as(query).isEqualTo(baselineY);
		}
		assertThat(call(get(INQUIRIES + "/" + inquiriesY.get(0) + "?collectionCenterId=" + centerY), x, 404))
				.isEqualTo(NOT_FOUND);
	}

	// Given the inbox with paging
	// When page 2 limit 2, and out-of-range values are requested
	// Then the right slice and meta, and the generic 400
	@Test
	void reqFuncPortal7_givenPaging_whenInbox_thenSliceMetaAnd400() throws Exception {
		String x = staffToken(adminX);

		String page2 = call(get(INQUIRIES + "?page=2&limit=2"), x, 200);
		assertThat(ids(page2)).containsExactly(inquiriesX.get(0));
		assertThat((Integer) JsonPath.read(page2, "$.meta.totalPages")).isEqualTo(2);
		for (String query : List.of("?page=0", "?limit=0", "?limit=101", "?limit=abc")) {
			assertThat(call(get(INQUIRIES + query), x, 400)).as(query).isEqualTo(INVALID);
		}
	}

	// Given Farmer and Aggregator tokens, and no token
	// When they call the center routes (list, one, reply)
	// Then 403 Insufficient privileges / 401, never data
	@Test
	void reqFuncPortal7_reqFuncAuth4_givenFarmerAggregatorOrNoToken_whenCenterRoutes_then403Or401() throws Exception {
		for (String token : List.of(farmerToken(mobileX1), aggregatorToken())) {
			assertThat(call(get(INQUIRIES), token, 403)).isEqualTo(FORBIDDEN);
			assertThat(call(get(INQUIRIES + "/" + inquiriesX.get(0)), token, 403)).isEqualTo(FORBIDDEN);
			assertThat(reply(token, inquiriesX.get(0), replyJson("hi"), 403)).isEqualTo(FORBIDDEN);
		}
		assertThat(call(get(INQUIRIES), null, 401)).isEqualTo(UNAUTHORIZED);
		assertThat(call(get(INQUIRIES + "/" + inquiriesX.get(0)), null, 401)).isEqualTo(UNAUTHORIZED);
		assertThat(reply(null, inquiriesX.get(0), replyJson("hi"), 401)).isEqualTo(UNAUTHORIZED);
	}

	// ---- PORTAL.8 / TC-BB-PORTAL-08 -----------------------------------------------------------------------

	// Given an OPEN Inquiry of Center X
	// When X's Admin replies
	// Then 200 with replyText, replyTimestamp and status REPLIED; the stored row has the same; exactly one event
	@Test
	void reqFuncPortal8_tcBbPortal08_givenAdminAtX_whenReply_then200PersistedAndOneEvent() throws Exception {
		String id = inquiriesX.get(0);

		String body = reply(staffToken(adminX), id, replyJson("  Payment goes out on Friday  "), 200);

		assertThat((String) JsonPath.read(body, "$.data.status")).isEqualTo("REPLIED");
		assertThat((String) JsonPath.read(body, "$.data.replyText")).isEqualTo("Payment goes out on Friday");
		assertThat((Object) JsonPath.read(body, "$.data.replyTimestamp")).isNotNull();
		assertThat((String) JsonPath.read(body, "$.data.inquiryText")).isEqualTo("X-text-one");
		Map<String, Object> stored = row(id);
		assertThat(stored.get("status")).isEqualTo("REPLIED");
		assertThat(stored.get("reply_text")).isEqualTo("Payment goes out on Friday");
		assertThat(stored.get("reply_timestamp")).isNotNull();
		assertThat(events.stream(InquiryReplySubmittedEvent.class).toList()).singleElement().satisfies(e -> {
			assertThat(e.inquiryId()).isEqualTo(id);
			assertThat(e.farmerId()).isEqualTo(farmerX1);
			assertThat(e.mobileNumber()).isEqualTo(mobileX1);
			assertThat(e.replyText()).isEqualTo("Payment goes out on Friday");
		});
	}

	// Given a FEATURE_PHONE Farmer's Inquiry
	// When the Admin replies
	// Then the event still carries the Farmer's mobile number (SMS goes to any phone type, REQ-FUNC-SMS.4)
	@Test
	void reqFuncSms4_givenFeaturePhoneFarmer_whenReply_thenEventCarriesMobileNumber() throws Exception {
		String id = insert(farmerFeature, centerX, "feature phone question", LocalDateTime.of(2026, 10, 2, 8, 0));

		reply(staffToken(adminX), id, replyJson("ok"), 200);

		assertThat(events.stream(InquiryReplySubmittedEvent.class).toList()).singleElement()
				.satisfies(e -> assertThat(e.mobileNumber()).isEqualTo(mobileFeature));
	}

	// Given an Inquiry of Center X
	// When Y's Admin replies
	// Then 404 identical to a missing id; the row is unchanged (no reply, OPEN); no event
	@Test
	void reqFuncPortal8_tcWbPortal02_givenAdminAtY_whenReplyToXInquiry_then404RowUnchangedNoEvent() throws Exception {
		String id = inquiriesX.get(0);
		Map<String, Object> before = row(id);

		String foreign = reply(staffToken(adminY), id, replyJson("sneaky"), 404);
		String missing = reply(staffToken(adminY), UUID.randomUUID().toString(), replyJson("sneaky"), 404);

		assertThat(foreign).isEqualTo(missing).isEqualTo(NOT_FOUND);
		assertThat(row(id)).isEqualTo(before);
		assertThat(row(id).get("reply_text")).isNull();
		assertThat(row(id).get("status")).isEqualTo("OPEN");
		assertThat(replyEvents()).isZero();
	}

	// Given X's Staff
	// When Staff replies
	// Then 403 Insufficient privileges, the row is unchanged and no event is published
	@Test
	void reqFuncPortal8_reqFuncAuth6_givenStaffAtX_whenReply_then403RowUnchangedNoEvent() throws Exception {
		String id = inquiriesX.get(0);

		assertThat(reply(staffToken(staffX), id, replyJson("hi"), 403)).isEqualTo(FORBIDDEN);

		assertThat(row(id).get("reply_text")).isNull();
		assertThat(row(id).get("status")).isEqualTo("OPEN");
		assertThat(replyEvents()).isZero();
	}

	// Given missing, null, blank reply text, an over-long one, an unknown id and an unreadable body
	// When X's Admin replies
	// Then 400 "Reply text is required" / generic 400 / 404, the row is unchanged and no event is published; 1000 is
	//      accepted
	@Test
	void reqFuncPortal8_givenInvalidReplyOrUnknownInquiry_whenReply_then400Or404AndNoEvent() throws Exception {
		String a = staffToken(adminX);
		String id = inquiriesX.get(0);

		for (String json : List.of("{}", "{\"replyText\":null}", "{\"replyText\":\"\"}", "{\"replyText\":\"   \"}")) {
			assertThat(reply(a, id, json, 400)).as(json).isEqualTo(REPLY_REQUIRED);
		}
		assertThat(reply(a, id, replyJson("b".repeat(1001)), 400)).isEqualTo(INVALID);
		assertThat(reply(a, id, "garbage", 400)).isEqualTo(INVALID);
		assertThat(reply(a, UUID.randomUUID().toString(), replyJson("hi"), 404)).isEqualTo(NOT_FOUND);
		assertThat(row(id).get("reply_text")).isNull();
		assertThat(replyEvents()).isZero();

		reply(a, id, replyJson("b".repeat(1000)), 200);
		assertThat(((String) row(id).get("reply_text"))).hasSize(1000);
	}

	// Given an Inquiry that already has a reply
	// When the Admin replies again
	// Then 409 "Inquiry already replied", the first reply is unchanged and no second event is published
	@Test
	void reqFuncPortal8_givenSecondReply_whenReply_then409FirstReplyKeptAndOneEventOnly() throws Exception {
		String id = inquiriesX.get(0);
		String a = staffToken(adminX);
		reply(a, id, replyJson("first reply"), 200);
		Object firstTimestamp = row(id).get("reply_timestamp");

		assertThat(reply(a, id, replyJson("second reply"), 409)).isEqualTo(ALREADY_REPLIED);
		assertThat(reply(staffToken(adminX), id, replyJson("third"), 409)).isEqualTo(ALREADY_REPLIED);

		assertThat(row(id).get("reply_text")).isEqualTo("first reply");
		assertThat(row(id).get("reply_timestamp")).isEqualTo(firstTimestamp);
		assertThat(replyEvents()).isEqualTo(1);
	}

	// ---- PORTAL.9 / TC-BB-PORTAL-09 -----------------------------------------------------------------------

	// Given fx1 with a replied and an open Inquiry, and fx2 with one
	// When fx1 lists their Inquiries
	// Then fx1 sees only their own, newest first, the replied one with reply text and timestamp, with meta; fx2 never
	//      sees them
	@Test
	void reqFuncPortal9_tcBbPortal09_givenReply_whenFarmerViews_thenOwnWithReplyAndNoOthers() throws Exception {
		reply(staffToken(adminX), inquiriesX.get(0), replyJson("We will pay Friday"), 200);

		String own = call(get(PORTAL), farmerToken(mobileX1), 200);
		assertThat(ids(own)).containsExactly(inquiriesX.get(1), inquiriesX.get(0));
		assertThat((Integer) JsonPath.read(own, "$.meta.total")).isEqualTo(2);
		assertThat((String) JsonPath.read(own, "$.data[1].inquiryText")).isEqualTo("X-text-one");
		assertThat((String) JsonPath.read(own, "$.data[1].replyText")).isEqualTo("We will pay Friday");
		assertThat((Object) JsonPath.read(own, "$.data[1].replyTimestamp")).isNotNull();
		assertThat((String) JsonPath.read(own, "$.data[1].status")).isEqualTo("REPLIED");
		assertThat((Object) JsonPath.read(own, "$.data[0].replyText")).isNull();
		assertThat(own).doesNotContain("X-text-three", "Y-text");

		String other = call(get(PORTAL), farmerToken(mobileX2), 200);
		assertThat(ids(other)).containsExactly(inquiriesX.get(2));
		assertThat(other).doesNotContain("We will pay Friday", "X-text-one");
	}

	// Given A's token
	// When A names another Farmer, or any collectionCenterId, or A's own farmerId
	// Then the PORTAL.10 403 for the first two, 200 identical to no parameter for the third
	@Test
	void reqFuncPortal10_reqFuncPortal9_givenScopeParameters_whenFarmerViews_then403ForForeignAnd200ForOwn()
			throws Exception {
		String f = farmerToken(mobileX1);

		assertThat(call(get(PORTAL + "?farmerId=" + farmerX2), f, 403)).isEqualTo(NOT_AUTHORIZED);
		assertThat(call(get(PORTAL + "?collectionCenterId=" + centerX), f, 403)).isEqualTo(NOT_AUTHORIZED);
		assertThat(call(get(PORTAL + "?farmerId=" + farmerX1), f, 200)).isEqualTo(call(get(PORTAL), f, 200));
	}

	// Given Staff, Admin, Aggregator and no token, and out-of-range paging
	// When the portal route is called
	// Then 403 Insufficient privileges / 401 / the generic 400
	@Test
	void reqFuncPortal9_givenOtherRolesNoTokenOrBadPaging_whenFarmerRoute_then403401Or400() throws Exception {
		for (String token : List.of(staffToken(staffX), staffToken(adminX), aggregatorToken())) {
			assertThat(call(get(PORTAL), token, 403)).isEqualTo(FORBIDDEN);
		}
		assertThat(call(get(PORTAL), null, 401)).isEqualTo(UNAUTHORIZED);
		String f = farmerToken(mobileX1);
		for (String query : List.of("?page=0", "?limit=0", "?limit=101", "?limit=abc")) {
			assertThat(call(get(PORTAL + query), f, 400)).as(query).isEqualTo(INVALID);
		}
		call(get(PORTAL + "?limit=100"), f, 200);
	}

	// ---- logs ---------------------------------------------------------------------------------------------

	// Given submissions, replies and the 400, 403, 404 and 409 paths with distinctive texts
	// When the captured log is inspected
	// Then no Inquiry text, reply text, mobile number, Farmer id or token appears
	@Test
	void reqNfSec33_givenInquiryRequests_whenInspectingLog_thenNothingSensitive(CapturedOutput output)
			throws Exception {
		String f = farmerToken(mobileX1);
		String a = staffToken(adminX);
		submit(f, textJson("SecretInquiryText-9f3a"), 201);
		submit(f, "{\"inquiryText\":\"SecretInquiryText-9f3a\",\"collectionCenterId\":\"" + centerY + "\"}", 400);
		submit(f, textJson(" "), 400);
		reply(a, inquiriesX.get(0), replyJson("SecretReplyText-77ab"), 200);
		reply(a, inquiriesX.get(0), replyJson("SecretReplyText-77ab"), 409);
		reply(staffToken(adminY), inquiriesX.get(1), replyJson("SecretReplyText-77ab"), 404);
		reply(staffToken(staffX), inquiriesX.get(1), replyJson("SecretReplyText-77ab"), 403);
		call(get(PORTAL + "?farmerId=" + farmerX2), f, 403);
		call(get(INQUIRIES + "/" + inquiriesY.get(0)), a, 404);

		assertThat(output.getAll()).doesNotContain(PASSWORD, "SecretInquiryText-9f3a", "SecretReplyText-77ab",
				"X-text-one", mobileX1, mobileX2, mobileY1, f, a, "Bearer", farmerX1, farmerX2);
	}

	// ---- body-size cap (ADR-0014 D23; Component 7 review finding "no size limit on Inquiry bodies") --------

	private static final int BODY_LIMIT = 8192;

	private static String paddedTo(String json, int bytes) {
		return json + " ".repeat(bytes - json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
	}

	// Given a body one byte over 8192, When a Farmer submits, Then 400 Invalid request and nothing is inserted
	@Test
	void findingBodySize_givenOversizedSubmit_whenFarmerSubmits_then400AndNothingInserted() throws Exception {
		int before = inquiryCount();
		String body = paddedTo(textJson("Valid text"), BODY_LIMIT + 1);
		assertThat(submit(farmerToken(mobileX1), body, 400)).isEqualTo(INVALID);
		assertThat(inquiryCount()).isEqualTo(before);
	}

	// Given an oversized reply, When an Admin replies, Then 400, the Inquiry is unchanged, no event, no SMS
	@Test
	void findingBodySize_givenOversizedReply_whenAdminReplies_then400InquiryUnchangedNoEvent() throws Exception {
		Map<String, Object> before = row(inquiriesX.get(0));
		String body = paddedTo(replyJson("Valid reply"), BODY_LIMIT + 1);
		assertThat(reply(staffToken(adminX), inquiriesX.get(0), body, 400)).isEqualTo(INVALID);
		assertThat(row(inquiriesX.get(0))).isEqualTo(before);
		assertThat(replyEvents()).isZero();
	}

	// Given a body of exactly 8192 bytes holding a 1000-character text, When submitted and replied, Then it works
	@Test
	void findingBodySize_givenBodyAtTheLimit_whenSubmitAndReply_thenWorksEndToEnd() throws Exception {
		String thousand = "x".repeat(1000);
		String created = submit(farmerToken(mobileX1), paddedTo(textJson(thousand), BODY_LIMIT), 201);
		String id = JsonPath.read(created, "$.data.inquiryId");
		assertThat((String) JsonPath.read(created, "$.data.inquiryText")).isEqualTo(thousand);
		reply(staffToken(adminX), id, paddedTo(replyJson(thousand), BODY_LIMIT), 200);
		assertThat(row(id).get("reply_text")).isEqualTo(thousand);
		assertThat(replyEvents()).isEqualTo(1);
	}

	// Given an oversized body and no token, Then the normal 401 (the filter does nothing for an unauthenticated caller)
	@Test
	void findingBodySize_givenOversizedBodyWithoutToken_when401() throws Exception {
		int before = inquiryCount();
		assertThat(submit(null, paddedTo(textJson("Valid text"), BODY_LIMIT + 1), 401)).isEqualTo(UNAUTHORIZED);
		assertThat(reply(null, inquiriesX.get(0), paddedTo(replyJson("r"), BODY_LIMIT + 1), 401))
				.isEqualTo(UNAUTHORIZED);
		assertThat(inquiryCount()).isEqualTo(before);
	}

	// Given an oversized reply from a Staff token, Then 400: the filter runs before the role check; Inquiry unchanged
	@Test
	void findingBodySize_givenOversizedReplyFromStaff_whenReply_then400BeforeTheRoleCheck() throws Exception {
		Map<String, Object> before = row(inquiriesX.get(0));
		String body = paddedTo(replyJson("Valid reply"), BODY_LIMIT + 1);
		assertThat(reply(staffToken(staffX), inquiriesX.get(0), body, 400)).isEqualTo(INVALID);
		assertThat(row(inquiriesX.get(0))).isEqualTo(before);
		assertThat(replyEvents()).isZero();
	}

	// Given a body with no Content-Length that grows past the limit, Then the same 400 (counted while reading)
	@Test
	void findingBodySize_givenUnknownContentLength_whenOversized_then400() throws Exception {
		String body = paddedTo(textJson("Valid text"), BODY_LIMIT + 1);
		MockHttpServletRequestBuilder chunked = post(INQUIRIES).contentType(JSON).content(body);
		chunked.with(request -> {
			((org.springframework.mock.web.MockHttpServletRequest) request).removeHeader("Content-Length");
			return request;
		});
		assertThat(call(chunked, farmerToken(mobileX1), 400)).isEqualTo(INVALID);
	}

	// Given oversized bodies on every refused path with distinctive text, Then none of it is in the log
	@Test
	void findingBodySize_givenOversizedBodies_whenInspectingLog_thenNoBodyContent(CapturedOutput output)
			throws Exception {
		String f = farmerToken(mobileX1);
		String a = staffToken(adminX);
		submit(f, paddedTo(textJson("BodyMarker-5c1e"), BODY_LIMIT + 1), 400);
		reply(a, inquiriesX.get(0), paddedTo(replyJson("BodyMarker-5c1e"), BODY_LIMIT + 1), 400);
		reply(staffToken(staffX), inquiriesX.get(0), paddedTo(replyJson("BodyMarker-5c1e"), BODY_LIMIT + 1), 400);
		submit(null, paddedTo(textJson("BodyMarker-5c1e"), BODY_LIMIT + 1), 401);

		assertThat(output.getAll()).doesNotContain("BodyMarker-5c1e", PASSWORD, mobileX1, f, a, "Bearer");
	}
}
