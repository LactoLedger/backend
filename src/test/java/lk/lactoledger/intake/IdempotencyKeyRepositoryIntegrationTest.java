package lk.lactoledger.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;

/**
 * IdempotencyKeyRepository on a real MySQL 8.4 (REQ-NF-RELY-5.2, SRS B.12, ADR-0019 D2, D4): the duplicate-key signal,
 * the scope in every statement, and the exact original that comes back. Not @Transactional: each statement commits.
 * Fake values only. Traceability (SRS Appendix F): TC-RELY-02.
 */
class IdempotencyKeyRepositoryIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final String HASH = "a".repeat(64);

	@Autowired
	private IdempotencyKeyRepository keys;
	@Autowired
	private IntakeRepository intakes;

	private IntakeTestSupport support;
	private String center;
	private CenterScope scope;
	private IdempotencyKey key;

	@BeforeEach
	void setUp() {
		support = new IntakeTestSupport(jdbcTemplate);
		center = support.center();
		scope = new CenterScope(center);
		key = IdempotencyKey.parse(UUID.randomUUID().toString());
	}

	@AfterEach
	void cleanUp() {
		support.cleanUp();
	}

	private String storedIntake(String farmer) {
		return intakes.insert(scope, new NewIntake(farmer, new BigDecimal("10.00"), new BigDecimal("30.00"),
				new BigDecimal("4.00"), new BigDecimal("9.10"), new BigDecimal("9.1000"), new BigDecimal("1020.60"),
				Instant.parse("2026-10-18T23:59:59Z")));
	}

	// Given a key claimed once
	// When the same center claims it again
	// Then the duplicate is reported as IdempotencyKeyAlreadyClaimedException carrying the NEW request's hash, and a
	//      different center can claim the same key (keys are scoped to the center)
	@Test
	void reqNfRely52_givenClaimedKey_whenClaimedAgain_thenDuplicateSignalAndOtherCenterUnaffected() {
		keys.claim(scope, key, HASH);

		assertThatThrownBy(() -> keys.claim(scope, key, "b".repeat(64)))
				.isInstanceOfSatisfying(IdempotencyKeyAlreadyClaimedException.class,
						e -> assertThat(e.requestHash()).isEqualTo("b".repeat(64)))
				.hasMessage("Idempotency key already claimed");
		String other = support.center();
		keys.claim(new CenterScope(other), key, HASH);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM intake_idempotency_key WHERE idempotency_key = ?",
				Integer.class, key.value())).isEqualTo(2);
	}

	// Given a claimed key and a stored Intake
	// When the key is attached and then read
	// Then the original comes back with the stored hash, every value at its column scale and the UTC timestamp, and a
	//      second attach, or an attach of an unclaimed key, is refused
	@Test
	void reqNfRely52_givenClaimedKey_whenAttachedAndFound_thenOriginalAndHash() {
		String farmer = support.registeredFarmer(center, "0.00");
		String intakeId = storedIntake(farmer);
		keys.claim(scope, key, HASH);
		assertThat(keys.find(scope, key)).as("claimed but not attached").isEmpty();

		keys.attach(scope, key, intakeId);

		var found = keys.find(scope, key).orElseThrow();
		assertThat(found.requestHash()).isEqualTo(HASH);
		assertThat(found.response()).isEqualTo(new IntakeResponse(intakeId, farmer, center, new BigDecimal("10.00"),
				new BigDecimal("30.00"), new BigDecimal("4.00"), new BigDecimal("9.10"), new BigDecimal("9.1000"),
				new BigDecimal("1020.60"), Instant.parse("2026-10-18T23:59:59Z")));
		assertThat(found.response().nf().scale()).isEqualTo(4);
		assertThatThrownBy(() -> keys.attach(scope, key, intakeId)).isInstanceOf(IllegalStateException.class);
		IdempotencyKey unclaimed = IdempotencyKey.parse(UUID.randomUUID().toString());
		assertThatThrownBy(() -> keys.attach(scope, unclaimed, intakeId)).isInstanceOf(IllegalStateException.class);
	}

	// Given a key attached in one center
	// When another center looks it up
	// Then it finds nothing (the center is in the WHERE clause, from the scope)
	@Test
	void reqNfRely52_givenKeyOfAnotherCenter_whenFound_thenEmpty() {
		String farmer = support.registeredFarmer(center, "0.00");
		keys.claim(scope, key, HASH);
		keys.attach(scope, key, storedIntake(farmer));

		assertThat(keys.find(new CenterScope(support.center()), key)).isEmpty();
		assertThat(keys.find(scope, IdempotencyKey.parse(UUID.randomUUID().toString()))).isEmpty();
	}

	// Given a Farmer scope or an Aggregate scope
	// When any key operation is used
	// Then AccessDenied and nothing is written
	@Test
	void reqNfRely52_givenNonCenterScope_whenUsed_thenAccessDenied() {
		for (var wrong : new lk.lactoledger.auth.CallerScope[] { new FarmerScope("f"), new AggregateScope() }) {
			assertThatThrownBy(() -> keys.claim(wrong, key, HASH)).isInstanceOf(AccessDeniedException.class);
			assertThatThrownBy(() -> keys.attach(wrong, key, "x")).isInstanceOf(AccessDeniedException.class);
			assertThatThrownBy(() -> keys.find(wrong, key)).isInstanceOf(AccessDeniedException.class);
		}
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM intake_idempotency_key WHERE idempotency_key = ?",
				Integer.class, key.value())).isZero();
	}
}
