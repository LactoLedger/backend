package lk.lactoledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.JwtProperties;
import lk.lactoledger.auth.JwtTokenProvider;
import lk.lactoledger.auth.Role;
import lk.lactoledger.db.AbstractTextitStubIntegrationTest;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.disbursement.DisbursementTestSupport;
import lk.lactoledger.notification.SmsTestSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Unhappy paths on a real stack: exact error bodies, no partial writes, no SMS where none is due. */
class UnhappyPathIntegrationTest extends AbstractTextitStubIntegrationTest {

	private static final String BOUNDARY = "----lactoledger-test-boundary-7d3f";

	@Autowired
	private JwtProperties jwtProperties;

	private DisbursementTestSupport support;

	@AfterEach
	void cleanUpSupport() {
		if (support != null) {
			support.cleanUp();
		}
	}

	private static String error(String text) {
		return "{\"success\":false,\"data\":null,\"error\":\"" + text + "\",\"meta\":null}";
	}

	private int count(String sql, Object... args) {
		return jdbc.queryForObject(sql, Integer.class, args);
	}

	private BigDecimal balance(String farmerId) {
		return jdbc.queryForObject("SELECT ledger_balance FROM farmer WHERE farmer_id = ?", BigDecimal.class,
				farmerId);
	}

	@Test
	void invariant4_disbursementAboveLedgerBalanceIsRefusedAndNothingChanges() throws Exception {
		// Given a Farmer whose Ledger balance is 500.00
		support = new DisbursementTestSupport(jdbc);
		String center = support.center();
		String admin = support.admin(center, encoder.encode(PASSWORD));
		String farmer = support.farmerBackedByLedger(center, "500.00", false);
		String token = login(support.username(admin));

		// When the Admin disburses 600
		Reply reply = send("POST", "/api/v1/disbursements", "{\"farmerId\":\"" + farmer
				+ "\",\"method\":\"CASH\",\"amount\":600,\"date\":\"2026-10-24\",\"frequencyContext\":\"MONTHLY\"}",
				token, null);

		// Then 409 with the exact body, and the balance, entries and Disbursements are untouched
		assertThat(reply.status()).isEqualTo(409);
		assertThat(reply.body()).isEqualTo(error("Disbursement amount exceeds available Ledger balance"));
		assertThat(support.balance(farmer)).isEqualByComparingTo("500.00");
		assertThat(support.entryCount(farmer)).isEqualTo(1);
		assertThat(support.disbursementCount(farmer)).isZero();
	}

