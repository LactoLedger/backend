package lk.lactoledger.inquiry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;
import lk.lactoledger.db.DbFixtures;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

/**
 * InquiryWriteRepository on a real MySQL 8.4 (REQ-FUNC-PORTAL.6, .8; ADR-0014 D16, D19). @Transactional: every test rolls
 * back. All values are fake. Farmer fx is registered to Center X, fy to Center Y.
 */
@Transactional
class InquiryWriteRepositoryIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 15, 12, 0, 0);

	@Autowired
	private InquiryWriteRepository repository;

	private String centerX;
	private String centerY;
	private String farmerX;
	private String farmerY;

	@BeforeEach
	void seed() {
		DbFixtures db = new DbFixtures(jdbcTemplate);
		centerX = db.center();
		centerY = db.center();
		farmerX = db.farmer(centerX);
		farmerY = db.farmer(centerY);
	}

	private Map<String, Object> row(String inquiryId) {
		return jdbcTemplate.queryForMap("SELECT * FROM inquiry WHERE inquiry_id = ?", inquiryId);
	}

	// Given Farmers registered to Centers X and Y
	// When each is scoped and inserts an Inquiry
	// Then the new row is OPEN, carries the Farmer's own Collection Center and the given text and time, and no reply
	@Test
	void reqFuncPortal6_givenFarmerScope_whenInsert_thenCenterInheritedFromFarmerRow() {
		String idX = repository.insertForFarmer(new FarmerScope(farmerX), "text x", NOW);
		String idY = repository.insertForFarmer(new FarmerScope(farmerY), "text y", NOW);

		assertThat(row(idX).get("collection_center_id")).isEqualTo(centerX);
		assertThat(row(idX).get("farmer_id")).isEqualTo(farmerX);
		assertThat(row(idX).get("status")).isEqualTo("OPEN");
		assertThat(row(idX).get("inquiry_text")).isEqualTo("text x");
		assertThat(row(idX).get("submission_timestamp")).isEqualTo(NOW);
		assertThat(row(idX).get("reply_text")).isNull();
		assertThat(row(idX).get("reply_timestamp")).isNull();
		assertThat(row(idY).get("collection_center_id")).isEqualTo(centerY);
		assertThat(idX).isNotEqualTo(idY);
	}

	// Given a Farmer that does not exist
	// When insertForFarmer is called
	// Then ResourceNotFoundException and nothing is inserted
	@Test
	void reqFuncPortal6_givenMissingFarmer_whenInsert_thenNotFoundAndNoRow() {
		int before = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM inquiry", Integer.class);

		assertThatThrownBy(() -> repository.insertForFarmer(new FarmerScope(UUID.randomUUID().toString()), "t", NOW))
				.isInstanceOf(ResourceNotFoundException.class);

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM inquiry", Integer.class)).isEqualTo(before);
	}

	// Given a Center scope and an Aggregate scope
	// When insertForFarmer is called
	// Then AccessDeniedException; and recordReply refuses a Farmer scope and an Aggregate scope
	@Test
	void reqFuncPortal6_givenWrongScopes_whenWrite_thenAccessDenied() {
		String open = repository.insertForFarmer(new FarmerScope(farmerX), "t", NOW);

		assertThatThrownBy(() -> repository.insertForFarmer(new CenterScope(centerX), "t", NOW))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> repository.insertForFarmer(new AggregateScope(), "t", NOW))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> repository.recordReply(new FarmerScope(farmerX), open, "r", NOW))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> repository.recordReply(new AggregateScope(), open, "r", NOW))
				.isInstanceOf(AccessDeniedException.class);
		assertThat(row(open).get("reply_text")).isNull();
	}

	// Given an OPEN Inquiry of Center X
	// When recordReply is called twice by Center X
	// Then the first returns 1 and sets reply text, time and REPLIED; the second returns 0 and changes nothing
	@Test
	void reqFuncPortal8_givenOpenInquiry_whenRecordReplyTwice_thenOneThenZero() {
		String id = repository.insertForFarmer(new FarmerScope(farmerX), "t", NOW);
		LocalDateTime later = NOW.plusHours(1);

		assertThat(repository.recordReply(new CenterScope(centerX), id, "first", later)).isEqualTo(1);
		assertThat(repository.recordReply(new CenterScope(centerX), id, "second", later.plusHours(1))).isZero();

		assertThat(row(id).get("reply_text")).isEqualTo("first");
		assertThat(row(id).get("reply_timestamp")).isEqualTo(later);
		assertThat(row(id).get("status")).isEqualTo("REPLIED");
	}

	// Given an OPEN Inquiry of Center X and an unknown id
	// When Center Y, and Center X for the unknown id, call recordReply
	// Then both return 0 and the Inquiry is untouched (still OPEN, no reply)
	@Test
	void reqFuncPortal8_givenOtherCenterOrUnknownId_whenRecordReply_thenZeroAndUntouched() {
		String id = repository.insertForFarmer(new FarmerScope(farmerX), "t", NOW);
		Map<String, Object> before = row(id);

		assertThat(repository.recordReply(new CenterScope(centerY), id, "sneaky", NOW)).isZero();
		assertThat(repository.recordReply(new CenterScope(centerX), UUID.randomUUID().toString(), "none", NOW))
				.isZero();

		assertThat(row(id)).isEqualTo(before);
		assertThat(row(id).get("status")).isEqualTo("OPEN");
	}
}
