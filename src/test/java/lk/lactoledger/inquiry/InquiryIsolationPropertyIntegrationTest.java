package lk.lactoledger.inquiry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

/**
 * Property-style test against a real database for INV-06 (Inquiry isolation): a Collection Center Admin lists and reads
 * only their own center's Inquiries, and can neither read nor reply to another center's. As in
 * PortalDashboardIsolationPropertyIntegrationTest, a plain JUnit test draws a few random scenarios from a seeded
 * java.util.Random, not a jqwik property, because the Spring context cannot be injected into a jqwik @Property without a
 * new dependency; every assertion message carries the seed and the try number. The services are called as a real Admin
 * (role annotations active). @Transactional: every test rolls back.
 */
@Transactional
class InquiryIsolationPropertyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int TRIES = 6;

	@Autowired
	private InquiryQueryService queries;
	@Autowired
	private InquiryService service;

	@AfterEach
	void clearSecurity() {
		SecurityContextHolder.clearContext();
	}

	private static void actAsAdmin(String staffId, String centerId) {
		SecurityContextHolder.getContext().setAuthentication(
				new JwtAuthentication(new AuthenticatedPrincipal(staffId, Role.COLLECTION_CENTER_ADMIN, centerId, null)));
	}

	private Set<String> listAll(CenterScope scope, int limit, String context) {
		Set<String> ids = new HashSet<>();
		long total;
		int page = 1;
		do {
			Page<InquiryRow> result = queries.list(scope, page, limit);
			total = result.total();
			result.rows().forEach(row -> assertThat(ids.add(row.inquiryId())).as(context + " no duplicate row").isTrue());
			if (result.rows().isEmpty()) {
				break;
			}
			page++;
		}
		while (ids.size() < total);
		assertThat((long) ids.size()).as(context + " total").isEqualTo(total);
		return ids;
	}

	// Given 2 or 3 Collection Centers, each with random Farmers and random Inquiries
	// When acting as each center's Admin
	// Then list (every page, random limit) returns exactly that center's Inquiry ids and get of an own Inquiry works;
	//      get and reply on every other center's Inquiry are 404 and leave status OPEN and reply_text null
	@Test
	void reqFuncInquiry_invariant6_givenRandomCenters_whenActingAsEachAdmin_thenOnlyOwnInquiriesAreReachable() {
		long seed = System.nanoTime();
		Random random = new Random(seed);
		DbFixtures db = new DbFixtures(jdbcTemplate);
		for (int attempt = 0; attempt < TRIES; attempt++) {
			String context = "seed=" + seed + " try=" + attempt;
			int centerCount = 2 + random.nextInt(2);
			List<String> centers = new ArrayList<>();
			Map<String, String> staff = new HashMap<>();
			Map<String, Set<String>> inquiries = new HashMap<>();
			for (int c = 0; c < centerCount; c++) {
				String center = db.center();
				centers.add(center);
				staff.put(center, db.staff(center));
				Set<String> ids = new HashSet<>();
				int farmerCount = 1 + random.nextInt(3);
				for (int f = 0; f < farmerCount; f++) {
					String farmer = db.farmer(center);
					int count = random.nextInt(6);
					for (int i = 0; i < count; i++) {
						ids.add(db.inquiry(farmer, center));
					}
				}
				inquiries.put(center, ids);
			}

			for (String center : centers) {
				actAsAdmin(staff.get(center), center);
				CenterScope scope = new CenterScope(center);
				Set<String> own = inquiries.get(center);
				String as = context + " center=" + center;

				assertThat(listAll(scope, 1 + random.nextInt(7), as)).as(as + " list").isEqualTo(own);
				for (String id : own) {
					assertThat(queries.get(scope, id).inquiryId()).as(as + " get own").isEqualTo(id);
				}
				for (String other : centers) {
					if (other.equals(center)) {
						continue;
					}
					for (String foreign : inquiries.get(other)) {
						String step = as + " foreign=" + foreign;
						assertThatThrownBy(() -> queries.get(scope, foreign)).as(step + " get")
								.isInstanceOf(ResourceNotFoundException.class);
						assertThatThrownBy(() -> service.reply(scope, foreign, "Intruder reply")).as(step + " reply")
								.isInstanceOf(ResourceNotFoundException.class);
						Map<String, Object> row = jdbcTemplate
								.queryForMap("SELECT status, reply_text FROM inquiry WHERE inquiry_id = ?", foreign);
						assertThat(row.get("status")).as(step + " status").isEqualTo("OPEN");
						assertThat(row.get("reply_text")).as(step + " reply_text").isNull();
					}
				}
			}
		}
	}
}