	@Test
	void reqFuncDisb3_proofUploadWithoutFilePartIsRefusedAndNothingChanges() throws Exception {
		// Given an INITIATED Disbursement
		support = new DisbursementTestSupport(jdbc);
		String center = support.center();
		String admin = support.admin(center, encoder.encode(PASSWORD));
		String farmer = support.farmerBackedByLedger(center, "500.00", false);
		String disbursement = support.initiated(farmer, admin, "100.00", "CASH");
		String token = login(support.username(admin));

		// When a multipart PUT carries only a part named "other"
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"other\"\r\n\r\nx\r\n--" + BOUNDARY
				+ "--\r\n").getBytes(StandardCharsets.UTF_8));
		Reply reply = sendRaw("PUT", "/api/v1/disbursements/" + disbursement + "/proof-of-payment",
				"multipart/form-data; boundary=" + BOUNDARY, out.toByteArray(), token);

		// Then 400 with the exact body; status, balance and entries are unchanged
		assertThat(reply.status()).isEqualTo(400);
		assertThat(reply.body()).isEqualTo(error("A valid Proof of Payment file (PDF or image) is required"));
		assertThat(support.status(disbursement)).isEqualTo("INITIATED");
		assertThat(support.balance(farmer)).isEqualByComparingTo("500.00");
		assertThat(support.entryCount(farmer)).isEqualTo(1);
	}

	@Test
	void reqFuncAuth5_expiredTokenIsRejectedBeforeAnyWrite() throws Exception {
		// Given a Farmer and a token issued three hours ago
		String[] admin = newCenterWithAdmin();
		String center = admin[0];
		String[] farmer = registerConsentedFarmer(login(admin[1]));
		String expired = new JwtTokenProvider(jwtProperties,
				Clock.fixed(Instant.now().minus(Duration.ofHours(3)), ZoneOffset.UTC))
				.issue(new AuthenticatedPrincipal("s1", Role.COLLECTION_CENTER_ADMIN, center, null));

		// When a valid Intake is sent with it
		Reply reply = intake(expired, farmer[0], center, UUID.randomUUID().toString(), "10");

		// Then 401 with the exact body; nothing is stored and no SMS is sent
		assertThat(reply.status()).isEqualTo(401);
		assertThat(reply.body()).isEqualTo(error("Invalid or expired authentication token"));
		assertThat(count("SELECT COUNT(*) FROM milk_intake_record WHERE farmer_id = ?", farmer[0])).isZero();
		assertThat(count("SELECT COUNT(*) FROM intake_idempotency_key WHERE intake_id IN "
				+ "(SELECT intake_id FROM milk_intake_record WHERE collection_center_id = ?)", center)).isZero();
		assertThat(count("SELECT COUNT(*) FROM ledger_entry WHERE farmer_id = ?", farmer[0])).isZero();
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(stubRequests()).isEmpty();
	}

	@Test
	void reqFuncAuth3_adminOfAnotherCenterCannotSeeOrReplyToAnInquiry() throws Exception {
		// Given an Inquiry of a Farmer in center X and an Admin of center Y
		String[] adminX = newCenterWithAdmin();
		String[] adminY = newCenterWithAdmin();
		DbFixtures db = new DbFixtures(jdbc);
		String farmer = db.farmer(adminX[0]);
		String inquiry = db.inquiry(farmer, adminX[0]);
		Map<String, Object> before = jdbc.queryForMap("SELECT * FROM inquiry WHERE inquiry_id = ?", inquiry);
		String token = login(adminY[1]);

		// When Admin Y lists, reads and replies
		Reply list = send("GET", "/api/v1/inquiries", null, token, null);
		Reply read = send("GET", "/api/v1/inquiries/" + inquiry, null, token, null);
		Reply unknown = send("GET", "/api/v1/inquiries/" + UUID.randomUUID(), null, token, null);
		Reply reply = send("PUT", "/api/v1/inquiries/" + inquiry + "/reply", "{\"replyText\":\"x\"}", token, null);

		// Then the list omits it, the read is a 404 identical to an unknown id, the reply is 404, and the row is unchanged
		assertThat(list.status()).isEqualTo(200);
		assertThat(list.body()).doesNotContain(inquiry);
		assertThat(read.status()).isEqualTo(404);
		assertThat(read.body()).isEqualTo(unknown.body());
		assertThat(reply.status()).isEqualTo(404);
		assertThat(jdbc.queryForMap("SELECT * FROM inquiry WHERE inquiry_id = ?", inquiry)).isEqualTo(before);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(stubRequests()).isEmpty();
	}

	@Test
	void reqFuncSms7_gatewayErrorNeverAffectsTheIntakeOrItsReplay() throws Exception {
		// Given a gateway that answers 500
		setMode(Mode.ERROR);
		String[] admin = newCenterWithAdmin();
		String token = login(admin[1]);
		String[] farmer = registerConsentedFarmer(token);
		String key = UUID.randomUUID().toString();

		// When an Intake is recorded and then replayed with the same key
		Reply first = intake(token, farmer[0], admin[0], key, "10");
		SmsTestSupport.awaitReceipts(jdbc, farmer[0], 1);
		Reply replay = intake(token, farmer[0], admin[0], key, "10");

		// Then the Intake stands (201, balance), the replay is 200, and the gateway was called once
		assertThat(first.status()).isEqualTo(201);
		assertThat(count("SELECT COUNT(*) FROM milk_intake_record WHERE farmer_id = ?", farmer[0])).isEqualTo(1);
		assertThat(balance(farmer[0])).isEqualByComparingTo("1020.60");
		assertThat(stubRequests()).hasSize(1);
		assertThat(replay.status()).isEqualTo(200);
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(stubRequests()).hasSize(1);
	}

	@Test
	void reqFuncSms7_stalledGatewayDoesNotBlockTheIntakeResponse() throws Exception {
		// Given a gateway that stalls past the client deadline
		setMode(Mode.STALL);
		String[] admin = newCenterWithAdmin();
		String token = login(admin[1]);
		String[] farmer = registerConsentedFarmer(token);

		// When an Intake is recorded
		Reply reply = intake(token, farmer[0], admin[0], UUID.randomUUID().toString(), "10");

		// Then the response is 201 while no receipt exists yet (async); the receipt follows after the client deadline
		assertThat(reply.status()).isEqualTo(201);
		assertThat(SmsTestSupport.receiptCount(jdbc, farmer[0])).isZero();
		SmsTestSupport.awaitReceipts(jdbc, farmer[0], 1);
		assertThat(balance(farmer[0])).isEqualByComparingTo("1020.60");
		assertThat(stubRequests()).hasSize(1);
	}

	@Test
	void reqNfRely52_sameKeyReplaysAndDifferentBodyConflicts() throws Exception {
		// Given an Intake recorded with a key
		String[] admin = newCenterWithAdmin();
		String token = login(admin[1]);
		String[] farmer = registerConsentedFarmer(token);
		String key = UUID.randomUUID().toString();
		Reply first = intake(token, farmer[0], admin[0], key, "10");

		// When the same request is replayed, then the same key is used with another volume
		Reply replay = intake(token, farmer[0], admin[0], key, "10");
		SmsTestSupport.awaitReceipts(jdbc, farmer[0], 1);
		Reply conflict = intake(token, farmer[0], admin[0], key, "11");

		// Then 201 then 200 with an identical body, 409 for the conflict, and exactly one of everything
		assertThat(first.status()).isEqualTo(201);
		assertThat(replay.status()).isEqualTo(200);
		assertThat(replay.body()).isEqualTo(first.body());
		assertThat(conflict.status()).isEqualTo(409);
		assertThat(conflict.body()).isEqualTo(error("Idempotency-Key was already used with a different request"));
		SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		assertThat(count("SELECT COUNT(*) FROM milk_intake_record WHERE farmer_id = ?", farmer[0])).isEqualTo(1);
		assertThat(count("SELECT COUNT(*) FROM ledger_entry WHERE farmer_id = ?", farmer[0])).isEqualTo(1);
		assertThat(count("SELECT COUNT(*) FROM intake_idempotency_key WHERE intake_id IN "
				+ "(SELECT intake_id FROM milk_intake_record WHERE farmer_id = ?)", farmer[0])).isEqualTo(1);
		assertThat(SmsTestSupport.receiptCount(jdbc, farmer[0])).isEqualTo(1);
		assertThat(stubRequests()).hasSize(1);
		assertThat(balance(farmer[0])).isEqualByComparingTo("1020.60");
	}
}
