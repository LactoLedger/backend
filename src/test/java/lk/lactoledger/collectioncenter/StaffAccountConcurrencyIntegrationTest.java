package lk.lactoledger.collectioncenter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.jayway.jsonpath.JsonPath;

import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * REQ-FUNC-FARMCC.6 under concurrency: two parallel creations of one username. Not @Transactional on purpose: the
 * threads need committed rows, so this class deletes what it created. All values are fake.
 * Traceability (SRS Appendix F): TC-BB-FARMCC-06.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "BCRYPT_STRENGTH=4")
class StaffAccountConcurrencyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String PASSWORD = "Correct-Horse-9";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private PasswordEncoder encoder;

	private String center;

	@AfterEach
	void cleanUp() {
		if (center != null) {
			jdbcTemplate.update("DELETE FROM collection_center_staff WHERE collection_center_id = ?", center);
			jdbcTemplate.update("DELETE FROM collection_center WHERE collection_center_id = ?", center);
		}
	}

	// Given an Admin of a Collection Center
	// When two requests create the same username at the same moment
	// Then exactly one is 201 and the other 409, and exactly one new row exists
	@Test
	void reqFuncFarmcc6_givenTwoParallelCreationsOfOneUsername_whenRacing_thenOne201AndOne409() throws Exception {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		center = db.center();
		String adminName = "adm-" + UUID.randomUUID().toString().substring(0, 12);
		db.staffWithLogin(center, adminName, "ADMIN", encoder.encode(PASSWORD));
		String loginBody = mockMvc.perform(post("/api/v1/auth/staff/login").contentType("application/json")
				.content("{\"username\":\"" + adminName + "\",\"password\":\"" + PASSWORD + "\"}")).andReturn()
				.getResponse().getContentAsString();
		String token = JsonPath.read(loginBody, "$.data.token");
		String username = "race-" + UUID.randomUUID().toString().substring(0, 12);

		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			CyclicBarrier start = new CyclicBarrier(2);
			List<Future<Integer>> results = new ArrayList<>();
			for (int i = 0; i < 2; i++) {
				results.add(pool.submit(create(start, token, username)));
			}
			List<Integer> statuses = List.of(results.get(0).get(), results.get(1).get());
			assertThat(statuses).containsExactlyInAnyOrder(201, 409);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM collection_center_staff WHERE username = ?",
				Integer.class, username)).isEqualTo(1);
	}

	private Callable<Integer> create(CyclicBarrier start, String token, String username) {
		return () -> {
			start.await();
			return mockMvc.perform(post("/api/v1/collection-centers/" + center + "/staff")
					.header("Authorization", "Bearer " + token).contentType("application/json")
					.content("{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD
							+ "\",\"role\":\"STAFF\"}"))
					.andReturn().getResponse().getStatus();
		};
	}
}
