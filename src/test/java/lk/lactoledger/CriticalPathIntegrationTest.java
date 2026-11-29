package lk.lactoledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractTextitStubIntegrationTest;
import lk.lactoledger.notification.SmsTestSupport;

import org.junit.jupiter.api.Test;

/** Critical path (REQ-FUNC-PRICE.8): Intake to price, Ledger, idempotency key and SMS receipt on a real stack. */
class CriticalPathIntegrationTest extends AbstractTextitStubIntegrationTest {

	@Test
	void reqFuncPrice8_intakeIsPricedLedgeredKeyedAndReceiptedOverRealHttp() throws Exception {
		// Given a center with an Admin and a consented Farmer with a real mobile number
		String[] admin = newCenterWithAdmin();
		String center = admin[0];
		String token = login(admin[1]);
		String[] farmer = registerConsentedFarmer(token);
		String farmerId = farmer[0];

		// When the Admin records an Intake of 10 L, LR 30, fat 4.0
		Reply reply = intake(token, farmerId, center, UUID.randomUUID().toString(), "10");

		// Then it is created, priced, ledgered, keyed and one SMS receipt goes to the (stub) gateway
		assertThat(reply.status()).isEqualTo(201);
		String intakeId = JsonPath.read(reply.body(), "$.data.intakeId");
		Map<String, Object> row = jdbc.queryForMap("SELECT snf_percent, nf_value, payout_amount "
				+ "FROM milk_intake_record WHERE intake_id = ?", intakeId);
		assertThat((BigDecimal) row.get("snf_percent")).isEqualByComparingTo("9.10");
		assertThat((BigDecimal) row.get("nf_value")).isEqualByComparingTo("9.1000");
		assertThat((BigDecimal) row.get("payout_amount")).isEqualByComparingTo("1020.60");
		assertThat(jdbc.queryForObject("SELECT ledger_balance FROM farmer WHERE farmer_id = ?", BigDecimal.class,
				farmerId)).isEqualByComparingTo("1020.60");
		List<Map<String, Object>> entries = jdbc.queryForList("SELECT source_intake_id, resulting_balance "
				+ "FROM ledger_entry WHERE farmer_id = ?", farmerId);
		assertThat(entries).hasSize(1);
		assertThat(entries.get(0).get("source_intake_id")).isEqualTo(intakeId);
		assertThat((BigDecimal) entries.get(0).get("resulting_balance")).isEqualByComparingTo("1020.60");
		assertThat(jdbc.queryForList("SELECT intake_id FROM intake_idempotency_key WHERE intake_id = ?", String.class,
				intakeId)).hasSize(1);

		SmsTestSupport.awaitReceipts(jdbc, farmerId, 1);
		List<StubRequest> requests = stubRequests();
		assertThat(requests).hasSize(1);
		StubRequest request = requests.get(0);
		assertThat(request.method()).isEqualTo("POST");
		assertThat(request.headers().getFirst("Content-Type")).isEqualTo("application/json");
		assertThat(request.headers().getFirst("Accept")).isEqualTo("*/*");
		assertThat(request.headers().getFirst("X-API-VERSION")).isEqualTo("v1");
		assertThat(request.headers().getFirst("Authorization")).isEqualTo("Basic test-api-key");
		assertThat((String) JsonPath.read(request.body(), "$.to")).isEqualTo("94" + farmer[1].substring(1));
		assertThat((String) JsonPath.read(request.body(), "$.text")).startsWith(
				"LactoLedger: Milk received 10.00L, LR 30.00, Fat 4.00%, SNF 9.10%. Balance Rs 1020.60.");
	}
}
