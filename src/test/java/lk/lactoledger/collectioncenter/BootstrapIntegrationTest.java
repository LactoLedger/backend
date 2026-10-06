package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionOperations;

/**
 * The first-Admin bootstrap on a real MySQL 8.4 (TBD-18 assumption, REQ-FUNC-FARMCC.5 and .6). Not @Transactional on
 * purpose: the runner commits and releases its advisory lock after the transaction, and that is what is tested.
 * Each test uses unique names and deletes what it created. All values are fake.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
@ExtendWith(OutputCaptureExtension.class)
class BootstrapIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Bootstrap-Pass-42";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;
	@Autowired
	private BootstrapCenterRepository centers;
	@Autowired
	private BootstrapAdminRepository admins;
	@Autowired
	private TransactionOperations transactions;

	private final List<String> centerNames = new ArrayList<>();

	@AfterEach
	void cleanUp() {
		for (String name : centerNames) {
			jdbcTemplate.update("DELETE FROM collection_center_staff WHERE collection_center_id IN "
					+ "(SELECT collection_center_id FROM collection_center WHERE name = ?)", name);
			jdbcTemplate.update("DELETE FROM collection_center WHERE name = ?", name);
		}
	}

	private static String unique(String prefix) {
		return prefix + UUID.randomUUID().toString().substring(0, 12);
	}

	private BootstrapProperties properties(String name, String region, String username, String hash) {
		centerNames.add(name);
		return new BootstrapProperties(name, region, username, hash);
	}

	private FirstAdminBootstrap runner(BootstrapProperties properties) {
		return new FirstAdminBootstrap(properties, centers, admins, transactions);
	}

	private int centerCount(String name) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM collection_center WHERE name = ?", Integer.class,
				name);
	}

	private String login(String username, String password) throws Exception {
		String body = mockMvc.perform(post("/api/v1/auth/staff/login").contentType("application/json")
				.content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.data.token");
	}

	// Given a BCrypt hash of a password and a name, region and username
	// When the bootstrap runs
	// Then one center and one ADMIN row for it exist, the stored hash is exactly the given hash, and the admin logs in
	//      with the plaintext through the real staff login
	@Test
	void reqFuncFarmcc6_tbd18_givenHash_whenBootstrapRuns_thenCenterAndAdminCreatedAndAdminCanLogIn()
			throws Exception {
		String name = unique("Boot-");
		String username = unique("boss-");
		String hash = encoder.encode(PASSWORD);

		runner(properties(name, "Central", username, hash)).bootstrap();

		assertThat(centerCount(name)).isEqualTo(1);
		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM collection_center_staff WHERE username = ?",
				username);
		assertThat(row.get("role")).isEqualTo("ADMIN");
		assertThat(row.get("credentials_hash")).isEqualTo(hash);
		assertThat(row.get("collection_center_id")).isEqualTo(jdbcTemplate.queryForObject(
				"SELECT collection_center_id FROM collection_center WHERE name = ?", String.class, name));
		assertThat(login(username, PASSWORD)).isNotBlank();
	}

	// Given a hash with the $2y$ prefix (the same hash, only the prefix changed)
	// When the bootstrap runs and the admin logs in
	// Then login succeeds
	@Test
	void reqFuncFarmcc6_tbd18_givenDollar2yHash_whenAdminLogsIn_thenVerifies() throws Exception {
		String name = unique("Boot-");
		String username = unique("boss-");
		String hash = "$2y$" + encoder.encode(PASSWORD).substring(4);

		runner(properties(name, "Central", username, hash)).bootstrap();

		assertThat(login(username, PASSWORD)).isNotBlank();
	}

	// Given a completed bootstrap
	// When it runs again with the same variables, and once more with another hash for the same username
	// Then nothing changes: one center, one admin, the original hash
	@Test
	void reqFuncFarmcc6_tbd18_givenCompletedBootstrap_whenRunningAgain_thenNothingChanges() {
		String name = unique("Boot-");
		String username = unique("boss-");
		String hash = encoder.encode(PASSWORD);
		runner(properties(name, "Central", username, hash)).bootstrap();
		int staffBefore = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM collection_center_staff", Integer.class);

		runner(properties(name, "Central", username, hash)).bootstrap();
		runner(properties(name, "Central", username, encoder.encode("Another-Pass-1"))).bootstrap();

		assertThat(centerCount(name)).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM collection_center_staff", Integer.class))
				.isEqualTo(staffBefore);
		assertThat(jdbcTemplate.queryForObject("SELECT credentials_hash FROM collection_center_staff "
				+ "WHERE username = ?", String.class, username)).isEqualTo(hash);
	}

	// Given two centers with the same name and region
	// When the bootstrap runs
	// Then startup would stop (IllegalStateException), the lock is released, and no admin is created
	@Test
	void reqFuncFarmcc6_tbd18_givenTwoMatchingCenters_whenBootstrapRuns_thenFailsAndNoAdmin() {
		String name = unique("Boot-");
		String username = unique("boss-");
		centerNames.add(name);
		for (int i = 0; i < 2; i++) {
			jdbcTemplate.update("INSERT INTO collection_center (collection_center_id, name, region) VALUES (?, ?, ?)",
					UUID.randomUUID().toString(), name, "Central");
		}

		org.assertj.core.api.Assertions.assertThatThrownBy(
				() -> runner(properties(name, "Central", username, encoder.encode(PASSWORD))).bootstrap())
				.isInstanceOf(IllegalStateException.class);

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM collection_center_staff WHERE username = ?",
				Integer.class, username)).isZero();
		// The advisory lock was released after the rolled-back transaction: it can be taken again at once.
		Boolean obtained = transactions.execute(s -> {
			boolean got = centers.tryLock(1);
			centers.unlock();
			return got;
		});
		assertThat(obtained).isTrue();
	}

	// Given a run with a hash, username, name and region
	// When the captured log is inspected
	// Then none of the four appears
	@Test
	void reqNfSec33_tbd18_givenBootstrapRun_whenInspectingLog_thenNoHashUsernameNameOrRegion(CapturedOutput output) {
		String name = unique("Boot-");
		String region = unique("Region-");
		String username = unique("boss-");
		String hash = encoder.encode(PASSWORD);

		runner(properties(name, region, username, hash)).bootstrap();
		runner(properties(name, region, username, hash)).bootstrap();

		assertThat(output.getAll()).doesNotContain(hash, username, name, region, PASSWORD);
	}
}
