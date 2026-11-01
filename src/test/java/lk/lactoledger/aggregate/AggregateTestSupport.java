package lk.lactoledger.aggregate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.farmer.MutableClock;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** Shared fixtures of the aggregate integration tests: the fixed clock, real-login tokens and fake rows. */
final class AggregateTestSupport {

	/** June 2019: no other test seeds data there, so the totals can be asserted exactly. */
	static final Instant NOW = Instant.parse("2019-06-15T12:00:00Z");
	static final String PASSWORD = "Correct-Horse-9";
	static final String FORBIDDEN = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Insufficient privileges for this action\",\"meta\":null}";
	static final String UNAUTHORIZED = "{\"success\":false,\"data\":null,"
			+ "\"error\":\"Invalid or expired authentication token\",\"meta\":null}";
	static final String BAD_REQUEST = "{\"success\":false,\"data\":null,\"error\":\"Invalid request\",\"meta\":null}";

	private AggregateTestSupport() {
	}

	@TestConfiguration
	static class ClockConfig {
		@Bean
		@Primary
		MutableClock aggregateTestClock() {
			return new MutableClock(NOW);
		}
	}

	static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	static String mobile() {
		return "07" + String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits())).substring(0, 8);
	}

	/** A token from one of the REAL login endpoints. */
	static String token(MockMvc mockMvc, String path, String key, String identity) throws Exception {
		String json = "{\"" + key + "\":\"" + identity + "\",\"password\":\"" + PASSWORD + "\"}";
		String body = mockMvc.perform(post(path).contentType("application/json").content(json))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	static void rename(JdbcTemplate jdbc, String centerId, String name, String region) {
		jdbc.update("UPDATE collection_center SET name = ?, region = ? WHERE collection_center_id = ?", name, region,
				centerId);
	}

	static void intake(JdbcTemplate jdbc, String farmerId, String centerId, LocalDateTime at, String volume, String fat,
			String snf, String payout) {
		jdbc.update("INSERT INTO milk_intake_record (intake_id, farmer_id, collection_center_id, volume_liters, "
				+ "lr_clr, fat_percent, snf_percent, nf_value, payout_amount, intake_timestamp) "
				+ "VALUES (?, ?, ?, ?, 28.00, ?, ?, 1.0000, ?, ?)", DbFixtures.id(), farmerId, centerId,
				DbFixtures.dec(volume), DbFixtures.dec(fat), DbFixtures.dec(snf), DbFixtures.dec(payout), at);
	}

	/** Inserts a Disbursement and returns its id; {@code reversalOf} is the original's id or null. */
	static String disbursement(JdbcTemplate jdbc, String farmerId, String staffId, LocalDate date, String amount,
			String status, String reversalOf) {
		String id = DbFixtures.id();
		jdbc.update("INSERT INTO disbursement (disbursement_id, farmer_id, initiating_staff_id, method, amount, "
				+ "disbursement_date, frequency_context, status, reversal_of_disbursement_id) "
				+ "VALUES (?, ?, ?, 'BANK', ?, ?, 'WEEKLY', ?, ?)", id, farmerId, staffId, DbFixtures.dec(amount),
				java.sql.Date.valueOf(date), status, reversalOf);
		return id;
	}
}
